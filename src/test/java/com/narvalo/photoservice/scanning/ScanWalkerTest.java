package com.narvalo.photoservice.scanning;

import com.narvalo.photoservice.entity.ScanSource;
import com.narvalo.photoservice.processing.Hashing;
import com.narvalo.photoservice.processing.ProcessingProperties;
import com.narvalo.photoservice.repository.ScanRepository;
import com.narvalo.photoservice.storage.ObjectStorage;
import com.narvalo.photoservice.storage.ObjectStorage.StoredObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ScanWalkerTest {

    private static final Instant NOW = Instant.parse("2026-12-23T16:00:00Z");

    @Mock private ScanRecorder recorder;
    @Mock private ScanRepository scanRepository;
    @Mock private ObjectStorage storage;
    @Mock private TransactionTemplate transactions;

    @Test
    void s3Scan_showsTheFileItIsReadingAndHowFar() throws Exception {
        ProcessingProperties properties = mock(ProcessingProperties.class);
        when(properties.defaultZone()).thenReturn(ZoneId.of("UTC"));
        ScanWalker walker = new ScanWalker(recorder, scanRepository, storage, transactions,
                Clock.fixed(NOW, ZoneOffset.UTC), properties);
        StoredObject video = new StoredObject("year=2018/big.mp4", 1000, NOW);
        doAnswer(call -> {
            call.<Consumer<StoredObject>>getArgument(2).accept(video);
            return null;
        }).when(storage).list(eq("old"), eq("year=2018"), any());
        when(storage.tags("old", video.key())).thenReturn(Map.of());
        when(recorder.knownHash(anyLong(), eq(ScanSource.S3), anyString(), anyString(), anyLong(), any()))
                .thenReturn(Optional.empty());
        PipedOutputStream source = new PipedOutputStream();
        InputStream in = new PipedInputStream(source, 2000);
        when(storage.open("old", video.key(), 1000)).thenReturn(in);

        walker.start(new ScanWalker.Target(7, ScanSource.S3, null, "old", "year=2018"));
        byte[] content = new byte[1000];
        content[999] = 9;
        source.write(content, 0, 400);
        source.flush();
        ScanWalker.Reading reading = poll(walker, 7, 400);
        assertThat(reading.path()).isEqualTo(video.key());
        assertThat(reading.size()).isEqualTo(1000);
        assertThat(reading.startedAt()).isEqualTo(NOW);

        source.write(content, 400, 600);
        source.close();
        walker.await(7);
        assertThat(walker.reading(7)).isEmpty();
        ArgumentCaptor<ScanRecorder.Candidate> recorded = ArgumentCaptor.forClass(ScanRecorder.Candidate.class);
        verify(recorder).record(eq(7L), recorded.capture());
        assertThat(recorded.getValue().sha256()).isEqualTo(Hashing.sha256(new ByteArrayInputStream(content), null));
        verify(recorder).complete(7, 1);
    }

    /** Waits (up to 5 s) for the walk to report {@code bytes} read. */
    private static ScanWalker.Reading poll(ScanWalker walker, long scanId, long bytes) throws InterruptedException {
        for (int i = 0; i < 500; i++) {
            Optional<ScanWalker.Reading> reading = walker.reading(scanId);
            if (reading.isPresent() && reading.get().bytesRead() == bytes) {
                return reading.get();
            }
            Thread.sleep(10);
        }
        throw new AssertionError("The walk never reported " + bytes + " bytes read: " + walker.reading(scanId));
    }
}

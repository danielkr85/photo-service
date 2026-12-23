package com.narvalo.photoservice.storage;

import com.narvalo.photoservice.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

@IntegrationTest
class S3ObjectStorageIntegrationTest {

    @Autowired private ObjectStorage storage;
    @TempDir Path dir;

    @Test
    void largeObjects_downloadAsParallelRanges_byteForByte() throws Exception {
        // Not a multiple of the range size, so the last range is short.
        byte[] content = new byte[(int) (5 * S3ObjectStorage.RANGE_BYTES + 12_345)];
        new Random(7).nextBytes(content);
        Path source = Files.write(dir.resolve("big.bin"), content);
        storage.upload("test/ranges/big.bin", source, "application/octet-stream");
        try {
            Path target = dir.resolve("down/big.bin");
            storage.download("test/ranges/big.bin", target);
            assertThat(Files.readAllBytes(target)).isEqualTo(content);
            assertThat(dir.resolve("down/big.bin.partial")).doesNotExist();

            // Small objects still come down in one request.
            Path small = Files.write(dir.resolve("small.bin"), new byte[] {1, 2, 3});
            storage.upload("test/ranges/small.bin", small, "application/octet-stream");
            storage.download("test/ranges/small.bin", dir.resolve("down/small.bin"));
            assertThat(Files.readAllBytes(dir.resolve("down/small.bin"))).containsExactly(1, 2, 3);
        } finally {
            storage.delete("test/ranges/big.bin");
            storage.delete("test/ranges/small.bin");
        }
    }
}

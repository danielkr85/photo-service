package com.narvalo.photoservice.processing;

import com.drew.metadata.exif.ExifDirectoryBase;
import com.drew.metadata.exif.ExifIFD0Directory;
import com.drew.metadata.exif.ExifSubIFDDirectory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

class MetadataReaderTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    @Test
    void takenAt_usesTheCameraOffsetWhenPresent() {
        ExifSubIFDDirectory sub = new ExifSubIFDDirectory();
        sub.setString(ExifDirectoryBase.TAG_DATETIME_ORIGINAL, "2023:07:04 18:30:00");
        sub.setString(ExifDirectoryBase.TAG_TIME_ZONE_ORIGINAL, "+02:00");
        assertThat(MetadataReader.takenAt(sub, null, NEW_YORK)).isEqualTo(Instant.parse("2023-07-04T16:30:00Z"));
    }

    @Test
    void takenAt_withoutOffset_isInTheHouseholdZone() {
        ExifSubIFDDirectory sub = new ExifSubIFDDirectory();
        sub.setString(ExifDirectoryBase.TAG_DATETIME_ORIGINAL, "2023:01:15 09:00:00");
        assertThat(MetadataReader.takenAt(sub, null, NEW_YORK)).isEqualTo(Instant.parse("2023-01-15T14:00:00Z"));
    }

    @Test
    void takenAt_fallsBackToDigitizedThenFileDateTime() {
        ExifSubIFDDirectory sub = new ExifSubIFDDirectory();
        sub.setString(ExifDirectoryBase.TAG_DATETIME_DIGITIZED, "2010:05:05 05:05:05");
        assertThat(MetadataReader.takenAt(sub, null, ZoneId.of("UTC"))).isEqualTo(Instant.parse("2010-05-05T05:05:05Z"));

        ExifIFD0Directory ifd0 = new ExifIFD0Directory();
        ifd0.setString(ExifDirectoryBase.TAG_DATETIME, "2011:06:06 06:06:06");
        assertThat(MetadataReader.takenAt(null, ifd0, ZoneId.of("UTC"))).isEqualTo(Instant.parse("2011-06-06T06:06:06Z"));
    }

    @Test
    void takenAt_ignoresPlaceholdersAndJunk() {
        ExifSubIFDDirectory sub = new ExifSubIFDDirectory();
        sub.setString(ExifDirectoryBase.TAG_DATETIME_ORIGINAL, "0000:00:00 00:00:00");
        assertThat(MetadataReader.takenAt(sub, null, NEW_YORK)).isNull();
        sub.setString(ExifDirectoryBase.TAG_DATETIME_ORIGINAL, "yesterday");
        assertThat(MetadataReader.takenAt(sub, null, NEW_YORK)).isNull();
        assertThat(MetadataReader.takenAt(null, null, NEW_YORK)).isNull();
    }

    @Test
    void read_neverThrows(@TempDir Path dir) throws Exception {
        Path junk = Files.writeString(dir.resolve("junk.jpg"), "definitely not a jpeg");
        PhotoMetadata metadata = MetadataReader.read(junk, NEW_YORK);
        assertThat(metadata.takenAt()).isNull();
        assertThat(metadata.orientation()).isEqualTo(1);
    }
}

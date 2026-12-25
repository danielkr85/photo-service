package com.narvalo.photoservice.scanning;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TakeoutNamesTest {

    @ParameterizedTest
    @CsvSource({
            "IMG_1.jpg, IMG_1.jpg.supplemental-metadata.json",
            "IMG_1.jpg, IMG_1.jpg.json",
            "IMG_1.jpg, IMG_1.jpg.supplemental-meta.json",
            "IMG_1.jpg, IMG_1.jpg.s.json",
            "IMG_1(2).jpg, IMG_1.jpg.supplemental-metadata(2).json",
            "IMG_1(2).jpg, IMG_1.jpg(2).json",
            "IMG_1(2).jpg, IMG_1(2).jpg.supplemental-metadata.json",
            "IMG_1-edited.jpg, IMG_1.jpg.supplemental-metadata.json",
            "IMG_1-edited(2).jpg, IMG_1.jpg.supplemental-metadata(2).json",
            "IMG_1-bearbeitet.jpg, IMG_1.heic.json",
            "IMG_1.MP4, IMG_1.HEIC.supplemental-metadata.json",
            "IMG_1.mp4, IMG_1.mp4.json",
            // 46 characters: cut within the photo's own name, or just after it
            "0123456789012345678901234567890123456789012345678.jpg, 0123456789012345678901234567890123456789012345.json",
            "PXL_20230801_101112123.PORTRAIT.ORIGINAL.jpg, PXL_20230801_101112123.PORTRAIT.ORIGINAL.jpg.s.json",
    })
    void belongTogether(String photo, String json) {
        assertThat(TakeoutNames.candidates(photo).stream().flatMap(List::stream))
                .contains(TakeoutNames.jsonName("Takeout/x/" + json));
    }

    @ParameterizedTest
    @CsvSource({
            "IMG_1(2).jpg, IMG_1.jpg.json",
            "IMG_1.jpg, IMG_1.jpg(2).json",
            "IMG_1.jpg, IMG_10.jpg.json",
            "IMG_1.jpg, IMG_1.png.json",
            "IMG_1.jpg, IMG_1.json",
    })
    void dontBelongTogether(String photo, String json) {
        assertThat(TakeoutNames.candidates(photo).stream().flatMap(List::stream))
                .doesNotContain(TakeoutNames.jsonName(json));
    }

    @Test
    void itsOwnJsonComesBeforeTheOriginals() {
        assertThat(TakeoutNames.candidates("a-edited.jpg").getFirst().getFirst())
                .isEqualTo("a-edited.jpg.supplemental-metadata");
    }

    @Test
    void year_comesFromTheFolderUnlessTheFileDateFits() {
        Instant unpacked = Instant.parse("2026-12-25T10:00:00Z");
        Instant start = Instant.parse("2015-01-01T12:00:00Z");
        assertThat(TakeoutNames.year("p1/Takeout/Google Photos/Photos from 2015/a.jpg", unpacked)).contains(start);
        assertThat(TakeoutNames.year("Takeout/Google Foto's/Foto's uit 2015/a.jpg", null)).contains(start);
        assertThat(TakeoutNames.year("Takeout/Google Photos/Photos from 2015/a.jpg",
                Instant.parse("2015-07-04T10:00:00Z"))).isEmpty();
        assertThat(TakeoutNames.year("Takeout/Google Photos/Trip/2015.jpg", unpacked)).isEmpty();
        assertThat(TakeoutNames.year("Backup/Photos from 2015/a.jpg", unpacked)).isEmpty(); // not a Takeout
    }

    @Test
    void folder_isTheSameInEveryPartOfAnExport() {
        assertThat(TakeoutNames.folder("takeout-001/Takeout/Google Photos/Trip/a.jpg")).isEqualTo("google photos/trip")
                .isEqualTo(TakeoutNames.folder("Takeout\\Google Photos\\Trip\\a.jpg.json"));
        assertThat(TakeoutNames.folder("Photos from 2019/a.jpg")).isEqualTo("photos from 2019");
        assertThat(TakeoutNames.folder("Takeout/a.jpg")).isEmpty();
        assertThat(TakeoutNames.folder("a.jpg")).isEmpty();
    }
}

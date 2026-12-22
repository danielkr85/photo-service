package com.narvalo.photoservice.scanning;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class CaptureDatesTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");

    private static Instant local(String time) {
        return LocalDateTime.parse(time).atZone(NEW_YORK).toInstant();
    }

    @Test
    void readsTheSavedModificationTimeInItsUsualForms() {
        Instant christmas = local("2018-12-25T07:10:43");
        assertThat(CaptureDates.parse("2018-12-25 07:10:43", NEW_YORK)).contains(christmas);
        assertThat(CaptureDates.parse("2018-12-25T07:10:43", NEW_YORK)).contains(christmas);
        assertThat(CaptureDates.parse("2018:12:25 07:10:43", NEW_YORK)).contains(christmas);
        assertThat(CaptureDates.parse(" 2018-12-25 07:10:43.250 ", NEW_YORK))
                .contains(christmas.plusMillis(250));
        assertThat(CaptureDates.parse("2018-12-25T12:10:43Z", NEW_YORK)).contains(christmas);
        assertThat(CaptureDates.parse("2018-12-25T07:10:43-05:00", NEW_YORK)).contains(christmas);
        assertThat(CaptureDates.parse("1545739843", NEW_YORK)).contains(christmas);
        assertThat(CaptureDates.parse("1545739843.5", NEW_YORK)).contains(christmas.plusMillis(500));

        assertThat(CaptureDates.parse("", NEW_YORK)).isEmpty();
        assertThat(CaptureDates.parse("yesterday", NEW_YORK)).isEmpty();
        assertThat(CaptureDates.parse("2018-13-45 07:10:43", NEW_YORK)).isEmpty();
    }

    @Test
    void takesTheTimeTagWhateverItsCase() {
        assertThat(CaptureDates.fromTags(Map.of("Modification_Time", "2018-12-25 07:10:43", "album", "x"), NEW_YORK))
                .contains(local("2018-12-25T07:10:43"));
        assertThat(CaptureDates.fromTags(Map.of("mtime", "1545739843"), NEW_YORK))
                .contains(local("2018-12-25T07:10:43"));
        assertThat(CaptureDates.fromTags(Map.of("album", "2018-12-25 07:10:43"), NEW_YORK)).isEmpty();
        assertThat(CaptureDates.fromTags(Map.of("modification_time", "unknown"), NEW_YORK)).isEmpty();
    }

    @Test
    void readsYearMonthDayFoldersAsNoonThatDay() {
        assertThat(CaptureDates.fromFolder("year=2019/month=03/day=14/P3140001.ORF", NEW_YORK))
                .contains(local("2019-03-14T12:00:00"));
        assertThat(CaptureDates.fromFolder("backup/year=2019/month=3/day=4/clip.mov", NEW_YORK))
                .contains(local("2019-03-04T12:00:00"));

        assertThat(CaptureDates.fromFolder("year=2019/month=13/day=01/x.jpg", NEW_YORK)).isEmpty();
        assertThat(CaptureDates.fromFolder("2019/03/14/x.jpg", NEW_YORK)).isEmpty();
        assertThat(CaptureDates.fromFolder("year=2019/month=03/x.jpg", NEW_YORK)).isEmpty();
        assertThat(CaptureDates.fromFolder("myyear=2019/month=03/day=14/x.jpg", NEW_YORK)).isEmpty();
    }
}

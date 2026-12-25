package com.narvalo.photoservice.scanning;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class TakeoutSidecarTest {

    @Test
    void readsWhatGoogleKnew() {
        assertThat(TakeoutSidecar.parse("""
                {"title":"a.jpg","description":"Tom&#39;s boat","photoTakenTime":{"timestamp":"-86400"},
                 "geoData":{"latitude":0.0,"longitude":0.0},"geoDataExif":{"latitude":-33.9,"longitude":18.4},
                 "people":[{"name":"Tom"}],"trashed":true}
                """)).contains(new TakeoutSidecar(Instant.parse("1969-12-31T00:00:00Z"), -33.9, 18.4, "Tom's boat",
                true, false));
    }

    @Test
    void toleratesMissingParts() {
        assertThat(TakeoutSidecar.parse("{\"photoTakenTime\":{\"timestamp\":\"soon\"},\"geoData\":{\"latitude\":200}}"))
                .contains(new TakeoutSidecar(null, null, null, null, false, false));
    }

    @Test
    void leavesOtherJsonAlone() {
        assertThat(TakeoutSidecar.parse("{\"title\":\"Album\",\"date\":{\"timestamp\":\"1\"}}")).isEmpty();
        assertThat(TakeoutSidecar.parse("[1,2]")).isEmpty();
        assertThat(TakeoutSidecar.parse("not json")).isEmpty();
        assertThat(TakeoutSidecar.parse("")).isEmpty();
        assertThat(TakeoutSidecar.named("a.JSON")).isTrue();
        assertThat(TakeoutSidecar.named("json")).isFalse();
    }
}

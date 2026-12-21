package com.narvalo.photoservice.processing;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VipsImageResizerTest {

    @Test
    void readsTheValueDespiteWarnings() {
        assertThat(VipsImageResizer.number("4032\n")).isEqualTo(4032);
        assertThat(VipsImageResizer.number("""

                (vipsheader:349): VIPS-WARNING **: 17:55:28.348: read gave 1 warnings
                4032
                """)).isEqualTo(4032);
        assertThatThrownBy(() -> VipsImageResizer.number("no number here")).isInstanceOf(IllegalStateException.class);
    }
}

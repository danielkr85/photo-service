package com.narvalo.photoservice.processing;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JavaImageResizerTest {

    private static final int RED = 0xFF0000;
    private static final int GREEN = 0x00FF00;
    private static final int BLUE = 0x0000FF;
    private static final int WHITE = 0xFFFFFF;

    /**
     * Stored pixels (3 wide, 2 high):
     * <pre>
     * R G B
     * W W W
     * </pre>
     * After applying each EXIF orientation, the top-left pixel of the upright image is the one the camera saw at
     * top-left. Values from the EXIF spec's orientation diagrams.
     */
    @ParameterizedTest
    @CsvSource({
            "1, 3, 2, FF0000",
            "2, 3, 2, 0000FF",
            "3, 3, 2, FFFFFF",
            "4, 3, 2, FFFFFF",
            "5, 2, 3, FF0000",
            "6, 2, 3, FFFFFF",
            "7, 2, 3, FFFFFF",
            "8, 2, 3, 0000FF"})
    void upright_appliesExifOrientation(int orientation, int width, int height, String topLeft) {
        BufferedImage image = new BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, RED);
        image.setRGB(1, 0, GREEN);
        image.setRGB(2, 0, BLUE);
        for (int x = 0; x < 3; x++) {
            image.setRGB(x, 1, WHITE);
        }

        BufferedImage upright = JavaImageResizer.upright(image, orientation);

        assertThat(upright.getWidth()).isEqualTo(width);
        assertThat(upright.getHeight()).isEqualTo(height);
        assertThat(upright.getRGB(0, 0) & 0xFFFFFF).isEqualTo(Integer.parseInt(topLeft, 16));
    }

    @Test
    void upright_orientation6_rotatesClockwise() {
        BufferedImage image = new BufferedImage(3, 2, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, RED);
        image.setRGB(2, 0, BLUE);
        BufferedImage upright = JavaImageResizer.upright(image, 6);
        // Clockwise quarter turn: the stored top row becomes the right column, top to bottom.
        assertThat(upright.getRGB(1, 0) & 0xFFFFFF).isEqualTo(RED);
        assertThat(upright.getRGB(1, 2) & 0xFFFFFF).isEqualTo(BLUE);
    }

    @Test
    void resize_fitsTheLongestEdgeAndNeverEnlarges(@TempDir Path dir) throws Exception {
        Path source = dir.resolve("in.png");
        ImageIO.write(new BufferedImage(1000, 400, BufferedImage.TYPE_INT_ARGB), "png", source.toFile());
        JavaImageResizer resizer = new JavaImageResizer();

        ImageResizer.Resized small = resizer.resize(source, "image/png", dir.resolve("small"), 250, 6);
        assertThat(small.mimeType()).isEqualTo("image/jpeg");
        assertThat(small.width()).isEqualTo(100);
        assertThat(small.height()).isEqualTo(250);
        BufferedImage written = ImageIO.read(small.file().toFile());
        assertThat(written.getWidth()).isEqualTo(100);

        ImageResizer.Resized same = resizer.resize(source, "image/png", dir.resolve("big"), 4000, 1);
        assertThat(same.width()).isEqualTo(1000);
        assertThat(resizer.dimensions(source, "image/png")).isEqualTo(new ImageResizer.Dimensions(1000, 400));
    }

    @Test
    void unreadableFormat_isUnsupportedNotRetryable(@TempDir Path dir) throws Exception {
        Path source = Files.writeString(dir.resolve("x.heic"), "not an image");
        JavaImageResizer resizer = new JavaImageResizer();
        assertThatThrownBy(() -> resizer.resize(source, "image/heic", dir.resolve("t"), 100, 1))
                .isInstanceOf(UnsupportedMediaException.class);
        assertThatThrownBy(() -> resizer.dimensions(source, "image/heic"))
                .isInstanceOf(UnsupportedMediaException.class);
    }
}

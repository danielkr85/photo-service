package com.narvalo.photoservice.dto.album;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * Something placed on a page. {@code x}/{@code y} is the upper left corner before turning it by {@code rotation}
 * degrees around its centre; it may stick out over the page's edge.
 * <ul>
 * <li>MEDIA: {@code mediaId}, with a {@code frame}, {@code crop}, {@code trim} and {@code caption} (all
 * optional).
 * <li>STICKER: {@code sticker}.
 * <li>TEXT: {@code text}, {@code font}, {@code fontSize}, {@code color}.
 * </ul>
 */
public record AlbumElementDto(
        @NotNull(message = "Element id is required")
        @Pattern(regexp = AlbumFormats.ID, message = "Invalid element id")
        String id,

        @NotNull(message = "Element kind is required")
        Kind kind,

        @NotNull(message = "x is required")
        @DecimalMin(value = "-2400", message = "x is too small") @DecimalMax(value = "2400", message = "x is too large")
        Double x,

        @NotNull(message = "y is required")
        @DecimalMin(value = "-2400", message = "y is too small") @DecimalMax(value = "2400", message = "y is too large")
        Double y,

        @NotNull(message = "Width is required")
        @DecimalMin(value = "10", message = "Width is too small")
        @DecimalMax(value = "2400", message = "Width is too large")
        Double width,

        @NotNull(message = "Height is required")
        @DecimalMin(value = "10", message = "Height is too small")
        @DecimalMax(value = "2400", message = "Height is too large")
        Double height,

        @NotNull(message = "Rotation is required")
        @DecimalMin(value = "-360", message = "Rotation must be between -360 and 360")
        @DecimalMax(value = "360", message = "Rotation must be between -360 and 360")
        Double rotation,

        UUID mediaId,

        @Valid
        Frame frame,

        @Valid
        Crop crop,

        @Valid
        Trim trim,

        @Size(max = 200, message = "Captions can have at most 200 characters")
        String caption,

        @Pattern(regexp = AlbumFormats.STICKER, message = "Invalid sticker")
        String sticker,

        @Size(max = 500, message = "Text can have at most 500 characters")
        String text,

        @Pattern(regexp = AlbumFormats.NAME, message = "Invalid font")
        String font,

        @DecimalMin(value = "8", message = "Text is too small") @DecimalMax(value = "300", message = "Text is too large")
        Double fontSize,

        @Pattern(regexp = AlbumFormats.COLOR, message = "Colours must look like #a1b2c3")
        String color) {

    public enum Kind { MEDIA, STICKER, TEXT }

    /** {@code style}: a frame the client draws, in {@code color}, {@code width} units wide. */
    public record Frame(
            @NotNull(message = "Frame style is required")
            @Pattern(regexp = AlbumFormats.NAME, message = "Invalid frame style")
            String style,

            @NotNull(message = "Frame colour is required")
            @Pattern(regexp = AlbumFormats.COLOR, message = "Colours must look like #a1b2c3")
            String color,

            @NotNull(message = "Frame width is required")
            @DecimalMin(value = "0", message = "Frames can't be narrower than 0")
            @DecimalMax(value = "80", message = "Frames can be at most 80 wide")
            Double width) { }

    /**
     * Which part of the picture shows in the frame, null for the middle at its smallest. The picture always fills the
     * frame; {@code zoom} enlarges it from there, and {@code x}/{@code y} say how far across what sticks out the frame
     * lies: 0 shows the left/upper edge, 1 the right/lower one.
     */
    public record Crop(
            @NotNull(message = "Crop x is required")
            @DecimalMin(value = "0", message = "Crop x must be between 0 and 1")
            @DecimalMax(value = "1", message = "Crop x must be between 0 and 1")
            Double x,

            @NotNull(message = "Crop y is required")
            @DecimalMin(value = "0", message = "Crop y must be between 0 and 1")
            @DecimalMax(value = "1", message = "Crop y must be between 0 and 1")
            Double y,

            @NotNull(message = "Zoom is required")
            @DecimalMin(value = "1", message = "Zoom must be between 1 and 5")
            @DecimalMax(value = "5", message = "Zoom must be between 1 and 5")
            Double zoom) { }

    /** The part of a video that plays in the album, in milliseconds from its start; null for all of it. */
    public record Trim(
            @NotNull(message = "The start of the part is required")
            @Min(value = 0, message = "A part can't start before the video")
            Long startMs,

            @NotNull(message = "The end of the part is required")
            Long endMs) {

        /** Shorter ones would only flicker. */
        public static final long MIN_LENGTH_MS = 500;
    }
}

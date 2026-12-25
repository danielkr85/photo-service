package com.narvalo.photoservice.dto.album;

/**
 * What album values may look like. Names of themes, frames, patterns, animations, stickers and tunes are the client's business;
 * the service only makes sure they are harmless words (they end up in CSS classes and file paths).
 */
public final class AlbumFormats {

    public static final String NAME = "[a-z0-9][a-z0-9-]{0,39}";
    /** "theme/sticker". */
    public static final String STICKER = NAME + "/" + NAME;
    public static final String COLOR = "#[0-9a-f]{6}";
    public static final String ID = "[A-Za-z0-9-]{1,40}";

    /** A page is this many units wide and high; positions and sizes are in these units. */
    public static final int PAGE_WIDTH = 1200;
    public static final int PAGE_HEIGHT = 900;

    private AlbumFormats() {}
}

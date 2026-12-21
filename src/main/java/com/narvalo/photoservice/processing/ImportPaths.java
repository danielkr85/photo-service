package com.narvalo.photoservice.processing;

import java.nio.file.Path;

/** Keeps server-side scans and imports inside the configured import root. */
public final class ImportPaths {

    private ImportPaths() {}

    /**
     * {@code root.resolve(relative)}, normalized, if it stays below {@code importRoot}; otherwise an
     * IllegalArgumentException. Symbolic links are not followed out of the root by the scanner.
     */
    public static Path resolve(Path importRoot, String root, String relative) {
        Path base = importRoot.toAbsolutePath().normalize();
        Path dir = Path.of(root).toAbsolutePath().normalize();
        Path file = relative == null ? dir : dir.resolve(relative).normalize();
        if (!dir.startsWith(base) || !file.startsWith(dir)) {
            throw new IllegalArgumentException("Scans can only read below " + base);
        }
        return file;
    }
}

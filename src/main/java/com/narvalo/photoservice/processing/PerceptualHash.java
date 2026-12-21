package com.narvalo.photoservice.processing;

import java.awt.image.BufferedImage;

/**
 * Difference hash (dHash): the picture is averaged down to 9×8 grey cells and each bit says whether a cell is
 * brighter than its right neighbour. Resized or re-compressed copies of a photo differ in only a few bits.
 */
public final class PerceptualHash {

    private static final int COLUMNS = 9;
    private static final int ROWS = 8;

    private PerceptualHash() {}

    /** The hash, or null for pictures without enough structure to compare (blank pages, plain gradients). */
    public static Long of(BufferedImage image) {
        if (image.getWidth() < COLUMNS || image.getHeight() < ROWS) {
            return null;
        }
        double[][] cells = new double[ROWS][COLUMNS];
        for (int row = 0; row < ROWS; row++) {
            for (int column = 0; column < COLUMNS; column++) {
                cells[row][column] = average(image, column, row);
            }
        }
        long hash = 0;
        for (int row = 0; row < ROWS; row++) {
            for (int column = 0; column < COLUMNS - 1; column++) {
                hash = hash << 1 | (cells[row][column] > cells[row][column + 1] ? 1 : 0);
            }
        }
        int ones = Long.bitCount(hash);
        return ones < 4 || ones > 60 ? null : hash;
    }

    /** How many of the 64 bits differ: 0 = same picture, about 32 = unrelated. */
    public static int distance(long a, long b) {
        return Long.bitCount(a ^ b);
    }

    private static double average(BufferedImage image, int column, int row) {
        int x0 = column * image.getWidth() / COLUMNS;
        int x1 = (column + 1) * image.getWidth() / COLUMNS;
        int y0 = row * image.getHeight() / ROWS;
        int y1 = (row + 1) * image.getHeight() / ROWS;
        double sum = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                int rgb = image.getRGB(x, y);
                sum += 0.299 * (rgb >> 16 & 0xff) + 0.587 * (rgb >> 8 & 0xff) + 0.114 * (rgb & 0xff);
            }
        }
        return sum / ((long) (x1 - x0) * (y1 - y0));
    }
}

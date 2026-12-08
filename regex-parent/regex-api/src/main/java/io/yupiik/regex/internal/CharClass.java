/*
 * Copyright (c) 2020 - present - Yupiik SAS - https://www.yupiik.com
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance
 * with the License.  You may obtain a copy of the License at
 *
 *  http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied.  See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package io.yupiik.regex.internal;

/**
 * Compact membership test for the ASCII part of a character class.
 * <p>
 * A bitmap covers the code points {@code 0..127} in two {@code long} values, bit {@code c}
 * of {@code bitmap[c >> 6]} telling if {@code c} belongs to the class. Generated code tests
 * the common case with no allocation and falls back to a predicate for the rest.
 * <p>
 * This class is part of the generated code support, it is not meant to be used directly.
 */
public final class CharClass {
    /** Number of characters a bitmap can represent. */
    public static final int ASCII_SIZE = 128;
    /** Number of {@code long} values of a bitmap. */
    public static final int BITMAP_SIZE = 2;

    private CharClass() {
        // no instantiation
    }

    /**
     * @param bitmap a bitmap of {@link #BITMAP_SIZE} values.
     * @param codePoint the code point to test.
     * @return {@code true} if the code point is in the class, {@code false} if it is not or
     * if it is out of the bitmap range.
     */
    public static boolean in(final long[] bitmap, final int codePoint) {
        return codePoint >= 0 && codePoint < ASCII_SIZE && (bitmap[codePoint >> 6] & (1L << codePoint)) != 0;
    }

    /**
     * @param values the code points, or pairs of {@code [start, end]} ranges, to add.
     * @return a new bitmap.
     */
    public static long[] of(final int... values) {
        final var bitmap = new long[BITMAP_SIZE];
        for (var i = 0; i < values.length; i += 2) {
            final var start = values[i];
            final var end = i + 1 < values.length ? values[i + 1] : start;
            for (var c = Math.max(0, start); c <= Math.min(ASCII_SIZE - 1, end); c++) {
                bitmap[c >> 6] |= 1L << c;
            }
        }
        return bitmap;
    }

    /**
     * @param chars the characters to add.
     * @return a new bitmap.
     */
    public static long[] of(final String chars) {
        final var bitmap = new long[BITMAP_SIZE];
        for (var i = 0; i < chars.length(); i++) {
            add(bitmap, chars.charAt(i));
        }
        return bitmap;
    }

    /**
     * @param bitmap the bitmap to update.
     * @param chars the characters to add.
     * @return the bitmap, for chaining.
     */
    public static long[] add(final long[] bitmap, final String chars) {
        for (var i = 0; i < chars.length(); i++) {
            add(bitmap, chars.charAt(i));
        }
        return bitmap;
    }

    /**
     * @param bitmap the bitmap to update.
     * @param codePoint the code point to add.
     * @return the bitmap, for chaining.
     */
    public static long[] add(final long[] bitmap, final int codePoint) {
        if (codePoint >= 0 && codePoint < ASCII_SIZE) {
            bitmap[codePoint >> 6] |= 1L << codePoint;
        }
        return bitmap;
    }

    /**
     * @param left a bitmap.
     * @param right another bitmap.
     * @return a new bitmap of the union.
     */
    public static long[] union(final long[] left, final long[] right) {
        return new long[] {left[0] | right[0], left[1] | right[1]};
    }

    /**
     * @param bitmap a bitmap.
     * @return a new bitmap of the complement over {@code 0..127}.
     */
    public static long[] negate(final long[] bitmap) {
        return new long[] {~bitmap[0], ~bitmap[1]};
    }

    /**
     * @param bitmap a bitmap.
     * @return a Java source literal for this bitmap, used by the generator for readability.
     */
    public static String literal(final long[] bitmap) {
        return "new long[]{" + bitmap[0] + "L, " + bitmap[1] + "L}";
    }

    /**
     * @param bitmap a bitmap.
     * @return the characters of the bitmap as a string, mostly for debugging.
     */
    public static String toString(final long[] bitmap) {
        final var out = new StringBuilder(ASCII_SIZE);
        for (var c = 0; c < ASCII_SIZE; c++) {
            if (in(bitmap, c)) {
                out.append((char) c);
            }
        }
        return out.toString();
    }

    @Override
    public String toString() {
        return "CharClass";
    }
}

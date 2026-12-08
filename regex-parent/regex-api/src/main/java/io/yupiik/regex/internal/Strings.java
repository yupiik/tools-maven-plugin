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
 * Character sequence operations the generated code needs and which {@link CharSequence}
 * does not provide.
 * <p>
 * This class is part of the generated code support, it is not meant to be used directly.
 */
public final class Strings {
    private Strings() {
        // no instantiation
    }

    /**
     * @param input  the input to compare.
     * @param from   the first index of {@code input} to compare.
     * @param other  the other sequence.
     * @param otherFrom the first index of {@code other} to compare.
     * @param otherTo   the end index of {@code other}, exclusive.
     * @return {@code true} if the region of {@code input} starts with the region of {@code other}.
     */
    public static boolean regionEquals(
            final CharSequence input,
            final int from,
            final CharSequence other,
            final int otherFrom,
            final int otherTo) {
        if (otherFrom < 0 || otherTo < otherFrom) {
            return false;
        }
        final var length = otherTo - otherFrom;
        if (from < 0 || from + length > input.length()) {
            return false;
        }
        for (var i = 0; i < length; i++) {
            if (input.charAt(from + i) != other.charAt(otherFrom + i)) {
                return false;
            }
        }
        return true;
    }

    /**
     * @param input the input to search.
     * @param from  the first index to consider.
     * @param to    the last index to consider, exclusive.
     * @param literal the literal to find.
     * @return the index of the first occurrence in {@code [from, to)}, or {@code -1}.
     */
    public static int indexOf(final CharSequence input, final int from, final int to, final String literal) {
        final var length = literal.length();
        if (length == 0) {
            return from <= to ? from : -1;
        }
        final var last = to - length;
        if (from > last) {
            return -1;
        }
        if (input instanceof String string && from >= 0 && to <= string.length()) {
            final var found = string.indexOf(literal, from);
            return found > last ? -1 : found;
        }
        final var first = literal.charAt(0);
        for (var i = from; i <= last; i++) {
            if (input.charAt(i) == first) {
                var matched = true;
                for (var j = 1; j < length; j++) {
                    if (input.charAt(i + j) != literal.charAt(j)) {
                        matched = false;
                        break;
                    }
                }
                if (matched) {
                    return i;
                }
            }
        }
        return -1;
    }

    /**
     * @param input the input to compare.
     * @param from  the first index of {@code input}.
     * @param other the other sequence.
     * @return {@code true} if the region of {@code input} equals the whole other sequence.
     */
    public static boolean regionEquals(final CharSequence input, final int from, final CharSequence other) {
        return regionEquals(input, from, other, 0, other.length());
    }

    /**
     * @param input the input to test.
     * @param from  the index to read.
     * @return the code point at this index, or {@code -1} if the index is out of bounds.
     */
    public static int codePointAt(final CharSequence input, final int from) {
        return from < 0 || from >= input.length() ? -1 : Character.codePointAt(input, from);
    }

    /**
     * @param codePoint the code point to write.
     * @return the number of {@code char} values it occupies.
     */
    public static int charCount(final int codePoint) {
        return Character.charCount(codePoint);
    }
}

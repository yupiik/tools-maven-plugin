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
 * Character helpers shared by generated matching code.
 * This class is part of the generated code support, it is not meant to be used directly.
 */
public final class MatchSupport {
    private MatchSupport() {
        // no instantiation
    }

    public static int codePointAt(final CharSequence in, final int pos, final int end) {
        final var first = in.charAt(pos);
        if (Character.isHighSurrogate(first) && pos + 1 < end && Character.isLowSurrogate(in.charAt(pos + 1))) {
            return Character.toCodePoint(first, in.charAt(pos + 1));
        }
        return first;
    }

    public static int backward(final CharSequence in, final int position, final int count) {
        var cursor = position;
        for (var i = 0; i < count && cursor > 0; i++) {
            cursor -= Character.charCount(Character.codePointBefore(in, cursor));
        }
        return cursor;
    }

    public static boolean isLineTerminator(final int c) {
        return c == '\n' || c == '\r' || c == 0x85 || c == 0x2028 || c == 0x2029;
    }

    public static boolean isVerticalSpace(final int c) {
        return isLineTerminator(c) || c == 0x0B || c == 0x0C;
    }

    public static boolean isSpaceSeparator(final int c) {
        return Character.getType(c) == Character.SPACE_SEPARATOR;
    }

    public static boolean isAsciiSpace(final int c) {
        return c == ' ' || c == '\t' || c == '\n' || c == 0x0B || c == '\f' || c == '\r';
    }

    public static boolean isAsciiWord(final int c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') || c == '_';
    }

    public static boolean isUnicodeWord(final int c) {
        if (c >= 0 && c < 128) {
            return isAsciiWord(c);
        }
        final var type = Character.getType(c);
        return Character.isAlphabetic(c)
                || Character.isDigit(c)
                || type == Character.NON_SPACING_MARK
                || type == Character.COMBINING_SPACING_MARK
                || type == Character.ENCLOSING_MARK
                || type == Character.CONNECTOR_PUNCTUATION
                || c == 0x200C
                || c == 0x200D;
    }

    public static boolean isUnicodeSpace(final int c) {
        return c >= 9 && c <= 13 || c == 0x85 || Character.isSpaceChar(c);
    }

    public static boolean boundaryWordAt(
            final CharSequence in, final int index, final int start, final int end, final boolean unicode) {
        var cp = codePointAt(in, index, end);
        if (unicode) {
            return isUnicodeWord(cp);
        }
        if (boundaryWord(cp)) {
            return true;
        }
        if (Character.getType(cp) != Character.NON_SPACING_MARK) {
            return false;
        }
        var cursor = index;
        while (cursor > start) {
            cp = Character.codePointBefore(in, cursor);
            if (Character.getType(cp) != Character.NON_SPACING_MARK) {
                return Character.isLetterOrDigit(cp);
            }
            cursor -= Character.charCount(cp);
        }
        return false;
    }

    private static boolean boundaryWord(final int c) {
        // The JDK changed default word boundaries to ASCII in Java 19.
        return Runtime.version().feature() >= 19 ? isAsciiWord(c) : Character.isLetterOrDigit(c) || c == '_';
    }

    /**
     * @param text the text being matched.
     * @param pos  the position to test.
     * @param end  the end of the region.
     * @return {@code true} if only a final line terminator remains.
     */
    public static boolean beforeFinalTerminator(
            final CharSequence text, final int pos, final int end, final boolean unix) {
        if (pos == end) {
            return true;
        }
        if (pos + 1 == end) {
            final var c = text.charAt(pos);
            return (unix ? c == '\n' : isLineTerminator(c))
                    && (unix || c != '\n' || pos == 0 || text.charAt(pos - 1) != '\r');
        }
        return !unix && pos + 2 == end && text.charAt(pos) == '\r' && text.charAt(pos + 1) == '\n';
    }
}

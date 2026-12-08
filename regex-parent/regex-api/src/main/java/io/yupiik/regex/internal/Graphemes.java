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

import java.text.BreakIterator;
import java.text.CharacterIterator;
import java.util.Locale;
import java.util.Objects;
import java.util.function.IntPredicate;

/**
 * Extended grapheme clusters for generated code using the host JDK's character
 * break iterator. Requires Java 21 or later for extended grapheme segmentation;
 * no Unicode tables, reflective access or runtime regex engine are used here.
 * Segmentation follows the running JDK rather than a fixed Unicode version.
 * All offsets are UTF-16 indices, with hard region bounds including surrogate edges.
 */
public final class Graphemes {
    private static final int UNKNOWN = -1;
    private static final int OTHER = 0;
    private static final int EXTEND = 1;
    private static final int ZWJ = 2;
    private static final int RI = 3;
    private static final int PICTOGRAPHIC = 4;
    private static final int CONTROL = 5;

    private Graphemes() {
        // no instantiation
    }

    /**
     * Consumes one extended grapheme cluster, treating {@code start} as a fresh start
     * of text even when it lies inside a cluster of the original input. No context
     * before start is consulted (including regional-indicator parity or emoji ZWJ context).
     * A surrogate pair is combined only if both code units lie in {@code [start, end)}.
     *
     * @param input input sequence, not null and not mutated during the call.
     * @param start inclusive cluster start.
     * @param end exclusive hard input limit.
     * @return the exclusive cluster end, strictly greater than start unless start == end,
     * in which case end is returned.
     * @throws IndexOutOfBoundsException unless {@code 0 <= start <= end <= input.length()}.
     * @throws UnsupportedOperationException on Java versions before 21, including for empty input.
     */
    public static int nextBoundary(final CharSequence input, final int start, final int end) {
        requireSupported();
        Objects.checkFromToIndex(start, end, input.length());
        if (start == end) {
            return end;
        }
        final var first = codePointAt(input, start, end);
        var offset = start + Character.charCount(first);
        if (first == '\r') {
            return offset < end && input.charAt(offset) == '\n' ? offset + 1 : offset;
        }
        // Two ASCII characters cannot join, except CRLF handled above.
        // Avoid the general state machine for the overwhelmingly common case.
        if (first < 0x7f && (first < 0x20 || offset == end || input.charAt(offset) < 0x7f)) {
            return offset;
        }
        var previous = simpleType(first);
        if (previous == CONTROL || offset == end) {
            return offset;
        }
        if (previous == UNKNOWN) {
            return fallbackBoundary(input, start, end);
        }
        // Match the host JDK's prefix flag, including intervening Extend/ZWJ.
        final var pictographic = previous == PICTOGRAPHIC;
        var regionalIndicators = previous == RI ? 1 : 0;
        while (offset < end) {
            final var cp = codePointAt(input, offset, end);
            final var next = simpleType(cp);
            if (next == UNKNOWN) {
                // In particular, do not guess at Prepend, Hangul, spacing-mark
                // exceptions or Indic conjunct properties from general categories.
                return fallbackBoundary(input, start, end);
            }
            if (next == CONTROL
                    || !(next == EXTEND
                            || next == ZWJ
                            || pictographic && previous == ZWJ && next == PICTOGRAPHIC
                            || previous == RI && next == RI && (regionalIndicators & 1) != 0)) {
                return offset;
            }
            if (next == RI) {
                regionalIndicators++;
            }
            previous = next;
            offset += Character.charCount(cp);
        }
        return end;
    }

    /**
     * Tests a grapheme boundary in the independently segmented region {@code [start, end)}.
     * Both region edges are boundaries, including the sole edge of an empty region.
     * An index between the code units of a pair wholly within the region is not a boundary.
     * Context outside the region is ignored, even when an edge splits a surrogate pair.
     * Unlike nextBoundary, this operation preserves context from the region start to index.
     *
     * @param input input sequence, not null and not mutated during the call.
     * @param index UTF-16 position to test, in [start, end].
     * @param start inclusive hard region start.
     * @param end exclusive hard region end.
     * @return whether index is a boundary.
     * @throws IndexOutOfBoundsException for invalid region bounds or index outside the region.
     * @throws UnsupportedOperationException on Java versions before 21, including for empty input.
     */
    public static boolean isBoundary(final CharSequence input, final int index, final int start, final int end) {
        requireSupported();
        Objects.checkFromToIndex(start, end, input.length());
        if (index < start || index > end) {
            throw new IndexOutOfBoundsException("Index " + index + " outside [" + start + ", " + end + "]");
        }
        return index == start || index == end || iterator(input, start, end).isBoundary(index);
    }

    private static BreakIterator iterator(final CharSequence input, final int start, final int end) {
        final var iterator = BreakIterator.getCharacterInstance(Locale.ROOT);
        iterator.setText(new RegionIterator(input, start, end, start));
        return iterator;
    }

    private static int codePointAt(final CharSequence input, final int offset, final int end) {
        final var first = input.charAt(offset);
        if (Character.isHighSurrogate(first) && offset + 1 < end) {
            final var second = input.charAt(offset + 1);
            if (Character.isLowSurrogate(second)) {
                return Character.toCodePoint(first, second);
            }
        }
        return first;
    }

    // This is deliberately not a general Grapheme_Cluster_Break classifier.
    // General categories suffice for nonspacing/enclosing marks, but NOT for
    // spacing marks, format characters, modifier letters or arbitrary letters.
    // Only the Latin and CJK letter subsets bypass the JDK in that case.
    private static int simpleType(final int cp) {
        if (cp < 0x7f) {
            return cp < 0x20 ? CONTROL : OTHER;
        }
        if (cp == 0x200d) { // ZWJ is a structural character, not a property table.
            return ZWJ;
        }
        if (cp >= 0x1f1e6 && cp <= 0x1f1ff) { // The 26 regional-indicator letters.
            return RI;
        }
        if (Emoji.PICTOGRAPHIC.test(cp)) {
            return PICTOGRAPHIC;
        }
        return switch (Character.getType(cp)) {
            case Character.NON_SPACING_MARK, Character.ENCLOSING_MARK -> EXTEND;
            case Character.CONTROL, Character.SURROGATE, Character.LINE_SEPARATOR, Character.PARAGRAPH_SEPARATOR ->
                CONTROL;
            case Character.UPPERCASE_LETTER,
                    Character.LOWERCASE_LETTER,
                    Character.TITLECASE_LETTER,
                    Character.OTHER_LETTER ->
                Character.isIdeographic(cp)
                        ? OTHER
                        : switch (Character.UnicodeScript.of(cp)) {
                            case LATIN, HIRAGANA, KATAKANA -> OTHER;
                            default -> UNKNOWN;
                        };
            case Character.MODIFIER_SYMBOL -> Emoji.MODIFIER.test(cp) ? EXTEND : OTHER;
            case Character.SPACE_SEPARATOR,
                    Character.DECIMAL_DIGIT_NUMBER,
                    Character.LETTER_NUMBER,
                    Character.OTHER_NUMBER,
                    Character.CONNECTOR_PUNCTUATION,
                    Character.DASH_PUNCTUATION,
                    Character.START_PUNCTUATION,
                    Character.END_PUNCTUATION,
                    Character.INITIAL_QUOTE_PUNCTUATION,
                    Character.FINAL_QUOTE_PUNCTUATION,
                    Character.OTHER_PUNCTUATION,
                    Character.MATH_SYMBOL,
                    Character.CURRENCY_SYMBOL,
                    Character.OTHER_SYMBOL -> OTHER;
            default -> UNKNOWN;
        };
    }

    private static int fallbackBoundary(final CharSequence input, final int start, final int end) {
        // setText on recent JDKs eagerly segments its entire region. Give it a
        // geometrically growing prefix instead of the remaining input for every
        // cluster. An internal boundary is final: extended grapheme rules do not
        // depend on text after the code point to the right of that boundary.
        // Never split a pair at an artificial edge (it could become an Extend).
        final var iterator = BreakIterator.getCharacterInstance(Locale.ROOT);
        var size = Math.min(32, end - start);
        while (true) {
            var limit = start + size;
            if (limit < end
                    && Character.isHighSurrogate(input.charAt(limit - 1))
                    && Character.isLowSurrogate(input.charAt(limit))) {
                limit--;
            }
            iterator.setText(new RegionIterator(input, start, limit, start));
            final var boundary = iterator.next();
            if (boundary < limit || limit == end) {
                return boundary;
            }
            size += Math.min(size, end - start - size);
        }
    }

    private static final class Emoji {
        private static final IntPredicate PICTOGRAPHIC = EmojiProperties.of("EXTENDED_PICTOGRAPHIC");
        private static final IntPredicate MODIFIER = EmojiProperties.of("EMOJI_MODIFIER");
    }

    private static void requireSupported() {
        if (Runtime.version().feature() < 21) {
            throw new UnsupportedOperationException("Grapheme matching requires Java 21 or later");
        }
    }

    // Present only the region to the JDK, without copying or reading outside it.
    private static final class RegionIterator implements CharacterIterator {
        private final CharSequence input;
        private final int start;
        private final int end;
        private int index;

        private RegionIterator(final CharSequence input, final int start, final int end, final int index) {
            this.input = input;
            this.start = start;
            this.end = end;
            this.index = index;
        }

        @Override
        public char first() {
            index = start;
            return current();
        }

        @Override
        public char last() {
            index = end == start ? end : end - 1;
            return current();
        }

        @Override
        public char current() {
            return index < end ? input.charAt(index) : DONE;
        }

        @Override
        public char next() {
            if (index < end) {
                index++;
            }
            return current();
        }

        @Override
        public char previous() {
            if (index == start) {
                return DONE;
            }
            index--;
            return current();
        }

        @Override
        public char setIndex(final int position) {
            if (position < start || position > end) {
                throw new IllegalArgumentException("Index " + position + " outside [" + start + ", " + end + "]");
            }
            index = position;
            return current();
        }

        @Override
        public int getBeginIndex() {
            return start;
        }

        @Override
        public int getEndIndex() {
            return end;
        }

        @Override
        public int getIndex() {
            return index;
        }

        @Override
        public Object clone() {
            return new RegionIterator(input, start, end, index);
        }
    }
}

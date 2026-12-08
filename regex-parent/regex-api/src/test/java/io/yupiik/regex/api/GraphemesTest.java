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
package io.yupiik.regex.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.yupiik.regex.internal.Graphemes;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Random;
import java.util.StringTokenizer;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;

class GraphemesTest {
    private static final Pattern CLUSTER = Pattern.compile("\\X");
    private static final Pattern BOUNDARY = Pattern.compile("\\b{g}");
    private static final List<String> COMMON = List.of(
            "",
            "abc",
            "\r\n\r\n",
            "a\r\n\u0301b",
            "\u0301\u0308a\u0301\u0308b",
            "a\u0000\u0301\u0001b\u2028\u0308c",
            "\u0600a\u0301b",
            "\u0600\r\n\u0301",
            "\u0915\u093e\u0903b",
            "\u0301\u093e\u0600a",
            "\u1100\u1161\u11a8\u11a9b",
            "\u1100\u1101\u1161\u1162\u11a8\u11a9",
            "\uac00\u11a8\uac01\u11a8",
            "\ua960\ud7b0\ud7cb",
            "1\ufe0f\u20e3#\ufe0f\u20e3*\u20e3",
            "\ud83d\udc68\u200d\ud83d\udc69\u200d\ud83d\udc67\u200d\ud83d\udc66",
            "\ud83d\udc69\ud83c\udffd\u200d\ud83d\udcbb!",
            "\ud83c\udff3\ufe0f\u200d\ud83c\udf08",
            "\u2764\ufe0f\u200d\ud83d\udd25",
            "\ud83d\udc4d\ud83c\udffb\ud83c\udfff",
            "\ud83c\udde6\ud83c\udde7\ud83c\udde8\ud83c\udde9\ud83c\uddea",
            "\ud83c\udde6\ud83c\udde7\u0301\ud83c\udde8\ud83c\udde9",
            "\ud83d\udc69\u0301\u0308\u200d\ud83d\udc69\u200d\ud83d\udc67",
            "a\u200d\ud83d\udc69",
            "\ud83d\udc69\u200d\u0301\ud83d\udc69",
            "\ud83c\udff4\udb40\udc67\udb40\udc62\udb40\udc7f",
            "\u200c\u200d\ufe0f\u0301a");

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void commonCorpusMatchesJdkClustersAndBoundaries() {
        for (final var text : COMMON) {
            // Deliberately use a non-String CharSequence as well.
            compareJdk(new StringBuilder(text));
            compareJdk(text);
        }
        compareJdk(String.join("", COMMON));
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void arbitraryClusterStartsMatchJdkEvenInsideExistingClusters() {
        for (final var text : COMMON) {
            for (var start = 0; start < text.length(); start++) {
                final var oracle = CLUSTER.matcher(text).region(start, text.length());
                assertTrue(oracle.lookingAt());
                assertEquals(
                        oracle.end(),
                        Graphemes.nextBoundary(text, start, text.length()),
                        "arbitrary start " + start + " in " + points(text));
            }
        }
        final var flags = "\ud83c\udde6\ud83c\udde7\ud83c\udde8\ud83c\udde9";
        assertFalse(Graphemes.isBoundary(flags, 2, 0, flags.length()));
        assertEquals(6, Graphemes.nextBoundary(flags, 2, flags.length()), "RI parity restarts at start");
        assertTrue(Graphemes.isBoundary(flags, 4, 0, flags.length()));
        assertFalse(Graphemes.isBoundary(flags, 4, 2, flags.length()), "region has different RI parity");
        final var family = "\ud83d\udc69\u200d\ud83d\udc67";
        assertFalse(Graphemes.isBoundary(family, 3, 0, family.length()));
        assertEquals(3, Graphemes.nextBoundary(family, 2, family.length()), "ZWJ alone has no EP prefix");
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void hardRegionsAndSurrogateEdges() {
        for (final var text : COMMON) {
            final var wrapped = "\ud83c\udde6\u0600" + text + "\u0301\ud83c\udde7";
            final var start = 3;
            final var end = start + text.length();
            final var expectedBoundaries = jdkBoundaries(text);
            for (var index = 0; index <= text.length(); index++) {
                assertEquals(
                        expectedBoundaries.contains(index),
                        Graphemes.isBoundary(wrapped, start + index, start, end),
                        "region index " + index + " in " + points(text));
                final var suffix = text.substring(index);
                final var oracle = CLUSTER.matcher(suffix);
                final var consumed = oracle.find() ? oracle.end() : 0;
                assertEquals(start + index + consumed, Graphemes.nextBoundary(wrapped, start + index, end));
            }
        }
        final var pair = "\ud83d\udc69\u0301";
        assertEquals(1, Graphemes.nextBoundary(pair, 0, 1), "must not read the low surrogate past end");
        assertTrue(Graphemes.isBoundary(pair, 1, 0, 1));
        assertTrue(Graphemes.isBoundary(pair, 1, 1, 3));
        assertFalse(Graphemes.isBoundary(pair, 1, 0, 3));
        assertEquals(2, Graphemes.nextBoundary(pair, 1, 3), "isolated low surrogate is Control");
        final var malformed = "\ud800a\udc00\u0301\ud800";
        assertEquals(List.of(0, 1, 2, 3, 4, 5), boundaries(malformed));
        compareJdk(malformed);
        assertEquals(0, Graphemes.nextBoundary("", 0, 0));
        assertTrue(Graphemes.isBoundary("", 0, 0, 0));
        assertTrue(Graphemes.isBoundary("abc", 1, 1, 1));
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void unicode13RegressionVectors() throws IOException {
        final var resource = Objects.requireNonNull(getClass().getResourceAsStream("GraphemeBreakTest-13.0.0.txt"));
        var cases = 0;
        try (final var reader = new BufferedReader(new InputStreamReader(resource, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                final var hash = line.indexOf('#');
                final var tokens = new StringTokenizer(hash < 0 ? line : line.substring(0, hash));
                if (!tokens.hasMoreTokens()) {
                    continue;
                }
                final var text = new StringBuilder();
                final var expected = new ArrayList<Integer>();
                while (tokens.hasMoreTokens()) {
                    final var token = tokens.nextToken();
                    if ("\u00f7".equals(token)) {
                        expected.add(text.length());
                    } else if (!"\u00d7".equals(token)) {
                        text.appendCodePoint(Integer.parseInt(token, 16));
                    }
                }
                assertEquals(expected, boundaries(text), line);
                for (var index = 0; index <= text.length(); index++) {
                    assertEquals(
                            expected.contains(index),
                            Graphemes.isBoundary(text, index, 0, text.length()),
                            "index " + index + ": " + line);
                }
                cases++;
            }
        }
        assertEquals(602, cases, "all official Unicode 13 vectors were read");
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void controlPrecedenceAndNonEmojiZwj() {
        assertEquals(List.of(0, 1, 3, 4), boundaries("\u0600\r\n\u0301"));
        assertEquals(List.of(0, 1, 2, 3, 4), boundaries("\ud800\u0301\udc00\u0301"));
        assertEquals(List.of(0, 2, 4), boundaries("a\u200d\ud83d\udc69"));
        assertEquals(List.of(0, 4, 6), boundaries("\ud83d\udc69\u200d\u0301\ud83d\udc69"));
        // Property assignments follow the host JDK, not a bundled Unicode 13 table.
        compareJdk("\u0600\ud83d\udc69\u200d\ud83d\udc67");
        compareJdk("\u0915\u094d\u0915");
        compareJdk("a\u1ac1");
        assertEquals(List.of(0, 2), boundaries("a\u1ac1"), "Unicode 14 Extend assignment is recognized");
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void invalidBoundsAreRejected() {
        assertThrows(NullPointerException.class, () -> Graphemes.nextBoundary(null, 0, 0));
        assertThrows(NullPointerException.class, () -> Graphemes.isBoundary(null, 0, 0, 0));
        for (final var region : List.of(new int[] {-1, 1}, new int[] {2, 1}, new int[] {0, 4})) {
            assertThrows(IndexOutOfBoundsException.class, () -> Graphemes.nextBoundary("abc", region[0], region[1]));
            assertThrows(IndexOutOfBoundsException.class, () -> Graphemes.isBoundary("abc", 1, region[0], region[1]));
        }
        assertThrows(IndexOutOfBoundsException.class, () -> Graphemes.isBoundary("abc", 0, 1, 2));
        assertThrows(IndexOutOfBoundsException.class, () -> Graphemes.isBoundary("abc", 3, 1, 2));
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void zwjUsesExtendedPictographicRatherThanEmoji() {
        final var woman = "\ud83d\udc69";
        for (var digit = '0'; digit <= '9'; digit++) {
            final var text = digit + "\u200d" + woman;
            assertEquals(List.of(0, 2, 4), boundaries(text));
            assertTrue(Graphemes.isBoundary(text, 2, 0, text.length()));
        }
        final var pictographs = woman + "\u200d" + woman;
        assertEquals(List.of(0, 5), boundaries(pictographs));
        assertFalse(Graphemes.isBoundary(pictographs, 3, 0, pictographs.length()));
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void boundedInputDoesNotRequireStringCopiesOrOutsideContext() {
        final var text = "!\ud83d\udc69\u200d\ud83d\udc69!";
        final CharSequence input = new CharSequence() {
            @Override
            public int length() {
                return text.length();
            }

            @Override
            public char charAt(final int index) {
                assertTrue(index >= 1 && index < text.length() - 1, "must not read outside region");
                return text.charAt(index);
            }

            @Override
            public CharSequence subSequence(final int start, final int end) {
                throw new AssertionError("must not copy the region");
            }

            @Override
            public String toString() {
                throw new AssertionError("must not copy the input");
            }
        };
        final var end = text.length() - 1;
        assertEquals(end, Graphemes.nextBoundary(input, 1, end));
        assertFalse(Graphemes.isBoundary(input, 4, 1, end));
        assertTrue(Graphemes.isBoundary(input, end, 1, end));
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void allCommonRegionsMatchHostBreakIterator() {
        for (final var text : COMMON) {
            for (var start = 0; start <= text.length(); start++) {
                for (var end = start; end <= text.length(); end++) {
                    compareRegion(text, start, end);
                }
            }
        }
        for (final var text : List.of(
                "\ud800\ud800\udc00\udc00\u0301\udfff\udbff",
                "\u0378\u0301\uffff\u0301\ufffe\u200d",
                "\u102b\u102c\u1038\u1a61\uff9e\uff9f\u0e33\u0eb3",
                "\u0915\u094d\u0915\u094d\u0915")) {
            for (var start = 0; start <= text.length(); start++) {
                for (var end = start; end <= text.length(); end++) {
                    compareRegion(text, start, end);
                }
            }
        }
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void seededUnicodeAndMalformedRegionsMatchHostBreakIterator() {
        final var random = new Random(0x6772617068656d65L);
        final var interesting =
                String.join("", COMMON) + "\u102b\u102c\u1038\uff9e\uff9f\u0e33\u0eb3\uffff\ufffe\ud800\udfff";
        for (var sample = 0; sample < 3000; sample++) {
            final var text = new StringBuilder();
            for (var cp = 0; cp < 12; cp++) {
                switch (random.nextInt(3)) {
                    case 0 -> text.appendCodePoint(random.nextInt(Character.MAX_CODE_POINT + 1));
                    case 1 -> text.append(interesting.charAt(random.nextInt(interesting.length())));
                    default -> text.append((char) random.nextInt(0x10000));
                }
            }
            final var start = random.nextInt(text.length() + 1);
            final var end = start + random.nextInt(text.length() - start + 1);
            compareRegion(text.toString(), start, end);
            compareRegion(text.toString(), 0, text.length());
        }
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void assignedCodePointsMatchHostClassificationInJoiningContexts() {
        final var oracle = BreakIterator.getCharacterInstance(Locale.ROOT);
        for (var cp = 0; cp <= Character.MAX_CODE_POINT; cp++) {
            if (!Character.isDefined(cp)) {
                continue;
            }
            final var unit = new String(Character.toChars(cp));
            for (final var text : List.of(
                    unit + "a",
                    "a" + unit + "\u0301",
                    "\ud83d\udc69\u200d" + unit + "!",
                    unit + "\u200d\ud83d\udc69")) {
                oracle.setText(text);
                final var expected = oracle.next();
                final var actual = Graphemes.nextBoundary(text, 0, text.length());
                if (expected != actual) {
                    assertEquals(expected, actual, "U+" + Integer.toHexString(cp) + " in " + points(text));
                }
            }
        }
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void seededFastPathContextsMatchJdk() {
        final var random = new Random(0x5a574a52494cL);
        final var alphabet = new int[] {
            'a', '1', '\u00e9', '\u4e2d', '\r', '\n', 0, '\u0301', '\u20e3', '\ufe0f', 0x200d, 0x1f1e6, 0x1f1e7,
            0x1f469, 0x1f4bb, 0x1f3fd, 0x2764, 0xd800, 0xdc00, 0x0600, 0x093e, 0x094d, 0x0915
        };
        for (var sample = 0; sample < 1000; sample++) {
            final var text = new StringBuilder();
            for (var cp = 0; cp < 24; cp++) {
                text.appendCodePoint(alphabet[random.nextInt(alphabet.length)]);
            }
            compareJdk(text);
            final var start = random.nextInt(text.length() + 1);
            final var end = start + random.nextInt(text.length() - start + 1);
            compareRegion(text.toString(), start, end);
        }
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void fallbackWindowsDoNotIntroduceArtificialBoundaries() {
        for (final var length : List.of(30, 31, 32, 33, 62, 63, 64, 65, 1024)) {
            // Unknown initial letter forces fallback. The supplementary marks
            // straddle window edges and must never be treated as lone surrogates.
            for (final var suffix : List.of("\ud834\udd65", "\ud83c\udffb", "\u200d\ud83d\udc69")) {
                final var text = "\u03b1" + "\u0301".repeat(length) + suffix + "!";
                compareRegion(text, 0, text.length());
            }
            final var conjunct = "\u0915" + "\u094d\u0915".repeat(length) + "!";
            compareRegion(conjunct, 0, conjunct.length());
        }
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void clusterScanningHasLinearCharacterAccessCost() {
        final var common = "ASCII 0123\r\nCaf\u00e9 a\u0301\u0308 \u4e2d\u6587 \u304b\u306a\u30ab\u30ca "
                + "\ud83c\udde6\ud83c\udde7\ud83c\udde8 "
                + "\ud83d\udc69\ud83c\udffd\u200d\ud83d\udcbb "
                + "\ud83d\udc68\u200d\ud83d\udc69\u200d\ud83d\udc67!";
        for (final var repeats : List.of(1, 16, 256, 4096)) {
            assertLinearAccess(common.repeat(repeats), 8);
            // Uncertain scripts still use BreakIterator, but must not cause it
            // to rescan the entire remaining input for every small cluster.
            assertLinearAccess("\u0915\u093e\u03b1!".repeat(repeats), 256);
            assertLinearAccess("\u03b1" + "\u0301".repeat(repeats * 16) + "!", 32);
        }
    }

    private static void assertLinearAccess(final String text, final int factor) {
        final var accesses = new int[1];
        final CharSequence counted = new CharSequence() {
            @Override
            public int length() {
                return text.length();
            }

            @Override
            public char charAt(final int index) {
                assertTrue(++accesses[0] <= factor * text.length(), "linear character-access budget exceeded");
                return text.charAt(index);
            }

            @Override
            public CharSequence subSequence(final int start, final int end) {
                throw new AssertionError("must not copy the region");
            }

            @Override
            public String toString() {
                throw new AssertionError("must not copy the input");
            }
        };
        final var oracle = BreakIterator.getCharacterInstance(Locale.ROOT);
        oracle.setText(text);
        var offset = 0;
        while (offset < text.length()) {
            offset = Graphemes.nextBoundary(counted, offset, text.length());
            assertEquals(oracle.next(), offset);
        }
        assertEquals(BreakIterator.DONE, oracle.next());
    }

    private static void compareRegion(final String text, final int start, final int end) {
        final var oracle = BreakIterator.getCharacterInstance(Locale.ROOT);
        oracle.setText(text.substring(start, end));
        final var expected = oracle.next();
        final var consumed = expected == BreakIterator.DONE ? 0 : expected;
        assertEquals(
                start + consumed,
                Graphemes.nextBoundary(text, start, end),
                () -> "region [" + start + ", " + end + ") in " + points(text));
        for (var index = start; index <= end; index++) {
            assertEquals(oracle.isBoundary(index - start), Graphemes.isBoundary(text, index, start, end));
        }
    }

    @Test
    @EnabledForJreRange(max = JRE.JAVA_20)
    void unsupportedJdkRejectsBothOperationsIncludingEmptyInput() {
        for (final var text : List.of("", "a")) {
            final var next = assertThrows(
                    UnsupportedOperationException.class, () -> Graphemes.nextBoundary(text, 0, text.length()));
            assertEquals("Grapheme matching requires Java 21 or later", next.getMessage());
            final var boundary = assertThrows(
                    UnsupportedOperationException.class, () -> Graphemes.isBoundary(text, 0, 0, text.length()));
            assertEquals("Grapheme matching requires Java 21 or later", boundary.getMessage());
        }
    }

    private static void compareJdk(final CharSequence text) {
        final var expectedClusters = new ArrayList<Integer>();
        expectedClusters.add(0);
        final var oracle = CLUSTER.matcher(text);
        while (oracle.find()) {
            expectedClusters.add(oracle.end());
        }
        assertEquals(expectedClusters, boundaries(text), points(text));
        final var expectedBoundaries = jdkBoundaries(text);
        for (var index = 0; index <= text.length(); index++) {
            assertEquals(
                    expectedBoundaries.contains(index),
                    Graphemes.isBoundary(text, index, 0, text.length()),
                    "boundary " + index + " in " + points(text));
        }
    }

    private static List<Integer> jdkBoundaries(final CharSequence text) {
        final var result = new ArrayList<Integer>();
        final var oracle = BOUNDARY.matcher(text);
        while (oracle.find()) {
            result.add(oracle.start());
        }
        return result;
    }

    private static List<Integer> boundaries(final CharSequence text) {
        final var result = new ArrayList<Integer>();
        result.add(0);
        var offset = 0;
        while (offset < text.length()) {
            final var next = Graphemes.nextBoundary(text, offset, text.length());
            assertTrue(next > offset && next <= text.length(), "cluster must make bounded progress");
            offset = next;
            result.add(offset);
        }
        return result;
    }

    private static String points(final CharSequence text) {
        return text.codePoints().mapToObj(Integer::toHexString).toList().toString();
    }
}

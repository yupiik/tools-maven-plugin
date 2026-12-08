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
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.yupiik.regex.internal.MatchSupport;
import org.junit.jupiter.api.Test;

class MatchSupportTest {
    @Test
    void codePointsRespectRegionEndAndIsolatedSurrogates() {
        final var text = new StringBuilder("a\ud83d\ude00z");
        assertEquals('a', MatchSupport.codePointAt(text, 0, 4));
        assertEquals(0x1F600, MatchSupport.codePointAt(text, 1, 3));
        assertEquals(0xD83D, MatchSupport.codePointAt(text, 1, 2));
        assertEquals(0xDE00, MatchSupport.codePointAt(text, 2, 3));
        assertEquals(0xD800, MatchSupport.codePointAt("\ud800a", 0, 2));
        assertEquals(0xD800, MatchSupport.codePointAt("\ud800", 0, 1));
    }

    @Test
    void lineTerminatorsAndVerticalSpace() {
        for (final var cp : new int[] {'\n', '\r', 0x85, 0x2028, 0x2029}) {
            assertTrue(MatchSupport.isLineTerminator(cp));
            assertTrue(MatchSupport.isVerticalSpace(cp));
        }
        for (final var cp : new int[] {0x0B, 0x0C}) {
            assertTrue(MatchSupport.isVerticalSpace(cp));
            assertFalse(MatchSupport.isLineTerminator(cp));
        }
        assertFalse(MatchSupport.isVerticalSpace(' '));
        assertFalse(MatchSupport.isLineTerminator('a'));
    }

    @Test
    void finalTerminatorsRespectCrLfUnixModeAndRegionEnd() {
        for (final var cp : new int[] {'\n', '\r', 0x85, 0x2028, 0x2029}) {
            final var text = "a" + (char) cp + "b";
            assertTrue(MatchSupport.beforeFinalTerminator(text, 1, 2, false));
            assertEquals(cp == '\n', MatchSupport.beforeFinalTerminator(text, 1, 2, true));
            assertFalse(MatchSupport.beforeFinalTerminator(text, 1, 3, false));
        }
        assertTrue(MatchSupport.beforeFinalTerminator("a\r\n", 1, 3, false));
        assertFalse(MatchSupport.beforeFinalTerminator("a\r\n", 2, 3, false));
        assertFalse(MatchSupport.beforeFinalTerminator("a\r\n", 1, 3, true));
        assertTrue(MatchSupport.beforeFinalTerminator("a\r\n", 2, 3, true));
        assertTrue(MatchSupport.beforeFinalTerminator("\n", 0, 1, false));
        assertTrue(MatchSupport.beforeFinalTerminator("a\r\n", 1, 2, false));
        assertFalse(MatchSupport.beforeFinalTerminator("a", 0, 1, false));
        for (final var unix : new boolean[] {false, true}) {
            assertTrue(MatchSupport.beforeFinalTerminator("", 0, 0, unix));
            assertTrue(MatchSupport.beforeFinalTerminator("a", 1, 1, unix));
        }
    }

    @Test
    void asciiAndUnicodeWords() {
        for (final var cp : new int[] {'a', 'z', 'A', 'Z', '0', '9', '_'}) {
            assertTrue(MatchSupport.isAsciiWord(cp));
            assertTrue(MatchSupport.isUnicodeWord(cp));
        }
        for (final var cp : new int[] {0xE9, 0x0661, 0x0301, 0x093E, 0x20DD, 0x203F, 0x200C, 0x200D, 0x10400}) {
            assertFalse(MatchSupport.isAsciiWord(cp));
            assertTrue(MatchSupport.isUnicodeWord(cp));
        }
        for (final var cp : new int[] {' ', '-', '/', ':', '@', '[', '`', '{', 0x1F600}) {
            assertFalse(MatchSupport.isAsciiWord(cp));
            assertFalse(MatchSupport.isUnicodeWord(cp));
        }
    }

    @Test
    void asciiAndUnicodeSpacesAndSeparators() {
        for (final var cp : new int[] {' ', '\t', '\n', 0x0B, '\f', '\r'}) {
            assertTrue(MatchSupport.isAsciiSpace(cp));
            assertTrue(MatchSupport.isUnicodeSpace(cp));
        }
        for (final var cp : new int[] {0x85, 0xA0, 0x2003, 0x2028, 0x2029, 0x202F, 0x3000}) {
            assertFalse(MatchSupport.isAsciiSpace(cp));
            assertTrue(MatchSupport.isUnicodeSpace(cp));
        }
        for (final var cp : new int[] {' ', 0xA0, 0x2003, 0x202F, 0x3000}) {
            assertTrue(MatchSupport.isSpaceSeparator(cp));
        }
        for (final var cp : new int[] {'\t', '\n', 0x85, 0x2028, 0x2029}) {
            assertFalse(MatchSupport.isSpaceSeparator(cp));
        }
        for (final var cp : new int[] {'a', 8, 14, 0x180E, 0x200B}) {
            assertFalse(MatchSupport.isAsciiSpace(cp));
            assertFalse(MatchSupport.isUnicodeSpace(cp));
            assertFalse(MatchSupport.isSpaceSeparator(cp));
        }
    }

    @Test
    void wordBoundariesRespectUnicodeModeRegionAndCombiningMarks() {
        assertTrue(MatchSupport.boundaryWordAt("a", 0, 0, 1, false));
        assertTrue(MatchSupport.boundaryWordAt("_", 0, 0, 1, false));
        assertFalse(MatchSupport.boundaryWordAt("!", 0, 0, 1, false));
        assertEquals(Runtime.version().feature() < 19, MatchSupport.boundaryWordAt("\u00e9", 0, 0, 1, false));
        assertTrue(MatchSupport.boundaryWordAt("\u00e9", 0, 0, 1, true));
        assertTrue(MatchSupport.boundaryWordAt("a\u0301\u0308", 2, 0, 3, false));
        assertFalse(MatchSupport.boundaryWordAt("a\u0301\u0308", 2, 1, 3, false));
        assertTrue(MatchSupport.boundaryWordAt("a\u0301\u0308", 2, 2, 3, true));
        assertFalse(MatchSupport.boundaryWordAt("_\u0301", 1, 0, 2, false));
        assertFalse(MatchSupport.boundaryWordAt(" \u0301", 1, 0, 2, false));
        assertFalse(MatchSupport.boundaryWordAt("\u0301", 0, 0, 1, false));
        assertTrue(MatchSupport.boundaryWordAt("\u0301", 0, 0, 1, true));
        assertTrue(MatchSupport.boundaryWordAt("\u00e9\u0301", 1, 0, 2, false));
        assertFalse(MatchSupport.boundaryWordAt("\u200c", 0, 0, 1, false));
        assertTrue(MatchSupport.boundaryWordAt("\u200c", 0, 0, 1, true));
        final var supplementaryLetter = "\ud801\udc00\u0301";
        assertTrue(MatchSupport.boundaryWordAt(supplementaryLetter, 0, 0, 2, true));
        assertFalse(MatchSupport.boundaryWordAt(supplementaryLetter, 0, 0, 1, true));
        assertTrue(MatchSupport.boundaryWordAt(supplementaryLetter, 2, 0, 3, false));
        assertFalse(MatchSupport.boundaryWordAt(supplementaryLetter, 2, 2, 3, false));
    }
}

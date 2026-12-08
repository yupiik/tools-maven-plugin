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
package io.yupiik.asciidoc.parser.performancereplacementcandidates;

import io.yupiik.asciidoc.parser.substitution.InlineReplacements;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ReplacementEscapeCandidatesTest {
    @Test
    void everyEscapedLiteralStillUsesItsActualBoundaryRules() {
        for (final var value : List.of("\\(C)", "\\(R)", "\\(TM)", "\\...", "\\`'", "\\->", "\\=>", "\\<-", "\\<=")) {
            assertEquals(value.length(), InlineReplacements.escapedEnd(value, 0), value);
        }
        assertEquals(4, InlineReplacements.escapedEnd("\\-- ", 0));
        assertEquals(4, InlineReplacements.escapedEnd("a\\--b", 1));
        assertEquals(3, InlineReplacements.escapedEnd("a\\'b", 1));
        assertEquals(-1, InlineReplacements.escapedEnd("\\'b", 0));
        assertEquals(-1, InlineReplacements.escapedEnd("\\--b", 0));
    }

    @Test
    void unrelatedBackslashesDoNotFindLaterReplacementCandidates() {
        for (final var value : List.of("\\", "\\n", "\\text ...", "\\(c)", "\\(TM", "\\..", "\\C:\\work\\file", "\\\uD801\uDC00'\uD801\uDC01")) {
            assertEquals(-1, InlineReplacements.escapedEnd(value, 0), value);
        }
        assertEquals(-1, InlineReplacements.escapedEnd("\\ \\ ...", 0));
        assertEquals(-1, InlineReplacements.escapedEnd("\\".repeat(4096), 2048));
    }

    @Test
    void nonEscapeInputsAndInvalidRegionsRetainThePublicContract() {
        assertEquals(3, InlineReplacements.escapedEnd("(C)", 0));
        assertEquals(4, InlineReplacements.escapedEnd(" -- ", 0));
        assertEquals(-1, InlineReplacements.escapedEnd("", 0));
        assertEquals(-1, InlineReplacements.escapedEnd("text", 4));
        assertThrows(IndexOutOfBoundsException.class, () -> InlineReplacements.escapedEnd("text", -1));
        assertThrows(IndexOutOfBoundsException.class, () -> InlineReplacements.escapedEnd("text", 5));
        assertThrows(NullPointerException.class, () -> InlineReplacements.escapedEnd(null, 0));
    }
}

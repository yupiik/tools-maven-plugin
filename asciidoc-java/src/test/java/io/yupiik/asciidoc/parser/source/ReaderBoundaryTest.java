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
package io.yupiik.asciidoc.parser.source;

import io.yupiik.asciidoc.parser.internal.Reader;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReaderBoundaryTest {
    @Test
    void commentDelimiterMustOccupyTheWholeLine() {
        final var reader = new Reader(List.of("////text", "//// trailing", "after"));
        assertFalse(reader.isCommentBlockDelimiter("////text"));
        assertFalse(reader.isComment("//// trailing"));
        assertFalse(reader.isCommentBlockDelimiter(" ////"));
        assertEquals("////text", reader.skipComments());
        assertEquals("//// trailing", reader.skipComments());
        assertEquals("after", reader.skipComments());
    }

    @Test
    void commentBlockClosesOnlyOnItsOwnDelimiterLength() {
        final var reader = new Reader(List.of("/////", "hidden", "////", "still hidden", "/////", "visible"));
        assertEquals("visible", reader.skipComments());
        assertEquals(Reader.SKIPPED_COMMENT_BLOCK, reader.skippedBoundaries());
        assertEquals(7, reader.getLineNumber());
        assertNull(reader.nextLine());
    }

    @Test
    void trailingHorizontalWhitespaceDoesNotChangeTheCommentFence() {
        final var reader = new Reader(List.of("//// \t", "hidden", "//// trailing", "still hidden", "////", "visible"));
        assertTrue(reader.isCommentBlockDelimiter("//// \t"));
        assertEquals("visible", reader.skipComments());
        assertEquals(Reader.SKIPPED_COMMENT_BLOCK, reader.skippedBoundaries());
        assertNull(reader.nextLine());
    }

    @Test
    void commentOnlyReadReturnsTheFirstBlankAndResetsItsBoundaries() {
        final var reader = new Reader(List.of("// one", "", "  ", "after"));
        assertEquals("", reader.skipComments());
        assertEquals(Reader.SKIPPED_LINE_COMMENT, reader.skippedBoundaries());
        assertFalse(reader.skippedParagraphEnd());
        assertEquals("  ", reader.skipComments());
        assertEquals(0, reader.skippedBoundaries());
        assertEquals("after", reader.skipComments());
        assertEquals(5, reader.getLineNumber());
        assertNull(reader.skipComments());
    }

    @Test
    void adjacentDelimitersCloseAnEmptyCommentAndDontConsumeTheNextBlock() {
        final var reader = new Reader(List.of("////", "////", "after", "////", "hidden", "////", "tail"));
        assertEquals("after", reader.skipComments());
        assertEquals(Reader.SKIPPED_COMMENT_BLOCK, reader.skippedBoundaries());
        assertTrue(reader.skippedParagraphEnd());
        assertEquals(4, reader.getLineNumber());
        assertEquals("tail", reader.skipCommentsAndEmptyLines());
        assertEquals(8, reader.getLineNumber());
    }

    @Test
    void allSkippedKindsAreRetainedWithoutRescanningComments() {
        final var read = new ArrayList<String>();
        final var reader = new Reader(List.of("// one", "", "////", "", "////", "text")) {
            @Override
            public String nextLine() {
                final var line = super.nextLine();
                if (line != null) {
                    read.add(line);
                }
                return line;
            }
        };
        assertEquals("text", reader.skipCommentsAndEmptyLines());
        assertEquals(List.of("// one", "", "////", "", "////", "text"), read);
        assertEquals(Reader.SKIPPED_LINE_COMMENT | Reader.SKIPPED_BLANK_LINE | Reader.SKIPPED_COMMENT_BLOCK,
                reader.skippedBoundaries());
        assertNull(reader.skipCommentsAndEmptyLines());
        assertEquals(0, reader.skippedBoundaries());
    }

    @Test
    void unterminatedCommentEndsAtEofAndNeverLeaksItsContent() {
        final var reader = new Reader(List.of("////", "hidden", "// hidden too"));
        assertNull(reader.skipComments());
        assertEquals(4, reader.getLineNumber());
        assertEquals(Reader.SKIPPED_COMMENT_BLOCK, reader.skippedBoundaries());
        assertNull(reader.nextLine());
    }

    @Test
    void tripleSlashAndIndentedCommentsAreTextAndRawReadsNeverStripCode() {
        final var lines = List.of("///", "/// text", " // code", "// code", "////", "////");
        final var raw = new Reader(lines);
        for (final var line : lines) {
            assertEquals(line, raw.nextLine());
        }
        final var normal = new Reader(lines);
        assertEquals("///", normal.skipComments());
        assertFalse(normal.isComment("/// text"));
        assertFalse(normal.isComment(" // code"));
        assertTrue(normal.isComment("//"));
        assertTrue(normal.isComment("//text"));
        assertEquals("/// text", normal.skipComments());
        assertEquals(" // code", normal.skipComments());
        assertNull(normal.skipComments());
    }

    @Test
    void commentsAndRewritesKeepPhysicalOriginsAfterCompaction() {
        final var input = List.of("before", "directive", "discarded", "////", "////", "raw {x}", "end directive", "after");
        final var callbacks = new ArrayList<String>();
        final var file = Path.of("document.adoc");
        final var reader = new Reader(input, file, (element, span) -> callbacks.add(span.source()));
        assertEquals("before", reader.nextLine());
        final var next = reader.getNextLines();
        next.set(0, "////");
        next.set(1, "////");
        next.set(2, "raw {x}");
        reader.keepNextLines(3, 6, List.of(new Reader.LineRange(0, 2)));
        assertEquals("raw {x}", reader.skipComments());
        assertEquals(7, reader.getLineNumber());
        reader.setPreviousValue("raw value");
        reader.rewind();
        assertEquals("raw value", reader.nextLine());
        assertEquals(7, reader.getLineNumber());
        assertEquals("after", reader.nextLine());
        assertEquals(9, reader.getLineNumber());
        assertEquals(input, reader.getOriginalLines());
        assertEquals(file, reader.getFile());
        assertTrue(callbacks.isEmpty()); // reading/rewinding is not a source commit
        reader.resetOffset();
        assertEquals(0, reader.skippedBoundaries());
        assertEquals("before", reader.nextLine());
    }
}

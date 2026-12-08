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
package io.yupiik.asciidoc.parser.readerstorage;

import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.engine.SourceStream;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.preprocessor.ConditionalParser;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ReaderStorageOwnershipTest {
    private static final Path FILE = Path.of("virtual/root.adoc");

    @Test
    void singletonReadRewindAndRewriteNeverAliasCallerOrLexicalInput() {
        final var caller = new ArrayList<>(List.of("raw"));
        final var reader = new Reader(caller);
        caller.set(0, "caller");
        assertEquals("raw", reader.nextLine());
        reader.rewind();
        assertEquals("raw", reader.nextLine());
        reader.setPreviousValue("rewritten");
        assertEquals("raw", reader.sourceLine(0));
        assertNull(reader.getOriginalLines());
        reader.resetOffset();
        assertEquals("rewritten", reader.nextLine());
        assertNull(reader.nextLine());
        assertEquals(List.of("caller"), caller);
    }

    @Test
    void originalAndCursorViewsAreIndependentInEitherExposureOrder() {
        for (final boolean originalFirst : List.of(false, true)) {
            final var reader = new Reader(List.of("first", "second"), FILE, (element, span) -> { });
            final List<String> original;
            final List<String> cursor;
            if (originalFirst) {
                original = reader.getOriginalLines();
                cursor = reader.getNextLines();
            } else {
                cursor = reader.getNextLines();
                original = reader.getOriginalLines();
            }
            original.set(0, "reported");
            cursor.set(1, "cursor");
            assertSame(original, reader.getOriginalLines());
            assertEquals("first", reader.nextLine());
            assertEquals("cursor", reader.nextLine());
            assertEquals("reported", reader.sourceLine(0));
            assertEquals("second", reader.sourceLine(1));
            original.clear();
            reader.resetOffset();
            assertEquals("first", reader.nextLine());
            assertEquals("cursor", reader.nextLine());
        }
    }

    @Test
    void directFilteringPreservesRawMappingWithoutPriorViewExposure() {
        final var reader = new Reader(List.of("one", "two", "three"), FILE, (element, span) -> { });
        reader.keepNextLines(1, 3, List.of(new Reader.LineRange(0, 0)));
        assertEquals(List.of("one", "two", "three"), reader.getOriginalLines());
        assertEquals("one", reader.nextLine());
        assertEquals("one", reader.sourceLine(0));
        assertNull(reader.nextLine());
        reader.resetOffset();
        assertEquals(1, reader.getLineNumber());
    }

    @Test
    void emptyAndNullContainingCallerListsRetainTheirExistingBehavior() {
        final var empty = new Reader(List.of(), FILE, (element, span) -> { });
        assertNull(empty.nextLine());
        empty.getOriginalLines().add("reported only");
        assertNull(empty.nextLine());
        final var caller = new ArrayList<>(Arrays.asList("one", null));
        final var reader = new Reader(caller);
        caller.clear();
        assertEquals("one", reader.nextLine());
        assertNull(reader.nextLine());
        assertNull(reader.sourceLine(1));
    }

    @Test
    void singletonProjectionKeepsThreeIndependentViewsAndSiblingOrigins() {
        final var parent = source(List.of("first", "second"));
        final var caller = new ArrayList<>(List.of("child"));
        final var offsets = new ArrayList<>(List.of(1));
        final var child = parent.project(caller, offsets, true);
        final var sibling = parent.project(caller, offsets, false);
        caller.clear();
        offsets.clear();
        assertEquals("child", child.nextLine());
        child.setPreviousValue("cursor");
        child.getOriginalLines().set(0, "reported");
        assertEquals("child", child.sourceLine(0));
        assertEquals(new SourceSpan(FILE, 1, 1, "reported"), child.originAtOffset(0));
        child.resetOffset();
        assertEquals("cursor", child.nextLine());
        assertEquals("child", sibling.nextLine());
        assertEquals(new SourceSpan(FILE, 1, 1, "child"), sibling.originAtOffset(0));
        assertEquals(new SourceSpan(FILE, 2, 2, "second"), parent.originAtOffset(1));
        assertEquals("first", parent.nextLine());
    }

    @Test
    void conditionalProjectionRetainsDirectiveThroughNestedCursorRewrites() {
        final var parent = source(List.of("ifdef::on[physical]", "tail"));
        final var child = parent.project(List.of("body"), List.of(0), true);
        final var nested = child.project(List.of("nested"), List.of(0), false);
        assertEquals("body", child.nextLine());
        child.setPreviousValue("cursor");
        assertEquals("body", child.sourceLine(0));
        assertEquals("nested", nested.nextLine());
        assertEquals("nested", nested.sourceLine(0));
        assertEquals(new SourceSpan(FILE, 1, 1, "ifdef::on[physical]"), nested.originAtOffset(0));
        assertEquals("physical", parent.sourceLine(0));
    }

    private static SourceStream.SourceReader source(final List<String> lines) {
        final var scanner = new TextScanner();
        final var sibling = new ParserSibling(Map.of(), scanner);
        final var conditionals = new ConditionalParser(scanner, sibling, Map.of(), message -> fail(message));
        return (SourceStream.SourceReader) new SourceStream(scanner, sibling, conditionals, Map.of(), message -> fail(message))
                .expand(new Reader(lines, FILE, (element, span) -> { }), new IncludeState(0, true), Map.of("on", ""), null, null, null);
    }
}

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
package io.yupiik.asciidoc.parser.performanceparagraphsources;

import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.block.BlockClassifier;
import io.yupiik.asciidoc.parser.block.ParagraphParser;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class OpenQuoteScopeTest {
    @Test
    void quoteReadAheadRetainsPhysicalInputAndStopsAtTheParagraphBoundary() {
        final var scanner = new TextScanner();
        final var reader = new Reader(List.of("a *one*", "b `code`", "c +++raw _x_+++", "", "after"), null, null);
        assertJoined(scanner, reader, "a *one*\nb `code`\nc +++raw _x_+++");
        assertEquals("after", reader.nextLine());
    }

    @Test
    void customScannerRetainsAllWordBoundaryProbesOnEveryPhysicalLine() {
        final var probes = new ArrayList<Character>();
        final var scanner = new TextScanner() {
            @Override
            public boolean isWordCharacter(final char value) {
                probes.add(value);
                return super.isWordCharacter(value);
            }
        };
        final var reader = new Reader(List.of("a *one*", "b _two_", ""), null, null);
        assertJoined(scanner, reader, "a *one*\nb _two_");
        assertEquals(List.of(' ', ' '), probes);
    }

    private static void assertJoined(final TextScanner scanner, final Reader reader, final String expected) {
        final var sibling = new ParserSibling(Map.of(), scanner);
        final var paragraph = new ParagraphParser(scanner, sibling, new BlockClassifier(scanner, sibling));
        final var context = ParsingContext.blocks(null, reader, line -> true, null, new IncludeState(0, false),
                Map.of(), true, false, false, false, false, true, false, null, null);
        final var lines = new ArrayList<String>();
        final var result = paragraph.parse(context, Map.of(), (line, options) -> {
            lines.add(line);
            return List.of(new Text(List.of(), line, Map.of()));
        });
        assertEquals(List.of(expected), lines);
        assertEquals(List.of(new Text(List.of(), expected, Map.of())), result.children());
    }
}

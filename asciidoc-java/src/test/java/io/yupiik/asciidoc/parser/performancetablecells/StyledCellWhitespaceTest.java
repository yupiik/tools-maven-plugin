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
package io.yupiik.asciidoc.parser.performancetablecells;

import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.table.TableParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StyledCellWhitespaceTest {
    @Test
    void nativeAndInheritedRulesAgreeAcrossWhitespaceAndStyleBoundaries() {
        final var prefixes = List.of("", " ", "\t", "\n", "\n\n", "\n  ", "\r", "\f", "\u000b", "\u3000");
        for (final var style : List.of("a", "l")) {
            for (final var prefix : prefixes) {
                for (final var suffix : prefixes) {
                    final var value = prefix + "word\nnext" + suffix;
                    assertEquals(capture(new TextScanner() { }, style, value), capture(new TextScanner(), style, value),
                            () -> style + ": " + value.replace("\n", "\\n"));
                }
            }
        }
    }

    @Test
    void customTrimmingStillOwnsItsVirtualResult() {
        final var calls = new ArrayList<String>();
        final var scanner = new TextScanner() {
            @Override
            public String stripTrailingAscii(final String value) {
                calls.add("trailing");
                return super.stripTrailingAscii(value);
            }

            @Override
            public String stripLeadingAscii(final String value) {
                calls.add("leading");
                return "custom-" + super.stripLeadingAscii(value);
            }
        };
        assertEquals(List.of(List.of("custom-word")), capture(scanner, "a", "  word  "));
        assertTrue(calls.contains("trailing"));
        assertEquals("leading", calls.get(calls.size() - 1));
    }

    private static List<List<String>> capture(final TextScanner scanner, final String style, final String value) {
        final var content = new ArrayList<List<String>>();
        final var input = new ArrayList<String>();
        final var lines = value.split("\n", -1);
        input.add("|" + lines[0]);
        for (int i = 1; i < lines.length; i++) {
            input.add(lines[i]);
        }
        input.add("|===");
        new TableParser(scanner).parse(new Reader(input), Map.of("cols", style), "|===", new TableParser.Context(
                ignored -> List.of(new Table.ColumnSpec(1, null, null, 1, style)),
                (cellStyle, cellLines) -> {
                    content.add(List.copyOf(cellLines));
                    return new Text(List.of(), String.join("\n", cellLines), Map.of());
                }, (element, options) -> element, null));
        return content;
    }
}

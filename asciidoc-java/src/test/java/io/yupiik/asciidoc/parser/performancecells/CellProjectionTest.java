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
package io.yupiik.asciidoc.parser.performancecells;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.block.BlockProjection;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.substitution.SubstitutionParser;
import io.yupiik.asciidoc.parser.table.TableCellParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class CellProjectionTest {
    @Test
    void commonLeavesMatchTheGeneralProjectionAndRetainTheBody() {
        final var scanner = new TextScanner();
        final var body = new NormalSubstitutionProgram("source", Map.of(), Map.of(),
                SubstitutionParser.orderedBlockFamilies(null), scanner, new InlineLeafParser(scanner), false, Map.of());
        final var options = ParsingOptions.retain(Map.of("role", "old"), body);
        final var cellOptions = Map.of("role", "new", "colspan", "2");
        final var parser = new TableCellParser(scanner, null, null, Map.of(), true, null);
        for (final var leaf : List.<Element>of(new Text(List.of(Text.Style.BOLD), "source", options),
                new Code("source", options, true, List.of()), new Code("source", options, false, List.of()))) {
            final var expected = BlockProjection.unwrapElementIfPossible(new Paragraph(List.of(leaf), cellOptions));
            final var actual = parser.withCellOptions(leaf, cellOptions);
            assertEquals(expected, actual);
            final var actualOptions = actual instanceof Text text ? text.options() : ((Code) actual).options();
            assertSame(body, ParsingOptions.from(actualOptions));
            assertEquals(Map.of("role", "old", "colspan", "2"), actualOptions);
            assertSame(leaf, parser.withCellOptions(leaf, Map.of()));
        }
    }

    @Test
    void paragraphProjectionKeepsChildrenAndOptionPrecedence() {
        final var parser = new TableCellParser(new TextScanner(), null, null, Map.of(), true, null);
        final var child = new Text(List.of(), "first", Map.of());
        final var paragraph = new Paragraph(List.of(child, child), Map.of("role", "old"));
        assertEquals(new Paragraph(paragraph.children(), Map.of("role", "old", "colspan", "2")),
                parser.withCellOptions(paragraph, Map.of("role", "new", "colspan", "2")));
        assertSame(paragraph, parser.withCellOptions(paragraph, Map.of()));
    }
}

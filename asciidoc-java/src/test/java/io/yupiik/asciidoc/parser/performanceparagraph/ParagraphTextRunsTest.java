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
package io.yupiik.asciidoc.parser.performanceparagraph;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.block.BlockClassifier;
import io.yupiik.asciidoc.parser.block.ParagraphParser;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class ParagraphTextRunsTest {
    @Test
    void plainRunsKeepEmptyNullAndStyledBoundaryRules() {
        final var palette = List.<Element>of(text(""), text("a"), text("b\nc"), text(null),
                new Text(List.of(Text.Style.BOLD), "styled", Map.of()),
                new Text(List.of(), "role", Map.of("role", "red")));
        for (final var first : palette) {
            for (final var second : palette) {
                for (final var third : palette) {
                    final var input = new ArrayList<>(List.of(first, second, third));
                    final var original = new ArrayList<>(input);
                    assertEquals(originalRuns(input), parse(input), input.toString());
                    assertEquals(original, input, "The line parser's returned list remains untouched");
                }
            }
        }
        assertEquals(List.of(), parse(List.of()));
    }

    @Test
    void mutablePlainContainersDetachButStyledLeavesKeepIdentity() {
        final var styles = new ArrayList<Text.Style>();
        final var options = new HashMap<String, String>();
        final var barrier = new Text(List.of(Text.Style.ITALIC), "barrier", Map.of());
        final var parsed = parse(List.of(new Text(styles, "plain", options), barrier));
        styles.add(Text.Style.BOLD);
        options.put("role", "late");
        assertEquals(text("plain"), parsed.get(0));
        assertSame(barrier, parsed.get(1));
    }

    @Test
    void emptyVisibleTypedPlainOptionsKeepTheEstablishedNormalization() {
        final var lexical = new InlineLeafParser(new TextScanner());
        final var options = ParsingOptions.bindLexical(Map.of(), lexical);
        final var plain = new Text(List.of(), "plain", options);
        final var styled = new Text(List.of(Text.Style.BOLD), "styled", options);
        final var parsed = parse(List.of(plain, styled));
        assertEquals(text("plain"), parsed.get(0));
        assertNull(ParsingOptions.lexical(((Text) parsed.get(0)).options()));
        assertSame(styled, parsed.get(1));
        assertSame(lexical, ParsingOptions.lexical(((Text) parsed.get(1)).options()));
    }

    private static List<Element> parse(final List<Element> output) {
        final var scanner = new TextScanner();
        final var sibling = new ParserSibling(Map.of(), scanner);
        final var parser = new ParagraphParser(scanner, sibling, new BlockClassifier(scanner, sibling));
        final var reader = new Reader(List.of("source", ""));
        final var context = ParsingContext.blocks(null, reader, value -> true, null, null,
                new HashMap<>(), false, false, false, false, false, true, false, null, null);
        return parser.parse(context, Map.of(), (line, options) -> output, true).children();
    }

    private static Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private static List<Element> originalRuns(final List<Element> elements) {
        final var result = new ArrayList<Element>();
        StringBuilder text = null;
        for (final var element : elements) {
            if (element instanceof Text plain && plain.style().isEmpty() && plain.options().isEmpty()) {
                if (text == null) {
                    text = new StringBuilder();
                }
                text.append(plain.value());
            } else {
                if (text != null) {
                    result.add(text(text.toString()));
                    text = null;
                }
                result.add(element);
            }
        }
        if (text != null) {
            result.add(text(text.toString()));
        }
        return result;
    }
}

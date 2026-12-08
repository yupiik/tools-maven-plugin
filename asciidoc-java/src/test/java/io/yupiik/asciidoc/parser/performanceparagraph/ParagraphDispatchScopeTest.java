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

import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ParagraphDispatchScopeTest {
    @Test
    void firstLineDispatchResetsForEachParagraph() {
        final var parser = new Parser();
        final var document = parser.parse("head\n* looks like text\n\n* real item", new Parser.ParserContext(null));
        assertEquals(2, document.body().children().size());
        assertEquals(new Text(List.of(), "head\n* looks like text", Map.of()), document.body().children().get(0));
        final var standalone = parser.parse("* real item", new Parser.ParserContext(null));
        assertEquals(standalone.body().children().get(0), document.body().children().get(1));
    }

    @Test
    void parserReuseDoesNotRetainThePreviousParagraphCursor() {
        final var parser = new Parser();
        final var first = parser.parse("before\n\nafter", new Parser.ParserContext(null));
        parser.parse("* other item\n\nmore", new Parser.ParserContext(null));
        assertEquals(first, parser.parse("before\n\nafter", new Parser.ParserContext(null)));
        assertEquals(List.of(new Text(List.of(), "before", Map.of()),
                new Text(List.of(), "after", Map.of())), first.body().children());
    }
}

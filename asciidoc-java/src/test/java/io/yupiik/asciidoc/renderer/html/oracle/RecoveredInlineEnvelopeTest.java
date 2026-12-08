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
package io.yupiik.asciidoc.renderer.html.oracle;

import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.OrderedList;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Quote;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Ruby 2.0.26 HTML captured independently in recovered-pass-integration/ruby-proof.json. */
class RecoveredInlineEnvelopeTest {
    private static final Pattern ORDERED_TAG = Pattern.compile("<ol[^>]*>");

    @Test
    void directParagraphVisitsDoNotRequireDocumentPreambleState() {
        final var renderer = renderer();
        renderer.visitParagraph(new Paragraph(List.of(text("first"), new LineBreak(), text("second")), Map.of()));
        assertEquals(" <div class=\"paragraph\">\n <p>first<br>\nsecond</p>\n </div>\n", renderer.result());

        final var pass = renderer();
        pass.visitParagraph(new Paragraph(List.of(new Macro("pass", "*bold*", Map.of(Parser.PASS_SUBS_OPTION, "quotes"), true)), Map.of()));
        assertEquals(" <div class=\"paragraph\">\n <p><strong>bold</strong></p>\n </div>\n", pass.result());
    }

    @Test
    void nowrapAndManualInlineMacroStillHaveNoParagraphEnvelope() {
        final var renderer = renderer();
        renderer.visitParagraph(new Paragraph(List.of(text("raw")), Map.of("nowrap", "true")));
        renderer.visitMacro(new Macro("pass", "<b>raw</b>", Map.of(), true));
        assertEquals("raw<b>raw</b>", renderer.result());
    }

    @Test
    void blockGroupDoesNotAcquireAnOuterParagraphEnvelope() {
        final var renderer = renderer();
        renderer.visitParagraph(new Paragraph(List.of(new OrderedList(List.of(text("item")), Map.of())), Map.of()));
        assertEquals(" <div class=\"olist arabic\">\n <ol class=\"arabic\">\n  <li>\n <p>item</p>\n  </li>\n </ol>\n </div>\n", renderer.result());
    }

    @Test
    void nestedOrderedListsDefaultToRubyDepthStyle() {
        final var renderer = renderer();
        renderer.visit(new Parser().parse(". item 1\n.. nested 1.1\n.. nested 1.2\n. item 2", new Parser.ParserContext(null)));
        assertEquals(List.of("<ol class=\"arabic\">", "<ol class=\"loweralpha\" type=\"a\">"),
                ORDERED_TAG.matcher(renderer.result()).results().map(match -> match.group()).toList());
    }

    @Test
    void defaultStylesCycleWithoutOverridingExplicitStyle() {
        final var renderer = renderer();
        renderer.visit(new Parser().parse(". one\n* bullet\n.. two\n... three\n.... four\n..... five\n...... six", new Parser.ParserContext(null)));
        assertEquals(List.of("<ol class=\"arabic\">", "<ol class=\"loweralpha\" type=\"a\">",
                "<ol class=\"lowerroman\" type=\"i\">", "<ol class=\"upperalpha\" type=\"A\">",
                "<ol class=\"upperroman\" type=\"I\">", "<ol class=\"arabic\">"),
                ORDERED_TAG.matcher(renderer.result()).results().map(match -> match.group()).toList());
        final var explicit = renderer();
        explicit.visitOrderedList(new OrderedList(List.of(text("item")), Map.of("style", "upperroman")));
        assertEquals(List.of("<ol class=\"upperroman\" type=\"I\">"),
                ORDERED_TAG.matcher(explicit.result()).results().map(match -> match.group()).toList());
    }

    @Test
    void verseRendererPreservesActualLineFeedsWithoutInventingThem() {
        final var renderer = renderer();
        renderer.visitQuote(new Quote(List.of(text("A line\nAnother line")), Map.of("role", "verseblock")));
        assertEquals(" <div class=\"verseblock\">\n  <pre class=\"content\">A line\nAnother line</pre>\n </div>\n", renderer.result());
        final var single = renderer();
        single.visitQuote(new Quote(List.of(text("A line Another line")), Map.of("role", "verseblock")));
        assertEquals(" <div class=\"verseblock\">\n  <pre class=\"content\">A line Another line</pre>\n </div>\n", single.result());
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private AsciidoctorLikeHtmlRenderer renderer() {
        return new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
    }
}

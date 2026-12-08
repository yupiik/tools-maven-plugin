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
package io.yupiik.asciidoc.parser.normalfieldorigin;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NormalLinkLabelOriginTest {
    @Test
    void rubyAttributeListLabelRetainsOriginalOpaqueSlot() {
        assertEquals(paragraph(link("x", "{missing}") + " 1") + paragraph("next 2"),
                render("link:https://example.org[+{missing}+,role=x] {counter:seq}\n\nnext {counter:seq}"));
    }

    @Test
    void rubyQuotedLabelProjectsRemovedQuotesAndEscapedQuotes() {
        assertEquals(paragraph(link("x", "before {missing} after") + " 1") + paragraph("next 2"),
                render("link:https://example.org[\"before +{missing}+ after\",role=x] {counter:seq}\n\nnext {counter:seq}"));
        assertEquals(paragraph(link("x", "say \"hi\" {missing}") + " 1") + paragraph("next 2"),
                render("link:https://example.org[\"say \\\"hi\\\" +{missing}+\",role=x] {counter:seq}\n\nnext {counter:seq}"));
    }

    @Test
    void rubyDirectLinkAndRepeatedIdenticalLabelsKeepTheirOwnSlots() {
        assertEquals(paragraph(link("x", "{missing}") + " 1") + paragraph("next 2"),
                render("https://example.org[+{missing}+,role=x] {counter:seq}\n\nnext {counter:seq}"));
        assertEquals(paragraph(link("x", "{missing}") + " " + link("y", "{missing}") + " 1") + paragraph("next 2"),
                render("link:https://example.org[+{missing}+,role=x] link:https://example.org[+{missing}+,role=y] {counter:seq}\n\nnext {counter:seq}"));
    }

    @Test
    void rubyOpaqueCounterIsNotAnOuterCounterAndOuterCancellationStillWins() {
        assertEquals(paragraph(link("x", "{counter:seq}") + " 1") + paragraph("next 2"),
                render("link:https://example.org[+{counter:seq}+,role=x] {counter:seq}\n\nnext {counter:seq}"));
        assertEquals(paragraph("") + paragraph("next 2"),
                render("link:https://example.org[+{missing}+,role=x] {missing} {counter:seq}\n\nnext {counter:seq}"));
    }

    @Test
    void rubyPassLocalLabelCounterExecutesAfterOuterAttributesOnlyIfRetained() {
        assertEquals(paragraph(link("x", "2") + " 1") + paragraph("next 3"),
                render("link:https://example.org[pass:a[{counter:seq}],role=x] {counter:seq}\n\nnext {counter:seq}"));
        assertEquals(paragraph("") + paragraph("next 2"),
                render("link:https://example.org[pass:a[{counter:seq}],role=x] {missing} {counter:seq}\n\nnext {counter:seq}"));
    }

    @Test
    void emptyAndNonOpaqueLabelsKeepTheirExistingFallbackAndUnescaping() {
        final var empty = render("link:https://example.org[\"\",role=x] {counter:seq}\n\nnext {counter:seq}");
        assertTrue(empty.contains("href=\"https://example.org\""));
        assertTrue(empty.contains(">https://example.org</a> 1"));
        assertTrue(empty.endsWith(paragraph("next 2")));
        assertEquals(paragraph(link("x", "say \"hi\"") + " 1") + paragraph("next 2"),
                render("link:https://example.org[\"say \\\"hi\\\"\",role=x] {counter:seq}\n\nnext {counter:seq}"));
    }

    @Test
    void fieldProducerProjectsActualCharacterOriginsNotMatchingText() {
        final var text = "\"same same\",role=x";
        final var source = new InlineSource(text, List.of(new InlineSource.OpaqueRange(6, 10, 0)));
        final var fields = new OptionsParser(new TextScanner()).parseMacroFields("link:https://example.org", source, true);
        assertEquals(Map.of("", "same same", "role", "x"), fields.options());
        assertEquals(new InlineSource("same same", List.of(new InlineSource.OpaqueRange(5, 9, 0))), fields.label());
    }

    @Test
    void fieldProducerRetainsDelimiterWidthsAndRebasesEscapedQuotes() {
        final var text = "\"say \\\"hi\\\" +{missing}+\",role=x";
        final var fields = new OptionsParser(new TextScanner()).parseMacroFields("link:https://example.org",
                InlineSource.extract(text, new TextScanner()), true);
        assertEquals(new InlineSource("say \"hi\" +{missing}+", List.of(new InlineSource.OpaqueRange(9, 20, 1))), fields.label());
    }

    @Test
    void typedProducerPreservesExistingAttributeListGrammarAndScannerOverrides() {
        final var scanner = new TextScanner() {
            @Override
            public boolean isBlank(final char c) {
                return c == '~' || super.isBlank(c);
            }
        };
        final var parser = new OptionsParser(scanner);
        for (final var text : List.of("~+{missing}+~,role=x", "\"say \\\"hi\\\" +{missing}+\",role=x",
                "\"unterminated,role=x", "label,role=None", "label,role=\"None\"", "label,options=\"one,two\"",
                "\"\",role=x", "$$label$$,role=x", "label,role=x,role=y", "image:a.png[alt,width=1]")) {
            final var fields = parser.parseMacroFields("link:https://example.org", InlineSource.literal(text), true);
            assertEquals(parser.parseMacroOptions("link:https://example.org", text, true), fields.options(), text);
            if (fields.label() != null) {
                assertEquals(fields.options().get(""), fields.label().text(), text);
            }
        }
        final var rawOnly = new OptionsParser(new TextScanner() {
            @Override
            public boolean containsOutsideMacrosAndPassthroughs(final String text, final String separator) {
                return false;
            }
        });
        final var text = "+{missing}+,role=x";
        assertEquals(InlineSource.extract(text, new TextScanner()),
                rawOnly.parseMacroFields("link:https://example.org", InlineSource.extract(text, new TextScanner()), true).label());
    }

    @Test
    void lexicalProjectionRejectsPartialOrReorderedOpaqueOrigins() {
        final var source = new InlineSource("abcd", List.of(new InlineSource.OpaqueRange(1, 3, 0)));
        assertThrows(IllegalArgumentException.class, () -> source.project(List.of(0, 2, 3)));
        assertThrows(IllegalArgumentException.class, () -> source.project(List.of(0, 1, 3)));
        assertThrows(IllegalArgumentException.class, () -> source.project(List.of(1, 2, 0)));
    }

    @Test
    void ordinaryAstSourceListenerAndRepeatRenderingStayStable() {
        final var source = "link:https://example.org[+{missing}+,role=x] {counter:seq}\n\nnext {counter:seq}";
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var document = new Parser().parse(source, new Parser.ParserContext(null, spans::put));
        final var original = new Parser().parse(source, new Parser.ParserContext(null));
        final var first = (Paragraph) document.body().children().get(0);
        assertEquals(((Paragraph) original.body().children().get(0)).children().get(0), first.children().get(0));
        final var children = List.copyOf(first.children());
        final var originalSpans = new IdentityHashMap<>(spans);
        assertNotNull(spans.get(first));
        assertEquals(source.substring(0, source.indexOf('\n')), spans.get(first).source());
        assertEquals(source.substring(0, source.indexOf('\n')), NormalSubstitutionProgram.from(first.options()).source());
        final var expected = paragraph(link("x", "{missing}") + " 1") + paragraph("next 2");
        for (int i = 0; i < 2; i++) {
            final var renderer = new AsciidoctorLikeHtmlRenderer(configuration());
            renderer.visit(document);
            assertEquals(expected, renderer.result());
            for (int child = 0; child < children.size(); child++) {
                assertSame(children.get(child), first.children().get(child));
            }
            assertEquals(originalSpans, spans);
        }
    }

    @Test
    void familySelectionAndExplicitUnsetAreNotChangedByFieldProjection() {
        assertEquals(paragraph("link:https://example.org[+{missing}+,role=x] {counter:seq}"),
                render("[subs=none]\nlink:https://example.org[+{missing}+,role=x] {counter:seq}"));
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration());
        renderer.visit(new Parser(Map.of("attribute-missing", "drop-line")).parse(
                ":attribute-missing!:\n\nlink:https://example.org[+{missing}+,role=x] {missing} {counter:seq}",
                new Parser.ParserContext(null)));
        assertEquals(paragraph(link("x", "{missing}") + " {missing} 1"), renderer.result());
    }

    private static String render(final String source) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration());
        renderer.visit(new Parser().parse(source, new Parser.ParserContext(null)));
        return renderer.result();
    }

    private static AsciidoctorLikeHtmlRenderer.Configuration configuration() {
        return new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "attribute-missing", "drop-line"));
    }

    private static String link(final String role, final String label) {
        return "<a href=\"https://example.org\" class=\"" + role + "\">" + label + "</a>";
    }

    private static String paragraph(final String content) {
        return " <div class=\"paragraph\">\n <p>" + content + "</p>\n </div>\n";
    }
}

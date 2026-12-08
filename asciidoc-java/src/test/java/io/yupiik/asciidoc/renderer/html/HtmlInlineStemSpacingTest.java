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
package io.yupiik.asciidoc.renderer.html;

import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HtmlInlineStemSpacingTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void punctuationAdjacency(final Parser.SyntaxProfile profile) {
        for (final var name : List.of("stem", "asciimath", "latexmath")) {
            assertEquals("<p>(" + math(name, "x+y") + ").</p>",
                    paragraph(render(profile, "(" + name + ":[x+y]).")), name);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void sourceOwnedSpaces(final Parser.SyntaxProfile profile) {
        for (final var name : List.of("stem", "asciimath", "latexmath")) {
            assertEquals("<p>before  " + math(name, "x+y") + "  after</p>",
                    paragraph(render(profile, "before  " + name + ":[x+y]  after")), name);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void payloadWhitespace(final Parser.SyntaxProfile profile) {
        for (final var name : List.of("stem", "asciimath", "latexmath")) {
            assertEquals("<p>(" + math(name, "  x + y  ") + ").</p>",
                    paragraph(render(profile, "(" + name + ":[  x + y  ]).")), name);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void stemAttributeSelectsLatexWithoutPadding(final Parser.SyntaxProfile profile) {
        assertEquals("<p>(\\( x+y \\)).</p>",
                paragraph(render(profile, ":stem: latexmath\n\n(stem:[ x+y ]).")));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void blockSerializationIsUnchanged(final Parser.SyntaxProfile profile) {
        for (final var name : List.of("stem", "asciimath", "latexmath")) {
            final var delimited = "latexmath".equals(name) ? "\\[x+y\\]" : "\\$x+y\\$";
            assertEquals(" <div class=\"stemblock\">\n  <div class=\"content\">\n " + delimited +
                            "   </div>\n </div>\n",
                    render(profile, "[" + name + "]\n++++\nx+y\n++++"), name);
        }
    }

    @Test
    void wordAdjacencyInPublicModel() {
        for (final var name : List.of("stem", "asciimath", "latexmath")) {
            final var renderer = renderer();
            renderer.visitParagraph(new Paragraph(List.of(
                    new Text(List.of(), "before", Map.of()),
                    new Macro(name, "x+y", Map.of(), true),
                    new Text(List.of(), "after", Map.of())), Map.of()));
            assertEquals("<p>before" + math(name, "x+y") + "after</p>", paragraph(renderer.result()), name);
        }
    }

    private static String math(final String name, final String payload) {
        return "latexmath".equals(name) ? "\\(" + payload + "\\)" : "\\$" + payload + "\\$";
    }

    private static String render(final Parser.SyntaxProfile profile, final String source) {
        final var renderer = renderer();
        renderer.visit(new Parser(new Parser.Configuration().setSyntaxProfile(profile))
                .parse(source, new Parser.ParserContext(null)));
        return renderer.result();
    }

    private static AsciidoctorLikeHtmlRenderer renderer() {
        return new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
    }

    private static String paragraph(final String html) {
        return html.substring(html.indexOf("<p>"), html.indexOf("</p>") + 4);
    }
}

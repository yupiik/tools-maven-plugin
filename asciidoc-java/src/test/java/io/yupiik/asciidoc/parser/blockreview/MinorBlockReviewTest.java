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
package io.yupiik.asciidoc.parser.blockreview;

import io.yupiik.asciidoc.model.Admonition;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.FloatingTitle;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MinorBlockReviewTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void floatingTitleStaysInsideItsListItem(final Parser.SyntaxProfile profile) {
        for (final var continuation : List.of("", "+\n")) {
            final var document = parse(profile, "* Item\n" + continuation + "[discrete]\n== D\n* Next");
            final var list = assertInstanceOf(UnOrderedList.class, document.body().children().get(0));
            assertEquals(1, document.body().children().size());
            assertEquals(2, list.children().size());
            final var item = assertInstanceOf(Paragraph.class, list.children().get(0));
            final var title = assertInstanceOf(FloatingTitle.class, item.children().get(1));
            assertEquals(2, title.level());
            assertEquals(new Text(List.of(), "D", Map.of()), title.title());
        }
        final var unstyled = parse(profile, "* Item\n== D\n* Next");
        final var list = assertInstanceOf(UnOrderedList.class, unstyled.body().children().get(0));
        assertEquals(new Text(List.of(), "Item\n== D", Map.of()), list.children().get(0));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void sourceBlockStartsImmediatelyAfterIndentedLiteral(final Parser.SyntaxProfile profile) {
        final var document = parse(profile, "  Literal\n[source,java]\n----\ncode\n----");
        assertEquals(List.of(new Listing("Literal", Map.of()),
                new Code("code\n", Map.of("language", "java"), false, List.of())), document.body().children());

        final var indentedMetadata = parse(profile, "  Literal\n  [source,java]\n----\ncode\n----");
        assertEquals(List.of(new Listing("Literal\n[source,java]", Map.of()),
                new Code("code\n", Map.of(), false, List.of())), indentedMetadata.body().children());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void imageOwnsItsTitleBeforeAnAdjacentNote(final Parser.SyntaxProfile profile) {
        final var document = parse(profile, ".A *caption*\nimage::example.png[Sample_text]\nNOTE: note");
        final var children = document.body().children();
        assertEquals(2, children.size());
        final var image = assertInstanceOf(Macro.class, children.get(0));
        assertEquals("A *caption*", image.options().get("title"));
        assertEquals(Admonition.Level.NOTE, assertInstanceOf(Admonition.class, children.get(1)).level());

        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration());
        renderer.visit(document);
        final var html = renderer.result();
        final int caption = html.indexOf("Figure 1. A <strong>caption</strong>");
        assertTrue(caption >= 0 && html.indexOf("admonitionblock note", caption) > caption, html);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void floatingTitleInsideACalloutIsRendered(final Parser.SyntaxProfile profile) {
        final var document = parse(profile, "----\ncode <1>\n----\n<1> Callout\n[discrete]\n== D");
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration());
        renderer.visit(document);
        final var html = renderer.result();
        final int callout = html.indexOf("<p>Callout</p>");
        assertTrue(callout >= 0 && html.indexOf("<h2 class=\"discrete\" id=\"_d\">D</h2>", callout) > callout, html);
    }

    private Document parse(final Parser.SyntaxProfile profile, final String input) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(input, new Parser.ParserContext(null));
    }
}

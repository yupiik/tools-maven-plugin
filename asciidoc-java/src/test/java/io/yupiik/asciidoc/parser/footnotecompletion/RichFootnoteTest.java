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
package io.yupiik.asciidoc.parser.footnotecompletion;

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Finite B04 contracts independently captured with Ruby Asciidoctor 2.0.26.
 * HTML preserves the Java serializer's whitespace, not a byte-parity claim.
 * Markdown has no Ruby backend; its strings are native renderer contracts.
 * The unresolved exact heading/TOC contract lives outside the default suite.
 */
class RichFootnoteTest {
    @Test
    void richAnonymousNote() {
        final var document = parse("Text footnote:[A *bold* note.] end.");
        final var expected = paragraph("Text " + reference(1, "") + " end.") + definitions("A <strong>bold</strong> note.");
        assertEquals(expected, html(document));
        assertEquals("Text [^1] end.\n\n[^1]: A **bold** note.\n", markdown(document));
        final var manual = manual(text("Text "), note("", "A *bold* note."), text(" end."));
        assertEquals(expected, html(manual));
        assertEquals(markdown(document), markdown(manual));
    }

    @Test
    void namedNestedUrlWithExactReuse() {
        final var document = parse("Text footnote:n[See https://x.test[X].] again footnote:n[].");
        assertEquals(paragraph("Text " + reference(1, "n") + " again  <sup class=\"footnoteref\">[" +
                "<a class=\"footnote\" href=\"#_footnotedef_1\" title=\"View footnote.\">1</a>]</sup>\n.") +
                definitions("See <a href=\"https://x.test\">X</a>."), html(document));
        assertEquals("Text [^n] again [^n].\n\n[^n]: See [X](https://x.test).\n", markdown(document));
    }

    @Test
    void captionAndBodyKeepDefinitionOrder() {
        final var document = parse(".Title footnote:[Caption note.]\nBody footnote:[Body note.]");
        assertEquals(" <div class=\"paragraph\">\n<div class=\"title\">Title " + reference(1, "") +
                "</div>\n <p>Body " + reference(2, "") + "</p>\n </div>\n" +
                definitions("Caption note.", "Body note."), html(document));
        assertEquals("**Title [^1]**\n\nBody [^2]\n\n[^1]: Caption note.\n[^2]: Body note.\n", markdown(document));
    }

    @Test
    void parsedNestedPassIsNotACompleteManualPass() {
        final var document = parse("pass:m[footnote:[Pass note.]] then footnote:[Normal note.]");
        assertEquals(paragraph("footnote:[Pass note.] then " + reference(1, "")) + definitions("Normal note."), html(document));
        assertEquals("footnote:[Pass note.\\] then [^1]\n\n[^1]: Normal note.\n", markdown(document));
        final var manual = manual(new Macro("pass", "footnote:[Pass note.]", Map.of("pass-subs", "macros"), true),
                text(" then "), note("", "Normal note."));
        assertEquals(paragraph(reference(1, "") + " then " + reference(2, "")) + definitions("Pass note.", "Normal note."), html(manual));
        assertEquals("[^1] then [^2]\n\n[^1]: Pass note.\n[^2]: Normal note.\n", markdown(manual));
    }

    @Test
    void originalCounterSourceAndEquivalentManualMacroAdvanceToThree() {
        final var document = parse("footnote:[Count {counter:n}.] then {counter:n}");
        final var manual = manual(note("", "Count {counter:n}."), text(" then "), counter());
        final var expected = paragraph(reference(1, "") + " then 2") + definitions("Count 1.");
        for (final var current : List.of(document, manual)) {
            assertEquals(expected, html(current));
            assertEquals("[^1] then 2\n\n[^1]: Count 1.\n", markdown(current));
            final var children = new ArrayList<>(current.body().children());
            children.add(new Paragraph(List.of(text("Next "), counter()), Map.of()));
            final var next = new Document(current.header(), new Body(children));
            assertEquals(paragraph(reference(1, "") + " then 2") + paragraph("Next 3") + definitions("Count 1."), html(next));
            assertEquals("[^1] then 2\n\nNext 3\n\n[^1]: Count 1.\n", markdown(next));
        }
    }

    @Test
    void sameAstFreshReuseAndResetHaveNoDuplicateEffects() {
        final var document = parse("Text footnote:[A *bold* note.] end.");
        final var ast = document.toString();
        final var expected = paragraph("Text " + reference(1, "") + " end.") + definitions("A <strong>bold</strong> note.");
        assertEquals(expected, html(document));
        assertEquals(expected, html(document));
        final var renderer = renderer();
        renderer.visit(document);
        renderer.visit(document);
        assertEquals(expected + expected, renderer.result());
        renderer.visit(parse("plain"));
        assertEquals(expected + expected + paragraph("plain"), renderer.result());
        renderer.visit(document);
        assertEquals(expected + expected + paragraph("plain") + expected, renderer.result());
        final var md = new GithubFlavoredMarkdownRenderer();
        md.visit(document);
        md.visit(document);
        assertEquals("Text [^1] end.\n\n[^1]: A **bold** note.\n", md.result());
        assertEquals(ast, document.toString());
    }
    @Test
    void counterLifecycleUsesHtmlAppendAndMarkdownReset() {
        final var parsed = parse("footnote:[Count {counter:n}.] then {counter:n}");
        final var manual = manual(note("", "Count {counter:n}."), text(" then "), counter());
        for (final var document : List.of(parsed, manual)) {
            final var ast = document.toString();
            final var expected = paragraph(reference(1, "") + " then 2") + definitions("Count 1.");
            final var html = renderer();
            html.visit(document);
            assertEquals(expected, html.result()); // result() closes the HTML document-local state
            html.visit(document);
            assertEquals(expected + expected, html.result());
            final var md = new GithubFlavoredMarkdownRenderer();
            md.visit(document);
            md.visit(document);
            assertEquals("[^1] then 2\n\n[^1]: Count 1.\n", md.result());
            assertEquals(ast, document.toString());
        }
    }


    @Test
    void firstDefinitionWinsWithoutEvaluatingALaterManualDefinition() {
        final var document = manual(note("n", "First *note*."), text(" "), note("n", "Lost {counter:n}."), text(" "), counter());
        assertEquals(paragraph(reference(1, "n") + "  <sup class=\"footnoteref\">[" +
                "<a class=\"footnote\" href=\"#_footnotedef_1\" title=\"View footnote.\">1</a>]</sup>\n 1") +
                definitions("First <strong>note</strong>."), html(document));
        assertEquals("[^n] [^n] 1\n\n[^n]: First **note**.\n", markdown(document));
    }

    @Test
    void legacyAndForwardMarkdownKeepTheFirstDefinition() {
        final var document = manual(note("n", ""), text(" "),
                new Macro("footnoteref", "", Map.of("", "n", "opts", "A *legacy* note."), true), text(" "), note("n", "Lost."));
        assertEquals("[^n] [^n] [^n]\n\n[^n]: A **legacy** note.\n", markdown(document));
        assertEquals(paragraph(" <sup class=\"footnoteref red\" title=\"Unresolved footnote reference.\">[n]</sup>\n " +
                reference(1, "n") + "  <sup class=\"footnoteref\">[" +
                "<a class=\"footnote\" href=\"#_footnotedef_1\" title=\"View footnote.\">1</a>]</sup>\n") +
                definitions("A <strong>legacy</strong> note."), html(document));
        assertEquals("Text [^1] end.\n\n[^1]: a, b = c, d\n", markdown(parse("Text footnote:[a, b = c, d] end.")));
        assertEquals(paragraph("Text " + reference(1, "") + " end.") + definitions("a, b = c, d"),
                html(parse("Text footnote:[a, b = c, d] end.")));
    }

    private Document parse(final String source) {
        return new Parser().parse(source, new Parser.ParserContext((ref, charset) -> Optional.empty()));
    }

    private Document manual(final Element... elements) {
        return new Document(parse("").header(), new Body(List.of(new Paragraph(List.of(elements), Map.of()))));
    }

    private Macro note(final String id, final String text) {
        return new Macro("footnote", id, text.isEmpty() ? Map.of() : Map.of("", text), true);
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private Attribute counter() {
        return new Attribute("counter:n", value -> List.of(text(value)));
    }

    private AsciidoctorLikeHtmlRenderer renderer() {
        return new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
    }

    private String html(final Document document) {
        final var renderer = renderer();
        renderer.visit(document);
        return renderer.result();
    }

    private String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }

    private String paragraph(final String content) {
        return " <div class=\"paragraph\">\n <p>" + content + "</p>\n </div>\n";
    }

    private String reference(final int index, final String id) {
        return " <sup class=\"footnote\"" + (id.isEmpty() ? "" : " id=\"_footnote_" + id + "\"") + ">[" +
                "<a id=\"_footnoteref_" + index + "\" class=\"footnote\" href=\"#_footnotedef_" + index +
                "\" title=\"View footnote.\">" + index + "</a>]</sup>\n";
    }

    private String definitions(final String... bodies) {
        final var out = new StringBuilder(" <div id=\"footnotes\">\n  <hr>\n");
        for (int i = 0; i < bodies.length; i++) {
            final int index = i + 1;
            out.append("  <div class=\"footnote\" id=\"_footnotedef_").append(index).append("\">\n")
                    .append("   <a href=\"#_footnoteref_").append(index).append("\">").append(index).append("</a>. ")
                    .append(bodies[i]).append("\n  </div>\n");
        }
        return out.append(" </div>\n").toString();
    }
}

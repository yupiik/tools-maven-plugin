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
package io.yupiik.asciidoc.renderer.compositioncompletion;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Exact observable projections checked against Ruby Asciidoctor 2.0.26.
 * Serializer snapshots use Java's established indentation, not Ruby byte-parity claims.
 * Failing compositions are deliberately kept outside the default test tree.
 */
class CompositionOutputAcceptanceTest {
    private static final Pattern NOTE_IDS = Pattern.compile("class=\"footnote\" id=\"([^\"]+)\"");
    private static final Pattern NOTE_LINKS = Pattern.compile("<a id=\"([^\"]+)\" class=\"footnote\" href=\"([^\"]+)\"");
    private static final Pattern DEFINITIONS = Pattern.compile("<a href=\"#_footnoteref_[0-9]+\">[0-9]+</a>\\. ([^<\\n]+)");
    private static final Pattern TITLES = Pattern.compile("<div class=\"title\">([^<]+)</div>");
    private static final Pattern ALL_CAPTIONS = Pattern.compile("<(?:div|caption) class=\"title\">([^<]+)</(?:div|caption)>");
    private static final Pattern TABLE_CAPTIONS = Pattern.compile("<caption class=\"title\">([^<]+)</caption>");
    private static final Pattern IMAGE_CAPTIONS = Pattern.compile("(?s)<div class=\"imageblock\">\\s*<div class=\"content\">\\s*<img[^>]*>\\s*</div>\\s*<div class=\"title\">([^<]+)</div>");
    private static final Pattern EXAMPLE_CAPTIONS = Pattern.compile("(?s)<div class=\"exampleblock\">\\s*<div class=\"title\">([^<]+)</div>\\s*<div class=\"content\">");

    @Test
    void parsedNestedPassHasOnlyTheNormalNoteRegistration() {
        final var html = render(parse("pass:m[footnote:[Pass note.]] then footnote:[Normal note.]"));
        assertEquals(List.of("_footnotedef_1"), values(NOTE_IDS, html, 1));
        assertEquals(List.of("_footnoteref_1"), values(NOTE_LINKS, html, 1));
        assertEquals(List.of("#_footnotedef_1"), values(NOTE_LINKS, html, 2));
        assertEquals(List.of("Normal note."), values(DEFINITIONS, html, 1));
        // The literal pass text is required; do not pretend its incomplete public Macro label is balanced.
        assertEquals(1, Pattern.compile("footnote:\\[Pass note\\.\\]").matcher(html).results().count());
    }

    @Test
    void counterBearingNoteDoesNotMutateTheDocumentOrLeakAcrossFreshAndReusedRenderers() {
        final var document = parse("footnote:[Count {counter:n}.] then {counter:n}");
        final var before = document.toString();
        final var expected = render(document);
        assertEquals(expected, render(document));
        final var renderer = renderer();
        renderer.visit(document);
        assertEquals(expected, renderer.result());
        renderer.visit(document);
        assertEquals(expected + expected, renderer.result());
        assertEquals(List.of("_footnotedef_1", "_footnotedef_1"), values(NOTE_IDS, renderer.result(), 1));
        assertEquals(before, document.toString());
        // Chronology inside the note is NOT accepted here: its strict failing oracle proof is external.
    }

    @Test
    void plainManualFootnoteMacroPreservesTheParsedApiAndLifecycle() {
        final var parsed = parse("Text footnote:[Plain note.] end.");
        final var manual = new Document(parsed.header(), new Body(List.of(new Paragraph(List.of(
                text("Text "), new Macro("footnote", "", Map.of("", "Plain note."), true), text(" end.")), Map.of()))));
        assertEquals(render(parsed), render(manual));
        assertEquals(List.of("Plain note."), values(DEFINITIONS, render(manual), 1));
        assertEquals(List.of("_footnoteref_1"), values(NOTE_LINKS, render(manual), 1));
        final var renderer = renderer();
        renderer.visit(manual);
        renderer.visit(manual);
        assertEquals(render(manual) + render(manual), renderer.result());
    }

    @Test
    void semicolonControlHasExactFlatHtmlAndMarkdown() {
        final var document = parse("A;; parent\nB;;; child\nC;;;; deep\nD;; next");
        assertEquals("""
                 <div class="dlist">
                  <dl>
                    <dt class="hdlist1">A</dt>
                    <dd>
                <p>parent</p>
                </dd>
                    <dt class="hdlist1">B;</dt>
                    <dd>
                <p>child</p>
                </dd>
                    <dt class="hdlist1">C;;</dt>
                    <dd>
                <p>deep</p>
                </dd>
                    <dt class="hdlist1">D</dt>
                    <dd>
                <p>next</p>
                </dd>
                  </dl>
                 </div>
                """, render(document));
        final var markdown = new GithubFlavoredMarkdownRenderer();
        markdown.visit(document);
        assertEquals("**A**\\\nparent\n\n**B;**\\\nchild\n\n**C;;**\\\ndeep\n\n**D**\\\nnext\n", markdown.result());
    }

    @Test
    void interleavedImageTableAndExampleCaptionsDoNotCountCustomOrUntitledBlocks() {
        final var source = ".First image\nimage::a.png[]\n\n.First table\n|===\n|a\n|===\n\n.First example\n====\none\n====\n\n" +
                "image::untitled.png[]\n\n|===\n|untitled\n|===\n\n====\nuntitled\n====\n\n" +
                "[caption=\"Plate X. \"]\n.Explicit image\nimage::b.png[]\n\n" +
                "[caption=\"Grid X. \"]\n.Explicit table\n|===\n|b\n|===\n\n" +
                "[caption=\"Case X. \"]\n.Explicit example\n====\ntwo\n====\n\n" +
                ".Last image\nimage::c.png[]\n\n.Last table\n|===\n|c\n|===\n\n.Last example\n====\nthree\n====";
        final var html = render(parse(source));
        assertEquals(List.of("Figure 1. First image", "Example 1. First example", "Plate X. Explicit image",
                        "Case X. Explicit example", "Figure 2. Last image", "Example 2. Last example"),
                values(TITLES, html, 1));
        assertEquals(List.of("Figure 1. First image", "Plate X. Explicit image", "Figure 2. Last image"),
                values(IMAGE_CAPTIONS, html, 1));
        assertEquals(List.of("Example 1. First example", "Case X. Explicit example", "Example 2. Last example"),
                values(EXAMPLE_CAPTIONS, html, 1));
        // Exact B15 captions from independently reproduced Ruby Asciidoctor 2.0.26 HTML5 evidence.
        assertEquals(List.of("Table 1. First table", "Grid X. Explicit table", "Table 2. Last table"),
                values(TABLE_CAPTIONS, html, 1));
        assertEquals(List.of("Figure 1. First image", "Table 1. First table", "Example 1. First example",
                        "Plate X. Explicit image", "Grid X. Explicit table", "Case X. Explicit example",
                        "Figure 2. Last image", "Table 2. Last table", "Example 2. Last example"),
                values(ALL_CAPTIONS, html, 1));
    }

    private List<String> values(final Pattern pattern, final String html, final int group) {
        return pattern.matcher(html).results().map(match -> match.group(group)).toList();
    }

    private Document parse(final String source) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(Parser.SyntaxProfile.ASCIIDOCTOR))
                .parse(source, new Parser.ParserContext((ref, charset) -> Optional.empty()));
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private String render(final Document document) {
        final var renderer = renderer();
        renderer.visit(document);
        return renderer.result();
    }

    private AsciidoctorLikeHtmlRenderer renderer() {
        return new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
    }
}

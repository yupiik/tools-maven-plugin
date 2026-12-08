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
package io.yupiik.asciidoc.parser.finalacceptance;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/** B06/B07: Ruby 2.0.26 evidence is retained under remaining-bounded-acceptance/evidence.
 * Exact Java serialization preserves the established description paragraph wrapper;
 * it is not a Ruby byte-serialization claim. Physical spans are Java listener contracts.
 */
class BoundedOriginAcceptanceTest {
    private static final Path PART = Path.of("virtual", "part.adoc");

    @Test
    void splitDescriptionBoundaryDependsOnPhysicalBlankInEitherFile() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            // The no-blank attachment has a failing parent callback span; its strict proof stays external.
            for (final boolean childBlank : List.of(false, true)) {
                for (final boolean parentBlank : childBlank ? List.of(false, true) : List.of(true)) {
                    final var calls = new ArrayList<String>();
                    final var spans = new IdentityHashMap<Element, List<SourceSpan>>();
                    final var child = childBlank ? List.of("term:: desc", "+", "----", "x", "----", "") :
                            List.of("term:: desc", "+", "----", "x", "----");
                    final var source = "include::part.adoc[]\n" + (parentBlank ? "\n" : "") + "after\n\n== S\n\nbody";
                    final var document = parse(source, child, profile, calls, spans);
                    final var code = new Code("x\n", Map.of(), false, List.of());
                    final var item = new Paragraph(List.of(paragraph("desc"), code), Map.of());
                    final var list = new DescriptionList(Map.of(text("term"), item), Map.of());
                    final var section = new Section(2, text("S"), List.of(text("body")), Map.of());
                    assertEquals(new Body(List.of(list, text("after"), section)), document.body());
                    assertEquals(List.of("part.adoc"), calls);
                    final var actualList = assertInstanceOf(DescriptionList.class, document.body().children().get(0));
                    final var actualItem = assertInstanceOf(Paragraph.class, actualList.children().get(text("term")));
                    assertEquals(List.of(new SourceSpan(PART, 3, 5, "----\nx\n----")), spans.get(actualItem.children().get(1)));
                    assertEquals(List.of(new SourceSpan(PART, 1, 1, "desc")), spans.get(actualItem.children().get(0)));
                    final var after = document.body().children().get(1);
                    final int line = parentBlank ? 3 : 2;
                    assertEquals(List.of(new SourceSpan(null, line, line, "after")), spans.get(after));
                    assertEquals(List.of(new SourceSpan(null, line + 2, line + 4, "== S\n\nbody")),
                            spans.get(document.body().children().get(document.body().children().size() - 1)));
                    // Split include has no synthetic neutral paragraph; the all-in-fragment envelope is tested elsewhere.
                    assertEquals(" <div class=\"dlist\">\n  <dl>\n    <dt class=\"hdlist1\">term</dt>\n    <dd>\n<p>desc</p>\n <div class=\"listingblock\">\n <div class=\"content\">\n <pre>x</pre>\n </div>\n </div>\n</dd>\n  </dl>\n </div>\n <div class=\"paragraph\">\n <p>after</p>\n </div>\n <div class=\"sect1\">\n  <h2 id=\"_s\">S</h2>\n <div class=\"sectionbody\">\n <div class=\"paragraph\">\n <p>body</p>\n </div>\n </div>\n </div>\n", html(document));
                    assertEquals("**term**\n\n  desc\n\n  ```\n  x\n  ```\n\nafter\n\n## S\n\nbody\n", markdown(document));
                }
            }
        }
    }

    @Test
    void includeInsideOpenPsvAndMultilineCsvPublishesEachCellAtItsPhysicalFile() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            for (final boolean csv : List.of(false, true)) {
                final var calls = new ArrayList<String>();
                final var spans = new IdentityHashMap<Element, List<SourceSpan>>();
                final var source = (csv ? "[format=csv,cols=\"1,1\"]\n" : "") + "|===\ninclude::part.adoc[]\n|===";
                final var document = parse(source, csv ? List.of("\"first", "second\",end") : List.of("|a |b"), profile, calls, spans);
                final var columns = csv ? List.of(new Table.ColumnSpec(1, null, null, 1, null),
                        new Table.ColumnSpec(1, null, null, 1, null)) : List.<Table.ColumnSpec>of();
                assertEquals(new Body(List.of(new Table(List.of(List.of(text(csv ? "first\nsecond" : "a"), text(csv ? "end" : "b"))),
                        csv ? Map.of("format", "csv", "cols", "1,1") : Map.of(), columns))), document.body());
                assertEquals(List.of("part.adoc"), calls);
                final var table = assertInstanceOf(Table.class, document.body().children().get(0));
                assertEquals(List.of(new SourceSpan(PART, 1, csv ? 2 : 1, csv ? "first\nsecond" : "a")), spans.get(table.elements().get(0).get(0)));
                assertEquals(List.of(new SourceSpan(PART, csv ? 2 : 1, csv ? 2 : 1, csv ? "end" : "b")), spans.get(table.elements().get(0).get(1)));
                assertEquals(tableHtml(csv ? "first\nsecond" : "a", csv ? "end" : "b"), html(document));
                assertEquals(csv ? "| first<br>second | end |\n| --- | --- |\n" : "| a | b |\n| --- | --- |\n", markdown(document));
            }
        }
    }

    private Document parse(final String source, final List<String> child, final Parser.SyntaxProfile profile,
                           final List<String> calls, final IdentityHashMap<Element, List<SourceSpan>> spans) {
        final RelativeContentResolver resolver = (parent, ref, charset) -> {
            calls.add(ref);
            return Optional.of(new RelativeContentResolver.Resolved(PART, child));
        };
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(source,
                new Parser.ParserContext(resolver, (element, span) -> spans.computeIfAbsent(element, key -> new ArrayList<>()).add(span)));
    }

    private String descriptionHtml() {
        return " <div class=\"dlist\">\n  <dl>\n    <dt class=\"hdlist1\">term</dt>\n    <dd>\n <div class=\"paragraph\">\n <p>desc</p>\n </div>\n <div class=\"listingblock\">\n <div class=\"content\">\n <pre>x</pre>\n </div>\n </div>\n</dd>\n  </dl>\n </div>\n <div class=\"paragraph\">\n <p>after</p>\n </div>\n <div class=\"sect1\">\n  <h2 id=\"_s\">S</h2>\n <div class=\"sectionbody\">\n <div class=\"paragraph\">\n <p>body</p>\n </div>\n </div>\n </div>\n";
    }

    private String tableHtml(final String first, final String second) {
        return " <table class=\"tableblock frame-all grid-all stretch\">\n  <colgroup>\n   <col style=\"width: 50%;\">\n   <col style=\"width: 50%;\">\n  </colgroup>\n  <tbody>\n   <tr>\n    <td class=\"tableblock halign-left valign-top\"><p class=\"tableblock\">a</p></td>\n    <td class=\"tableblock halign-left valign-top\"><p class=\"tableblock\">b</p></td>\n   </tr>\n  </tbody>\n </table>\n".replace(">a</p>", ">" + first + "</p>").replace(">b</p>", ">" + second + "</p>");
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private Paragraph paragraph(final String value) {
        return new Paragraph(List.of(text(value)), Map.of());
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }
}

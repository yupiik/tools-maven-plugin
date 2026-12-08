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

import io.yupiik.asciidoc.model.Admonition;
import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.OpenBlock;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** B13 finite positive container/section compositions; actual Ruby 2.0.26 was run first.
 * Trailing-text, nested-inline and quote-envelope differences are external handoffs.
 */
class BoundedConditionalAcceptanceTest {
    @TestFactory
    Stream<DynamicTest> conditionalContainersAndSiblingSections() {
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.of("B13-note", "B13-example", "B13-open", "B13-cell", "B13-section").map(id ->
                DynamicTest.dynamicTest(profile + ":" + id, () -> {
                    final var warnings = new ArrayList<String>();
                    final var document = new Parser(new Parser.Configuration().setSyntaxProfile(profile).setWarning(warnings::add))
                            .parse(input(id), new Parser.ParserContext(null));
                    assertEquals(expectedBody(id), document.body());
                    assertEquals(expectedHtml(id), html(document));
                    assertEquals(expectedMarkdown(id), markdown(document));
                    assertEquals(List.of(), warnings);
                })));
    }

    private Body expectedBody(final String id) {
        final var children = List.<Element>of(text("one"), text("two"));
        return new Body(switch (id) {
            case "B13-note" -> List.of(new Admonition(Admonition.Level.NOTE,
                    new Paragraph(List.of(paragraph("one"), paragraph("two")), Map.of()), Map.of()));
            case "B13-example" -> List.of(new OpenBlock(children, Map.of("", "example")));
            case "B13-open" -> List.of(new OpenBlock(children, Map.of()));
            case "B13-cell" -> List.of(new Table(List.of(List.of(new Paragraph(List.of(paragraph("one"), paragraph("two")),
                    Map.of("table-cell-style", "a")))), Map.of(), List.of()));
            case "B13-section" -> List.of(new Section(2, text("First"), List.of(text("body")), Map.of()),
                    new Section(2, text("Second"), List.of(text("other")), Map.of()));
            default -> throw new IllegalArgumentException(id);
        });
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
    private String input(final String id) {
        return switch (id) {
            case "B13-note" -> ":yes:\n\n[NOTE]\n====\nifdef::yes[]\none\n\ntwo\nendif::[]\n====";
            case "B13-example" -> ":yes:\n\n====\nifdef::yes[]\none\n\ntwo\nendif::[]\n====";
            case "B13-open" -> ":yes:\n\n--\nifdef::yes[]\none\n\ntwo\nendif::[]\n--";
            case "B13-cell" -> ":yes:\n\n|===\na|\nifdef::yes[]\none\n\ntwo\nendif::[]\n|===";
            case "B13-section" -> ":yes:\n:toc:\n\n== First\n\nbody\n\nifdef::yes[]\n== Second\n\nother\nendif::[]";
            default -> throw new IllegalArgumentException(id);
        };
    }
    private String expectedHtml(final String id) {
        return switch (id) {
            case "B13-note" -> " <div class=\"admonitionblock note\">\n  <table>\n     <tr>\n      <td class=\"icon\">\n     <div class=\"title\">Note</div>\n       </td>\n      <td class=\"content\">\n <div class=\"paragraph\">\n <p>one</p>\n </div>\n <div class=\"paragraph\">\n <p>two</p>\n </div>\n</td>\n   </tr>\n  </table>\n </div>\n";
            case "B13-example" -> " <div class=\"exampleblock\">\n  <div class=\"content\">\n <div class=\"paragraph\">\n <p>one</p>\n </div>\n <div class=\"paragraph\">\n <p>two</p>\n </div>\n  </div>\n </div>\n";
            case "B13-open" -> " <div class=\"openblock\">\n  <div class=\"content\">\n <div class=\"paragraph\">\n <p>one</p>\n </div>\n <div class=\"paragraph\">\n <p>two</p>\n </div>\n  </div>\n </div>\n";
            case "B13-cell" -> " <table class=\"tableblock frame-all grid-all stretch\">\n  <colgroup>\n   <col style=\"width: 100%;\">\n  </colgroup>\n  <tbody>\n   <tr>\n    <td class=\"tableblock halign-left valign-top\"><div class=\"content\">\n <div class=\"paragraph\">\n <p>one</p>\n </div>\n <div class=\"paragraph\">\n <p>two</p>\n </div>\n</div>\n</td>\n   </tr>\n  </tbody>\n </table>\n";
            case "B13-section" -> " <div id=\"toc\" class=\"toc\">\n  <div id=\"toctitle\">Table of Contents</div>\n <ul class=\"sectlevel1\">\n <li><a href=\"#_first\">First</a>\n </li>\n <li><a href=\"#_second\">Second</a>\n </li>\n </ul>\n </div>\n <div class=\"sect1\">\n  <h2 id=\"_first\">First</h2>\n <div class=\"sectionbody\">\n <div class=\"paragraph\">\n <p>body</p>\n </div>\n </div>\n </div>\n <div class=\"sect1\">\n  <h2 id=\"_second\">Second</h2>\n <div class=\"sectionbody\">\n <div class=\"paragraph\">\n <p>other</p>\n </div>\n </div>\n </div>\n";
            default -> throw new IllegalArgumentException(id);
        };
    }
    private String expectedMarkdown(final String id) {
        return switch (id) {
            case "B13-note" -> "> [!NOTE]\n> one\n>\n> two\n";
            case "B13-example" -> "one\n\ntwo\n";
            case "B13-open" -> "one\n\ntwo\n";
            case "B13-cell" -> "| one<br><br>two |\n| --- |\n";
            case "B13-section" -> "**Table of Contents**\n\n- [First](#_first)\n- [Second](#_second)\n\n<a id=\"_first\"></a>\n## First\n\nbody\n\n<a id=\"_second\"></a>\n## Second\n\nother\n";
            default -> throw new IllegalArgumentException(id);
        };
    }
}

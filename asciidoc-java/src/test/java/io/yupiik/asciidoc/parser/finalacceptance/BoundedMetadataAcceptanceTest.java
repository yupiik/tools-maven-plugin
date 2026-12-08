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
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.model.OpenBlock;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.PassthroughBlock;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** B09 missing delimiter families. Ruby 2.0.26 confirms attachment and title ownership.
 * Java HTML/Markdown serializers are asserted exactly, not normalized to Ruby bytes.
 * Bibliography and section/rule failures are retained externally, not accepted here.
 */
class BoundedMetadataAcceptanceTest {
    @TestFactory
    Stream<DynamicTest> metadataBoundaries() {
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.of("B09-literal-0", "B09-literal-1", "B09-literal-2", "B09-example-0", "B09-example-1", "B09-example-2", "B09-sidebar-0", "B09-sidebar-1", "B09-sidebar-2", "B09-pass-0", "B09-pass-1", "B09-pass-2", "B09-open-0", "B09-open-1", "B09-open-2", "B09-anchor-standalone", "B09-anchor-header").map(id ->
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
        if (id.startsWith("B09-anchor")) {
            final var options = Map.of("nowrap", "true", "", "y");
            return new Body(List.of(new Paragraph(List.of(new Text(List.of(), "", Map.of("id", "id", "anchor", "")),
                    new Link("x", new Text(List.of(), "y", options), options)), Map.of())));
        }
        final var parts = id.split("-");
        final var kind = parts[1];
        final boolean attached = !"2".equals(parts[2]);
        final var options = new HashMap<String, String>();
        if (attached) {
            options.put("title", "Title");
        }
        if ("sidebar".equals(kind) || "example".equals(kind)) {
            options.put("", kind);
        }
        final Element block = switch (kind) {
            case "literal" -> new Listing("text", Map.copyOf(options));
            case "pass" -> new PassthroughBlock("text", Map.copyOf(options));
            default -> new OpenBlock(List.of(text("text")), Map.copyOf(options));
        };
        return new Body(attached ? List.of(new UnOrderedList(List.of(new Paragraph(List.of(paragraph("item"), block), Map.of())), Map.of())) :
                List.of(new UnOrderedList(List.of(text("item")), Map.of()), block));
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
            case "B09-literal-0" -> "* item\n+\n.Title\n....\ntext\n....";
            case "B09-literal-1" -> "* item\n+\n.Title\n\n....\ntext\n....";
            case "B09-literal-2" -> "* item\n+\n.Title\n\n\n....\ntext\n....";
            case "B09-example-0" -> "* item\n+\n.Title\n====\ntext\n====";
            case "B09-example-1" -> "* item\n+\n.Title\n\n====\ntext\n====";
            case "B09-example-2" -> "* item\n+\n.Title\n\n\n====\ntext\n====";
            case "B09-sidebar-0" -> "* item\n+\n.Title\n****\ntext\n****";
            case "B09-sidebar-1" -> "* item\n+\n.Title\n\n****\ntext\n****";
            case "B09-sidebar-2" -> "* item\n+\n.Title\n\n\n****\ntext\n****";
            case "B09-pass-0" -> "* item\n+\n.Title\n++++\ntext\n++++";
            case "B09-pass-1" -> "* item\n+\n.Title\n\n++++\ntext\n++++";
            case "B09-pass-2" -> "* item\n+\n.Title\n\n\n++++\ntext\n++++";
            case "B09-open-0" -> "* item\n+\n.Title\n--\ntext\n--";
            case "B09-open-1" -> "* item\n+\n.Title\n\n--\ntext\n--";
            case "B09-open-2" -> "* item\n+\n.Title\n\n\n--\ntext\n--";
            case "B09-anchor-standalone" -> "[[id]]link:x[y]";
            case "B09-anchor-header" -> "= Doc\n\n[[id]]link:x[y]";
            default -> throw new IllegalArgumentException(id);
        };
    }
    private String expectedHtml(final String id) {
        return switch (id) {
            case "B09-literal-0" -> " <div class=\"ulist\">\n <ul>\n  <li>\n   <p>item</p>\n <div class=\"literalblock\">\n<div class=\"title\">Title</div>\n <div class=\"content\">\n <pre>text</pre>\n </div>\n </div>\n  </li>\n </ul>\n </div>\n";
            case "B09-literal-1" -> " <div class=\"ulist\">\n <ul>\n  <li>\n   <p>item</p>\n <div class=\"literalblock\">\n<div class=\"title\">Title</div>\n <div class=\"content\">\n <pre>text</pre>\n </div>\n </div>\n  </li>\n </ul>\n </div>\n";
            case "B09-literal-2" -> " <div class=\"ulist\">\n <ul>\n  <li>\n <p>item</p>\n  </li>\n </ul>\n </div>\n <div class=\"literalblock\">\n <div class=\"content\">\n <pre>text</pre>\n </div>\n </div>\n";
            case "B09-example-0" -> " <div class=\"ulist\">\n <ul>\n  <li>\n   <p>item</p>\n <div class=\"exampleblock\">\n<div class=\"title\">Example 1. Title</div>\n  <div class=\"content\">\n <div class=\"paragraph\">\n <p>text</p>\n </div>\n  </div>\n </div>\n  </li>\n </ul>\n </div>\n";
            case "B09-example-1" -> " <div class=\"ulist\">\n <ul>\n  <li>\n   <p>item</p>\n <div class=\"exampleblock\">\n<div class=\"title\">Example 1. Title</div>\n  <div class=\"content\">\n <div class=\"paragraph\">\n <p>text</p>\n </div>\n  </div>\n </div>\n  </li>\n </ul>\n </div>\n";
            case "B09-example-2" -> " <div class=\"ulist\">\n <ul>\n  <li>\n <p>item</p>\n  </li>\n </ul>\n </div>\n <div class=\"exampleblock\">\n  <div class=\"content\">\n <div class=\"paragraph\">\n <p>text</p>\n </div>\n  </div>\n </div>\n";
            case "B09-sidebar-0" -> " <div class=\"ulist\">\n <ul>\n  <li>\n   <p>item</p>\n <div class=\"sidebarblock\">\n  <div class=\"content\">\n<div class=\"title\">Title</div>\n <div class=\"paragraph\">\n <p>text</p>\n </div>\n  </div>\n </div>\n  </li>\n </ul>\n </div>\n";
            case "B09-sidebar-1" -> " <div class=\"ulist\">\n <ul>\n  <li>\n   <p>item</p>\n <div class=\"sidebarblock\">\n  <div class=\"content\">\n<div class=\"title\">Title</div>\n <div class=\"paragraph\">\n <p>text</p>\n </div>\n  </div>\n </div>\n  </li>\n </ul>\n </div>\n";
            case "B09-sidebar-2" -> " <div class=\"ulist\">\n <ul>\n  <li>\n <p>item</p>\n  </li>\n </ul>\n </div>\n <div class=\"sidebarblock\">\n  <div class=\"content\">\n <div class=\"paragraph\">\n <p>text</p>\n </div>\n  </div>\n </div>\n";
            case "B09-pass-0" -> " <div class=\"ulist\">\n <ul>\n  <li>\n   <p>item</p>\ntext\n  </li>\n </ul>\n </div>\n";
            case "B09-pass-1" -> " <div class=\"ulist\">\n <ul>\n  <li>\n   <p>item</p>\ntext\n  </li>\n </ul>\n </div>\n";
            case "B09-pass-2" -> " <div class=\"ulist\">\n <ul>\n  <li>\n <p>item</p>\n  </li>\n </ul>\n </div>\ntext";
            case "B09-open-0" -> " <div class=\"ulist\">\n <ul>\n  <li>\n   <p>item</p>\n <div class=\"openblock\">\n<div class=\"title\">Title</div>\n  <div class=\"content\">\n <div class=\"paragraph\">\n <p>text</p>\n </div>\n  </div>\n </div>\n  </li>\n </ul>\n </div>\n";
            case "B09-open-1" -> " <div class=\"ulist\">\n <ul>\n  <li>\n   <p>item</p>\n <div class=\"openblock\">\n<div class=\"title\">Title</div>\n  <div class=\"content\">\n <div class=\"paragraph\">\n <p>text</p>\n </div>\n  </div>\n </div>\n  </li>\n </ul>\n </div>\n";
            case "B09-open-2" -> " <div class=\"ulist\">\n <ul>\n  <li>\n <p>item</p>\n  </li>\n </ul>\n </div>\n <div class=\"openblock\">\n  <div class=\"content\">\n <div class=\"paragraph\">\n <p>text</p>\n </div>\n  </div>\n </div>\n";
            case "B09-anchor-standalone" -> " <div class=\"paragraph\">\n <p><a id=\"id\"></a><a href=\"x\">y</a></p>\n </div>\n";
            case "B09-anchor-header" -> " <div class=\"paragraph\">\n <p><a id=\"id\"></a><a href=\"x\">y</a></p>\n </div>\n";
            default -> throw new IllegalArgumentException(id);
        };
    }
    private String expectedMarkdown(final String id) {
        return switch (id) {
            case "B09-literal-0" -> "- item\n\n  **Title**\n\n  ```\n  text\n  ```\n";
            case "B09-literal-1" -> "- item\n\n  **Title**\n\n  ```\n  text\n  ```\n";
            case "B09-literal-2" -> "- item\n\n```\ntext\n```\n";
            case "B09-example-0" -> "- item\n\n  **Title**\n\n  text\n";
            case "B09-example-1" -> "- item\n\n  **Title**\n\n  text\n";
            case "B09-example-2" -> "- item\n\ntext\n";
            case "B09-sidebar-0" -> "- item\n\n  **Title**\n\n  text\n";
            case "B09-sidebar-1" -> "- item\n\n  **Title**\n\n  text\n";
            case "B09-sidebar-2" -> "- item\n\ntext\n";
            case "B09-pass-0" -> "- item\n\n  text\n";
            case "B09-pass-1" -> "- item\n\n  text\n";
            case "B09-pass-2" -> "- item\n\ntext\n";
            case "B09-open-0" -> "- item\n\n  **Title**\n\n  text\n";
            case "B09-open-1" -> "- item\n\n  **Title**\n\n  text\n";
            case "B09-open-2" -> "- item\n\ntext\n";
            case "B09-anchor-standalone" -> "<a id=\"id\"></a>[y](x)\n";
            case "B09-anchor-header" -> "# Doc\n\n<a id=\"id\"></a>[y](x)\n";
            default -> throw new IllegalArgumentException(id);
        };
    }
}

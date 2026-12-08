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
package io.yupiik.asciidoc.parser.finalblockcompletion;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.HorizontalRule;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Exact finite rule and conditional/list compositions independently captured on Ruby 2.0.26. */
class ListContinuationCompletionTest {
    @TestFactory
    Stream<DynamicTest> continuedRuleCompletesAtTheNextBlankWithOrWithoutPendingTitle() {
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.of("", ".Title\n\n")
                .map(metadata -> DynamicTest.dynamicTest(profile + ":" + metadata, () -> {
                    final var warnings = new ArrayList<String>();
                    final var document = parser(profile, warnings).parse("* item\n+\n" + metadata + "'''\n\nafter",
                            new Parser.ParserContext(null));
                    assertEquals(new Body(List.of(list(new Paragraph(List.of(paragraph("item"),
                            new HorizontalRule(metadata.isEmpty() ? Map.of() : Map.of("title", "Title"))), Map.of())), text("after"))), document.body());
                    assertEquals(" <div class=\"ulist\">\n <ul>\n  <li>\n   <p>item</p>\n <hr>\n  </li>\n </ul>\n </div>\n" +
                            " <div class=\"paragraph\">\n <p>after</p>\n </div>\n", html(document));
                    assertEquals(List.of(), warnings);
                })));
    }

    @TestFactory
    Stream<DynamicTest> conditionalWrappingAListKeepsItsSiblingOutside() {
        return Stream.of(Parser.SyntaxProfile.values()).map(profile -> DynamicTest.dynamicTest(profile.name(), () -> {
            final var warnings = new ArrayList<String>();
            final var document = parser(profile, warnings).parse(":yes:\n\nifdef::yes[]\n* one\n* two\nendif::[]\n\nafter",
                    new Parser.ParserContext(null));
            assertEquals(new Body(List.of(list(text("one"), text("two")), text("after"))), document.body());
            assertEquals(" <div class=\"ulist\">\n <ul>\n  <li>\n <p>one</p>\n  </li>\n  <li>\n <p>two</p>\n  </li>\n </ul>\n </div>\n" +
                    " <div class=\"paragraph\">\n <p>after</p>\n </div>\n", html(document));
            assertEquals(List.of(), warnings);
        }));
    }

    @TestFactory
    Stream<DynamicTest> conditionalInsideContinuationDoesNotAttachItsSecondParagraphToTheItem() {
        return Stream.of(Parser.SyntaxProfile.values()).map(profile -> DynamicTest.dynamicTest(profile.name(), () -> {
            final var warnings = new ArrayList<String>();
            final var document = parser(profile, warnings).parse(":yes:\n\n* item\n+\nifdef::yes[]\none\n\ntwo\nendif::[]\n\nafter",
                    new Parser.ParserContext(null));
            assertEquals(new Body(List.of(list(new Paragraph(List.of(paragraph("item"), paragraph("one")), Map.of())),
                    text("two"), text("after"))), document.body());
            assertEquals(" <div class=\"ulist\">\n <ul>\n  <li>\n   <p>item</p>\n" +
                    " <div class=\"paragraph\">\n <p>one</p>\n </div>\n  </li>\n </ul>\n </div>\n" +
                    " <div class=\"paragraph\">\n <p>two</p>\n </div>\n" +
                    " <div class=\"paragraph\">\n <p>after</p>\n </div>\n", html(document));
            assertEquals(List.of(), warnings);
        }));
    }

    private Parser parser(final Parser.SyntaxProfile profile, final List<String> warnings) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile).setWarning(warnings::add));
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private Paragraph paragraph(final String value) {
        return new Paragraph(List.of(text(value)), Map.of());
    }

    private UnOrderedList list(final Element... children) {
        return new UnOrderedList(List.of(children), Map.of());
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }
}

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
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Finite Ruby 2.0.26 controls: U+2022 is a marker, not a Unicode punctuation class. */
class UnicodeListCompletionTest {
    @TestFactory
    Stream<DynamicTest> unicodeMarkersAndLiteralControls() {
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.concat(
                Stream.of(
                        new Case("\u2022 first\n\u2022 second", list(text("first"), text("second"))),
                        new Case("\u2022\titem", list(text("item"))),
                        new Case("intro\n\u2022 first", text("intro\n\u2022 first")),
                        new Case("\u2022\u2022 nested", text("\u2022\u2022 nested"))),
                Stream.of("\u2023", "\u25e6", "\u2043", "\u2219", "\u25aa", "\u25cf").flatMap(marker ->
                        Stream.of(marker + " first\n" + marker + " second", "intro\n" + marker + " first",
                                        marker + marker + " nested", marker + "\titem")
                                .map(source -> new Case(source, text(source)))))
                .map(test -> DynamicTest.dynamicTest(profile + ":" + test.source(), () -> {
                    final var document = parser(profile).parse(test.source(), new Parser.ParserContext(null));
                    assertEquals(new Body(List.of(test.expected())), document.body());
                    if (test.expected() instanceof Text literal) {
                        assertEquals(" <div class=\"paragraph\">\n <p>" + literal.value().replace("\u2022", "&bull;") +
                                "</p>\n </div>\n", html(document));
                    } else {
                        final var items = ((UnOrderedList) test.expected()).children().stream()
                                .map(item -> "  <li>\n <p>" + ((Text) item).value() + "</p>\n  </li>\n")
                                .reduce("", String::concat);
                        assertEquals(" <div class=\"ulist\">\n <ul>\n" + items + " </ul>\n </div>\n", html(document));
                    }
                })));
    }

    @TestFactory
    Stream<DynamicTest> mixedMarkersUseIdentityAndReturnToTheirRealAncestor() {
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.of(
                "\u2022 first\n* second\n\u2022 third", "* first\n\u2022 second\n* third",
                "\u2022 first\n- second\n\u2022 third", "- first\n\u2022 second\n- third")
                .map(source -> DynamicTest.dynamicTest(profile + ":" + source, () -> {
                    final var document = parser(profile).parse(source, new Parser.ParserContext(null));
                    assertEquals(new Body(List.of(list(new Paragraph(List.of(text("first"), list(text("second"))), Map.of()),
                            text("third")))), document.body());
                    assertEquals(" <div class=\"ulist\">\n <ul>\n  <li>\n   <p>first</p>\n" +
                            " <div class=\"ulist\">\n <ul>\n  <li>\n <p>second</p>\n  </li>\n </ul>\n </div>\n" +
                            "  </li>\n  <li>\n <p>third</p>\n  </li>\n </ul>\n </div>\n", html(document));
                })));
    }

    @TestFactory
    Stream<DynamicTest> decreasingStarWidthStillNestsUnlessTheMarkerIsAnAncestor() {
        return Stream.of(Parser.SyntaxProfile.values()).map(profile -> DynamicTest.dynamicTest(profile.name(), () -> {
            final var document = parser(profile).parse("\u2022 first\n** second\n* third\n\u2022 fourth", new Parser.ParserContext(null));
            assertEquals(new Body(List.of(list(new Paragraph(List.of(text("first"), list(new Paragraph(
                    List.of(text("second"), list(text("third"))), Map.of()))), Map.of()), text("fourth")))), document.body());
        }));
    }

    private Parser parser(final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile));
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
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

    private record Case(String source, Element expected) {
    }
}

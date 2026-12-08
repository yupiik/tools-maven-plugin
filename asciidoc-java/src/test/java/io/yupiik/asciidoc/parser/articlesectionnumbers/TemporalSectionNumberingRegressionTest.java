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
package io.yupiik.asciidoc.parser.articlesectionnumbers;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Uses only pre-existing public APIs so the same exact assertions can fail on the frozen baseline. */
class TemporalSectionNumberingRegressionTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void bodyEnableThenUnsetIsNotTheHeaderState(final Parser.SyntaxProfile profile) {
        final var doc = new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(
                "= R\n:toc:\n\n== Before\n\n:sectnums:\n\n== On\n\n:sectnums!:\n\n== After\n", new Parser.ParserContext(null));
        assertEquals(new Body(List.of(section("Before"), section("On"), section("After"))), doc.body());
        final var html = html(doc);
        assertEquals(List.of("<h2 id=\"_before\">Before</h2>", "<h2 id=\"_on\">1. On</h2>",
                "<h2 id=\"_after\">After</h2>"), html.lines().map(String::strip).filter(l -> l.startsWith("<h2")).toList());
        assertEquals(List.of("<li><a href=\"#_before\">Before</a>", "<li><a href=\"#_on\">1. On</a>",
                "<li><a href=\"#_after\">After</a>"), html.lines().map(String::strip).filter(l -> l.startsWith("<li><a")).toList());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void headerEnableDoesNotNumberUnsetBodyAndReenableContinues(final Parser.SyntaxProfile profile) {
        final var doc = new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(
                "= R\n:toc:\n:sectnums:\n\n== One\n\n:sectnums!:\n\n== Off\n\n:sectnums:\n\n== Two\n", new Parser.ParserContext(null));
        assertEquals(new Body(List.of(section("One"), section("Off"), section("Two"))), doc.body());
        final var html = html(doc);
        assertEquals(List.of("<h2 id=\"_one\">1. One</h2>", "<h2 id=\"_off\">Off</h2>",
                "<h2 id=\"_two\">2. Two</h2>"), html.lines().map(String::strip).filter(l -> l.startsWith("<h2")).toList());
        assertEquals(List.of("<li><a href=\"#_one\">1. One</a>", "<li><a href=\"#_off\">Off</a>",
                "<li><a href=\"#_two\">2. Two</a>"), html.lines().map(String::strip).filter(l -> l.startsWith("<li><a")).toList());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void headingsNeverRewriteAuthoredOrConfiguredDepth(final Parser.SyntaxProfile profile) {
        for (final boolean configured : List.of(false, true)) {
            final var defaults = configured ? Map.of("sectnumlevels", "1") : Map.<String, String>of();
            final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile).setGlobalAttributes(defaults));
            final var doc = parser.parse("= Depth\n:sectnums:\n" + (configured ? "" : ":sectnumlevels: 1\n") +
                    "\n== One\n\nvalue {sectnumlevels}\n\n=== Child\n\nvalue {sectnumlevels}\n",
                    new Parser.ParserContext(null));
            assertEquals(List.of("<p>value 1</p>", "<p>value 1</p>"), html(doc).lines().map(String::strip)
                    .filter(line -> line.startsWith("<p>value")).toList());
            assertEquals(configured ? Map.of("sectnumlevels", "1") : Map.of(), defaults);
        }
    }

    private static Element section(final String title) {
        return new Section(2, new Text(List.of(), title, Map.of()), List.of(), Map.of());
    }

    private static String html(final io.yupiik.asciidoc.model.Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")).setSkipGlobalContentWrapper(true));
        renderer.visit(document);
        return renderer.result();
    }
}

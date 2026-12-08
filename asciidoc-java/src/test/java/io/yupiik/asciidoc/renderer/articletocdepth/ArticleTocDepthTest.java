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
package io.yupiik.asciidoc.renderer.articletocdepth;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.VisitorSibling;
import io.yupiik.asciidoc.renderer.VisitorState;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.html.TocVisitor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArticleTocDepthTest {
    private static final Pattern LINKS = Pattern.compile("href=\"#([^\"]+)\"");

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void matchesRuby2026ParentDepth(final Case test) {
        final var attributes = Map.of("toc", test.macro() ? "macro" : "auto", "toclevels", Integer.toString(test.depth()), "noheader", "true");
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(test.profile()).setGlobalAttributes(attributes));
        final var document = parser.parse("= Title\n\n" + (test.macro() ? "toc::[levels=" + test.depth() + "]\n\n" : "") + test.body(), new Parser.ParserContext(null));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(attributes).setSkipGlobalContentWrapper(true));
        renderer.visit(document);
        final var html = renderer.result();
        assertEquals(test.links(), links(toc(html)), html);
        // Excluded navigation entries must remain real body headings, not be dropped from the parsed article.
        assertTrue(html.contains("id=\"_root\""), html);
        assertTrue(html.contains("id=\"" + (test.name().equals("skip") || test.name().equals("mixed") || test.name().equals("normal") || test.name().equals("levelzero") ? "_deep" : "_child") + "\""), html);
    }

    private static Stream<Case> cases() {
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.of(false, true).flatMap(macro -> IntStream.rangeClosed(1, 4).boxed().flatMap(depth -> Stream.of(
                new Case("start2", "=== Root\n\n==== Child\n", depth, macro, profile, depth < 3 ? List.of("_root") : List.of("_root", "_child")),
                new Case("start3", "==== Root\n\n===== Child\n", depth, macro, profile, depth < 4 ? List.of("_root") : List.of("_root", "_child")),
                new Case("skip", "== Root\n\n==== Deep\n\n=== Child\n", depth, macro, profile, depth == 1 ? List.of("_root") : List.of("_root", "_deep", "_child")),
                new Case("mixed", "=== Earlier\n\n== Root\n\n==== Deep\n\n=== Child\n", depth, macro, profile, depth == 1 ? List.of("_earlier", "_root") : List.of("_earlier", "_root", "_deep", "_child")),
                new Case("levelzero", "= Part\n\n== Root\n\n=== Child\n\n==== Deep\n", depth, macro, profile, depth == 1 ? List.of("_part", "_root") : depth == 2 ? List.of("_part", "_root", "_child") : List.of("_part", "_root", "_child", "_deep")),
                new Case("normal", "== Root\n\n=== Child\n\n==== Deep\n", depth, macro, profile, depth == 1 ? List.of("_root") : depth == 2 ? List.of("_root", "_child") : List.of("_root", "_child", "_deep"))))));
    }

    @Test
    void exactSchemaShapeAndManualConstructorContracts() {
        final var body = new Body(List.of(section(3, "Root", List.of(section(4, "First", List.of()), section(4, "Second", List.of()), section(4, "Third", List.of())))));
        final List<IntFunction<TocVisitor>> constructors = List.of(
                depth -> new TocVisitor(depth, 1),
                depth -> new TocVisitor(depth, 1, "_", "_"),
                depth -> new TocVisitor(new VisitorSibling(), key -> null, depth, 1),
                depth -> new TocVisitor(new VisitorState(new VisitorSibling(), key -> null), depth, 1),
                depth -> new TocVisitor(new TocVisitor.Configuration().setState(new VisitorState(new VisitorSibling(), key -> null)).setIndexes(true).setToclevels(depth).setCurrentLevel(1)));
        for (final var constructor : constructors) {
            final var toc = constructor.apply(2);
            toc.visitBody(body);
            assertEquals(" <ul class=\"sectlevel2\">\n <li><a href=\"#_root\">Root</a></li>\n </ul>\n", toc.result().toString());
            final var deeper = constructor.apply(3);
            deeper.visitBody(body);
            assertEquals(List.of("_root", "_first", "_second", "_third"), links(deeper.result().toString()));
        }
        final var excluded = new TocVisitor(1, 2);
        excluded.visitBody(body);
        assertEquals("", excluded.result().toString());
    }

    private static Section section(final int level, final String title, final List<Element> children) {
        return new Section(level, new Text(List.of(), title, Map.of()), children, Map.of());
    }

    private static List<String> links(final String toc) {
        return LINKS.matcher(toc).results().map(match -> match.group(1)).toList();
    }

    private static String toc(final String html) {
        final int start = html.indexOf(" <div id=\"toc\"");
        assertTrue(start != -1, html);
        final int end = html.indexOf(" </div>\n", start);
        return html.substring(start, end);
    }

    private record Case(String name, String body, int depth, boolean macro, Parser.SyntaxProfile profile, List<String> links) {
    }
}

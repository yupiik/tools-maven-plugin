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
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Map;
import static java.util.stream.Collectors.joining;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockReviewRegressionTest {
    @Test
    void simpleAdmonitionFinishesEscapedReplacementsOnlyOnce() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            for (final boolean full : List.of(false, true)) {
                final var parser = parser(profile);
                final var source = "NOTE: \\(C) and \\...\n<<<\nKeep this too";
                final var context = new Parser.ParserContext(null);
                final var body = full ? parser.parse(source, context).body() : parser.parseBody(source, context);
                final var note = assertInstanceOf(Admonition.class, body.children().get(0));
                assertEquals("(C) and ...\n<<<\nKeep this too", text(note.content()));
                final var html = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                        .setAttributes(Map.of("noheader", "true")));
                html.visitBody(body);
                assertTrue(html.result().contains("(C) and ..."), html.result());
                final var markdown = new GithubFlavoredMarkdownRenderer();
                markdown.visitBody(body);
                assertTrue(markdown.result().contains("(C) and ..."), markdown.result());
            }
        }
    }

    @Test
    void simpleAdmonitionRetainsUnseparatedPageBreakHeadingAndRuleText() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            for (final boolean full : List.of(false, true)) {
                for (final var first : List.of("Keep this", "== Keep this", "<<<")) {
                    for (final var middle : List.of("<<<", "== Section", "'''")) {
                        final var elements = parse(profile, full, "NOTE: " + first + "\n" + middle + "\nKeep this too");
                        assertEquals(1, elements.size());
                        final var note = assertInstanceOf(Admonition.class, elements.get(0));
                        assertEquals(first + "\n" + middle + "\nKeep this too", text(note.content()));
                    }
                }
            }
        }
    }

    @Test
    void mismatchedCommentFencesDoNotResolveIncludesOrEvaluateHiddenConditionals() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            for (final boolean full : List.of(false, true)) {
                for (final var opener : List.of("////", "/////")) {
                    final var other = opener.length() == 4 ? "/////" : "////";
                    final var calls = new ArrayList<String>();
                    final var context = new Parser.ParserContext((ref, charset) -> {
                        calls.add(ref);
                        return Optional.of(List.of("resolved"));
                    });
                    final var source = opener + "\t\n" + other + "\n" + opener + "\u3000\ninclude::hidden.adoc[]\n" +
                            "ifeval::[broken expression]\n" + opener + " \n\nvisible\n\ninclude::shown.adoc[]";
                    final var parser = parser(profile);
                    final var body = full ? parser.parse(source, context).body() : parser.parseBody(source, context);
                    assertEquals(List.of("shown.adoc"), calls);
                    assertEquals(List.of("visible", "resolved"), body.children().stream().map(this::text).toList());
                }
            }
        }
    }

    @Test
    void nativeHeadingsRequireASeparatorAndFirstColumnButBroadStaysPermissive() {
        for (final boolean full : List.of(false, true)) {
            final var noSpace = parse(Parser.SyntaxProfile.ASCIIDOCTOR, full, "==Not a heading\n\nbody");
            assertEquals("==Not a heading", text(noSpace.get(0)));
            assertTrue(noSpace.stream().noneMatch(Section.class::isInstance));
            final var indented = parse(Parser.SyntaxProfile.ASCIIDOCTOR, full, " == Not a heading\n\nbody");
            assertTrue(indented.stream().noneMatch(Section.class::isInstance));
            assertEquals("== Not a heading", assertInstanceOf(Listing.class, indented.get(0)).value().strip());
            for (final var source : List.of("==Not a heading", " == Not a heading")) {
                assertInstanceOf(Section.class, parse(Parser.SyntaxProfile.BROAD, full, source + "\n\nbody").get(0));
            }
            assertInstanceOf(Section.class, parse(Parser.SyntaxProfile.ASCIIDOCTOR, full, "== Heading\n\nbody").get(0));
            assertEquals("before\n==Not a heading", text(parse(Parser.SyntaxProfile.ASCIIDOCTOR, full,
                    "before\n==Not a heading").get(0)));
        }
    }

    @Test
    void includedBodyOriginsSurviveClosedAndEofRecoveredCompoundBlocks() {
        final RelativeContentResolver resolver = (parent, ref, charset) -> Optional.of(
                new RelativeContentResolver.Resolved(Path.of("parts/part.adoc"), List.of("body")));
        for (final var profile : Parser.SyntaxProfile.values()) {
            for (final var opening : List.of("--", "====", "****", "____", "[NOTE]\n====", "[verse]\n____")) {
                final var fence = opening.substring(opening.lastIndexOf('\n') + 1);
                for (final boolean closed : List.of(false, true)) {
                    final var spans = new ArrayList<SourceSpan>();
                    final var lines = new ArrayList<>(List.of("Root paragraph.", ""));
                    lines.addAll(opening.lines().toList());
                    lines.add("include::part.adoc[]");
                    if (closed) {
                        lines.add(fence);
                    }
                    parser(profile).parse(Path.of("root.adoc"), lines, new Parser.ParserContext(resolver, (element, span) -> {
                        if (element instanceof Text value && "body".equals(value.value()) ||
                                element instanceof Paragraph paragraph && "body".equals(text(paragraph))) {
                            spans.add(span);
                        }
                    }));
                    assertTrue(!spans.isEmpty(), opening + " closed=" + closed);
                    for (final var span : spans) {
                        assertEquals(new SourceSpan(Path.of("parts/part.adoc"), 1, 1, "body"), span,
                                opening + " closed=" + closed);
                    }
                }
            }
        }
    }

    private Parser parser(final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile));
    }

    private List<Element> parse(final Parser.SyntaxProfile profile, final boolean full, final String source) {
        final var parser = parser(profile);
        final var context = new Parser.ParserContext((ref, charset) -> Optional.empty());
        return (full ? parser.parse(source, context).body() : parser.parseBody(source, context)).children();
    }

    private String text(final Element element) {
        if (element instanceof Text value) {
            return value.value();
        }
        return assertInstanceOf(Paragraph.class, element).children().stream().map(this::text)
                .collect(joining());
    }
}

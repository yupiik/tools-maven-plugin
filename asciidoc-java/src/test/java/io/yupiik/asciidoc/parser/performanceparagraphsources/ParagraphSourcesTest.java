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
package io.yupiik.asciidoc.parser.performanceparagraphsources;

import io.yupiik.asciidoc.model.Admonition;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.OrderedList;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceListener;
import io.yupiik.asciidoc.parser.block.BlockClassifier;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.block.ParagraphParser;
import io.yupiik.asciidoc.parser.engine.BlockEngine;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ParagraphSourcesTest {
    @Test
    void bothRetentionBranchesPreserveSingleAndMultipleOriginalLines() {
        for (final boolean wrapped : List.of(false, true)) {
            for (final var lines : List.of(List.of("original single"), List.of("first", "second"),
                    List.of("first", "second", "third"))) {
                final var paragraph = assembled(lines, wrapped, false);
                final var program = NormalSubstitutionProgram.from(paragraph.options());
                assertNotNull(program);
                assertEquals(String.join("\n", lines), program.source());
            }
        }
    }

    @Test
    void rewrittenLegacyReaderPreservesNullJoinSpellingInBothBranches() {
        // Reader.getNextLines() is a public mutable rewrite view. Keep the original null source
        // while supplying a readable non-null line; no reflection or production seam is needed.
        for (final boolean wrapped : List.of(false, true)) {
            for (final var lines : List.of(Arrays.<String>asList((String) null),
                    Arrays.asList("first", null), Arrays.asList(null, "last"), Arrays.<String>asList(null, null))) {
                final var paragraph = assembled(lines, wrapped, true);
                assertEquals(String.join("\n", lines), NormalSubstitutionProgram.from(paragraph.options()).source());
            }
        }
    }

    @Test
    void emptyParagraphDoesNotRetainAProgramOrCallTheLineParser() {
        final var calls = new ArrayList<String>();
        final var parser = paragraphParser();
        final var result = parser.parse(context(new Reader(List.of(""))), Map.of(),
                ParagraphParser.LineParser.staged((line, options) -> {
                    calls.add(line);
                    return List.of(text(line));
                }));
        assertEquals(List.of(), result.children());
        assertNull(NormalSubstitutionProgram.from(result.options()));
        assertEquals(List.of(), calls);
    }

    @Test
    void mutableAndImmutableCallerListsRemainUntouchedAcrossAssembly() {
        for (final boolean mutable : List.of(false, true)) {
            final var leaf = new Text(List.of(Text.Style.BOLD), "unchanged", Map.of());
            final List<Element> output = mutable ? new ArrayList<>(List.of(leaf)) : List.of(leaf);
            final var result = paragraphParser().parse(context(new Reader(List.of("first", "second", ""))), Map.of(),
                    ParagraphParser.LineParser.staged((line, options) -> output));
            assertEquals(List.of(leaf), output);
            assertSame(leaf, output.get(0));
            assertEquals(3, result.children().size());
            assertSame(leaf, result.children().get(0));
            assertSame(leaf, result.children().get(2));
            if (mutable) {
                output.clear();
                assertEquals(3, result.children().size());
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void genuineSingleAndWrappedPhysicalParagraphsKeepModelsAndSerialization(final Parser.SyntaxProfile profile) {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        final var single = parser.parse("Words...", new Parser.ParserContext(null));
        assertEquals("Words\u2026\u200b", assertInstanceOf(Text.class, single.body().children().get(0)).value());
        assertEquals(" <div class=\"paragraph\">\n <p>Words&hellip;&#8203;</p>\n </div>\n", html(single));
        assertEquals("Words\u2026\u200b", markdown(single).strip());
        final var multiple = parser.parse("first\nsecond", new Parser.ParserContext(null));
        assertEquals("first\nsecond", assertInstanceOf(Text.class, multiple.body().children().get(0)).value());
        assertEquals(" <div class=\"paragraph\">\n <p>first\nsecond</p>\n </div>\n", html(multiple));
        assertEquals("first\nsecond", markdown(multiple).strip());
        assertEquals(single, parser.parse("Words...", new Parser.ParserContext(null)));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void allFirstLineBlockRoutesAndListContinuationsRemainIndependent(final Parser.SyntaxProfile profile) {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        final var routes = Map.of("NOTE: notice", Admonition.class, "1. item", OrderedList.class,
                "* item", UnOrderedList.class, "- item", UnOrderedList.class,
                "term:: definition", DescriptionList.class, "term;; definition", DescriptionList.class);
        for (final var route : routes.entrySet()) {
            final var standalone = parser.parse(route.getKey(), new Parser.ParserContext(null));
            assertInstanceOf(route.getValue(), standalone.body().children().get(0));
            final var surrounding = parser.parse("before\n\n" + route.getKey() + "\n\nafter", new Parser.ParserContext(null));
            assertEquals(text("before"), surrounding.body().children().get(0));
            assertEquals(standalone.body().children().get(0), surrounding.body().children().get(1));
            assertEquals(text("after"), surrounding.body().children().get(2));
        }
        final var markerInText = parser.parse("head\n* not a new list\n\n* actual list", new Parser.ParserContext(null));
        assertEquals(text("head\n* not a new list"), markerInText.body().children().get(0));
        assertInstanceOf(UnOrderedList.class, markerInText.body().children().get(1));
        final var continued = parser.parse("* item\n+\n----\ncode\n----\n\nnext", new Parser.ParserContext(null));
        final var list = assertInstanceOf(UnOrderedList.class, continued.body().children().get(0));
        final var item = assertInstanceOf(Paragraph.class, list.children().get(0));
        assertTrue(item.children().stream().anyMatch(Code.class::isInstance));
        assertEquals(text("next"), continued.body().children().get(1));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void decliningExtensionsPreserveExactCallbacksAndRendering(final Parser.SyntaxProfile profile) {
        final var source = List.of("Words...", "wrapped `code", "ends`", "", "NOTE: notice", "", "* item", "+",
                "----", "code", "----", "", "term:: definition", "", "tail");
        final var original = List.copyOf(source);
        final var expected = capture(profile, source, false);
        final var declined = capture(profile, source, true);
        assertEquals(expected, declined);
        assertEquals(original, source);
        assertTrue(expected.get(0).contains("&#8203;"));
        assertEquals(expected, capture(profile, source, false));
        assertEquals(declined, capture(profile, source, true));
    }

    private static List<String> capture(final Parser.SyntaxProfile profile, final List<String> source, final boolean declining) {
        final var config = new Parser.Configuration().setSyntaxProfile(profile);
        final int[] declines = {0};
        if (declining) {
            for (final var precedence : Precedence.values()) {
                config.registerBlockParser("decline-" + precedence, precedence, () -> input -> {
                    declines[0]++;
                    return ParseAttempt.decline();
                });
                for (final var stage : InlineStage.values()) {
                    config.registerInlineParser(stage + "-" + precedence, stage, precedence, () -> input -> {
                        declines[0]++;
                        return ParseAttempt.decline();
                    });
                }
            }
        }
        final var callbacks = new ArrayList<String>();
        final var identities = new IdentityHashMap<Element, Integer>();
        final SourceListener listener = (element, span) -> callbacks.add(
                identities.computeIfAbsent(element, key -> identities.size()) + ":" + element.type() + ":" + span);
        final var document = new Parser(config).parse(source, new Parser.ParserContext(null, listener));
        for (final var element : document.body().children()) {
            assertTrue(identities.containsKey(element));
        }
        assertFalse(callbacks.isEmpty());
        if (declining) {
            assertTrue(declines[0] > 0);
        }
        return List.of(html(document), markdown(document), String.join("\n", callbacks));
    }

    private static Paragraph assembled(final List<String> original, final boolean wrapped, final boolean rewriteNull) {
        final var lines = new ArrayList<>(original);
        lines.add("");
        final var reader = new Reader(lines);
        if (rewriteNull) {
            for (int i = 0; i < original.size(); i++) {
                if (original.get(i) == null) {
                    reader.getNextLines().set(i, "visible");
                }
            }
        }
        if (wrapped && original.size() > 1) {
            // Make the normal open-span reader consume the physical lines before one callback.
            // The original retained source is unchanged by these legacy-reader rewrites.
            reader.getNextLines().set(0, "*" + reader.getNextLines().get(0));
            final int last = original.size() - 1;
            reader.getNextLines().set(last, reader.getNextLines().get(last) + "*");
        }
        return paragraphParser().parse(context(reader), Map.of(), ParagraphParser.LineParser.staged((line, options) ->
                List.of(wrapped ? new Paragraph(List.of(text(line)), Map.of()) : text(line))));
    }

    private static ParagraphParser paragraphParser() {
        final var scanner = new TextScanner();
        final var sibling = new ParserSibling(Map.of(), scanner);
        return new ParagraphParser(scanner, sibling, new BlockClassifier(scanner, sibling));
    }

    private static ParsingContext context(final Reader reader) {
        final var scanner = new TextScanner();
        final var sibling = new ParserSibling(Map.of(), scanner);
        final var engine = new BlockEngine(scanner, sibling, new OptionsParser(scanner));
        return ParsingContext.blocks(null, reader, line -> true, null, null, new HashMap<>(),
                true, false, false, false, false, true, false, engine, null);
    }

    private static Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private static String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private static String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }
}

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
package io.yupiik.asciidoc.parser.performancetablecells;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.engine.BlockEngine;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TableCellContextPreservationTest {
    @Test
    void plainStyledAndTitleLookingCellsRetainInlineParagraphs() {
        final var source = "[cols=\"1,1e,1s\"]\n|===\n|plain |plain |plain\n|.title |.title |.title\n|*rich* |_rich_ |`rich`\n|===";
        final var table = table(new Parser(), source, new Parser.ParserContext(null));
        assertEquals(text("plain"), table.elements().get(0).get(0));
        assertEquals(new Text(List.of(Text.Style.EMPHASIS), "plain", Map.of()), table.elements().get(0).get(1));
        assertEquals(new Text(List.of(Text.Style.BOLD), "plain", Map.of()), table.elements().get(0).get(2));
        assertEquals(text(".title"), table.elements().get(1).get(0));
        assertEquals(new Text(List.of(Text.Style.EMPHASIS), ".title", Map.of()), table.elements().get(1).get(1));
        assertEquals(new Text(List.of(Text.Style.BOLD), ".title", Map.of()), table.elements().get(1).get(2));
        assertTrue(html(new Parser(), source).contains("<strong>rich</strong>"));
    }

    @Test
    void richMultilineCellKeepsPhysicalDoubleReportOnTheReturnedIdentity() {
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var context = new Parser.ParserContext(null,
                (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span));
        final var table = table(new Parser(), "[cols=\"1,1\"]\n|===\n|*first*\nsecond |last\n|===", context);
        final var first = assertInstanceOf(Paragraph.class, table.elements().get(0).get(0));
        assertEquals(new Text(List.of(Text.Style.BOLD), "first", Map.of()), first.children().get(0));
        final var span = new SourceSpan(null, 3, 4, "*first*\nsecond");
        assertEquals(List.of(span, span), events.get(first));
        assertEquals(List.of(new SourceSpan(null, 4, 4, "last")), events.get(table.elements().get(0).get(1)));
    }

    @Test
    void separateParagraphsAndQuotedDataLineFeedsKeepTheirEnvelopes() {
        final var table = table(new Parser(), "[cols=\"1e\"]\n|===\n|first\n\nsecond\n|===", new Parser.ParserContext(null));
        final var group = assertInstanceOf(Paragraph.class, table.elements().get(0).get(0));
        assertEquals(2, group.children().size());
        for (final var child : group.children()) {
            assertInstanceOf(Paragraph.class, child);
        }
        final var csv = table(new Parser(), "[format=csv,cols=\"1,1\"]\n|===\n\"first\nsecond\",last\n|===", new Parser.ParserContext(null));
        assertEquals(text("first\nsecond"), csv.elements().get(0).get(0));
    }

    @Test
    void defaultMonospaceAndAsciiDocColumnsDoNotLoseTypedContentOrAttributeEffects() {
        final var source = ":word: initial\n[cols=\"1m,1a,1\"]\n|===\n|plain a|:word: changed\n\n* first\n* second\n|{word} {counter2:n:4}{counter:n}\n|===";
        final var output = html(new Parser(), source);
        assertTrue(output.contains("<code>plain</code>"), output);
        assertTrue(output.contains("<ul>"), output);
        assertTrue(output.contains("changed 5"), output);
        assertEquals(output, html(new Parser(), source));
    }

    @Test
    void decliningObserversActuallyRunForPlainCellsAndDoNotChangeOutput() {
        final var calls = new AtomicInteger();
        final var configuration = new Parser.Configuration();
        for (final var stage : InlineStage.values()) {
            for (final var precedence : Precedence.values()) {
                configuration.registerInlineParser(stage.name() + precedence.name(), stage, precedence, () -> input -> {
                    calls.incrementAndGet();
                    return ParseAttempt.decline();
                });
            }
        }
        final var source = "[cols=\"1,1,1m\"]\n|===\n|plain |.title |{counter:n}\n|===";
        assertEquals(html(new Parser(), source), html(new Parser(configuration), source));
        assertTrue(calls.get() > 0);
    }

    @Test
    void customScannerVirtualClassificationStillControlsPlainCellFallback() {
        final var calls = new AtomicInteger();
        final var scanner = new TextScanner() {
            @Override
            public boolean isPlainInlineCellText(final String value) {
                calls.incrementAndGet();
                return false;
            }
        };
        final var grammar = new BlockEngine(scanner, new ParserSibling(Map.of(), scanner), new OptionsParser(scanner));
        final var reader = new Reader(List.of("[cols=\"1,1\"]", "|===", "|plain |.title", "|==="));
        final var elements = grammar.blocks(ParsingContext.blocks(null, reader, line -> true, null,
                new IncludeState(0, true), new HashMap<>(), true, false, false, false, false, true, false,
                grammar, grammar.sourceProjector()));
        final var table = assertInstanceOf(Table.class, elements.get(0));
        assertEquals(List.of(List.of(text("plain"), text(".title"))), table.elements());
        assertTrue(calls.get() >= 2);
    }

    @Test
    void nestedIncludesKeepPhysicalOriginsBeforeContentAndCellNotifications() {
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var outer = Path.of("virtual", "outer.adoc");
        final var inner = Path.of("virtual", "inner.adoc");
        final var requests = new ArrayList<String>();
        final RelativeContentResolver resolver = (parent, ref, charset) -> {
            requests.add(parent + ":" + ref);
            return switch (ref) {
                case "outer.adoc" -> Optional.of(new RelativeContentResolver.Resolved(outer, List.of("include::inner.adoc[]")));
                case "inner.adoc" -> Optional.of(new RelativeContentResolver.Resolved(inner,
                        List.of("[cols=\"1,1\"]", "|===", "|*same*", "next |last", "|===")));
                default -> Optional.empty();
            };
        };
        final var context = new Parser.ParserContext(resolver,
                (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span));
        final var table = table(new Parser(), "include::outer.adoc[]", context);
        final var first = table.elements().get(0).get(0);
        final var span = new SourceSpan(inner, 3, 4, "*same*\nnext");
        assertEquals(List.of(span, span), events.get(first));
        assertEquals(2, requests.size());
        assertTrue(requests.get(1).contains("outer.adoc:inner.adoc"), requests.toString());
        assertFalse(first instanceof Text);
    }

    private static Table table(final Parser parser, final String source, final Parser.ParserContext context) {
        return assertInstanceOf(Table.class, parser.parseBody(source, context).children().get(0));
    }

    private static Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private static String html(final Parser parser, final String source) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "nofooter", "true")));
        renderer.visit(parser.parse(source, new Parser.ParserContext(null)));
        return renderer.result();
    }
}

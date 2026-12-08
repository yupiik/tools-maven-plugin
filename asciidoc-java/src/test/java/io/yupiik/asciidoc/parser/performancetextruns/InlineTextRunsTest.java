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
package io.yupiik.asciidoc.parser.performancetextruns;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.ParserRegistry;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.inline.InlineParser;
import io.yupiik.asciidoc.parser.internal.IncludeConfiguration;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class InlineTextRunsTest {
    @Test
    void plainEmptyStyledAndOptionBoundariesKeepTheOriginalCoalescingRules() {
        final var palette = List.<Element>of(text(""), text("a"), text("bc"), text(null),
                new Text(List.of(Text.Style.BOLD), "", Map.of()),
                new Text(List.of(Text.Style.ITALIC), "styled", Map.of()),
                new Text(List.of(), "", Map.of("role", "empty")),
                new Text(List.of(), "role", Map.of("role", "red")));
        for (final var first : palette) {
            for (final var second : palette) {
                for (final var third : palette) {
                    final var input = new ArrayList<>(List.of(first, second, third));
                    final var result = injected(input);
                    assertEquals(originalCoalescing(input), result, input.toString());
                    assertEquals(List.of(first, second, third), input, "Do not compact extension-owned output");
                    assertThrows(UnsupportedOperationException.class, () -> result.add(text("change")));
                    assertThrows(UnsupportedOperationException.class, () -> result.set(0, text("change")));
                }
            }
        }
        assertEquals(List.of(), injected(List.of()));
    }

    @Test
    void singletonMutableEmptyContainersStayDetachedButBarriersKeepTheirOwnership() {
        final var styles = new ArrayList<Text.Style>();
        final var options = new HashMap<String, String>();
        final var output = new ArrayList<Element>();
        output.add(new Text(styles, "plain", options));
        final var barrierOptions = new HashMap<>(Map.of("role", "kept"));
        final var barrier = new Text(List.of(), "barrier", barrierOptions);
        output.add(barrier);
        final var parsed = injected(output);
        output.clear();
        styles.add(Text.Style.BOLD);
        options.put("role", "late");
        assertEquals(text("plain"), parsed.get(0));
        assertSame(barrier, parsed.get(1), "Styled/option-bearing leaves are not rebuilt");
        barrierOptions.put("role", "changed");
        assertEquals("changed", ((Text) parsed.get(1)).options().get("role"));
        assertThrows(UnsupportedOperationException.class, () -> ((Text) parsed.get(0)).style().add(Text.Style.BOLD));
        assertThrows(UnsupportedOperationException.class, () -> ((Text) parsed.get(0)).options().put("role", "change"));
    }

    @Test
    void typedEmptyVisibleOptionsKeepExistingBarrierAndLegacyPlainSemanticsExplicit() {
        final var lexical = new InlineLeafParser(new TextScanner());
        final var retained = ParsingOptions.bindLexical(Map.of(), lexical);
        assertTrue(retained.isEmpty());
        final var styled = new Text(List.of(Text.Style.BOLD), "styled", retained);
        final var emptyStyled = new Text(List.of(Text.Style.ITALIC), "", retained);
        final var result = injected(List.of(text("left"), styled, emptyStyled, text("right")));
        assertSame(retained, ((Text) result.get(1)).options());
        assertSame(lexical, ParsingOptions.lexical(((Text) result.get(1)).options()));
        assertSame(lexical, ParsingOptions.lexical(((Text) result.get(2)).options()));
        // The pre-repair predicate treats an UNSTYLED empty-visible map as plain.
        // Keep this legacy behavior explicit, rather than silently correcting provenance here.
        for (final var input : List.of(List.<Element>of(new Text(List.of(), "value", retained)),
                List.<Element>of(text("before"), new Text(List.of(), "value", retained), text("after")),
                List.<Element>of(new Text(List.of(), "", retained)))) {
            final var plain = injected(input);
            assertEquals(originalCoalescing(input), plain);
            for (final var element : plain) {
                assertNull(ParsingOptions.lexical(((Text) element).options()));
            }
        }
    }

    @Test
    void nativeRunsKeepEmptyDropsQuotesPassAndAttributeResults() {
        final var parser = parser(new TextScanner(), new ParserRegistry.Builder().snapshot());
        assertEquals(List.of(), parser.parseRetainedFamily(InlineSource.literal(""), Family.QUOTES, Map.of()));
        assertEquals(List.of(text("ordinary text")), parser.parseRetainedFamily(InlineSource.literal("ordinary text"), Family.QUOTES, Map.of()));
        assertEquals(List.of(text("before "), new Text(List.of(Text.Style.BOLD), "bold", Map.of()), text(" after")),
                parser.parseRetainedFamily(InlineSource.literal("before *bold* after"), Family.QUOTES, Map.of()));
        assertEquals(List.of(text("a\\*b")), parser.parseRetainedFamily(InlineSource.literal("a\\*b"), Family.QUOTES, Map.of()));
        final var facade = new Parser();
        final var context = new Parser.ParserContext(null);
        for (final var source : List.of(":name: value\n\nleft {name} right", "left pass:q[*value*] right",
                "left +value+ right", "left \"`value`\" right", "left [.red]#value# right")) {
            final var document = facade.parse(source, context);
            final var html = new AsciidoctorLikeHtmlRenderer();
            html.visit(document);
            final var md = new GithubFlavoredMarkdownRenderer();
            md.visit(document);
            assertTrue(html.result().contains("value"), source);
            assertTrue(md.result().contains("value"), source);
        }
    }

    @Test
    void macroBindingAndReturnedViewsRemainInvocationOwned() {
        final var lexical = new InlineLeafParser(new TextScanner());
        final var macro = new Macro("custom", "target", Map.of(), true);
        final var registry = new ParserRegistry.Builder();
        registry.inline("inject", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS, () -> input ->
                input.text().startsWith("@") ? ParseAttempt.match(1, commit -> List.of(text("a"), text("b"), macro)) : ParseAttempt.decline());
        final var scanner = new TextScanner();
        final var parser = new InlineParser(scanner, new ParserSibling(Map.of(), scanner), new OptionsParser(scanner),
                new IncludeConfiguration(Map.of()), Map.of(), message -> { }, null, null, true, registry.snapshot(), lexical);
        final var first = parser.parseRetainedFamily(InlineSource.literal("@"), Family.QUOTES, Map.of());
        assertEquals(text("ab"), first.get(0));
        assertSame(lexical, ParsingOptions.lexical(((Macro) first.get(1)).options()));
        parser.parseRetainedFamily(InlineSource.literal("other"), Family.QUOTES, Map.of());
        assertEquals(text("ab"), first.get(0));
        assertEquals(Map.of(), macro.options(), "Do not rebind the extension's original macro");
    }

    @Test
    void customScannerAndDecliningRegistrationsKeepExactDispatchOrder() {
        final var calls = new ArrayList<String>();
        final var scanner = new TextScanner() {
            @Override
            public boolean isWordCharacter(final char value) {
                calls.add("word:" + value);
                return super.isWordCharacter(value);
            }
        };
        final var registry = new ParserRegistry.Builder();
        for (final var order : Precedence.values()) {
            registry.inline(order.name(), InlineStage.QUOTES, order, () -> input -> {
                calls.add(order + ":" + input.text());
                return ParseAttempt.decline();
            });
        }
        final var parser = parser(scanner, registry.snapshot());
        final var result = parser.parseRetainedFamily(InlineSource.literal("ab"), Family.QUOTES, Map.of());
        assertEquals(List.of(text("ab")), result);
        assertEquals(List.of("BEFORE_BUILTINS:ab", "AFTER_BUILTINS:ab", "BEFORE_BUILTINS:b", "AFTER_BUILTINS:b"), calls);
        calls.clear();
        parser.parseRetainedFamily(InlineSource.literal("a*b*c"), Family.QUOTES, Map.of());
        assertTrue(calls.stream().anyMatch(it -> it.startsWith("word:")), calls.toString());
    }

    private static List<Element> injected(final List<Element> output) {
        final var registry = new ParserRegistry.Builder();
        registry.inline("inject", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS, () -> input ->
                input.text().startsWith("@") ? ParseAttempt.match(1, commit -> output) : ParseAttempt.decline());
        return parser(new TextScanner(), registry.snapshot()).parseRetainedFamily(InlineSource.literal("@"), Family.QUOTES, Map.of());
    }

    private static InlineParser parser(final TextScanner scanner, final ParserRegistry registry) {
        return new InlineParser(scanner, new ParserSibling(Map.of(), scanner), new OptionsParser(scanner),
                new IncludeConfiguration(Map.of()), Map.of(), message -> { }, null, null, true, registry);
    }

    private static Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    // Frozen pre-repair value rules, exercised via the public lexical entry point, not reflection.
    private static List<Element> originalCoalescing(final List<Element> input) {
        final var result = new ArrayList<Element>();
        final var pending = new StringBuilder();
        for (final var element : input) {
            if (element instanceof Text text && text.style().isEmpty() && text.options().isEmpty()) {
                pending.append(text.value());
            } else {
                if (!pending.isEmpty()) {
                    result.add(text(pending.toString()));
                    pending.setLength(0);
                }
                result.add(element);
            }
        }
        if (!pending.isEmpty()) {
            result.add(text(pending.toString()));
        }
        return result;
    }
}

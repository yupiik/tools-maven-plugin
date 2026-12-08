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
package io.yupiik.asciidoc.parser.performanceinlineallocation;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.ParserRegistry;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.inline.InlineParser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.performanceliteralruns.LiteralRunProbe;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.PassthroughPolicy;
import io.yupiik.asciidoc.parser.substitution.SubstitutionParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InlineCodeMaterializationTest {
    private static InlineParser parser(final TextScanner scanner, final ParserRegistry registry) {
        return LiteralRunProbe.parser(scanner, registry, new ArrayList<>());
    }

    private static List<Element> normal(final InlineParser parser, final String source, final String subs) {
        return parser.parseNormalStaged(ParsingContext.lexical(source, Map.of()), SubstitutionParser.normalBlockFamilies(subs));
    }

    @Test
    void emptySingletonAndMultipleResultsRemainImmutableAndInvocationOwned() {
        final var parser = parser(new TextScanner(), new ParserRegistry.Builder().snapshot());
        final var saved = new ArrayList<List<Element>>();
        for (final var source : List.of("", "plain", "before *bold* after")) {
            final var result = parser.parseFamily(ParsingContext.lexical(source, Map.of()), Family.QUOTES, PassthroughPolicy.LITERAL);
            saved.add(result);
            assertThrows(UnsupportedOperationException.class, () -> result.add(new Text(List.of(), "changed", Map.of())));
            if (!result.isEmpty()) {
                assertThrows(UnsupportedOperationException.class, () -> result.set(0, new Text(List.of(), "changed", Map.of())));
                assertThrows(UnsupportedOperationException.class, () -> result.remove(0));
            }
        }
        normal(parser, "`another invocation`", null);
        assertEquals(List.of(), saved.get(0));
        assertEquals(List.of(new Text(List.of(), "plain", Map.of())), saved.get(1));
        assertEquals(3, saved.get(2).size());
        assertEquals("bold", assertInstanceOf(Text.class, saved.get(2).get(1)).value());
    }

    @Test
    void ordinaryCodeKeepsAuthoredValueAcrossNormalAndMinusMacros() {
        final var parser = parser(new TextScanner(), new ParserRegistry.Builder().snapshot());
        for (final var value : List.of("literal", "alpha.beta/thing", "long plain value ".repeat(64).strip(), "a & b > c")) {
            for (final var delimiter : List.of("`", "``")) {
                for (final var subs : List.of("normal", "-macros")) {
                    final var code = assertInstanceOf(Code.class, normal(parser, delimiter + value + delimiter, subs).get(0));
                    assertEquals(value, code.value());
                    assertTrue(code.inline());
                    assertEquals(Map.of(), code.options());
                }
            }
        }
    }

    @Test
    void styledChildrenRequireQuotedCodeWhilePlainChildrenDoNot() {
        final var parser = parser(new TextScanner(), new ParserRegistry.Builder().snapshot());
        final var plain = normal(parser, "`plain`", null);
        assertInstanceOf(Code.class, plain.get(0));
        final var quoted = assertInstanceOf(Paragraph.class, normal(parser, "`before *bold* after`", null).get(0));
        assertEquals("true", quoted.options().get(InlineSource.QUOTED_CODE));
        assertEquals(3, quoted.children().size());
        final var bold = assertInstanceOf(Text.class, quoted.children().get(1));
        assertEquals(List.of(Text.Style.BOLD), bold.style());
        assertEquals("bold", bold.value());
    }

    @Test
    void directLinksStillUseLinkProjectionRatherThanRawCode() {
        final var parser = parser(new TextScanner(), new ParserRegistry.Builder().snapshot());
        final var linked = assertInstanceOf(Link.class, normal(parser, "`https://example.test/a`", null).get(0));
        assertEquals("https://example.test/a", linked.url());
        assertTrue(linked.options().get("role").contains("inline-code"));
        assertInstanceOf(Code.class, normal(parser, "`https://example.test/a`", "-macros").get(0));
    }

    @Test
    void plainCodeStillRunsRecursiveAllPositionDeclinersInOrder() {
        final var calls = new ArrayList<String>();
        final var registry = new ParserRegistry.Builder();
        for (final var precedence : Precedence.values()) {
            registry.inline(precedence.name(), InlineStage.QUOTES, precedence, () -> input -> {
                if (!input.text().toString().contains("`")) {
                    calls.add(precedence + ":" + input.text().toString());
                }
                return ParseAttempt.decline();
            });
        }
        final var parser = parser(new TextScanner(), registry.snapshot());
        final var source = "abc";
        assertInstanceOf(Code.class, normal(parser, "`" + source + "`", null).get(0));
        final var expected = new ArrayList<String>();
        for (int i = 0; i < source.length(); i++) {
            expected.add("BEFORE_BUILTINS:" + source.substring(i));
            expected.add("AFTER_BUILTINS:" + source.substring(i));
        }
        assertEquals(expected, calls);
    }

    @Test
    void acceptingRecognizerInsideOtherwisePlainCodeStillSelectsQuotedCode() {
        final var registry = new ParserRegistry.Builder();
        registry.inline("inside", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS, () -> input ->
                input.text().toString().equals("plain") ? ParseAttempt.match(5,
                        ignored -> List.of(new Text(List.of(Text.Style.BOLD), "observed", Map.of()))) : ParseAttempt.decline());
        final var quoted = assertInstanceOf(Paragraph.class,
                normal(parser(new TextScanner(), registry.snapshot()), "`plain`", null).get(0));
        assertEquals("true", quoted.options().get(InlineSource.QUOTED_CODE));
        assertEquals(List.of(new Text(List.of(Text.Style.BOLD), "observed", Map.of())), quoted.children());
    }

    @Test
    void customPassthroughScannerStillReceivesOriginalLineAndBounds() {
        final var calls = new ArrayList<String>();
        final var scanner = new TextScanner() {
            @Override
            public List<InlinePassthrough> passthroughs(final String line, final int from, final int to,
                                                       final InlinePassthrough opening) {
                calls.add(line + ":" + from + ":" + to);
                return super.passthroughs(line, from, to, opening);
            }
        };
        final var code = assertInstanceOf(Code.class,
                normal(parser(scanner, new ParserRegistry.Builder().snapshot()), "before `plain` after", null).get(1));
        assertEquals("plain", code.value());
        assertTrue(calls.contains("before `plain` after:8:13"), calls.toString());
        calls.clear();
        normal(parser(scanner, new ParserRegistry.Builder().snapshot()), "`plain`", "-macros");
        assertTrue(calls.isEmpty(), calls.toString());
    }

    @Test
    void zeroWidthOriginsInsideCodeAreNotErasedByPlainResultMaterialization() {
        final var parser = parser(new TextScanner(), new ParserRegistry.Builder().snapshot());
        final var source = "`abc`";
        final var origins = new InlineSource(source, List.of(new InlineSource.OpaqueRange(2, 2, 0)));
        final var quoted = assertInstanceOf(Paragraph.class,
                parser.parseFamily(ParsingContext.lexical(source, Map.of()), Family.QUOTES, origins).get(0));
        assertEquals("true", quoted.options().get(InlineSource.QUOTED_CODE));
        assertTrue(quoted.children().stream().anyMatch(child -> child instanceof Text text &&
                "0".equals(text.options().get(InlineSource.OPAQUE_SIGNS))));
        assertFalse(quoted.children().isEmpty());
        assertInstanceOf(Code.class, parser.parseFamily(ParsingContext.lexical(source, Map.of()),
                Family.QUOTES, PassthroughPolicy.LITERAL).get(0));
    }
}

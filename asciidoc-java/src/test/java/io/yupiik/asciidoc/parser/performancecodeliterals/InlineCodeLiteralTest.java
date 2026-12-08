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
package io.yupiik.asciidoc.parser.performancecodeliterals;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.ParserRegistry;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.inline.InlineParser;
import io.yupiik.asciidoc.parser.internal.IncludeConfiguration;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.PassthroughPolicy;
import io.yupiik.asciidoc.parser.substitution.SubstitutionParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InlineCodeLiteralTest {
    private static InlineParser parser(final TextScanner scanner, final ParserSibling sibling, final ParserRegistry registry) {
        return new InlineParser(scanner, sibling, new OptionsParser(scanner), new IncludeConfiguration(Map.of()),
                Map.of(), ignored -> { }, null, null, false, registry);
    }

    private static InlineParser parser() {
        final var scanner = new TextScanner();
        return parser(scanner, new ParserSibling(Map.of(), scanner), new ParserRegistry.Builder().snapshot());
    }

    private static List<Element> normal(final InlineParser parser, final String source, final String subs) {
        return parser.parseNormalStaged(ParsingContext.lexical(source, Map.of()), SubstitutionParser.normalBlockFamilies(subs));
    }

    @Test
    void commonLiteralAlphabetRetainsCodeValueAndAllSelections() {
        final var parser = parser();
        for (final var value : List.of("identifier", "CamelCase09", "a.b/c-d", "a\tb c", "plain ".repeat(256).strip())) {
            for (final var delimiter : List.of("`", "``")) {
                for (final var subs : List.of("normal", "-macros")) {
                    final var code = assertInstanceOf(Code.class, normal(parser, delimiter + value + delimiter, subs).get(0));
                    assertEquals(value, code.value());
                    assertTrue(code.inline());
                    assertEquals(Map.of(), code.options());
                }
                assertEquals(value, assertInstanceOf(Code.class, parser.parseFamily(ParsingContext.lexical(delimiter + value + delimiter, Map.of()),
                        Family.QUOTES, PassthroughPolicy.LITERAL).get(0)).value());
            }
        }
    }

    @Test
    void knownPlainClassificationDoesNotBypassCodeSpanReplacements() {
        final var parser = parser();
        for (final var pair : List.of(List.of("a...b", "a\u2026\u200bb"), List.of("a--b", "a\u2014\u200bb"),
                List.of("a -- b", "a\u2009\u2014\u2009b"))) {
            for (final var subs : List.of("normal", "-macros")) {
                assertEquals(pair.get(1), assertInstanceOf(Code.class, normal(parser, "`" + pair.get(0) + "`", subs).get(0)).value());
            }
            assertEquals(pair.get(0), assertInstanceOf(Code.class, parser.parseFamily(ParsingContext.lexical("`" + pair.get(0) + "`", Map.of()),
                    Family.QUOTES, PassthroughPolicy.LITERAL).get(0)).value());
        }
    }

    @Test
    void unicodePhysicalLfAndOrdinaryPunctuationKeepOriginalValues() {
        final var parser = parser();
        for (final var value : List.of("caf\u00e9", "\u03b1\u03b2", "\ud83d\ude00value", "a\nb", "a\rb", "a & b > c", "www.example.test", "a_b", "a@b", "a:b")) {
            assertEquals(value, assertInstanceOf(Code.class, normal(parser, "`" + value + "`", null).get(0)).value());
        }
    }

    @Test
    void styledCodeMatchesManuallyConstructedQuotedCode() {
        final var parser = parser();
        for (final var pair : List.of(Map.entry("*bold*", Text.Style.BOLD), Map.entry("_bold_", Text.Style.ITALIC),
                Map.entry("~bold~", Text.Style.SUB), Map.entry("^bold^", Text.Style.SUP), Map.entry("#bold#", Text.Style.MARK))) {
            final var expected = new Paragraph(List.of(new Text(List.of(), "before ", Map.of()),
                    new Text(List.of(pair.getValue()), "bold", Map.of()), new Text(List.of(), " after", Map.of())),
                    Map.of(InlineSource.QUOTED_CODE, "true"));
            assertEquals(expected, normal(parser, "`before " + pair.getKey() + " after`", null).get(0));
        }
    }

    @Test
    void nativeMacroUrlEmailAndAnchorChildrenStillSelectQuotedCode() {
        final var parser = parser();
        for (final var content : List.of("x link:https://example.test[label]", "x https://example.test", "x a@example.test", "[[id]]value",
                "x icon:star[]", "x ((term))", "x pass:[<b>x</b>]", "x +<b>x</b>+")) {
            final var quoted = assertInstanceOf(Paragraph.class, normal(parser, "`" + content + "`", null).get(0), content);
            assertEquals("true", quoted.options().get(InlineSource.QUOTED_CODE), content);
            assertTrue(!quoted.children().isEmpty(), content);
        }
        assertInstanceOf(Link.class, normal(parser, "`https://example.test`", null).get(0));
    }

    @Test
    void attributeUnescapeAndReplacementsOutsideLiteralAlphabetStillRun() {
        final var parser = parser();
        assertEquals("{name}", assertInstanceOf(Code.class, normal(parser, "`\\{name}`", null).get(0)).value());
        assertEquals("a\u2192b", assertInstanceOf(Code.class, normal(parser, "`a->b`", null).get(0)).value());
        assertEquals("\u00a9", assertInstanceOf(Code.class, normal(parser, "`(C)`", null).get(0)).value());
    }

    @Test
    void customScannerObservesRecursivePlainContentAndCanChangeClassification() {
        final var calls = new ArrayList<String>();
        final var scanner = new TextScanner() {
            @Override
            public PassthroughMatcher passthroughMatcher(final String line) {
                calls.add(line);
                return super.passthroughMatcher(line);
            }
        };
        final var parser = parser(scanner, new ParserSibling(Map.of(), scanner), new ParserRegistry.Builder().snapshot());
        assertEquals("plain", assertInstanceOf(Code.class, normal(parser, "`plain`", null).get(0)).value());
        assertTrue(calls.contains("plain"), calls.toString());
        calls.clear();
        parser.parseFamily(ParsingContext.lexical("`plain`", Map.of()), Family.QUOTES, PassthroughPolicy.EXTRACT);
        assertTrue(calls.contains("plain"), calls.toString());
    }

    @Test
    void customSiblingHooksAndVirtualValueEffectsAreNotBypassed() {
        final var calls = new ArrayList<String>();
        final var scanner = new TextScanner();
        final var sibling = new ParserSibling(Map.of(), scanner) {
            @Override
            public String unescapeAttributeReferences(final String value) {
                calls.add(value);
                return "observed-" + super.unescapeAttributeReferences(value);
            }
        };
        final var parser = parser(scanner, sibling, new ParserRegistry.Builder().snapshot());
        assertEquals("observed-plain", assertInstanceOf(Code.class, normal(parser, "`plain`", null).get(0)).value());
        assertEquals(List.of("plain"), calls);
    }

    @Test
    void allPositionDeclinersAndAcceptingRecognizerStillExecuteInsidePlainCode() {
        final var calls = new ArrayList<String>();
        final var registry = new ParserRegistry.Builder();
        for (final var precedence : Precedence.values()) {
            registry.inline(precedence.name(), InlineStage.QUOTES, precedence, () -> input -> {
                if (!input.text().toString().contains("`")) {
                    calls.add(precedence + ":" + input.text());
                }
                return ParseAttempt.decline();
            });
        }
        final var scanner = new TextScanner();
        final var sibling = new ParserSibling(Map.of(), scanner);
        assertEquals("abc", assertInstanceOf(Code.class, normal(parser(scanner, sibling, registry.snapshot()), "`abc`", null).get(0)).value());
        assertEquals(List.of("BEFORE_BUILTINS:abc", "AFTER_BUILTINS:abc", "BEFORE_BUILTINS:bc", "AFTER_BUILTINS:bc",
                "BEFORE_BUILTINS:c", "AFTER_BUILTINS:c"), calls);
        registry.inline("accept", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS, () -> input ->
                input.text().toString().equals("plain") ? ParseAttempt.match(5,
                        ignored -> List.of(new Text(List.of(Text.Style.BOLD), "observed", Map.of()))) : ParseAttempt.decline());
        assertEquals(new Paragraph(List.of(new Text(List.of(Text.Style.BOLD), "observed", Map.of())), Map.of(InlineSource.QUOTED_CODE, "true")),
                normal(parser(scanner, sibling, registry.snapshot()), "`plain`", null).get(0));
    }

    @Test
    void zeroWidthOriginsRemainInQuotedCode() {
        final var parser = parser();
        final var source = "`plain`";
        final var origins = new InlineSource(source, List.of(new InlineSource.OpaqueRange(3, 3, 0)));
        final var quoted = assertInstanceOf(Paragraph.class, parser.parseFamily(ParsingContext.lexical(source, Map.of()), Family.QUOTES, origins).get(0));
        assertEquals("true", quoted.options().get(InlineSource.QUOTED_CODE));
        assertTrue(quoted.children().stream().anyMatch(child -> child instanceof Text text && "0".equals(text.options().get(InlineSource.OPAQUE_SIGNS))));
    }
}

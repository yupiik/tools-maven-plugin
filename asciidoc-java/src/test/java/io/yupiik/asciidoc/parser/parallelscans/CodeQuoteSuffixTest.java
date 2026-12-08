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
package io.yupiik.asciidoc.parser.parallelscans;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.inline.InlineParser;
import io.yupiik.asciidoc.parser.internal.IncludeConfiguration;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.PassthroughPolicy;
import io.yupiik.asciidoc.parser.substitution.SubstitutionParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CodeQuoteSuffixTest {
    @Test
    void repeatedMixedCodeSpansKeepTheirCompleteModelWithoutApostrophes() {
        final var source = new StringBuilder();
        final var expected = new ArrayList<Element>();
        for (int i = 0; i < 128; i++) {
            if (i > 0) {
                source.append(' ');
                expected.add(text(" "));
            }
            final var delimiter = i % 2 == 0 ? "`" : "``";
            final var value = "value" + i;
            source.append(delimiter).append(value).append(delimiter);
            expected.add(code(value));
        }
        final var parser = parser();
        assertEquals(expected, quotes(parser, source.toString()));
        for (final var subs : List.of("normal", "-macros")) {
            assertEquals(expected, parser.parseNormalStaged(ParsingContext.lexical(source.toString(), Map.of()),
                    SubstitutionParser.normalBlockFamilies(subs)));
        }
    }

    @Test
    void missingDoubleApostrophesDoNotHideLaterSingleQuoteClosers() {
        final var parser = parser();
        assertEquals(List.of(code("first"), text(" `old' "), code("last")),
                quotes(parser, "``first`` `old' ``last``"));
    }

    @Test
    void successfulSearchesKeepLaterCodeAndQuoteDecisions() {
        final var parser = parser();
        assertEquals(List.of(code("first"), text(" `old' "), code("middle"), text(" "), code("last")),
                quotes(parser, "`first` `old' ``middle`` `last`"));
        assertEquals(List.of(code("first"), text(" "), code("old'' "), text("middle`` "), code("last")),
                quotes(parser, "`first` ``old'' ``middle`` `last`"));
    }

    @Test
    void apostrophesInsideCodeAreNotMistakenForOldQuoteClosers() {
        assertEquals(List.of(code("first"), text(" "), code("has'apostrophe"), text(" "),
                        code("has''apostrophes"), text(" "), code("last")),
                quotes(parser(), "``first`` `has'apostrophe` ``has''apostrophes`` `last`"));
    }

    @Test
    void absentSuffixStateDoesNotLeakAcrossParserInvocations() {
        final var parser = parser();
        assertEquals(List.of(code("one"), text(" "), code("two")), quotes(parser, "`one` ``two``"));
        assertEquals(List.of(text("`old' "), code("new")), quotes(parser, "`old' ``new``"));
        assertEquals(List.of(code("old'' "), text("new``")), quotes(parser, "``old'' ``new``"));
        assertEquals(List.of(code("one"), text(" "), code("two")), quotes(parser, "`one` ``two``"));
    }

    private static InlineParser parser() {
        final var scanner = new TextScanner();
        return new InlineParser(scanner, new ParserSibling(Map.of(), scanner), new OptionsParser(scanner),
                new IncludeConfiguration(Map.of()), Map.of(), ignored -> { });
    }

    private static List<Element> quotes(final InlineParser parser, final String source) {
        return parser.parseFamily(ParsingContext.lexical(source, Map.of()), Family.QUOTES, PassthroughPolicy.LITERAL);
    }

    private static Code code(final String value) {
        return new Code(value, Map.of(), true, List.of());
    }

    private static Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }
}

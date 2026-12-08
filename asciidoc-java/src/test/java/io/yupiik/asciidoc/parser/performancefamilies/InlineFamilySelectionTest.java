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
package io.yupiik.asciidoc.parser.performancefamilies;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;

import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.inline.InlineParser;
import io.yupiik.asciidoc.parser.internal.IncludeConfiguration;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.SubstitutionParser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class InlineFamilySelectionTest {
    private static final List<String> NAMES = List.of("specialcharacters", "quotes", "attributes", "replacements", "macros", "post_replacements");
    private static final List<Family> NORMAL = List.of(Family.values());
    private static final List<Family> MINUS_MACROS = NORMAL.stream().filter(it -> it != Family.MACROS).toList();

    @TestFactory
    Stream<DynamicTest> everySubsetKeepsReplacementAndArbitraryMinusSelection() {
        return IntStream.range(0, 1 << NORMAL.size()).mapToObj(mask -> DynamicTest.dynamicTest("family mask " + mask, () -> {
            final var expected = new ArrayList<Family>();
            final var names = new ArrayList<String>();
            final var minus = new ArrayList<String>();
            minus.add("normal");
            for (int i = 0; i < NORMAL.size(); i++) {
                if ((mask & (1 << i)) != 0) {
                    expected.add(NORMAL.get(i));
                    names.add(NAMES.get(i));
                } else {
                    minus.add("-" + NAMES.get(i));
                }
            }
            final var replacement = names.isEmpty() ? "none" : String.join(",", names);
            final var removal = String.join(",", minus);
            for (final var selection : List.of(replacement, removal)) {
                assertEquals(expected, SubstitutionParser.orderedBlockFamilies(selection), selection);
                assertEquals(new LinkedHashSet<>(names), SubstitutionParser.resolveBlock(selection, new LinkedHashSet<>(NAMES)), selection);
                // The bounded normal adapter is intentionally not an arbitrary family selector.
                assertEquals(new HashSet<>(expected.equals(MINUS_MACROS) ? MINUS_MACROS : NORMAL),
                        SubstitutionParser.normalBlockFamilies(selection), selection);
                assertEquals(expected, SubstitutionParser.orderedBlockFamilies(selection), "A caller-owned result must not pollute lexical selection");
            }
        }));
    }

    @TestFactory
    Stream<DynamicTest> appendAndPrependKeepPhysicalFamilyOrder() {
        return IntStream.range(0, NORMAL.size()).boxed().flatMap(first -> IntStream.range(0, NORMAL.size()).mapToObj(second ->
                DynamicTest.dynamicTest("ordered families " + first + ":" + second, () -> {
                    final var expected = first == second ? List.of(NORMAL.get(first)) : List.of(NORMAL.get(first), NORMAL.get(second));
                    assertEquals(expected, SubstitutionParser.orderedBlockFamilies(NAMES.get(first) + ",+" + NAMES.get(second)));
                    assertEquals(expected, SubstitutionParser.orderedBlockFamilies(NAMES.get(second) + "," + NAMES.get(first) + "+"));
                })));
    }

    @Test
    void selectionDefensivelyCopiesMutableSetsWithoutChangingRecordEquality() {
        for (final boolean normal : List.of(false, true)) {
            for (final var families : List.of(Set.<Family>of(), Set.of(Family.QUOTES), Set.copyOf(MINUS_MACROS), Set.copyOf(NORMAL))) {
                final var mutable = new LinkedHashSet<>(families);
                final var selection = new InlineParser.Selection(normal, mutable);
                final var equal = new InlineParser.Selection(normal, new HashSet<>(families));
                mutable.clear();
                mutable.add(Family.MACROS);
                assertEquals(families, selection.families());
                assertEquals(equal, selection);
                assertEquals(equal.hashCode(), selection.hashCode());
                assertNotEquals(new InlineParser.Selection(!normal, families), selection);
                assertThrows(UnsupportedOperationException.class, () -> selection.families().add(Family.MACROS));
            }
        }
        final var nullFamily = new HashSet<Family>();
        nullFamily.add(null);
        assertThrows(NullPointerException.class, () -> new InlineParser.Selection(true, nullFamily));
        assertThrows(NullPointerException.class, () -> new InlineParser.Selection(true, null));
    }

    @Test
    void mutableResolverResultsRemainCallerOwnedAndDefaultsKeepTheirAliasContract() {
        for (final var subs : Arrays.asList(null, "", " \t", ", ,")) {
            final var defaults = new LinkedHashSet<>(NAMES);
            final var resolved = SubstitutionParser.resolveBlock(subs, defaults);
            assertSame(defaults, resolved);
            resolved.clear();
            assertEquals(Set.of(), defaults);
            assertEquals(NORMAL, SubstitutionParser.orderedBlockFamilies(null));
        }
        for (final var subs : List.of("normal", "-macros", "none", "quotes+", "extension")) {
            final var defaults = new LinkedHashSet<>(NAMES);
            final var resolved = SubstitutionParser.resolveBlock(subs, defaults);
            resolved.clear();
            resolved.add("caller-owned");
            assertEquals(new LinkedHashSet<>(NAMES), defaults);
            assertFalse(SubstitutionParser.resolveBlock(subs, defaults).contains("caller-owned"));
        }
        for (final var subs : Arrays.asList(null, "normal", "-macros", " normal ", "normal,-macros", "none", "extension")) {
            assertThrows(UnsupportedOperationException.class, () -> SubstitutionParser.normalBlockFamilies(subs).clear());
        }
    }

    @Test
    void normalProductionAcceptsEquivalentCallerListsAndDoesNotMutateThem() {
        final var scanner = new TextScanner();
        final var attributes = Map.<String, String>of();
        final var parser = new InlineParser(scanner, new ParserSibling(attributes, scanner), new OptionsParser(scanner),
                new IncludeConfiguration(attributes), attributes, message -> { });
        for (final var families : List.of(NORMAL, MINUS_MACROS)) {
            for (final var source : List.of("ordinary text", "*bold* _em_ `code`", "link:x[label]", "pass:q[*bold*]", "{missing}", "((term))")) {
                final var mutable = new ArrayList<>(families);
                final var context = ParsingContext.lexical(source, attributes);
                final var expected = html(parser.produceNormal(context, families));
                assertEquals(expected, html(parser.produceNormal(context, mutable)), source);
                assertEquals(families, mutable);
                // A reversed list remains an ordered program, not a set-equivalent default selection.
                Collections.reverse(mutable);
                assertEquals(html(parser.produceNormal(context, List.copyOf(mutable))), html(parser.produceNormal(context, mutable)));
            }
        }
    }

    private static String html(final List<Element> elements) {
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visitParagraph(new Paragraph(elements, Map.of()));
        return renderer.result();
    }
}

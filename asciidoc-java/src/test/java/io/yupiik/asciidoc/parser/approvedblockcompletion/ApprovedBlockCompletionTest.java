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
package io.yupiik.asciidoc.parser.approvedblockcompletion;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.model.OpenBlock;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.PassthroughBlock;
import io.yupiik.asciidoc.model.Quote;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.block.DescriptionEntries;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Finite approved block grammar, with Ruby 2.0.26 evidence retained in approved-block-completion. */
class ApprovedBlockCompletionTest {
    @TestFactory
    Stream<DynamicTest> paragraphsDoNotAcquireAsciiLists() {
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.of(
                "intro", "\u2023 first", "\u25e6 first", "\u2043 first", "\u2219 first", "\u25aa first", "\u25cf first")
                .flatMap(first -> Stream.of("* second", "- second", ". second", "1. second")
                        .map(second -> DynamicTest.dynamicTest(profile + ":" + first + ":" + second, () -> {
                            final var source = first + "\n" + second;
                            assertEquals(new Body(List.of(text(source))), parse(profile, source));
                            assertEquals(2, parse(profile, first + "\n\n" + second).children().size());
                        }))));
    }

    @TestFactory
    Stream<DynamicTest> attachedHeadingsAreLiteralParagraphs() {
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.of(false, true).map(titled ->
                DynamicTest.dynamicTest(profile + ":" + titled, () -> {
                    final var body = parse(profile, "* item\n+\n" + (titled ? ".Title\n\n" : "") + "== Section\n\nbody");
                    final var item = (Paragraph) ((UnOrderedList) body.children().get(0)).children().get(0);
                    assertEquals(new Paragraph(List.of(text("== Section")), titled ? Map.of("title", "Title") : Map.of()), item.children().get(1));
                    assertEquals(text("body"), body.children().get(1));
                    assertEquals(Element.ElementType.SECTION, parse(profile, "== Section\n\nbody").children().get(0).type());
                })));
    }

    @TestFactory
    Stream<DynamicTest> codeFencesAndPositionalQuotes() {
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.of(true, false).map(closed ->
                DynamicTest.dynamicTest(profile + ":" + closed, () -> {
                    assertEquals(new Body(List.of(new Code("<a/>\n", Map.of("language", "xml"), false, List.of()))),
                            parse(profile, "```xml\n<a/>" + (closed ? "\n```" : "")));
                    assertEquals(new Body(List.of(new Code("<a/>\n", Map.of("", "source"), false, List.of()))),
                            parse(profile, "```\n<a/>" + (closed ? "\n```" : "")));
                    final var quote = (Quote) parse(profile, "[quote, 'Author']\n____\nquoted\n____").children().get(0);
                    assertEquals("Author", quote.options().get("attribution"));
                    final var rich = (Quote) parse(profile, "[quote, 'A, B', 'Book']\n____\nquoted\n____").children().get(0);
                    assertEquals("A, B", rich.options().get("attribution"));
                    assertEquals("Book", rich.options().get("citetitle"));
                    assertFalse(((OpenBlock) parse(profile, "[example]\n====\ntext\n====").children().get(0)).options().containsKey("role"));
                    assertEquals("custom", ((OpenBlock) parse(profile, "[example.custom%collapsible]\n====\ntext\n====").children().get(0)).options().get("role"));
                })));
    }

    @TestFactory
    Stream<DynamicTest> sixIncludePayloadBoundaries() {
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.of("....", "++++").flatMap(marker ->
                Stream.of("one\ntwo", "one\ntwo\n", "one\ntwo\n\n").map(payload -> DynamicTest.dynamicTest(
                        profile + ":" + marker + ":" + payload.length(), () -> {
                    final var calls = new AtomicInteger();
                    final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
                    final var parsed = parser.parse(marker + "\ninclude::part.adoc[]\n" + marker,
                            new Parser.ParserContext((ref, charset) -> {
                                assertEquals("part.adoc", ref);
                                calls.incrementAndGet();
                                return Optional.of(List.of(payload.split("\n", -1)));
                            })).body().children().get(0);
                    assertEquals(1, calls.get());
                    assertEquals("one\ntwo", parsed instanceof Listing literal ? literal.value() : ((PassthroughBlock) parsed).value());
                    final var manual = new PassthroughBlock(payload, Map.of());
                    assertEquals(payload, manual.value());
                }))));
    }

    @TestFactory
    Stream<DynamicTest> groupedTermsKeepIdentityAndLawfulMapViews() {
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.of("", "\n").map(blank ->
                DynamicTest.dynamicTest(profile + ":blank=" + blank.length(), () -> {
                    final var list = (DescriptionList) parse(profile, "A::\n" + blank + "B:: shared").children().get(0);
                    final var entries = DescriptionEntries.entries(list.children());
                    final var groups = DescriptionEntries.groups(list.children());
                    assertEquals(2, entries.size());
                    assertEquals(1, groups.size());
                    assertEquals(List.of(text("A"), text("B")), groups.get(0).terms());
                    assertSame(entries.get(0).getKey(), groups.get(0).terms().get(0));
                    assertSame(entries.get(1).getKey(), groups.get(0).terms().get(1));
                    assertSame(entries.get(1).getValue(), groups.get(0).description());
                    final var copy = new LinkedHashMap<>(list.children());
                    assertEquals(copy, list.children());
                    assertEquals(list.children(), copy);
                    assertEquals(copy.hashCode(), list.children().hashCode());
                    assertEquals(2, DescriptionEntries.groups(copy).size());
                    assertEquals(2, DescriptionEntries.groups(((DescriptionList) parse(profile, "A:: own\nB:: shared").children().get(0)).children()).size());
                    assertThrows(UnsupportedOperationException.class, () -> list.children().clear());
                    final var duplicates = (DescriptionList) parse(profile, "A::\nA:: shared").children().get(0);
                    assertEquals(1, duplicates.children().size());
                    assertEquals(2, DescriptionEntries.entries(duplicates.children()).size());
                    assertEquals(2, DescriptionEntries.groups(duplicates.children()).get(0).terms().size());
                })));
    }

    @TestFactory
    Stream<DynamicTest> fenceMetadataKeepsBodyAndFieldPrograms() {
        return Stream.of(Parser.SyntaxProfile.values()).map(profile -> DynamicTest.dynamicTest(profile.name(), () -> {
            final var code = (Code) parse(profile, "[source,title={counter:t},subs=attributes+]\n```xml\n{counter:b}\n```").children().get(0);
            assertNotNull(NormalSubstitutionProgram.from(code.options()));
            assertNotNull(NormalSubstitutionProgram.fieldFrom(code.options(), "title"));
            assertEquals("xml", code.options().get("language"));
            assertEquals("{counter:b}", NormalSubstitutionProgram.from(code.options()).source());
        }));
    }

    private Body parse(final Parser.SyntaxProfile profile, final String source) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(source, new Parser.ParserContext(null)).body();
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }
}

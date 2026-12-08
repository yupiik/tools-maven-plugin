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
package io.yupiik.asciidoc.parser.headingcompletion;

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.renderer.VisitorSibling;
import io.yupiik.asciidoc.renderer.VisitorState;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exact B12 parser/index contracts, independently captured with Asciidoctor 2.0.26 before these assertions. */
class HeadingCompositionTest {
    private static final VisitorSibling SIBLING = new VisitorSibling();

    @Test
    void tooDeepIsParagraphOnlyInTheRubyProfile() {
        final var ruby = parse("======= Too deep", null, Parser.SyntaxProfile.ASCIIDOCTOR);
        assertEquals("======= Too deep", text(ruby.body().children().get(0)));
        assertFalse(ruby.body().children().get(0) instanceof Section);
        // BROAD depth is a retained extension, not a Ruby-compatible h7 claim.
        assertEquals(7, assertInstanceOf(Section.class,
                parse("======= Too deep", null, Parser.SyntaxProfile.BROAD).body().children().get(0)).level());
    }

    @Test
    void mixedIncludedHeadingsNestAndRestoreParentOffset() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            final var calls = new AtomicInteger();
            final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
            final var doc = parser.parse("include::part.adoc[leveloffset=+1]", new Parser.ParserContext((ref, charset) -> {
                calls.incrementAndGet();
                return Optional.of(List.of("= Part", "", "## Sub"));
            }));
            assertEquals(1, calls.get());
            assertTree(doc.body(), List.of("2:Part", " 3:Sub"));
            assertTree(parse("include::part.adoc[leveloffset=+1]\n\n== Parent", List.of("= Part", "", "## Sub"), profile).body(),
                    List.of("2:Part", " 3:Sub", "2:Parent"));
        }
    }

    @Test
    void documentOffsetChangesHierarchyNotJustHeadingTags() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            final var doc = parse(":leveloffset: +1\n\n= A\n\n== B", null, profile);
            assertEquals("", doc.header().title());
            assertTree(doc.body(), List.of("2:A", " 3:B"));
        }
    }

    @Test
    void includedSect0ClosesBothAncestorsAndOwnsFollowingParentText() {
        final var doc = parse("== Parent\n\n=== Child\n\ninclude::part.adoc[]\n\nafter",
                List.of("= New top", "", "content"), Parser.SyntaxProfile.ASCIIDOCTOR);
        assertEquals(new Body(List.of(new Section(2, literal("Parent"), List.of(
                        new Section(3, literal("Child"), List.of(), Map.of())), Map.of()),
                new Section(1, literal("New top"), List.of(literal("content"), literal("after")), Map.of()))), doc.body());
    }

    @Test
    void balancedAndUnbalancedHashSuffixesRemainDistinct() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            final var balanced = assertInstanceOf(Section.class, parse("## Section ##", null, profile).body().children().get(0));
            assertEquals(2, balanced.level());
            assertEquals("Section", text(balanced.title()));
            final var unbalanced = assertInstanceOf(Section.class, parse("## Section ###", null, profile).body().children().get(0));
            // Ruby retains the unbalanced run in its raw title, then applies normal inline
            // substitutions (### becomes <mark>#</mark>). The heading consumer must not
            // remove two hashes first; the inline owner supplies that normal grammar.
            final var body = assertInstanceOf(Paragraph.class,
                    parse("Section ###", null, profile).body().children().get(0));
            final var title = assertInstanceOf(Paragraph.class, unbalanced.title());
            assertEquals(Map.of(), body.options());
            assertEquals(body.children(), title.children());
            // Hash titles retain the ordinary inline envelope; the equals-title layout hint does not apply.
            assertEquals(Map.of(), title.options());
            assertEquals(body, title);
            assertEquals("_section", SIBLING.sectionId(balanced.options(), balanced.title(), key -> null));
            assertEquals("_section", SIBLING.sectionId(unbalanced.options(), unbalanced.title(), key -> null));
        }
    }

    @Test
    void titleReferencesUseActualIdsAndDoNotInventUnknownDestinations() {
        final var doc = parse("== Section Title\n\nSee <<Section Title>>", null, Parser.SyntaxProfile.ASCIIDOCTOR);
        final var state = state(doc);
        assertEquals("_section_title", state.referenceId("Section Title"));
        assertEquals("Section Title", state.referenceText("Section Title"));
        assertTrue(state.isReferenced("_section_title"));
        assertEquals("Unknown Title", state.referenceId("Unknown Title"));
        assertEquals(null, state.referenceText("Unknown Title"));
    }

    @Test
    void closingHashesRequireWhitespaceAndABalancedRun() {
        for (final var profile : Parser.SyntaxProfile.values()) {
            assertEquals("Section##", text(assertInstanceOf(Section.class,
                    parse("## Section##", null, profile).body().children().get(0)).title()));
            assertEquals("Section", text(assertInstanceOf(Section.class,
                    parse("## Section\t##", null, profile).body().children().get(0)).title()));
            assertEquals("Section #", text(assertInstanceOf(Section.class,
                    parse("## Section #", null, profile).body().children().get(0)).title()));
        }
    }

    @Test
    void explicitIdsUnsetsDuplicateTitlesAndFreshStateStayCompatible() {
        final var doc = parse("[#custom]\n== Same\n\n== Same\n\nSee <<Same>>\n\n:sectids!:\n\n== Hidden\n\n[#kept]\n== Explicit",
                null, Parser.SyntaxProfile.ASCIIDOCTOR);
        final var state = state(doc);
        assertEquals("custom", state.referenceId("Same"));
        assertEquals("kept", state.referenceId("Explicit"));
        assertEquals("Hidden", state.referenceId("Hidden"));
        final var sections = new ArrayList<Section>();
        collect(doc.body().children(), sections);
        assertEquals(null, state.sectionId(sections.get(2).options(), sections.get(2).title()));
        state.visit(parse("== Other", null, Parser.SyntaxProfile.ASCIIDOCTOR));
        state.visitBody(state.document().body());
        assertEquals("Same", state.referenceId("Same"));
        assertEquals("_other", state.referenceId("Other"));
    }

    @Test
    void explicitBlockIdTakesPrecedenceOverATitleAlias() {
        final var doc = parse("== Same\n\n[#Same]\ntext\n\nSee <<Same>>", null, Parser.SyntaxProfile.ASCIIDOCTOR);
        final var state = state(doc);
        assertEquals("Same", state.referenceId("Same"));
        assertTrue(state.isReferenced("Same"));
        assertFalse(state.isReferenced("_same"));
    }

    @Test
    void counterSourceRemainsDeferredAndIndexReadsRetainedExecutionOnly() {
        final var doc = parse(":toc:\n\n== Item {counter:step}\n\nbody {counter:step}\n\n== Item {counter:step}\n\nlast {counter:step}",
                null, Parser.SyntaxProfile.ASCIIDOCTOR);
        final var sections = new ArrayList<Section>();
        collect(doc.body().children(), sections);
        assertEquals(List.of("Item {counter:step}", "Item {counter:step}"), sections.stream().map(s -> text(s.title())).toList());
        // A renderer supplies results of its actual ordered execution, never a speculative counter index.
        // This fixture tests the lookup contract, not execution/HTML parity (owned by the staged consumer).
        final var resolved = new IdentityHashMap<Element, Element>();
        resolved.put(sections.get(0).title(), literal("Item 1"));
        resolved.put(sections.get(1).title(), literal("Item 2"));
        final VisitorSibling.HeadingContext context = new VisitorSibling.HeadingContext() {
            @Override
            public Element resolvedHeading(final Element sourceTitle) {
                return resolved.getOrDefault(sourceTitle, sourceTitle);
            }

            @Override
            public String attribute(final String key) {
                return null;
            }
        };
        final var state = new VisitorState(SIBLING, key -> null) {
            @Override
            public VisitorSibling.HeadingContext context() {
                return context;
            }
        };
        state.visit(doc);
        state.visitBody(doc.body());
        assertEquals(List.of(new VisitorState.TocSection(1, "_item_1", "Item 1"),
                new VisitorState.TocSection(1, "_item_2", "Item 2")), state.tocSections());
        assertEquals("_item_2", state.sectionId(sections.get(1).options(), sections.get(1).title()));
        assertEquals("_item_2", state.referenceId("Item 2"));
        assertEquals("Item {counter:step}", text(sections.get(1).title()));
    }

    @Test
    void retainedHeadingLookupDoesNotEvaluateAnEffectfulField() {
        final var effects = new AtomicInteger();
        final var source = new Attribute("counter:step", value -> {
            effects.incrementAndGet();
            throw new AssertionError("Index must not execute a retained heading field");
        });
        final var body = new Body(List.of(new Section(2, source, List.of(), Map.of())));
        final VisitorSibling.HeadingContext context = new VisitorSibling.HeadingContext() {
            @Override
            public Element resolvedHeading(final Element title) {
                return title == source ? literal("Item 1") : title;
            }

            @Override
            public String attribute(final String key) {
                return "counter:step".equals(key) ? "effectful" : null;
            }
        };
        assertEquals("_item_1", SIBLING.sectionIds(body, context).get(source));
        assertEquals("Item 1", SIBLING.titleText(source, context));
        final var state = new VisitorState(SIBLING, key -> null) {
            @Override
            public VisitorSibling.HeadingContext context() {
                return context;
            }
        };
        state.visit(new Document(parse("", null, Parser.SyntaxProfile.ASCIIDOCTOR).header(), body));
        state.visitBody(body);
        assertEquals(List.of(new VisitorState.TocSection(1, "_item_1", "Item 1")), state.tocSections());
        assertEquals("_item_1", state.referenceId("Item 1"));
        assertEquals(0, effects.get());
    }

    @Test
    void headingSpansKeepPhysicalLinesAndSingleNotifications() {
        final var events = new IdentityHashMap<Element, SourceSpan>();
        final var doc = new Parser(new Parser.Configuration().setSyntaxProfile(Parser.SyntaxProfile.ASCIIDOCTOR))
                .parse(":leveloffset: +1\n\n= A\n\n## B ##", new Parser.ParserContext(null,
                        (element, span) -> assertEquals(null, events.put(element, span))));
        final var sections = new ArrayList<Section>();
        collect(doc.body().children(), sections);
        assertEquals(2, sections.size());
        assertNotNull(events.get(sections.get(0)));
        assertNotNull(events.get(sections.get(1)));
        assertEquals(3, events.get(sections.get(0)).startLine());
        assertEquals(5, events.get(sections.get(1)).startLine());
    }

    private Document parse(final String source, final List<String> include, final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(source,
                new Parser.ParserContext((ref, charset) -> Optional.ofNullable(include)));
    }

    private VisitorState state(final Document doc) {
        final var state = new VisitorState(SIBLING, key -> null);
        state.visit(doc);
        state.visitBody(doc.body());
        return state;
    }

    private void assertTree(final Body body, final List<String> expected) {
        final var actual = new ArrayList<String>();
        tree(body.children(), "", actual);
        assertEquals(expected, actual);
    }

    private void tree(final List<Element> elements, final String indent, final List<String> result) {
        for (final var element : elements) {
            if (element instanceof Section section) {
                result.add(indent + section.level() + ":" + text(section.title()));
                tree(section.children(), indent + " ", result);
            } else if (element instanceof Paragraph paragraph) {
                tree(paragraph.children(), indent, result);
            }
        }
    }

    private void collect(final List<Element> elements, final List<Section> result) {
        for (final var element : elements) {
            if (element instanceof Section section) {
                result.add(section);
                collect(section.children(), result);
            } else if (element instanceof Paragraph paragraph) {
                collect(paragraph.children(), result);
            }
        }
    }

    private String text(final Element element) {
        return SIBLING.titleText(element, key -> null);
    }

    private Text literal(final String value) {
        return new Text(List.of(), value, Map.of());
    }
}

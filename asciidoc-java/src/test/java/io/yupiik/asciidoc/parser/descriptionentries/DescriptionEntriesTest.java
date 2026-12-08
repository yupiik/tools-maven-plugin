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
package io.yupiik.asciidoc.parser.descriptionentries;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.block.DescriptionEntries;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import io.yupiik.asciidoc.renderer.Visitor;
import io.yupiik.asciidoc.renderer.VisitorSibling;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import io.yupiik.asciidoc.renderer.pdf.FoRenderer;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DescriptionEntriesTest {
    @Test
    void differentDescriptionsRetainEveryEntryInSourceOrderButExposeTheExistingCollapsedMap() {
        final var list = parse("term:: one\nterm:: two\nother:: three\nterm:: four\n");
        final var entries = DescriptionEntries.entries(list.children());
        assertEquals(List.of(text("term"), text("term"), text("other"), text("term")),
                entries.stream().map(Map.Entry::getKey).toList());
        assertEquals(List.of(text("one"), text("two"), text("three"), text("four")),
                entries.stream().map(Map.Entry::getValue).toList());
        assertEquals(List.of(text("term"), text("other")), List.copyOf(list.children().keySet()));
        assertEquals(Map.of(text("term"), text("four"), text("other"), text("three")), list.children());
        assertSame(entries.get(0).getKey(), list.children().keySet().iterator().next());
        assertSame(entries.get(3).getValue(), list.children().get(text("term")));
    }

    @Test
    void structurallyEqualEntriesAreNotDeduplicated() {
        final var list = parse("term:: same\nterm:: same\n");
        final var entries = DescriptionEntries.entries(list.children());
        assertEquals(2, entries.size());
        assertEquals(entries.get(0), entries.get(1));
        assertNotSame(entries.get(0).getKey(), entries.get(1).getKey());
        assertNotSame(entries.get(0).getValue(), entries.get(1).getValue());
        assertEquals(1, list.children().size());
    }

    @Test
    void blanksKeepRepeatedTermsInOneListAndLeaveFollowingParagraphOutside() {
        final var body = new Parser().parseBody("term:: one\n\nterm:: two\n\nother:: three\n\nafter", new Parser.ParserContext(null));
        assertEquals(2, body.children().size());
        final var list = assertInstanceOf(DescriptionList.class, body.children().get(0));
        assertEquals(List.of(text("one"), text("two"), text("three")),
                DescriptionEntries.entries(list.children()).stream().map(Map.Entry::getValue).toList());
        assertEquals(text("after"), body.children().get(1));
    }

    @Test
    void nestedDuplicatesAttachToTheirOwnOccurrenceRatherThanAnEqualEarlierTerm() {
        final var list = parse("term:: zero\nterm:: one\nchild;; first\nchild;; second\n");
        final var entries = DescriptionEntries.entries(list.children());
        assertEquals(2, entries.size());
        assertEquals(text("zero"), entries.get(0).getValue());
        final var second = assertInstanceOf(Paragraph.class, entries.get(1).getValue());
        assertEquals(text("one"), second.children().get(0));
        final var secondNested = assertInstanceOf(DescriptionList.class, second.children().get(1));
        assertEquals(List.of(text("first"), text("second")),
                DescriptionEntries.entries(secondNested.children()).stream().map(Map.Entry::getValue).toList());
        assertSame(second, list.children().get(text("term")));
    }

    @Test
    void visibleMapAndEntrySetObeySymmetricEqualityHashAndSetContracts() {
        final var children = parse("term:: one\nterm:: two\nother:: three").children();
        final var standard = new LinkedHashMap<Element, Element>();
        standard.put(text("term"), text("two"));
        standard.put(text("other"), text("three"));
        assertEquals(standard, children);
        assertEquals(children, standard);
        assertEquals(standard.hashCode(), children.hashCode());
        assertEquals(standard.entrySet(), children.entrySet());
        assertEquals(children.entrySet(), standard.entrySet());
        assertEquals(standard.entrySet().hashCode(), children.entrySet().hashCode());
        assertEquals(children.size(), new HashSet<>(children.entrySet()).size());
        assertEquals(2, children.entrySet().toArray().length);
        assertEquals(List.of(text("two"), text("three")), List.copyOf(children.values()));
    }

    @Test
    void recordEqualityIntentionallyUsesTheCollapsedViewNotHiddenProvenance() {
        final var duplicate = parse("term:: one\nterm:: two");
        final var collapsed = new DescriptionList(Map.of(text("term"), text("two")), Map.of());
        assertEquals(collapsed, duplicate);
        assertEquals(duplicate, collapsed);
        assertEquals(collapsed.hashCode(), duplicate.hashCode());
        assertEquals(parse("term:: two"), duplicate);
        final var distinct = parse("first:: one\nsecond:: two");
        assertEquals(new DescriptionList(Map.of(text("first"), text("one"), text("second"), text("two")), Map.of()), distinct);
    }

    @Test
    void ordinaryMapCopiesIntentionallyLoseTheLosslessSequence() {
        final var children = parse("term:: one\nterm:: two").children();
        for (final var copy : List.of(new LinkedHashMap<>(children), Map.copyOf(children))) {
            assertEquals(children, copy);
            assertEquals(List.of(Map.entry(text("term"), text("two"))), DescriptionEntries.entries(copy));
        }
        assertEquals(2, DescriptionEntries.entries(children).size());
    }

    @Test
    void provenanceSnapshotsInputListAndEntriesWithoutCloningElements() {
        final var term = text("term");
        final var description = text("description");
        final Map.Entry<Element, Element> mutable = new AbstractMap.SimpleEntry<>(term, description);
        final var input = new ArrayList<Map.Entry<Element, Element>>(List.of(mutable));
        final var children = DescriptionEntries.copyOf(input);
        mutable.setValue(text("changed"));
        input.clear();
        final var entries = DescriptionEntries.entries(children);
        assertEquals(List.of(Map.entry(term, description)), entries);
        assertSame(term, entries.get(0).getKey());
        assertSame(description, entries.get(0).getValue());
        assertThrows(UnsupportedOperationException.class, () -> entries.add(Map.entry(term, description)));
        assertThrows(UnsupportedOperationException.class, () -> entries.get(0).setValue(text("changed")));
        assertThrows(UnsupportedOperationException.class, () -> children.put(term, text("changed")));
        assertThrows(UnsupportedOperationException.class, () -> children.remove(term));
        assertThrows(UnsupportedOperationException.class, () -> children.entrySet().iterator().next().setValue(text("changed")));
        assertThrows(UnsupportedOperationException.class, () -> children.keySet().remove(term));
        assertThrows(UnsupportedOperationException.class, () -> children.values().remove(description));
        assertThrows(UnsupportedOperationException.class, () -> children.replaceAll((key, value) -> text("changed")));
    }

    @Test
    void manualMapBridgeSnapshotsEntriesAndOrderIncludingNullDescriptions() {
        final var manual = new LinkedHashMap<Element, Element>();
        manual.put(text("first"), text("one"));
        manual.put(text("second"), null);
        final var entries = DescriptionEntries.entries(manual);
        manual.put(text("first"), text("changed"));
        manual.clear();
        assertEquals(List.of(Map.entry(text("first"), text("one")),
                new AbstractMap.SimpleImmutableEntry<>(text("second"), null)), entries);
        assertThrows(UnsupportedOperationException.class, () -> entries.clear());
        assertThrows(UnsupportedOperationException.class, () -> entries.get(0).setValue(text("changed")));
    }

    @Test
    void defaultVisitorTraversesEveryOccurrenceInOrderIncludingManualMaps() {
        final var visited = new ArrayList<Text>();
        final Visitor<Void> visitor = new Visitor<>() {
            @Override
            public void visitText(final Text element) {
                visited.add(element);
            }
        };
        visitor.visitElement(parse("term:: one\nterm:: one\nother:: two"));
        assertEquals(List.of(text("term"), text("one"), text("term"), text("one"), text("other"), text("two")), visited);
        visited.clear();
        visitor.visitElement(new DescriptionList(Map.of(text("manual"), text("value")), Map.of()));
        assertEquals(List.of(text("manual"), text("value")), visited);
    }

    @Test
    void manualMapRenderersKeepIterationOrderAndAcceptNullDescriptions() {
        final var manual = new LinkedHashMap<Element, Element>();
        manual.put(text("first"), text("one"));
        manual.put(text("empty"), null);
        final var list = new DescriptionList(manual, Map.of());
        final var markdown = new GithubFlavoredMarkdownRenderer();
        markdown.visitDescriptionList(list);
        assertEquals("**first**\\\none\n\n**empty**\n", markdown.result());
        final var fo = new FoRenderer();
        fo.visit(new Document(new Parser().parse("", new Parser.ParserContext(null)).header(), new Body(List.of(list))));
        assertTrue(fo.result().contains("<fo:inline>first</fo:inline>"));
        assertTrue(fo.result().contains("<fo:inline>empty</fo:inline>"));
        assertTrue(fo.result().contains("<fo:inline>one</fo:inline>"));
    }

    @Test
    void emptyDescriptionsAlsoKeepTheirSourceOccurrenceWithoutChangingTheirExistingTree() {
        final var entries = DescriptionEntries.entries(parse("term::\nterm:: same").children());
        assertEquals(2, entries.size());
        assertEquals(new Paragraph(List.of(), Map.of()), entries.get(0).getValue());
        assertEquals(text("same"), entries.get(1).getValue());
    }

    @Test
    void sectionIdIndexVisitsSectionsInDescriptionsHiddenByTheCollapsedView() {
        final var first = new Section(2, text("First"), List.of(), Map.of());
        final var second = new Section(2, text("Second"), List.of(), Map.of());
        final var list = new DescriptionList(DescriptionEntries.copyOf(List.of(
                Map.entry(text("term"), first), Map.entry(text("term"), second))), Map.of());
        final var ids = new VisitorSibling().sectionIds(new Body(List.of(list)), key -> null);
        assertEquals("_first", ids.get(first.title()));
        assertEquals("_second", ids.get(second.title()));
        assertEquals(2, ids.size());
    }

    @Test
    void markdownAndFoRenderIdenticalAndDifferentOccurrencesRatherThanCollapsedLookup() {
        final var document = new Parser().parse("term:: one\nterm:: one\nterm:: two\nother:: three", new Parser.ParserContext(null));
        final var markdown = new GithubFlavoredMarkdownRenderer();
        markdown.visit(document);
        assertEquals("**term**\\\none\n\n**term**\\\none\n\n**term**\\\ntwo\n\n**other**\\\nthree\n", markdown.result());
        final var fo = new FoRenderer();
        fo.visit(document);
        final var result = fo.result();
        assertEquals(3, result.split(">term</fo:inline>", -1).length - 1);
        assertEquals(2, result.split(">one</fo:inline>", -1).length - 1);
        assertTrue(result.contains("two"));
        assertTrue(result.contains("three"));
    }

    @Test
    void callbacksKeepOriginalIdentitiesForEqualRetainedDescriptions() {
        final var file = Path.of("virtual", "duplicates.adoc");
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final RelativeContentResolver resolver = (parent, ref, charset) -> Optional.of(
                new RelativeContentResolver.Resolved(file,
                        "term:: desc\n+\n----\nsame\n----\nterm:: desc\n+\n----\nsame\n----".lines().toList()));
        final var body = new Parser().parseBody("include::duplicates.adoc[]", new Parser.ParserContext(resolver,
                (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span)));
        final var list = assertInstanceOf(DescriptionList.class, body.children().get(0));
        final var entries = DescriptionEntries.entries(list.children());
        assertEquals(2, entries.size());
        for (int i = 0; i < entries.size(); i++) {
            final var description = assertInstanceOf(Paragraph.class, entries.get(i).getValue());
            final var code = assertInstanceOf(Code.class, description.children().get(1));
            assertEquals("same\n", code.value());
            // Assert retained callback identities, not the parser's pre-existing equal-source coordinate lookup policy.
            final var spans = events.get(code);
            assertEquals(1, spans.size());
            assertEquals(file, spans.get(0).file());
            assertEquals("----\nsame\n----", spans.get(0).source());
        }
        assertEquals(entries.get(0).getValue(), entries.get(1).getValue());
        assertNotSame(entries.get(0).getValue(), entries.get(1).getValue());
        assertNotSame(((Paragraph) entries.get(0).getValue()).children().get(1),
                ((Paragraph) entries.get(1).getValue()).children().get(1));
        assertFalse(events.isEmpty());
    }

    private DescriptionList parse(final String source) {
        final var body = new Parser().parseBody(source, new Parser.ParserContext(null));
        assertEquals(1, body.children().size());
        return assertInstanceOf(DescriptionList.class, body.children().get(0));
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }
}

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
package io.yupiik.asciidoc.parser.groupedindexcompletion;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.model.Revision;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.block.DescriptionEntries;
import io.yupiik.asciidoc.renderer.Visitor;
import io.yupiik.asciidoc.renderer.VisitorSibling;
import io.yupiik.asciidoc.renderer.VisitorState;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class GroupedDescriptionIndexTest {
    @Test
    void defaultTraversalVisitsEveryTermAndTheSharedAnswerOnce() {
        final var answer = text("shared");
        final var list = grouped(answer);
        final var visitor = new RecordingVisitor();
        visitor.visitDescriptionList(list);
        assertEquals(List.of(text("A"), text("B"), answer), visitor.elements);
        assertSame(answer, visitor.elements.get(2));
    }

    @Test
    void equalTermsRemainIdentityDistinctWithoutDuplicatingTheAnswer() {
        final var first = text("same");
        final var second = text("same");
        final var answer = text("shared");
        final var children = DescriptionEntries.copyOf(List.of(
                Map.<Element, Element>entry(first, answer), Map.<Element, Element>entry(second, answer)), List.of(false, true));
        final var visitor = new RecordingVisitor();
        visitor.visitDescriptionList(new DescriptionList(children, Map.of()));
        assertEquals(1, children.size());
        assertEquals(3, visitor.elements.size());
        assertSame(first, visitor.elements.get(0));
        assertSame(second, visitor.elements.get(1));
        assertSame(answer, visitor.elements.get(2));
    }

    @Test
    void sharedSectionAllocatesOneIdAndOneTocEntry() {
        final var section = section("Shared");
        final var body = new Body(List.of(grouped(section)));
        final var sibling = new VisitorSibling();
        assertEquals("_shared", sibling.sectionIds(body, key -> null).get(section.title()));
        final var state = index(body, sibling);
        assertEquals(List.of(new VisitorState.TocSection(1, "_shared", "Shared")), state.tocSections());
        assertEquals("_shared", state.referenceId("Shared"));
        assertEquals("Shared", state.referenceText("_shared"));
        assertNull(state.referenceText("_shared_2"));
    }

    @Test
    void genericCopiesAndUngroupedEntriesPreserveSingletonBehavior() {
        final var section = section("Shared");
        final var source = grouped(section);
        final var ordinary = new LinkedHashMap<>(source.children());
        final var ungrouped = DescriptionEntries.copyOf(DescriptionEntries.entries(source.children()));
        for (final var children : List.of(ordinary, ungrouped)) {
            final var visitor = new RecordingVisitor();
            visitor.visitDescriptionList(new DescriptionList(children, Map.of()));
            assertEquals(List.of(text("A"), section, text("B"), section), visitor.elements);
            final var body = new Body(List.of(new DescriptionList(children, Map.of())));
            assertEquals(2, index(body, new VisitorSibling()).tocSections().size());
        }
    }

    @Test
    void onlyTheRenderedSharedValueIsIndexed() {
        final var hidden = section("Hidden");
        final var shared = section("Shared");
        final var children = DescriptionEntries.copyOf(List.of(
                Map.<Element, Element>entry(text("A"), hidden), Map.<Element, Element>entry(text("B"), shared)), List.of(false, true));
        final var state = index(new Body(List.of(new DescriptionList(children, Map.of()))), new VisitorSibling());
        assertEquals(List.of(new VisitorState.TocSection(1, "_shared", "Shared")), state.tocSections());
        assertNull(state.referenceText("_hidden"));
    }

    @Test
    void reusingTheIndexDoesNotCarryAnAliasAllocationIntoTheNextDocument() {
        final var section = section("Shared");
        final var state = index(new Body(List.of(grouped(section))), new VisitorSibling());
        final var next = document(new Body(List.of(section)));
        state.visit(next);
        state.visitBody(next.body());
        assertEquals(List.of(new VisitorState.TocSection(1, "_shared", "Shared")), state.tocSections());
    }

    private DescriptionList grouped(final Element answer) {
        return new DescriptionList(DescriptionEntries.copyOf(List.of(
                Map.<Element, Element>entry(text("A"), answer), Map.<Element, Element>entry(text("B"), answer)), List.of(false, true)), Map.of());
    }

    private VisitorState index(final Body body, final VisitorSibling sibling) {
        final var state = new VisitorState(sibling, key -> null);
        state.visit(document(body));
        state.visitBody(body);
        return state;
    }

    private Document document(final Body body) {
        return new Document(new Header("", List.of(), new Revision("", "", ""), Map.of()), body);
    }

    private Section section(final String title) {
        return new Section(2, text(title), List.of(), Map.of());
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private static final class RecordingVisitor implements Visitor<Void> {
        private final List<Element> elements = new ArrayList<>();

        @Override
        public void visitText(final Text element) {
            elements.add(element);
        }

        @Override
        public void visitSection(final Section element) {
            elements.add(element);
            Visitor.super.visitSection(element);
        }
    }
}

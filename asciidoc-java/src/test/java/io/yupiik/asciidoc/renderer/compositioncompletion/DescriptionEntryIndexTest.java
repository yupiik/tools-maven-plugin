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
package io.yupiik.asciidoc.renderer.compositioncompletion;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.block.DescriptionEntries;
import io.yupiik.asciidoc.renderer.VisitorSibling;
import io.yupiik.asciidoc.renderer.VisitorState;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class DescriptionEntryIndexTest {
    @Test
    void referenceAndTocIndexIncludesDescriptionsHiddenByTheLegacyMapView() {
        final var term = new Text(List.of(), "same", Map.of());
        final var first = new Section(2, new Text(List.of(), "First", Map.of()), List.of(), Map.of("id", "first"));
        final var second = new Section(2, new Text(List.of(), "Second", Map.of()), List.of(), Map.of("id", "second"));
        final var entries = DescriptionEntries.copyOf(List.of(Map.<Element, Element>entry(term, first), Map.<Element, Element>entry(term, second)));
        assertEquals(1, entries.size());
        assertEquals(second, entries.get(term));
        final var state = new VisitorState(new VisitorSibling(), key -> null);
        state.visitBody(new Body(List.of(new DescriptionList(entries, Map.of()))));
        assertEquals("First", state.referenceText("first"));
        assertEquals("Second", state.referenceText("second"));
        assertEquals(List.of(new VisitorState.TocSection(1, "first", "First"), new VisitorState.TocSection(1, "second", "Second")),
                state.tocSections());
    }
}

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
package io.yupiik.asciidoc.renderer.performanceclassification;

import io.yupiik.asciidoc.model.CallOut;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.VisitorSibling;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RendererClassificationTest {
    @Test
    void optionQueriesRetainNullEmptyExpandedAndAliasBehavior() {
        final var sibling = new VisitorSibling();
        assertFalse(sibling.hasOption(null, "nowrap"));
        assertFalse(sibling.hasOption(Map.of(), "nowrap"));
        assertFalse(sibling.hasOption(Map.of("role", "nowrap"), "nowrap"));
        assertTrue(sibling.hasOption(Map.of("nowrap-option", ""), "nowrap"));
        assertTrue(sibling.hasOption(Map.of("opts", "other,  nowrap ,third"), "nowrap"));
        assertFalse(sibling.hasOption(Map.of("opts", "other,  nowrap ,third"), "wrap"));
    }

    @Test
    void inlineClassificationRetainsVirtualShortCircuitOrder() {
        final var first = text("first");
        final var second = text("second");
        final var calls = new ArrayList<Element>();
        final var renderer = new AsciidoctorLikeHtmlRenderer() {
            @Override
            protected boolean isInline(final Element element) {
                calls.add(element);
                return super.isInline(element);
            }
        };
        renderer.visitParagraph(new Paragraph(List.of(first, second), Map.of()));
        assertEquals(List.of(first, second, first, first, second), calls.subList(0, 5));
        assertTrue(renderer.result().contains("<p>firstsecond</p>"), renderer.result());
    }

    @Test
    void mixedChildrenStopAtTheSameFirstNonMatchingChild() {
        final var first = text("first");
        final var block = new Code("block", Map.of(), false, List.of());
        final var calls = new ArrayList<Element>();
        final var renderer = new AsciidoctorLikeHtmlRenderer() {
            @Override
            protected boolean isInline(final Element element) {
                calls.add(element);
                return super.isInline(element);
            }
        };
        renderer.visitParagraph(new Paragraph(List.of(first, block), Map.of()));
        assertEquals(List.of(first, block, first, first, block), calls.subList(0, 5));
        assertTrue(renderer.result().contains("listingblock"), renderer.result());
    }

    @Test
    void classificationFailureDoesNotVisitLaterSiblings() {
        final var first = text("first");
        final var calls = new ArrayList<Element>();
        final var renderer = new AsciidoctorLikeHtmlRenderer() {
            @Override
            protected boolean isInline(final Element element) {
                calls.add(element);
                throw new IllegalStateException("custom classifier");
            }
        };
        assertThrows(IllegalStateException.class, () -> renderer.visitParagraph(
                new Paragraph(List.of(first, text("second")), Map.of())));
        assertEquals(List.of(first), calls);
    }

    @Test
    void emptyCalloutsStayImmutableAndAreRecomputedAfterCallerMutation() {
        final var lines = new ArrayList<List<CallOut>>();
        final var code = new Code("code", Map.of(), false, lines);
        final var empty = code.callOuts();
        assertEquals(List.of(), empty);
        final var first = new CallOut(1, text("first"));
        assertThrows(UnsupportedOperationException.class, () -> empty.add(first));
        lines.add(List.of(first, first));
        assertEquals(List.of(first), code.callOuts());
        assertEquals(List.of(), empty);
        lines.clear();
        assertEquals(List.of(), code.callOuts());
    }

    @Test
    void nonemptyCalloutsRetainFirstAppearanceAndRecordEquality() {
        final var first = new CallOut(2, text("first"));
        final var second = new CallOut(1, text("second"));
        final var code = new Code("code", Map.of(), false,
                List.of(List.of(), List.of(first, second), List.of(new CallOut(2, text("first")))));
        assertEquals(List.of(first, second), code.callOuts());
    }

    private static Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }
}

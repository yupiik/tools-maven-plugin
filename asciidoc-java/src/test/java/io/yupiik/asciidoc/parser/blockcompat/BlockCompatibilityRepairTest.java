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
package io.yupiik.asciidoc.parser.blockcompat;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.model.OrderedList;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.internal.Reader;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlockCompatibilityRepairTest {
    @Test
    void consumedBlankAfterHardBreakDoesNotPreventAnIndentedList() {
        for (final var marker : List.of(" * item", "\t- item", "  1. item")) {
            final var elements = body("Then: +\n\n" + marker);
            assertEquals(2, elements.size());
            if (marker.contains("1.")) {
                assertInstanceOf(OrderedList.class, elements.get(1));
            } else {
                assertInstanceOf(UnOrderedList.class, elements.get(1));
            }
        }
    }

    @Test
    void trailingSpacesOnListMarkerDoNotCreateAnOuterHardBreak() {
        for (final var marker : List.of("*", "-", ".")) {
            final var elements = body(marker + " line  \n.dot text");
            assertEquals(1, elements.size());
            final var items = marker.equals(".") ? assertInstanceOf(OrderedList.class, elements.get(0)).children() :
                    assertInstanceOf(UnOrderedList.class, elements.get(0)).children();
            assertEquals(List.of(new Text(List.of(), "line\n.dot text", Map.of())), items);
        }
    }

    @Test
    void wrappedListCodeIsReadInTheItemNotBeforeListDispatch() {
        for (final var marker : List.of("*", "-", ".")) {
            final var elements = body(marker + " before `open\nwrapped` after\n" + marker + " sibling");
            assertEquals(1, elements.size());
            final var items = marker.equals(".") ? assertInstanceOf(OrderedList.class, elements.get(0)).children() :
                    assertInstanceOf(UnOrderedList.class, elements.get(0)).children();
            assertEquals(2, items.size());
            assertTrue(items.get(0).toString().contains("open\nwrapped"), items.toString());
            assertEquals(new Text(List.of(), "sibling", Map.of()), items.get(1));
        }
    }

    @Test
    void hardBreakBlankAndIndentedListKeepPhysicalCallbacks() {
        final var reported = new IdentityHashMap<Element, SourceSpan>();
        final var reader = new Reader(List.of("Then: +", "", "\t- [x] done", "", "after"), null, reported::put);
        final var elements = new Parser().parseBody(reader, null).children();
        final var list = assertInstanceOf(UnOrderedList.class, elements.get(1));
        assertEquals("true", list.options().get("checklist"));
        assertEquals(3, reported.get(list).startLine());
        assertEquals(3, reported.get(list).endLine());
        assertEquals("\t- [x] done", reported.get(list).source());
        assertEquals(5, reported.get(elements.get(2)).startLine());
    }

    @Test
    void itemHardBreakDotStillRetainsItsCompactListProjection() {
        final var list = assertInstanceOf(UnOrderedList.class, body("* line +\n// skip\n.dot text").get(0));
        assertEquals(List.of(new Paragraph(List.of(new Text(List.of(), "line", Map.of()), new LineBreak(),
                new Text(List.of(), ".dot text", Map.of())), Map.of())), list.children());
    }

    @Test
    void wrappedListCodeKeepsPhysicalItemAndSiblingCallbacks() {
        final var reported = new IdentityHashMap<Element, SourceSpan>();
        final var reader = new Reader(List.of("* before `open", "wrapped` after", "* sibling", "", "after"), null, reported::put);
        final var elements = new Parser().parseBody(reader, null).children();
        final var list = assertInstanceOf(UnOrderedList.class, elements.get(0));
        assertEquals(1, reported.get(list.children().get(0)).startLine());
        assertEquals(2, reported.get(list.children().get(0)).endLine());
        assertEquals("before `open\nwrapped` after", reported.get(list.children().get(0)).source());
        // A plain Reader's nested item coordinates are item-relative (SourceSpan's public contract).
        assertEquals(1, reported.get(list.children().get(1)).startLine());
        assertEquals("sibling", reported.get(list.children().get(1)).source());
        assertEquals(5, reported.get(elements.get(1)).startLine());
    }

    @Test
    void paragraphFixesAlsoApplyInTheExistingAsciidoctorSyntaxProfile() {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(Parser.SyntaxProfile.ASCIIDOCTOR));
        final var elements = parser.parseBody(new Reader(List.of("Then: +", "", " * before `open", "wrapped` after", " * sibling")), null).children();
        final var list = assertInstanceOf(UnOrderedList.class, elements.get(1));
        assertEquals(2, list.children().size());
        assertEquals(new Text(List.of(), "sibling", Map.of()), list.children().get(1));
    }

    @Test
    void longWrappedItemIsBoundedAndDoesNotLoseItsNextSibling() {
        final var source = "* before `open\n" + "wrapped\n".repeat(12000) + "end`\n* sibling\n\nafter";
        final var elements = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> body(source));
        final var list = assertInstanceOf(UnOrderedList.class, elements.get(0));
        assertEquals(2, list.children().size());
        assertEquals(new Text(List.of(), "sibling", Map.of()), list.children().get(1));
        assertEquals(new Text(List.of(), "after", Map.of()), elements.get(1));
    }

    private List<Element> body(final String source) {
        return new Parser().parseBody(new Reader(source.lines().toList()), null).children();
    }
}

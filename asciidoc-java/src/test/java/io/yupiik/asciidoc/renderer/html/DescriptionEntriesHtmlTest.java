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
package io.yupiik.asciidoc.renderer.html;

import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.block.DescriptionEntries;
import io.yupiik.asciidoc.parser.Parser;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DescriptionEntriesHtmlTest {
    @ParameterizedTest
    @CsvSource({"default,same", "default,different", "horizontal,same", "horizontal,different", "qanda,same", "qanda,different"})
    void parsedDuplicateTermsKeepBothDescriptions(final String style, final String kind) {
        final var second = "same".equals(kind) ? "first" : "second";
        final var source = ("default".equals(style) ? "" : '[' + style + "]\n") + "Term:: first\nTerm:: " + second;
        final var document = new Parser().parse(source, new Parser.ParserContext((ref, charset) -> Optional.empty()));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        assertEquals(expected(style, "first", second), renderer.result());
    }

    @ParameterizedTest
    @CsvSource({"default,same", "default,different", "horizontal,same", "horizontal,different", "qanda,same", "qanda,different"})
    void duplicateTermsAndDescriptionsHaveExactOutputAndLosslessSiblingChains(final String style, final String kind) {
        final var term = text("Term");
        final var first = text("first");
        final var second = text("same".equals(kind) ? "first" : "second");
        final var entries = List.<Map.Entry<Element, Element>>of(Map.entry(term, first), Map.entry(text("Term"), second));
        final var children = DescriptionEntries.copyOf(entries);
        final var collapsed = Map.<Element, Element>of(term, second);
        assertEquals(collapsed, children);
        assertEquals(children, collapsed);
        assertEquals(collapsed.hashCode(), children.hashCode());
        assertEquals(1, children.size());
        assertEquals(second, children.get(term));
        assertThrows(UnsupportedOperationException.class, () -> children.put(term, first));
        final var chains = new ArrayList<List<Element>>();
        final var renderer = new AsciidoctorLikeHtmlRenderer() {
            @Override
            public void visitElement(final Element element) {
                if (element == first || element == second) {
                    chains.add(List.copyOf(state.currentChain));
                }
                super.visitElement(element);
            }
        };
        renderer.visitElement(new DescriptionList(children, "default".equals(style) ? Map.of() : Map.of("", style)));
        assertEquals(expected(style, "first", "same".equals(kind) ? "first" : "second"), renderer.result());
        assertEquals(List.of(List.of(first, second), List.of(first, second)), chains);
        assertEquals(entries, DescriptionEntries.entries(children));
    }

    @ParameterizedTest
    @CsvSource({"default", "horizontal", "qanda"})
    void ordinaryManualMapsKeepTheirInsertionOrderAndOutput(final String style) {
        final var children = new LinkedHashMap<Element, Element>();
        children.put(text("Term"), text("first"));
        children.put(text("Other"), text("second"));
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visitElement(new DescriptionList(children, "default".equals(style) ? Map.of() : Map.of("", style)));
        final var duplicate = expected(style, "first", "second");
        final int secondTerm = duplicate.lastIndexOf("Term");
        assertEquals(duplicate.substring(0, secondTerm) + "Other" + duplicate.substring(secondTerm + 4), renderer.result());
        assertEquals(2, children.size());
    }

    private String expected(final String style, final String first, final String second) {
        return switch (style) {
            case "horizontal" -> " <div class=\"hdlist\">\n  <table>\n" + horizontal(first) + horizontal(second) + "  </table>\n </div>\n";
            case "qanda" -> " <div class=\"qlist qanda\">\n  <ol>\n" + qanda(first) + qanda(second) + "  </ol>\n </div>\n";
            default -> " <div class=\"dlist\">\n  <dl>\n" + entry(first) + entry(second) + "  </dl>\n </div>\n";
        };
    }

    private String entry(final String value) {
        return "    <dt class=\"hdlist1\">Term</dt>\n    <dd>\n<p>" + value + "</p>\n</dd>\n";
    }

    private String horizontal(final String value) {
        return "   <tr>\n    <td class=\"hdlist1\">Term</td>\n    <td class=\"hdlist2\">\n" + value + "    </td>\n   </tr>\n";
    }

    private String qanda(final String value) {
        return "   <li>\n    <p><em>Term</em></p>\n    <p>" + value + "</p>\n   </li>\n";
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }
}

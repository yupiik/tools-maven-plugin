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
package io.yupiik.asciidoc.parser.descriptionboundary;

import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.block.ListMarkers;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DescriptionMarkerNestingTest {
    @Test
    void colonRunsRetainTheirCompleteDepthInsteadOfLeakingIntoTerms() {
        assertEquals(new ListMarkers.Description("A", "::", " first"), ListMarkers.description("A:: first"));
        assertEquals(new ListMarkers.Description("B", ":::", " child"), ListMarkers.description("B::: child"));
        assertEquals(new ListMarkers.Description("C", "::::", " deep"), ListMarkers.description("C:::: deep"));
        assertEquals(new ListMarkers.Description("A:", "::::", " text"), ListMarkers.description("A::::: text"));
        assertEquals(new ListMarkers.Description("A;", ";;", " text"), ListMarkers.description("A;;; text"));
        // Preserve the established BROAD rightmost-pair extension rather than silently redefining terms.
        assertEquals(new ListMarkers.Description("A::B", "::", " text"), ListMarkers.description("A::B:: text"));
    }

    @Test
    void exactIssue142ColonNestingReturnsToItsParentInBothProfiles() {
        final var source = "A:: parent\nB::: child\nC:::: deep\nD:: next";
        for (final var profile : Parser.SyntaxProfile.values()) {
            final var document = new Parser(new Parser.Configuration().setSyntaxProfile(profile))
                    .parse(source, new Parser.ParserContext(null));
            final var terms = new ArrayList<String>();
            document.body().children().forEach(element -> collect(element, 0, terms));
            assertEquals(List.of("A:1", "B:2", "C:3", "D:1"), terms, profile.name());
            final var html = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                    .setAttributes(Map.of("noheader", "true")));
            html.visit(document);
            assertEquals(3, html.result().split("<div class=\"dlist\">", -1).length - 1);
            for (final var term : List.of("A", "B", "C", "D")) {
                assertTrue(html.result().contains("<dt class=\"hdlist1\">" + term + "</dt>"));
            }
            final var markdown = new GithubFlavoredMarkdownRenderer();
            markdown.visit(document);
            assertFalse(markdown.result().contains("B:"));
            assertFalse(markdown.result().contains("C::"));
            assertTrue(markdown.result().contains("child"));
            assertTrue(markdown.result().contains("deep"));
        }
    }

    @Test
    void semicolonControlKeepsFlatTermsAndDescriptions() {
        final var document = new Parser().parse("A;; first\nB;; second", new Parser.ParserContext(null));
        final var terms = new ArrayList<String>();
        document.body().children().forEach(element -> collect(element, 0, terms));
        assertEquals(List.of("A:1", "B:1"), terms);
    }

    private static void collect(final Element element, final int depth, final List<String> terms) {
        if (element instanceof DescriptionList list) {
            list.children().forEach((term, description) -> {
                terms.add(((Text) term).value() + ':' + (depth + 1));
                collect(description, depth + 1, terms);
            });
        } else if (element instanceof Paragraph paragraph) {
            paragraph.children().forEach(child -> collect(child, depth, terms));
        }
    }
}

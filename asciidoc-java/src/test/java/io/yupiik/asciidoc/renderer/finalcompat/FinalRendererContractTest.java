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
package io.yupiik.asciidoc.renderer.finalcompat;

import io.yupiik.asciidoc.model.CallOut;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.OpenBlock;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Quote;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FinalRendererContractTest {
    @Test
    void sourceLinkAttributesBelongToAnchorNotOpaqueCodeLabel() {
        assertEquals(" <div class=\"paragraph\">\n <p>See <a href=\"https://u.io\" class=\"x\"><code>a, b</code></a>.</p>\n </div>\n",
                html("See link:https://u.io[`+++a, b+++`, role=x]."));
    }

    @Test
    void independentlyAttributedManualCodeLabelRetainsItsAttributesAndDispatch() {
        final var calls = new AtomicInteger();
        final var renderer = new AsciidoctorLikeHtmlRenderer() {
            @Override
            public void visitCode(final Code code) {
                calls.incrementAndGet();
                super.visitCode(code);
            }
        };
        renderer.visitLink(new Link("#target", new Code("value", Map.of("role", "label"), true, List.of()), Map.of("role", "link")));
        assertEquals(" <a href=\"#target\" class=\"link\"><code class=\"label\">value</code></a>\n", renderer.result());
        assertEquals(1, calls.get());
    }

    @Test
    void monospaceAndAsciidocCellsKeepDifferentEnvelopes() {
        final var result = html("[cols=\"l,m,a\"]\n|===\n|<literal>\n|<mono>\n|\n----\n<sample>\n----\n|===");
        assertTrue(result.contains("<td class=\"tableblock halign-left valign-top\"><p class=\"tableblock\"><code>&lt;mono&gt;</code></p></td>"), result);
        assertTrue(result.contains("<td class=\"tableblock halign-left valign-top\"><div class=\"content\">\n <div class=\"listingblock\">"), result);
    }

    @Test
    void manualQuoteDispatchDoesNotInventClassesOrChangeSourceQuoteRendering() {
        final var calls = new AtomicInteger();
        final var renderer = new AsciidoctorLikeHtmlRenderer() {
            @Override
            public void visitQuote(final Quote quote) {
                calls.incrementAndGet();
                super.visitQuote(quote);
            }
        };
        final var options = Map.of("role", "quoteblock");
        renderer.visitParagraph(new Paragraph(List.of(text("manual")), options));
        assertEquals(" <div class=\"quoteblock\">\n  <blockquote>\nmanual\n</blockquote>\n </div>\n", renderer.result());
        assertEquals(1, calls.get());
        assertEquals(Map.of("role", "quoteblock"), options);
        assertEquals(" <div class=\"quoteblock\">\n<blockquote>\nsource\n</blockquote>\n</div>\n", html("[quote]\nsource"));
        final var undecorated = new AsciidoctorLikeHtmlRenderer();
        undecorated.visitQuote(new Quote(List.of(), Map.of()));
        assertEquals(" <div>\n  <blockquote>\n</blockquote>\n </div>\n", undecorated.result());
    }

    @Test
    void manualVerseRetainsRealLineFeedsAndOnlyItsEstablishedEnvelopePadding() {
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visitQuote(new Quote(List.of(text(" first\n\n second")), Map.of("role", "verseblock")));
        assertEquals(" <div class=\"verseblock\">\n  <pre class=\"content\"> first\n\n second</pre>\n </div>\n", renderer.result());
    }

    @Test
    void manualTypedCalloutsRemainAdjacentWhileSourceMarkersAreSeparated() {
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visitCode(new Code("x\n", Map.of("language", "ruby"), false,
                List.of(List.of(new CallOut(1, text("one")), new CallOut(2, text("two"))))));
        assertTrue(renderer.result().contains("x <b class=\"conum\">(1)</b><b class=\"conum\">(2)</b>"), renderer.result());
        final var source = html("[source,ruby]\n----\nx <1><2>\n----\n<1> one\n<2> two");
        assertTrue(source.contains("x <b class=\"conum\">(1)</b> <b class=\"conum\">(2)</b>"), source);
    }

    @Test
    void emptyManualExampleCaptionsKeepPaddingAndProtectedTitleDispatch() {
        final var calls = new AtomicInteger();
        final var renderer = new AsciidoctorLikeHtmlRenderer() {
            @Override
            protected void writeBlockTitle(final Map<String, String> options) {
                calls.incrementAndGet();
                super.writeBlockTitle(options);
            }
        };
        renderer.visitElement(new OpenBlock(List.of(), Map.of("", "example", "title", "Manual")));
        assertEquals(" <div class=\"exampleblock\">\n  <div class=\"title\">Example 1. Manual</div>\n  <div class=\"content\">\n  </div>\n </div>\n", renderer.result());
        assertEquals(1, calls.get());
    }

    @Test
    void markdownCellStylesMergePerRunWithoutMutatingTheModel() {
        final var first = new Paragraph(List.of(text("see "), new Link("https://a.io", text("y"), Map.of()), text(" now")), Map.of("BOLD", ""));
        final var cell = new Paragraph(List.of(first, text(" and "), new Text(List.of(Text.Style.BOLD), "x", Map.of())), Map.of("BOLD", ""));
        final var table = new Table(List.of(List.<Element>of(text("Name")), List.<Element>of(cell)), Map.of());
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visitTable(table);
        assertEquals("| Name |\n| --- |\n| **see [y](https://a.io) now** **and** **x** |\n", renderer.result());
        assertEquals(Map.of("BOLD", ""), first.options());
        assertEquals(List.of(), ((Text) cell.children().get(1)).style());
    }

    @Test
    void markdownRoleSpanInACellDoesNotInventHighlightingOutsideTheCell() {
        final var roleSpan = new Paragraph(List.of(new Link("#cell", new Code("q.cell", Map.of(), true, List.of()), Map.of())), Map.of("MARK", "", "role", "property-path"));
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visitTable(new Table(List.of(List.<Element>of(text("h")), List.<Element>of(roleSpan)), Map.of()));
        renderer.visitParagraph(roleSpan);
        assertEquals("| h |\n| --- |\n| [`q.cell`](#cell) |\n\n<mark>[`q.cell`](#cell)</mark>\n", renderer.result());
    }

    private static Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private static String html(final String source) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
        renderer.visit(new Parser().parse(source, new Parser.ParserContext(null)));
        return renderer.result();
    }
}

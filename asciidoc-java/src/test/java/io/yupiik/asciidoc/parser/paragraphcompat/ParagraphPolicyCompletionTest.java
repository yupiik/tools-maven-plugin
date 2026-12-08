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
package io.yupiik.asciidoc.parser.paragraphcompat;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.model.OrderedList;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParagraphPolicyCompletionTest {
    private Document parse(final String source) {
        return new Parser().parse(source, new Parser.ParserContext(null));
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visit(document);
        return renderer.result();
    }

    private String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }

    @Test
    void wrappedConstrainedAndUnconstrainedEmphasisRetainsPhysicalLineFeeds() {
        // Ruby 2.0.26 keeps the LF inside both constrained and unconstrained spans.
        final var cases = Map.of(
                "before *bold\nwrapped* after", new Paragraph(List.of(
                        new Text(List.of(), "before ", Map.of()),
                        new Text(List.of(Text.Style.BOLD), "bold\nwrapped", Map.of()),
                        new Text(List.of(), " after", Map.of())), Map.of()),
                "before _italic\nwrapped_ after", new Paragraph(List.of(
                        new Text(List.of(), "before ", Map.of()),
                        new Text(List.of(Text.Style.ITALIC), "italic\nwrapped", Map.of()),
                        new Text(List.of(), " after", Map.of())), Map.of()),
                "a**bold\nwrapped**z", new Paragraph(List.of(
                        new Text(List.of(), "a", Map.of()),
                        new Text(List.of(Text.Style.BOLD), "bold\nwrapped", Map.of()),
                        new Text(List.of(), "z", Map.of())), Map.of()),
                "a__italic\nwrapped__z", new Paragraph(List.of(
                        new Text(List.of(), "a", Map.of()),
                        new Text(List.of(Text.Style.ITALIC), "italic\nwrapped", Map.of()),
                        new Text(List.of(), "z", Map.of())), Map.of()),
                "*bold _and\nitalic_ end*", new Paragraph(List.of(new Paragraph(List.of(
                        new Text(List.of(), "bold ", Map.of()),
                        new Text(List.of(Text.Style.ITALIC), "and\nitalic", Map.of()),
                        new Text(List.of(), " end", Map.of())), Map.of("BOLD", ""))), Map.of()));
        for (final var entry : cases.entrySet()) {
            final var wrapped = parse(entry.getKey());
            final var expected = new Document(wrapped.header(), new Body(List.of(entry.getValue())));
            assertEquals(expected.body(), wrapped.body(), entry.getKey());
            assertEquals(html(expected), html(wrapped), entry.getKey());
            assertEquals(markdown(expected), markdown(wrapped), entry.getKey());
        }
    }

    @Test
    void openMarksCannotConsumeBlocksOrListMetadata() {
        for (final var mark : List.of("*", "_", "**", "__", "`")) {
            for (final var block : List.of("----\nx\n----", "--\nx\n--", "....\nx\n....",
                    "++++\nx\n++++", "|===\n|x\n|===", "== Heading\n\nx", ".Title\n\nx")) {
                final var document = parse("before " + mark + "open\n" + block + "\n\nafter");
                assertTrue(document.body().children().size() >= 2, document.body().toString());
                assertTrue(html(document).contains("after"));
            }
            final var list = parse("before " + mark + "open\n* item\n\nafter");
            assertEquals(new Body(List.of(
                    new Text(List.of(), "before " + mark + "open\n* item", Map.of()),
                    new Text(List.of(), "after", Map.of()))), list.body());
            assertTrue(html(list).contains("item"));
        }
    }

    @Test
    void explicitHardbreakRemainsAPhysicalBoundary() {
        final var document = parse("before *open\nline +\nlast*");
        assertTrue(document.body().toString().contains("LineBreak"), document.body().toString());
        assertTrue(html(document).contains("last"));
        assertTrue(markdown(document).contains("last"));
    }

    @Test
    void longUnclosedWrappedSpanIsReadWithoutGrowingPrefixRescans() {
        final var source = "before *open\n" + "wrapped\n".repeat(12000) + "end*";
        final var document = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> parse(source));
        assertTrue(html(document).contains("end</strong>"));
    }

    @Test
    void hardbreakOptionHasNoTrailingBreakOrFollowingParagraphLeak() {
        for (final var options : List.of("[options=hardbreaks]", "[%hardbreaks]")) {
            final var document = parse(options + "\none\ntwo\n\nthree\nfour");
            final var first = assertInstanceOf(Paragraph.class, document.body().children().get(0));
            assertEquals(1, first.children().stream().filter(LineBreak.class::isInstance).count());
            assertFalse(first.children().get(first.children().size() - 1) instanceof LineBreak);
            assertEquals("three\nfour", assertInstanceOf(Text.class, document.body().children().get(1)).value());
            assertTrue(html(document).contains("<br"), html(document));
            assertTrue(markdown(document).contains("one\\\ntwo"), markdown(document));
            assertFalse(markdown(document).contains("three\\\nfour"), markdown(document));
        }
        assertFalse(parse("[%hardbreaks]\none").body().toString().contains("LineBreak"));
    }

    @Test
    void documentHardbreakAttributeIsScopedAndUsesExternalAttributeApi() {
        final var source = ":hardbreaks:\n\none\ntwo\n\n:hardbreaks!:\n\nthree\nfour";
        final var document = parse(source);
        assertTrue(html(document).contains("<br"), html(document));
        assertTrue(markdown(document).contains("one\\\ntwo"), markdown(document));
        assertFalse(markdown(document).contains("three\\\nfour"), markdown(document));
        final var parser = new Parser(Map.of("hardbreaks", ""));
        final var global = parser.parse("one\ntwo", new Parser.ParserContext(null));
        assertTrue(markdown(global).contains("one\\\ntwo"), markdown(global));
        final var local = new Parser().parseBody(new Reader(List.of("one", "two")), null,
                new HashMap<>(Map.of("hardbreaks", "")));
        assertTrue(local.toString().contains("LineBreak"), local.toString());
        assertFalse(parse("one\ntwo").body().toString().contains("LineBreak"));
    }

    @Test
    void documentHardbreaksOptionAndExternalUnsetUseTheSameScopedPolicy() {
        for (final var external : List.of(false, true)) {
            final var parser = new Parser(external ? Map.of("hardbreaks-option", "") : Map.of());
            final var source = (external ? "" : ":hardbreaks-option:\n\n") +
                    "one\ntwo\n\n:hardbreaks-option!:\n\nthree\nfour";
            final var document = parser.parse(source, new Parser.ParserContext(null));
            assertTrue(html(document).contains("one<br>\ntwo"), html(document));
            assertTrue(markdown(document).contains("one\\\ntwo"), markdown(document));
            assertFalse(markdown(document).contains("three\\\nfour"), markdown(document));
        }
        assertFalse(parse("one\ntwo").body().toString().contains("LineBreak"));
    }

    @Test
    void metadataAndCommentsAreHandedToTheNestedListNotItsParentOrSibling() {
        for (final var comment : List.of("", "// comment\n", "////\ncomment\n////\n")) {
            for (final var metadata : List.of(".Nested", "[.role]", ".Nested\n[.role]")) {
                final var source = "* parent\n+\n" + metadata + "\n" + comment + "** child\n* sibling\n\nafter";
                final var document = parse(source);
                final var list = assertInstanceOf(UnOrderedList.class, document.body().children().get(0));
                assertEquals(2, list.children().size(), source);
                assertTrue(list.options().isEmpty(), source);
                final var parent = assertInstanceOf(Paragraph.class, list.children().get(0));
                final var nested = parent.children().stream().filter(UnOrderedList.class::isInstance)
                        .map(UnOrderedList.class::cast).findFirst().orElseThrow(() -> new AssertionError(document.body()));
                assertEquals(metadata.contains(".Nested") ? "Nested" : null, nested.options().get("title"), source);
                assertEquals(metadata.contains("[.role]") ? "role" : null, nested.options().get("role"), source);
                assertEquals("sibling", assertInstanceOf(Text.class, list.children().get(1)).value(), source);
                assertFalse(html(document).contains("comment"), html(document));
                assertTrue(markdown(document).contains("child"));
                assertTrue(html(document).contains("after"));
            }
        }
    }

    @Test
    void balancedEqualsHeadingSuffixIsRemovedButUnbalancedAndUnspacedSuffixesAreText() {
        for (final var entry : Map.of("== Heading ==", "Heading", "== Heading ===", "Heading ===",
                "== Heading==", "Heading==").entrySet()) {
            final var document = parse(entry.getKey() + "\n\nbody");
            final var section = assertInstanceOf(Section.class, document.body().children().get(0));
            assertEquals(entry.getValue(), assertInstanceOf(Text.class, section.title()).value());
            assertTrue(html(document).contains(entry.getValue()));
            assertTrue(markdown(document).contains(entry.getValue()));
        }
    }

    @Test
    void nestedMetadataHandoffKeepsDeeperSiblingsAndPhysicalSourceCallbacks() {
        for (final var marker : List.of("*", ".")) {
            final var source = marker + " parent\n+\n.Nested\n[.role]\n// comment\n" + marker.repeat(2) +
                    " child\n" + marker.repeat(2) + " second\n" + marker + " sibling\n\nafter";
            final var spans = new IdentityHashMap<Element, SourceSpan>();
            final var reader = new Reader(source.lines().toList(), null, spans::put);
            final var body = new Parser().parseBody(reader, null);
            final var parentList = body.children().get(0);
            final var items = parentList instanceof UnOrderedList list ? list.children() :
                    assertInstanceOf(OrderedList.class, parentList).children();
            final var item = assertInstanceOf(Paragraph.class, items.get(0));
            final var nested = item.children().stream().filter(e -> e instanceof UnOrderedList || e instanceof OrderedList)
                    .findFirst().orElseThrow(() -> new AssertionError(body));
            final var nestedItems = nested instanceof UnOrderedList list ? list.children() : ((OrderedList) nested).children();
            assertEquals(2, nestedItems.size());
            final var nestedOptions = nested instanceof UnOrderedList list ? list.options() : ((OrderedList) nested).options();
            assertEquals("Nested", nestedOptions.get("title"));
            assertEquals("role", nestedOptions.get("role"));
            assertTrue(spans.containsKey(nested));
            assertTrue(spans.get(nested).source().contains("child"), spans.toString());
            assertEquals(6, spans.get(nested).startLine());
            assertEquals(7, spans.get(nested).endLine());
            assertEquals("sibling", spans.get(items.get(1)).source());
        }
    }

    @Test
    void wrappedParagraphCallbacksRetainPhysicalLinesAndRawAttributes() {
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var reader = new Reader(List.of("before *{name}", "wrapped* after"), null, spans::put);
        final var body = new Parser().parseBody(reader, null, new HashMap<>(Map.of("name", "bold")));
        final var span = spans.get(body.children().get(0));
        assertEquals(1, span.startLine());
        assertEquals(2, span.endLine());
        assertEquals("before *{name}\nwrapped* after", span.source());
        assertTrue(body.toString().contains("bold\nwrapped"), body.toString());
    }

    @Test
    void exactPythonConformanceHeadingInputUsesRubyEqualsSuffixRules() {
        final var document = parse("= Title\n\n== Section ==\n\nBody\n\n## Hash heading\n\nBody\n");
        final var section = assertInstanceOf(Section.class, document.body().children().get(0));
        assertEquals("Section", assertInstanceOf(Text.class, section.title()).value());
        assertTrue(html(document).contains("Hash heading"));
        assertTrue(markdown(document).contains("Section"));
    }
}

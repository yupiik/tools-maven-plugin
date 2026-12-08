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
package io.yupiik.asciidoc.parser.groupedconsumercompletion;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.block.DescriptionEntries;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import io.yupiik.asciidoc.renderer.pdf.FoRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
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

class GroupedDescriptionConsumerCompletionTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void allThreeHtmlStylesHaveExactGroupedOutput(final Parser.SyntaxProfile profile) {
        assertEquals(" <div class=\"dlist\">\n  <dl>\n    <dt class=\"hdlist1\">A</dt>\n    <dt class=\"hdlist1\">B</dt>\n    <dd>\n<p>shared</p>\n</dd>\n  </dl>\n </div>\n",
                html(parse("A::\nB:: shared", profile)));
        assertEquals(" <div class=\"qlist qanda\">\n  <ol>\n   <li>\n    <p><em>A</em></p>\n    <p><em>B</em></p>\n    <p>shared</p>\n   </li>\n  </ol>\n </div>\n",
                html(parse("[qanda]\nA::\nB:: shared", profile)));
        assertEquals(" <div class=\"hdlist\">\n  <table>\n   <tr>\n    <td class=\"hdlist1\">A<br>B</td>\n    <td class=\"hdlist2\">\n<p>shared</p>\n    </td>\n   </tr>\n  </table>\n </div>\n",
                html(parse("[horizontal]\nA::\nB:: shared", profile)));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void markdownStacksEscapedLabelsAndSharesTheAnswer(final Parser.SyntaxProfile profile) {
        final var doc = parse("A [x]::\nB *bold*:: shared & <value>", profile);
        assertEquals("**A \\[x\\]**\\\n**B **bold****\\\nshared & \\<value>\n", markdown(doc));
        assertEquals("**A**\\\n**B**\\\nshared\n", markdown(parse("A::\nB:: shared", profile)));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void foHasTwoLabelsAndOneSharedAnswer(final Parser.SyntaxProfile profile) {
        final var output = fo(parse("A::\nB:: shared", profile));
        assertTrue(output.contains("<fo:block font-weight=\"bold\" keep-with-next=\"always\"><fo:inline>A</fo:inline></fo:block>" +
                "<fo:block font-weight=\"bold\" keep-with-next=\"always\"><fo:inline>B</fo:inline></fo:block>" +
                "<fo:block start-indent=\"14pt\" space-after=\"6pt\"><fo:block><fo:inline>shared</fo:inline></fo:block></fo:block>"), output);
        assertEquals(1, count(output, ">shared</fo:inline>"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void duplicateEqualTermsStayDistinctAndInTheirPhysicalOrder(final Parser.SyntaxProfile profile) {
        final var doc = parse("same::\nsame:: shared\nsame:: other", profile);
        final var children = list(doc).children();
        final var entries = DescriptionEntries.entries(children);
        final var groups = DescriptionEntries.groups(children);
        assertEquals(3, entries.size());
        assertEquals(2, groups.size());
        assertEquals(2, groups.get(0).terms().size());
        assertEquals(entries.get(0).getKey(), entries.get(1).getKey());
        assertNotSame(entries.get(0).getKey(), entries.get(1).getKey());
        assertSame(entries.get(0).getKey(), groups.get(0).terms().get(0));
        assertSame(entries.get(1).getKey(), groups.get(0).terms().get(1));
        assertSame(entries.get(1).getValue(), groups.get(0).description());
        assertEquals(3, count(html(doc), ">same</dt>"));
        assertEquals(1, count(html(doc), ">shared</p>"));
        assertEquals("**same**\\\n**same**\\\nshared\n\n**same**\\\nother\n", markdown(doc));
        assertEquals(3, count(fo(doc), ">same</fo:inline>"));
        assertEquals(1, count(fo(doc), ">shared</fo:inline>"));
        final var horizontal = html(parse("[horizontal]\nsame::\nsame:: shared\nsame:: other", profile));
        assertTrue(horizontal.contains("<td class=\"hdlist1\">same<br>same</td>\n    <td class=\"hdlist2\">\n<p>shared</p>\n"), horizontal);
        assertTrue(horizontal.contains("<td class=\"hdlist1\">same</td>\n    <td class=\"hdlist2\">\n<p>other</p>\n"), horizontal);
    }

    @Test
    void groupedProvenanceIsImmutableButThePublicMapAndRecordStayLawful() {
        final var doc = parse("A::\nB:: shared", Parser.SyntaxProfile.ASCIIDOCTOR);
        final var original = list(doc);
        final var children = original.children();
        final var copy = new LinkedHashMap<>(children);
        assertEquals(copy, children);
        assertEquals(children, copy);
        assertEquals(copy.hashCode(), children.hashCode());
        assertEquals(copy.entrySet(), children.entrySet());
        assertEquals(original, new DescriptionList(copy, original.options()));
        assertEquals(1, DescriptionEntries.groups(children).size());
        assertEquals(2, DescriptionEntries.groups(copy).size());
        assertEquals(2, DescriptionEntries.groups(Map.copyOf(children)).size());
        assertEquals(2, DescriptionEntries.groups(DescriptionEntries.copyOf(DescriptionEntries.entries(children))).size());
        assertThrows(UnsupportedOperationException.class, () -> DescriptionEntries.groups(children).clear());
        assertThrows(UnsupportedOperationException.class, () -> DescriptionEntries.groups(children).get(0).terms().clear());
        assertThrows(UnsupportedOperationException.class, () -> DescriptionEntries.entries(children).get(0).setValue(text("changed")));
        assertEquals("**A**\\\n**B**\\\nshared\n", markdown(doc));
        assertEquals("**A**\n\n\n\n**B**\\\nshared\n", markdown(new Document(doc.header(), new Body(List.of(new DescriptionList(copy, Map.of()))))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"default", "qanda", "horizontal"})
    void manualMapNeverInfersGroupingFromSharedValueIdentity(final String style) {
        final var shared = text("shared");
        final var children = new LinkedHashMap<Element, Element>();
        children.put(text("A"), shared);
        children.put(text("B"), shared);
        final var options = "default".equals(style) ? Map.<String, String>of() : Map.of("", style);
        final var dl = new DescriptionList(children, options);
        final var base = parse("", Parser.SyntaxProfile.ASCIIDOCTOR);
        final var doc = new Document(base.header(), new Body(List.of(dl)));
        final var item = switch (style) {
            case "qanda" -> "   <li>\n    <p><em>%s</em></p>\n    <p>shared</p>\n   </li>\n";
            case "horizontal" -> "   <tr>\n    <td class=\"hdlist1\">%s</td>\n    <td class=\"hdlist2\">\nshared    </td>\n   </tr>\n";
            default -> "    <dt class=\"hdlist1\">%s</dt>\n    <dd>\n<p>shared</p>\n</dd>\n";
        };
        final var expected = switch (style) {
            case "qanda" -> " <div class=\"qlist qanda\">\n  <ol>\n" + item.formatted("A") + item.formatted("B") + "  </ol>\n </div>\n";
            case "horizontal" -> " <div class=\"hdlist\">\n  <table>\n" + item.formatted("A") + item.formatted("B") + "  </table>\n </div>\n";
            default -> " <div class=\"dlist\">\n  <dl>\n" + item.formatted("A") + item.formatted("B") + "  </dl>\n </div>\n";
        };
        assertEquals(expected, html(doc));
        assertEquals("**A**\\\nshared\n\n**B**\\\nshared\n", markdown(doc));
        final var foItem = "<fo:block font-weight=\"bold\" keep-with-next=\"always\"><fo:inline>%s</fo:inline></fo:block><fo:block start-indent=\"14pt\" space-after=\"6pt\"><fo:block><fo:inline>shared</fo:inline></fo:block></fo:block>";
        assertTrue(fo(doc).contains(foItem.formatted("A") + foItem.formatted("B")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"default", "qanda", "horizontal"})
    void eachAnswerIsVisitedOnceWithItsOriginalIdentity(final String style) {
        final var doc = parse(("default".equals(style) ? "" : '[' + style + "]\n") + "A::\nB:: shared\nC:: next", Parser.SyntaxProfile.ASCIIDOCTOR);
        final var groups = DescriptionEntries.groups(list(doc).children());
        final var chains = new ArrayList<Element>();
        final var renderer = new AsciidoctorLikeHtmlRenderer() {
            @Override
            public void visitElement(final Element element) {
                if (element == groups.get(0).description() || element == groups.get(1).description()) {
                    chains.add(element);
                }
                super.visitElement(element);
            }
        };
        renderer.visitElement(list(doc));
        final var expected = List.of(groups.get(0).description(), groups.get(1).description());
        assertEquals(expected, chains);
        assertSame(groups.get(0).description(), chains.get(0));
        assertSame(groups.get(1).description(), chains.get(1));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void renderingDoesNotReparseOrChangeSourceCallbacksAndReuseStartsFresh(final Parser.SyntaxProfile profile) {
        final var events = new IdentityHashMap<Element, List<SourceSpan>>();
        final var calls = new ArrayList<String>();
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        final var context = new Parser.ParserContext((ref, charset) -> {
            calls.add(ref);
            return Optional.empty();
        }, (element, span) -> events.computeIfAbsent(element, key -> new ArrayList<>()).add(span));
        final var doc = parser.parse("A::\nB:: shared", context);
        final var entries = DescriptionEntries.entries(list(doc).children());
        assertSame(entries.get(0).getKey(), DescriptionEntries.groups(list(doc).children()).get(0).terms().get(0));
        assertSame(entries.get(1).getKey(), DescriptionEntries.groups(list(doc).children()).get(0).terms().get(1));
        final var before = events.values().stream().mapToInt(List::size).sum();
        assertEquals(2, before);
        for (int i = 0; i < 2; i++) {
            assertEquals(html(doc), html(parser.parse("A::\nB:: shared", new Parser.ParserContext(null))));
            assertEquals(markdown(doc), markdown(doc));
            assertEquals(fo(doc), fo(doc));
        }
        assertEquals(before, events.values().stream().mapToInt(List::size).sum());
        assertTrue(calls.isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"default", "qanda", "horizontal"})
    void sharedNormalProgramCountersRunOnlyOnceOnRealRender(final String style) {
        final var doc = parse(("default".equals(style) ? "" : '[' + style + "]\n") +
                "A::\nB:: shared {counter:seq}\n\nafter {counter:seq}", Parser.SyntaxProfile.ASCIIDOCTOR);
        final var renderer = htmlRenderer();
        renderer.visit(doc);
        final var first = renderer.result();
        assertTrue(first.contains("shared 1"), first);
        assertTrue(first.contains("after 2"), first);
        assertEquals(1, count(first, "shared 1"));
        assertEquals("**A**\\\n**B**\\\nshared 1\n\nafter 2\n", markdown(doc));
        renderer.visit(doc);
        // HTML's public visitor API appends output; its document-scoped counters reset.
        assertEquals(first + first, renderer.result());
        assertEquals(first, html(doc));
        renderer.visit(parse("plain", Parser.SyntaxProfile.ASCIIDOCTOR));
        assertFalse(renderer.result().substring(2 * first.length()).contains("footnote"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"default", "qanda", "horizontal"})
    void sharedNoteAttributesAndRichNotesAreRegisteredOnceAndReset(final String style) {
        for (final var note : List.of("{note}", "rich *note*")) {
            final var doc = parse(":note: shared\n\n" + ("default".equals(style) ? "" : '[' + style + "]\n") +
                    "A::\nB:: shared footnote:[" + note + "]", Parser.SyntaxProfile.ASCIIDOCTOR);
            final var renderer = htmlRenderer();
            renderer.visit(doc);
            final var first = renderer.result();
            assertEquals(1, count(first, "id=\"_footnoteref_1\""));
            assertEquals(1, count(first, "id=\"_footnotedef_1\""));
            assertFalse(first.contains("_footnoteref_2"), first);
            assertTrue(first.contains("{note}".equals(note) ? ". shared" : "rich <strong>note</strong>"), first);
            renderer.visit(doc);
            assertEquals(first + first, renderer.result());
            assertEquals(first, html(doc));
            final var md = markdown(doc);
            assertEquals(1, count(md, "[^1]:"));
            assertFalse(md.contains("[^2]"), md);
            renderer.visit(parse("plain", Parser.SyntaxProfile.ASCIIDOCTOR));
            assertFalse(renderer.result().substring(2 * first.length()).contains("footnote"));
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void retainedOptionsAndOpaqueOriginsStayOnTheOriginalSharedChild(final Parser.SyntaxProfile profile) {
        final var doc = parse("A::\nB:: pass:[<b>raw</b>] {counter:seq}\n\nafter {counter:seq}", profile);
        final var child = DescriptionEntries.groups(list(doc).children()).get(0).description();
        assertSame(DescriptionEntries.entries(list(doc).children()).get(1).getValue(), child);
        final var output = html(doc);
        assertTrue(output.contains("<b>raw</b> 1"), output);
        assertTrue(output.contains("after 2"), output);
        assertEquals(1, count(output, "<b>raw</b>"));
        assertEquals("**A**\\\n**B**\\\n<b>raw</b> 1\n\nafter 2\n", markdown(doc));
        final var retained = parse(":value: *bold*\n\nA::\nB:: {value} {counter:seq}\n\nafter {counter:seq}", profile);
        assertTrue(html(retained).contains("*bold* 1"));
        assertEquals("**A**\\\n**B**\\\n\\*bold\\* 1\n\nafter 2\n", markdown(retained));
    }

    @ParameterizedTest
    @ValueSource(strings = {"default", "qanda", "horizontal"})
    void continuationBlocksAreNotDuplicatedOrPlacedInsideAnAnswerParagraph(final String style) {
        final var doc = parse(("default".equals(style) ? "" : '[' + style + "]\n") +
                "A::\nB:: shared\n+\n----\ncode\n----", Parser.SyntaxProfile.ASCIIDOCTOR);
        final var output = html(doc);
        assertEquals(1, count(output, "class=\"listingblock\""));
        assertFalse(output.contains("<p>shared <div"), output);
        assertEquals("**A**\\\n**B**\n\n  shared\n\n  ```\n  code\n  ```\n", markdown(doc));
        assertEquals(1, count(fo(doc), ">code"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"default", "qanda", "horizontal"})
    void sharedChildBlockMetadataIsNotDiscardedByTheInlineAnswerEnvelope(final String style) {
        final var answer = new Paragraph(List.of(text("shared")), Map.of("id", "answer-id", "role", "answer", "title", "Answer"));
        final var children = DescriptionEntries.copyOf(List.of(
                Map.<Element, Element>entry(text("A"), new Paragraph(List.of(), Map.of())),
                Map.<Element, Element>entry(text("B"), answer)), List.of(false, true));
        final var options = "default".equals(style) ? Map.<String, String>of() : Map.of("", style);
        final var empty = parse("", Parser.SyntaxProfile.ASCIIDOCTOR);
        final var output = html(new Document(empty.header(), new Body(List.of(new DescriptionList(children, options)))));
        assertEquals(1, count(output, "id=\"answer-id\""));
        assertTrue(output.contains("class=\"paragraph answer\""), output);
        assertEquals(1, count(output, ">Answer</div>"));
        assertEquals(1, count(output, ">shared</p>"));
        assertSame(answer, DescriptionEntries.groups(children).get(0).description());
    }

    private Document parse(final String source, final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(source, new Parser.ParserContext(null));
    }

    private DescriptionList list(final Document doc) {
        return assertInstanceOf(DescriptionList.class, doc.body().children().get(0));
    }

    private AsciidoctorLikeHtmlRenderer htmlRenderer() {
        return new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
    }

    private String html(final Document doc) {
        final var renderer = htmlRenderer();
        renderer.visit(doc);
        return renderer.result();
    }

    private String markdown(final Document doc) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(doc);
        return renderer.result();
    }

    private String fo(final Document doc) {
        final var renderer = new FoRenderer();
        renderer.visit(doc);
        return renderer.result();
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private int count(final String value, final String token) {
        int result = 0;
        int offset = 0;
        while ((offset = value.indexOf(token, offset)) >= 0) {
            result++;
            offset += token.length();
        }
        return result;
    }
}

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
package io.yupiik.asciidoc.parser.github;

import io.yupiik.asciidoc.model.CallOut;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.model.OrderedList;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Quote;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GithubBlockListTest {
    private List<Element> body(final String source) {
        return new Parser().parseBody(new Reader(source.lines().toList()), null).children();
    }

    @Test
    void quoteDispatchAndConsumptionAgreeInEveryContainer() {
        for (final var prefix : List.of(" ", "\t", "   ", "\u0001", "\u001c")) {
            for (final var container : List.of(
                    "%s", ".Title\n%s", "[role=x]\n%s", "* item\n+\n%s", "term:: item\n%s",
                    "--\n%s\n--", "____\n%s\n____", "[NOTE]\n====\n%s\n====",
                    "[cols=\"1a\"]\n|===\n|\n%s\n|===", "> quote\n%s")) {
                final var source = container.formatted(prefix + "> command") + "\n\nafter";
                final var parsed = assertTimeoutPreemptively(Duration.ofSeconds(2), () -> body(source), source);
                assertFalse(parsed.isEmpty(), source);
                assertTrue(parsed.toString().contains("command"), parsed.toString());
                assertTrue(parsed.toString().contains("after"), parsed.toString());
            }
        }
        assertInstanceOf(Quote.class, body("> quote\n\nafter").get(0));
    }

    @Test
    void escapedCalloutsAreLiteralUnderStrictAndIgnorePoliciesInBothRenderers() {
        for (final var policy : List.of("", ":callout-mismatch: ignore\n\n")) {
            for (final var line : List.of("int a; // \\<1>", "int a; \\<1>")) {
                final var source = policy + "[source,java]\n----\n" + line + "\n----";
                final var document = new Parser().parse(source, new Parser.ParserContext(null));
                final var code = assertInstanceOf(Code.class, document.body().children().get(0));
                assertEquals(line.replace("\\<", "<") + "\n", code.value());
                assertTrue(code.callOuts().isEmpty());
                final var html = new AsciidoctorLikeHtmlRenderer();
                html.visit(document);
                assertTrue(html.result().contains("&lt;1&gt;"), html.result());
                assertFalse(html.result().contains("\\"), html.result());
                assertFalse(html.result().contains("class=\"conum"), html.result());
                final var md = new GithubFlavoredMarkdownRenderer();
                md.visit(document);
                assertTrue(md.result().contains(line.replace("\\<", "<")), md.result());
                assertFalse(md.result().contains("\\<1>"), md.result());
            }
            final var source = policy + "[source,java]\n----\nint a; // <1>\nint b; // \\<2>\n----\n<1> note";
            final var code = assertInstanceOf(Code.class, new Parser().parse(source, new Parser.ParserContext(null)).body().children().get(0));
            assertEquals("int a; //\nint b; // <2>\n", code.value());
            assertEquals(List.of(1), code.lineCallOuts().get(0).stream().map(CallOut::number).toList());
            assertTrue(code.lineCallOuts().get(1).isEmpty());
            final var html = new AsciidoctorLikeHtmlRenderer();
            html.visit(new Parser().parse(source, new Parser.ParserContext(null)));
            assertTrue(html.result().contains("&lt;2&gt;"), html.result());
            final var md = new GithubFlavoredMarkdownRenderer();
            md.visit(new Parser().parse(source, new Parser.ParserContext(null)));
            assertTrue(md.result().contains("int b; // <2>"), md.result());
        }
        final var escapedAuto = assertInstanceOf(Code.class, body("----\nx \\<.>\ny <.>\n----\n<.> note").get(0));
        assertEquals("x <.>\ny\n", escapedAuto.value());
        assertTrue(escapedAuto.lineCallOuts().get(0).isEmpty());
        assertEquals(1, escapedAuto.lineCallOuts().get(1).get(0).number());
        final var trailing = assertInstanceOf(Code.class, body("----\nint a; \\<1>\n\n----").get(0));
        assertEquals("int a; <1>\n\n", trailing.value());
        assertThrows(IllegalArgumentException.class, () -> body("----\nx <1>\n----\n<2> wrong"));
    }

    @Test
    void tabsAndXmlCommentMarkersAreCallouts() {
        final var code = assertInstanceOf(Code.class, body("[source,xml]\n----\n<a/> <!--1-->\n----\n<1>\tnote").get(0));
        assertEquals("<a/>\n", code.value());
        assertEquals(1, code.lineCallOuts().get(0).get(0).number());
        assertTrue(code.lineCallOuts().get(0).get(0).text().toString().contains("note"));
        final var xml = "[source,xml]\n----\n<a/> <!--1-->\n----\n<1>\tnote";
        assertTrue(html(xml).contains("&lt;a/&gt;"));
        assertTrue(html(xml).contains("&lt;!--<b class=\"conum\">(1)</b>--&gt;"));
        assertTrue(markdown(xml).contains("<a/>"));
        assertFalse(markdown(xml).contains("<!--"));
        final var automatic = assertInstanceOf(Code.class, body("----\nx <!--.-->\n----\n<.> note").get(0));
        assertEquals(1, automatic.callOuts().get(0).number());
        for (final var prefix : List.of("//", "#", ";;", "--")) {
            final var prefixed = assertInstanceOf(Code.class, body("----\nx " + prefix + " <1>\n----\n<1>\tnote").get(0));
            assertEquals("x " + prefix + "\n", prefixed.value());
            assertEquals(1, prefixed.lineCallOuts().get(0).size());
        }
    }

    @Test
    void blanksJoinOnlyRecognizedSameFamilyListMarkers() {
        for (final var marker : List.of("*", ".")) {
            final var tight = marker + " a\n" + marker.repeat(2) + " b\n" + marker.repeat(2) + " c\n" + marker + " d";
            for (final var blank : List.of("\n", "\n\n")) {
                final var loose = tight.replace("\n", "\n" + blank);
                assertEquals(body(tight), body(loose), loose);
                assertEquals(html(tight), html(loose));
                assertEquals(markdown(tight), markdown(loose));
            }
        }
        assertEquals(3, assertInstanceOf(UnOrderedList.class, body("- a\n\n- b\n\n- c").get(0)).children().size());
        for (final var next : List.of("Text", "// comment\n\n* b", ". b", "-- b", "--- b", "1) b", "A. b", "I. b")) {
            final var first = next.startsWith("-") ? "- a" : next.contains(")") || next.startsWith("A.") || next.startsWith("I.") ? ". a" : "* a";
            assertEquals(2, body(first + "\n\n" + next).size(), next);
        }
        assertEquals(1, body("* a\n\n\n").size());
    }

    @Test
    void allMarkerTextIsInlineAndCannotMutateDocumentAttributes() {
        for (final var text : List.of("====", "# foo", ":foo: bar", "--", "....", "[a]", "[a] b [c]", ".dot", "// comment", "////", "> quote", "NOTE: text")) {
            // These are still inline text, with Ruby's normal replacements rather than block delimiters.
            final var expectedText = switch (text) {
                case "--" -> "\u2009\u2014\u2009";
                case "...." -> "\u2026\u200b.";
                default -> text;
            };
            for (final var marker : List.of("* ", ". ", "* [x] ")) {
                final var attributes = new HashMap<String, String>();
                final var parsed = new Parser().parseBody(new Reader(List.of(marker + text)), null, attributes);
                assertEquals(1, parsed.children().size(), marker + text);
                final var list = parsed.children().get(0);
                assertTrue(list instanceof UnOrderedList || list instanceof OrderedList, list.toString());
                assertFalse(attributes.containsKey("foo"), parsed.toString());
                assertTrue(parsed.toString().contains(expectedText), parsed.toString());
            }
            final var code = assertInstanceOf(Code.class, body("----\nx <1>\n----\n<1> " + text).get(0));
            assertTrue(code.lineCallOuts().get(0).get(0).text().toString().contains(expectedText), code.toString());
        }
        assertInstanceOf(Code.class, assertInstanceOf(Paragraph.class,
                assertInstanceOf(UnOrderedList.class, body("* text\n+\n[source,java]\n----\nx\n----").get(0)).children().get(0)).children().get(1));
    }

    @Test
    void firstLogicalItemAfterConditionalExpansionIsStillText() {
        final var attrs = new HashMap<String, String>();
        attrs.put("enabled", "");
        final var parsed = new Parser().parseBody(new Reader(List.of("ifdef::enabled[]", "* :foo: bar", "endif::[]")), null, attrs);
        assertFalse(attrs.containsKey("foo"));
        assertTrue(parsed.toString().contains(":foo: bar"), parsed.toString());
        final var included = new Parser().parseBody("include::items.adoc[]", new Parser.ParserContext((ref, options) -> Optional.of(List.of("// comment", "* ====", "* [a] b [c]"))));
        assertTrue(included.toString().contains("===="), included.toString());
        assertTrue(included.toString().contains("[a] b [c]"), included.toString());
    }

    @Test
    void metadataWaitsForOneBlankButNotTwoAfterTitle() {
        // Exact Ruby 2.0.26 inputs and HTML/tree evidence: github-block-list/attach-{kind}-{0,1,2}.
        for (final var block : List.of("[source,java]\n----\nx\n----", "|===\n|x\n|===", "____\nx\n____", "text")) {
            for (int blanks = 0; blanks <= 2; blanks++) {
                final var parsed = body("* item\n+\n.Title\n" + "\n".repeat(blanks) + block + "\n\nafter");
                assertInstanceOf(UnOrderedList.class, parsed.get(0));
                assertEquals(blanks == 2 ? 3 : 2, parsed.size(), parsed.toString());
                if (blanks == 2) {
                    assertEquals(1, assertInstanceOf(UnOrderedList.class, parsed.get(0)).children().size());
                    assertFalse(parsed.get(0).toString().contains("Title"), parsed.toString());
                } else {
                    assertTrue(parsed.get(0).toString().contains("title=Title"), parsed.toString());
                }
            }
        }
        assertEquals(1, body("* item\n+\n.Title\n\n[source,java]\n\n----\nx\n----").size());
    }

    @Test
    void itemTextHardBreakDoesNotTurnTheFollowingDotIntoMetadata() {
        final var list = assertInstanceOf(UnOrderedList.class, body("* line +\n.dot text").get(0));
        final var paragraph = assertInstanceOf(Paragraph.class, list.children().get(0));
        assertInstanceOf(LineBreak.class, paragraph.children().get(1));
        assertTrue(paragraph.children().get(2).toString().contains(".dot text"), paragraph.toString());
    }

    @Test
    void itemSourceCallbacksKeepReturnedIdentitiesAndSourceOrder() {
        final var reported = new ArrayList<Element>();
        final var reader = new Reader(List.of("* first", "+", "second"), null, (element, span) -> reported.add(element));
        final var parsed = new Parser().parseBody(reader, null);
        final var list = assertInstanceOf(UnOrderedList.class, parsed.children().get(0));
        final var item = assertInstanceOf(Paragraph.class, list.children().get(0));
        assertEquals(2, item.children().size());
        final var first = item.children().get(0);
        final var second = item.children().get(1);
        assertTrue(reported.stream().anyMatch(element -> element == first));
        assertTrue(reported.stream().anyMatch(element -> element == second));
        assertTrue(reported.indexOf(first) < reported.indexOf(second), reported.toString());
        assertTrue(reported.stream().anyMatch(element -> element == list));
    }

    private String html(final String source) {
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visit(new Parser().parse(source, new Parser.ParserContext(null)));
        return renderer.result();
    }

    private String markdown(final String source) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(new Parser().parse(source, new Parser.ParserContext(null)));
        return renderer.result();
    }
}

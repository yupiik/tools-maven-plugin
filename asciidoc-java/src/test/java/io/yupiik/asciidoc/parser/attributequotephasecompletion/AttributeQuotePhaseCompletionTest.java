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
package io.yupiik.asciidoc.parser.attributequotephasecompletion;

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AttributeQuotePhaseCompletionTest {
    private static final Parser.ParserContext CONTEXT = new Parser.ParserContext(null);
    private static final List<String> STYLES = List.of("*[[[ref]]]*", "**[[[ref]]]**", "_[[[ref]]]_",
            "#[[[ref]]]#", "[.red]#[[[ref]]]#", "[red]#my [[[ref]]]#", "[.red]*[[[ref]]]*",
            "*_[[[ref]]]_*", "*see [[[ref]]] x `c`*", "[.red]##[[[ref]]]##", "[.red]**[[[ref]]]**");

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void genericB01IsLiteralInThePublicModelAndBothWriters(final Parser.SyntaxProfile profile) {
        final var document = parser(profile).parse(":entry: *bold*\n\n{entry}", CONTEXT);
        assertEquals(new Text(List.of(), "*bold*", Map.of()), document.body().children().get(0));
        assertEquals("*bold*", inline(document));
        assertEquals("\\*bold\\*\n", markdown(document));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void allElevenExpandedAnchorStylesStayLiteralInAstHtmlAndMarkdown(final Parser.SyntaxProfile profile) {
        for (final var value : STYLES) {
            final var document = parser(profile).parse(":entry: " + value + "\n\n{entry} text", CONTEXT);
            final var expected = value.replace("[[[ref]]]", "[<a id=\"ref\"></a>]") + " text";
            assertEquals(expected, inline(document), value);
            assertNoStyle(document.body().children());
            final var anchor = texts(document.body().children()).stream().filter(text -> text.options().containsKey("bibliography")).findFirst().orElseThrow();
            assertEquals(Map.of("id", "ref", "bibliography", ""), anchor.options());
            assertEquals(Map.of("id", "ref", "bibliography", "").hashCode(), anchor.options().hashCode());
            final var md = markdown(document);
            assertTrue(md.contains("<a id=\"ref\"></a>"), md);
            assertFalse(md.contains("<strong>"), md);
            assertFalse(md.contains("<em>"), md);
            assertFalse(md.contains("<span"), md);
            assertTrue(md.contains("\\[<a id=\"ref\"></a>\\]"), md);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void physicalStylesAroundDeferredReferencesStillOwnTheirFormatting(final Parser.SyntaxProfile profile) {
        for (final var value : STYLES) {
            final var parser = parser(profile);
            final var physical = parser.parse(value + " text", CONTEXT);
            final var deferred = parser.parse(":entry: [[[ref]]]\n\n" + value.replace("[[[ref]]]", "{entry}") + " text", CONTEXT);
            assertEquals(inline(physical), inline(deferred), value);
            assertEquals(markdown(physical), markdown(deferred), value);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void explicitOrderAndModifiersSelectTheirRealStages(final Parser.SyntaxProfile profile) {
        for (final var subs : List.of("attributes,quotes,macros", "attributes+")) {
            final var document = parser(profile).parse(":entry: *bold*\n\n[subs=\"" + subs + "\"]\n{entry}", CONTEXT);
            assertEquals("<strong>bold</strong>", inline(document), subs);
            assertTrue(markdown(document).contains("**bold**"));
        }
        for (final var subs : List.of("attributes", "normal,-quotes")) {
            assertEquals("*bold*", inline(parser(profile).parse(":entry: *bold*\n\n[subs=\"" + subs + "\"]\n{entry}", CONTEXT)), subs);
        }
        assertEquals("{entry}", inline(parser(profile).parse(":entry: *bold*\n\n[subs=\"quotes,macros\"]\n{entry}", CONTEXT)));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void macrosAfterAttributesStillRecognizeIntroducedNativeProducers(final Parser.SyntaxProfile profile) {
        final var document = parser(profile).parse(":entry: *bold* [[[ref]]] footnote:[note] https://example.org\n\n{entry}", CONTEXT);
        final var html = html(document, Map.of());
        assertTrue(html.contains("*bold* [<a id=\"ref\"></a>]"), html);
        assertTrue(html.contains("_footnoteref_1"), html);
        assertTrue(html.contains("href=\"https://example.org\""), html);
        final var md = markdown(document);
        assertTrue(md.contains("\\*bold\\*"), md);
        assertTrue(md.contains("[^1]"), md);
        assertTrue(md.contains("https://example.org"), md);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void deferredRendererOnlyAttributesResumeWithoutQuotesAndWithoutLeakingSelection(final Parser.SyntaxProfile profile) {
        final var parser = parser(profile);
        final var document = parser.parse("{entry}", CONTEXT);
        final var root = document.body().children().get(0);
        final var attribute = assertInstanceOf(Attribute.class, root instanceof Paragraph paragraph ? paragraph.children().get(0) : root);
        assertNoStyle(attribute.evaluator().apply("*bold* [[[ref]]]"));
        assertTrue(html(document, Map.of("entry", "*bold* [[[ref]]] https://example.org")).contains("*bold* [<a id=\"ref\"></a>]"));
        final var fields = html(document, Map.of("entry", "link:target[*label*] footnote:[*note* (C)]"));
        assertTrue(fields.contains("href=\"target\">*label*</a>"), fields);
        assertTrue(fields.contains(". *note* &copy;"), fields);
        assertFalse(fields.contains("<strong>"), fields);
        final var fieldsMarkdown = markdown(document, Map.of("entry", "link:target[*label*] footnote:[*note* (C)]"));
        assertTrue(fieldsMarkdown.contains("[\\*label\\*](target)"), fieldsMarkdown);
        assertTrue(fieldsMarkdown.contains("[^1]: \\*note\\*"), fieldsMarkdown);
        assertEquals("<strong>physical</strong>", inline(parser.parse("*physical*", CONTEXT)));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void suppliedGlobalsAndDocumentOverridesKeepTheSameDefaultContract(final Parser.SyntaxProfile profile) {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile).setGlobalAttributes(Map.of("entry", "*global*")));
        assertEquals("*global*", inline(parser.parse("{entry}", CONTEXT)));
        assertEquals("*local*", inline(parser.parse(":entry: *local*\n\n{entry}", CONTEXT)));
        assertEquals("*global*", inline(parser.parse("{entry}", CONTEXT)));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void renderingDoesNotReplayPhysicalIncludeResolutionOrSourceNotifications(final Parser.SyntaxProfile profile) {
        final var callbacks = new ArrayList<String>();
        final var calls = new ArrayList<String>();
        final var document = parser(profile).parse("include::part.adoc[]", new Parser.ParserContext((name, charset) -> {
            calls.add(name);
            return Optional.of(List.of(":entry: *[[[ref]]]*", "", "{entry} text"));
        }, (element, span) -> callbacks.add(element.type() + " " + span)));
        final var snapshot = List.copyOf(callbacks);
        final var expected = "*[<a id=\"ref\"></a>]* text";
        assertEquals(expected, inline(document));
        assertEquals(expected, inline(document));
        markdown(document);
        assertEquals(List.of("part.adoc"), calls);
        assertEquals(snapshot, callbacks);
        assertFalse(callbacks.isEmpty());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void headerEagerValuesDeferredTitlesSelectedFieldsAndPassesKeepTheirOwnBoundaries(final Parser.SyntaxProfile profile) {
        assertEquals("*bold*", inline(parser(profile).parse(":entry: *bold*\n:generated: {entry}\n\n{generated}", CONTEXT)));
        final var deferred = parser(profile).parse(":entry: *bold*\n\n.{entry}\nbody", CONTEXT);
        assertTrue(html(deferred, Map.of()).contains("class=\"title\">*bold*</div>"));
        assertTrue(markdown(deferred).contains("\\*bold\\*"));
        final var selected = parser(profile).parse(":entry: *bold*\n\n[title={entry}]\nbody", CONTEXT);
        assertTrue(html(selected, Map.of()).contains("class=\"title\"><strong>bold</strong></div>"));
        assertTrue(markdown(selected).contains("**bold**"));
        final var link = parser(profile).parse(":entry: *bold*\n\nBefore link:target[{entry}] after", CONTEXT);
        assertEquals("Before <a href=\"target\">*bold*</a> after", inline(link));
        assertTrue(markdown(link).contains("[\\*bold\\*](target)"));
        final var note = parser(profile).parse(":entry: *bold*\n\nfootnote:[{entry}]", CONTEXT);
        assertTrue(html(note, Map.of()).contains(". *bold*"));
        assertTrue(markdown(note).contains("[^1]: \\*bold\\*"));
        for (final var subs : List.of("a", "q,a")) {
            assertEquals("Before *bold* after", inline(parser(profile).parse(":entry: *bold*\n\nBefore pass:" + subs + "[{entry}] after", CONTEXT)), subs);
        }
        assertEquals("Before <strong>bold</strong> after", inline(parser(profile).parse(":entry: *bold*\n\nBefore pass:a,q[{entry}] after", CONTEXT)));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void disabledMacrosRemainDisabledAndBroadGenericMacrosRetainTheirApprovedPolicy(final Parser.SyntaxProfile profile) {
        final var disabled = parser(profile).parse(":entry: *[[[ref]]]* footnote:[note] https://example.org\n\n[subs=\"-macros\"]\n{entry}", CONTEXT);
        assertEquals("*[[[ref]]]* footnote:[note] https://example.org", inline(disabled));
        assertFalse(html(disabled, Map.of()).contains("_footnoteref_"));
        assertFalse(html(disabled, Map.of()).contains("id=\"ref\""));
        final var generic = parser(profile).parse(":entry: widget:target[label]\n\n{entry}", CONTEXT);
        final var element = generic.body().children().get(0);
        if (profile == Parser.SyntaxProfile.BROAD) {
            assertInstanceOf(Macro.class, element);
        } else {
            assertEquals(new Text(List.of(), "widget:target[label]", Map.of()), element);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void concurrentReuseKeepsDeferredMacroSelectionAndTemporalImageEnvironment(final Parser.SyntaxProfile profile) throws Exception {
        final var parser = parser(profile);
        final var pool = Executors.newFixedThreadPool(4);
        try {
            final var jobs = new ArrayList<Callable<String>>();
            for (int i = 0; i < 24; i++) {
                final int id = i;
                jobs.add(() -> {
                    final boolean selected = id % 2 == 0;
                    final var document = parser.parse("= Example\n:imagesdir: dir-" + id + "\n\n" +
                            (selected ? "[subs=\"-macros\"]\n" : "") + "{late}", CONTEXT);
                    parser.parse(":imagesdir: unrelated\n\nignored", CONTEXT);
                    final var output = html(document, Map.of("late", "image:pic.png[alt] link:target[label] *bold*"));
                    assertTrue(output.contains("*bold*"), output);
                    assertFalse(output.contains("<strong>bold</strong>"), output);
                    if (selected) {
                        assertTrue(output.contains("image:pic.png[alt] link:target[label]"), output);
                        assertFalse(output.contains("<img"), output);
                    } else {
                        assertTrue(output.contains("src=\"dir-" + id + "/pic.png\""), output);
                        assertTrue(output.contains("href=\"target\">label</a>"), output);
                        assertFalse(output.contains("unrelated/pic.png"), output);
                    }
                    return "scope-" + id;
                });
            }
            final var results = pool.invokeAll(jobs);
            for (int i = 0; i < results.size(); i++) {
                assertEquals("scope-" + i, results.get(i).get());
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private Parser parser(final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile));
    }

    private List<Text> texts(final List<Element> elements) {
        final var result = new ArrayList<Text>();
        for (final var element : elements) {
            if (element instanceof Text text) {
                result.add(text);
            } else if (element instanceof Paragraph paragraph) {
                result.addAll(texts(paragraph.children()));
            }
        }
        return result;
    }

    private void assertNoStyle(final List<Element> elements) {
        for (final var element : elements) {
            if (element instanceof Text text) {
                assertTrue(text.style().isEmpty(), text.toString());
                assertFalse(text.options().containsKey("role"));
            } else if (element instanceof Paragraph paragraph) {
                for (final var style : Text.Style.values()) {
                    assertFalse(paragraph.options().containsKey(style.name()), paragraph.toString());
                }
                assertFalse(paragraph.options().containsKey("role"));
                assertNoStyle(paragraph.children());
            }
        }
    }

    private String inline(final Document document) {
        final var value = html(document, Map.of());
        final int start = value.indexOf("<p>") + 3;
        return value.substring(start, value.indexOf("</p>", start));
    }

    private String html(final Document document, final Map<String, String> attributes) {
        final var configuration = new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(attributes);
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration);
        renderer.visit(document);
        return renderer.result();
    }

    private String markdown(final Document document) {
        return markdown(document, Map.of());
    }

    private String markdown(final Document document, final Map<String, String> attributes) {
        final var renderer = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration().setAttributes(attributes));
        renderer.visit(document);
        return renderer.result();
    }
}

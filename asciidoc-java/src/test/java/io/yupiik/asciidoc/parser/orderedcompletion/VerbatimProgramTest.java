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
package io.yupiik.asciidoc.parser.orderedcompletion;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.CallOut;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import java.util.IdentityHashMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VerbatimProgramTest {
    private final InlineLeafParser leafParser = new InlineLeafParser();
    private static final String NEXT = " <div class=\"paragraph\">\n <p>next 2</p>\n </div>\n";

    private Document document(final String source, final String subs, final boolean listing) {
        final var parsed = new Parser().parse("next {counter:seq}", new Parser.ParserContext(null));
        final var entries = Map.of("subs", subs);
        final var retained = NormalSubstitutionProgram.retainVerbatim(source, entries,
                Map.of("attribute-missing", "drop-line", "value", "*bold*"), Map.of(), new TextScanner(), leafParser);
        assertEquals(entries, retained);
        assertEquals(entries.hashCode(), retained.hashCode());
        assertNotNull(NormalSubstitutionProgram.from(retained));
        final Element leaf = listing ? new Code(source, retained, false, List.of()) : new Listing(source, retained);
        return new Document(parsed.header(), new Body(List.of(leaf, parsed.body().children().get(0))));
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }

    private String block(final boolean listing, final String value) {
        return " <div class=\"" + (listing ? "listing" : "literal") + "block\">\n <div class=\"content\">\n <pre>" + value + "</pre>\n </div>\n </div>\n";
    }

    @Test
    void explicitAttributesEffectsRunBeforeDropForBothLeafModels() {
        for (final boolean listing : List.of(true, false)) {
            for (final var subs : List.of("attributes", "quotes,attributes", "attributes,quotes", "attributes+", "+attributes")) {
                final var document = document("{missing} {counter:seq}", subs, listing);
                assertEquals(block(listing, "") + NEXT, html(document), subs);
                assertEquals("```\n\n```\n\nnext 2\n", markdown(document), subs);
                assertEquals(block(listing, "") + NEXT, html(document), subs);
            }
        }
    }

    @Test
    void replacementVersusPrependAppendIsOrderedInsidePre() {
        final var selections = List.of("attributes", "quotes,attributes", "attributes,quotes", "attributes+", "+attributes");
        final var values = List.of("*bold* 1", "*bold* 1", "<strong>bold</strong> 1", "*bold* 1", "*bold* 1");
        for (final boolean listing : List.of(true, false)) {
            for (int i = 0; i < selections.size(); i++) {
                final var document = document("{value} {counter:seq}", selections.get(i), listing);
                assertEquals(block(listing, values.get(i)) + NEXT, html(document), selections.get(i));
            }
        }
    }

    @Test
    void extractionRequiresMacrosAndRemovedSlotDoesNotExecute() {
        for (final boolean listing : List.of(true, false)) {
            assertEquals(block(listing, "") + NEXT, html(document("+{missing}+ {counter:seq}", "+attributes", listing)));
            assertEquals(block(listing, "") + NEXT,
                    html(document("{missing} pass:a[{counter:seq}] {counter:seq}", "normal", listing)));
            assertEquals(block(listing, "2 then 1") + NEXT.replace("next 2", "next 3"),
                    html(document("pass:a[{counter:seq}] then {counter:seq}", "normal", listing)));
        }
    }

    @Test
    void nonInlineAndUnknownSelectionsRetainConsumerFallback() {
        final var entries = Map.of("subs", "attributes,mystery");
        assertSame(entries, NormalSubstitutionProgram.retainVerbatim("{counter:seq}", entries, Map.of(), Map.of(),
                new TextScanner(), leafParser));
        assertNull(NormalSubstitutionProgram.from(entries));
    }

    @Test
    void blockOwnedCalloutReferencesAreNotSilentlyDiscarded() {
        final var parsed = document("x {counter:seq}", "+attributes", true);
        final var code = (Code) parsed.body().children().get(0);
        final var reference = new CallOut(1, new Text(List.of(), "note", Map.of()));
        final var document = new Document(parsed.header(), new Body(List.of(
                new Code(code.value(), code.options(), false, List.of(List.of(reference))), parsed.body().children().get(1))));
        final var output = html(document);
        // Callout ownership must not disable the explicitly retained attributes stage.
        assertTrue(output.contains("<pre>x 1 <b class=\"conum\">(1)</b></pre>"), output);
        assertTrue(output.contains("class=\"conum\""), output);
        assertTrue(output.contains("note"), output);
        assertTrue(output.endsWith(NEXT), output);
        assertEquals("```\nx 1 <1>\n```\n\n1. note\n\nnext 2\n", markdown(document));
    }

    @Test
    void parsedDelimitedModelsRetainTheSameOrderedInvocation() {
        final var selections = List.of("attributes", "quotes,attributes", "attributes,quotes", "attributes+", "+attributes", "-macros,+macros");
        final var values = List.of("*bold* 1 &lt; <x>", "*bold* 1 &lt; <x>", "<strong>bold</strong> 1 &lt; <x>",
                "*bold* 1 &amp;lt; &lt;x&gt;", "*bold* 1 &amp;lt; &lt;x&gt;", "{value} {counter:seq} &amp;lt; &lt;x&gt;");
        for (final boolean listing : List.of(true, false)) {
            final var delimiter = listing ? "----" : "....";
            for (int i = 0; i < selections.size(); i++) {
                final var source = "[subs=\"" + selections.get(i) + "\"]\n" + delimiter + "\n{value} {counter:seq} &lt; <x>\n" + delimiter + "\n\nnext {counter:seq}";
                final var document = new Parser(Map.of("value", "*bold*", "attribute-missing", "drop-line"))
                        .parse(source, new Parser.ParserContext(null));
                assertEquals(block(listing, values.get(i)) + (i == 5 ? NEXT.replace("next 2", "next 1") : NEXT), html(document), source);
                // Fences retain raw characters and authored entities, not HTML backend encoding.
                final var markdownValue = i == 5 ? "{value} {counter:seq} &lt; <x>" :
                        (i == 2 ? "**bold**" : "*bold*") + " 1 &lt; <x>";
                assertEquals("```\n" + markdownValue + "\n```\n\nnext " + (i == 5 ? "1" : "2") + '\n', markdown(document), source);
                assertEquals(html(document), html(document));
            }
        }
    }

    @Test
    void styledAndIndentedLiteralProjectionsKeepEmptyWrappersAndEffects() {
        for (final var source : List.of("[literal,subs=attributes]\ntext {missing} {counter:seq}",
                "[listing,subs=attributes]\ntext {missing} {counter:seq}", "[subs=attributes]\n  text {missing} {counter:seq}")) {
            final var document = new Parser(Map.of("attribute-missing", "drop-line"))
                    .parse(source + "\n\nnext {counter:seq}", new Parser.ParserContext(null));
            assertEquals(block(source.startsWith("[listing"), "") + NEXT, html(document), source);
            assertEquals("```\n\n```\n\nnext 2\n", markdown(document), source);
        }
    }

    @Test
    void parsedLeafIdentitiesAndSourceCallbacksStayImmutableAcrossSessions() {
        for (final var delimiter : List.of("----", "....")) {
            final var parser = new Parser(Map.of("attribute-missing", "drop-line"));
            final var source = "[subs=attributes]\n" + delimiter + "\n{missing} {counter:seq}\n" + delimiter + "\n\nnext {counter:seq}";
            final var spans = new IdentityHashMap<Element, SourceSpan>();
            final var document = parser.parse(source, new Parser.ParserContext(null, spans::put));
            final var leaf = document.body().children().get(0);
            final var span = spans.get(leaf);
            assertNotNull(span);
            assertTrue(span.source().contains("{missing} {counter:seq}"), span.source());
            final var snapshot = new IdentityHashMap<>(spans);
            parser.parse("other {counter:seq}", new Parser.ParserContext(null));
            final var expected = block("----".equals(delimiter), "") + NEXT;
            assertEquals(expected, html(document));
            assertEquals(expected, html(document));
            assertEquals("```\n\n```\n\nnext 2\n", markdown(document));
            assertSame(leaf, document.body().children().get(0));
            assertSame(span, spans.get(leaf));
            assertEquals(snapshot, spans);
        }
    }
}

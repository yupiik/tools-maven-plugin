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

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.IdentityHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrderedCompletionTest {
    private Document parse(final String source) {
        return new Parser(Map.of("attribute-missing", "drop-line")).parse(source, new Parser.ParserContext(null));
    }

    private String html(final String source) {
        return html(parse(source));
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private String markdown(final String source) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(parse(source));
        return renderer.result();
    }

    private String p(final String value) {
        return " <div class=\"paragraph\">\n <p>" + value + "</p>\n </div>\n";
    }

    @Test
    void sixWrappedHardbreakInputs() {
        final var inputs = new String[]{"*first +\nsecond*", "_first +\nsecond_", "[%hardbreaks]\n*first\nsecond*",
                "`first +\nsecond`", "+first +\nsecond+", "pass:[first +\nsecond]"};
        final var contents = new String[]{"<strong>first<br>\nsecond</strong>", "<em>first<br>\nsecond</em>",
                "<strong>first<br>\nsecond</strong>", "<code>first<br>\nsecond</code>", "first +\nsecond", "first +\nsecond"};
        final var markdown = new String[]{"**first\\\nsecond**\n", "*first\\\nsecond*\n", "**first\\\nsecond**\n",
                "`first\\\nsecond`\n", "first +\nsecond\n", "first +\nsecond\n"};
        for (int i = 0; i < inputs.length; i++) {
            assertEquals(p(contents[i]), html(inputs[i]), inputs[i]);
            assertEquals(1, parse(inputs[i]).body().children().size(), inputs[i]);
            assertEquals(markdown[i], markdown(inputs[i]), inputs[i]);
        }
        assertEquals("**first\\\nsecond**\n", markdown(inputs[0]));
        assertEquals("*first\\\nsecond*\n", markdown(inputs[1]));
    }

    @Test
    void orderedReplacementPrependAppendAndRemoval() {
        final var source = ":value: *bold*\n\n";
        assertEquals(p("<strong>bold</strong>"), html(source + "[subs=\"attributes,quotes\"]\n{value}"));
        assertEquals(p("*bold*"), html(source + "[subs=\"quotes,attributes\"]\n{value}"));
        assertEquals(p("<strong>bold</strong>"), html(source + "[subs=\"attributes+\"]\n{value}"));
        assertEquals(p("*bold*"), html(source + "[subs=\"+attributes\"]\n{value}"));
        assertEquals(p("*bold*"), html(source + "[subs=attributes]\n{value}"));
        assertEquals(p("<a href=\"https://example.org\">label</a>"), html("[subs=\"-macros,+macros\"]\nlink:https://example.org[label]"));
    }

    @Test
    void crossQuoteMacroUsesTypedEdges() {
        assertEquals(p("<strong><a href=\"https://example.org\">label</strong> more</a> 1") + p("next 2"),
                html("*link:https://example.org[label* more] {counter:seq}\n\nnext {counter:seq}"));
        assertEquals("**[label** more](https://example.org) 1\n\nnext 2\n",
                markdown("*link:https://example.org[label* more] {counter:seq}\n\nnext {counter:seq}"));
    }

    @Test
    void generatedMacroDelimitersAndOriginalPassExtractionFollowSelectedFamilies() {
        final var value = ":value: link:https://example.org[label]\n\n";
        assertEquals(p("<a href=\"https://example.org\">label</a>"), html(value + "[subs=\"attributes,macros\"]\n{value}"));
        assertEquals(p("link:https://example.org[label]"), html(value + "[subs=\"macros,attributes\"]\n{value}"));
        assertEquals(p("+NAME+"), html(":name: NAME\n\n[subs=attributes]\n+{name}+"));
        assertEquals(p("{name}"), html(":name: NAME\n\n[subs=\"attributes,macros\"]\n+{name}+"));
        assertEquals(p("+NAME+ 1") + p("next 2"),
                html(":name: NAME\n\n\\+{name}+ {counter:seq}\n\nnext {counter:seq}"));
        assertEquals(p("{name} &lt; &"), html("[subs=none]\n{name} &lt; &"));
        assertEquals(p("{name} &amp;lt; &amp;"), html("[subs=specialcharacters]\n{name} &lt; &"));
        assertEquals(p("&lt; &unknown; &#65; &#x41;"),
                html("[subs=replacements]\n&amp;lt; &amp;unknown; &amp;#65; &amp;#x41;"));
        assertEquals(p("&lt; &unknown; &#65; &#x41; 1"), html("&lt; &unknown; &#65; &#x41; {counter:n}"));
        assertEquals(p("pass:a[{counter:n}]") + p("next 1"), html(new Parser(Map.of("value", "pass:a[{counter:n}]"))
                .parse("[subs=\"attributes,macros\"]\n{value}\n\nnext {counter:n}", new Parser.ParserContext(null))));
        for (final var selection : new String[]{"attributes", "attributes+", "+attributes", "quotes,attributes", "attributes,quotes"}) {
            final var document = new Parser(Map.of("value", "<x> &lt; {name}"))
                    .parse("[subs=\"" + selection + "\"]\n{value}", new Parser.ParserContext(null));
            assertEquals(p(("attributes+".equals(selection) ? "&lt;x&gt;" : "<x>") + " &lt; {name}"), html(document), selection);
        }
    }

    @Test
    void postMacroAttributesResolveFieldsInSameStage() {
        assertEquals(p("<a href=\"https://example.org/1\">label</a>") + p("next 2"),
                html("[subs=\"macros,attributes\"]\nlink:https://example.org/{counter:seq}[label]\n\nnext {counter:seq}"));
        assertEquals("[label](https://example.org/1)\n\nnext 2\n",
                markdown("[subs=\"macros,attributes\"]\nlink:https://example.org/{counter:seq}[label]\n\nnext {counter:seq}"));
    }

    @Test
    void codeOnlyParagraphHasInvocationAndEffectsBeforeDrop() {
        final var source = "`before {missing}\nafter`\n\nnext {counter:seq}";
        final var document = parse(source);
        final var first = document.body().children().get(0);
        assertNotNull(NormalSubstitutionProgram.from(first instanceof Paragraph paragraph ? paragraph.options() :
                ((Code) first).options()));
        assertEquals(p("after</code>") + p("next 1"), html(document));
        assertEquals(html(document), html(document));
        assertEquals("after`\n\nnext 1\n", markdown(source));
    }

    @Test
    void physicalSpansAndOriginalIdentitiesSurviveOtherParserAndRendererSessions() {
        final var parser = new Parser(Map.of("attribute-missing", "drop-line"));
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var source = "*first +\nsecond*\n\nnext {counter:seq}";
        final var document = parser.parse(source, new Parser.ParserContext(null, spans::put));
        final var first = document.body().children().get(0);
        final var span = spans.get(first);
        assertNotNull(span);
        assertEquals("*first +\nsecond*", span.source());
        final var snapshot = new IdentityHashMap<>(spans);
        final var expected = p("<strong>first<br>\nsecond</strong>") + p("next 1");
        parser.parse("other {counter:seq}", new Parser.ParserContext(null));
        assertEquals(expected, html(document));
        assertEquals(expected, html(document));
        assertSame(first, document.body().children().get(0));
        assertSame(span, spans.get(first));
        assertEquals(snapshot, spans);
    }

    @Test
    void onceOnlyVirtualEffectsAndRemovedPassNonEffects() {
        for (final boolean cancelled : new boolean[]{true, false}) {
            final var attributes = new AtomicInteger();
            final var passes = new AtomicInteger();
            final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                    .setAttributes(Map.of("noheader", "true"))) {
                @Override
                public void visitAttribute(final Attribute value) {
                    attributes.incrementAndGet();
                    super.visitAttribute(value);
                }

                @Override
                public void visitMacro(final Macro value) {
                    if ("pass".equals(value.name()) && value.options().containsKey("pass-subs")) {
                        passes.incrementAndGet();
                    }
                    super.visitMacro(value);
                }
            };
            renderer.visit(parse((cancelled ? "{missing} " : "") + "pass:a[{counter:seq}] then {counter:seq}\n\nnext {counter:seq}"));
            assertEquals(cancelled ? p("") + p("next 2") : p("2 then 1") + p("next 3"), renderer.result());
            renderer.result();
            assertEquals(cancelled ? 2 : 3, attributes.get());
            assertEquals(cancelled ? 0 : 1, passes.get());
        }
    }
}

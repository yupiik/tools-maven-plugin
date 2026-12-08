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
package io.yupiik.asciidoc.renderer.markdownkeptcode;

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Native Markdown code contracts; Ruby HTML is not a Markdown serialization oracle. */
class MarkdownKeptCodeTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void defaultCodeKeepsRawCharactersAndAuthoredEntities(final Parser.SyntaxProfile profile) {
        final var examples = Map.of(
                "Message<T> \\-> &lt; &gt; &amp; &#60; &#x3e; &amp;lt; &unknown;",
                "Message<T> -> &lt; &gt; &amp; &#60; &#x3e; &amp;lt; &unknown;",
                "\\<<missing>>", "<<missing>>",
                "<b>raw</b>", "<b>raw</b>",
                "link:https://example.org[Message<T> &lt;]", "[Message<T> &lt;](https://example.org)");
        assertAll(examples.entrySet().stream().map(example -> () -> {
            for (final var delimiter : List.of("`", "``")) {
                check(profile, "Value " + delimiter + example.getKey() + delimiter + " end.",
                        "Value `" + example.getValue() + "` end.\n", Map.of());
            }
        }));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void attributeInjectedEntitiesAreNotMistakenForGeneratedEscaping(final Parser.SyntaxProfile profile) {
        final var attributes = Map.of("value", "<attr> &lt; &amp; &#60; &amp;lt;");
        check(profile, "Value `{value}` end.", "Value `<attr> &lt; &amp; &#60; &amp;lt;` end.\n", attributes);
        check(profile, "Value `link:https://example.org[{value}]` end.",
                "Value `[<attr> &lt; &amp; &#60; &amp;lt;](https://example.org)` end.\n", attributes);
        check(profile, "Value `&{name}; &{tail}` end.", "Value `&lt; &gt;` end.\n",
                Map.of("name", "lt", "tail", "gt;"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void selectedPassStagesRemainDistinctFromDefaultCode(final Parser.SyntaxProfile profile) {
        final var examples = Map.of(
                "+<b>&lt;</b>+", "&lt;b&gt;&amp;lt;&lt;/b&gt;",
                "pass:specialcharacters[<b>&lt;</b>]", "&lt;b&gt;&amp;lt;&lt;/b&gt;",
                "+++<b>&lt;</b>+++", "<b>&lt;</b>",
                "pass:[<b>&lt;</b>]", "<b>&lt;</b>",
                "pass:specialcharacters,replacements[<b>&lt;</b>]", "&lt;b&gt;&lt;&lt;/b&gt;",
                "pass:replacements,specialcharacters[<b>&lt;</b>]", "&lt;b&gt;&amp;lt;&lt;/b&gt;",
                "pass:specialcharacters,replacements[Message<T> -> &lt;]", "Message&lt;T&gt; \u2192 &lt;");
        assertAll(examples.entrySet().stream().map(example -> () -> {
            for (final var delimiter : List.of("`", "``")) {
                check(profile, "Value " + delimiter + example.getKey() + delimiter + " end.",
                        "Value `" + example.getValue() + "` end.\n", Map.of());
            }
        }));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void explicitlyOrderedBlockStagesStillHonorTheirSelection(final Parser.SyntaxProfile profile) {
        assertEquals("Value `Message&lt;T&gt; &amp;lt;` end.\n",
                markdown(parse(profile, "[subs=\"specialcharacters,quotes\"]\nValue `Message<T> &lt;` end.", false, Map.of(), new ArrayList<>())));
        assertEquals("Value `Message&lt;T&gt; &amp;lt;` end.\n",
                markdown(parse(profile, "[subs=\"quotes,specialcharacters\"]\nValue `Message<T> &lt;` end.", false, Map.of(), new ArrayList<>())));
        assertEquals("Value `Message<T> &lt;` end.\n",
                markdown(parse(profile, "[subs=quotes]\nValue `Message<T> &lt;` end.", false, Map.of(), new ArrayList<>())));
        assertEquals("Value `Message&lt;T&gt; &lt;` end.\n",
                markdown(parse(profile, "[subs=\"specialcharacters,quotes,replacements\"]\nValue `Message<T> &lt;` end.", false, Map.of(), new ArrayList<>())));
        assertEquals("Value `Message&lt;T&gt; &amp;lt;` end.\n",
                markdown(parse(profile, "[subs=\"replacements,specialcharacters,quotes\"]\nValue `Message<T> &lt;` end.", false, Map.of(), new ArrayList<>())));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void passRestorationAndCounterCallbacksRunOnceAndRestoreCodeScope(final Parser.SyntaxProfile profile) {
        final var source = "Value `Message<T> pass:a[{counter:seq}]` {counter:seq} end.\n\n<x> &lt;";
        final var calls = new ArrayList<String>();
        final var renderer = new GithubFlavoredMarkdownRenderer() {
            @Override
            public void visitAttribute(final Attribute attribute) {
                calls.add(attribute.attribute());
                super.visitAttribute(attribute);
            }

            @Override
            public void visitMacro(final Macro macro) {
                calls.add(macro.name());
                super.visitMacro(macro);
            }
        };
        renderer.visit(parse(profile, source, true, Map.of(), new ArrayList<>()));
        assertEquals("Value `Message<T> 2` 1 end.\n\n&lt;x&gt; &amp;lt;\n", renderer.result());
        assertEquals(List.of("counter:seq", "pass", "counter:seq"), calls);
        assertEquals(renderer.result(), renderer.result());
        assertEquals(3, calls.size());
    }

    @Test
    void manualCodeIsNotEscapedOrDecoded() {
        final var value = "Message<T> -> &lt; &amp; &#60; &amp;lt;";
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visitCode(new Code(value, Map.of(), true, List.of()));
        assertEquals("`" + value + "`\n", renderer.result());
    }

    private void check(final Parser.SyntaxProfile profile, final String source, final String expected,
                       final Map<String, String> attributes) {
        for (final var suffix : List.of("", "{counter2:keptcode}")) {
            final var physical = source + suffix;
            final var plainSpans = new ArrayList<SourceSpan>();
            final var declinedSpans = new ArrayList<SourceSpan>();
            final var plain = parse(profile, physical, false, attributes, plainSpans);
            final var declined = parse(profile, physical, true, attributes, declinedSpans);
            assertEquals(expected, markdown(plain), physical);
            assertEquals(expected, markdown(declined), physical);
            assertEquals(plainSpans, declinedSpans, physical);
            assertEquals(List.of(new SourceSpan(Path.of("kept-code.adoc"), 1, 1, physical)), plainSpans);
        }
    }

    private Document parse(final Parser.SyntaxProfile profile, final String source, final boolean decline,
                           final Map<String, String> attributes, final List<SourceSpan> spans) {
        final var calls = new int[1];
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile).setGlobalAttributes(attributes);
        if (decline) {
            configuration.registerInlineParser("kept-quotes", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS,
                    () -> input -> { calls[0]++; return ParseAttempt.decline(); });
            configuration.registerInlineParser("kept-macros", InlineStage.MACROS, Precedence.AFTER_BUILTINS,
                    () -> input -> { calls[0]++; return ParseAttempt.decline(); });
        }
        final var document = new Parser(configuration).parse(Path.of("kept-code.adoc"), source.lines().toList(),
                new Parser.ParserContext(null, (element, span) -> spans.add(span)));
        if (decline) {
            assertTrue(calls[0] > 0);
        }
        return document;
    }

    private String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }
}

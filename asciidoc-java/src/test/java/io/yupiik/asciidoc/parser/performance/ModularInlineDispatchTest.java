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
package io.yupiik.asciidoc.parser.performance;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ModularInlineDispatchTest {
    private static final List<String> TOKENS = List.of(
            "*bold* __italic__ ~sub~ ^sup^ #mark#", "`code link:https://example.org[label]`",
            "((visible)) (((hidden)))", "[[id,reference]] target <<id,label>>",
            "[[[book,Book]]] text", "link:https://example.org[image:pic.png[alt]]",
            "image:pic.png[alt,role=picture] icon:heart[]", "footnote:[*bold* link:https://example.org[site]]",
            "\"`smart`\" '`single`'", "\\*literal* \\{name} \\+pass+",
            "+*opaque*+ pass:[<i>raw</i>]", "[label](https://example.org) ![alt](pic.png) $math$",
            "unknown:target[a,b=c]", "*unclosed [ stray ` # ~ ^ < {name}");

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void decliningBothStagesAndPrecedencesKeepOutputCallbacksAndCounters(final Parser.SyntaxProfile profile) {
        final var calls = new AtomicInteger();
        final var ordinary = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile);
        for (final var stage : InlineStage.values()) {
            for (final var precedence : Precedence.values()) {
                configuration.registerInlineParser(stage.name() + precedence.name(), stage, precedence,
                        () -> input -> {
                            calls.incrementAndGet();
                            return ParseAttempt.decline();
                        });
            }
        }
        final var declining = new Parser(configuration);
        for (final var token : TOKENS) {
            final var source = ":name: VALUE\n\nlead " + token + " {counter:seq} tail\n\nnext {counter:seq}";
            final var ordinaryTrace = new ArrayList<String>();
            final var decliningTrace = new ArrayList<String>();
            final var expected = parse(ordinary, source, ordinaryTrace);
            final var actual = parse(declining, source, decliningTrace);
            assertEquals(html(expected), html(actual), token);
            assertEquals(markdown(expected), markdown(actual), token);
            assertEquals(ordinaryTrace, decliningTrace, token);
            // Reusing a parser must not reuse a cursor or counter from the preceding invocation.
            assertEquals(html(actual), html(parse(declining, source, new ArrayList<>())), token);
        }
        assertTrue(calls.get() > 0);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void tokenRolesKeepTheirNativeOutputAndInverseCases(final Parser.SyntaxProfile profile) {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        final var formatted = html(parser.parse("lead *bold* _italic_ `code` #mark# ~sub~ ^sup^ tail",
                new Parser.ParserContext(null)));
        for (final var expected : List.of("<strong>bold</strong>", "<em>italic</em>", "<code>code</code>",
                "<mark>mark</mark>", "<sub>sub</sub>", "<sup>sup</sup>")) {
            assertTrue(formatted.contains(expected), formatted);
        }
        final var raw = "`raw * bytes`";
        final var keptCode = markdown(parser.parse(raw, new Parser.ParserContext(null)));
        assertTrue(keptCode.contains(raw), keptCode);
        final var selected = html(parser.parse("[subs=macros]\n*bold* link:https://example.org[label]",
                new Parser.ParserContext(null)));
        assertTrue(selected.contains("*bold*"), selected);
        assertFalse(selected.contains("<strong>"), selected);
        assertTrue(selected.contains("href=\"https://example.org\""), selected);
        final var quoted = html(parser.parse("[subs=quotes]\n*bold* link:https://example.org[label]",
                new Parser.ParserContext(null)));
        assertTrue(quoted.contains("<strong>bold</strong>"), quoted);
        assertFalse(quoted.contains("href="), quoted);
        assertNotEquals(selected, quoted);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void nativeTokenConsumptionStillAllowsBeforeOverridesAndAfterFallback(final Parser.SyntaxProfile profile) {
        for (final var precedence : Precedence.values()) {
            final var calls = new AtomicInteger();
            final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile)
                    .registerInlineParser("quote", InlineStage.QUOTES, precedence, () -> input -> {
                        calls.incrementAndGet();
                        return input.text().startsWith("*bold*") ?
                                ParseAttempt.match(6, commit -> List.of(new Text(List.of(), "OVERRIDE", Map.of()))) :
                                input.text().startsWith("@@") ?
                                        ParseAttempt.match(2, commit -> List.of(new Text(List.of(), "FALLBACK", Map.of()))) :
                                        ParseAttempt.decline();
                    }));
            final var output = html(parser.parse("lead *bold* @@ end", new Parser.ParserContext(null)));
            assertTrue(output.contains("FALLBACK"), output);
            assertEquals(precedence == Precedence.BEFORE_BUILTINS, output.contains("OVERRIDE"), output);
            assertEquals(precedence == Precedence.AFTER_BUILTINS, output.contains("<strong>bold</strong>"), output);
            assertTrue(calls.get() > 0);
        }
    }

    private static Document parse(final Parser parser, final String source, final List<String> trace) {
        final var identities = new IdentityHashMap<Element, SourceSpan>();
        final var document = parser.parse(source, new Parser.ParserContext(null, (element, span) -> {
            assertNull(identities.put(element, span), "callback identities must not be published twice");
            trace.add(element.type() + ":" + span);
        }));
        for (final var retained : document.body().children()) {
            assertTrue(identities.containsKey(retained), "callback must report the retained body identity");
        }
        return document;
    }

    private static String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visit(document);
        return renderer.result();
    }

    private static String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }
}

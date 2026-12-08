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
package io.yupiik.asciidoc.parser.gallopdollars;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static java.util.stream.Collectors.joining;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class GallopDollarParsingTest {
    private static final Parser.ParserContext CONTEXT = new Parser.ParserContext(null);
    // Gallop getting-started.adoc, published source lines 39 and 48 (G-D1-A/B).
    private static final List<String> COMMANDS = List.of(
            "$ gallop start $$ 8 60 true &",
            "$ gallop exec $$ /opt/bin/myexec run \"my task\"");

    @Test
    void nativePromptAndPidRemainLiteralInParagraphsAndListContinuations() {
        final var parser = parser(Parser.SyntaxProfile.ASCIIDOCTOR);
        for (final var command : COMMANDS) {
            final var example = "ex: " + command;
            for (final var source : List.of(example, "* command: the command\n" + example)) {
                final var document = parser.parse(source, CONTEXT);
                assertFalse(leaves(document).anyMatch(Macro.class::isInstance), source);
                final var text = leaves(document).map(element -> {
                    assertTrue(element instanceof Text, element.toString());
                    return ((Text) element).value();
                }).collect(joining());
                assertTrue(text.contains(example), text);
                final var html = render(document);
                assertTrue(html.contains(escape(example)), html);
                assertFalse(html.contains("\\$"), html);
                assertFalse(html.contains("MathJax"), html);
                if (source.equals(example)) {
                    assertTrue(html.contains("<p>" + escape(example) + "</p>"), html);
                }
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void backtickedPidExamplesFollowProfilePassPrecedence(final Parser.SyntaxProfile profile) {
        final var document = parser(profile).parse("Use `$$` as the script pid, ex `$$_pool1`.", CONTEXT);
        final var html = render(document);
        if (profile == Parser.SyntaxProfile.ASCIIDOCTOR) {
            assertTrue(html.contains("<code>` as the script pid, ex `_pool1</code>"), html);
            assertFalse(html.contains("$$"), html);
            return;
        }
        assertEquals(List.of("$$", "$$_pool1"), leaves(document).filter(Code.class::isInstance)
                .map(Code.class::cast).map(Code::value).toList());
        assertFalse(leaves(document).anyMatch(Macro.class::isInstance));
        assertTrue(html.contains("<code>$$</code>"), html);
        assertTrue(html.contains("<code>$$_pool1</code>"), html);
        assertFalse(html.contains("\\$"), html);
    }

    @Test
    void broadDollarMathStillAcceptsBothDelimiterWidthsAndSpacedPayloads() {
        final var parser = parser(Parser.SyntaxProfile.BROAD);
        for (final var source : List.of("$x+y$", "$ x + y $", "$$x+y$$", "$$ x + y $$")) {
            final var document = parser.parse(source, CONTEXT);
            assertEquals(List.of(new Macro("stem", source.startsWith("$$") ?
                            source.substring(2, source.length() - 2) : source.substring(1, source.length() - 1), Map.of(), true)),
                    leaves(document).toList(), source);
        }
    }

    @Test
    void nativeUnpairedAndSingleDollarsRemainLiteralWithoutRegistration() {
        final var parser = parser(Parser.SyntaxProfile.ASCIIDOCTOR);
        for (final var source : List.of("$x+y$", "$ x + y $", "$a$$", "$$pid $")) {
            assertEquals(List.of(new Text(List.of(), source, Map.of())),
                    leaves(parser.parse(source, CONTEXT)).toList());
        }
        assertTrue(render(parser.parse("$$x+y$$", CONTEXT)).contains("<p>x+y</p>"));
        assertTrue(render(parser.parse("$$ x + y $$", CONTEXT)).contains("<p> x + y </p>"));
    }

    @Test
    void broadRetainsMixedDelimiterAndReopeningContractIncludingDefaultConstructor() {
        final var expected = Map.of(
                "$a$$", List.of(new Macro("stem", "a", Map.of(), true), new Text(List.of(), "$", Map.of())),
                "$$pid $", List.of(new Text(List.of(), "$", Map.of()), new Macro("stem", "pid ", Map.of(), true)));
        for (final var parser : List.of(new Parser(), new Parser(Map.of()), new Parser(new Parser.Configuration()),
                parser(Parser.SyntaxProfile.BROAD))) {
            expected.forEach((source, elements) -> assertEquals(elements, leaves(parser.parse(source, CONTEXT)).toList(), source));
            for (final var command : COMMANDS) {
                final var closingDollar = command.indexOf("$$");
                for (final var source : List.of(command, "* command: the command\n" + command)) {
                    final var document = parser.parse(source, CONTEXT);
                    assertEquals(List.of(new Macro("stem", command.substring(1, closingDollar), Map.of(), true)),
                            leaves(document).filter(Macro.class::isInstance).toList(), source);
                    assertTrue(leaves(document).filter(Text.class::isInstance).map(Text.class::cast)
                            .map(Text::value).collect(joining()).contains(command.substring(closingDollar + 1)), source);
                }
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void explicitMathMacrosRemainAvailableWithStemOptIn(final Parser.SyntaxProfile profile) {
        for (final var name : List.of("stem", "asciimath", "latexmath")) {
            final var document = parser(profile).parse("= Math\n:stem: asciimath\n\n" + name + ":[x+y]", CONTEXT);
            assertEquals(List.of(new Macro(name, "x+y", Map.of(), true)), leaves(document).toList());
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void explicitDollarMathRegistrationStillRunsBeforeBuiltins(final Parser.SyntaxProfile profile) {
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile)
                .registerInlineParser("opt-in-dollar-math", InlineStage.MACROS, Precedence.BEFORE_BUILTINS,
                        () -> input -> input.text().startsWith("$x$") ?
                                ParseAttempt.match(3, ignored -> List.of(new Macro("stem", "registered-x", Map.of(), true))) :
                                ParseAttempt.decline());
        assertEquals(List.of(new Macro("stem", "registered-x", Map.of(), true)),
                leaves(new Parser(configuration).parse("$x$", CONTEXT)).toList());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void shellCommandHookOnlyOwnsNativeMatchesAfterBuiltins(final Parser.SyntaxProfile profile) {
        for (final var command : COMMANDS) {
            final var configuration = new Parser.Configuration().setSyntaxProfile(profile)
                    .registerInlineParser("shell-example", InlineStage.MACROS, Precedence.AFTER_BUILTINS,
                            () -> input -> input.text().startsWith(command) ?
                                    ParseAttempt.match(command.length(), ignored -> List.of(new Text(List.of(), "hook", Map.of()))) :
                                    ParseAttempt.decline());
            final var document = new Parser(configuration).parse(command, CONTEXT);
            if (profile == Parser.SyntaxProfile.ASCIIDOCTOR) {
                assertEquals(List.of(new Text(List.of(), "hook", Map.of())), leaves(document).toList());
            } else {
                assertEquals(List.of(new Macro("stem", command.substring(1, command.indexOf("$$")), Map.of(), true)),
                        leaves(document).filter(Macro.class::isInstance).toList());
                assertFalse(leaves(document).filter(Text.class::isInstance).map(Text.class::cast)
                        .anyMatch(text -> text.value().contains("hook")));
            }
        }
    }

    @Test
    void validBroadMathRetainsPrecedenceOverAfterBuiltinHooks() {
        final var configuration = new Parser.Configuration().setSyntaxProfile(Parser.SyntaxProfile.BROAD)
                .registerInlineParser("after-math", InlineStage.MACROS, Precedence.AFTER_BUILTINS,
                        () -> input -> input.text().startsWith("$x$") ?
                                ParseAttempt.match(3, ignored -> List.of(new Text(List.of(), "hook", Map.of()))) :
                                ParseAttempt.decline());
        assertEquals(List.of(new Macro("stem", "x", Map.of(), true)),
                leaves(new Parser(configuration).parse("$x$", CONTEXT)).toList());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void markdownLinkSelectionStillFollowsTheConfiguredProfile(final Parser.SyntaxProfile profile) {
        final var html = render(parser(profile).parse("[Guide](guide.html)", CONTEXT));
        assertEquals(profile == Parser.SyntaxProfile.BROAD, html.contains("href=\"guide.html\""), html);
    }

    private static Parser parser(final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile));
    }

    private static Stream<Element> leaves(final Document document) {
        return document.body().children().stream().flatMap(GallopDollarParsingTest::leaves);
    }

    private static Stream<Element> leaves(final Element element) {
        if (element instanceof Paragraph paragraph) {
            return paragraph.children().stream().flatMap(GallopDollarParsingTest::leaves);
        }
        if (element instanceof UnOrderedList list) {
            return list.children().stream().flatMap(GallopDollarParsingTest::leaves);
        }
        return Stream.of(element);
    }

    private static String render(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration());
        renderer.visit(document);
        return renderer.result();
    }

    private static String escape(final String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}

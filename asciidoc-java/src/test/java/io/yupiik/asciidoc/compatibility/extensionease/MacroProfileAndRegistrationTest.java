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
package io.yupiik.asciidoc.compatibility.extensionease;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.renderer.UnknownMacro;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Candidate public API checks: profile policy and opt-in registration, never parser internals. */
public class MacroProfileAndRegistrationTest {
    private static final Parser.ParserContext CONTEXT = new Parser.ParserContext(null);

    private static Stream<Arguments> selectedContexts() {
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.of(
                Arguments.of(profile, "paragraph", "Before badge:alpha[] after"),
                Arguments.of(profile, "block", "badge::alpha[]"),
                Arguments.of(profile, "list", "* Before badge:alpha[] after"),
                Arguments.of(profile, "table", "|===\n|Before badge:alpha[] after\n|==="),
                Arguments.of(profile, "asciidoc table", "[cols=a]\n|===\n|Before badge:alpha[] after\n|==="),
                Arguments.of(profile, "link label", "link:https://example.org[badge:alpha[]]"),
                Arguments.of(profile, "inline quoted code", "`badge:alpha[]`"),
                Arguments.of(profile, "selected paragraph", "[subs=macros]\nBefore badge:alpha[] after"),
                Arguments.of(profile, "selected code", "[source,subs=macros]\n----\nbadge:alpha[]\n----"),
                Arguments.of(profile, "selected pass block", "[subs=macros]\n++++\nbadge:alpha[]\n++++")));
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("selectedContexts")
    void unregisteredCustomHandlingFollowsTheProfileWhereMacrosAreSelected(
            final Parser.SyntaxProfile profile, final String context, final String source) {
        final var parser = parser(profile);
        for (int i = 0; i < 2; i++) {
            final var document = parser.parse(source, CONTEXT);
            for (int render = 0; render < 2; render++) {
                final var labels = new ArrayList<String>();
                final var html = customHtml(document, labels);
                if (profile == Parser.SyntaxProfile.BROAD) {
                    assertTrue(html.contains("<mark>alpha</mark>"), context + ": " + html);
                    assertEquals(List.of("alpha"), labels, context);
                } else {
                    assertTrue(html.contains("badge:"), context + ": " + html);
                    assertFalse(html.contains("<mark>"), context + ": " + html);
                    assertEquals(List.of(), labels, "Native syntax profile leaves unknown names literal");
                }
            }
        }
    }

    private static Stream<Arguments> suppressedContexts() {
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.of(
                Arguments.of(profile, "no macros", "[subs=-macros]\nbadge:alpha[]"),
                Arguments.of(profile, "none", "[subs=none]\nbadge:alpha[]"),
                Arguments.of(profile, "default code", "[source]\n----\nbadge:alpha[]\n----"),
                Arguments.of(profile, "raw pass", "pass:[badge:alpha[]]"),
                Arguments.of(profile, "quotes pass", "pass:q[badge:alpha[]]"),
                Arguments.of(profile, "literal bracketed field in macros pass", "pass:m[badge:alpha[]]"),
                Arguments.of(profile, "raw block", "++++\nbadge:alpha[]\n++++")));
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("suppressedContexts")
    void customRendererDoesNotReparseFieldsWhereMacrosAreNotSelected(
            final Parser.SyntaxProfile profile, final String context, final String source) {
        final var labels = new ArrayList<String>();
        final var html = customHtml(parser(profile).parse(source, CONTEXT), labels);
        assertEquals(List.of(), labels, context);
        assertFalse(html.contains("<mark>"), html);
        assertTrue(html.contains("badge:alpha[]"), html);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void unknownMacroPolicyRemainsIndependentOfCustomHandling(final Parser.SyntaxProfile profile) {
        final var document = parser(profile).parse("badge:alpha[]", CONTEXT);
        assertTrue(defaultHtml(document, UnknownMacro.TEXT).contains("badge:alpha[]"));
        if (profile == Parser.SyntaxProfile.BROAD) {
            assertFalse(defaultHtml(document, UnknownMacro.IGNORE).contains("badge:alpha[]"));
            assertThrows(IllegalArgumentException.class, () -> defaultHtml(document, UnknownMacro.FAIL));
        } else {
            assertTrue(defaultHtml(document, UnknownMacro.IGNORE).contains("badge:alpha[]"));
            assertTrue(defaultHtml(document, UnknownMacro.FAIL).contains("badge:alpha[]"));
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void decliningRegistrationCannotBecomeARequirementForOrdinaryUnknownMacros(final Parser.SyntaxProfile profile) {
        final var configured = new Parser(new Parser.Configuration().setSyntaxProfile(profile)
                .registerInlineParser("not-my-syntax", InlineStage.MACROS, Precedence.AFTER_BUILTINS,
                        () -> input -> ParseAttempt.decline()));
        final var source = "Before badge:alpha[] and btn:[OK] after";
        final var baselineLabels = new ArrayList<String>();
        final var registeredLabels = new ArrayList<String>();
        assertEquals(customHtml(parser(profile).parse(source, CONTEXT), baselineLabels),
                customHtml(configured.parse(source, CONTEXT), registeredLabels));
        assertEquals(baselineLabels, registeredLabels);
        assertEquals(profile == Parser.SyntaxProfile.BROAD ? List.of("alpha") : List.of(), registeredLabels);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void optInRegistrationAddsNewSyntaxWithoutInstallingRenderingOrLeakingToOtherParsers(final Parser.SyntaxProfile profile) {
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile);
        final var before = new Parser(configuration);
        configuration.registerInlineParser("badge-shorthand", InlineStage.MACROS, Precedence.AFTER_BUILTINS,
                () -> input -> input.text().startsWith("@@") ?
                        ParseAttempt.match(2, commit -> List.of(new Macro("badge", "alpha", Map.of(), true))) :
                        ParseAttempt.decline());
        final var registered = new Parser(configuration);
        for (int i = 0; i < 2; i++) {
            final var document = registered.parse("Before @@ and btn:[OK] after", CONTEXT);
            final var labels = new ArrayList<String>();
            final var custom = customHtml(document, labels);
            assertTrue(custom.contains("Before <mark>alpha</mark> and"), custom);
            assertTrue(custom.contains("<b class=\"button\">OK</b>"), custom);
            assertTrue(custom.contains("after</p>"), custom);
            assertEquals(List.of("alpha"), labels);
            final var plain = defaultHtml(document, UnknownMacro.TEXT);
            assertFalse(plain.contains("<mark>"), plain);
            assertTrue(plain.contains("badge:alpha[]"), plain);
            assertThrows(IllegalArgumentException.class, () -> defaultHtml(document, UnknownMacro.FAIL));

            for (final var isolated : List.of(before, parser(profile))) {
                final var isolatedLabels = new ArrayList<String>();
                final var untouched = customHtml(isolated.parse("Before @@ after", CONTEXT), isolatedLabels);
                assertTrue(untouched.contains("Before @@ after"), untouched);
                assertEquals(List.of(), isolatedLabels);
            }
            final var suppressedLabels = new ArrayList<String>();
            final var suppressed = customHtml(registered.parse("[subs=-macros]\nBefore @@ after", CONTEXT), suppressedLabels);
            assertTrue(suppressed.contains("Before @@ after"), suppressed);
            assertEquals(List.of(), suppressedLabels);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void additiveRegistrationReachesTheSameCustomRendererInsideMacrosPass(final Parser.SyntaxProfile profile) {
        final var registered = new Parser(new Parser.Configuration().setSyntaxProfile(profile)
                .registerInlineParser("badge-control", InlineStage.MACROS, Precedence.AFTER_BUILTINS,
                        () -> input -> input.text().startsWith("@@") ?
                                ParseAttempt.match(2,
                                        commit -> List.of(new Macro("badge", "alpha", Map.of(), true))) :
                                ParseAttempt.decline()));
        final var plainLabels = new ArrayList<String>();
        final var plain = customHtml(registered.parse("@@", CONTEXT), plainLabels);
        assertTrue(plain.contains("<mark>alpha</mark>"), plain);
        assertEquals(List.of("alpha"), plainLabels, "Same declaration and renderer work outside pass");
        final var labels = new ArrayList<String>();
        final var html = customHtml(registered.parse("pass:m[@@]", CONTEXT), labels);
        assertTrue(html.contains("<mark>alpha</mark>"), html);
        assertEquals(List.of("alpha"), labels);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void macrosPassEnablesBareLinksButKeepsBracketedNativeFieldsLiteral(final Parser.SyntaxProfile profile) {
        final var parser = parser(profile);
        final var enabled = defaultHtml(parser.parse("pass:m[https://example.org]", CONTEXT), UnknownMacro.FAIL);
        assertTrue(enabled.contains("href=\"https://example.org\""), enabled);
        final var disabled = defaultHtml(parser.parse("pass:q[https://example.org]", CONTEXT), UnknownMacro.FAIL);
        assertFalse(disabled.contains("<a "), disabled);
        assertTrue(disabled.contains("https://example.org"), disabled);
        // The native bracketed form is literal too; this is not specific to custom visitors.
        final var bracketed = defaultHtml(parser.parse("pass:m[link:https://example.org[Label]]", CONTEXT), UnknownMacro.FAIL);
        assertFalse(bracketed.contains("<a "), bracketed);
        assertTrue(bracketed.contains("link:https://example.org[Label]"), bracketed);
    }

    private static Parser parser(final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile));
    }

    private static String customHtml(final Document document, final List<String> labels) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration().setUnknownMacro(UnknownMacro.FAIL)) {
            @Override
            public void visitMacro(final Macro macro) {
                if ("badge".equals(macro.name())) {
                    labels.add(macro.label());
                    builder.append("<mark>").append(escape(macro.label())).append("</mark>");
                } else {
                    super.visitMacro(macro);
                }
            }
        };
        renderer.visit(document);
        return renderer.result();
    }

    private static String defaultHtml(final Document document, final UnknownMacro policy) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration().setUnknownMacro(policy));
        renderer.visit(document);
        return renderer.result();
    }

    private static AsciidoctorLikeHtmlRenderer.Configuration configuration() {
        return new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true"));
    }
}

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
package io.yupiik.asciidoc.parser.registration;

import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.extension.ParserRegistry;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.extension.InlineCommit;
import io.yupiik.asciidoc.parser.extension.InlineInput;
import io.yupiik.asciidoc.parser.extension.InlineParser;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class RebasedRegistrationControlsTest {
    private static final Parser.ParserContext NO_SOURCE = new Parser.ParserContext(null);

    /** Test-owned declaration: raw bracket label, balanced nested labels, escaped closing brackets. */
    private static final class RawInline implements InlineParser {
        private final String name;

        private RawInline(final String name) {
            this.name = name;
        }

        @Override
        public ParseAttempt<InlineCommit> recognize(final InlineInput input) {
            final var text = input.text();
            if (!text.startsWith(name + ":")) {
                return ParseAttempt.decline();
            }
            final int bracket = text.indexOf("[", name.length() + 1);
            if (bracket < 0) {
                return ParseAttempt.decline();
            }
            int depth = 1;
            boolean escaped = false;
            for (int i = bracket + 1; i < text.length(); i++) {
                final char c = text.charAt(i);
                if (escaped) {
                    escaped = false;
                    continue;
                }
                if (c == '\\') {
                    escaped = true;
                } else if (c == '[') {
                    depth++;
                } else if (c == ']' && --depth == 0) {
                    final var target = text.substring(name.length() + 1, bracket);
                    final var raw = text.substring(bracket + 1, i);
                    return ParseAttempt.match(i + 1, accepted -> List.of(new Macro(name, target, Map.of("", raw), true)));
                }
            }
            return ParseAttempt.decline();
        }
    }

    private static Stream<Arguments> rawCases() {
        final var cases = new ArrayList<Arguments>();
        for (final var profile : Parser.SyntaxProfile.values()) {
            for (final var order : Precedence.values()) {
                for (final var name : List.of("native-card", "help-popover")) {
                    for (final var target : List.of("path/to:item?x=y", "")) {
                        for (final var raw : List.of("a,b=c,\"quoted\"", "outer[inner[a=b,c]]", "close\\]tail", "*raw* {counter:seq}")) {
                            cases.add(Arguments.of(profile, order, name, target, raw));
                        }
                    }
                }
            }
        }
        return cases.stream();
    }

    @ParameterizedTest
    @MethodSource("rawCases")
    void declaredRawInlineMacroIsAvailableBeforeGenericFallback(final Parser.SyntaxProfile profile,
                                                                final Precedence order, final String name,
                                                                final String target, final String raw) {
        final var factories = new AtomicInteger();
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile)
                .registerInlineParser("raw", InlineStage.MACROS, order, () -> {
                    factories.incrementAndGet();
                    return new RawInline(name);
                }));
        for (int i = 0; i < 2; i++) {
            final var document = parser.parse("[subs=macros]\n" + name + ":" + target + "[" + raw + "]", NO_SOURCE);
            final var seen = new ArrayList<Macro>();
            final var renderer = new AsciidoctorLikeHtmlRenderer() {
                @Override
                public void visitMacro(final Macro macro) {
                    if (name.equals(macro.name())) {
                        seen.add(macro);
                    } else {
                        super.visitMacro(macro);
                    }
                }
            };
            renderer.visit(document);
            assertEquals(1, seen.size());
            assertEquals(target, seen.get(0).label());
            assertEquals(raw, seen.get(0).options().get(""));
        }
        assertEquals(1, factories.get());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void nativeBuiltinWinsAfterWhileBeforeMayOverrideItsTrueStart(final Parser.SyntaxProfile profile) {
        for (final var order : Precedence.values()) {
            final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile)
                    .registerInlineParser("image-declaration", InlineStage.MACROS, order, () -> new RawInline("image")));
            final var source = "[subs=macros]\nimage:pic.png[a,b=c]";
            final var rendered = html(parser.parse(source, NO_SOURCE));
            if (order == Precedence.AFTER_BUILTINS) {
                assertEquals(html(new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(source, NO_SOURCE)), rendered);
                assertTrue(rendered.contains("<img"), rendered);
            } else {
                // The raw declaration uses the target as Macro.label, with no builtin alt/options splitting.
                final var seen = new ArrayList<Macro>();
                final var renderer = new AsciidoctorLikeHtmlRenderer() {
                    @Override
                    public void visitMacro(final Macro macro) {
                        seen.add(macro);
                    }
                };
                renderer.visit(parser.parse(source, NO_SOURCE));
                assertEquals("a,b=c", seen.get(0).options().get(""));
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void decliningUnknownDeclarationKeepsTheOriginalProfileFallback(final Parser.SyntaxProfile profile) {
        final var source = "[subs=macros]\nunknown-name:item[a,b=c]";
        final var original = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile)
                .registerInlineParser("decline", InlineStage.MACROS, Precedence.AFTER_BUILTINS, () -> input -> ParseAttempt.decline()));
        assertEquals(html(original.parse(source, NO_SOURCE)), html(parser.parse(source, NO_SOURCE)));
        assertEquals(markdown(original.parse(source, NO_SOURCE)), markdown(parser.parse(source, NO_SOURCE)));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void acceptedChildrenRetainTheStageAndCannotReopenTheirCapability(final Parser.SyntaxProfile profile) {
        final var accepted = new AtomicReference<InlineCommit>();
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile)
                .registerInlineParser("nested", InlineStage.MACROS, Precedence.AFTER_BUILTINS, () -> input -> {
                    if (!input.text().startsWith("nest:(")) {
                        return ParseAttempt.decline();
                    }
                    final int end = input.text().indexOf(")", 6);
                    return end < 0 ? ParseAttempt.decline() : ParseAttempt.match(end + 1, commit -> {
                        accepted.set(commit);
                        assertEquals(InlineStage.MACROS, commit.stage());
                        return commit.parseInline(6, end);
                    });
                })
                .registerInlineParser("child", InlineStage.MACROS, Precedence.AFTER_BUILTINS, () -> input ->
                        input.text().startsWith("@@") ? ParseAttempt.match(2, commit -> List.of(text("CHILD"))) : ParseAttempt.decline()));
        assertTrue(html(parser.parse("pass:m[nest:(@@)]", NO_SOURCE)).contains("CHILD"));
        assertThrows(IllegalStateException.class, () -> accepted.get().parseInline(6, 8));
        final var quotesOnly = html(parser.parse("pass:q[nest:(@@)]", NO_SOURCE));
        assertFalse(quotesOnly.contains("CHILD"), quotesOnly);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void boundedRecognitionCannotSeeOrMatchPastTheOpaqueBoundary(final Parser.SyntaxProfile profile) {
        final var retained = new ArrayList<InlineInput.TextView>();
        final var registry = new ParserRegistry.Builder();
        registry.inline("bounded", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS, () -> input -> {
                    if (input.text().startsWith("ab")) {
                        final var view = input.text();
                        retained.add(view);
                        assertEquals(2, view.length());
                        assertEquals(-1, view.indexOf("abZ", 0));
                        assertEquals("b", view.subSequence(1, 2).toString());
                        assertThrows(IndexOutOfBoundsException.class, () -> view.charAt(2));
                        assertThrows(IndexOutOfBoundsException.class, () -> view.substring(0, 3));
                    }
                    return ParseAttempt.decline();
                });
        final var lexical = new InlineLeafParser(
                new TextScanner(), registry.snapshot(), profile == Parser.SyntaxProfile.BROAD);
        lexical.parse(new InlineSource("abZtail", List.of(
                        new InlineSource.OpaqueRange(2, 3, 0))),
                Family.QUOTES, Map.of());
        assertFalse(retained.isEmpty());
        assertEquals("ab", retained.get(0).toString());
    }

    private static Stream<Arguments> semanticCases() {
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> List.of(
                "[subs=\"macros,attributes\"]\n{counter:seq} footnote:[rich *note* {counter:seq} pass:a[{counter:seq}]]\n\nafter {counter:seq}",
                ":attribute-missing: drop-line\n\n[subs=\"macros,attributes\"]\n{counter:seq} footnote:[rich {missing} pass:a[{counter:seq}]]\nkept {counter:seq}",
                "pass:a[{counter:seq}] footnote:[note pass:a[{counter:seq}]]\n\nafter {counter:seq}",
                ":imagesdir: before\n\n:imagesdir!:\n\npass:m[image:pic.png[]] image:pic.png[]",
                "[cols=\"a,d\"]\n|===\n|*[[[ref]]] cell* |see <<ref>>\n|===",
                ".Title {counter:seq}\n[quote,Author,Book]\n____\nfootnote:[note {counter:seq}]\n____",
                "*[[[ref, Styled *Reference*]]] text* <<ref>>").stream()
                .map(source -> Arguments.of(profile, source)));
    }

    @ParameterizedTest
    @MethodSource("semanticCases")
    void decliningRegistriesDoNotChangeTheReleasedSemanticCheckpoint(final Parser.SyntaxProfile profile, final String source) {
        final var original = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile)
                .registerInlineParser("quotes", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS, () -> input -> ParseAttempt.decline())
                .registerInlineParser("macros", InlineStage.MACROS, Precedence.AFTER_BUILTINS, () -> input -> ParseAttempt.decline()));
        final var expected = original.parse(source, NO_SOURCE);
        final var actual = parser.parse(source, NO_SOURCE);
        assertEquals(html(expected), assertDoesNotThrow(() -> html(actual), source), source);
        assertEquals(markdown(expected), markdown(actual), source);
        assertEquals(html(actual), html(actual), source);
    }

    @Test
    void acceptedLexicalChildrenKeepTheTypedOriginBoundaryOutsideTheirStrictRange() {
        final var registry = new ParserRegistry.Builder();
        final var saved = new AtomicReference<InlineCommit>();
        registry.inline("enclosing", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS, () -> input -> {
            if (!input.text().startsWith("!(")) {
                return ParseAttempt.decline();
            }
            final int end = input.text().indexOf(")", 2);
            return ParseAttempt.match(end + 1, commit -> {
                saved.set(commit);
                return commit.parseInline(2, end);
            });
        });
        registry.inline("child", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS, () -> input ->
                input.text().startsWith("@@") ? ParseAttempt.match(2, commit -> List.of(text("CHILD"))) : ParseAttempt.decline());
        final var lexical = new InlineLeafParser(new TextScanner(), registry.snapshot(), false);
        final var source = new InlineSource("!(@@)opaque", List.of(new InlineSource.OpaqueRange(5, 11, 0)));
        final var result = lexical.parse(source, Family.QUOTES, Map.of());
        assertEquals("CHILD", ((Text) result.get(0)).value());
        assertEquals("opaque", ((Text) result.get(1)).value());
        assertEquals("0", ((Text) result.get(1)).options().get(InlineSource.OPAQUE_SIGNS));
        assertThrows(IllegalStateException.class, () -> saved.get().text());
    }

    @Test
    void emptyFactoriesStillPreserveTheOriginatingScannerForDeferredPasses() {
        final var scanner = new TextScanner() {
            @Override
            public int constrainedEnd(final String line, final int open, final char marker) {
                return -1;
            }
        };
        final var lexical = new InlineLeafParser(scanner);
        final var options = ParsingOptions.bindLexical(Map.of(Parser.PASS_SUBS_OPTION, "quotes"), lexical);
        final var parsed = new Parser().parse("", NO_SOURCE);
        final var document = new Document(parsed.header(), new Body(List.of(new Macro("pass", "*literal*", options, true))));
        assertTrue(html(document).contains("*literal*"));
        assertFalse(html(document).contains("<strong>literal</strong>"));
    }

    private static Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private static String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private static String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }
}

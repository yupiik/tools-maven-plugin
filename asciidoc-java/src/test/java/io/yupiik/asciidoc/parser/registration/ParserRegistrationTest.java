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

import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;

import io.yupiik.asciidoc.parser.extension.InlineStage;

import io.yupiik.asciidoc.parser.extension.Precedence;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.OpenBlock;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.extension.AttributeSnapshot;
import io.yupiik.asciidoc.parser.extension.BlockCommit;
import io.yupiik.asciidoc.parser.extension.InlineCommit;
import io.yupiik.asciidoc.parser.extension.InlineInput;
import io.yupiik.asciidoc.parser.extension.InlineParser;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class ParserRegistrationTest {
    private static final Parser.ParserContext NO_SOURCE = new Parser.ParserContext(null);

    private static final class Highlight implements InlineParser {
        @Override
        public ParseAttempt<InlineCommit> recognize(final InlineInput input) {
            if (!input.text().startsWith("%%")) {
                return ParseAttempt.decline();
            }
            final int end = input.text().indexOf("%%", 2);
            if (end < 0) {
                return ParseAttempt.decline();
            }
            return ParseAttempt.match(
                    end + 2,
                    accepted ->
                            List.of(
                                    new Text(
                                            List.of(Text.Style.BOLD),
                                            accepted.text().substring(2, end),
                                            Map.of())));
        }
    }

    private Parser.Configuration configuration() {
        return new Parser.Configuration()
                .registerInlineParser(
                        "highlight", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS, Highlight::new)
                .registerInlineParser(
                        "stamp",
                        InlineStage.MACROS,
                        Precedence.AFTER_BUILTINS,
                        () ->
                                input ->
                                        input.text().startsWith("@@")
                                                ? ParseAttempt.match(
                                                        2, accepted -> List.of(text("STAMP")))
                                                : ParseAttempt.decline())
                .registerBlockParser(
                        "box",
                        Precedence.AFTER_BUILTINS,
                        () ->
                                input -> {
                                    if (!input.line(0).equals(":::box")) {
                                        return ParseAttempt.decline();
                                    }
                                    for (int i = 1; i < input.lineCount(); i++) {
                                        if (input.line(i).equals(":::")) {
                                            final int end = i;
                                            return ParseAttempt.match(
                                                    end + 1,
                                                    accepted ->
                                                            List.of(
                                                                    new OpenBlock(
                                                                            accepted.parseBlocks(
                                                                                    1, end),
                                                                            accepted.options())));
                                        }
                                    }
                                    return ParseAttempt.decline();
                                });
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void realRegisteredBlockAndBothInlineStages(final Parser.SyntaxProfile profile) {
        final var parser = new Parser(configuration().setSyntaxProfile(profile));
        final var output = html(parser.parse(":::box\n%%bold%% @@\n:::", NO_SOURCE));
        assertTrue(output.contains("<strong>bold</strong> STAMP"), output);
        assertTrue(
                markdown(parser.parse(":::box\n%%bold%% @@\n:::", NO_SOURCE))
                        .contains("**bold** STAMP"));
    }

    @Test
    void snapshotsFactoriesAndOrderArePerParserNotPerInvocation() {
        final var factories = new AtomicInteger();
        final var configuration =
                new Parser.Configuration()
                        .registerInlineParser(
                                "first",
                                InlineStage.QUOTES,
                                Precedence.BEFORE_BUILTINS,
                                () -> {
                                    factories.incrementAndGet();
                                    return input ->
                                            input.text().startsWith("%%")
                                                    ? ParseAttempt.match(
                                                            2, c -> List.of(text("FIRST")))
                                                    : ParseAttempt.decline();
                                });
        final var first = new Parser(configuration);
        configuration.registerInlineParser(
                "second",
                InlineStage.QUOTES,
                Precedence.BEFORE_BUILTINS,
                () -> input -> ParseAttempt.match(1, c -> List.of(text("SECOND"))));
        for (int i = 0; i < 3; i++) {
            assertTrue(html(first.parse("%%", NO_SOURCE)).contains("FIRST"));
            assertFalse(html(first.parse("plain", NO_SOURCE)).contains("SECOND"));
        }
        assertEquals(1, factories.get());
        new Parser(configuration);
        assertEquals(2, factories.get());
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        configuration.registerBlockParser(
                                "first",
                                Precedence.AFTER_BUILTINS,
                                () -> input -> ParseAttempt.decline()));
    }

    @Test
    void inlineBeforeOverridesAndAfterDefersToBuiltinQuote() {
        for (final var precedence : Precedence.values()) {
            final var parser =
                    new Parser(
                            new Parser.Configuration()
                                    .registerInlineParser(
                                            "star",
                                            InlineStage.QUOTES,
                                            precedence,
                                            () ->
                                                    input ->
                                                            input.text().startsWith("*bold*")
                                                                    ? ParseAttempt.match(
                                                                            6,
                                                                            c ->
                                                                                    List.of(
                                                                                            text(
                                                                                                    "CUSTOM")))
                                                                    : ParseAttempt.decline()));
            final var output = html(parser.parse("*bold*", NO_SOURCE));
            if (precedence == Precedence.BEFORE_BUILTINS) {
                assertTrue(output.contains("CUSTOM"), output);
                assertFalse(output.contains("<strong>"), output);
            } else {
                assertTrue(output.contains("<strong>bold</strong>"), output);
                assertFalse(output.contains("CUSTOM"), output);
            }
        }
    }

    @Test
    void blockBeforeOverridesAndAfterDefersToBuiltinRule() {
        for (final var precedence : Precedence.values()) {
            final var parser =
                    new Parser(
                            new Parser.Configuration()
                                    .registerBlockParser(
                                            "rule",
                                            precedence,
                                            () ->
                                                    input ->
                                                            input.line(0).equals("'''")
                                                                    ? ParseAttempt.match(
                                                                            1,
                                                                            c ->
                                                                                    List.of(
                                                                                            text(
                                                                                                    "CUSTOM")))
                                                                    : ParseAttempt.decline()));
            final var output = html(parser.parse("'''", NO_SOURCE));
            assertEquals(
                    precedence == Precedence.BEFORE_BUILTINS, output.contains("CUSTOM"), output);
        }
    }

    @Test
    void decliningRecognitionHasNoConstructionOrCursorOrAttributeEffects() {
        final var builds = new AtomicInteger();
        final var configuration =
                configuration()
                        .registerBlockParser(
                                "decline",
                                Precedence.BEFORE_BUILTINS,
                                () ->
                                        input -> {
                                            assertThrows(
                                                    UnsupportedOperationException.class,
                                                    () ->
                                                            input.attributes()
                                                                    .values()
                                                                    .put("name", "wrong"));
                                            builds.incrementAndGet();
                                            return ParseAttempt.decline();
                                        });
        final var output =
                html(
                        new Parser(configuration)
                                .parse(":name: right\n\n{name}\n\n%%bold%%", NO_SOURCE));
        assertTrue(output.contains("right"), output);
        assertTrue(output.contains("<strong>bold</strong>"), output);
        assertTrue(builds.get() >= 2);
    }

    @Test
    void includesListsAndBothTableCellStylesUseTheSameRegistry() {
        final var parser = new Parser(configuration());
        final var context =
                new Parser.ParserContext(
                        (ref, charset) -> Optional.of(List.of(":::box", "%%included%% @@", ":::")));
        assertTrue(
                html(parser.parse("include::part.adoc[]", context))
                        .contains("<strong>included</strong> STAMP"));
        assertTrue(
                html(parser.parse("* %%item%% @@", NO_SOURCE))
                        .contains("<strong>item</strong> STAMP"));
        assertTrue(
                html(parser.parse("|===\n|%%cell%% @@\n|===", NO_SOURCE))
                        .contains("<strong>cell</strong> STAMP"));
        assertTrue(
                html(parser.parse(
                                "[cols=\"a\"]\n|===\n|:::box\n%%nested%% @@\n:::\n|===", NO_SOURCE))
                        .contains("<strong>nested</strong> STAMP"));
    }

    @Test
    void nestedRegisteredBlockChildrenReportPhysicalSourceIdentities() {
        final var origins = new IdentityHashMap<Element, SourceSpan>();
        final var parser = new Parser(configuration());
        final var document =
                parser.parse(
                        Path.of("main.adoc"),
                        List.of(":::box", "%%inner%%", ":::"),
                        new Parser.ParserContext(null, origins::put));
        final var box = (OpenBlock) document.body().children().get(0);
        assertEquals(":::box\n%%inner%%\n:::", origins.get(box).source());
        // The established single-origin projection policy uses child-relative coordinates.
        assertTrue(
                origins.values().stream()
                        .anyMatch(
                                span -> span.startLine() == 1 && span.source().equals("%%inner%%")),
                origins.toString());
        final int count = origins.size();
        html(document);
        markdown(document);
        assertEquals(count, origins.size());
    }

    @Test
    void selectedFamiliesDisablePluginsAndPassRetainsTheOriginatingBinding() {
        final var parser = new Parser(configuration());
        final var disabled =
                html(parser.parse("[subs=\"-quotes,-macros\"]\n%%plain%% @@", NO_SOURCE));
        assertTrue(disabled.contains("%%plain%% @@"), disabled);
        final var passed = html(parser.parse("pass:q[%%inside%%] pass:m[@@]", NO_SOURCE));
        assertTrue(passed.contains("<strong>inside</strong> STAMP"), passed);
        assertTrue(
                markdown(parser.parse("pass:q[%%inside%%] pass:m[@@]", NO_SOURCE))
                        .contains("**inside** STAMP"));
    }

    @Test
    void deferredFootnotesTitlesAndLinkLabelsKeepTheParserBinding() {
        final var parser = new Parser(configuration());
        final var document =
                parser.parse(
                        ".%%title%%\n"
                            + ":::box\n"
                            + "link:https://example.org[%%label%%] footnote:[%%note%% @@]\n"
                            + ":::",
                        NO_SOURCE);
        final var output = html(document);
        assertTrue(output.contains("<strong>title</strong>"), output);
        assertTrue(output.contains("<strong>label</strong>"), output);
        assertTrue(output.contains("<strong>note</strong> STAMP"), output);
        assertEquals(output, html(document));
        assertTrue(markdown(document).contains("**note** STAMP"));
    }

    @Test
    void manuallyConstructedAstHasNoOriginatingRegistration() {
        final var parsed = new Parser(configuration()).parse("pass:q[%%raw%%]", NO_SOURCE);
        final var manual =
                new Document(
                        parsed.header(),
                        new Body(
                                List.of(
                                        new Macro(
                                                "pass",
                                                "%%raw%%",
                                                Map.of(Parser.PASS_SUBS_OPTION, "q"),
                                                true))));
        assertTrue(html(manual).contains("%%raw%%"));
        assertFalse(html(manual).contains("<strong>"));
    }

    @Test
    void invalidConsumptionAndInlineBlockOutputAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> ParseAttempt.match(0, c -> List.of()));
        assertThrows(IllegalArgumentException.class, () -> ParseAttempt.match(-1, c -> List.of()));
        final var block =
                new Parser(
                        new Parser.Configuration()
                                .registerBlockParser(
                                        "invalid",
                                        Precedence.BEFORE_BUILTINS,
                                        () ->
                                                input ->
                                                        ParseAttempt.match(
                                                                input.lineCount() + 1,
                                                                c -> List.of())));
        assertThrows(IllegalStateException.class, () -> block.parse("one", NO_SOURCE));
        final var inline =
                new Parser(
                        new Parser.Configuration()
                                .registerInlineParser(
                                        "invalid",
                                        InlineStage.QUOTES,
                                        Precedence.BEFORE_BUILTINS,
                                        () ->
                                                input ->
                                                        ParseAttempt.match(
                                                                input.length() + 1,
                                                                c -> List.of())));
        assertThrows(IllegalStateException.class, () -> inline.parse("one", NO_SOURCE));
        final var wrongNode =
                new Parser(
                        new Parser.Configuration()
                                .registerInlineParser(
                                        "block",
                                        InlineStage.QUOTES,
                                        Precedence.BEFORE_BUILTINS,
                                        () ->
                                                input ->
                                                        ParseAttempt.match(
                                                                1,
                                                                c ->
                                                                        List.of(
                                                                                new OpenBlock(
                                                                                        List.of(),
                                                                                        Map
                                                                                                .of())))));
        assertThrows(IllegalStateException.class, () -> wrongNode.parse("one", NO_SOURCE));
    }

    @Test
    void acceptedCapabilitiesExpireAndCannotReparseTheSameExtent() {
        final var accepted = new AtomicReference<InlineCommit>();
        final var parser =
                new Parser(
                        new Parser.Configuration()
                                .registerInlineParser(
                                        "lifetime",
                                        InlineStage.QUOTES,
                                        Precedence.BEFORE_BUILTINS,
                                        () ->
                                                input ->
                                                        ParseAttempt.match(
                                                                input.length(),
                                                                commit -> {
                                                                    accepted.set(commit);
                                                                    assertThrows(
                                                                            IllegalArgumentException
                                                                                    .class,
                                                                            () ->
                                                                                    commit
                                                                                            .parseInline(
                                                                                                    0,
                                                                                                    commit.text()
                                                                                                            .length()));
                                                                    return List.of(text("ok"));
                                                                })));
        parser.parse("source", NO_SOURCE);
        assertThrows(IllegalStateException.class, () -> accepted.get().text());
    }

    @Test
    void immutableInstancesSupportConcurrentParserAndSeparateRendererReuse() throws Exception {
        final var parser = new Parser(configuration());
        final var document =
                parser.parse(":::box\n%%shared%% @@ footnote:[%%note%%]\n:::", NO_SOURCE);
        final var expected = html(document);
        final var executor = Executors.newFixedThreadPool(4);
        try {
            final var calls = new ArrayList<Callable<String>>();
            for (int i = 0; i < 16; i++) {
                calls.add(
                        () ->
                                html(
                                        parser.parse(
                                                ":::box\n%%shared%% @@ footnote:[%%note%%]\n:::",
                                                NO_SOURCE)));
                calls.add(() -> html(document));
            }
            for (final var result : executor.invokeAll(calls)) {
                assertEquals(expected, result.get());
            }
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void inlineAcceptedChildrenUseTheSameOwnerAndStrictlySmallerRanges() {
        final var configuration = configuration().registerInlineParser("wrapper", InlineStage.QUOTES,
                Precedence.BEFORE_BUILTINS, () -> input -> {
                    if (!input.text().startsWith("!!(")) {
                        return ParseAttempt.decline();
                    }
                    final int end = input.text().indexOf(")!!", 3);
                    return end < 0 ? ParseAttempt.decline() : ParseAttempt.match(end + 3,
                            commit -> commit.parseInline(3, end));
                });
        final var output = html(new Parser(configuration).parse("!!(%%child%%)!!", NO_SOURCE));
        assertTrue(output.contains("<strong>child</strong>"), output);
    }

    @Test
    void deferredBindingPreservesTheActualScannerAndProfile() {
        final var scans = new AtomicInteger();
        final var scanner = new io.yupiik.asciidoc.parser.internal.TextScanner() {
            @Override
            public int constrainedEnd(final String line, final int open, final char mark) {
                scans.incrementAndGet();
                return -1;
            }
        };
        final var registry = new io.yupiik.asciidoc.parser.extension.ParserRegistry.Builder();
        registry.inline("highlight", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS, Highlight::new);
        final var lexical = new io.yupiik.asciidoc.parser.inline.InlineLeafParser(scanner, registry.snapshot(), false);
        final var body = new NormalSubstitutionProgram("pass:q[*literal* %%custom%%]", Map.of(), Map.of(),
                List.of(io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family.values()), scanner, lexical, false, Map.of());
        final var parsed = new Parser().parse("", NO_SOURCE);
        final var document = new Document(parsed.header(), new Body(List.of(new io.yupiik.asciidoc.model.Paragraph(
                List.of(text("preliminary")), NormalSubstitutionProgram.retain(Map.of(), body)))));
        final var output = html(document);
        assertTrue(output.contains("*literal* <strong>custom</strong>"), output);
        assertTrue(scans.get() > 0);
        assertFalse(output.contains("<strong>literal</strong>"), output);
    }

    @Test
    void defaultValuesAndExplicitUnsetsRemainDistinctForRecognition() {
        final var seen = new ArrayList<String>();
        final var configuration = new Parser.Configuration().setGlobalAttributes(Map.of("value", "default"))
                .registerInlineParser("attributes", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS, () -> input -> {
                    if (!input.text().startsWith("@@")) {
                        return ParseAttempt.decline();
                    }
                    seen.add(input.attributes().isExplicitlyUnset("value") ? "unset" : input.attributes().value("value"));
                    return ParseAttempt.match(2, c -> List.of(text("seen")));
                });
        final var parser = new Parser(configuration);
        parser.parse("@@", NO_SOURCE);
        assertTrue(seen.contains("default"), seen.toString());
        seen.clear();
        parser.parse(":value!:\n\n@@", NO_SOURCE);
        assertTrue(seen.contains("unset"), seen.toString());
        assertFalse(seen.contains("default"), seen.toString());
    }

    @Test
    void renderingReusesRecognitionSnapshotsAndPreservesExplicitUnsets() {
        final var seen = new ArrayList<AttributeSnapshot>();
        final var parser = new Parser(new Parser.Configuration().setGlobalAttributes(Map.of("value", "default"))
                .registerInlineParser("attributes", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS, () -> input -> {
                    if (input.text().startsWith("@@")) {
                        seen.add(input.attributes());
                    }
                    return ParseAttempt.decline();
                }));
        final var document = parser.parse(":value!:\n\nx @@ y @@ z", NO_SOURCE);
        assertTrue(seen.get(0).isExplicitlyUnset("value"));

        for (final var render : List.<java.util.function.Function<Document, String>>of(this::html, this::markdown)) {
            seen.clear();
            render.apply(document);
            assertEquals(2, seen.size());
            assertTrue(seen.get(0).isExplicitlyUnset("value"));
            assertNull(seen.get(0).value("value"));
            assertSame(seen.get(0), seen.get(1));
        }
    }

    @Test
    void blockRecognitionAndCommitShareSnapshotsAndRetainedInputsKeepTheirOriginalAttributes() {
        final var retained = new ArrayList<io.yupiik.asciidoc.parser.extension.BlockInput>();
        final var parser = new Parser(new Parser.Configuration().setGlobalAttributes(Map.of("value", "default"))
                .registerBlockParser("attributes", Precedence.AFTER_BUILTINS, () -> input -> {
                    if (!input.line(0).equals("@@")) {
                        return ParseAttempt.decline();
                    }
                    return ParseAttempt.match(1, commit -> {
                        retained.add(input);
                        if (retained.size() > 2) {
                            assertSame(input.attributes(), commit.attributes());
                        }
                        return List.of(text("seen"));
                    });
                }));
        parser.parse("@@\n\n@@\n\n:value!:\n\n@@", NO_SOURCE);
        assertEquals(3, retained.size());
        assertEquals("default", retained.get(0).attributes().value("value"));
        assertSame(retained.get(0).attributes(), retained.get(1).attributes());
        assertTrue(retained.get(2).attributes().isExplicitlyUnset("value"));
    }

    @ParameterizedTest
    @EnumSource(InlineStage.class)
    void inlineRecognitionAndCommitReuseTheirOwnSnapshots(final InlineStage stage) {
        final var inputs = new ArrayList<InlineInput>();
        final var parser = new Parser(new Parser.Configuration().setGlobalAttributes(Map.of("value", "default"))
                .registerInlineParser("attributes", stage, Precedence.AFTER_BUILTINS, () -> input -> {
                    if (!input.text().startsWith("@@")) {
                        return ParseAttempt.decline();
                    }
                    inputs.add(input);
                    return ParseAttempt.match(2, commit -> {
                        assertEquals("default", input.attributes().value("value"));
                        // Inline commits see lexical values, not the registry's global defaults.
                        assertNull(commit.attributes().value("value"));
                        assertSame(commit.attributes(), commit.attributes());
                        return List.of(text("seen"));
                    });
                }));
        parser.parse("@@ and @@", NO_SOURCE);
        assertEquals(2, inputs.size());
        assertSame(inputs.get(0).attributes(), inputs.get(1).attributes());
    }

    @Test
    void typedOpaqueInputsAreNotSplitOrReinterpretedByRegistrations() {
        final var parser = new Parser(configuration());
        final var output = html(parser.parse("+%%raw%% @@+ and %%active%%", NO_SOURCE));
        assertTrue(output.contains("%%raw%% @@"), output);
        assertTrue(output.contains("<strong>active</strong>"), output);
        assertFalse(output.contains("<strong>raw</strong>"), output);
    }

    @Test
    void customBlockInterruptsAnExistingParagraphWithoutSpeculativeConstruction() {
        final var document = new Parser(configuration()).parse("before\n:::box\n%%inside%%\n:::", NO_SOURCE);
        assertEquals(2, document.body().children().size());
        assertTrue(document.body().children().get(1) instanceof OpenBlock);
        assertTrue(html(document).contains("<strong>inside</strong>"));
    }

    @Test
    void afterBlockRegistrationCannotStealDelayedBuiltinFirstLineProductions() {
        for (final var source : List.of("* item", "1. item", "term:: definition", "NOTE: note", "image::image.png[]")) {
            final var parser = new Parser(new Parser.Configuration().registerBlockParser("conflict", Precedence.AFTER_BUILTINS,
                    () -> input -> input.line(0).equals(source) ? ParseAttempt.match(1, c -> List.of(text("STOLEN"))) : ParseAttempt.decline()));
            assertEquals(html(new Parser().parse(source, NO_SOURCE)), html(parser.parse(source, NO_SOURCE)), source);
        }
    }

    @Test
    void afterInlineRegistrationCannotStealInsideANativeBuiltinMacroHead() {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(Parser.SyntaxProfile.ASCIIDOCTOR)
                .registerInlineParser("head", InlineStage.MACROS, Precedence.AFTER_BUILTINS, () -> input ->
                        input.text().startsWith("ootnote") ? ParseAttempt.match(7, c -> List.of(text("STOLEN"))) : ParseAttempt.decline()));
        final var output = html(parser.parse("footnote:[note]", NO_SOURCE));
        assertFalse(output.contains("STOLEN"), output);
        assertTrue(output.contains("note"), output);
    }

    @Test
    void registeredMacroLeavesUseExistingRendererOverridesWithoutChangingTheAst() {
        final var parser = new Parser(new Parser.Configuration().registerInlineParser("rich", InlineStage.QUOTES,
                Precedence.BEFORE_BUILTINS, () -> input -> input.text().startsWith("%%") ? ParseAttempt.match(2,
                        c -> List.of(new Macro("registered-stamp", "value", Map.of(), true))) : ParseAttempt.decline()));
        final var document = parser.parse("%%", NO_SOURCE);
        final var html = new AsciidoctorLikeHtmlRenderer() {
            @Override
            public void visitMacro(final Macro macro) {
                if (macro.name().equals("registered-stamp")) {
                    builder.append("<registered>").append(macro.label()).append("</registered>");
                } else {
                    super.visitMacro(macro);
                }
            }
        };
        html.visit(document);
        assertTrue(html.result().contains("<registered>value</registered>"), html.result());
        final var markdown = new GithubFlavoredMarkdownRenderer() {
            @Override
            protected String inlineMacro(final Macro macro) {
                if (macro.name().equals("registered-stamp")) {
                    return "REGISTERED:" + macro.label();
                }
                return super.inlineMacro(macro);
            }
        };
        markdown.visit(document);
        assertTrue(markdown.result().contains("REGISTERED:value"), markdown.result());
    }

    @Test
    void registeredQuoteOutputEntersLaterAttributeStagesWithoutEagerCounterEvaluation() {
        final var document = new Parser(configuration()).parse("%%{counter:seq}%% then {counter:seq}", NO_SOURCE);
        final var output = html(document);
        assertTrue(output.contains("<strong>1</strong> then 2"), output);
        assertTrue(markdown(document).contains("**1** then 2"));
        assertEquals(output, html(document));
    }

    @Test
    void rendererDeferredLinkMacroLabelsUseTheSourceRegistryInsteadOfTheFallbackParser() {
        final var configuration = configuration().registerInlineParser("link-node", InlineStage.QUOTES,
                Precedence.BEFORE_BUILTINS, () -> input -> input.text().startsWith("!!link") ?
                        ParseAttempt.match(6, commit -> List.of(new Macro("link", "https://example.org",
                                Map.of("", "%%label%%"), true))) : ParseAttempt.decline());
        final var document = new Parser(configuration).parse("!!link", NO_SOURCE);
        final var output = html(document);
        assertTrue(output.contains("<strong>label</strong></a>"), output);
        assertTrue(markdown(document).contains("[**label**](https://example.org)"));
    }

    private static Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private String html(final Document document) {
        final var renderer =
                new AsciidoctorLikeHtmlRenderer(
                        new AsciidoctorLikeHtmlRenderer.Configuration()
                                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }
}

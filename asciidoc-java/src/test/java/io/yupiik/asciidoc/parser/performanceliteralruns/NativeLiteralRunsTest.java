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
package io.yupiik.asciidoc.parser.performanceliteralruns;

import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.ParserRegistry;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.PassthroughPolicy;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class NativeLiteralRunsTest {
    @Test
    void plainLongMultilingualInputStillProducesTheCompleteTextRange() {
        final var value = "ordinary \u00e9l\u00e8ve \u6771\u4eac \u03b1\u03b2\u03b3 \u041f\u0440\u0438\u0432\u0435\u0442 \ud83d\ude80 e\u0301 0123456789 @ . / & > ] ) } ; % - = \t\n".repeat(1024);
        final var parser = LiteralRunProbe.parser(new TextScanner(), new ParserRegistry.Builder().snapshot(), new ArrayList<>());
        assertEquals(List.of(new Text(List.of(), value, Map.of())),
                parser.parseFamily(ParsingContext.lexical(value, Map.of()), Family.QUOTES, PassthroughPolicy.LITERAL));
    }

    @Test
    void nativeQuoteFamiliesKeepTheirObservableBoundaries() {
        final var parser = LiteralRunProbe.parser(new TextScanner(), new ParserRegistry.Builder().snapshot(), new ArrayList<>());
        for (final var entry : Map.of('*', Text.Style.BOLD, '_', Text.Style.ITALIC, '~', Text.Style.SUB,
                '^', Text.Style.SUP, '#', Text.Style.MARK).entrySet()) {
            final var source = "before " + entry.getKey() + "value" + entry.getKey() + " after";
            assertEquals(List.of(new Text(List.of(), "before ", Map.of()), new Text(List.of(entry.getValue()), "value", Map.of()),
                            new Text(List.of(), " after", Map.of())),
                    parser.parseFamily(ParsingContext.lexical(source, Map.of()), Family.QUOTES, PassthroughPolicy.LITERAL), source);
        }
    }

    @Test
    void bareUrlsEmailEscapesAndAdjacencyStillReachTheOriginalTextProducer() {
        final var source = "before https://example.test/a?b=c&d=e alice@example.test *bold* after \\*literal* [[anchor]] tail";
        final var document = new Parser().parse(source, new Parser.ParserContext(null));
        final var html = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "nofooter", "true")));
        html.visit(document);
        final var markdown = new GithubFlavoredMarkdownRenderer();
        markdown.visit(document);
        assertTrue(html.result().contains("href=\"https://example.test/a?b=c&amp;d=e\""), html.result());
        assertTrue(html.result().contains("mailto:alice@example.test"), html.result());
        assertTrue(html.result().contains("id=\"anchor\""), html.result());
        assertTrue(html.result().contains("*literal*"), html.result());
        assertTrue(markdown.result().contains("alice@example.test"), markdown.result());
    }

    @Test
    void decliningObserversStillSeeEveryOrdinaryPositionInOrder() {
        final var calls = new ArrayList<String>();
        final var registry = new ParserRegistry.Builder();
        for (final var precedence : Precedence.values()) {
            registry.inline(precedence.name(), InlineStage.QUOTES, precedence, () -> input -> {
                calls.add(precedence + ":" + input.text());
                return ParseAttempt.decline();
            });
        }
        final var parser = LiteralRunProbe.parser(new TextScanner(), registry.snapshot(), new ArrayList<>());
        final var value = "ab \u6771\u4eac";
        assertEquals(List.of(new Text(List.of(), value, Map.of())),
                parser.parseFamily(ParsingContext.lexical(value, Map.of()), Family.QUOTES, PassthroughPolicy.LITERAL));
        final var expected = new ArrayList<String>();
        for (int i = 0; i < value.length(); i++) {
            expected.add("BEFORE_BUILTINS:" + value.substring(i));
            expected.add("AFTER_BUILTINS:" + value.substring(i));
        }
        assertEquals(expected, calls);
    }

    @Test
    void opaqueZeroWidthEdgesInsideAnOtherwiseOrdinaryRunRemainVisible() {
        final var parser = LiteralRunProbe.parser(new TextScanner(), new ParserRegistry.Builder().snapshot(), new ArrayList<>());
        final var source = "abcdef";
        final var origins = new InlineSource(source, List.of(new InlineSource.OpaqueRange(0, 0, 0),
                new InlineSource.OpaqueRange(3, 3, 0), new InlineSource.OpaqueRange(6, 6, 0)));
        final var edge = new Text(List.of(), "", Map.of(InlineSource.OPAQUE_SIGNS, "0"));
        assertEquals(List.of(edge, new Text(List.of(), "abc", Map.of()), edge, new Text(List.of(), "def", Map.of()), edge),
                parser.parseFamily(ParsingContext.lexical(source, Map.of()), Family.QUOTES, origins));
    }

    @Test
    void customScannerEffectsAreNotSilentlyReplacedWithNativeRules() throws Exception {
        final var result = LiteralRunProbe.evaluate("before _notitalic_ @:?*stilltext* tail", 6);
        assertTrue(result.contains("constrained:7:_"), result);
        assertTrue(result.contains("macroName:64"), result);
        assertTrue(result.contains("macroTarget:"), result);
        assertFalse(result.contains("Style:ITALIC"), result);
    }

    @Test
    void everyGrammarCandidateAndCurrentFlagsAgreeWithFrozenActualBehavior() throws Exception {
        final var cases = List.of("", "ordinary", "before ((visible)) after (((hidden)))", "before \\*escaped* after",
                "before {name} {missing} {plus} after", "*bold* _italic_ ~sub~ ^sup^ #mark# `code`",
                "$math$ ![alt](target) [label](target)", "[.role]#mark# +raw+ ++raw++ +++raw+++",
                "before \"`double`\" '`single`' <<id,label>> [[anchor]] tail", "custom:target[*notbold*] *bold*",
                "x:?*maybe* tail *bold*", "http://example.test/a:b?x=y alice@example.test", "@:?*text* [label] tail",
                "link:target[one *two*]xref:id[title]", "`a +pass+ b` +opaque+ end", "*a*_*b*_#c#`d`",
                "*word*;_word_ &*word* >*word*", "stem:[x] footnote:[body] image:target[alt]",
                "\u6771\u4eac\ud83d\ude80*word*\u00e9\u0301", "({*_,~^$![+\"'#`<:\\", "\\https://example.test \\alice@example.test");
        final var digest = MessageDigest.getInstance("SHA-256");
        final var models = MessageDigest.getInstance("SHA-256");
        for (final var source : cases) {
            for (int mode = 0; mode < 10; mode++) {
                record(digest, models, source, mode);
            }
        }
        assertAll(
                () -> assertEquals("a0cb538318252cfd51e94447b244fa62289c2b2b48f81c83d0163023d049fbd3",
                        HexFormat.of().formatHex(models.digest()), "Frozen grammar models, excluding observer traces"),
                () -> assertEquals("b2128a56f204519ff23936ca29d690465488c8689c71c0d53a7cf2321851c498",
                        HexFormat.of().formatHex(digest.digest()), "Frozen grammar corpus output and hook trace"));
    }

    @Test
    void twentyThousandDeterministicStringsMatchActualFrozenOutputAndHookTrace() throws Exception {
        final var random = new Random(0x71a1b0a7L);
        final var pieces = List.of("a", "Z", "012", " ordinary ", "\u6771\u4eac", "\ud83d\ude80", "\u00e9\u0301", " ", "\t", "\n",
                "(", "\\", "{", "*", "_", "~", "^", "$", "!", "[", "+", "\"", "'", "#", "`", "<", ":",
                ")", "}", "]", ">", "@", ".", "/", "&", ";", "=", "%", "-", "?", "*bold*", "_i_", "`code`",
                "((term))", "[[id]]", "<<id>>", "link:x[y]", "pass:q[*q*]", "a:b[c]", "http://x.test", "a@b.test", "{name}", "{plus}");
        final var digest = MessageDigest.getInstance("SHA-256");
        final var models = MessageDigest.getInstance("SHA-256");
        for (int i = 0; i < 20_000; i++) {
            final var value = new StringBuilder("seed").append(i).append(' ');
            final int count = 1 + random.nextInt(24);
            for (int part = 0; part < count; part++) {
                value.append(pieces.get(random.nextInt(pieces.size())));
            }
            record(digest, models, value.toString(), i % 10);
        }
        assertAll(
                () -> assertEquals("93e68fdb731d3fe87748388ee7b5fc975135911a57e664cc72edc7ccb30d4a6e",
                        HexFormat.of().formatHex(models.digest()), "Frozen random models, excluding observer traces"),
                () -> assertEquals("1e1f91bd6707b51b8f704be00eef5e93f4fc861e7db82cc6fa3abf79778e5d17",
                        HexFormat.of().formatHex(digest.digest()), "Frozen seed 0x71a1b0a7 output and hook trace"));
    }

    /*
     * Goldens computed FIRST from actual nested-text-options-v1 production classes and original dependencies,
     * using unchanged LiteralRunProbe.java SHA-256 42ac7a0831fc8855382cef2ba2f29d5720813e845c51cb8275adcfe1546c67b9.
     * Grammar: 21 sources x 10 modes; random: java.util.Random seed 0x71a1b0a7L, 20,000 strings, mode i % 10.
     * Grammar SHA-256: d177761fbb37e96ec481afd250e1ca37cf805007cdda076377abdd0daf5af622.
     * Random SHA-256: ddb7fe240fd205ad42b7ab973d2925702be4d3943167aaa46787bb52f3d26636.
     * Each case writes source, decimal mode, canonical probe result (including THROWS and exact HOOKS), in order.
     * Each field is UTF-8 prefixed by its byte length as a four-byte big-endian integer; SHA-256 covers all bytes.
     * I3 intentionally adds AFTER_BUILTINS calls at disabled native-family punctuation. Exact comparison of every
     * historical/current record found only 13 grammar and 1,738 random observer-trace differences and ZERO model
     * differences. Reversing ONLY I3 in an isolated source copy restores both original full hashes exactly.
     * The expectations above incorporate that reviewed dispatch fix and the PR #291 inline compatibility fixes
     * (including backslash handling for bare URLs and shorthand references). Both corpora still check models and full traces.
     * The link label reference probe adds scanner observations in random case 3426 only, with no model changes.
     * Canonical model maps are sorted by the probe. No external classpath is needed by these tests.
     * Full per-case historical baseline/current-stage control/candidate records and provenance are retained externally
     * in .yca/outputs/literal-run-test-integration; see HANDOFF.md for reproduction and failure diagnostics.
     */
    private static void record(final MessageDigest digest, final MessageDigest models,
                               final String source, final int mode) throws Exception {
        final var result = LiteralRunProbe.evaluate(source, mode);
        for (final var field : List.of(source, Integer.toString(mode), result)) {
            final var bytes = field.getBytes(StandardCharsets.UTF_8);
            digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
            digest.update(bytes);
        }
        for (final var field : List.of(source, Integer.toString(mode), result.substring(0, result.indexOf("\nHOOKS\n")))) {
            final var bytes = field.getBytes(StandardCharsets.UTF_8);
            models.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
            models.update(bytes);
        }
    }
}

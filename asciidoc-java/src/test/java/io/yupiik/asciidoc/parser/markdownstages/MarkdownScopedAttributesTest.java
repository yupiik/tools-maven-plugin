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
package io.yupiik.asciidoc.parser.markdownstages;

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.renderer.VisitorSibling;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Java Markdown output contract; independent Ruby HTML captures document effect sequencing only. */
class MarkdownScopedAttributesTest {
    @Test
    void passCancellationIsLocalAndEffectsCommitBeforeSuppression() {
        final var renderer = renderer();
        renderer.visit(new Parser().parse("before pass:a[{missing} {counter:seq}] after\n\nnext {counter:seq}",
                new Parser.ParserContext(null)));
        assertEquals("before  after\n\nnext 2\n", renderer.result());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{missing} {counter:seq}|next 2",
            "{counter:seq} {missing}|next 2",
            "{missing} {counter:seq} {other} {counter:seq}|next 3",
            "{counter2:seq} {missing} {counter:seq}|next 3"
    })
    void everyEffectRunsOnceEvenAfterMissing(final String source, final String expected) {
        final var calls = new ArrayList<String>();
        final var renderer = new GithubFlavoredMarkdownRenderer(configuration()) {
            @Override
            public void visitAttribute(final Attribute attribute) {
                calls.add(attribute.attribute());
                super.visitAttribute(attribute);
            }
        };
        renderer.visitMacro(pass(source + "\nnext {counter:seq}", "attributes"));
        assertEquals(expected + '\n', renderer.result());
        assertEquals(expected.endsWith("3") ? 3 : 2, calls.size());
        assertEquals("counter:seq", calls.get(calls.size() - 1));
    }

    @Test
    void opaqueLfAndReferencesDoNotParticipateInTheEnclosingInvocation() {
        final var renderer = renderer();
        renderer.visitMacro(pass("before +{counter:seq}\nhidden+ {missing}\nlast {counter:seq}", "attributes,macros"));
        assertEquals("last 1\n", renderer.result());
    }

    @Test
    void survivingOpaqueRangesAreRebasedWithoutSearchingGeneratedPluses() {
        final var renderer = new GithubFlavoredMarkdownRenderer(configuration().setAttributes(Map.of(
                "attribute-missing", "drop-line", "generated", "+{counter:seq}+")));
        renderer.visitMacro(pass("gone {missing}\n{generated} +{missing}\n<&>+ {counter:seq}", "attributes,macros"));
        assertEquals("+{counter:seq}+ {missing}\n&lt;&amp;&gt; 1\n", renderer.result());
    }

    @Test
    void generatedLfControlsCancellationAndAllCallbacksFinishFirst() {
        final var renderer = new GithubFlavoredMarkdownRenderer(configuration().setAttributes(Map.of(
                "attribute-missing", "drop-line", "value", "X\nY")));
        renderer.visitMacro(pass("before {value} {missing} {counter:seq}\nlast", "attributes"));
        renderer.visitMacro(pass("\nbefore {missing} {value} {counter:seq}\nlast", "attributes"));
        assertEquals("before X\nlast\nY 2\nlast\n", renderer.result());
    }

    @Test
    void noReplacementRescanningAndEmptyIsDefined() {
        final var renderer = new GithubFlavoredMarkdownRenderer(configuration().setAttributes(Map.of(
                "attribute-missing", "drop-line", "value", "{missing} {counter:seq}", "empty", "")));
        renderer.visitMacro(pass("a {empty} {value}", "attributes"));
        renderer.visitMacro(pass(" next {counter:seq}", "attributes"));
        assertEquals("a  {missing} {counter:seq} next 1\n", renderer.result());
    }

    @Test
    void escapedReferencesAndNestedBracesRetainSurroundingText() {
        final var renderer = renderer();
        renderer.visitMacro(pass("\\{missing} {missing\\} {{counter:seq}}", "attributes"));
        assertEquals("{missing} {missing} {1}\n", renderer.result());
    }

    @Test
    void sourcePositionPolicyAndUnsetWinOverLaterValuesAndDefaults() {
        final var renderer = renderer();
        renderer.visit(new Parser().parse(":attribute-missing: drop-line\n\nbefore pass:a[{missing} {counter:seq}] after\n\n" +
                ":attribute-missing: skip\n\nnext pass:a[{missing} {counter:seq}]", new Parser.ParserContext(null)));
        assertEquals("before  after\n\nnext {missing} 2\n", renderer.result());
        renderer.visit(new Parser(Map.of("attribute-missing", "drop-line")).parse(
                ":attribute-missing!:\n\nbefore pass:a[{missing}] after", new Parser.ParserContext(null)));
        assertEquals("before {missing} after\n", renderer.result());
    }

    @Test
    void ordinaryFallbackUnsetAndImagesdirProjectionRemainIntact() {
        final var renderer = new GithubFlavoredMarkdownRenderer(configuration().setAttributes(Map.of(
                "noheader", "true", "value", "fallback", "imagesdir", "fallback-images")));
        renderer.visitMacro(pass("{value} {absent} image:a.png[]", "attributes,macros"));
        assertEquals("fallback {absent} ![a](fallback-images/a.png)\n", renderer.result());
        renderer.visit(new Parser().parse(":imagesdir: first\n:value: first\n:picture: image:a.png[]\n\npass:a,m[{value} {picture}]\n\n" +
                ":imagesdir: second\n:value!:\n:picture: image:b.png[]\n\npass:a,m[{value} {picture}]", new Parser.ParserContext(null)));
        assertEquals("first ![a](first/a.png)\n\n{value} ![b](second/b.png)\n", renderer.result());
    }

    @Test
    void orderedSelectedFamiliesAndDefaultPassHaveNoImplicitEffects() {
        final var renderer = renderer();
        renderer.visitMacro(pass("*{missing} {counter:seq}\nlast*", "quotes,attributes"));
        renderer.visitMacro(pass(" next {counter:seq}", "attributes"));
        assertEquals("last* next 2\n", renderer.result());
        final var raw = renderer();
        raw.visitMacro(new Macro("pass", "{missing} {counter:seq} +raw+", Map.of(), true));
        raw.visitMacro(pass(" next {counter:seq}", "attributes"));
        assertEquals("{missing} {counter:seq} +raw+ next 1\n", raw.result());
    }

    @Test
    void attributeStageUsesTheInjectedScanner() {
        final var calls = new ArrayList<String>();
        final var scanner = new TextScanner() {
            @Override
            public AttributeReference nextAttributeReference(final String text, final int from) {
                calls.add(text);
                return super.nextAttributeReference(text, from);
            }
        };
        final var renderer = new GithubFlavoredMarkdownRenderer(configuration(), new VisitorSibling(), scanner) { };
        renderer.visitMacro(pass("{missing} {counter:seq}", "attributes"));
        renderer.visitMacro(pass("next {counter:seq}", "attributes"));
        assertEquals("next 2\n", renderer.result());
        assertTrue(calls.contains("{missing} {counter:seq}"));
    }

    @Test
    void separateInvocationsDoNotCancelOneAnother() {
        final var renderer = renderer();
        renderer.visitMacro(pass("left {counter:seq}", "attributes"));
        renderer.visitMacro(pass("{missing} {counter:seq}", "attributes"));
        renderer.visitMacro(pass(" right {counter:seq}", "attributes"));
        assertEquals("left 1 right 3\n", renderer.result());
    }

    @Test
    void reductionRetainsRealEmptyAndTrailingLinesButNotCancelledLines() {
        final var renderer = renderer();
        renderer.visitMacro(pass("BEGIN\n", ""));
        renderer.visitMacro(pass("{missing} {counter:x}\n\nkeep {counter:x}\n{missing} {counter:x}\n", "attributes"));
        renderer.visitMacro(pass("\nEND {counter:x}", "attributes"));
        assertEquals("BEGIN\n\nkeep 2\n\nEND 4\n", renderer.result());
    }

    @Test
    void macrosThenAttributesKeepsGeneratedLfInTheAttributeInvocation() {
        final var renderer = new GithubFlavoredMarkdownRenderer(configuration().setAttributes(Map.of(
                "attribute-missing", "drop-line", "value", "X\nY")));
        renderer.visitMacro(pass("kbd:[K] {value} {missing} {counter:x}\nlast {counter:x}", "macros,attributes"));
        assertEquals("<kbd>K</kbd> X\nlast 2\n", renderer.result());
    }

    private static Macro pass(final String source, final String families) {
        return new Macro("pass", source, Map.of(Parser.PASS_SUBS_OPTION, families), true);
    }

    private static GithubFlavoredMarkdownRenderer renderer() {
        return new GithubFlavoredMarkdownRenderer(configuration());
    }

    private static GithubFlavoredMarkdownRenderer.Configuration configuration() {
        return new GithubFlavoredMarkdownRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "attribute-missing", "drop-line"));
    }
}

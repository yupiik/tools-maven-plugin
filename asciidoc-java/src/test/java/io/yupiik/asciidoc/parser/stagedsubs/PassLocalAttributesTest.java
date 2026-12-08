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
package io.yupiik.asciidoc.parser.stagedsubs;

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PassLocalAttributesTest {
    @Test
    void passLocalMissingDoesNotCancelItsEnclosingParagraphAndCounterCommits() {
        final var renderer = renderer();
        renderer.visit(new Parser().parse("before pass:attributes[{missing} {counter:seq}] after\n\nnext {counter:seq}",
                new Parser.ParserContext(null)));
        assertEquals(" <div class=\"paragraph\">\n <p>before  after</p>\n </div>\n" +
                " <div class=\"paragraph\">\n <p>next 2</p>\n </div>\n", renderer.result());
    }

    @Test
    void cancelledLineStillDispatchesEveryCounterExactlyOnce() {
        final var calls = new AtomicInteger();
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration()) {
            @Override
            public void visitAttribute(final Attribute element) {
                calls.incrementAndGet();
                super.visitAttribute(element);
            }
        };
        renderer.visitMacro(pass("{missing} {counter:seq} {other} {counter:seq}", "attributes"));
        renderer.visitMacro(pass("next {counter:seq}", "attributes"));
        assertEquals("next 3", renderer.result());
        assertEquals(3, calls.get());
    }

    @Test
    void opaqueRangeDoesNotSplitTheCancellationScopeOrRunCounters() {
        final var renderer = renderer();
        renderer.visitMacro(pass("before +{counter:seq}\nhidden+ {missing}\nlast {counter:seq}", "attributes,macros"));
        assertEquals("last 1", renderer.result());
    }

    @Test
    void cancellationAfterQuotesDoesNotBalanceOrReconstructWrappers() {
        final var renderer = renderer();
        renderer.visitMacro(pass("*{missing} {counter:seq}\nlast*", "quotes,attributes"));
        renderer.visitMacro(pass(" next {counter:seq}", "attributes"));
        assertEquals("last</strong> next 2", renderer.result());
    }

    @Test
    void replacementReferencesAreNotRescannedAndEmptyIsDefined() {
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration().setAttributes(Map.of(
                "attribute-missing", "drop-line", "value", "{missing} {counter:seq}", "empty", "")));
        renderer.visitMacro(pass("a {empty} {value}", "attributes"));
        renderer.visitMacro(pass(" next {counter:seq}", "attributes"));
        assertEquals("a  {missing} {counter:seq} next 1", renderer.result());
    }

    @Test
    void generatedLineFeedsSplitTheStageOutputNotTheOriginalSource() {
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration().setAttributes(Map.of(
                "attribute-missing", "drop-line", "value", "X\nY")));
        renderer.visitMacro(pass("before {value} {missing} {counter:seq}\nlast", "attributes"));
        renderer.visitMacro(pass("\nbefore {missing} {value} {counter:seq}\nlast", "attributes"));
        assertEquals("before X\nlast\nY 2\nlast", renderer.result());
    }

    @Test
    void sourcePositionPolicySurvivesLaterDocumentEntries() {
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration().setAttributes(Map.of("noheader", "true")));
        renderer.visit(new Parser().parse(":attribute-missing: drop-line\n\nbefore pass:a[{missing} {counter:seq}] after\n\n" +
                ":attribute-missing: skip\n\nnext pass:a[{missing} {counter:seq}]", new Parser.ParserContext(null)));
        assertEquals(" <div class=\"paragraph\">\n <p>before  after</p>\n </div>\n" +
                " <div class=\"paragraph\">\n <p>next {missing} 2</p>\n </div>\n", renderer.result());
    }

    @Test
    void explicitPolicyUnsetDoesNotResurrectTheParserDefault() {
        final var renderer = renderer();
        renderer.visit(new Parser(Map.of("attribute-missing", "drop-line")).parse(
                ":attribute-missing!:\n\nbefore pass:a[{missing}] after", new Parser.ParserContext(null)));
        assertEquals(" <div class=\"paragraph\">\n <p>before {missing} after</p>\n </div>\n", renderer.result());
    }

    @Test
    void independentRenderersDoNotShareCounterEffects() {
        final var first = renderer();
        final var second = renderer();
        final var macro = pass("{missing} {counter:seq}\nnext {counter:seq}", "attributes");
        first.visitMacro(macro);
        second.visitMacro(macro);
        assertEquals("next 2", first.result());
        assertEquals(first.result(), second.result());
    }

    private static Macro pass(final String source, final String families) {
        return new Macro("pass", source, Map.of(Parser.PASS_SUBS_OPTION, families), true);
    }

    private static AsciidoctorLikeHtmlRenderer renderer() {
        return new AsciidoctorLikeHtmlRenderer(configuration());
    }

    private static AsciidoctorLikeHtmlRenderer.Configuration configuration() {
        return new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "attribute-missing", "drop-line"));
    }
}

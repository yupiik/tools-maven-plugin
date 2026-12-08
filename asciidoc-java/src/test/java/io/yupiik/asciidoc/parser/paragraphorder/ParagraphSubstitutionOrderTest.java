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
package io.yupiik.asciidoc.parser.paragraphorder;

import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Ruby 2.0.26 substitution-order regressions, including protected negative boundaries.
 * Expectations are independently asserted by the Ruby script retained in
 * .yca/outputs/paragraph-substitution-order/verify.rb.
 * HTML assertions use this renderer's serialization, without comparator normalization.
 */
class ParagraphSubstitutionOrderTest {
    private static final String DASH = "&thinsp;&mdash;&thinsp;";

    @Test
    void replacementConsumesPhysicalLfBeforeExplicitHardbreakRecognition() {
        assertParagraph("-- Come here! -- I said. +\n-- What is it? -- replied Lance.",
                DASH + "Come here!" + DASH + "I said. +" + DASH + "What is it?" + DASH + "replied Lance.");
    }

    @Test
    void consumedBoundaryDoesNotDependOnNavigationFixtureWords() {
        assertParagraph("Alpha +\n-- Beta.", "Alpha +" + DASH + "Beta.");
    }

    @Test
    void replacementCanConsumeTheLfOnItsOtherSide() {
        assertParagraph("Alpha --\nBeta.", "Alpha" + DASH + "Beta.");
    }

    @Test
    void consumedBoundaryIsNotAnImplicitHardbreakEither() {
        assertParagraph("[%hardbreaks]\nAlpha\n-- Beta.", "Alpha" + DASH + "Beta.");
    }

    @Test
    void quoteMarkupPreventsTheApparentStartOfTextReplacement() {
        assertParagraph("Alpha +\n*-- Beta.*", "Alpha<br>\n<strong>-- Beta.</strong>");
    }

    @Test
    void codeMarkupPreventsTheApparentStartOfTextReplacement() {
        assertParagraph("Alpha +\n`-- Beta.`", "Alpha<br>\n<code>-- Beta.</code>");
    }

    @Test
    void rawPassIsNotAReplacementCandidate() {
        assertParagraph("Alpha +\npass:[-- Beta.]", "Alpha<br>\n-- Beta.");
    }

    @Test
    void plusPassIsNotAReplacementCandidate() {
        assertParagraph("Alpha +\n+-- Beta.+", "Alpha<br>\n-- Beta.");
    }

    @Test
    void escapedReplacementDoesNotConsumeThePrecedingLf() {
        assertParagraph("Alpha +\n\\-- Beta.", "Alpha<br>\n-- Beta.");
    }

    @Test
    void disabledMacrosLeavePassSyntaxLiteral() {
        assertParagraph("[subs=\"normal,-macros\"]\nAlpha +\npass:[-- Beta.]", "Alpha<br>\npass:[-- Beta.]");
    }

    @Test
    void consumedAndSurvivingPhysicalBoundariesKeepIndependentIdentities() {
        assertParagraph("A --\nB +\nC", "A" + DASH + "B<br>\nC");
        assertParagraph("[%hardbreaks]\nAlpha +\n-- Beta.\nGamma", "Alpha +" + DASH + "Beta.<br>\nGamma");
    }

    @Test
    void quoteEdgesAreNotReplacementEndAnchorsEither() {
        assertParagraph("*A --* B", "<strong>A --</strong> B");
        assertParagraph("A *-- B*", "A <strong>-- B</strong>");
    }

    @Test
    void protectedLineDoesNotHideTheFollowingPhysicalBoundary() {
        assertParagraph("Alpha +\npass:[-- Beta.]\nGamma", "Alpha<br>\n-- Beta.\nGamma");
    }

    @Test
    void terminalExplicitBreakIsRecognizedAfterReplacements() {
        assertParagraph("Alpha +", "Alpha<br>\n");
    }

    @Test
    void attributeGeneratedReplacementRetainsThePhysicalLfIdentity() {
        assertParagraph(":dash: -- Beta.\n\nAlpha +\n{dash}", "Alpha +" + DASH + "Beta.");
    }

    @Test
    void stagingDoesNotEvaluateEarlyAttributeCountersSpeculatively() {
        assertParagraph("Alpha {counter:n} +\n-- Beta {counter:n}.", "Alpha 1 +" + DASH + "Beta 2.");
    }

    private void assertParagraph(final String source, final String content) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(new Parser().parse(source, new Parser.ParserContext(null)));
        assertEquals(" <div class=\"paragraph\">\n <p>" + content + "</p>\n </div>\n", renderer.result(), source);
    }
}

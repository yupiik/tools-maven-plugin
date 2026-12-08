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
package io.yupiik.asciidoc.parser.normalscope;

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;

class NormalScopeTest {
    @Test
    void rubyMissingBeforeCounter() {
        assertEquals(paragraph("") + paragraph("next 2"), render("{missing} {counter:seq}\n\nnext {counter:seq}"));
    }

    @Test
    void rubyCounterBeforeMissing() {
        assertEquals(paragraph("") + paragraph("next 2"), render("{counter:seq} {missing}\n\nnext {counter:seq}"));
    }

    @Test
    void rubyOuterAttributesCompleteBeforePassRestoration() {
        assertEquals(paragraph("2 then 1") + paragraph("next 3"),
                render("pass:attributes[{counter:seq}] then {counter:seq}\n\nnext {counter:seq}"));
    }

    @Test
    void rubyCancelledOuterLineDoesNotRestorePassCounter() {
        assertEquals(paragraph("") + paragraph("next 2"),
                render("{missing} pass:attributes[{counter:seq}] {counter:seq}\n\nnext {counter:seq}"));
    }

    @Test
    void rubyQuoteEdgesAreNotRebalancedAfterCancellation() {
        assertEquals(paragraph("after</strong>"), render("*before {missing}\nafter*"));
    }

    @Test
    void rubyCodeDoesNotHideOrdinaryCounter() {
        assertEquals(paragraph("<code>1</code> 2") + paragraph("next 3"),
                render("`{counter:seq}` {counter:seq}\n\nnext {counter:seq}"));
    }

    @Test
    void hiddenPassLfDoesNotSplitTheOuterLine() {
        assertEquals(paragraph("last 2"), render("before +{counter:seq}\nhidden+ {missing} {counter:seq}\nlast {counter:seq}"));
    }

    @Test
    void generatedLfSplitsCancellationOutput() {
        assertEquals(paragraph("before X\nlast 2"), render("before {value} {missing} {counter:seq}\nlast {counter:seq}", Map.of("value", "X\nY")));
        assertEquals(paragraph("Y 1\nlast 2"), render("before {missing} {value} {counter:seq}\nlast {counter:seq}", Map.of("value", "X\nY")));
    }

    @Test
    void replacementsAreNotScannedAgain() {
        assertEquals(paragraph("{counter:seq} {missing} 1"),
                render("{value} {counter:seq}", Map.of("value", "{counter:seq} {missing}")));
    }

    @Test
    void explicitOrderedAttributesThenQuotes() {
        assertEquals(paragraph("<strong>bold</strong>"), render("[subs=\"attributes,quotes\"]\n{value}", Map.of("value", "*bold*")));
        assertEquals(paragraph("*bold*"), render("[subs=\"quotes,attributes\"]\n{value}", Map.of("value", "*bold*")));
        assertEquals(paragraph("*bold* {missing}"), render("[subs=none]\n*bold* {missing}"));
    }

    @Test
    void callbacksCommitOnceEvenOnCancelledOutput() {
        final var calls = new AtomicInteger();
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration(Map.of())) {
            @Override
            public void visitAttribute(final Attribute element) {
                calls.incrementAndGet();
                super.visitAttribute(element);
            }
        };
        renderer.visit(new Parser().parse("{missing} pass:a[{counter:seq}] {counter:seq} {counter:seq}\n\nnext {counter:seq}", new Parser.ParserContext(null)));
        assertEquals(paragraph("") + paragraph("next 3"), renderer.result());
        assertEquals(3, calls.get());
    }

    @Test
    void ordinaryAstEqualityAndListenerIdentityRemainIntact() {
        final var origins = new IdentityHashMap<Element, SourceSpan>();
        final var document = new Parser().parse("*bold* {counter:seq}", new Parser.ParserContext(null, origins::put));
        final var element = document.body().children().get(0);
        assertNotNull(origins.get(element));
        assertEquals("*bold* {counter:seq}", origins.get(element).source());
        final var paragraph = (Paragraph) element;
        assertEquals(new Text(java.util.List.of(Text.Style.BOLD), "bold", Map.of()), paragraph.children().get(0));
        assertEquals(Map.of(), paragraph.options());
        assertEquals(Map.of().hashCode(), paragraph.options().hashCode());
        final var program = NormalSubstitutionProgram.from(paragraph.options());
        assertNotNull(program);
        assertSame(program, NormalSubstitutionProgram.from(NormalSubstitutionProgram.project(Map.of("nowrap", "true"), paragraph.options())));
        final var first = new AsciidoctorLikeHtmlRenderer(configuration(Map.of()));
        final var second = new AsciidoctorLikeHtmlRenderer(configuration(Map.of()));
        first.visit(document);
        second.visit(document);
        assertEquals(paragraph("<strong>bold</strong> 1"), first.result());
        assertEquals(first.result(), second.result());
    }

    @Test
    void sourcePositionPolicyAndExplicitUnsetAreRetained() {
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration(Map.of()));
        renderer.visit(new Parser().parse(":attribute-missing: drop-line\n\n{missing} {counter:seq}\n\n" +
                ":attribute-missing: skip\n\n{missing} {counter:seq}", new Parser.ParserContext(null)));
        assertEquals(paragraph("") + paragraph("{missing} 2"), renderer.result());
        final var unset = new AsciidoctorLikeHtmlRenderer(configuration(Map.of()));
        unset.visit(new Parser(Map.of("attribute-missing", "drop-line")).parse(":attribute-missing!:\n\nbefore pass:a[{missing}] {counter:seq}", new Parser.ParserContext(null)));
        assertEquals(paragraph("before {missing} 1"), unset.result());
    }

    @Test
    void ordinaryLinkFieldsParticipateBeforePassRestoration() {
        assertEquals(paragraph("<a href=\"https://example.org/1\">label 2</a> 3") + paragraph("next 4"),
                render("link:https://example.org/{counter:seq}[label {counter:seq}] pass:a[{counter:seq}]\n\nnext {counter:seq}"));
        assertEquals(paragraph("") + paragraph("next 2"),
                render("link:https://example.org/{missing}[label {counter:seq}] pass:a[{counter:seq}]\n\nnext {counter:seq}"));
    }

    @Test
    void allOuterLinesCompleteBeforeAnySurvivingSlot() {
        assertEquals(paragraph("3 1\n4 2"), render("pass:a[{counter:seq}] {counter:seq}\npass:a[{counter:seq}] {counter:seq}"));
    }

    @Test
    void missingInCodeAndEscapedReferencesRespectTheSameInvocation() {
        assertEquals(paragraph("keep {missing} 1\nlast 3"),
                render("keep \\{missing} {counter:seq}\n`{missing}` {counter:seq}\nlast {counter:seq}"));
    }

    @Test
    void originalSlotsRemainOpaqueInsideQuoteAndLinkLabels() {
        assertEquals(paragraph("<strong>2 then 1</strong>"), render("*pass:a[{counter:seq}] then {counter:seq}*"));
        assertEquals(paragraph("<a href=\"https://example.org\">{missing}</a> 1"),
                render("link:https://example.org[+{missing}+] {counter:seq}"));
    }

    @Test
    void quoteOptionAttributesAreTheirOwnEarlierInvocation() {
        assertEquals(paragraph("first 2 <strong class=\"1\">bold</strong>") + paragraph("next 3"),
                render("first {counter:seq} [.{counter:seq}]*bold*\n\nnext {counter:seq}"));
        assertEquals(paragraph("<strong>bold</strong> 1"), render("[.{missing}]*bold* {counter:seq}"));
        assertEquals(paragraph("<code class=\"1\">code</code> 2"), render("[.{counter:seq}]`code` {counter:seq}"));
    }

    @Test
    void counterOrderDoesNotRequireTheDropLinePolicy() {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(new Parser().parse("pass:a[{counter:seq}] then {counter:seq}", new Parser.ParserContext(null)));
        assertEquals(paragraph("2 then 1"), renderer.result());
    }

    @Test
    void nonInlineSubstitutionNamesDoNotIntroduceAParseFailure() {
        assertDoesNotThrow(() -> new Parser().parse("[subs=verbatim]\nparagraph", new Parser.ParserContext(null)));
    }

    private static String render(final String source) {
        return render(source, Map.of());
    }

    private static String render(final String source, final Map<String, String> attributes) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration(attributes));
        renderer.visit(new Parser().parse(source, new Parser.ParserContext(null)));
        return renderer.result();
    }

    private static AsciidoctorLikeHtmlRenderer.Configuration configuration(final Map<String, String> attributes) {
        final var options = new java.util.HashMap<>(attributes);
        options.put("noheader", "true");
        options.put("attribute-missing", "drop-line");
        return new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(options);
    }

    private static String paragraph(final String value) {
        return " <div class=\"paragraph\">\n <p>" + value + "</p>\n </div>\n";
    }
}

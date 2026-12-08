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
package io.yupiik.asciidoc.parser.markdownnormal;

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class MarkdownNormalProgramTest {
    @Test
    void missingBeforeCounterCommitsTheCounter() {
        assertEquals("next 2\n", render("{missing} {counter:seq}\n\nnext {counter:seq}"));
    }

    @Test
    void counterBeforeMissingCommitsTheCounter() {
        assertEquals("next 2\n", render("{counter:seq} {missing}\n\nnext {counter:seq}"));
    }

    @Test
    void outerEffectsCompleteBeforePassEffects() {
        assertEquals("2 then 1\n\nnext 3\n", render("pass:a[{counter:seq}] then {counter:seq}\n\nnext {counter:seq}"));
        final var renderer = new GithubFlavoredMarkdownRenderer(configuration(Map.of("attribute-missing", "skip")));
        renderer.visit(parse("pass:a[{counter:seq}] then {counter:seq}"));
        assertEquals("2 then 1\n", renderer.result());
    }

    @Test
    void cancelledSlotsAreNeverExecuted() {
        assertEquals("next 2\n", render("{missing} pass:a[{counter:seq}] {counter:seq}\n\nnext {counter:seq}"));
    }

    @Test
    void allOuterLinesExecuteBeforeAnySlot() {
        assertEquals("3 1\n4 2\n", render("pass:a[{counter:seq}] {counter:seq}\npass:a[{counter:seq}] {counter:seq}"));
    }

    @Test
    void generatedLfParticipatesInCancellation() {
        assertEquals("before X\nlast 2\n", render("before {value} {missing} {counter:seq}\nlast {counter:seq}", Map.of("value", "X\nY")));
        assertEquals("Y 1\nlast 2\n", render("before {missing} {value} {counter:seq}\nlast {counter:seq}", Map.of("value", "X\nY")));
    }

    @Test
    void opaqueLfDoesNotSplitTheOuterInvocation() {
        assertEquals("last 2\n", render("before +{counter:seq}\nhidden+ {missing} {counter:seq}\nlast {counter:seq}"));
    }

    @Test
    void survivingOpaqueRangesAndGeneratedPlusesAreNotRescanned() {
        assertEquals("{missing} +{missing}+ 1\n", render("+{missing}+ {value} {counter:seq}", Map.of("value", "+{missing}+")));
        assertEquals("{counter:seq} {missing} 1\n", render("{value} {counter:seq}", Map.of("value", "{counter:seq} {missing}")));
    }

    @Test
    void explicitOrderedFamiliesSerializeMarkdownNotHtml() {
        assertEquals("**bold**\n", render("[subs=\"attributes,quotes\"]\n{value}", Map.of("value", "*bold*")));
        assertEquals("\\*bold\\*\n", render("[subs=\"quotes,attributes\"]\n{value}", Map.of("value", "*bold*")));
        assertEquals("\\*bold\\* {missing}\n", render("[subs=none]\n*bold* {missing}"));
    }

    @Test
    void cancelledQuoteEdgesAreNotRebalanced() {
        assertEquals("after**\n", render("*before {missing}\nafter*"));
    }

    @Test
    void codeFieldsParticipateInOuterEffects() {
        assertEquals("`1` 2\n\nnext 3\n", render("`{counter:seq}` {counter:seq}\n\nnext {counter:seq}"));
        assertEquals("keep {missing} 1\nlast 3\n", render("keep \\{missing} {counter:seq}\n`{missing}` {counter:seq}\nlast {counter:seq}"));
    }

    @Test
    void codeDelimitersAreSizedFromActualOnceRenderedContent() {
        assertEquals("`` `tick` `` 1\n", render("`{value}` {counter:seq}", Map.of("value", "`tick`")));
    }

    @Test
    void sourceEntitiesStayVerbatimAndOnlyMarkdownMarkupIsEscaped() {
        assertEquals("&lt;x&gt; &amp; &amp;lt; 1\n", render("<x> & &lt; {counter:seq}"));
        assertEquals("`<x> &` 1\n", render("`<x> &` {counter:seq}"));
        assertEquals("\\<generated> \\*literal\\* 1\n", render("{value} {counter:seq}", Map.of("value", "<generated> *literal*")));
        assertEquals("\\<x> & &lt;\n", render("[subs=none]\n<x> & &lt;"));
    }

    @Test
    void replacementsEncodeOnlyGeneratedCharacters() {
        assertEquals("&lt;x&gt; \u00a9 1\n", render("<x> (C) {counter:seq}"));
    }

    @Test
    void ordinaryLinkFieldsExecuteBeforePassRestoration() {
        assertEquals("[label 2](https://example.org/1) 3\n\nnext 4\n", render("link:https://example.org/{counter:seq}[label {counter:seq}] pass:a[{counter:seq}]\n\nnext {counter:seq}"));
        assertEquals("next 2\n", render("link:https://example.org/{missing}[label {counter:seq}] pass:a[{counter:seq}]\n\nnext {counter:seq}"));
    }

    @Test
    void opaqueSlotsSurviveInQuoteAndRawLinkLabels() {
        assertEquals("**2 then 1**\n", render("*pass:a[{counter:seq}] then {counter:seq}*"));
        assertEquals("[{missing}](https://example.org) 1\n", render("link:https://example.org[+{missing}+] {counter:seq}"));
    }

    @Test
    void sourcePositionPolicyAndUnsetOverrideConfiguration() {
        assertEquals("{missing} 2\n", render(":attribute-missing: drop-line\n\n{missing} {counter:seq}\n\n:attribute-missing: skip\n\n{missing} {counter:seq}"));
        final var renderer = new GithubFlavoredMarkdownRenderer(configuration(Map.of()));
        renderer.visit(new Parser(Map.of("attribute-missing", "drop-line")).parse(":attribute-missing!:\n\nbefore pass:a[{missing}] {counter:seq}", new Parser.ParserContext(null)));
        assertEquals("before {missing} 1\n", renderer.result());
    }

    @Test
    void sourcePositionOrdinaryAndPassValuesAreNotFinalDocumentValues() {
        assertEquals("old old 1\n\nnew new 2\n", render(":name: old\n\n{name} pass:a[{name}] {counter:seq}\n\n:name: new\n\n{name} pass:a[{name}] {counter:seq}"));
    }

    @Test
    void quoteOptionEffectsRunBeforeBodyEffectsWithoutReplayingAttributes() {
        assertEquals("first 2 **bold**\n\nnext 3\n", render("first {counter:seq} [.{counter:seq}]*bold*\n\nnext {counter:seq}"));
    }

    @Test
    void directParsedParagraphUsesTheSameRealPath() {
        final var document = parse("pass:a[{counter:seq}] then {counter:seq}");
        final var paragraph = (Paragraph) document.body().children().get(0);
        assertNotNull(NormalSubstitutionProgram.from(paragraph.options()));
        final var renderer = new GithubFlavoredMarkdownRenderer(configuration(Map.of()));
        renderer.visitParagraph(paragraph);
        assertEquals("2 then 1\n", renderer.result());
    }

    @Test
    void listParagraphCarriersAreNotUnwrappedAway() {
        assertEquals("- 2 then 1\n\nnext 3\n", render("* pass:a[{counter:seq}] then {counter:seq}\n\nnext {counter:seq}"));
    }

    @Test
    void descriptionEntriesRetainIndependentInvocations() {
        assertEquals("**term**\\\n2 then 1\n\n**term**\\\n4 then 3\n\nnext 5\n", render("term:: pass:a[{counter:seq}] then {counter:seq}\nterm:: pass:a[{counter:seq}] then {counter:seq}\n\nnext {counter:seq}"));
    }

    @Test
    void hooksDispatchOnceAndCancelledSlotsHaveNoHook() {
        final var calls = new ArrayList<String>();
        final var renderer = new GithubFlavoredMarkdownRenderer(configuration(Map.of())) {
            @Override
            public void visitAttribute(final Attribute attribute) {
                calls.add(attribute.attribute());
                super.visitAttribute(attribute);
            }

            @Override
            public void visitMacro(final Macro macro) {
                calls.add("macro:" + macro.name());
                super.visitMacro(macro);
            }
        };
        renderer.visit(parse("{missing} pass:a[{counter:seq}] {counter:seq}\n\npass:a[{counter:seq}] then {counter:seq}\n\nnext {counter:seq}"));
        assertEquals("3 then 2\n\nnext 4\n", renderer.result());
        assertEquals(List.of("counter:seq", "counter:seq", "macro:pass", "counter:seq", "counter:seq"), calls);
        assertEquals(renderer.result(), renderer.result());
        assertEquals(5, calls.size());
    }

    @Test
    void hookBytesAreCapturedWithoutReparsingOrStripping() {
        final var renderer = new GithubFlavoredMarkdownRenderer(configuration(Map.of())) {
            @Override
            public void visitAttribute(final Attribute attribute) {
                super.visitAttribute(attribute);
                builder.append(" *hook* ");
            }
        };
        renderer.visit(parse("before {counter:seq} after"));
        assertEquals("before 1 \\*hook\\*  after\n", renderer.result());
    }

    @Test
    void reusedAndIndependentRenderersNeverShareProgramEffects() {
        final var document = parse("pass:a[{counter:seq}] then {counter:seq}\n\nnext {counter:seq}");
        final var first = new GithubFlavoredMarkdownRenderer(configuration(Map.of()));
        final var second = new GithubFlavoredMarkdownRenderer(configuration(Map.of()));
        first.visit(document);
        assertEquals("2 then 1\n\nnext 3\n", first.result());
        first.visit(document);
        second.visit(document);
        assertEquals("2 then 1\n\nnext 3\n", first.result());
        assertEquals(first.result(), second.result());
    }

    @Test
    void intrinsicValuesAndExplicitUnsetsUseTheRetainedContext() {
        assertEquals("leftright 1\n", render("left{empty}right {counter:seq}"));
        assertEquals("next 2\n", render(":empty!:\n\nleft{empty}right {counter:seq}\n\nnext {counter:seq}"));
    }

    @Test
    void passCancellationRemainsLocalAndCommitsSilentEffects() {
        assertEquals("before  after 1\n\nnext 3\n", render("before pass:a[{missing} {counter2:seq}] after {counter:seq}\n\nnext {counter:seq}"));
    }

    @Test
    void ordinaryCancellationCommitsSilentAndVisibleEffects() {
        assertEquals("next 3\n", render("{missing} {counter2:seq} {counter:seq}\n\nnext {counter:seq}"));
    }

    @Test
    void nestedQuotesAndCodeHaveMarkdownDelimiters() {
        assertEquals("**bold *italic* `code`** 1\n", render("*bold _italic_ `code`* {counter:seq}"));
    }

    @Test
    void cancelledCodeOpeningDoesNotEscapeSurvivingCodeSource() {
        assertEquals("after*`\n", render("prefix `before {missing}\nafter*`"));
    }

    @Test
    void explicitNoneHasNoCounterEffects() {
        assertEquals("{counter:seq} {missing}\n\nnext 1\n", render("[subs=none]\n{counter:seq} {missing}\n\nnext {counter:seq}"));
    }

    @Test
    void paragraphEnvelopeIsRetained() {
        assertEquals("<a id=\"sample\"></a>\n**Caption**\n\n2 then 1\n", render(".Caption\n[#sample]\npass:a[{counter:seq}] then {counter:seq}"));
    }

    @Test
    void contextIndexAndGluingReadsNeverExecuteTheProgram() {
        final var calls = new ArrayList<String>();
        final var document = parse("pass:a[{counter:seq}] then {counter:seq}");
        final var paragraph = (Paragraph) document.body().children().get(0);
        final var renderer = new GithubFlavoredMarkdownRenderer(configuration(Map.of())) {
            @Override
            public void visitAttribute(final Attribute attribute) {
                calls.add(attribute.attribute());
                super.visitAttribute(attribute);
            }

            private void preview(final Document value, final Paragraph element) {
                state.visit(value);
                state.visitBody(value.body());
                context().attribute("seq");
                startsGlued(element);
            }
        };
        renderer.preview(document, paragraph);
        assertEquals(List.of(), calls);
        assertEquals("\n", renderer.result());
        renderer.visit(document);
        assertEquals("2 then 1\n", renderer.result());
        assertEquals(List.of("counter:seq", "counter:seq"), calls);
    }

    @Test
    void quoteFlankingUsesActualMarkdownBytesWithoutReevaluatingEffects() {
        assertEquals("<strong>[label](https://example.org)</strong>now 1\n", render("**link:https://example.org[label]**now {counter:seq}"));
        assertEquals("before  **word**  after 1\n", render("before *{value}* after {counter:seq}", Map.of("value", " word ")));
        assertEquals("next 2\n", render("*{counter2:seq}*\n\nnext {counter:seq}"));
    }

    @Test
    void projectedInlineOptionsKeepTheSameInvocationWithoutReplayingTheAst() {
        final var parsed = (Paragraph) parse("pass:a[{counter:seq}] then {counter:seq}").body().children().get(0);
        final var projected = new Text(List.of(), "unchanged ordinary AST", NormalSubstitutionProgram.project(Map.of(), parsed.options()));
        final var renderer = new GithubFlavoredMarkdownRenderer(configuration(Map.of()));
        renderer.visitText(projected);
        assertEquals("2 then 1\n", renderer.result());
        assertEquals("unchanged ordinary AST", projected.value());
    }

    private static Document parse(final String source) {
        return new Parser().parse(source, new Parser.ParserContext(null));
    }

    private static String render(final String source) {
        return render(source, Map.of());
    }

    private static String render(final String source, final Map<String, String> attributes) {
        final var renderer = new GithubFlavoredMarkdownRenderer(configuration(attributes));
        renderer.visit(parse(source));
        return renderer.result();
    }

    private static GithubFlavoredMarkdownRenderer.Configuration configuration(final Map<String, String> attributes) {
        final var options = new HashMap<String, String>();
        options.put("noheader", "true");
        options.put("attribute-missing", "drop-line");
        options.putAll(attributes);
        return new GithubFlavoredMarkdownRenderer.Configuration().setAttributes(options);
    }
}

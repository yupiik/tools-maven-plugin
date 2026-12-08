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
package io.yupiik.asciidoc.parser.blocksubs;

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.inline.InlineParser;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.SubstitutionParser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Java late Attribute evaluator contract, not Ruby timing parity. Ruby 2.0.26 supplied-attribute
 * target semantics were independently captured first in .yca/outputs/late-attribute-macro-selection.
 * Ruby knows external attributes at parse time; Java renderer-only values do not exist then.
 */
class LateAttributeMacroSelectionTest {
    private static final Parser.ParserContext CONTEXT = new Parser.ParserContext(null);
    private static final String SELECTED = "[subs=\"-macros\"]\n";
    private static final Map<String, String> VALUES = Map.of(
            "linkvalue", "link:target[label]",
            "imagevalue", "image:pic.png[alt]",
            "indexvalue", "((visible)) (((hidden))) indexterm:[hidden] indexterm2:[visible]",
            "notevalue", "footnote:[disabled]",
            "passvalue", "pass:[<b>raw</b>]",
            "normalvalue", "*bold* (C) {word}",
            "word", "resolved",
            "nested", "{linkvalue} {imagevalue}");
    private static final String BODY = "Before {linkvalue} {imagevalue} {indexvalue} {notevalue} {passvalue} {normalvalue} {nested} after.";

    @Test
    void rendererOnlyValuesCannotReenableAnyDisabledMacroFamily() {
        final var document = new Parser().parse(SELECTED + BODY + "\n\nfootnote:[real]", CONTEXT);
        final var html = html(document, VALUES);
        assertTrue(html.contains("Before link:target[label] image:pic.png[alt] ((visible)) (((hidden))) " +
                "indexterm:[hidden] indexterm2:[visible] footnote:[disabled] pass:[&lt;b&gt;raw&lt;/b&gt;] " +
                "*bold* &copy; resolved link:target[label] image:pic.png[alt] after."), html);
        assertFalse(html.contains("href=\"target\""), html);
        assertFalse(html.contains("<img"), html);
        assertFalse(html.contains("<b>raw</b>"), html);
        assertTrue(html.contains("_footnoteref_1"), html);
        assertFalse(html.contains("_footnoteref_2"), html);
        final var markdown = markdown(document, VALUES);
        assertTrue(markdown.contains("link:target\\[label\\] image:pic.png\\[alt\\]"), markdown);
        assertTrue(markdown.contains("((visible)) (((hidden))) indexterm:\\[hidden\\]"), markdown);
        assertTrue(markdown.contains("footnote:\\[disabled\\]"), markdown);
        assertTrue(markdown.contains("\\*bold\\*"), markdown);
        assertFalse(markdown.contains("](target)"), markdown);
        assertFalse(markdown.contains("![alt]"), markdown);
    }

    @Test
    void nestedLateValuesKeepSelectionThroughQuoteEnvelopesAndPassLikeText() {
        final var values = Map.of("late", "*outer _{nested}_* pass:[{nested}] +{nested}+", "nested", "{leaf}",
                "leaf", "link:target[label] image:pic.png[alt] ((term))");
        final var document = new Parser().parse(SELECTED + "Before {late} after", CONTEXT);
        final var html = html(document, values);
        // QUOTES has already run, but Java's recursive nested attribute evaluation is retained.
        assertTrue(html.contains("*outer _link:target[label] image:pic.png[alt] ((term))_*"), html);
        assertTrue(html.contains("pass:[link:target[label] image:pic.png[alt] ((term))] +link:target[label] image:pic.png[alt] ((term))+"), html);
        assertFalse(html.contains("<a "), html);
        assertFalse(html.contains("<img"), html);
        assertTrue(markdown(document, values).contains("link:target\\[label\\] image:pic.png\\[alt\\] ((term))"));
    }

    @Test
    void selfAndMutualCyclesRemainLiteralEvenInsideStyledLateValues() {
        final var values = Map.of("self", "*{self}*", "a", "_{b}_", "b", "*{a}* link:target[label]");
        final var document = new Parser().parse(SELECTED + "{self} {a}", CONTEXT);
        final var html = html(document, values);
        assertTrue(html.contains("*{self}* _*{a}* link:target[label]_"), html);
        assertTrue(html.contains("{a}"), html);
        assertTrue(html.contains("link:target[label]"), html);
        assertFalse(html.contains("<a "), html);
        final var markdown = markdown(document, values);
        assertTrue(markdown.contains("{self}"), markdown);
        assertTrue(markdown.contains("{a}"), markdown);
    }

    @Test
    void lateValueIsLexicalContentWithoutIncludesConditionalsOrBlockAttributes() {
        final var calls = new int[1];
        final var document = new Parser().parse(SELECTED + "{late}", new Parser.ParserContext((name, charset) -> {
            calls[0]++;
            throw new AssertionError("A late inline value must not resolve includes");
        }));
        final var value = "include::missing.adoc[]\n:word: changed\n\nifdef::word[]\n== Not a section\nendif::[]\nlink:target[label]";
        final var html = html(document, Map.of("late", value));
        assertEquals(0, calls[0]);
        assertTrue(html.contains("include::missing.adoc[]"), html);
        assertTrue(html.contains(":word: changed"), html);
        assertTrue(html.contains("ifdef::word[]"), html);
        assertTrue(html.contains("== Not a section"), html);
        assertFalse(html.contains("<h2"), html);
        assertFalse(html.contains("<a "), html);
        assertTrue(markdown(document, Map.of("late", value)).contains("include::missing.adoc\\[\\]"));
    }

    @Test
    void countersExecuteOnceAsEnabledAttributesNotDuringAnotherPreprocessingPass() {
        final var document = new Parser().parse(SELECTED + "{late}\n\n{counter:n}", CONTEXT);
        final var html = html(document, Map.of("late", "pass:[{counter:n}] {counter:n} footnote:[disabled]"));
        assertTrue(html.contains("pass:[1] 2 footnote:[disabled]"), html);
        assertTrue(html.contains(">3</p>"), html);
        assertFalse(html.contains("_footnoteref_"), html);
    }

    @Test
    void defaultLateValuesStillParseMacrosAndPreserveOriginalEnvelopes() {
        final var lazy = attribute(new Parser(), "{late}");
        assertInstanceOf(Link.class, lazy.evaluator().apply("link:target[label]").get(0));
        final var image = assertInstanceOf(Macro.class, lazy.evaluator().apply("image:pic.png[alt]").get(0));
        assertEquals("image", image.name());
        final var pass = assertInstanceOf(Macro.class, lazy.evaluator().apply("pass:[<b>raw</b>]").get(0));
        assertEquals("pass", pass.name());
        // The value arrives after QUOTES: literal delimiters surround the MACROS-stage link, not a styled Paragraph.
        final var evaluated = lazy.evaluator().apply("*before link:target[label] after*");
        assertEquals(java.util.List.of(
                new Text(java.util.List.of(), "*before ", Map.of()),
                new Link("target", "label", Map.of("", "label", "nowrap", "true")),
                new Text(java.util.List.of(), " after*", Map.of())), evaluated);
        assertTrue(evaluated.stream().anyMatch(Link.class::isInstance));
        final var document = new Parser().parse(BODY, CONTEXT);
        final var html = html(document, VALUES);
        assertTrue(html.contains("href=\"target\">label</a>"), html);
        assertTrue(html.contains("src=\"pic.png\""), html);
        assertTrue(html.contains("<b>raw</b>"), html);
        assertTrue(html.contains("_footnoteref_1"), html);
        assertTrue(markdown(document, VALUES).contains("[label](target)"));
    }

    @Test
    void selectionDoesNotLeakAcrossBlocksReuseOrDeferredEvaluationOrder() {
        final var parser = new Parser();
        final var selected = attribute(parser, SELECTED + "{late}");
        final var normal = attribute(parser, "{late}");
        assertInstanceOf(Link.class, normal.evaluator().apply("link:target[label]").get(0));
        assertEquals("link:target[label]", assertInstanceOf(Text.class,
                selected.evaluator().apply("link:target[label]").get(0)).value());
        assertInstanceOf(Link.class, normal.evaluator().apply("link:target[label]").get(0));
        final var document = parser.parse(SELECTED + "{late}\n\n{late}", CONTEXT);
        final var html = html(document, Map.of("late", "link:target[label]"));
        assertTrue(html.contains("link:target[label]"), html);
        assertEquals(1, html.split("href=\"target\"", -1).length - 1);
        final var markdown = markdown(document, Map.of("late", "link:target[label]"));
        assertTrue(markdown.contains("link:target\\[label\\]"), markdown);
        assertTrue(markdown.contains("[label](target)"), markdown);
    }

    @Test
    void normalIntrinsicReplacementControlsSurviveLateBoundaryAndRemovedQuoteOptionHasNoEffect() {
        final var parser = new Parser(Map.of("legacy-apostrophe-quotes", "true"));
        final var values = Map.of("late", "'quoted' {plus}**bold**{plus} {nbsp}{empty} ![alt](pic.png) $x$ `https://example.org`");
        final var document = parser.parse(SELECTED + "{late}", CONTEXT);
        final var html = html(document, values);
        assertTrue(html.contains("'quoted'"), html);
        assertFalse(html.contains("<em>quoted</em>"), html);
        assertTrue(html.contains("&#43;**bold**&#43; &#160;"), html);
        assertTrue(html.contains("![alt](pic.png) $x$ `https://example.org`"), html);
        assertFalse(html.contains("<img"), html);
        assertFalse(html.contains("<a "), html);
        assertFalse(html.contains("{empty}"), html);
    }

    @Test
    void removedQuoteOptionDoesNotAffectDeferredValuesOrSelectivePassInEitherRenderer() {
        final var parser = new Parser(Map.of("legacy-apostrophe-quotes", "true"));
        final var document = parser.parse("Before {late} pass:q['passed'] after", CONTEXT);
        final var values = Map.of("late", "'quoted'", "legacy-apostrophe-quotes", "true");
        final var html = html(document, values);
        assertTrue(html.contains("Before 'quoted' 'passed' after"), html);
        assertFalse(html.contains("<em>"), html);
        final var markdown = markdown(document, values);
        assertTrue(markdown.contains("Before 'quoted' 'passed' after"), markdown);
    }

    @Test
    void defaultLazyImageAndSelectivePassRetainTypedUnsetContext() {
        final var parser = new Parser(Map.of("imagesdir", "global"));
        final var document = parser.parse("= Example\n:imagesdir!:\n:picture: image:other.png[other]\n\n{late}", CONTEXT);
        final var html = html(document, Map.of("late", "image:pic.png[alt] pass:a,m[{picture}]", "imagesdir", "renderer"));
        assertTrue(html.contains("src=\"pic.png\""), html);
        assertTrue(html.contains("src=\"other.png\""), html);
        assertFalse(html.contains("global/"), html);
        assertFalse(html.contains("renderer/"), html);
    }

    @Test
    void familySelectionOwnsAnImmutableCopy() {
        final var families = new HashSet<>(SubstitutionParser.normalBlockFamilies("-macros"));
        final var selection = new InlineParser.Selection(true, families);
        families.add(Family.MACROS);
        assertFalse(selection.families().contains(Family.MACROS));
        assertThrows(UnsupportedOperationException.class, () -> selection.families().add(Family.MACROS));
    }

    private Attribute attribute(final Parser parser, final String source) {
        final var element = parser.parseBody(source, CONTEXT).children().get(0);
        return assertInstanceOf(Attribute.class, element instanceof Paragraph paragraph ? paragraph.children().get(0) : element);
    }

    private String html(final Document document, final Map<String, String> attributes) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(attributes));
        renderer.visit(document);
        return renderer.result();
    }

    private String markdown(final Document document, final Map<String, String> attributes) {
        final var renderer = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration().setAttributes(attributes));
        renderer.visit(document);
        return renderer.result();
    }
}

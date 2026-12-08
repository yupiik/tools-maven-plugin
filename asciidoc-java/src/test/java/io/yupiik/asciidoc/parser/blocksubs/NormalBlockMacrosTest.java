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

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.SubstitutionParser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ruby 2.0.26 same-source observations: .yca/outputs/normal-block-macros. */
class NormalBlockMacrosTest {
    private static final Parser.ParserContext CONTEXT = new Parser.ParserContext(null);
    private static final String ALL = "Before ((visible)) (((hidden))) indexterm:[hidden] indexterm2:[visible] " +
            "indexterm::[block] indexterm2::[block] link:https://example.org[label] image:pic.png[alt] " +
            "footnote:[note] icon:heart[] kbd:[Ctrl+C] [[anchor]] <<anchor,label>> xref:anchor[label] " +
            "https://example.org bare@example.org pass:[<b>raw</b>] +*plus*+ ++{word}++ +++<i>raw</i>+++ " +
            "*bold _nested_* {word} (C) ... -> `https://example.org` after.";

    @Test
    void wholeMacrosFamilyIsAbsentWhileNormalFamiliesStillRender() {
        final var source = ":word: resolved\n:imagesdir: assets\n\n[subs=\"-macros\"]\n" + ALL + '\n';
        final var parsed = new Parser().parse(source, CONTEXT);
        assertNoMacros(parsed.body().children());
        final var html = html(new Parser(), source);
        assertTrue(html.contains("Before ((visible)) (((hidden))) indexterm:[hidden] indexterm2:[visible] " +
                "indexterm::[block] indexterm2::[block] link:https://example.org[label] image:pic.png[alt] " +
                "footnote:[note] icon:heart[] kbd:[Ctrl+C] [[anchor]] &lt;&lt;anchor,label&gt;&gt; " +
                "xref:anchor[label] https://example.org bare@example.org pass:[&lt;b&gt;raw&lt;/b&gt;]"), html);
        assertTrue(html.contains("+<strong>plus</strong>+ ++resolved++ +++&lt;i&gt;raw&lt;/i&gt;+++"), html);
        assertTrue(html.contains("<strong>bold <em>nested</em></strong> resolved &copy;"), html);
        assertTrue(html.contains("<code>https://example.org</code> after."), html);
        assertFalse(html.contains("<a "), html);
        assertFalse(html.contains("<img"), html);
        assertFalse(html.contains("id=\"anchor\""), html);
        final var markdown = markdown(source);
        assertTrue(markdown.contains("((visible)) (((hidden))) indexterm:\\[hidden\\]"), markdown);
        assertTrue(markdown.contains("link:https://example.org\\[label\\] image:pic.png\\[alt\\]"), markdown);
        assertTrue(markdown.contains("`https://example.org`"), markdown);
    }

    @Test
    void rawModifiersAndNormalGroupAreResolvedBeforeGrammarSelection() {
        for (final var subs : List.of("-macros", "normal,-macros", "normal, -macros", "-macros,-macros")) {
            final var source = "[subs=\"" + subs + "\"]\nBefore ((visible)) and (((hidden))) *bold* (C) after.";
            assertNoMacros(new Parser().parseBody(source, CONTEXT).children());
            assertTrue(html(new Parser(), source).contains("Before ((visible)) and (((hidden))) <strong>bold</strong> &copy; after."), subs);
        }
        for (final var subs : List.of("+macros", "normal", "-macros,+macros", "normal,-macros,macros+")) {
            final var source = "[subs=\"" + subs + "\"]\n((visible)) (((hidden)))";
            final var paragraph = assertInstanceOf(Paragraph.class, new Parser().parseBody(source, CONTEXT).children().get(0));
            assertEquals("indexterm2", assertInstanceOf(Macro.class, paragraph.children().get(0)).name(), subs);
            assertEquals("indexterm", assertInstanceOf(Macro.class, paragraph.children().get(2)).name(), subs);
        }
    }

    @Test
    void selectionIsImmutableAndBoundedRatherThanPretendingArbitrarySubsSupport() {
        final var normal = SubstitutionParser.normalBlockFamilies(null);
        final var withoutMacros = SubstitutionParser.normalBlockFamilies("normal,-macros");
        assertEquals(Set.of(Family.values()), normal);
        assertFalse(withoutMacros.contains(Family.MACROS));
        assertEquals(normal.size() - 1, withoutMacros.size());
        assertThrows(UnsupportedOperationException.class, () -> withoutMacros.add(Family.MACROS));
        for (final var unsupported : List.of("none", "quotes", "-quotes", "-attributes,-macros", "normal,-replacements,-macros")) {
            assertEquals(normal, SubstitutionParser.normalBlockFamilies(unsupported), unsupported);
        }
    }

    @Test
    void nestedQuotesPropagateTheSelectionInsteadOfReenablingMacros() {
        final var source = "[subs=\"-macros\"]\n*outer _link:https://example.org[label] ((term))_* [.role]#xref:anchor[text]#";
        assertNoMacros(new Parser().parseBody(source, CONTEXT).children());
        final var html = html(new Parser(), source);
        assertTrue(html.contains("<strong>outer <em>link:https://example.org[label] ((term))</em></strong>"), html);
        assertTrue(html.contains("class=\"role\">xref:anchor[text]</span>"), html);
    }

    @Test
    void anchorsAtTextBoundariesAndAcrossPhysicalLinesRemainLiteral() {
        for (final var body : List.of("[[start]] text", "text [[end]]", "[[[bib]]] text", "first\ntext [[end]]", "*[[start]] text*")) {
            final var source = "[subs=\"-macros\"]\n" + body;
            final var html = html(new Parser(), source);
            assertTrue(html.contains(body.contains("start") ? "[[start]] text" : body.contains("bib") ? "[[[bib]]] text" : "text [[end]]"), html);
            assertFalse(html.contains("id=\""), html);
            assertNoMacros(new Parser().parseBody(source, CONTEXT).children());
        }
    }

    @Test
    void attributesProtectedByFormerPassRangesCannotReenableMacros() {
        final var source = ":word: link:target[label]\n\n[subs=\"-macros\"]\n+{word}+ pass:[{word}] {word}";
        final var html = html(new Parser(), source);
        assertTrue(html.contains("+link:target[label]+ pass:[link:target[label]] link:target[label]"), html);
        assertFalse(html.contains("<a "), html);
        assertNoMacros(new Parser().parse(source, CONTEXT).body().children());
    }

    @Test
    void normalAnchorRecognitionStillOccursAtTheGrammarBoundary() {
        for (final var body : List.of("[[start]] text", "text [[end]]", "*[[start]] text*")) {
            final var html = html(new Parser(), body);
            assertTrue(html.contains(body.contains("start") ? "id=\"start\"" : "id=\"end\""), html);
            assertFalse(html.contains("[["), html);
        }
    }

    @Test
    void codeUrlsAreNotLinksAndPlusInsideCodeIsNotExtracted() {
        final var source = ":word: resolved\n\n[subs=\"-macros\"]\n" +
                "`https://example.org` `https://example.org tail` `+{word}+` `++{word}++` `pass:[{word}]`";
        assertNoMacros(new Parser().parse(source, CONTEXT).body().children());
        final var html = html(new Parser(), source);
        assertTrue(html.contains("<code>https://example.org</code> <code>https://example.org tail</code> " +
                "<code>+resolved+</code> <code>++resolved++</code> <code>pass:[resolved]</code>"), html);
        assertFalse(html.contains("<a "), html);
    }

    @Test
    void escapesRemainOwnedByTheirEnabledFamilies() {
        final var source = "[subs=\"-macros\"]\n" +
                "\\((visible)) \\(((hidden))) \\link:url[text] \\https://example.org \\*literal* \\{word} \\(C) \\... \\->";
        final var html = html(new Parser(), source);
        assertTrue(html.contains("\\((visible)) \\(((hidden))) \\link:url[text] \\https://example.org *literal* {word} (C) ... -&gt;"), html);
        assertFalse(html.contains("<strong>"), html);
    }

    @Test
    void disabledMacrosHaveNoFootnoteSideEffectsOnTheNextNormalBlock() {
        final var source = "[subs=\"-macros\"]\nfootnote:[first] footnote:[second] icon:heart[] pass:[<b>raw</b>]\n\nfootnote:[real]";
        final var html = html(new Parser(), source);
        assertTrue(html.contains("footnote:[first] footnote:[second] icon:heart[] pass:[&lt;b&gt;raw&lt;/b&gt;]"), html);
        assertTrue(html.contains("_footnoteref_1"), html);
        assertFalse(html.contains("_footnoteref_2"), html);
        assertFalse(html.contains("<b>raw</b>"), html);
    }

    @Test
    void normalAttributesEvaluateCountersExactlyOnceWithoutInvokingPass() {
        final var html = html(new Parser(), "[subs=\"-macros\"]\npass:[{counter:n}] {counter:n}");
        assertTrue(html.contains("pass:[1] 2"), html);
    }

    @Test
    void broadDialectMacrosAreAlsoAbsentFromTheWholeFamilySelection() {
        final var source = "[subs=\"-macros\"]\nBefore ![alt](pic.png) [label](https://example.org) $x$ after.";
        final var parsed = new Parser().parseBody(source, CONTEXT);
        assertNoMacros(parsed.children());
        final var html = html(new Parser(), source);
        assertTrue(html.contains("Before ![alt](pic.png) [label](https://example.org) $x$ after."), html);
        assertFalse(html.contains("<img"), html);
        assertFalse(html.contains("<a "), html);
    }

    @Test
    void selectionDoesNotLeakAcrossBlocksOrParserReuse() {
        final var parser = new Parser();
        assertTrue(html(parser, "[subs=\"-macros\"]\nlink:target[label]\n\nlink:target[enabled]").contains("href=\"target\">enabled</a>"));
        assertInstanceOf(Link.class, parser.parseBody("link:target[label]", CONTEXT).children().get(0));
        assertEquals("link:target[label]", assertInstanceOf(Text.class,
                parser.parseBody("[subs=\"-macros\"]\nlink:target[label]", CONTEXT).children().get(0)).value());
        assertInstanceOf(Link.class, parser.parseBody("link:target[label]", CONTEXT).children().get(0));
    }

    @Test
    void doubleColonIndextermsKeepTheLatestLiteralFix() {
        for (final var source : List.of("indexterm::[hidden]", "indexterm2::[visible]")) {
            assertEquals(source, assertInstanceOf(Text.class, new Parser().parseBody(source, CONTEXT).children().get(0)).value());
            assertTrue(html(new Parser(), source).contains(source));
            assertEquals(source.replace("[", "\\[").replace("]", "\\]"), markdown(source).strip());
        }
    }

    @Test
    void defaultNormalGrammarRetainsLinksImagesPassAndCodeUrls() {
        final var html = html(new Parser(), ":imagesdir: assets\n\nlink:target[label] image:pic.png[alt] pass:[<b>raw</b>] *bold* (C) `https://example.org`");
        assertTrue(html.contains("href=\"target\">label</a>"), html);
        assertTrue(html.contains("src=\"assets/pic.png\""), html);
        assertTrue(html.contains("<b>raw</b>"), html);
        assertTrue(html.contains("<strong>bold</strong> &copy;"), html);
        assertTrue(html.contains("href=\"https://example.org\""), html);
    }

    private void assertNoMacros(final List<Element> elements) {
        for (final var element : elements) {
            assertFalse(element instanceof Macro || element instanceof Link, element.toString());
            if (element instanceof Paragraph paragraph) {
                assertNoMacros(paragraph.children());
            }
            if (element instanceof Text text) {
                assertFalse(text.options().containsKey("anchor") || text.options().containsKey("bibliography"), text.toString());
            }
            if (element instanceof Code code) {
                assertTrue(code.inline());
            }
        }
    }

    private String html(final Parser parser, final String source) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(parser.parse(source, CONTEXT));
        return renderer.result();
    }

    private String markdown(final String source) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(new Parser().parse(source, CONTEXT));
        return renderer.result();
    }
}

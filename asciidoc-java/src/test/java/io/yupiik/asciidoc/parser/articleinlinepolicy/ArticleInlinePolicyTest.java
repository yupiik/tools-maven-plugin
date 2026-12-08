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
package io.yupiik.asciidoc.parser.articleinlinepolicy;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exact native writer observations for inputs first executed with Ruby Asciidoctor 2.0.26. */
class ArticleInlinePolicyTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void bothTickWidthsExecuteMacrosWithoutARegistrationChoosingThePolicy(final Parser.SyntaxProfile profile) {
        final var examples = Map.of(
                "link:https://example.org[label]", "<a href=\"https://example.org\">label</a>",
                "<<missing>>", "<a href=\"#missing\">[missing]</a>",
                "xref:missing[]", "<a href=\"#missing\">[missing]</a>",
                "*bold*", "<strong>bold</strong>",
                "\\link:https://example.org[label]", "\\<a href=\"https://example.org\">label</a>",
                "\\<<missing>>", "&lt;&lt;missing&gt;&gt;");
        for (final var ticks : List.of("`", "``")) {
            examples.forEach((source, expected) -> assertHtmlVariants(profile,
                    "Value " + ticks + source + ticks + " end.", paragraph("Value <code>" + expected + "</code> end.")));
        }
        assertHtmlVariants(profile, "Value ``a `b` c`` end.", paragraph("Value <code>a <code>b</code> c</code> end."));
        assertHtmlVariants(profile, "before``link:#id[`text`] <<missing>> xref:missing[] [[anchor]]``after `code`.",
                paragraph("before<code><a href=\"#id\"><code>text</code></a> <a href=\"#missing\">[missing]</a> " +
                        "<a href=\"#missing\">[missing]</a> <a id=\"anchor\"></a></code>after <code>code</code>."));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void constrainedFallbackAndUnconstrainedQuoteOrderShareTheOrdinaryParagraph(final Parser.SyntaxProfile profile) {
        assertHtmlVariants(profile, "***.", paragraph("<strong>*</strong>."));
        assertHtmlVariants(profile, "**.", paragraph("**."));
        assertHtmlVariants(profile, "*.", paragraph("*."));
        assertHtmlVariants(profile, "Value *** x *** end.", paragraph("Value <strong>* x </strong>* end."));
        assertHtmlVariants(profile, "Options:\n  *** --a A\n  *** --b B\n  *** --c C",
                paragraph("Options:\n  <strong>* --a A\n  </strong>* --b B\n  <strong>*</strong> --c C"));
        assertHtmlVariants(profile, "***.\n\n***.", paragraph("<strong>*</strong>.") + paragraph("<strong>*</strong>."));
        for (final boolean decline : List.of(false, true)) {
            for (final boolean counter : List.of(false, true)) {
                final var document = parse(profile, "Options:\n  *** --a A\n  *** --b B\n  *** --c C" + suffix(counter), decline, new ArrayList<>());
                assertEquals("Options:\n  **\\* --a A**\n  \\* --b B\n  **\\*** --c C\n", markdown(document));
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void authoredPlusAndPassRemainOpaqueInBothWriters(final Parser.SyntaxProfile profile) {
        for (final var ticks : List.of("`", "``")) {
            final var source = "Value " + ticks + "+link:https://example.org[label]+" + ticks + " end.";
            assertHtmlVariants(profile, source, paragraph("Value <code>link:https://example.org[label]</code> end."));
            for (final boolean decline : List.of(false, true)) {
                for (final boolean counter : List.of(false, true)) {
                    assertEquals("Value `link:https://example.org[label]` end.\n",
                            markdown(parse(profile, source + suffix(counter), decline, new ArrayList<>())));
                }
            }
        }
        assertHtmlVariants(profile, "Value `pass:[link:https://example.org[label]]` end.",
                paragraph("Value <code>link:https://example.org[label]</code> end."));
        assertHtmlVariants(profile, "Value +*** x ***+ end.", paragraph("Value *** x *** end."));
        assertHtmlVariants(profile, "Value pass:[*** x ***] end.", paragraph("Value *** x *** end."));
        assertHtmlVariants(profile, "Value pass:[`<<missing>>`] end.", paragraph("Value `<<missing>>` end."));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void implicitRawIndexFieldCannotDiscardAClosingCodeEdge(final Parser.SyntaxProfile profile) {
        assertHtmlVariants(profile, "Value `call((x)`)) end.", paragraph("Value <code>callx)</code> end."));
        assertHtmlVariants(profile, "Value `((term))` end.", paragraph("Value <code>term</code> end."));
        // Reduced from SDKMAN_LOCAL's Java Optional default in the whole YEM list.
        // The raw index field consumes the closing code edge, not its opaque identity.
        assertHtmlVariants(profile, "* Name (default: `call(() -> x)`)): end.",
                " <div class=\"ulist\">\n <ul>\n  <li>\n   <p>Name (default: <code>call) &rarr; x)</code>: end.</p>\n  </li>\n </ul>\n </div>\n");
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void genuineListMarkersAndThematicBreaksKeepTheirBlockClassification(final Parser.SyntaxProfile profile) {
        for (final boolean decline : List.of(false, true)) {
            final var document = parse(profile, "* parent\n** child\n*** grandchild", decline, new ArrayList<>());
            final var root = assertInstanceOf(UnOrderedList.class, document.body().children().get(0));
            assertTrue(root.toString().contains("grandchild"));
            assertEquals(3, countLists(root));
            final var rule = parse(profile, "***", decline, new ArrayList<>());
            assertEquals(" <hr>\n", html(rule));
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void decliningRegistrationsKeepTheSamePhysicalSourceCallbacks(final Parser.SyntaxProfile profile) {
        final var source = "Options:\n  *** --a A\n  *** --b B\n  *** --c C";
        final var ordinary = new ArrayList<SourceSpan>();
        final var declining = new ArrayList<SourceSpan>();
        final var plain = parse(profile, source, false, ordinary);
        final var registered = parse(profile, source, true, declining);
        assertEquals(html(plain), html(registered));
        assertEquals(ordinary, declining);
        assertTrue(!ordinary.isEmpty());
    }

    @Test
    void manualCodeIsStillRawInBothWriters() {
        final var document = new Document(new Header("", List.of(), null, Map.of()), new Body(List.of(
                new Paragraph(List.of(new Text(List.of(), "Value ", Map.of()),
                        new Code("link:https://example.org[label] <<missing>> *bold*", Map.of(), true, List.of()),
                        new Text(List.of(), " end.", Map.of())), Map.of()))));
        assertEquals(paragraph("Value <code>link:https://example.org[label] &lt;&lt;missing&gt;&gt; *bold*</code> end."), html(document));
        assertEquals("Value `link:https://example.org[label] <<missing>> *bold*` end.\n", markdown(document));
    }

    private int countLists(final Element element) {
        if (element instanceof UnOrderedList list) {
            return 1 + list.children().stream().mapToInt(this::countLists).sum();
        }
        if (element instanceof Paragraph paragraph) {
            return paragraph.children().stream().mapToInt(this::countLists).sum();
        }
        return 0;
    }

    private void assertHtmlVariants(final Parser.SyntaxProfile profile, final String source, final String expected) {
        for (final boolean decline : List.of(false, true)) {
            for (final boolean counter : List.of(false, true)) {
                assertEquals(expected, html(parse(profile, source + suffix(counter), decline, new ArrayList<>())),
                        () -> profile + " decline=" + decline + " counter=" + counter + " source=" + source);
            }
        }
    }

    private String suffix(final boolean counter) {
        return counter ? "{counter2:inline-policy}" : "";
    }

    private Document parse(final Parser.SyntaxProfile profile, final String source, final boolean decline, final List<SourceSpan> spans) {
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile);
        if (decline) {
            configuration.registerInlineParser("quotes", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS, () -> input -> ParseAttempt.decline());
            configuration.registerInlineParser("macros", InlineStage.MACROS, Precedence.AFTER_BUILTINS, () -> input -> ParseAttempt.decline());
        }
        return new Parser(configuration).parse(Path.of("inline-policy.adoc"), source.lines().toList(),
                new Parser.ParserContext(null, (element, span) -> spans.add(span)));
    }

    private static String paragraph(final String content) {
        return " <div class=\"paragraph\">\n <p>" + content + "</p>\n </div>\n";
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")).setSkipGlobalContentWrapper(true));
        renderer.visit(document);
        return renderer.result();
    }

    private String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }
}

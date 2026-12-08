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
package io.yupiik.asciidoc.renderer.html;

import io.yupiik.asciidoc.conformance.structure.HtmlStructure;
import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class HtmlZeroWidthSerializationTest {
    @Test
    void normalEscapingUsesNumericZeroWidthReferencesWithoutChangingOtherCharacters() {
        assertEquals("left&#8203;right &hellip;&#8203; &mdash;&#8203; &zwnj;&zwj; &lt;&amp;&quot;",
                HtmlEscaping.INSTANCE.apply("left\u200bright \u2026\u200b \u2014\u200b \u200c\u200d <&\""));
        assertSameDom("<p>left\u200bright</p>", "<p>left&#8203;right</p>");
    }

    @Test
    void authoredReferencesRetainTheirSpellingAndAreNotEscapedTwice() {
        final var value = "&#8203; &#x200B; &amp;#8203;";
        assertEquals(value, HtmlEscaping.INSTANCE.apply(value));
        assertEquals(paragraph("left&#8203;right"), html(parse("left&#8203;right")));
        assertEquals("left&#8203;right", markdown(parse("left&#8203;right")).strip());
    }

    @Test
    void replacementCharactersStayInTheParserModelAndMarkdown() {
        final var words = parse("Words...");
        final var text = assertInstanceOf(Text.class, words.body().children().get(0));
        assertEquals("Words\u2026\u200b", text.value());
        assertEquals("Words\u2026\u200b", markdown(words).strip());
        assertEquals(paragraph("Words&hellip;&#8203;"), html(words));
        assertSameDom(paragraph("Words&hellip;\u200b"), html(words));

        final var dash = parse("word--word");
        assertEquals("word\u2014\u200bword", assertInstanceOf(Text.class, dash.body().children().get(0)).value());
        assertEquals("word\u2014\u200bword", markdown(dash).strip());
        assertEquals(paragraph("word&mdash;&#8203;word"), html(dash));
        assertSameDom(paragraph("word&mdash;\u200bword"), html(dash));
    }

    @Test
    void parsedCodeKeepsUnicodeWhileOnlyHtmlSerializationChanges() {
        final var document = parse("`code...`");
        final var code = assertInstanceOf(Code.class, document.body().children().get(0));
        assertEquals("code\u2026\u200b", code.value());
        assertEquals("`code\u2026\u200b`", markdown(document).strip());
        assertEquals("<code>code&hellip;&#8203;</code>", html(document));
        assertSameDom("<code>code&hellip;\u200b</code>", html(document));
    }

    @Test
    void literalAuthoredCharacterStaysInTheModelAndMarkdown() {
        final var document = parse("left\u200bright");
        assertEquals("left\u200bright", assertInstanceOf(Text.class, document.body().children().get(0)).value());
        assertEquals("left\u200bright", markdown(document).strip());
        assertEquals(paragraph("left&#8203;right"), html(document));
        assertSameDom(paragraph("left\u200bright"), html(document));
    }

    @Test
    void manualCodeHasTheSameDomWithNumericZeroWidthSerialization() {
        final var document = new Document(new Header("", List.of(), null, Map.of()),
                new Body(List.of(new Code("code\u2026\u200b \"<x>\" &amp;", Map.of(), true, List.of()))));
        final var expected = "<code>code&hellip;&#8203; &quot;&lt;x&gt;&quot; &amp;</code>";
        assertEquals(expected, html(document));
        assertSameDom("<code>code&hellip;\u200b &quot;&lt;x&gt;&quot; &amp;</code>", html(document));
        assertEquals("`code\u2026\u200b \"<x>\" &amp;`", markdown(document).strip());
        assertEquals("code\u2026\u200b \"<x>\" &amp;", assertInstanceOf(Code.class, document.body().children().get(0)).value());
    }

    @Test
    void rawPassthroughRemainsLiteralButSelectedSpecialCharactersStillEscape() {
        final var raw = "<b>left\u200bright</b>";
        for (final var source : List.of("pass:[" + raw + "]", "+++" + raw + "+++")) {
            assertEquals(paragraph(raw), html(parse(source)));
            assertEquals(raw, markdown(parse(source)).strip());
        }
        // pass:c uses its own selected-substitution program, not the normal HTML escaper.
        assertEquals(paragraph("&lt;b&gt;left\u200bright&lt;/b&gt;"), html(parse("pass:c[" + raw + "]")));
    }

    @Test
    void quoteBoundariesKeepTheExistingEscapeHookChunks() {
        final var chunks = new ArrayList<String>();
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true"))) {
            @Override
            protected String escape(final String value) {
                chunks.add(value);
                return super.escape(value);
            }
        };
        renderer.visit(parse("`left\u200bright \"<x>\" &amp;`"));
        assertEquals("<code>left&#8203;right \"&lt;x&gt;\" &amp;</code>", renderer.result());
        assertEquals(List.of("left\u200bright ", "<x>", " &amp;"), chunks);
        assertSameDom("<code>left\u200bright \"&lt;x&gt;\" &amp;</code>", renderer.result());
    }

    @Test
    void unicodeLinkTargetsAndQuotedLabelsKeepTheirDomMeaning() {
        final var document = parse("https://example.org/a\u200bb[\"label\u200b\"]");
        final var actual = html(document);
        // Parsed link fields retain their existing field-specific serialization.
        assertEquals(" <a href=\"https://example.org/a\u200bb\">&quot;label\u200b&quot;</a>\n", actual);
        assertSameDom(" <a href=\"https://example.org/a&#8203;b\">&quot;label&#8203;&quot;</a>\n", actual);
        assertEquals("[\"label\u200b\"](https://example.org/a\u200bb)", markdown(document).strip());
    }

    private Document parse(final String source) {
        return new Parser().parse(source, new Parser.ParserContext(null));
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }

    private String paragraph(final String content) {
        return " <div class=\"paragraph\">\n <p>" + content + "</p>\n </div>\n";
    }

    private void assertSameDom(final String raw, final String serialized) {
        final var comparison = HtmlStructure.compare(raw, serialized);
        assertEquals(HtmlStructure.Status.MATCH, comparison.status(), comparison.detail());
    }
}

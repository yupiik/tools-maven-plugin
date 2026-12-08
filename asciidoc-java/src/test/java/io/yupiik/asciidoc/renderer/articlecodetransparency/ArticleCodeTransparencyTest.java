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
package io.yupiik.asciidoc.renderer.articlecodetransparency;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** HTML witnesses executed with Ruby 2.0.26; Markdown expectations are native contracts, not Ruby Markdown. */
class ArticleCodeTransparencyTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void markdownCodeUsesTheSameSerializationWithAndWithoutDecliningRegistrations(final Parser.SyntaxProfile profile) {
        final var examples = Map.ofEntries(
                Map.entry("`link:https://example.org[label]`", "`[label](https://example.org)`"),
                Map.entry("`https://example.org more`", "`https://example.org more`"),
                Map.entry("`curl https://example.org/a https://example.org/b --verbose`", "`curl https://example.org/a https://example.org/b --verbose`"),
                Map.entry("`\\<<missing>>`", "`<<missing>>`"),
                Map.entry("`\\link:https://example.org[label]`", "`\\[label](https://example.org)`"),
                Map.entry("`pass:[<b>*x*</b>]`", "`<b>*x*</b>`"),
                Map.entry("`&lt; &amp; &#123;`", "`&lt; &amp; &#123;`"),
                Map.entry("`+<b>*x*</b>+`", "`&lt;b&gt;*x*&lt;/b&gt;`"),
                Map.entry("`+++<b>*x*</b>+++`", "`<b>*x*</b>`"),
                Map.entry("`*bold*`", "`**bold**`"),
                Map.entry("``a `b` c``", "`` a `b` c ``"),
                Map.entry("``link:#id[`text`] tail``", "`` [`text`](#id) tail ``"));
        assertAll(examples.entrySet().stream().map(example -> () -> {
            final var source = example.getKey();
            final var expected = example.getValue();
            for (final boolean counter : List.of(false, true)) {
                final var physical = "Value " + source + " end." + (counter ? "{counter2:rendererprobe}" : "");
                final var plainSpans = new ArrayList<SourceSpan>();
                final var decliningSpans = new ArrayList<SourceSpan>();
                final var plain = parse(profile, physical, false, plainSpans);
                final var declining = parse(profile, physical, true, decliningSpans);
                assertEquals("Value " + expected + " end.\n", markdown(plain), physical);
                assertEquals(markdown(plain), markdown(declining), physical);
                assertEquals(plainSpans, decliningSpans, physical);
                assertFalse(plainSpans.isEmpty());
            }
        }));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void htmlEscapesHrefButNotCodeQuotesAndDoesNotDecodeAuthoredEntities(final Parser.SyntaxProfile profile) {
        final var examples = Map.of(
                "Value `https://<your host> foo` end.", "Value <code><a href=\"https://&lt;your\">https://&lt;your</a> host&gt; foo</code> end.",
                "Value `a \"quote\" &quot;` end.", "Value <code>a \"quote\" &quot;</code> end.",
                "Value `\\<<missing>>` end.", "Value <code>&lt;&lt;missing&gt;&gt;</code> end.",
                "Value `pass:[<b>*x*</b>]` end.", "Value <code><b>*x*</b></code> end.");
        examples.forEach((source, expected) -> {
            for (final boolean decline : List.of(false, true)) {
                for (final boolean counter : List.of(false, true)) {
                    assertEquals(paragraph(expected), html(parse(profile,
                            source + (counter ? "{counter2:rendererprobe}" : ""), decline, new ArrayList<>())), source);
                }
            }
        });
    }

    @Test
    void manualCodeStaysRaw() {
        final var value = "<raw> \\<<missing>> \"quote\" &quot; `nested`";
        final var manual = document(new Code(value, Map.of(), true, List.of()));
        assertEquals("`` " + value + " ``\n", markdown(manual));
        assertEquals(paragraph("<code>&lt;raw&gt; \\&lt;&lt;missing&gt;&gt; &quot;quote&quot; &quot; `nested`</code>"), html(manual));
    }

    @Test
    void unsafeLabelOptionsCannotBypassHrefEscaping() {
        final var link = document(new Link("https://example.org/<x>?a=\"q\"&amp;b=2",
                new Text(List.of(), "label", Map.of()), Map.of("unsafeHtml", "true")));
        assertEquals(paragraph("<a href=\"https://example.org/&lt;x&gt;?a=&quot;q&quot;&amp;b=2\">label</a>"), html(link));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void quotedLinkTextKeepsLiteralQuotesButHrefIsAlwaysEscaped(final Parser.SyntaxProfile profile) {
        for (final boolean decline : List.of(false, true)) {
            assertEquals(paragraph("Value <code>a \"quote\" <a href=\"https://example.org\">label</a></code> end."),
                    html(parse(profile, "Value `a \"quote\" link:https://example.org[label]` end.", decline, new ArrayList<>())));
        }
    }

    private Document parse(final Parser.SyntaxProfile profile, final String source, final boolean decline,
                           final List<SourceSpan> spans) {
        final var calls = new int[1];
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile);
        if (decline) {
            configuration.registerInlineParser("renderer-quotes", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS,
                    () -> input -> { calls[0]++; return ParseAttempt.decline(); });
            configuration.registerInlineParser("renderer-macros", InlineStage.MACROS, Precedence.AFTER_BUILTINS,
                    () -> input -> { calls[0]++; return ParseAttempt.decline(); });
        }
        final var result = new Parser(configuration).parse(Path.of("renderer-transparency.adoc"), source.lines().toList(),
                new Parser.ParserContext(null, (element, span) -> spans.add(span)));
        if (decline) {
            assertTrue(calls[0] > 0);
        }
        return result;
    }

    private Document document(final Element element) {
        return new Document(new Header("", List.of(), null, Map.of()),
                new Body(List.of(new Paragraph(List.of(element), Map.of()))));
    }

    private String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")).setSkipGlobalContentWrapper(true));
        renderer.visit(document);
        return renderer.result();
    }

    private String paragraph(final String content) {
        return " <div class=\"paragraph\">\n <p>" + content + "</p>\n </div>\n";
    }
}

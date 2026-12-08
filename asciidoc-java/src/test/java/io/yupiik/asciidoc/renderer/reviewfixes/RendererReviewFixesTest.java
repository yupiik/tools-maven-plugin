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
package io.yupiik.asciidoc.renderer.reviewfixes;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import io.yupiik.asciidoc.renderer.pdf.FoRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RendererReviewFixesTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void retainedAttributesAndCountersWithAndWithoutCallouts(final Parser.SyntaxProfile profile) {
        for (final var marker : List.of("", " <1>")) {
            final var document = parse(profile, code("+attributes", "{name} {counter:seq} -> <x>" + marker) +
                    "\n\nAfter {counter:seq}.");
            final var markdown = markdown(document);
            assertTrue(markdown.contains("VALUE 1 -> <x>" + marker + "\n```"), markdown);
            assertTrue(markdown.contains("After 2."), markdown);
            final var html = html(document);
            assertTrue(html.contains("VALUE 1 -&gt; &lt;x&gt;" +
                    (marker.isEmpty() ? "</code>" : " <b class=\"conum\">(1)</b></code>")), html);
            assertTrue(html.contains("After 2."), html);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void retainedReplacementsWithAndWithoutCallouts(final Parser.SyntaxProfile profile) {
        for (final var marker : List.of("", " <1>")) {
            final var document = parse(profile, code("+replacements", "{name} {counter:seq} -> <x>" + marker));
            final var markdown = markdown(document);
            assertTrue(markdown.contains("{name} {counter:seq} \u2192 <x>" + marker + "\n```"), markdown);
            final var html = html(document);
            assertTrue(html.contains("{name} {counter:seq} &rarr; &lt;x&gt;" +
                    (marker.isEmpty() ? "</code>" : " <b class=\"conum\">(1)</b></code>")), html);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void multipleCalloutLinesRetainCounterOrder(final Parser.SyntaxProfile profile) {
        final var document = parse(profile, code("+attributes", "{counter:seq} <1>\nplain\n{counter:seq} <2>") +
                "\n\nAfter {counter:seq}.");
        final var markdown = markdown(document);
        assertTrue(markdown.contains("1 <1>\nplain\n2 <2>\n```"), markdown);
        assertTrue(markdown.contains("After 3."), markdown);
        final var html = html(document);
        assertTrue(html.contains("1 <b class=\"conum\">(1)</b>\nplain\n2 <b class=\"conum\">(2)</b>"), html);
        assertTrue(html.contains("After 3."), html);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void restoredPassCountersWithCalloutsRunOnce(final Parser.SyntaxProfile profile) {
        final var document = parse(profile, code("+attributes,+macros", "{counter:seq} pass:a[{counter:seq}] <1>") +
                "\n\nAfter {counter:seq}.");
        final var markdown = markdown(document);
        assertTrue(markdown.contains("1 2 <1>\n```"), markdown);
        assertTrue(markdown.contains("After 3."), markdown);
        final var html = html(document);
        assertTrue(html.contains("1 2 <b class=\"conum\">(1)</b>"), html);
        assertTrue(html.contains("After 3."), html);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void markdownFencePreservesLiteralAndAttributeEntitySpellings(final Parser.SyntaxProfile profile) {
        final var literal = "Message<T> -> & &lt; &gt; &amp; &#60; &#x3e; &amp;lt; &unknown;";
        for (final var subs : List.of("+attributes", "attributes,specialcharacters,callouts",
                "specialcharacters,attributes,callouts", "attributes,callouts", "none")) {
            for (final var marker : List.of("", " <1>")) {
                final var source = ":value: <attr> &lt; &amp; &#60; &amp;lt;\n" +
                        code(subs, literal + " {value}" + marker);
                final var expected = literal + " " + ("none".equals(subs) ? "{value}" : "<attr> &lt; &amp; &#60; &amp;lt;") + marker;
                final var markdown = markdown(parse(profile, source));
                assertTrue(markdown.contains("\n" + expected + "\n```"), subs + ": " + markdown);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void markdownFenceKeepsExplicitReplacementOrder(final Parser.SyntaxProfile profile) {
        // The replacements stage restores encoded character references. If it runs before
        // specialcharacters, an authored &amp;lt; therefore becomes &lt; at that selected stage.
        for (final var example : Map.of("specialcharacters,replacements", "\u2192 &lt; &amp;lt;",
                "replacements,specialcharacters", "-> &lt; &lt;", "replacements", "-> &lt; &lt;").entrySet()) {
            final var markdown = markdown(parse(profile, code(example.getKey(), "Message<T> -> &lt; &amp;lt;")));
            assertEquals("```java\nMessage<T> " + example.getValue() + "\n```\n", markdown, example.getKey());
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void markdownListingUsesTheSameLiteralFenceSerialization(final Parser.SyntaxProfile profile) {
        final var source = ":name: VALUE\n\n[subs=\"+attributes\"]\n....\n{name} {counter:seq} <x> &lt; &\n....";
        assertEquals("```\nVALUE 1 <x> &lt; &\n```\n", markdown(parse(profile, source)));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void markdownDefaultCodeRemainsRaw(final Parser.SyntaxProfile profile) {
        final var source = "[source,java]\n----\nMessage<T> -> &lt; &amp; &\n----";
        assertEquals("```java\nMessage<T> -> &lt; &amp; &\n```\n", markdown(parse(profile, source)));
    }

    @ParameterizedTest
    @EnumSource(value = Parser.SyntaxProfile.class, names = "ASCIIDOCTOR")
    void softLineBlockStartsStayParagraphText(final Parser.SyntaxProfile profile) {
        for (final var example : Map.of("# literal hash", "\\# literal hash", "1) literal marker", "1\\) literal marker",
                "> literal greater", "\\> literal greater").entrySet()) {
            final var source = "Intro\n" + example.getKey();
            assertEquals("Intro\n" + example.getValue() + "\n", markdown(parse(profile, source)), source);
        }
    }

    @Test
    void manualParagraphEscapesSoftAndHardLineStarts() {
        for (final var separator : List.of("\n", "\\\n")) {
            for (final var example : Map.of("---", "\\---", "===", "\\===", "- literal", "\\- literal").entrySet()) {
                final var renderer = new GithubFlavoredMarkdownRenderer();
                renderer.visitParagraph(new Paragraph("\n".equals(separator) ?
                        List.of(new Text(List.of(), "Intro\n" + example.getKey(), Map.of())) :
                        List.of(new Text(List.of(), "Intro", Map.of()), new LineBreak(), new Text(List.of(), example.getKey(), Map.of())), Map.of()));
                assertEquals("Intro" + separator + example.getValue() + "\n", renderer.result());
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void markdownGeneratedBlocksAreNotEscaped(final Parser.SyntaxProfile profile) {
        final var source = "== Heading\n\n* item\n\n[source,java]\n----\n# literal code\n----";
        final var markdown = markdown(parse(profile, source));
        assertTrue(markdown.contains("## Heading"), markdown);
        assertTrue(markdown.contains("- item"), markdown);
        assertTrue(markdown.contains("```java\n# literal code\n```"), markdown);
        assertFalse(markdown.contains("\\## Heading"), markdown);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void foBibliographyEntryAndCitationDecodeEntitiesOnce(final Parser.SyntaxProfile profile) {
        for (final var example : Map.of("A &amp; B", "A &amp; B", "A &#38; B", "A &amp; B",
                "A &amp;amp; B", "A &amp;amp; B", "A &lt; B", "A &lt; B").entrySet()) {
            final var renderer = new FoRenderer();
            renderer.visit(parse(profile, "[bibliography]\n* [[[book," + example.getKey() + "]]] Title\n\nSee <<book>>."));
            final var fo = renderer.result();
            assertTrue(fo.contains("<fo:inline>[" + example.getValue() + "]</fo:inline>"), fo);
            assertTrue(fo.contains(">[" + example.getValue() + "]</fo:basic-link>"), fo);
            assertEquals(fo, renderer.result());
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void rendererReuseDoesNotLeakCounterState(final Parser.SyntaxProfile profile) {
        final var document = parse(profile, code("+attributes", "{counter:seq} <1>"));
        final var markdown = new GithubFlavoredMarkdownRenderer();
        markdown.visit(document);
        final var expectedMarkdown = markdown.result();
        assertEquals(expectedMarkdown, markdown.result());
        markdown.visit(document);
        assertEquals(expectedMarkdown, markdown.result());
        final var html = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        html.visit(document);
        final var expectedHtml = html.result();
        assertEquals(expectedHtml, html.result());
        html.visit(document);
        // HTML's public visitor appends documents; it still starts a fresh counter session.
        assertEquals(expectedHtml + expectedHtml, html.result());
    }

    private String code(final String subs, final String value) {
        return ":name: VALUE\n\n[source,java,subs=\"" + subs + "\"]\n----\n" + value + "\n----" +
                (value.contains("<1>") ? "\n<1> A note." : "") + (value.contains("<2>") ? "\n<2> Another note." : "");
    }

    private Document parse(final Parser.SyntaxProfile profile, final String source) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(source, new Parser.ParserContext(null));
    }

    private String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }
}

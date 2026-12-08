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
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RendererIntegrationTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void bareAndSourceWrappersKeepSubstitutionsWithAndWithoutCallouts(final Parser.SyntaxProfile profile) {
        for (final var style : List.of("", "listing,", "source,", "source,java,")) {
            for (final boolean marked : List.of(false, true)) {
                final var source = block(style, "+attributes", "{value} {counter:seq} -> <x> &lt;" + (marked ? " <1>" : "")) +
                        (marked ? "\n<1> note" : "") + "\n\nnext {counter:seq}";
                final var document = parse(profile, source, Map.of("value", "VALUE"));
                assertEquals(htmlBlock(style, "VALUE 1 -&gt; &lt;x&gt; &amp;lt;" + (marked ? marker(1) : "")) +
                        (marked ? descriptions("note") : "") + next("2"), html(document), source);
                assertEquals(fence(style, "VALUE 1 -> <x> &lt;" + (marked ? " <1>" : "")) +
                        (marked ? "\n1. note\n" : "") + "\nnext 2\n", markdown(document), source);
                assertEquals(html(document), html(document), source);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void bareAndSourceWrappersKeepSurvivingSourceLineAnchors(final Parser.SyntaxProfile profile) {
        for (final var style : List.of("", "listing,", "source,", "source,java,")) {
            final var source = block(style, "+attributes",
                    "{counter:seq} {missing} <1>\nkeep {counter:seq} <2>") +
                    "\n<1> removed\n<2> kept\n\nnext {counter:seq}";
            final var document = parse(profile, source, Map.of("attribute-missing", "drop-line"));
            assertEquals(htmlBlock(style, "keep 2" + marker(2)) + descriptions("removed", "kept") + next("3"), html(document), source);
            assertEquals(fence(style, "keep 2 <2>") + "\n1. removed\n2. kept\n\nnext 3\n", markdown(document), source);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void bareAndSourceWrappersKeepInsertedLineAndMultilineQuotes(final Parser.SyntaxProfile profile) {
        for (final var style : List.of("", "listing,", "source,", "source,java,")) {
            final var source = block(style, "+quotes,+attributes",
                    "*first <1>\nsecond* {value} {counter:seq} <2>") +
                    "\n<1> first note\n<2> second note\n\nnext {counter:seq}";
            final var document = parse(profile, source, Map.of("value", "inserted\nlast"));
            assertEquals(htmlBlock(style, "<strong>first" + marker(1) + "\nsecond</strong> inserted\nlast 1" + marker(2)) +
                    descriptions("first note", "second note") + next("2"), html(document), source);
            assertEquals(fence(style, "**first <1>\nsecond** inserted\nlast 1 <2>") +
                    "\n1. first note\n2. second note\n\nnext 2\n", markdown(document), source);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void rawFencesDoNotChangeHtmlEncodingOrSelectedReplacementEligibility(final Parser.SyntaxProfile profile) {
        for (final var delimiter : List.of("----", "....")) {
            for (final var selection : List.of("attributes+", "+attributes", "specialcharacters,attributes,replacements",
                    "attributes,specialcharacters,replacements", "attributes,replacements,specialcharacters")) {
                final var source = "[subs=\"" + selection + "\"]\n" + delimiter +
                        "\nMessage<T> -> &lt; &amp;lt; &#62; {value}\n" + delimiter;
                final var document = parse(profile, source, Map.of("value", "->"));
                final boolean replacements = selection.contains("replacements");
                final var arrow = replacements && !selection.startsWith("attributes,replacements") ? "\u2192" : "->";
                final var insertedArrow = selection.startsWith("attributes,specialcharacters") ? "\u2192" : "->";
                final boolean replacementBeforeEncoding = selection.startsWith("attributes,replacements");
                final var markdownEntities = replacementBeforeEncoding ? "&lt; &lt; &#62;" : "&lt; &amp;lt; &#62;";
                assertEquals("```\nMessage<T> " + arrow + " " + markdownEntities + " " + insertedArrow + "\n```\n",
                        markdown(document), source);
                final var htmlArrow = "\u2192".equals(arrow) ? "&rarr;" : "-&gt;";
                final var htmlInserted = "\u2192".equals(insertedArrow) ? "&rarr;" :
                        selection.startsWith("specialcharacters,attributes") || "+attributes".equals(selection) ? "->" : "-&gt;";
                final var htmlEntities = replacementBeforeEncoding ? "&amp;lt; &amp;lt; &amp;#62;" :
                        replacements ? "&lt; &amp;lt; &#62;" : "&amp;lt; &amp;amp;lt; &amp;#62;";
                assertEquals(("----".equals(delimiter) ? htmlBlock("", "Message&lt;T&gt; " + htmlArrow + " " + htmlEntities + " " + htmlInserted) :
                        " <div class=\"literalblock\">\n <div class=\"content\">\n <pre>Message&lt;T&gt; " + htmlArrow + " " + htmlEntities + " " + htmlInserted + "</pre>\n </div>\n </div>\n"),
                        html(document), source);
            }
        }
    }

    private Document parse(final Parser.SyntaxProfile profile, final String source, final Map<String, String> attributes) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile).setGlobalAttributes(attributes))
                .parse(source, new Parser.ParserContext(null));
    }

    private String block(final String style, final String subs, final String value) {
        return "[" + style + "subs=\"" + subs + "\"]\n----\n" + value + "\n----";
    }

    private String htmlBlock(final String style, final String body) {
        final var code = style.startsWith("source,");
        final var java = style.contains("java");
        return " <div class=\"listingblock\">\n <div class=\"content\">\n <pre" + (code ? " class=\"highlight\"" : "") + ">" +
                (code ? "<code" + (java ? " class=\"language-java\" data-lang=\"java\"" : "") + ">" : "") +
                body + (code ? "</code>" : "") + "</pre>\n </div>\n </div>\n";
    }

    private String descriptions(final String... notes) {
        final var value = new StringBuilder(" <div class=\"colist arabic\">\n  <ol>\n");
        for (final var note : notes) {
            value.append("   <li>\n<p>").append(note).append("</p>\n   </li>\n");
        }
        return value.append("  </ol>\n </div>\n").toString();
    }

    private String marker(final int number) {
        return " <b class=\"conum\">(" + number + ")</b>";
    }

    private String next(final String number) {
        return " <div class=\"paragraph\">\n <p>next " + number + "</p>\n </div>\n";
    }

    private String fence(final String style, final String body) {
        return "```" + (style.contains("java") ? "java" : "") + "\n" + body + "\n```\n";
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
}

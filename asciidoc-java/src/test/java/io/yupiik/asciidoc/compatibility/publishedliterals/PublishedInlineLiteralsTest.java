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
package io.yupiik.asciidoc.compatibility.publishedliterals;

import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PublishedInlineLiteralsTest {
    private static final Path MINISITE = Path.of("../_documentation/src/main/minisite");
    private static final Pattern HREF = Pattern.compile("\\bhref\\s*=\\s*[\"']([^\"']*)[\"']");
    private static final Map<String, List<String>> EXAMPLES = Map.of(
            "html", List.of("xref:other.adoc[]"),
            "markdown", List.of("<<page.adoc#id>>", "<<page#id>>", "xref:page.adoc#id[]", "xref:page.adoc[]"),
            "model", List.of("<strong>see <a href=\"https://a.io\">the site</a> now</strong>"),
            "syntax", List.of("link:url[text]", "link:url[a, b]", "link:url[example]", "link:url[\"a, b\",role=x]",
                    "link:url[+`a=b`+,role=x]", "link:url[.foo,role=x]", "link:url[a, +b=c+]",
                    "link:url[role=x,Text]", "link:url[text, noopener, role=x]", "<<page.adoc#id,text>>",
                    "xref:page.adoc#id[text]", "xref:page.adoc[]", "link:url[text,window='_blank']",
                    "xref:page.adoc['Getting started']", "[text](url)"));

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void actualHtmlPage(final Parser.SyntaxProfile profile) throws IOException {
        assertPage("html", profile);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void actualMarkdownPage(final Parser.SyntaxProfile profile) throws IOException {
        assertPage("markdown", profile);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void actualModelPage(final Parser.SyntaxProfile profile) throws IOException {
        assertPage("model", profile);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void actualSyntaxPage(final Parser.SyntaxProfile profile) throws IOException {
        assertPage("syntax", profile);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void ordinaryAndBacktickMacrosStillExecute(final Parser.SyntaxProfile profile) {
        for (final var source : List.of("link:guide.html[Guide]", "`link:guide.html[Guide]`",
                "[subs=\"-macros,+macros\"]\n`link:guide.html[Guide]`")) {
            assertTrue(render(source, profile).contains("<a href=\"guide.html\">Guide</a>"), source);
        }
        assertTrue(render("`xref:guide.adoc[Guide]`", profile).contains("href=\"guide.html\""));
        assertTrue(render("`https://example.com`", profile).contains("href=\"https://example.com\""));
        assertTrue(render("`+link:guide.html[Guide]+`", profile)
                .contains("<code>link:guide.html[Guide]</code>"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void broadMarkdownExtensionRemainsEnabled(final Parser.SyntaxProfile profile) {
        for (final var source : List.of("[Guide](guide.html)", "`[Guide](guide.html)`")) {
            final var output = render(source, profile);
            assertEquals(profile == Parser.SyntaxProfile.BROAD, output.contains("href=\"guide.html\""), output);
        }
        assertTrue(render("`+[Guide](guide.html)+`", profile).contains("<code>[Guide](guide.html)</code>"));
    }

    private static void assertPage(final String page, final Parser.SyntaxProfile profile) throws IOException {
        // Only the inverse run selects saved physical entry pages; ordinary runs read the live documentation.
        final var root = Path.of(System.getProperty("publishedliterals.source", MINISITE.resolve("content").toString()));
        final var name = "asciidoc-java-" + page;
        final var source = Files.readString(root.resolve(name + ".adoc"));
        final var output = render(source, profile);
        final var evidence = System.getProperty("publishedliterals.output");
        if (evidence != null) {
            final var directory = Path.of(evidence).resolve(profile.name());
            Files.createDirectories(directory);
            Files.writeString(directory.resolve(name + ".html"), output);
        }
        for (final var literal : EXAMPLES.get(page)) {
            final var expected = "<code>" + escape(literal) + "</code>";
            assertTrue(output.contains(expected), () -> name + " missing complete literal: " + expected);
        }
        if ("syntax".equals(page)) {
            assertEquals(2, output.split(Pattern.quote("<code>link:url[text]</code>"), -1).length - 1);
            assertTrue(output.contains("<code>link:url[image:a.png[alt,width=100]]</code>"));
            assertTrue(output.contains("<code>image:path[alt]</code>"));
            assertTrue(output.contains("<code>![alt](url)</code>"));
            assertEquals(2, output.split(Pattern.quote("<code>image:my file.png[alt]</code>"), -1).length - 1);
            assertFalse(output.contains("<img"), output);
        }
        final var hrefs = HREF.matcher(output);
        while (hrefs.find()) {
            final var target = hrefs.group(1);
            assertFalse(List.of("other.html", "page.html", "page.html#id", "url", "<a href=").contains(target),
                    () -> name + " executed synthetic target: " + target);
            assertFalse(target.contains("<"), () -> "Malformed href: " + target);
        }
        assertTrue(output.contains("href=\"asciidoc-java.html\""), "Actual overview navigation must remain active");
        if ("model".equals(page)) {
            assertTrue(output.contains("<strong>see <a href=\"https://a.io\">the site</a> now</strong>"),
                    "The separate unprotected styled macro control must remain executable");
            assertEquals(1, output.split(Pattern.quote("<a href=\"https://a.io\""), -1).length - 1,
                    "Only the separate unprotected macro may create a real model-page anchor");
        }
    }

    private static String render(final String source, final Parser.SyntaxProfile profile) {
        final var examples = Path.of("src/test/java/io/yupiik/asciidoc").toAbsolutePath();
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile)
                .setGlobalAttributes(Map.of("asciidoc-java-examples", examples.toString())));
        final var document = parser.parse(source, new Parser.ParserContext(ContentResolver.of(MINISITE.resolve("content"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAssetsBase(MINISITE).setAttributes(Map.of("data-uri", "true", "imagesdir", "images")));
        renderer.visit(document);
        return renderer.result();
    }

    private static String escape(final String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}

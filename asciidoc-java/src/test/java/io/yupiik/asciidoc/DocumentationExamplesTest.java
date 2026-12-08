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
package io.yupiik.asciidoc;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.OpenBlock;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.html.FontAwesome4Handler;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Java examples of the asciidoc-java documentation pages, which include the tagged regions.
 */
class DocumentationExamplesTest {
    private final Path base = Path.of("target/missing");

    @Test
    void quickStart() {
        final var content = "= Hello\n\nHello *AsciiDoc* from Java.\n";
        // tag::quickstart[]
        final var parser = new Parser();
        final var doc = parser.parse(content, new Parser.ParserContext(ContentResolver.of(base)));
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visit(doc);
        final var html = renderer.result();
        // end::quickstart[]
        assertEquals("""
                <!DOCTYPE html>
                <html lang="en">
                <head>
                 <meta charset="UTF-8">
                 <meta name="viewport" content="width=device-width, initial-scale=1.0">
                 <meta name="generator" content="Asciidoctor ">
                 <title>Hello</title>
                </head>
                <body class="article">
                 <div id="header">
                 <h1>Hello</h1>
                 </div>
                 <div id="content">
                 <div class="paragraph">
                 <p>Hello <strong>AsciiDoc</strong> from Java.</p>
                 </div>
                 </div>
                 <div id="footer">
                  <div id="footer-text">
                  </div>
                 </div>
                </body>
                </html>
                """, html);
    }

    @Test
    void syntaxProfile() {
        // tag::syntax-profile[]
        final var parser = new Parser(new Parser.Configuration()
                .setSyntaxProfile(Parser.SyntaxProfile.ASCIIDOCTOR));
        // end::syntax-profile[]
        final var doc = parser.parse("Shell `$major.$minor.x` and math latexmath:[x+y].",
                new Parser.ParserContext(null));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(doc);
        final var html = renderer.result();
        assertTrue(html.contains("<code>$major.$minor.x</code>"), html);
        assertTrue(html.contains("\\(x+y\\)"), html);
    }

    @Test
    void htmlRendererUsage() {
        final var doc = new Parser().parse("== Intro\n\nHello world.\n", new Parser.ParserContext(ContentResolver.of(base)));
        // tag::html-usage[]
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "icons", "font"))
                .setSectionTag("section"));
        renderer.visit(doc);
        final var html = renderer.result();
        // end::html-usage[]
        assertEquals("""
                 <section class="sect1">
                  <h2 id="_intro">Intro</h2>
                 <div class="sectionbody">
                 <div class="paragraph">
                 <p>Hello world.</p>
                 </div>
                 </div>
                 </section>
                """, html);
    }

    @Test
    void markdownRendererUsage() {
        final var doc = new Parser().parse("""
                = Release notes

                == Version 1.3

                NOTE: The parser now reads `icon:lock[]` as asciidoctor does.

                * Faster parsing, see <<benchmark>>.
                * A `FontHandler` for the icon font of the site.

                [#benchmark]
                == Benchmark

                Run `GuideBench` on the Fusion documentation to measure a change.

                image::benchmark.png[Parse times]
                """, new Parser.ParserContext(ContentResolver.of(base)));
        // tag::markdown-usage[]
        final var renderer = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration()
                .setAttributes(Map.of("imagesdir", "/images")));
        renderer.visit(doc);
        final var markdown = renderer.result();
        // end::markdown-usage[]
        assertEquals("""
                # Release notes

                ## Version 1.3

                > [!NOTE]
                > The parser now reads `[lock]` as asciidoctor does.

                - Faster parsing, see [Benchmark](#benchmark).
                - A `FontHandler` for the icon font of the site.

                <a id="benchmark"></a>
                ## Benchmark

                Run `GuideBench` on the Fusion documentation to measure a change.

                ![Parse times](/images/benchmark.png)
                """, markdown);
    }

    @Test
    void sourcePositions() {
        final var parser = new Parser();
        final var resolver = ContentResolver.of(base);
        final var content = "= Doc\n\nFirst paragraph.\n\nSecond paragraph.\n";
        // tag::source-positions[]
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var doc = parser.parse(content, new Parser.ParserContext(resolver, spans::put));
        // end::source-positions[]
        assertEquals(new SourceSpan(null, 5, 5, "Second paragraph."), spans.get(doc.body().children().get(1)));
    }

    @Test
    void fontHandler() {
        final var body = new Parser().parseBody("Locked icon:lock[] here.\n", new Parser.ParserContext(ContentResolver.of(base)));
        // tag::font-handler[]
        final var configuration = new AsciidoctorLikeHtmlRenderer.Configuration()
                .setFontHandler(new FontAwesome4Handler());
        // end::font-handler[]
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration.setAttributes(Map.of("noheader", "true")));
        renderer.visitBody(body);
        assertEquals("""
                 <div class="paragraph">
                 <p>Locked <span class="icon"><i class="fa fa-lock"></i></span> here.</p>
                 </div>
                """, renderer.result());
    }

    @Test
    void rendererSubclass() {
        final var body = new Parser().parseBody("Set tooltip:foo[a hint] here.\n", new Parser.ParserContext(ContentResolver.of(base)));
        final var configuration = new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true"));
        // tag::renderer-subclass[]
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration) {
            @Override
            protected void onMissingMacro(final Macro macro) {
                if (!"tooltip".equals(macro.name())) {
                    super.onMissingMacro(macro);
                    return;
                }
                builder.append("<span title=\"").append(escape(macro.options().getOrDefault("", ""))).append("\">")
                        .append(escape(macro.label()))
                        .append("</span>");
            }
        };
        // end::renderer-subclass[]
        renderer.visitBody(body);
        assertEquals("""
                 <div class="paragraph">
                 <p>Set <span title="a hint">foo</span> here.</p>
                 </div>
                """, renderer.result());
    }

    @Test
    void inlineExtensionExample() {
        // tag::extension-hello-usage[]
        final var parser = helloParser(Parser.SyntaxProfile.ASCIIDOCTOR);
        final var document = parser.parse("Before hello:World[] after.", new Parser.ParserContext(null));
        // end::extension-hello-usage[]
        assertTrue(extensionHtml(document).contains("<p>Before Hello, World! after.</p>"));
    }

    @Test
    void panelExtensionExample() {
        // tag::extension-panel-usage[]
        final var parser = panelParser(Parser.SyntaxProfile.ASCIIDOCTOR);
        final var document = parser.parse("""
                :::panel
                Hello *world*.

                * First item
                * Second item
                :::

                After the panel.
                """, new Parser.ParserContext(null));
        // end::extension-panel-usage[]
        final var html = extensionHtml(document);
        assertTrue(html.contains("Hello <strong>world</strong>."), html);
        assertTrue(html.contains("<ul>"), html);
        assertTrue(html.contains("After the panel."), html);
        assertInstanceOf(OpenBlock.class, document.body().children().get(0));
        assertEquals(2, document.body().children().size());
    }

    @Test
    void styledListingExtensionExample() {
        // tag::extension-foo-usage[]
        final var parser = fooParser(Parser.SyntaxProfile.ASCIIDOCTOR);
        final var document = parser.parse("""
                [foo,myopt=1]
                ....
                dummy
                ....

                After the listing.
                """, new Parser.ParserContext(null));
        // end::extension-foo-usage[]
        final var listing = assertInstanceOf(Listing.class, document.body().children().get(0));
        assertEquals("dummy", listing.value());
        assertEquals("foo", listing.options().get(""));
        assertEquals("1", listing.options().get("myopt"));
        assertEquals(2, document.body().children().size());
        final var html = extensionHtml(document);
        assertTrue(html.contains("<pre>dummy</pre>"), html);
        assertTrue(html.contains("After the listing."), html);
    }

    // tag::extension-hello[]
    private Parser helloParser(final Parser.SyntaxProfile profile) {
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile)
                .registerInlineParser("hello", InlineStage.MACROS,
                        Precedence.AFTER_BUILTINS, () -> input -> {
                            if (!input.text().startsWith("hello:")) {
                                return ParseAttempt.decline();
                            }
                            final var end = input.text().indexOf("[]", "hello:".length());
                            if (end < 0) {
                                return ParseAttempt.decline();
                            }
                            return ParseAttempt.match(end + 2, accepted -> List.of(
                                    new Text(List.of(), "Hello, " + accepted.text().substring(6, end) + "!", Map.of())));
                        });
        return new Parser(configuration);
    }
    // end::extension-hello[]

    // tag::extension-panel[]
    private Parser panelParser(final Parser.SyntaxProfile profile) {
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile)
                .registerBlockParser("panel", Precedence.BEFORE_BUILTINS, () -> input -> {
                    if (!":::panel".equals(input.line(0))) {
                        return ParseAttempt.decline();
                    }
                    for (int i = 1; i < input.lineCount(); i++) {
                        if (":::".equals(input.line(i))) {
                            final var close = i;
                            return ParseAttempt.match(close + 1, accepted -> List.of(new OpenBlock(
                                    close == 1 ? List.of() : accepted.parseBlocks(1, close), accepted.options())));
                        }
                    }
                    return ParseAttempt.decline();
                });
        return new Parser(configuration);
    }
    // end::extension-panel[]

    // tag::extension-foo[]
    private Parser fooParser(final Parser.SyntaxProfile profile) {
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile)
                .registerBlockParser("foo", Precedence.BEFORE_BUILTINS, () -> input -> {
                    if (!"foo".equals(input.options().get("")) || !"....".equals(input.line(0))) {
                        return ParseAttempt.decline();
                    }
                    for (int i = 1; i < input.lineCount(); i++) {
                        if ("....".equals(input.line(i))) {
                            final var close = i;
                            return ParseAttempt.match(close + 1, accepted -> {
                                final var content = new StringBuilder();
                                for (int line = 1; line < close; line++) {
                                    if (line > 1) {
                                        content.append('\n');
                                    }
                                    content.append(accepted.line(line));
                                }
                                return List.of(new Listing(content.toString(), accepted.options()));
                            });
                        }
                    }
                    return ParseAttempt.decline();
                });
        return new Parser(configuration);
    }
    // end::extension-foo[]

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void extensionBoundaries(final Parser.SyntaxProfile profile) {
        final var context = new Parser.ParserContext(null);
        final var hello = helloParser(profile);
        assertTrue(extensionHtml(hello.parse("Before hello:World[] after.", context))
                .contains("<p>Before Hello, World! after.</p>"));
        assertTrue(extensionHtml(hello.parse("hello:\uD83C\uDF0D[]!", context)).contains("Hello, \uD83C\uDF0D!!"));
        assertEquals(new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse("hello:World", context),
                hello.parse("hello:World", context));

        final var panel = panelParser(profile);
        final var empty = panel.parse(":::panel\n:::\n\nAfter.", context);
        assertTrue(assertInstanceOf(OpenBlock.class, empty.body().children().get(0)).children().isEmpty());
        assertEquals(2, empty.body().children().size());
        final var nested = panel.parse(":::panel\nHello *world*.\n\n* One\n* Two\n:::\n\nAfter.", context);
        final var nestedHtml = extensionHtml(nested);
        assertTrue(nestedHtml.contains("Hello <strong>world</strong>."), nestedHtml);
        assertTrue(nestedHtml.contains("<ul>"), nestedHtml);
        assertEquals(2, nested.body().children().size());

        final var foo = fooParser(profile);
        final var literal = foo.parse("[foo,myopt=1]\n....\n*not bold*\nhello:World[]\n....\n\nAfter.", context);
        final var listing = assertInstanceOf(Listing.class, literal.body().children().get(0));
        assertEquals("*not bold*\nhello:World[]", listing.value());
        assertEquals("1", listing.options().get("myopt"));
        final var literalHtml = extensionHtml(literal);
        assertTrue(literalHtml.contains("*not bold*\nhello:World[]"), literalHtml);
        assertFalse(literalHtml.contains("<strong>not bold</strong>"), literalHtml);
        assertEquals(2, literal.body().children().size());
        assertEquals("", assertInstanceOf(Listing.class,
                foo.parse("[foo,myopt=1]\n....\n....", context).body().children().get(0)).value());

        final var plain = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        for (final var source : List.of(":::panel\nUnterminated.", ":::other\nText.\n:::",
                "[bar,myopt=1]\n....\ndummy\n....", "....\ndummy\n....",
                "[foo,myopt=1]\n....\nUnterminated.")) {
            final var extended = source.startsWith(":::") ? panel : foo;
            assertEquals(plain.parse(source, context), extended.parse(source, context), source);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void extensionGuideRendersPublishedExamples(final Parser.SyntaxProfile profile) throws IOException {
        final var source = Path.of("../_documentation/src/main/minisite/content/asciidoc-java-extensions.adoc");
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile)
                .setGlobalAttributes(Map.of("asciidoc-java-examples",
                        Path.of("src/test/java/io/yupiik/asciidoc").toAbsolutePath().toString())));
        final var document = parser.parse(Files.readString(source),
                new Parser.ParserContext(ContentResolver.of(source.toAbsolutePath().getParent())));
        final var html = extensionHtml(document);
        for (final var literal : List.of("Before hello:World[] after.", ":::panel", "[foo,myopt=1]",
                "Hello *world*.", "* First item", "After the listing.",
                "registerInlineParser", "registerBlockParser", "accepted.parseBlocks(1, close)",
                "new Listing(content.toString(), accepted.options())")) {
            assertTrue(html.contains(literal), literal);
        }
        assertFalse(html.contains("include::{asciidoc-java-examples}"), html);
        assertEquals("asciidoc-java-model.html", document.header().attributes().get("minisite-nav-prev-link"));
    }

    private String extensionHtml(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    @Test
    void pagesIncludeExistingTags() throws IOException {
        final var minisite = Path.of("../_documentation/src/main/minisite");
        final var examples = Path.of("src/test/java/io/yupiik/asciidoc");
        final var source = examples.resolve("DocumentationExamplesTest.java");
        final var prefix = "include::{asciidoc-java-examples}/";
        final var included = new TreeSet<String>();
        try (final var pages = Files.newDirectoryStream(minisite.resolve("content"), "asciidoc-java*.adoc")) {
            for (final var page : pages) {
                for (final var line : Files.readAllLines(page)) {
                    if (!line.startsWith("include::") || !line.contains("DocumentationExamplesTest.java[")) {
                        continue;
                    }
                    assertTrue(line.startsWith(prefix), () -> page + " does not include from {asciidoc-java-examples}: " + line);
                    final var open = line.indexOf('[');
                    final var target = examples.resolve(line.substring(prefix.length(), open));
                    assertTrue(Files.exists(target) && Files.isSameFile(source, target), () -> page + " includes " + target);
                    final var tagAt = line.indexOf("tag=", open);
                    assertTrue(tagAt > 0, () -> page + " includes the whole file: " + line);
                    final var from = tagAt + "tag=".length();
                    final var comma = line.indexOf(',', from);
                    final var close = line.indexOf(']', from);
                    included.add(line.substring(from, comma < 0 || close < comma ? close : comma));
                }
            }
        }
        final var lines = Files.readAllLines(source);
        assertEquals(markers(lines, "// tag::"), included);
        assertEquals(markers(lines, "// end::"), included);
    }

    private Set<String> markers(final List<String> lines, final String marker) {
        final var names = new TreeSet<String>();
        for (final var line : lines) {
            final var text = line.strip();
            if (text.startsWith(marker) && text.endsWith("[]")) {
                names.add(text.substring(marker.length(), text.length() - "[]".length()));
            }
        }
        return names;
    }
}

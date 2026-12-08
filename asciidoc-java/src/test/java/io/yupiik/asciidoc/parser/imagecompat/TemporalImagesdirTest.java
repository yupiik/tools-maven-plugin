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
package io.yupiik.asciidoc.parser.imagecompat;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.renderer.Visitor;
import io.yupiik.asciidoc.renderer.VisitorSibling;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import io.yupiik.asciidoc.renderer.pdf.FoRenderer;
import io.yupiik.asciidoc.renderer.pdf.PdfConfiguration;
import io.yupiik.asciidoc.renderer.uri.DataResolver;
import io.yupiik.asciidoc.renderer.uri.DataUri;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TemporalImagesdirTest {
    private static final String TEMPORAL = """
            = Assets
            :imagesdir: one

            image::first.png[First,role=wide]

            Inline image:first-inline.png[Inline].

            :imagesdir: two

            image::second.png[Second]

            Inline image:second-inline.png[Inline].
            """;
    private static final List<String> TARGETS = List.of("one/first.png", "one/first-inline.png", "two/second.png", "two/second-inline.png");
    private static final Parser.ParserContext EMPTY = new Parser.ParserContext((ref, charset) -> Optional.empty());

    @Test
    void snapshotsInlineAndBlockImagesWithoutRewritingLabelsOrOptions() {
        final var document = new Parser().parse(TEMPORAL, EMPTY);
        final var images = images(document);
        assertEquals(List.of("first.png", "first-inline.png", "second.png", "second-inline.png"), images.stream().map(Macro::label).toList());
        assertEquals(List.of("one", "one", "two", "two"), images.stream().map(it -> it.options().get("imagesdir")).toList());
        assertEquals("wide", images.get(0).options().get("role"));
        assertEquals("First", images.get(0).options().get(""));
        assertFalse(images.get(0).inline());
        assertTrue(images.get(1).inline());
        assertEquals(TARGETS, images.stream().map(it -> new VisitorSibling().imageTarget(it, key -> "wrong")).toList());
    }

    @Test
    void htmlMarkdownAndFoObserveTheSameTemporalTargets() {
        final var document = new Parser().parse(TEMPORAL, EMPTY);
        final var html = html(document, Map.of());
        // Markdown has no Ruby backend oracle here: verify the observable emitted link destinations.
        final var markdown = new GithubFlavoredMarkdownRenderer();
        markdown.visit(document);
        final var resolved = new ArrayList<String>();
        try (final var resolver = new DataResolver(Path.of(".")) {
            @Override
            public DataUri apply(final String target) {
                resolved.add(target);
                return new DataUri(() -> new ByteArrayInputStream(new byte[]{1, 2, 3}), "image/png");
            }
        }) {
            final var fo = new FoRenderer(new PdfConfiguration().setResolver(resolver));
            fo.visit(document);
            assertTrue(fo.result().contains("fo:external-graphic"));
        }
        assertEquals(TARGETS, resolved);
        for (final var target : TARGETS) {
            assertTrue(html.contains("src=\"" + target + "\""), html);
            assertTrue(markdown.result().contains("](" + target + ")"), markdown.result());
        }
        assertFalse(html.contains("one/second.png"));
    }

    @Test
    void globalFallbackLocalPrecedenceAndEmptyValuesAreSnapshots() {
        final var parser = new Parser(Map.of("imagesdir", "global"));
        final var document = parser.parse("image::a.png[]\n\n:imagesdir: local\n\nimage::b.png[]\n\n:imagesdir:\n\nimage::c.png[]", EMPTY);
        assertEquals(List.of("global", "local", ""), images(document).stream().map(it -> it.options().get("imagesdir")).toList());
        assertTrue(html(document, Map.of("imagesdir", "caller")).contains("src=\"c.png\""));
    }

    @Test
    void directoryReferencesUseAttributesAtTheImagePosition() {
        final var document = new Parser(Map.of("root", "assets")).parse("""
                = Assets
                :part: one
                :imagesdir: {root}/{part}

                image::first.png[]

                :part: two
                :imagesdir: {root}/{part}

                image::second.png[]
                """, EMPTY);
        assertEquals(List.of("assets/one", "assets/two"), images(document).stream().map(it -> it.options().get("imagesdir")).toList());
    }

    @Test
    void markdownAndPdfAlsoKeepManualAstConfigurationFallback() {
        final var image = new Macro("image", "manual.png", Map.of(), true);
        final var markdown = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration().setAttributes(Map.of("imagesdir", "caller")));
        markdown.visitMacro(image);
        assertTrue(markdown.result().contains("](caller/manual.png)"));
        final var resolved = new ArrayList<String>();
        try (final var resolver = new DataResolver(Path.of(".")) {
            @Override
            public DataUri apply(final String target) {
                resolved.add(target);
                return new DataUri(() -> new ByteArrayInputStream(new byte[]{1, 2, 3}), "image/png");
            }
        }) {
            final var fo = new FoRenderer(new PdfConfiguration().setResolver(resolver).setAttributes(Map.of("imagesdir", "caller")));
            fo.visitMacro(image);
            assertEquals(List.of("caller/manual.png"), resolved);
        }
    }

    @Test
    void unconfiguredParserAndManualAstKeepRendererFallbackAndDoNotLeak() {
        final var parser = new Parser();
        parser.parse(TEMPORAL, EMPTY);
        final var unconfigured = parser.parse("image::plain.png[]", EMPTY);
        assertFalse(images(unconfigured).get(0).options().containsKey("imagesdir"));
        assertTrue(html(unconfigured, Map.of("imagesdir", "caller")).contains("src=\"caller/plain.png\""));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("imagesdir", "manual")));
        renderer.visitMacro(new Macro("image", "plain.png", Map.of(), false));
        assertTrue(renderer.result().contains("src=\"manual/plain.png\""));
        assertEquals("fallback/plain.png", new VisitorSibling().imageTarget("plain.png", key -> "fallback"));
        assertEquals("plain.png", new VisitorSibling().imageTarget(new Macro("image", "plain.png", Map.of("imagesdir", ""), true), key -> "fallback"));
    }

    @Test
    void absoluteExternalAndDataTargetsAreNotPrefixed() {
        for (final var target : List.of("/absolute/a.png", "https://example.org/a.png", "//example.org/a.png", "data:image/png;base64,AAAA")) {
            final var document = new Parser().parse(":imagesdir: one\n\nimage::" + target + "[]", EMPTY);
            assertEquals(target, new VisitorSibling().imageTarget(images(document).get(0), key -> "wrong"));
            assertTrue(html(document, Map.of()).contains("src=\"" + target + "\""));
        }
    }

    @Test
    void includesKeepOriginAndCallbackIdentityWithTheProjectedOptions(@TempDir final Path directory) throws IOException {
        Files.writeString(directory.resolve("part.adoc"), ":imagesdir: two\n\nimage::inside.png[]");
        final var seen = new ArrayList<Element>();
        final var spans = new ArrayList<SourceSpan>();
        final var document = new Parser().parse(directory.resolve("root.adoc"), List.of("= Assets", ":imagesdir: one", "", "image::before.png[]", "", "include::part.adoc[]", "", "image::after.png[]"),
                new Parser.ParserContext(ContentResolver.of(directory), (element, span) -> {
                    seen.add(element);
                    spans.add(span);
                }));
        final var images = images(document);
        assertEquals(List.of("one", "two", "two"), images.stream().map(it -> it.options().get("imagesdir")).toList());
        for (final var image : images) {
            final int index = seen.indexOf(image);
            assertTrue(index >= 0);
            assertSame(image, seen.get(index));
            if ("inside.png".equals(image.label())) {
                assertTrue(spans.get(index).file().toString().endsWith("part.adoc"));
            }
        }
    }

    private static List<Macro> images(final Document document) {
        final var images = new ArrayList<Macro>();
        new Visitor<Void>() {
            @Override
            public void visitMacro(final Macro macro) {
                if ("image".equals(macro.name())) {
                    images.add(macro);
                }
            }
        }.visit(document);
        return images;
    }

    private static String html(final Document document, final Map<String, String> attributes) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(attributes));
        renderer.visit(document);
        return renderer.result();
    }
}

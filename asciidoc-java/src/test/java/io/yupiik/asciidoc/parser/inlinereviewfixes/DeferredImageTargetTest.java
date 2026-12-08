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
package io.yupiik.asciidoc.parser.inlinereviewfixes;

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.pdf.FoRenderer;
import io.yupiik.asciidoc.renderer.pdf.PdfConfiguration;
import io.yupiik.asciidoc.renderer.uri.DataResolver;
import io.yupiik.asciidoc.renderer.uri.DataUri;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeferredImageTargetTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void unknownTargetsRemainNativeWithPlainAndRichOptions(final Parser.SyntaxProfile profile) {
        for (final var options : List.of("", "Alt", "\"*Alt*\",title=\"*Title*\",width=42")) {
            for (final var outside : List.of("", " {known} {unknown}")) {
                for (final var separator : List.of(":", "::")) {
                    final var document = parser(profile).parse(":known: visible\n\nimage" + separator +
                            "{picture}[" + options + "]" + outside, new Parser.ParserContext(null));
                    final var images = document.body().children().stream().flatMap(DeferredImageTargetTest::descendants)
                            .filter(Macro.class::isInstance).map(Macro.class::cast).toList();
                    assertEquals(1, images.size(), document.toString());
                    final var image = images.get(0);
                    assertEquals("image", image.name());
                    assertEquals("{picture}", image.label());
                    assertEquals(separator.equals(":"), image.inline());
                    assertFalse(image.options().values().stream().anyMatch(value -> value.contains("<strong>")));
                    if (options.contains("*Alt*")) {
                        assertNotNull(ParsingOptions.optionList(image.options()));
                        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                                .setAttributes(Map.of("picture", "local.png", "noheader", "true", "nofooter", "true")));
                        renderer.visit(document);
                        assertTrue(renderer.result().contains("alt=\"<strong>Alt</strong>\""), renderer.result());
                        assertTrue(renderer.result().contains("<strong>Title</strong>"), renderer.result());
                    }
                    if (!outside.isEmpty()) {
                        assertTrue(document.body().children().stream().flatMap(DeferredImageTargetTest::descendants)
                                .anyMatch(element -> element instanceof Attribute attribute && attribute.attribute().equals("unknown")));
                        assertTrue(document.toString().contains("visible"), document.toString());
                    }
                }
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void runtimeImagesdirAndCustomResolverKeepTheirLifecycle(final Parser.SyntaxProfile profile) {
        for (final var options : List.of("", "\"*Alt*\",title=\"*Title*\",width=42")) {
            for (final var outside : List.of("", "\n\n{known}")) {
                final var document = parser(profile).parse("= Guide\n:known: visible\n\nimage::{picture}[" + options + "]" + outside,
                        new Parser.ParserContext(null));
                final var targets = new ArrayList<String>();
                final var closed = new ArrayList<Boolean>();
                try (final var resolver = new DataResolver(Path.of(".")) {
                    @Override
                    public DataUri apply(final String target) {
                        targets.add(target);
                        return new DataUri(() -> new ByteArrayInputStream(new byte[]{1, 2, 3}), "image/png");
                    }

                    @Override
                    public void close() {
                        closed.add(true);
                        super.close();
                    }
                }) {
                    final var renderer = new FoRenderer(new PdfConfiguration().setResolver(resolver)
                            .setAttributes(Map.of("imagesdir", "{root}/images", "root", "https://example.org", "picture", "local.png")));
                    renderer.visit(document);
                    assertEquals(List.of("https://example.org/images/local.png"), targets);
                    assertTrue(renderer.result().contains("src=\"data:image/png;base64,AQID\""), renderer.result());
                    assertTrue(closed.isEmpty());
                }
                assertEquals(List.of(true), closed);
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void escapedImagesAndDisabledMacrosDoNotGainNativeIdentity(final Parser.SyntaxProfile profile) {
        for (final var source : List.of("\\image::{picture}[]", "[subs=\"quotes,attributes\"]\nimage::{picture}[]")) {
            final var document = parser(profile).parse(":known: visible\n\n" + source + " {known}", new Parser.ParserContext(null));
            assertFalse(document.body().children().stream().flatMap(DeferredImageTargetTest::descendants).anyMatch(Macro.class::isInstance),
                    document.toString());
        }
    }

    private static Parser parser(final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile));
    }

    private static Stream<Element> descendants(final Element element) {
        return element instanceof Paragraph paragraph ? paragraph.children().stream().flatMap(DeferredImageTargetTest::descendants) : Stream.of(element);
    }
}

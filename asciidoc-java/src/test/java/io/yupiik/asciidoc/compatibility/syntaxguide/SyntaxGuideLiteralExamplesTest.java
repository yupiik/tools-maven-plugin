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
package io.yupiik.asciidoc.compatibility.syntaxguide;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.uri.DataResolver;
import io.yupiik.asciidoc.renderer.uri.DataUri;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SyntaxGuideLiteralExamplesTest {
    private static final String NESTED_IMAGE = "link:url[image:a.png[alt,width=100]]";
    private static final Path MINISITE = Path.of("../_documentation/src/main/minisite");

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void actualGuideDisplaysSyntheticAssetsAsCompleteLiteralCode(final Parser.SyntaxProfile profile) throws IOException {
        // Override only for the inverse run on the saved physical pre-edit document.
        final var source = Path.of(System.getProperty("syntaxguide.source",
                MINISITE.resolve("content/asciidoc-java-syntax.adoc").toString()));
        final var images = MINISITE.resolve("images");
        for (final var target : List.of("a.png", "path", "my file.png", "url")) {
            assertFalse(Files.exists(images.resolve(target)), "Synthetic target must not be supplied: " + target);
        }
        // The guide includes its profile example from the executable Java test source,
        // using the same include attribute as the documentation generator.
        final var examples = Path.of("src/test/java/io/yupiik/asciidoc").toAbsolutePath();
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile)
                .setGlobalAttributes(Map.of("asciidoc-java-examples", examples.toString()));
        final var document = new Parser(configuration).parse(Files.readString(source),
                new Parser.ParserContext(ContentResolver.of(source.toAbsolutePath().getParent())));
        // Deliberately use the real data-uri resolver: an accidental image execution must fail, not be suppressed.
        final var output = render(document, new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAssetsBase(MINISITE).setAttributes(Map.of("data-uri", "true", "imagesdir", "images")));
        assertTrue(output.contains(".setSyntaxProfile(Parser.SyntaxProfile.ASCIIDOCTOR)"), output);
        assertLiteralCode(output, NESTED_IMAGE);
        assertLiteralCode(output, "image:path[alt]");
        assertEquals(2, output.split("<code>image:my file.png\\[alt]</code>", -1).length - 1, output);
        assertLiteralCode(output, "![alt](url)");
        assertFalse(output.contains("<img"), output);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void macroExecutionRemainsEnabledUnlessExplicitlyProtectedOrDisabled(final Parser.SyntaxProfile profile) {
        for (final var source : List.of(NESTED_IMAGE, "`" + NESTED_IMAGE + "`",
                "[subs=\"-macros,+macros\"]\n" + NESTED_IMAGE)) {
            final var failure = assertThrows(AssetExecution.class,
                    () -> controlledRender(parser(profile).parse(source, new Parser.ParserContext(null))), source);
            assertEquals("a.png", failure.getMessage());
        }
        for (final var source : List.of("`+" + NESTED_IMAGE + "+`", "`pass:specialcharacters[" + NESTED_IMAGE + "]`",
                "[subs=\"-macros\"]\n`" + NESTED_IMAGE + "`")) {
            final var output = controlledRender(parser(profile).parse(source, new Parser.ParserContext(null)));
            assertLiteralCode(output, NESTED_IMAGE);
            assertFalse(output.contains("<a href=\"url\""), output);
        }
        final var disabled = controlledRender(parser(profile).parse("[subs=\"-macros\"]\n" + NESTED_IMAGE,
                new Parser.ParserContext(null)));
        assertTrue(disabled.contains(NESTED_IMAGE), disabled);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void defaultManuallyConstructedCodeRemainsLiteral(final Parser.SyntaxProfile profile) {
        final var header = parser(profile).parse("", new Parser.ParserContext(null)).header();
        final var document = new Document(header, new Body(List.of(new Code(NESTED_IMAGE, Map.of(), true, List.of()))));
        assertLiteralCode(controlledRender(document), NESTED_IMAGE);
    }

    private static Parser parser(final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile));
    }

    private static String controlledRender(final Document document) {
        return render(document, new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAssetsBase(MINISITE).setAttributes(Map.of("data-uri", "true"))
                .setResolver(new DataResolver(MINISITE) {
                    @Override
                    public DataUri apply(final String target) {
                        // Observe execution without opening or inventing any asset.
                        throw new AssetExecution(target);
                    }
                }));
    }

    private static String render(final Document document, final AsciidoctorLikeHtmlRenderer.Configuration configuration) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration);
        renderer.visit(document);
        return renderer.result();
    }

    private static void assertLiteralCode(final String output, final String literal) {
        assertTrue(output.contains("<code>" + literal + "</code>"), output);
    }

    private static final class AssetExecution extends RuntimeException {
        private AssetExecution(final String target) {
            super(target);
        }
    }
}

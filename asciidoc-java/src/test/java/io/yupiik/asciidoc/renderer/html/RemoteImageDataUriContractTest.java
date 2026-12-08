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

import io.yupiik.asciidoc.model.ConditionalBlock;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.renderer.VisitorSibling;
import io.yupiik.asciidoc.renderer.uri.DataResolver;
import io.yupiik.asciidoc.renderer.uri.DataUri;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RemoteImageDataUriContractTest {
    // Unabridged target from the pinned JAAS login-modules.adoc:7, not a fetched badge.
    private static final String JAAS_URI = "https://img.shields.io/maven-central/v/io.yupiik.jaas/jaas-login-modules?color=00b2ef&label=Last%20Release&logoColor=00b2ef&logo=data%3Aimage%2Fpng%3Bbase64%2CiVBORw0KGgoAAAANSUhEUgAAACAAAAAqCAYAAADS4VmSAAAAAXNSR0IArs4c6QAABGdJREFUWEedmF2I3FQUx%2F9nZrYzq7ttMtuK32B90WpFEbtUW2T7UqqbjIgM%2BKQP%2BmAfBUEFP0H7oo%2BiIgg%2BqRUqk%2BwWRXTFj9UWoVIp7UN1H9QitTvJMtpOd3dydDI7k9zk3syd5C25557zO1%2F3I4S8z3xzJzp0MpweBDfioanf86iiPJPCOY7HwlzbzKUr1yQ4XgAgOZdhm4VRHcoLIHrft5ojCqMDiKF%2FGlQkcOfNgecjQowGcKS5ByX6NmUsDrXOe%2FFw9TvdVIwGEDdUNiawn%2F4NDR0%2BP4HKWCtPFPQBXP8EmO9UGonDEf0My7hLJwr6AHEDqjzryCSo9ACEtuM%2FYVevl3rneH8D2LoxptWWugBR2w2r8hGjMBxAaDt6BrbxRmZuHf81gJ%2FXLchsgEbzQRDN6SobyMWhmWdRq86roLMB4ooKVMWs4Q0Uuf4jYP4kfKfONKytxwdjR1vbsL5%2BXgdcDeD6J8G8U6vtukLJ2hDb8hdYxh2yKKgBsorJ9QJwYjMiMKzEZqRRkHKAhrcKwliPmC7ANrYN6A%2Bf2oTKtZelOW1%2FUUK93oml6RKYK%2BE7Yw01c1NyXhpggSto%2BZe0Qh%2FgMQBFFPC%2BlvykMY4Zasch0gBC4RUfx%2BzmDwYT5lem0Ql%2BTBkTWjW4HfbUqVhHvALgRRWgCDDXmkGw%2FpWWN%2BXLE9h%2FdW8z%2BtQzUETUIVkFWSjtw%2BzkQt%2BGCBD3pG2UUKcon43mCRBpbkZYhGXeF9UNj6PiX5Q5FgE4zUWAdmt5n2czEtLEP8Cu3huWeCxX6vVenHwadnWHtAsc7zcAN43iRA9gmAGNftZ05A8A18UBCQtcQstf06JmfhS16kdS7%2FsfHf9ZgA9p6Zs0xkjwngsHUNvyWeTNch0ofKxUpiIRNiO6BzXjp4Fow38OxK9HXZC8YDAfRK36dio1JaOCB0i%2BAiZBjvx1FcbKn8MyxWOZ670MxkviQuR4vwLYnnKG2QeRsfG9A9ssZYY%2Ba9BpXgRoPCVCWOwVoXvhFnDxtFLHsFOQTirS1rfDNpbSS3HD64Agv2JR8VZYm88MKcJ9AH8plWEEqJlFMQVq%2Bq8B3K8Y%2Fga2KY45XrfQ7s6Ea%2F9zBeo3RBud5IIJzPmmePJZ2QUOjuXKf6GzA0FpL8DvqjpJTIG7%2FCq48EIoTPQULOMdwXCyY%2BRU6eO4cDrCDCyzG92eGaUBWeE5%2FlsAH8yMBvMh1KrRqbgvrFhNIwDXOwfGNdJQOZ4PYMtIaWAso2b2LynJHxrHYZvTsQgwwfG7Px16T9f7bi0E3FQbDZ4ECu%2BF490lmuhDpWz%2FIiuJgmQzoiWAox1N1LoK2yyHn5zlJ2IA0dnf9dfArFq0ugeYK%2BOOSgAkfhBcWKYt1osCoC%2Fk%2BsfAvCszbbZJQwCC3bCnojNgXJsqAkmLzsoBIDgqBRkAuP5ZMN88EGqfK6N%2B22omvS5AX8nCUgUtI74IfQ%2Fb3DP8cqqiGBVAoSc%2FQFiIG%2F8K825W%2F%2Bv4D2sg4qMfRFPFAAAAAElFTkSuQmCC";
    private static final byte[] SVG = "<svg xmlns=\"http://www.w3.org/2000/svg\"><path d=\"M0 0h1v1z\"/></svg>".getBytes(UTF_8);
    // Actual MiniSite Java implicit options plus the original JAAS manifest/version values.
    private static final Map<String, String> ATTRIBUTES = Map.of(
            "noheader", "true", "data-uri", "true", "imagesdir", "images",
            "groupId", "io.yupiik.jaas", "artifactId", "jaas-login-modules", "projectVersion", "1.0.3-SNAPSHOT");

    @Test
    void exactJaasDirectiveStaysExternalWithoutResolverApply() {
        final var resolver = new CountingResolver();
        final var html = render("image::" + JAAS_URI + "[]", ATTRIBUTES, resolver);
        assertEquals(JAAS_URI, imageSource(html));
        assertEquals(1, html.split("<img ", -1).length - 1);
        assertFalse(html.contains("src=\"data:"), html);
        assertUnused(resolver);
    }

    @Test
    void nativeAttributesAndNormalInlineLinkSerializationSurviveDenial() {
        final var resolver = new CountingResolver();
        final var html = render("= Images\n:badge: " + JAAS_URI + "\n\nBefore image:{badge}[alt=\"JAAS badge\",width=120,height=42,link=https://example.invalid/release,role=badge] after.", ATTRIBUTES, resolver);
        assertEquals(JAAS_URI, imageSource(html));
        assertTrue(html.contains("alt=\"JAAS badge\" width=\"120\" height=\"42\""), html);
        assertTrue(html.contains("href=\"https://example.invalid/release\""), html);
        assertTrue(html.contains("Before ") && html.contains(" after."), html);
        assertTrue(html.contains("</a>"), html);
        assertUnused(resolver);
    }

    @Test
    void configuredAndHeaderOptInUsePresenceEvenForLiteralFalse() {
        // Java presence-policy contracts; not additional measured Ruby reference cases.
        for (final var value : List.of("", "true", "false")) {
            for (final boolean header : List.of(false, true)) {
                final var resolver = new CountingResolver();
                final var source = header ? "= Images\n:allow-uri-read: " + value + "\n\nimage::" + JAAS_URI + "[JAAS]" :
                        "image::" + JAAS_URI + "[JAAS]";
                final var html = render(source, header ? ATTRIBUTES : attributes("allow-uri-read", value), resolver);
                assertEmbedded(html);
                assertEquals(List.of(JAAS_URI), resolver.targets);
                assertEquals(1, resolver.opens);
                assertEquals(1, resolver.streamCloses);
            }
        }
    }

    @Test
    void explicitHeaderUnsetDeniesConfiguredOptIn() {
        for (final var unset : List.of(":allow-uri-read!:", ":!allow-uri-read:")) {
            final var resolver = new CountingResolver();
            final var html = render("= Images\n" + unset + "\n\nimage::" + JAAS_URI + "[]",
                    attributes("allow-uri-read", ""), resolver);
            assertEquals(JAAS_URI, imageSource(html));
            assertUnused(resolver);
        }
    }

    @Test
    void retainedImageUnsetDeniesAndAuthoredImageOptionDoesNotGrantPermission() {
        final var attributes = AttributeEnvironment.copyOf(Map.of("allow-uri-read", ""));
        attributes.remove("allow-uri-read");
        final var options = ParsingOptions.retain(attributes, null);
        final var resolver = new CountingResolver();
        final var renderer = renderer(attributes("allow-uri-read", ""), resolver, new VisitorSibling());
        renderer.visitMacro(new Macro("image", JAAS_URI, options, true));
        assertEquals(JAAS_URI, imageSource(renderer.result()));
        assertUnused(resolver);

        final var authored = new CountingResolver();
        assertEquals(JAAS_URI, imageSource(render("image::" + JAAS_URI + "[allow-uri-read=true]", ATTRIBUTES, authored)));
        assertUnused(authored);
    }

    @Test
    void localCustomResolverKeepsRawArgumentAndClosesLazyContent() {
        final var resolver = new CountingResolver();
        assertUnused(resolver);
        final var html = render("image::local.svg[Local SVG,width=12,height=8]", ATTRIBUTES, resolver);
        assertEquals(1, resolver.opens);
        assertEquals(1, resolver.streamCloses);
        assertEquals(List.of("local.svg"), resolver.targets); // not images/local.svg
        assertEmbedded(html);
        assertTrue(html.contains("alt=\"Local SVG\" width=\"12\" height=\"8\""), html);
    }

    @Test
    void defaultResolverStillEmbedsLocalSvg(@TempDir final Path base) throws IOException {
        Files.createDirectories(base.resolve("images"));
        Files.write(base.resolve("images/local.svg"), SVG);
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(ATTRIBUTES).setAssetsBase(base));
        renderer.visit(parse("image::local.svg[Local]", ATTRIBUTES));
        // MIME spelling is platform-dependent; compare the observable payload bytes.
        assertEmbedded(renderer.result());
    }

    @Test
    void disabledDataUriAndExistingExclusionsNeverResolve() {
        for (final var mode : List.of("false", "absent")) {
            final var attrs = new HashMap<>(ATTRIBUTES);
            if ("absent".equals(mode)) {
                attrs.remove("data-uri");
            } else {
                attrs.put("data-uri", mode);
            }
            attrs.put("allow-uri-read", "");
            final var resolver = new CountingResolver();
            assertEquals(JAAS_URI, imageSource(render("image::" + JAAS_URI + "[]", attrs, resolver)));
            assertUnused(resolver);
        }
        final var resolver = new CountingResolver();
        assertEquals(JAAS_URI, imageSource(render("image::" + JAAS_URI + "[skip-data-uri=]",
                attributes("allow-uri-read", ""), resolver)));
        assertEquals("data:image/svg+xml;base64,PHN2Zy8+", imageSource(render(
                "image::data:image/svg+xml;base64,PHN2Zy8+[]", attributes("allow-uri-read", ""), resolver)));
        assertUnused(resolver);
    }

    @Test
    void httpAndEffectiveHttpTargetAreGuardedWithoutChangingCustomRawArgument() {
        for (final var target : List.of("http://example.invalid/badge.svg", "https://example.invalid/badge.svg")) {
            final var resolver = new CountingResolver();
            assertEquals(target, imageSource(render("image::" + target + "[]", ATTRIBUTES, resolver)));
            assertUnused(resolver);
        }
        final var remoteDir = attributes("imagesdir", "https://example.invalid/images");
        final var denied = new CountingResolver();
        assertEquals("https://example.invalid/images/local.svg", imageSource(render("image::local.svg[]", remoteDir, denied)));
        assertUnused(denied);

        final var sibling = new VisitorSibling() {
            @Override
            public String imageTarget(final Macro macro, final ConditionalBlock.Context context) {
                return "https://example.invalid/custom/" + macro.label();
            }
        };
        final var customDenied = new CountingResolver();
        final var deniedRenderer = renderer(ATTRIBUTES, customDenied, sibling);
        deniedRenderer.visit(parse("image::local.svg[]", ATTRIBUTES));
        assertEquals("https://example.invalid/custom/local.svg", imageSource(deniedRenderer.result()));
        assertUnused(customDenied);

        final var customAllowed = new CountingResolver();
        final var allowedRenderer = renderer(attributes("allow-uri-read", "false"), customAllowed, sibling);
        allowedRenderer.visit(parse("image::local.svg[]", ATTRIBUTES));
        assertEmbedded(allowedRenderer.result());
        assertEquals(List.of("local.svg"), customAllowed.targets);
        assertEquals(1, customAllowed.opens);
        assertEquals(1, customAllowed.streamCloses);
    }

    @Test
    void localAndOptInFailuresAreNotSwallowedIncludingLazyContentFailure() {
        for (final var target : List.of("missing.svg", JAAS_URI)) {
            final var failure = new IllegalStateException("resolver sentinel");
            final var resolver = new CountingResolver() {
                @Override
                public DataUri apply(final String raw) {
                    throw failure;
                }
            };
            final var renderer = renderer(attributes("allow-uri-read", ""), resolver, new VisitorSibling());
            assertSame(failure, assertThrows(IllegalStateException.class,
                    () -> renderer.visit(parse("image::" + target + "[]", ATTRIBUTES))));
            renderer.result(); // release after the expected failure; no exception fallback is claimed
        }
        final var failure = new IllegalStateException("lazy local sentinel");
        final var resolver = new CountingResolver() {
            @Override
            public DataUri apply(final String raw) {
                return new DataUri(() -> {
                    throw failure;
                }, "image/svg+xml");
            }
        };
        final var renderer = renderer(ATTRIBUTES, resolver, new VisitorSibling());
        assertSame(failure, assertThrows(IllegalStateException.class,
                () -> renderer.visit(parse("image::missing.svg[]", ATTRIBUTES))));
        renderer.result();
        // Remote opt-in warning/fallback (reference case 05) deliberately remains phase 2.
    }

    private static Map<String, String> attributes(final String name, final String value) {
        final var attributes = new HashMap<>(ATTRIBUTES);
        attributes.put(name, value);
        return attributes;
    }

    private static Document parse(final String source, final Map<String, String> attributes) {
        return new Parser(new Parser.Configuration().setGlobalAttributes(attributes)
                .setSyntaxProfile(Parser.SyntaxProfile.ASCIIDOCTOR))
                .parse(source, new Parser.ParserContext((ref, charset) -> Optional.empty()));
    }

    private static AsciidoctorLikeHtmlRenderer renderer(final Map<String, String> attributes,
                                                       final CountingResolver resolver, final VisitorSibling sibling) {
        return new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(attributes).setAssetsBase(Path.of(".")).setResolver(resolver), sibling);
    }

    private static String render(final String source, final Map<String, String> attributes, final CountingResolver resolver) {
        final var renderer = renderer(attributes, resolver, new VisitorSibling());
        renderer.visit(parse(source, attributes));
        return renderer.result();
    }

    private static String imageSource(final String html) {
        assertTrue(html.contains("<img src=\""), html);
        final int start = html.indexOf("<img src=\"") + "<img src=\"".length();
        return html.substring(start, html.indexOf('"', start)).replace("&amp;", "&");
    }

    private static void assertEmbedded(final String html) {
        final var source = imageSource(html);
        assertTrue(source.startsWith("data:"), html);
        assertTrue(source.contains(";base64,"), html);
        assertArrayEquals(SVG, Base64.getDecoder().decode(source.substring(source.indexOf(',') + 1)));
    }

    private static void assertUnused(final CountingResolver resolver) {
        assertEquals(List.of(), resolver.targets);
        assertEquals(0, resolver.opens);
        assertEquals(0, resolver.streamCloses);
    }

    private static class CountingResolver extends DataResolver {
        private final List<String> targets = new ArrayList<>();
        private int opens;
        private int streamCloses;

        private CountingResolver() {
            super(Path.of("."));
        }

        @Override
        public DataUri apply(final String raw) {
            targets.add(raw);
            return new DataUri(() -> {
                opens++;
                return new ByteArrayInputStream(SVG) {
                    @Override
                    public void close() throws IOException {
                        streamCloses++;
                        super.close();
                    }
                };
            }, "image/svg+xml");
        }
    }
}

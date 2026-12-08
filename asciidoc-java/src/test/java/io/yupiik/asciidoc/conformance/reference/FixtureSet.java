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
package io.yupiik.asciidoc.conformance.reference;

import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Test-only shared fixture reader; never captures or updates expected output from the candidate. */
public final class FixtureSet {
    private static final String RUNNER = "conformance/reference/capture.rb";
    private static final Pattern SAFE_ID = Pattern.compile("[a-z0-9-]+");
    private static final Pattern SOURCE_NAME = Pattern.compile("[a-z0-9-]+\\.adoc");
    private static final Pattern REVISION = Pattern.compile("[0-9a-f]{40}");
    private static final Pattern SHA256 = Pattern.compile("[a-f0-9]{64}");
    private static final List<String> FOLDERS = List.of("conformance/reference", "corpus/tools", "corpus/fusion", "corpus/quarkus");

    private FixtureSet() {
        // no instances
    }

    public static List<Fixture> all() {
        return FOLDERS.stream().flatMap(folder -> load(folder).stream()).toList();
    }

    public static List<Fixture> load(final String folder) {
        final var manifest = properties(resource(folder + "/manifest.properties"));
        assertEquals("1", manifest.getProperty("schema"), folder);
        final var ids = Arrays.asList(required(manifest, "ids").split(","));
        assertEquals(ids.size(), new HashSet<>(ids).size(), "Duplicate fixture ID in " + folder);
        return ids.stream().map(id -> {
            assertTrue(SAFE_ID.matcher(id).matches(), "Unsafe fixture ID: " + id);
            return new Fixture(folder, id, manifest);
        }).toList();
    }

    public static String resource(final String name) {
        try (final var stream = FixtureSet.class.getResourceAsStream('/' + name)) {
            if (stream == null) {
                throw new IllegalArgumentException("Missing fixture resource: " + name);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        } catch (final IOException e) {
            throw new IllegalStateException(name, e);
        }
    }

    private static Properties properties(final String value) {
        final var properties = new Properties();
        try (final var reader = new StringReader(value)) {
            properties.load(reader);
            return properties;
        } catch (final IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String required(final Properties properties, final String name) {
        final var value = properties.getProperty(name);
        assertNotNull(value, "Missing metadata: " + name);
        assertFalse(value.isBlank(), "Empty metadata: " + name);
        return value;
    }

    private static String sha256(final String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (final NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Public only to share this test utility across the reference and corpus test packages. */
    public record Fixture(String folder, String id, Properties manifest) {
        public String metadata(final String key) {
            return required(manifest, id + '.' + key);
        }

        public boolean blocked() {
            return "blocked".equals(metadata("status"));
        }

        public String source() {
            return resource(folder + '/' + metadata("source"));
        }

        public String expected() {
            assertFalse(blocked(), "Blocked fixtures have no oracle: " + id);
            return resource(folder + "/golden/" + id + ".html");
        }

        public String candidate() {
            assertFalse(blocked(), "Do not count incomplete input as a successful render: " + id);
            final var document = new Parser().parse(source(), new Parser.ParserContext((ref, encoding) -> {
                throw new IllegalStateException("Unstaged resolver request for " + id + ": " + ref);
            }));
            final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                    .setAttributes(Map.of("noheader", "true")));
            renderer.visit(document);
            return renderer.result();
        }

        public void verifyIntegrity() {
            assertTrue(required(manifest, "repository").startsWith("https://github.com/"));
            assertTrue(REVISION.matcher(required(manifest, "revision")).matches());
            assertEquals("Apache-2.0", required(manifest, "license"));
            required(manifest, "attribution");
            assertTrue(SOURCE_NAME.matcher(metadata("source")).matches());
            assertEquals(metadata("sha256"), sha256(source()), id + " source was changed without provenance review");
            metadata("origin");
            metadata("range");
            metadata("kind");
            assertTrue(List.of("ready", "blocked").contains(metadata("status")));
            if (folder.startsWith("corpus/")) {
                assertTrue(SHA256.matcher(metadata("upstream.sha256")).matches());
                assertTrue(resource(folder + "/LICENSE.txt").contains("Apache License"));
            }
            if (blocked()) {
                assertEquals("unstaged", metadata("generated"));
                assertFalse(metadata("missing").equals("none"));
                assertNull(FixtureSet.class.getResource('/' + folder + "/golden/" + id + ".html"),
                        "A blocked fixture must not have a misleading golden");
                return;
            }
            assertEquals("not-required", metadata("generated"));
            assertEquals("none", metadata("missing"));
            final var oracle = properties(resource(folder + "/golden/" + id + ".oracle.properties"));
            assertEquals("1", required(oracle, "schema"));
            assertEquals("ruby-asciidoctor", required(oracle, "processor"));
            assertEquals("2.0.26", required(oracle, "version"));
            assertEquals("0b99b39c9df884d4aec13bba45f03cdbab505769", required(oracle, "implementation.revision"));
            assertTrue(required(oracle, "runtime").startsWith("ruby "));
            assertEquals("html5-fragment-secure", required(oracle, "profile"));
            assertEquals(metadata("sha256"), required(oracle, "source.sha256"));
            assertEquals(sha256(expected()), required(oracle, "html.sha256"));
            assertEquals(sha256(resource(RUNNER)), required(oracle, "runner.sha256"));
        }
    }
}

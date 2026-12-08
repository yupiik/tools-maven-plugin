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
package io.yupiik.asciidoc.conformance.corpus;

import io.yupiik.asciidoc.conformance.reference.FixtureSet;
import io.yupiik.asciidoc.conformance.structure.HtmlStructure;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

class StagedToolsCorpusTest {
    private static final String FOLDER = "corpus/tools-staged";
    private static final String INCLUDE = "include::{asciidoc-java-examples}/DocumentationExamplesTest.java[tag=quickstart,indent=0]";
    private static final String OPEN = "// tag::quickstart[]";
    private static final String CLOSE = "// end::quickstart[]";

    @TempDir
    Path temporary;

    @Test
    void pinnedCompletePageAndIncludeReconstructOffline() throws Exception {
        final var metadata = new Properties();
        try (final var reader = new StringReader(resource("inputs.properties"))) {
            metadata.load(reader);
        }
        assertEquals("2ea33a5d89d7f73ad8e3f7edea3050a9c185288d", metadata.getProperty("revision"));
        for (final var name : List.of("page.adoc", "DocumentationExamplesTest.java.txt", "LICENSE.txt")) {
            assertEquals(metadata.getProperty(name + ".sha256"), digest(resource("inputs/" + name)), name);
        }
        assertEquals(resource("inputs/LICENSE.txt"), resource("LICENSE.txt"));
        assertEquals("_documentation/src/main/minisite/content/asciidoc-java.adoc", metadata.getProperty("page.adoc.origin"));
        assertEquals("asciidoc-java/src/test/java/io/yupiik/asciidoc/DocumentationExamplesTest.java",
                metadata.getProperty("DocumentationExamplesTest.java.txt.origin"));
        final var original = resource("inputs/page.adoc");
        assertEquals(FixtureSet.resource("corpus/tools/tools-quickstart-unstaged.adoc"), original);
        assertEquals(fixture().source(), assemble(original, resource("inputs/DocumentationExamplesTest.java.txt")));
        assertFalse(fixture().source().lines().anyMatch(line -> line.startsWith("include::")));
        fixture().verifyIntegrity();
    }

    @Test
    void tagProjectionDedentsWithoutChangingTheJavaExample() {
        assertEquals("before\nfirst\n  second\nafter\n", assemble("before\n" + INCLUDE + "\nafter\n",
                "ignored\n    " + OPEN + "\n    first\n      second\n    " + CLOSE + "\nignored\n"));
    }

    @Test
    void missingDuplicateOrUnknownDependenciesAreRejected() {
        final var page = resource("inputs/page.adoc");
        final var included = resource("inputs/DocumentationExamplesTest.java.txt");
        assertThrows(IllegalArgumentException.class, () -> assemble(page, ""));
        assertThrows(IllegalArgumentException.class, () -> assemble(page, included.replace(CLOSE, "")));
        assertThrows(IllegalArgumentException.class, () -> assemble(page, included + '\n' + OPEN));
        assertThrows(IllegalArgumentException.class, () -> assemble(page + '\n' + INCLUDE + '\n', included));
        assertThrows(IllegalArgumentException.class, () -> assemble(page + "\ninclude::generated.adoc[opts=optional]\n", included));
    }

    @Test
    void candidateRetainsTheCompleteExampleAndFinalCompatibilityWarning() {
        final var html = fixture().candidate();
        for (final var text : List.of("Quick start", "Where it is used", "Compatibility", "final var parser = new Parser();",
                "renderer.visit(doc);", "final var html = renderer.result();", "not 100% implemented yet")) {
            assertTrue(html.contains(text), "Complete staged page lost: " + text);
        }
        assertFalse(html.contains("include::{asciidoc-java-examples}"));
    }

    @Test
    void realTaggedIncludeMatchesTheIndependentlyExpandedSource() {
        final var calls = new AtomicInteger();
        final var document = new Parser(Map.of("asciidoc-java-examples", "examples")).parse(resource("inputs/page.adoc"),
                new Parser.ParserContext((reference, encoding) -> {
                    calls.incrementAndGet();
                    assertEquals("examples/DocumentationExamplesTest.java", reference);
                    return Optional.of(resource("inputs/DocumentationExamplesTest.java.txt").lines().toList());
                }));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        assertEquals(1, calls.get());
        assertEquals(fixture().candidate(), renderer.result());
    }

    @TestFactory
    Stream<DynamicTest> candidateReport() {
        final var mode = System.getProperty("asciidoc.toolsStaged", "off");
        if ("off".equals(mode)) {
            return Stream.empty();
        }
        if (!List.of("report", "strict").contains(mode)) {
            throw new IllegalArgumentException("asciidoc.toolsStaged must be off, report or strict");
        }
        return Stream.of(dynamicTest("complete staged Tools page: " + mode, () -> {
            fixture().verifyIntegrity();
            final var output = Path.of(System.getProperty("asciidoc.toolsStaged.output", "target/conformance/tools-staged"));
            Files.createDirectories(output);
            final var expected = fixture().expected();
            Files.writeString(output.resolve("expected.html"), expected);
            boolean exact = false;
            String exactStatus;
            String structureStatus;
            try {
                final var actual = fixture().candidate();
                exact = expected.replace("\r\n", "\n").strip().equals(actual.replace("\r\n", "\n").strip());
                final var structure = HtmlStructure.compare(expected, actual);
                exactStatus = exact ? "MATCH" : "DIFFERENT";
                structureStatus = structure.status().name();
                Files.writeString(output.resolve("actual.html"), actual);
                Files.writeString(output.resolve("structure-detail.txt"), structure.detail());
            } catch (final RuntimeException failure) {
                exactStatus = "UNSUPPORTED";
                structureStatus = "UNSUPPORTED";
                Files.writeString(output.resolve("candidate-error.txt"), failure.toString());
            }
            Files.writeString(output.resolve("report.tsv"), "id\texact\tstructure\n" + fixture().id() + '\t' +
                    exactStatus + '\t' + structureStatus + '\n');
            if ("strict".equals(mode)) {
                assertTrue(exact, "Exact Ruby fragment differs; serialized-tree status is " + structureStatus);
            }
        }));
    }

    @TestFactory
    Stream<DynamicTest> installedRubyReplay() {
        if (!Boolean.getBoolean("asciidoc.ruby")) {
            return Stream.empty();
        }
        return Stream.of(dynamicTest("complete staged Tools page: pinned Ruby replay", () -> {
            fixture().verifyIntegrity();
            final var runner = temporary.resolve("capture.rb");
            Files.writeString(runner, FixtureSet.resource("conformance/reference/capture.rb"));
            final var stdout = temporary.resolve("ruby.html");
            final var stderr = temporary.resolve("ruby.err");
            final var process = new ProcessBuilder(System.getProperty("asciidoc.ruby.command", "ruby"), runner.toString(), "--stdin")
                    .redirectOutput(stdout.toFile()).redirectError(stderr.toFile()).start();
            try {
                try (final var stdin = process.getOutputStream()) {
                    stdin.write(fixture().source().getBytes(StandardCharsets.UTF_8));
                }
                assertTrue(process.waitFor(15, TimeUnit.SECONDS), "Ruby replay timed out");
                assertEquals(0, process.exitValue(), () -> read(stderr));
                assertEquals(fixture().expected(), Files.readString(stdout));
            } finally {
                if (process.isAlive()) {
                    process.destroyForcibly();
                }
            }
        }));
    }

    private static String assemble(final String page, final String included) {
        final var pageLines = page.lines().toList();
        if (pageLines.stream().filter(INCLUDE::equals).count() != 1 ||
                pageLines.stream().anyMatch(line -> line.startsWith("include::") && !INCLUDE.equals(line))) {
            throw new IllegalArgumentException("Expected exactly the declared quickstart include");
        }
        final var lines = included.lines().toList();
        int from = -1;
        int to = -1;
        for (int i = 0; i < lines.size(); i++) {
            final var trimmed = lines.get(i).stripLeading();
            if (OPEN.equals(trimmed)) {
                if (from != -1) {
                    throw new IllegalArgumentException("Duplicate quickstart tag");
                }
                from = i + 1;
            } else if (CLOSE.equals(trimmed)) {
                if (from == -1 || to != -1) {
                    throw new IllegalArgumentException("Invalid quickstart tag closure");
                }
                to = i;
            }
        }
        if (from == -1 || to <= from) {
            throw new IllegalArgumentException("Missing or empty quickstart tag");
        }
        final var selected = lines.subList(from, to);
        final int indentation = selected.stream().filter(line -> !line.isBlank())
                .mapToInt(line -> line.length() - line.stripLeading().length()).min().orElse(0);
        final var result = new StringBuilder();
        for (final var line : pageLines) {
            if (INCLUDE.equals(line)) {
                for (final var content : selected) {
                    result.append(content.substring(Math.min(indentation, content.length()))).append('\n');
                }
            } else {
                result.append(line).append('\n');
            }
        }
        return result.toString();
    }

    private static FixtureSet.Fixture fixture() {
        return FixtureSet.load(FOLDER).get(0);
    }

    private static String resource(final String name) {
        return FixtureSet.resource(FOLDER + '/' + name);
    }

    private static String digest(final String text) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static String read(final Path path) {
        try {
            return Files.readString(path);
        } catch (final Exception e) {
            return e.toString();
        }
    }
}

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
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import static java.util.stream.Collectors.toSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

class DocumentationNavigationCorpusTest {
    private static final String FOLDER = "corpus/asciidoc-navigation";
    @TempDir
    Path temporary;

    @Test
    void boundedNavigationCoverageIsReconstructedFromTheSnapshotOffline() throws Exception {
        final var capture = properties(resource("capture.properties"));
        final var index = resource("snapshots/index.html");
        assertEquals(DocumentationNavigationAcquisition.BASE, capture.getProperty("source.url"));
        assertEquals("VISITED", capture.getProperty("source.status"));
        assertEquals(digest(index), capture.getProperty("source.sha256"));
        assertTrue(capture.getProperty("revision").contains("not-an-immutable-upstream-revision"));
        assertTrue(capture.getProperty("attribution").contains("CC BY 4.0"));
        final var pages = DocumentationNavigationAcquisition.navigation(index);
        final var rows = rows("navigation.tsv");
        assertEquals(199, pages.size());
        assertEquals(pages.size(), rows.size());
        assertEquals(169, pages.stream().filter(DocumentationNavigationAcquisition.Page::leaf).count());
        assertEquals(8, rows.stream().filter(row -> "VISITED".equals(row[3])).count());
        assertEquals(191, rows.stream().filter(row -> "UNVISITED".equals(row[3])).count());
        final var visited = new HashSet<String>();
        for (var i = 0; i < pages.size(); i++) {
            final var page = pages.get(i);
            final var row = rows.get(i);
            assertEquals(6, row.length);
            assertEquals(page.url(), row[0]);
            assertEquals(page.title(), row[1]);
            assertEquals(page.leaf() ? "LEAF" : "BRANCH", row[2]);
            if ("VISITED".equals(row[3])) {
                assertTrue(page.leaf(), "Only selected leaves are visited, apart from the separately recorded index");
                assertTrue(visited.add(page.url()));
                final var snapshot = resource(row[4]);
                assertEquals(row[5], digest(snapshot));
                assertTrue(snapshot.contains("Creative Commons Attribution 4.0"), "Retain upstream attribution footer");
            } else {
                assertEquals("UNVISITED", row[3]);
                assertEquals("-", row[4]);
                assertEquals("-", row[5]);
            }
        }
        assertEquals(new HashSet<>(DocumentationNavigationAcquisition.SELECTED.stream()
                .map(path -> DocumentationNavigationAcquisition.BASE + path).toList()), visited);
    }

    @Test
    void everyDisplayedAsciiDocBlockOnVisitedLeavesHasAnExplicitDisposition() throws Exception {
        final var examples = rows("examples.tsv");
        assertEquals(27, examples.size());
        assertEquals(7, examples.stream().filter(row -> "RUBY_SNIPPET".equals(row[3])).count());
        assertEquals(17, examples.stream().filter(row -> "EXTRACTED_UNTESTED_CONTEXT".equals(row[3])).count());
        assertEquals(3, examples.stream().filter(row -> "BLOCKED_EMBEDDED_HTML".equals(row[3])).count());
        final var seen = new HashSet<String>();
        for (final var page : rows("navigation.tsv")) {
            if (!"VISITED".equals(page[3])) {
                continue;
            }
            final var extracted = DocumentationNavigationAcquisition.examples(resource(page[4]));
            final var selected = examples.stream().filter(row -> row[1].equals(page[0])).toList();
            assertEquals(extracted.size(), selected.size(), "No unrecorded displayed AsciiDoc blocks on " + page[0]);
            for (var i = 0; i < extracted.size(); i++) {
                final var row = selected.get(i);
                final var block = extracted.get(i);
                assertTrue(seen.add(row[0]), "Duplicate example ID");
                assertEquals(Integer.toString(i + 1), row[2]);
                assertEquals(block.source(), resource(row[4]));
                assertEquals(row[5], digest(block.source()));
                if (!block.exact()) {
                    assertEquals("BLOCKED_EMBEDDED_HTML", row[3]);
                    assertTrue(row[4].endsWith(".html"), "Callout markup is evidence, not recovered source");
                } else {
                    assertTrue(List.of("RUBY_SNIPPET", "EXTRACTED_UNTESTED_CONTEXT").contains(row[3]));
                }
            }
        }
        assertEquals(examples.size(), seen.size());
        assertEquals(fixtures().stream().map(FixtureSet.Fixture::id).collect(toSet()),
                examples.stream().filter(row -> "RUBY_SNIPPET".equals(row[3])).map(row -> row[0]).collect(toSet()));
    }

    @Test
    void scraperDoesNotInventNavigationOrStripCalloutMarkup() {
        assertThrows(IllegalArgumentException.class, () -> DocumentationNavigationAcquisition.navigation("<html>no nav</html>"));
        final var html = "<pre><code data-lang=\"asciidoc\">&lt;1&gt; &amp; &#x41;</code></pre>" +
                "<pre><code data-lang=\"asciidoc\">x <b>(1)</b></code></pre>";
        final var examples = DocumentationNavigationAcquisition.examples(html);
        assertEquals(List.of(new DocumentationNavigationAcquisition.Example("<1> & A", true),
                new DocumentationNavigationAcquisition.Example("x <b>(1)</b>", false)), examples);
    }

    @TestFactory
    Stream<DynamicTest> recordedSnippetsHaveActualRubyProvenance() {
        return fixtures().stream().map(fixture -> dynamicTest(fixture.id() + " provenance", () -> verify(fixture)));
    }

    @TestFactory
    Stream<DynamicTest> selectedExamplesRetainSelectedContentNotFullSyntaxParity() {
        final var expected = Map.of(
                "text-bold-example-1", List.of("<strong>word</strong>", "<strong>phrase of text</strong>"),
                "text-italic-example-1", List.of("<em>word</em>", "<em>phrase of text</em>"),
                "text-monospace-example-1", List.of("<code>E=mc<sup>2</sup></code>", "<em>energy</em>"),
                "text-highlight-example-1", List.of("<mark>automation is essential</mark>"),
                // These two syntax forms have candidate gaps: retain content here, enforce Ruby equality only in strict mode.
                "text-subscript-and-superscript-example-1", List.of("formula written on their whiteboard", "Lazarus replied"),
                "lists-unordered-example-1", List.of("Edgar Allan Poe", "Sheri S. Tepper", "Bill Bryson", "<ul>"),
                "verbatim-literal-blocks-example-1", List.of("~/secure/vault/defops"));
        return fixtures().stream().map(fixture -> dynamicTest(fixture.id() + " selected content (NOT whole-fragment parity)", () -> {
            final var html = fixture.candidate();
            for (final var text : expected.get(fixture.id())) {
                assertTrue(html.contains(text), "Lost formatting/content: " + text + "\n" + html);
            }
        }));
    }

    @TestFactory
    Stream<DynamicTest> oracleReport() {
        final var mode = System.getProperty("asciidoc.conformance", "off");
        if ("off".equals(mode)) {
            return Stream.empty();
        }
        if (!List.of("report", "strict").contains(mode)) {
            throw new IllegalArgumentException("asciidoc.conformance must be off, report or strict");
        }
        return Stream.of(dynamicTest("docs snippets " + mode + " (not an exhaustive docs gate)", () -> {
            final var output = Path.of("target/conformance/docs-navigation");
            Files.createDirectories(output);
            Files.writeString(output.resolve("navigation.tsv"), resource("navigation.tsv"));
            Files.writeString(output.resolve("examples.tsv"), resource("examples.tsv"));
            final var report = new ArrayList<String>();
            final var differences = new ArrayList<String>();
            report.add("id\tstatus\tdetail");
            for (final var fixture : fixtures()) {
                verify(fixture);
                Files.writeString(output.resolve(fixture.id() + ".expected.html"), fixture.expected());
                try {
                    final var actual = fixture.candidate();
                    Files.writeString(output.resolve(fixture.id() + ".actual.html"), actual);
                    final var match = fixture.expected().replace("\r\n", "\n").strip().equals(actual.replace("\r\n", "\n").strip());
                    report.add(fixture.id() + (match ? "\tMATCH\t" : "\tDIFFERENT\t") + "Ruby 2.0.26 snippet; CRLF and outer whitespace only normalized");
                    if (!match) {
                        differences.add(fixture.id());
                    }
                } catch (final RuntimeException e) {
                    report.add(fixture.id() + "\tUNSUPPORTED\t" + e.toString().replace('\n', ' ').replace('\t', ' '));
                    differences.add(fixture.id());
                }
            }
            for (final var row : rows("examples.tsv")) {
                if (!"RUBY_SNIPPET".equals(row[3])) {
                    report.add(row[0] + '\t' + row[3] + "\tNo standalone-oracle or candidate-parity claim");
                }
            }
            Files.write(output.resolve("report.tsv"), report);
            System.out.println("Docs navigation report: " + output.toAbsolutePath() + "/report.tsv; differences=" + differences);
            if ("strict".equals(mode)) {
                assertTrue(differences.isEmpty(), "Selected snippets differ: " + differences);
            }
        }));
    }

    @TestFactory
    Stream<DynamicTest> installedRubyReplay() {
        if (!Boolean.getBoolean("asciidoc.ruby")) {
            return Stream.empty();
        }
        return fixtures().stream().map(fixture -> dynamicTest("Ruby 2.0.26 docs snippet: " + fixture.id(), () -> {
            verify(fixture);
            final var runner = temporary.resolve("capture.rb");
            Files.writeString(runner, FixtureSet.resource("conformance/reference/capture.rb"));
            final var stdout = temporary.resolve(fixture.id() + ".out");
            final var stderr = temporary.resolve(fixture.id() + ".err");
            final var process = new ProcessBuilder(System.getProperty("asciidoc.ruby.command", "ruby"), runner.toString(), "--stdin")
                    .redirectOutput(stdout.toFile()).redirectError(stderr.toFile()).start();
            try {
                try (final var stdin = process.getOutputStream()) {
                    stdin.write(fixture.source().getBytes(StandardCharsets.UTF_8));
                }
                assertTrue(process.waitFor(15, TimeUnit.SECONDS), "Requested Ruby replay timed out");
                assertEquals(0, process.exitValue(), () -> read(stderr));
                assertEquals(fixture.expected(), Files.readString(stdout));
            } finally {
                if (process.isAlive()) {
                    process.destroyForcibly();
                }
            }
        }));
    }

    private void verify(final FixtureSet.Fixture fixture) throws Exception {
        assertEquals("ready", fixture.metadata("status"));
        assertEquals(fixture.metadata("sha256"), digest(fixture.source()));
        assertTrue(fixture.metadata("origin").startsWith(DocumentationNavigationAcquisition.BASE));
        final var example = rows("examples.tsv").stream().filter(row -> row[0].equals(fixture.id())).findFirst().orElseThrow();
        assertEquals("RUBY_SNIPPET", example[3]);
        assertEquals(example[1], fixture.metadata("origin"));
        assertEquals(example[4], fixture.metadata("source"));
        assertEquals(example[5], fixture.metadata("sha256"));
        assertEquals("displayed AsciiDoc code block " + example[2] + " (one-based); HTML entities decoded", fixture.metadata("range"));
        final var oracle = properties(resource("golden/" + fixture.id() + ".oracle.properties"));
        assertEquals("1", oracle.getProperty("schema"));
        assertEquals("ruby-asciidoctor", oracle.getProperty("processor"));
        assertEquals("2.0.26", oracle.getProperty("version"));
        assertEquals("0b99b39c9df884d4aec13bba45f03cdbab505769", oracle.getProperty("implementation.revision"));
        assertEquals("html5-fragment-secure", oracle.getProperty("profile"));
        assertTrue(oracle.getProperty("runtime").startsWith("ruby "));
        assertEquals(digest(fixture.source()), oracle.getProperty("source.sha256"));
        assertEquals(digest(fixture.expected()), oracle.getProperty("html.sha256"));
        assertEquals(digest(FixtureSet.resource("conformance/reference/capture.rb")), oracle.getProperty("runner.sha256"));
        assertFalse(fixture.source().contains("include::"));
    }

    private List<FixtureSet.Fixture> fixtures() {
        return FixtureSet.load(FOLDER);
    }

    private List<String[]> rows(final String name) {
        return resource(name).lines().skip(1).map(line -> line.split("\t", -1)).toList();
    }

    private String resource(final String name) {
        return FixtureSet.resource(FOLDER + '/' + name);
    }

    private String digest(final String text) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    private Properties properties(final String text) throws Exception {
        final var result = new Properties();
        try (final var reader = new StringReader(text)) {
            result.load(reader);
        }
        return result;
    }

    private String read(final Path path) {
        try {
            return Files.readString(path);
        } catch (final Exception e) {
            return e.toString();
        }
    }
}

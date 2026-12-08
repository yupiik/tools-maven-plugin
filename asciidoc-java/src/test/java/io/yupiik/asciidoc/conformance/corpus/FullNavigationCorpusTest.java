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

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import static io.yupiik.asciidoc.conformance.corpus.FullNavigationAcquisition.digest;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Default tests are offline integrity/inventory checks, not candidate or whole-website success tests. */
class FullNavigationCorpusTest {
    private static final String FOLDER = "corpus/asciidoc-full-navigation/";
    private static final String RUNNER = "conformance/reference/capture.rb";
    @TempDir
    Path temporary;

    @Test
    void everyCapturedNavigationTargetHasAnExplicitVisitAndDisplayedInventory() throws Exception {
        final var capture = properties(resource("capture.properties"));
        final var index = resource("index.html");
        assertEquals(DocumentationNavigationAcquisition.BASE, capture.getProperty("source.url"));
        assertEquals(digest(index), capture.getProperty("source.sha256"));
        assertTrue(index.contains("Creative Commons Attribution 4.0"));
        assertTrue(capture.getProperty("attribution").contains("CC BY 4.0"));
        assertTrue(capture.getProperty("revision").contains("not-an-immutable-upstream-revision"));
        assertEquals("https://creativecommons.org/licenses/by/4.0/", capture.getProperty("license.content"));
        assertFalse(Instant.parse(capture.getProperty("acquisition.finished"))
                .isBefore(Instant.parse(capture.getProperty("acquisition.started"))));
        final var pages = DocumentationNavigationAcquisition.navigation(index);
        final var navigation = rows("navigation.tsv");
        assertEquals(199, pages.size());
        assertEquals(169, pages.stream().filter(DocumentationNavigationAcquisition.Page::leaf).count());
        assertEquals("199", capture.getProperty("navigation.targets"));
        assertEquals("169", capture.getProperty("navigation.leaves"));
        assertEquals("0", capture.getProperty("fetch.failed"));
        assertEquals(pages.size(), navigation.size());
        final var visited = new HashSet<String>();
        var blocks = 0;
        for (var i = 0; i < pages.size(); i++) {
            final var page = pages.get(i);
            final var row = navigation.get(i);
            assertEquals(11, row.length);
            assertTrue(visited.add(row[0]), "Duplicate target");
            assertEquals(page.url(), row[0]);
            assertEquals(page.title(), row[1]);
            assertEquals(page.leaf() ? "LEAF" : "BRANCH", row[2]);
            assertEquals("VISITED", row[3]);
            assertTrue(row[4].matches("snapshots/[a-z0-9-]+\\.html"));
            assertTrue(row[5].matches("[0-9a-f]{64}"));
            assertEquals(digest(resource(row[6])), row[7]);
            assertEquals(Integer.parseInt(row[8]), FullNavigationAcquisition.extract(resource(row[6])).size());
            assertFalse(Instant.parse(row[9]).isBefore(Instant.parse(capture.getProperty("acquisition.started"))));
            assertEquals("HTTP_200", row[10]);
            blocks += Integer.parseInt(row[8]);
        }
        assertEquals(843, blocks);
    }

    @Test
    void everyLabelledAsciiDocExampleIsAccountedForWithoutFabricatingBlockedSource() throws Exception {
        final var examples = rows("examples.tsv");
        assertEquals(843, examples.size());
        final var totals = examples.stream().collect(Collectors.groupingBy(row -> row[3], Collectors.counting()));
        assertEquals(Map.of("RUBY_SELF_CONTAINED", 116L, "BLOCKED_DISPLAY_MARKUP", 78L,
                "CONTEXT_EXTERNAL_OR_ATTRIBUTES", 248L, "CONTEXT_ATTRIBUTE_REFERENCE", 39L,
                "CONTEXT_MACRO_OR_REFERENCE", 67L, "CONTEXT_REVIEW", 295L), totals);
        final var reviewed = new LinkedHashMap<String, String>();
        for (final var row : rows("self-contained.tsv")) {
            assertEquals(2, row.length);
            assertTrue(reviewed.put(row[0], row[1]) == null, "Duplicate review");
            assertFalse(row[1].isBlank());
        }
        final var ids = new HashSet<String>();
        for (final var page : rows("navigation.tsv")) {
            final var blocks = FullNavigationAcquisition.extract(resource(page[6]));
            final var selected = examples.stream().filter(row -> row[1].equals(page[0])).toList();
            assertEquals(blocks.size(), selected.size(), page[0]);
            for (var i = 0; i < blocks.size(); i++) {
                final var block = blocks.get(i);
                final var row = selected.get(i);
                assertEquals(7, row.length);
                assertTrue(ids.add(row[0]), "Duplicate example ID");
                assertEquals(Integer.toString(i + 1), row[2]);
                assertEquals(block.source(), resource(row[4]), row[0]);
                assertEquals(digest(block.source()), row[5]);
                final var disposition = FullNavigationAcquisition.classify(block);
                if ("RUBY_SELF_CONTAINED".equals(row[3])) {
                    assertTrue(block.exact());
                    assertEquals("CONTEXT_REVIEW", disposition.status(), "Mechanical dependency exclusions cannot be waived");
                    assertEquals(reviewed.remove(row[0]), row[6]);
                } else {
                    assertEquals(disposition.status(), row[3]);
                    assertEquals(disposition.reason(), row[6]);
                    assertTrue(FullNavigationCorpusTest.class.getResource('/' + FOLDER + "golden/" + row[0] + ".html") == null,
                            "Contextual/blocked examples must not have a misleading oracle");
                }
                assertEquals(block.exact() ? ".adoc" : ".html", row[4].substring(row[4].lastIndexOf('.')));
            }
        }
        assertEquals(examples.size(), ids.size());
        assertTrue(reviewed.isEmpty(), "Review must not refer to an unknown or non-Ruby example");
    }

    @Test
    void unlabelledAndOtherLanguagePreformattedDisplaysAreRetainedButNotInventedAsciiDoc() throws Exception {
        final var inventory = rows("preformatted.tsv");
        assertEquals(1008, inventory.size());
        assertEquals(Map.of("ASCIIDOC_INVENTORIED", 843L, "CONTEXT_UNLABELLED_DISPLAY", 100L, "OTHER_LANGUAGE_DISPLAY", 65L),
                inventory.stream().collect(Collectors.groupingBy(row -> row[3], Collectors.counting())));
        final var urls = rows("navigation.tsv").stream().map(row -> row[0]).collect(Collectors.toSet());
        assertTrue(inventory.stream().allMatch(row -> urls.contains(row[0])));
        var labelled = 0;
        var total = 0;
        for (final var page : rows("navigation.tsv")) {
            final var file = page[4].replace("snapshots/", "preformatted/");
            final var blocks = FullNavigationAcquisition.preformatted(resource(file));
            final var records = inventory.stream().filter(row -> row[0].equals(page[0])).toList();
            assertEquals(records.size(), blocks.size(), page[0]);
            assertEquals(resource(page[6]), String.join("\n", FullNavigationAcquisition.displayed(resource(file))),
                    "AsciiDoc inventory is exactly the labelled subset of all displayed preformatted blocks");
            for (var i = 0; i < blocks.size(); i++) {
                final var row = records.get(i);
                assertEquals(6, row.length);
                assertEquals(Integer.toString(i + 1), row[1]);
                assertEquals(file, row[4]);
                assertEquals(digest(blocks.get(i)), row[5]);
                switch (row[3]) {
                    case "ASCIIDOC_INVENTORIED" -> {
                        assertTrue(List.of("asciidoc", "adoc").contains(row[2]));
                        labelled++;
                    }
                    case "CONTEXT_UNLABELLED_DISPLAY" -> assertEquals("UNLABELLED", row[2]);
                    case "OTHER_LANGUAGE_DISPLAY" -> assertFalse(List.of("asciidoc", "adoc", "UNLABELLED").contains(row[2]));
                    default -> throw new IllegalStateException("Unclassified preformatted display: " + row[3]);
                }
            }
            total += blocks.size();
        }
        assertEquals(843, labelled);
        assertEquals(inventory.size(), total);
        assertTrue(total > labelled, "Unlabelled and other-language examples must not silently disappear");
    }

    @Test
    void selectedGoldensHaveActualPinnedRubyProvenanceNotCandidateGeneratedExpected() throws Exception {
        final var manifest = properties(resource("manifest.properties"));
        assertEquals("1", manifest.getProperty("schema"));
        final var ids = Arrays.asList(manifest.getProperty("ids").split(","));
        assertEquals(116, ids.size());
        assertEquals(ids.size(), new HashSet<>(ids).size());
        final var examples = rows("examples.tsv").stream().filter(row -> "RUBY_SELF_CONTAINED".equals(row[3])).toList();
        assertEquals(examples.stream().map(row -> row[0]).toList(), ids);
        for (final var row : examples) {
            final var id = row[0];
            assertEquals(row[4], manifest.getProperty(id + ".source"));
            assertEquals(row[5], manifest.getProperty(id + ".sha256"));
            assertEquals(row[1], manifest.getProperty(id + ".origin"));
            assertEquals("ready", manifest.getProperty(id + ".status"));
            assertEquals("displayed AsciiDoc code block " + row[2] + " (one-based); HTML entities decoded", manifest.getProperty(id + ".range"));
            final var oracle = properties(resource("golden/" + id + ".oracle.properties"));
            assertEquals("1", oracle.getProperty("schema"));
            assertEquals("ruby-asciidoctor", oracle.getProperty("processor"));
            assertEquals("2.0.26", oracle.getProperty("version"));
            assertEquals("0b99b39c9df884d4aec13bba45f03cdbab505769", oracle.getProperty("implementation.revision"));
            assertEquals("html5-fragment-secure", oracle.getProperty("profile"));
            assertTrue(oracle.getProperty("runtime").startsWith("ruby "));
            assertEquals(row[5], oracle.getProperty("source.sha256"));
            assertEquals(digest(resource("golden/" + id + ".html")), oracle.getProperty("html.sha256"));
            assertEquals(digest(classpath(RUNNER)), oracle.getProperty("runner.sha256"));
        }
    }

    @Test
    void extractorAndClassificationRegressionsAreConservative() {
        final var extracted = FullNavigationAcquisition.extract("""
                <pre><code data-lang="asciidoc">&amp;lt; &#65; &#x42; &quot;x&quot;</code></pre>
                <pre><code data-lang="adoc">x <b>(1)</b></code></pre>
                <pre><code data-lang="asciidoc">&copy;</code></pre>
                <pre><code data-lang="adoc">data-lang="adoc" &lt;literal&gt;</code></pre>
                <pre><code data-lang="ruby">puts 'not an AsciiDoc source'</code></pre>
                <pre>unlabelled; no source invention</pre>
                """);
        assertEquals(List.of(new DocumentationNavigationAcquisition.Example("&lt; A B \"x\"", true),
                new DocumentationNavigationAcquisition.Example("x <b>(1)</b>", false),
                new DocumentationNavigationAcquisition.Example("&copy;", false),
                new DocumentationNavigationAcquisition.Example("data-lang=\"adoc\" <literal>", true)), extracted);
        for (final var source : List.of("include::secret.adoc[]", "image::a.png[]", ":foo: bar", "https://example.org", "ifdef::foo[]")) {
            assertEquals("CONTEXT_EXTERNAL_OR_ATTRIBUTES", disposition(source));
        }
        assertEquals("CONTEXT_ATTRIBUTE_REFERENCE", disposition("The {project-name} project"));
        assertEquals("CONTEXT_MACRO_OR_REFERENCE", disposition("custom:thing[visible]"));
        assertEquals("CONTEXT_REVIEW", disposition("A complete *paragraph*."));
        assertThrows(IllegalArgumentException.class, () -> DocumentationNavigationAcquisition.navigation("<html>no nav</html>"));
    }

    @Test
    void prepareRefusesExistingManifestWithoutModifyingInventory() throws Exception {
        Files.writeString(temporary.resolve("manifest.properties"), "historical manifest sentinel");
        Files.writeString(temporary.resolve("examples.tsv"), "inventory sentinel");
        assertThrows(IllegalStateException.class, () -> FullNavigationAcquisition.main(new String[]{"--prepare", temporary.toString()}));
        assertEquals("historical manifest sentinel", Files.readString(temporary.resolve("manifest.properties")));
        assertEquals("inventory sentinel", Files.readString(temporary.resolve("examples.tsv")));
    }

    @Test
    void reviewCannotPromoteDependenciesOrUnknownExamplesOrOverwriteAcquisitions() throws Exception {
        for (final var source : List.of("include::secret.adoc[]", "{project-name}", "custom:thing[visible]")) {
            final var root = Files.createDirectory(temporary.resolve("case-" + digest(source)));
            final var inventory = "id\tpage\tblock\tstatus\tsource\tsha256\treason\n" +
                    "test\thttps://docs.asciidoctor.org/asciidoc/latest/blocks/\t1\tCONTEXT_REVIEW\ttest.adoc\t" + digest(source) + "\tUnreviewed\n";
            Files.writeString(root.resolve("test.adoc"), source);
            Files.writeString(root.resolve("examples.tsv"), inventory);
            Files.writeString(root.resolve("self-contained.tsv"), "id\treview-rationale\ntest\tInvalid attempted promotion\n");
            assertThrows(IllegalArgumentException.class, () -> FullNavigationAcquisition.main(new String[]{"--prepare", root.toString()}));
            assertEquals(inventory, Files.readString(root.resolve("examples.tsv")));
            assertFalse(Files.exists(root.resolve("manifest.properties")));
            assertThrows(java.nio.file.FileAlreadyExistsException.class, () -> FullNavigationAcquisition.main(
                    new String[]{"--acquire", root.toString(), root.resolve("evidence").toString()}));
            assertFalse(Files.exists(root.resolve("evidence")), "Refuse before fetching or writing evidence");
        }
        final var root = Files.createDirectory(temporary.resolve("unknown"));
        Files.writeString(root.resolve("self-contained.tsv"), "id\treview-rationale\nunknown\tNot a captured source\n");
        Files.writeString(root.resolve("examples.tsv"), "id\tpage\tblock\tstatus\tsource\tsha256\treason\n");
        assertThrows(IllegalArgumentException.class, () -> FullNavigationAcquisition.main(new String[]{"--prepare", root.toString()}));
        assertFalse(Files.exists(root.resolve("manifest.properties")));
    }

    @Test
    void optionalFullRawEvidenceAudit() throws Exception {
        final var directory = System.getProperty("asciidoc.fullNavigation.evidence");
        assumeTrue(directory != null, "Full raw evidence audit is opt-in; fixture integrity remains offline");
        final var evidence = Path.of(directory);
        assertEquals(resource("index.html"), Files.readString(evidence.resolve("snapshots/index.html")));
        for (final var page : rows("navigation.tsv")) {
            final var html = Files.readString(evidence.resolve(page[4]));
            assertEquals(page[5], digest(html), page[0]);
            assertTrue(html.contains("Creative Commons Attribution 4.0"));
            assertEquals(resource(page[6]), String.join("\n", FullNavigationAcquisition.displayed(html)), page[0]);
            assertEquals(resource(page[4].replace("snapshots/", "preformatted/")),
                    String.join("\n", FullNavigationAcquisition.preformatted(html)), page[0]);
        }
    }

    @Test
    void optionalInstalledRubyReplay() throws Exception {
        assumeTrue(Boolean.getBoolean("asciidoc.fullNavigation.ruby"), "Installed Ruby replay is opt-in");
        final var runner = temporary.resolve("capture.rb");
        Files.writeString(runner, classpath(RUNNER));
        Files.writeString(temporary.resolve("manifest.properties"), resource("manifest.properties"));
        Files.createDirectory(temporary.resolve("golden"));
        Files.createDirectory(temporary.resolve("examples"));
        for (final var row : rows("examples.tsv")) {
            if ("RUBY_SELF_CONTAINED".equals(row[3])) {
                Files.writeString(temporary.resolve(row[4]), resource(row[4]));
                Files.writeString(temporary.resolve("golden/" + row[0] + ".html"), resource("golden/" + row[0] + ".html"));
                Files.writeString(temporary.resolve("golden/" + row[0] + ".oracle.properties"), resource("golden/" + row[0] + ".oracle.properties"));
            }
        }
        final var stdout = temporary.resolve("stdout.txt");
        final var stderr = temporary.resolve("stderr.txt");
        final var process = new ProcessBuilder(System.getProperty("asciidoc.ruby.command", "ruby"), runner.toString(), "--verify",
                temporary.resolve("manifest.properties").toString(), temporary.resolve("golden").toString())
                .redirectOutput(stdout.toFile()).redirectError(stderr.toFile()).start();
        try {
            assertTrue(process.waitFor(60, TimeUnit.SECONDS), "Installed Ruby verification timed out");
            assertEquals(0, process.exitValue(), () -> read(stderr));
            assertEquals(116, Files.readAllLines(stdout).size());
            assertTrue(Files.readString(stderr).isBlank(), () -> "Unexpected Ruby diagnostics: " + read(stderr));
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    private static String disposition(final String source) {
        return FullNavigationAcquisition.classify(new DocumentationNavigationAcquisition.Example(source, true)).status();
    }

    private static String resource(final String name) throws Exception {
        return classpath(FOLDER + name);
    }

    private static String classpath(final String name) throws Exception {
        try (final var stream = FullNavigationCorpusTest.class.getResourceAsStream('/' + name)) {
            assertNotNull(stream, name);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static List<String[]> rows(final String name) throws Exception {
        return resource(name).lines().skip(1).map(line -> line.split("\t", -1)).toList();
    }

    private static Properties properties(final String text) throws Exception {
        final var result = new Properties();
        try (final var reader = new StringReader(text)) {
            result.load(reader);
        }
        return result;
    }

    private static String read(final Path path) {
        try {
            return Files.readString(path);
        } catch (final Exception error) {
            return error.toString();
        }
    }
}

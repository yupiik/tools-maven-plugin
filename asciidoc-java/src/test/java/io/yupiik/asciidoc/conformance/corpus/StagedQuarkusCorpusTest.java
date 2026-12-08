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
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

class StagedQuarkusCorpusTest {
    private static final String FOLDER = "corpus/quarkus-staged";
    @TempDir
    Path temporary;

    @Test
    void exactPinnedClosureReconstructsTheCompleteGuideOffline() throws Exception {
        final var inputs = inputs();
        final var metadata = new Properties();
        try (final var reader = new StringReader(resource("inputs.properties"))) {
            metadata.load(reader);
        }
        assertEquals(QuarkusConceptAcquisition.REVISION, metadata.getProperty("revision"));
        for (final var entry : inputs.entrySet()) {
            assertEquals(metadata.getProperty(entry.getKey() + ".sha256"), digest(entry.getValue()), entry.getKey());
            assertEquals("https://raw.githubusercontent.com/quarkusio/quarkus/" + QuarkusConceptAcquisition.REVISION + '/' + entry.getKey(),
                    metadata.getProperty(entry.getKey() + ".url"));
        }
        final var assembly = QuarkusConceptAcquisition.assemble(inputs);
        assertEquals(fixture().source(), assembly.source());
        assertEquals(resource("filtered-attributes.adoc"), assembly.attributes());
        assertEquals(resource("filter-values.tsv"), assembly.filters());
        assertFalse(assembly.source().contains("${"));
        assertFalse(assembly.source().lines().anyMatch(it -> it.startsWith("include::")));
        assertTrue(assembly.source().contains(":quarkus-version: 999-SNAPSHOT"));
        assertTrue(assembly.source().contains(":imagesdir: ./images\n"));
        assertTrue(assembly.source().contains(":topics: internals,documentation\n\nQuarkus documentation"));
        fixture().verifyIntegrity();
        // Historical captures remain separate: staging is not a rewrite of their source or provenance.
        assertEquals(inputs.get("docs/src/main/asciidoc/doc-concept.adoc"),
                FixtureSet.resource("corpus/quarkus/quarkus-concept-unstaged.adoc"));
    }

    @Test
    void missingInputsAreRejectedNotEmptied() {
        final var inputs = inputs();
        inputs.remove("docs/src/main/asciidoc/_attributes-local.adoc");
        assertThrows(IllegalArgumentException.class, () -> QuarkusConceptAcquisition.assemble(inputs));
    }

    @Test
    void unknownPropertiesAreRejectedNotGuessed() {
        final var inputs = inputs();
        inputs.compute("docs/src/main/asciidoc/_attributes.adoc", (key, value) -> value + ":missing: ${not-a-pinned-property}\n");
        assertThrows(IllegalArgumentException.class, () -> QuarkusConceptAcquisition.assemble(inputs));
    }

    @Test
    void additionalIncludesAreRejectedNotSilentlySkipped() {
        final var inputs = inputs();
        inputs.compute("docs/src/main/asciidoc/_attributes-local.adoc", (key, value) -> value + "\ninclude::missing-generated.adoc[opts=optional]\n");
        assertThrows(IllegalStateException.class, () -> QuarkusConceptAcquisition.assemble(inputs));
    }

    @Test
    void completeGuideRetainsAllFourContentTypesAndItsFinalParagraph() {
        final var html = fixture().candidate();
        for (final var text : List.of("Concept guides", "How-to guides", "Reference guides", "Tutorials",
                "diataxis-framework.png", "Alternative approaches are explored in other document types")) {
            assertTrue(html.contains(text), "Complete staged guide lost: " + text);
        }
    }

    @TestFactory
    Stream<DynamicTest> candidateReport() {
        final var mode = System.getProperty("asciidoc.conformance", "off");
        if ("off".equals(mode)) {
            return Stream.empty();
        }
        if (!List.of("report", "strict").contains(mode)) {
            throw new IllegalArgumentException("asciidoc.conformance must be off, report or strict");
        }
        return Stream.of(dynamicTest("staged Quarkus " + mode + " (report is NOT parity)", () -> {
            fixture().verifyIntegrity();
            final var output = Path.of("target/conformance/corpus-completion");
            Files.createDirectories(output);
            final var expected = fixture().expected();
            Files.writeString(output.resolve("quarkus-concept-complete.expected.html"), expected);
            boolean match = false;
            String status;
            try {
                final var actual = fixture().candidate();
                Files.writeString(output.resolve("quarkus-concept-complete.actual.html"), actual);
                match = expected.replace("\r\n", "\n").strip().equals(actual.replace("\r\n", "\n").strip());
                status = match ? "MATCH" : "DIFFERENT";
            } catch (final RuntimeException e) {
                status = "UNSUPPORTED";
                Files.writeString(output.resolve("quarkus-concept-complete.error.txt"), e.toString());
            }
            Files.writeString(output.resolve("report.tsv"), "id\tstatus\tprofile\nquarkus-concept-complete\t" + status +
                    "\thtml5-fragment-secure; CRLF and outer whitespace only normalized\n");
            System.out.println("Staged corpus report: " + output.toAbsolutePath() + "/report.tsv: " + status);
            if ("strict".equals(mode)) {
                assertTrue(match, "Staged guide differs from actual Ruby 2.0.26; inspect corpus-completion report");
            }
        }));
    }

    @TestFactory
    Stream<DynamicTest> installedRubyReplay() {
        if (!Boolean.getBoolean("asciidoc.ruby")) {
            return Stream.empty();
        }
        return Stream.of(dynamicTest("complete staged guide vs installed Ruby Asciidoctor 2.0.26", () -> {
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

    private Map<String, String> inputs() {
        final var result = new LinkedHashMap<String, String>();
        QuarkusConceptAcquisition.INPUTS.forEach(path -> result.put(path, resource("inputs/" + path +
                (path.endsWith(".xml") || "LICENSE".equals(path) ? ".txt" : ""))));
        return result;
    }

    private FixtureSet.Fixture fixture() {
        return FixtureSet.load(FOLDER).get(0);
    }

    private String resource(final String name) {
        return FixtureSet.resource(FOLDER + '/' + name);
    }

    private String digest(final String text) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    private String read(final Path path) {
        try {
            return Files.readString(path);
        } catch (final Exception e) {
            return e.toString();
        }
    }
}

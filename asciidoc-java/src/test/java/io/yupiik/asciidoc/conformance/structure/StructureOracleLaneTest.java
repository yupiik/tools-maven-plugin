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
package io.yupiik.asciidoc.conformance.structure;

import io.yupiik.asciidoc.conformance.reference.FixtureSet;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

/** Independent observations; a successful report generation is explicitly not a parity assertion. */
class StructureOracleLaneTest {
    @TestFactory
    Stream<DynamicTest> recordedOracleStructureObservations() {
        final var mode = System.getProperty("asciidoc.structure", "off");
        if ("off".equals(mode)) {
            return Stream.empty();
        }
        if (!List.of("report", "strict").contains(mode)) {
            throw new IllegalArgumentException("asciidoc.structure must be off, report or strict");
        }
        return Stream.of(dynamicTest(mode.equals("report") ?
                "generate exact and serialized-tree DOM-contract observations (NOT a parity assertion)" :
                "assert recorded Ruby serialized-tree DOM contract including staged inventory", () -> {
            final var output = Path.of("target", "conformance", "structure");
            Files.createDirectories(output);
            final var observations = new ArrayList<Observation>();
            for (final var fixture : FixtureSet.all()) {
                fixture.verifyIntegrity(); // Do not turn provenance failures into comparator results.
                final var scope = fixture.folder().equals("conformance/reference") ? "reference" : "corpus";
                if (fixture.blocked()) {
                    observations.add(new Observation(fixture.id(), scope, "BLOCKED", "BLOCKED", fixture.metadata("missing")));
                    continue;
                }
                try {
                    final var expected = fixture.expected();
                    final var actual = fixture.candidate();
                    Files.writeString(output.resolve(fixture.id() + ".actual.html"), actual, StandardCharsets.UTF_8);
                    Files.writeString(output.resolve(fixture.id() + ".expected.html"), expected, StandardCharsets.UTF_8);
                    // Same exact comparator as OracleLaneTest: CRLF and fragment-edge whitespace only.
                    // Keep this lane separate; never replace it with a structural comparison.
                    final var exact = expected.replace("\r\n", "\n").strip().equals(actual.replace("\r\n", "\n").strip()) ? "MATCH" : "DIFFERENT";
                    final var structure = HtmlStructure.compare(expected, actual);
                    observations.add(new Observation(fixture.id(), scope, exact, structure.status().name(), structure.detail()));
                } catch (final RuntimeException e) {
                    observations.add(new Observation(fixture.id(), scope, "UNSUPPORTED", "UNSUPPORTED", "candidate render failed: " + e));
                }
            }
            final var rows = new ArrayList<String>();
            rows.add("id\tscope\texact-status\tserialized-tree-dom-contract-status\tdom-contract-detail");
            observations.forEach(row -> rows.add(row.id + '\t' + row.scope + '\t' + row.exact + '\t' + row.structure + '\t' + oneLine(row.detail)));
            Files.write(output.resolve("report.tsv"), rows, StandardCharsets.UTF_8);
            final var summary = new ArrayList<String>();
            summary.add("lane\tscope\tMATCH\tDIFFERENT\tBLOCKED\tUNSUPPORTED\tTOTAL");
            for (final var lane : List.of("exact", "serialized-tree-dom-contract")) {
                for (final var scope : List.of("reference", "corpus", "all")) {
                    final var selected = observations.stream().filter(row -> scope.equals("all") || row.scope.equals(scope)).toList();
                    final var counts = Stream.of("MATCH", "DIFFERENT", "BLOCKED", "UNSUPPORTED")
                            .map(status -> Long.toString(selected.stream().filter(row -> status.equals(lane.equals("exact") ? row.exact : row.structure)).count())).toList();
                    summary.add(lane + '\t' + scope + '\t' + String.join("\t", counts) + '\t' + selected.size());
                }
            }
            Files.write(output.resolve("summary.tsv"), summary, StandardCharsets.UTF_8);
            System.out.println("Offline HTML comparison observations (NOT browser/CSS parity): " + output.toAbsolutePath());
            summary.forEach(System.out::println);
            if (mode.equals("strict")) {
                final var failures = observations.stream().filter(row -> !row.structure.equals("MATCH"))
                        .map(row -> row.id + ": " + row.structure + ": " + row.detail).toList();
                assertTrue(failures.isEmpty(), String.join("\n", failures));
            }
        }));
    }

    private static String oneLine(final String value) {
        return value.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ');
    }

    private record Observation(String id, String scope, String exact, String structure, String detail) {
    }
}

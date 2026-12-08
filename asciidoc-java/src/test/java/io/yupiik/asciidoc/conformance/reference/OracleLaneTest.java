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

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

class OracleLaneTest {
    @TempDir
    Path temporary;

    @TestFactory
    Stream<DynamicTest> candidateOracleLane() {
        final var mode = System.getProperty("asciidoc.conformance", "off");
        if ("off".equals(mode)) {
            return Stream.empty(); // Not selected, not an asserted conformance pass or a skipped legacy test.
        }
        if (!List.of("report", "strict").contains(mode)) {
            throw new IllegalArgumentException("asciidoc.conformance must be off, report or strict");
        }
        return Stream.of(dynamicTest(mode.equals("report") ? "generate comparison report (NOT a parity assertion)" : "assert recorded Ruby fragment equality", () -> {
            final var output = Path.of("target", "conformance", "oracle");
            Files.createDirectories(output);
            final var rows = new ArrayList<String>();
            final var failures = new ArrayList<String>();
            rows.add("id\tstatus\tdetail");
            for (final var fixture : FixtureSet.all()) {
                fixture.verifyIntegrity();
                if (fixture.blocked()) {
                    rows.add(fixture.id() + "\tBLOCKED\t" + fixture.metadata("missing"));
                    failures.add(fixture.id() + ": blocked (unstaged inputs)");
                    continue;
                }
                try {
                    final var actual = fixture.candidate();
                    Files.writeString(output.resolve(fixture.id() + ".actual.html"), actual);
                    Files.writeString(output.resolve(fixture.id() + ".expected.html"), fixture.expected());
                    // Deliberately conservative: preserve inline spacing, attributes, preformatted text and layout.
                    // These are fragment string comparisons, NOT browser DOM or visual-equivalence assertions.
                    final var equal = fixture.expected().replace("\r\n", "\n").strip().equals(actual.replace("\r\n", "\n").strip());
                    rows.add(fixture.id() + (equal ? "\tMATCH\t" : "\tDIFFERENT\t") + "html5-fragment-secure; CRLF and outer whitespace only normalized");
                    if (!equal) {
                        failures.add(fixture.id() + ": different HTML fragment (inspect actual/expected)");
                    }
                } catch (final RuntimeException e) {
                    rows.add(fixture.id() + "\tUNSUPPORTED\t" + oneLine(e.toString()));
                    failures.add(fixture.id() + ": " + e);
                }
            }
            Files.write(output.resolve("report.tsv"), rows, StandardCharsets.UTF_8);
            System.out.println("Oracle " + mode + " report: " + output.toAbsolutePath() + "/report.tsv (" + (rows.size() - 1) + " cases)");
            if (mode.equals("strict")) {
                assertTrue(failures.isEmpty(), String.join("\n", failures));
            }
        }));
    }

    @TestFactory
    Stream<DynamicTest> installedRubyReplayLane() {
        if (!Boolean.getBoolean("asciidoc.ruby")) {
            return Stream.empty();
        }
        return FixtureSet.all().stream().filter(fixture -> !fixture.blocked()).map(fixture -> dynamicTest("Ruby Asciidoctor 2.0.26 replay: " + fixture.id(), () -> {
            fixture.verifyIntegrity();
            final var runner = temporary.resolve("capture.rb");
            Files.writeString(runner, FixtureSet.resource("conformance/reference/capture.rb"));
            final var stdout = temporary.resolve(fixture.id() + ".out");
            final var stderr = temporary.resolve(fixture.id() + ".err");
            final Process process;
            try {
                process = new ProcessBuilder(System.getProperty("asciidoc.ruby.command", "ruby"), runner.toString(), "--stdin")
                        .redirectOutput(stdout.toFile()).redirectError(stderr.toFile()).start();
            } catch (final IOException e) {
                throw new AssertionError("BLOCKED: installed ruby not available; no installation attempted", e);
            }
            try {
                try (final var stdin = process.getOutputStream()) {
                    stdin.write(fixture.source().getBytes(StandardCharsets.UTF_8));
                }
                assertTrue(process.waitFor(15, TimeUnit.SECONDS), "BLOCKED: Ruby conversion timed out for " + fixture.id());
                assertEquals(0, process.exitValue(), () -> "BLOCKED or failed Ruby oracle: " + read(stderr));
                assertEquals(fixture.expected(), Files.readString(stdout), "Recorded golden no longer matches installed pinned Ruby");
            } finally {
                if (process.isAlive()) {
                    process.destroyForcibly();
                }
            }
        }));
    }

    private static String read(final Path path) {
        try {
            return Files.readString(path);
        } catch (final IOException e) {
            return e.toString();
        }
    }

    private static String oneLine(final String value) {
        return value.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ');
    }
}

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
package io.yupiik.regex.compiler;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

/** Observable preparation contracts, enabled by the existing regex-benchmarks profile. */
public class ProductionPreparationTest {
    // Captured from candidate-next-verified/benchmarks.jar, not recomputed by the implementation under test.
    // Frozen jar SHA-256: 834f2cdb7197b950483e325b683b81a6a89101d711cbfdc3adf7311105947874.
    // Seed and 1k results were identical for fresh/reused and generated/JDK on Java 21.0.12.
    // Explicit inputs bind the historical checksums to fixture geometry, not just seed indices.
    private static final List<Fixture> FIXTURES = List.of(
            new Fixture("asciidoc.attribute.reference.regionMatches", List.of(
                    new Seed("successive closing braces", "{docname} {title} ", 1760162501033611L, -3979804208068397381L),
                    new Seed("text around a brace", "text {author} tail ", -30661322147146L, 3662092041486024417L),
                    new Seed("hyphen and non-ASCII names", "{file-name} {\u00e9dition} ", -1154306945293011L, -1127283747738202091L),
                    new Seed("escaped-looking close and CRLF", "{name\\} {next}\r\n", 659760519384027L, 6517795505084876417L),
                    new Seed("no candidates", "ordinary text ", 1L, 1L),
                    new Seed("no closing brace, repeated at 1k", "{unclosed text ", 31L, -1020640024219066209L),
                    new Seed("whitespace inside braces", "{contains space} ", 31L, -8727617707580690529L),
                    new Seed("empty and nested braces sharing a cached close", "{} {{nested}} ", -1631539282812481L, 433701274740147265L))),
            new Fixture("asciidoc.inline.wordDash.escapedLookingAt", List.of(
                    new Seed("unescaped word interior", "one--two ", 1L, 1L),
                    new Seed("escaped word interior", "one\\--two ", 122743L, 4310052095766538103L),
                    new Seed("non-ASCII word boundaries", "\u00e9--\u6f22 ", 1L, 1L),
                    new Seed("underscore digits and CRLF", "a_1--b2\r\n", 1L, 1L),
                    new Seed("leading dash", "--leading ", 1L, 1L),
                    new Seed("trailing dash", "trailing-- ", 1L, 1L),
                    new Seed("space splits word", "one- two ", 1L, 1L),
                    new Seed("escaped and unescaped candidates", "a--b c\\--d ", 125719L, -4368819562610998111L))),
            new Fixture("tokenizer-common-number", List.of(
                    new Seed("whitespace-free repeated suffix", "42", 31546L, 1911909502L),
                    new Seed("assignment semicolon tab-free newline", "int count = 0xCA_FE; double ratio = .125e+2D;\n", -1056594395387898L, -4989961543135835660L),
                    new Seed("binary and decimal", "const n = 0b1010_0101n; let total = 12_345.67e-8;\n", 1765003732273115L, 542253688915357667L),
                    new Seed("comma and whitespace boundaries", "SELECT price * 1.25, 0xFF FROM items WHERE id = 42;\n", 69481490793206530L, -1559318200190841663L),
                    new Seed("long uninterrupted word", "value = " + "1234567890_".repeat(16) + "e+123;\n", 176071093L, 1616382884103775969L),
                    new Seed("malformed numeric suffixes", "0x_; 0b_; 12e+; 1__2; ._; 123abc;\n", 2366710289685L, -3278133576588532115L),
                    new Seed("Unicode and unpaired surrogates", "name = \"\u6f22\u5b57\ud83d\ude00\"; \u0661\u0662 + 7; \ud8009\udc00;\n", 27514155338L, -1181893006660973942L),
                    new Seed("last word reaches input end", ". 1..2 0x 0b 3e- 9", 32871288769L, -8887423463831669439L))),
            new Fixture("asciidoc.inline.nativeMacroPrefix.boundedFind", List.of(
                    new Seed("footnote Unicode name", "text footnote:\u00e9_1[", 117422251L, -7114970677929859413L),
                    new Seed("URI punctuation without whitespace", "hyperlink:https://example.org[", -1472287057L, 2417283106840245551L),
                    new Seed("comma-separated pass options", "text pass:quotes,attributes[", 1719799263L, -2322552013431538849L),
                    new Seed("CRLF and internal whitespace", "\u6f22\r\nmenu:File & Edit[", 41534683L, -6176258549424811135L),
                    new Seed("double-colon macro", "text include::chapter.adoc[", -2103945533L, 8264343212652732577L),
                    new Seed("invalid macro prefix", "xinclude::chapter.adoc[", 31L, 8354116954708479391L),
                    new Seed("no bracket", "image:target without bracket ", 1L, 1L),
                    new Seed("bracket before input end", "link:target[not-at-end ", 1849456476L, 5011863438677126620L))));

    @TempDir
    private Path temporary;

    @TestFactory
    public Stream<DynamicTest> historicalPublicChecksums() {
        return FIXTURES.stream().flatMap(fixture -> Stream.of("seed", "1k").flatMap(size ->
                Stream.of("fresh", "reused").map(lifecycle -> dynamicTest(
                        fixture.workload() + "/" + size + "/" + lifecycle, () -> {
                            final var workload = workload(fixture.workload());
                            assertEquals(8, workload.inputs().length);
                            assertEquals(8, fixture.seeds().size());
                            for (var seed = 0; seed < 8; seed++) {
                                assertEquals(fixture.seeds().get(seed).input(), workload.inputs()[seed],
                                        fixture.seeds().get(seed).label());
                            }
                            final var benchmark = benchmark(fixture.workload(), size, lifecycle);
                            benchmark.setup();
                            // Two complete eight-seed rotations check cursor wrap and retained matcher reset.
                            for (var cycle = 0; cycle < 2; cycle++) {
                                for (var seed = 0; seed < 8; seed++) {
                                    final var expected = fixture.seeds().get(seed);
                                    assertEquals("seed".equals(size) ? expected.checksum() : expected.scaledChecksum(),
                                            benchmark.generated(), "generated: " + expected.label());
                                }
                                for (var seed = 0; seed < 8; seed++) {
                                    final var expected = fixture.seeds().get(seed);
                                    assertEquals("seed".equals(size) ? expected.checksum() : expected.scaledChecksum(),
                                            benchmark.jdk(), "jdk: " + expected.label());
                                }
                            }
                        }))));
    }

    @TestFactory
    public Stream<DynamicTest> uri64kPublicChecksumsMatchJdkInBoundedChild() {
        return Stream.of("fresh", "reused").map(lifecycle -> dynamicTest("URI 64k/" + lifecycle, () -> {
            // A backtracking regression cannot strand the unit-test JVM; interrupting a thread is insufficient.
            final var log = temporary.resolve("uri-64k-" + lifecycle + ".log");
            final var child = new ProcessBuilder(
                    Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                    "-Xms64m", "-Xmx256m", "-cp",
                    System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                    ProductionPreparationTest.class.getName(), lifecycle)
                    .redirectErrorStream(true).redirectOutput(log.toFile()).start();
            try {
                assertTrue(child.waitFor(20, TimeUnit.SECONDS), "URI 64k child exceeded its budget: " + log);
                assertEquals(0, child.exitValue(), () -> readLog(log));
            } finally {
                if (child.isAlive()) {
                    child.descendants().forEach(ProcessHandle::destroyForcibly);
                    child.destroyForcibly();
                }
                child.waitFor();
            }
        }));
    }

    public static void main(final String[] args) {
        if (args.length != 1 || !("fresh".equals(args[0]) || "reused".equals(args[0]))) {
            throw new IllegalArgumentException("Expected fresh|reused");
        }
        final var workload = workload("cli-maven-uri-scheme-matches");
        final var labels = List.of("HTTPS", "mailto", "git+ssh with embedded newline", "single-letter scheme",
                "leading digit", "relative path", "non-ASCII scheme", "empty seed scaled to spaces");
        var flags = 0;
        for (final var flag : workload.regex().flags()) {
            flags |= flag.mask();
        }
        final var oracle = Pattern.compile(workload.regex().pattern(), flags);
        final var benchmark = benchmark(workload.name(), "64k", args[0]);
        benchmark.setup();
        assertEquals(labels.size(), workload.inputs().length);
        final var expected = new long[8];
        for (var seed = 0; seed < 8; seed++) {
            final var unit = workload.inputs()[seed].isEmpty() ? " " : workload.inputs()[seed];
            final var input = unit.repeat((65536 + unit.length() - 1) / unit.length());
            assertTrue(input.length() >= 65536, labels.get(seed));
            expected[seed] = oracle.matcher(input).matches() ? 1 : 0;
        }
        for (var cycle = 0; cycle < 2; cycle++) {
            for (var seed = 0; seed < 8; seed++) {
                assertEquals(expected[seed], benchmark.generated(), "generated: " + labels.get(seed));
            }
            for (var seed = 0; seed < 8; seed++) {
                assertEquals(expected[seed], benchmark.jdk(), "jdk: " + labels.get(seed));
            }
        }
    }

    private static ProductionRegexBenchmark benchmark(final String workload, final String size, final String lifecycle) {
        final var benchmark = new ProductionRegexBenchmark();
        benchmark.workload = workload;
        benchmark.inputSize = size;
        benchmark.lifecycle = lifecycle;
        return benchmark;
    }

    private static ProductionWorkload workload(final String name) {
        return ProductionRegexBenchmark.cases().stream().filter(it -> name.equals(it.name())).findFirst().orElseThrow();
    }

    private static String readLog(final Path log) {
        try {
            return Files.readString(log);
        } catch (final IOException failure) {
            return failure.toString();
        }
    }

    private record Fixture(String workload, List<Seed> seeds) {
    }

    private record Seed(String label, String input, long checksum, long scaledChecksum) {
    }
}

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

import io.yupiik.regex.api.Matcher;
import io.yupiik.regex.api.Regex;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

/** Direct character-set replacement, not pattern compilation or end-to-end rendering. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(value = 2, jvmArgsAppend = {"-Xms256m", "-Xmx256m", "-XX:+UseG1GC"})
public class CharacterSetReplacementBenchmark {
    @Param({"production", "no-match", "dense"})
    public String corpus;

    @Param({"seed", "1k"})
    public String inputSize;

    @Param({"fresh", "reused"})
    public String lifecycle;

    private Regex generated;
    private Pattern jdk;
    private Matcher generatedMatcher;
    private java.util.regex.Matcher jdkMatcher;
    private String[] inputs;
    private int cursor;

    @Setup(Level.Trial)
    public void setup() {
        generated = ProductionOtherPatternsImpl.INSTANCE.linkTitle();
        jdk = Pattern.compile("[\"\n]");
        inputs = switch (corpus) {
            // Exactly the production title seeds, including CRLF and an isolated surrogate.
            case "production" -> new String[] {
                "A \"quoted\" title", "first\nsecond", "\"\n", "plain title",
                "\u00c9tude \"\u6f22\u5b57\"", "line\r\nnext", "\ud800", ""
            };
            case "no-match" -> new String[] {
                "plain title", "another ordinary heading", "Already clean", "ASCII123",
                "\u00c9tude \u6f22\u5b57", "line\rnext", "\ud800", ""
            };
            case "dense" -> new String[] {
                "\"\"\"\"", "\n\n\n\n", "\"\n\"\n", "\n\"\n\"",
                "\u6f22\"\n\u5b57\"\n", "\r\n\"\r\n\"", "\ud800\"\n", "\""
            };
            default -> throw new IllegalArgumentException(corpus);
        };
        if ("1k".equals(inputSize)) {
            for (var i = 0; i < inputs.length; i++) {
                final var unit = inputs[i].isEmpty() ? " " : inputs[i];
                inputs[i] = unit.repeat((1024 + unit.length() - 1) / unit.length());
            }
        } else if (!"seed".equals(inputSize)) {
            throw new IllegalArgumentException(inputSize);
        }
        if (!"fresh".equals(lifecycle) && !"reused".equals(lifecycle)) {
            throw new IllegalArgumentException(lifecycle);
        }
        generatedMatcher = generated.matcher("");
        jdkMatcher = jdk.matcher("");
        for (final var input : inputs) {
            final var actual = generatedMatcher.reset(input);
            final var expected = jdkMatcher.reset(input);
            if (!actual.replaceAll(" ").equals(expected.replaceAll(" "))
                    || actual.hitEnd() != expected.hitEnd()
                    || actual.requireEnd() != expected.requireEnd()
                    || actual.find() != expected.find()
                    || actual.regionStart() != expected.regionStart()
                    || actual.regionEnd() != expected.regionEnd()) {
                throw new IllegalStateException("Replacement parity: " + corpus + "/" + inputSize);
            }
        }
        cursor = 0;
    }

    @Benchmark
    public String generated() {
        final var input = inputs[cursor++ & 7];
        final var matcher = "fresh".equals(lifecycle) ? generated.matcher(input) : generatedMatcher.reset(input);
        return matcher.replaceAll(" ");
    }

    @Benchmark
    public String jdk() {
        final var input = inputs[cursor++ & 7];
        final var matcher = "fresh".equals(lifecycle) ? jdk.matcher(input) : jdkMatcher.reset(input);
        return matcher.replaceAll(" ");
    }

    /** Exact setup/output checks without timed measurement. */
    public static void main(final String[] args) {
        var cases = 0;
        for (final var corpus : new String[] {"production", "no-match", "dense"}) {
            for (final var size : new String[] {"seed", "1k"}) {
                for (final var lifecycle : new String[] {"fresh", "reused"}) {
                    final var benchmark = new CharacterSetReplacementBenchmark();
                    benchmark.corpus = corpus;
                    benchmark.inputSize = size;
                    benchmark.lifecycle = lifecycle;
                    benchmark.setup();
                    for (var i = 0; i < 8; i++) {
                        final var actual = benchmark.generated();
                        benchmark.cursor--;
                        if (!actual.equals(benchmark.jdk())) {
                            throw new IllegalStateException("Timed-operation parity");
                        }
                    }
                    cases++;
                }
            }
        }
        System.out.println("PARITY OK " + cases + " cases / " + (8 * cases) + " input comparisons");
    }
}

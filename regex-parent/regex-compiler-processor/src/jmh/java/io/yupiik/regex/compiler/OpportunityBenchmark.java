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
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;

/** Fixed diagnostic workloads, not end-to-end production or a universal ranking. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 2, time = 500, timeUnit = TimeUnit.MILLISECONDS)
@Measurement(iterations = 4, time = 500, timeUnit = TimeUnit.MILLISECONDS)
@Fork(value = 2, jvmArgsAppend = {"-Xms256m", "-Xmx256m", "-XX:+UseG1GC"})
public class OpportunityBenchmark {
    @Param({"prefix-absent", "prefix-late", "prefix-dense", "prefix-clean", "prefix-builder",
            "branch-first", "branch-last", "branch-miss", "branch-suffix-miss",
            "offset-absent", "offset-late", "offset-dense", "offset-near", "offset-q",
            "loop-negative", "loop-success", "loop-many-zero", "loop-end", "loop-control",
            "snapshot-success", "snapshot-missing", "snapshot-failure"})
    public String workload;
    @Param({"32", "4096"}) public int length;
    private Regex regex;
    private Pattern pattern;
    private Matcher generatedMatcher;
    private java.util.regex.Matcher jdkMatcher;
    private CharSequence[] inputs;
    private boolean find;
    private boolean capture;
    private int cursor;

    @Setup
    public void setup() {
        final var patterns = OpportunityPatternsImpl.INSTANCE;
        find = workload.startsWith("prefix-") || workload.startsWith("offset-");
        capture = workload.startsWith("snapshot-");
        regex = workload.startsWith("prefix-") ? patterns.prefix()
                : workload.startsWith("branch-") ? patterns.branches()
                : workload.equals("offset-q") ? patterns.offsetQ()
                : workload.startsWith("offset-") ? patterns.offset()
                : workload.equals("loop-control") ? patterns.loopControl()
                : workload.startsWith("loop-") ? patterns.loop() : patterns.snapshots();
        pattern = Pattern.compile(regex.pattern());
        inputs = new CharSequence[8];
        for (var i = 0; i < inputs.length; i++) {
            final var suffix = (i & 1) == 0 ? "" : "!";
            final var text = switch (workload) {
                case "prefix-absent", "prefix-builder" -> repeat("abcdeX", length) + suffix;
                case "prefix-late" -> repeat("abcdeX", length) + "abcdef" + (i % 10);
                case "prefix-dense" -> repeat("abcdef" + (i % 10), length);
                case "prefix-clean" -> "x".repeat(length) + suffix;
                case "branch-first" -> "A" + "x".repeat(length) + "Z" + (i % 10);
                case "branch-last" -> "P" + "x".repeat(length) + "Z" + (i % 10);
                case "branch-miss" -> "Q" + "x".repeat(length) + "Z" + (i % 10);
                case "branch-suffix-miss" -> "P" + "x".repeat(length) + "Z!";
                case "offset-absent" -> repeat("AAA-", length) + suffix;
                case "offset-late" -> repeat("AAA-", length) + "ABC:1" + (i % 10);
                case "offset-dense" -> repeat("ABC:1" + (i % 10), length);
                case "offset-near" -> repeat("AAA:xx", length) + suffix;
                case "offset-q" -> repeat("A1-A1-", length) + "B2QC";
                case "loop-negative" -> "9".repeat(length) + "y";
                case "loop-success" -> "1".repeat(length) + "0x";
                case "loop-many-zero" -> repeat("1010", length) + "y";
                case "loop-end" -> "9".repeat(length);
                case "loop-control" -> "1".repeat(length) + "0";
                case "snapshot-success" -> "a".repeat(length) + "bcdefghijklmnopq";
                case "snapshot-missing" -> "a".repeat(length) + "bcdefghijklmnop";
                case "snapshot-failure" -> "a".repeat(length) + "bcdefghijklmnopr";
                default -> throw new IllegalArgumentException(workload);
            };
            inputs[i] = workload.equals("prefix-builder") ? new StringBuilder(text) : text;
        }
        generatedMatcher = regex.matcher("");
        jdkMatcher = pattern.matcher("");
        for (final var input : inputs) {
            final var actual = generatedMatcher.reset(input);
            final var expected = jdkMatcher.reset(input);
            if (find) {
                var steps = 0;
                while (true) {
                    final var a = actual.find();
                    final var e = expected.find();
                    verify(actual, expected, a, e);
                    if (!a) { break; }
                    if (++steps > input.length() + 1) { throw new IllegalStateException("Unbounded search"); }
                }
            } else {
                verify(actual, expected, actual.matches(), expected.matches());
                if (regex.matches(input) != pattern.matcher(input).matches()) {
                    throw new IllegalStateException("Boolean parity " + workload);
                }
            }
        }
        cursor = 0;
    }

    private void verify(final Matcher actual, final java.util.regex.Matcher expected,
                        final boolean a, final boolean e) {
        if (a != e || actual.hitEnd() != expected.hitEnd() || actual.requireEnd() != expected.requireEnd()) {
            throw new IllegalStateException("Result/end-state parity " + workload + "/" + length);
        }
        if (a) {
            if (actual.groupCount() != expected.groupCount()) { throw new IllegalStateException("Groups"); }
            for (var group = 0; group <= actual.groupCount(); group++) {
                if (actual.start(group) != expected.start(group) || actual.end(group) != expected.end(group)
                        || !java.util.Objects.equals(actual.group(group), expected.group(group))) {
                    throw new IllegalStateException("Capture parity " + workload);
                }
            }
        }
    }

    private static String repeat(final String unit, final int length) {
        return unit.repeat((length + unit.length() - 1) / unit.length());
    }

    @Benchmark
    public long generated() {
        final var input = inputs[cursor++ & 7];
        if (!find && !capture) { return regex.matches(input) ? 1 : 0; }
        final var matcher = generatedMatcher.reset(input);
        long checksum = 0;
        if (find) {
            while (matcher.find()) { checksum = 31 * checksum + 17L * matcher.start() + matcher.end(); }
        } else if (matcher.matches()) {
            checksum = 1;
            for (var group = 0; group <= matcher.groupCount(); group++) {
                checksum = 31 * checksum + 17L * matcher.start(group) + matcher.end(group);
            }
        }
        return checksum;
    }

    @Benchmark
    public long jdk() {
        final var input = inputs[cursor++ & 7];
        if (!find && !capture) { return pattern.matcher(input).matches() ? 1 : 0; }
        final var matcher = jdkMatcher.reset(input);
        long checksum = 0;
        if (find) {
            while (matcher.find()) { checksum = 31 * checksum + 17L * matcher.start() + matcher.end(); }
        } else if (matcher.matches()) {
            checksum = 1;
            for (var group = 0; group <= matcher.groupCount(); group++) {
                checksum = 31 * checksum + 17L * matcher.start(group) + matcher.end(group);
            }
        }
        return checksum;
    }

    public static void main(final String[] args) {
        var cases = 0;
        for (final var workload : new String[]{"prefix-absent", "prefix-late", "prefix-dense", "prefix-clean", "prefix-builder",
                "branch-first", "branch-last", "branch-miss", "branch-suffix-miss",
                "offset-absent", "offset-late", "offset-dense", "offset-near", "offset-q",
                "loop-negative", "loop-success", "loop-many-zero", "loop-end", "loop-control",
                "snapshot-success", "snapshot-missing", "snapshot-failure"}) {
            for (final var size : new int[]{32, 4096}) {
                final var benchmark = new OpportunityBenchmark();
                benchmark.workload = workload;
                benchmark.length = size;
                benchmark.setup();
                for (var i = 0; i < 8; i++) {
                    final var actual = benchmark.generated();
                    benchmark.cursor--;
                    if (actual != benchmark.jdk()) { throw new IllegalStateException("Checksum parity " + workload); }
                }
                cases++;
            }
        }
        System.out.println("PARITY OK " + cases + " cases / " + (8 * cases) + " inputs");
    }
}

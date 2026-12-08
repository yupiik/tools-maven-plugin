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
import org.openjdk.jmh.annotations.*;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/** Production-operation comparisons; setup validates exact output before timing. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(value = 2, jvmArgsAppend = {"-Xms256m", "-Xmx256m", "-XX:+UseG1GC"})
public class ProductionRegexBenchmark {
    // Use main --list to obtain all cases, then supply -p workload=<comma-separated names>.
    @Param({"tokenizer-common-number"})
    public String workload;

    @Param({"seed", "1k", "64k"})
    public String inputSize;

    @Param({"fresh", "reused"})
    public String lifecycle;

    private ProductionWorkload selected;
    private Pattern jdkPattern;
    private Matcher generatedMatcher;
    private java.util.regex.Matcher jdkMatcher;
    private String[] inputs;
    private int[][] starts;
    private int[][] ends;
    private int cursor;

    public static List<ProductionWorkload> cases() {
        final var result = new ArrayList<ProductionWorkload>();
        result.addAll(ProductionAsciiDocCases.cases());
        result.addAll(ProductionTokenizerCases.cases());
        result.addAll(ProductionOtherCases.cases());
        final var names = new HashSet<String>();
        for (final var entry : result) {
            if (!names.add(entry.name())) {
                throw new IllegalStateException("Duplicate workload: " + entry.name());
            }
        }
        return List.copyOf(result);
    }

    @Setup(Level.Trial)
    public void setup() {
        prepare(null, null);
    }

    private void prepare(final String engine, final DataOutputStream output) {
        if (!"fresh".equals(lifecycle) && !"reused".equals(lifecycle)) {
            throw new IllegalArgumentException("Unknown lifecycle: " + lifecycle);
        }
        selected = cases().stream().filter(it -> it.name().equals(workload)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown workload: " + workload));
        var flags = 0;
        for (final var flag : selected.regex().flags()) {
            flags |= flag.mask();
        }
        if (engine == null || "jdk".equals(engine)) {
            jdkPattern = Pattern.compile(selected.regex().pattern(), flags);
            jdkMatcher = jdkPattern.matcher("");
        }
        if (engine == null || "generated".equals(engine)) {
            generatedMatcher = selected.regex().matcher("");
        }
        inputs = selected.inputs().clone();
        starts = new int[inputs.length][];
        ends = new int[inputs.length][];
        final var target = switch (inputSize) {
            case "seed" -> 0;
            case "1k" -> 1024;
            case "64k" -> 65536;
            case "1m" -> 1048576;
            default -> throw new IllegalArgumentException(inputSize);
        };
        for (var i = 0; i < inputs.length; i++) {
            if (engine != null) {
                System.out.println("ENGINE " + engine + " seed=" + i + " START");
                System.out.flush();
            }
            // Repetition is explicit: a long input need not retain its seed's match outcome.
            if (target > 0) {
                final var unit = inputs[i].isEmpty() ? " " : inputs[i];
                inputs[i] = unit.repeat(Math.max(1, (target + unit.length() - 1) / unit.length()));
            }
            final var positions = new ArrayList<Integer>();
            final var limits = new ArrayList<Integer>();
            for (var p = 0; p < inputs[i].length(); p++) {
                final var current = inputs[i].charAt(p);
                final var previous = p == 0 ? ' ' : inputs[i].charAt(p - 1);
                final var candidate = switch (selected.operation()) {
                    case ESCAPED_LOOKING_AT -> current == '\\';
                    case NATIVE_PREFIX_FIND -> current == '[';
                    case REGION_MATCHES -> current == '{';
                    default -> selected.name().equals("asciidoc.html.characterReference.regionLookingAt") ?
                            current == '&' : p == 0 || ((Character.isWhitespace(previous) ||
                            ";=,}[({:".contains(String.valueOf(previous))) && !Character.isWhitespace(current));
                };
                if (candidate) {
                    positions.add(p);
                }
            }
            // Candidates are sorted. Cache the next boundary instead of rescanning
            // the same long, whitespace-free suffix for every candidate.
            var wordEnd = 0;
            var closingBrace = -1;
            for (final var position : positions) {
                var end = position;
                if (end < inputs[i].length() && inputs[i].charAt(end) == '{') {
                    if (closingBrace < position) {
                        final var close = inputs[i].indexOf('}', position);
                        closingBrace = close < 0 ? inputs[i].length() : close;
                    }
                    end = closingBrace == inputs[i].length() ? closingBrace : closingBrace + 1;
                } else {
                    if (wordEnd < position) {
                        wordEnd = position;
                    }
                    while (wordEnd < inputs[i].length() && !Character.isWhitespace(inputs[i].charAt(wordEnd))) {
                        wordEnd++;
                    }
                    end = wordEnd;
                }
                limits.add(end);
            }
            starts[i] = positions.stream().mapToInt(Integer::intValue).toArray();
            ends[i] = limits.stream().mapToInt(Integer::intValue).toArray();
            if (engine == null) {
                final var actual = new StringBuilder();
                final var expected = new StringBuilder();
                final var a = evaluateGenerated(i, actual);
                final var b = evaluateJdk(i, expected);
                if (a != b || !actual.toString().equals(expected.toString())) {
                    throw new IllegalStateException("Parity: " + workload + "/" + inputSize + " seed=" + i +
                            " generated=" + excerpt(actual) + " jdk=" + excerpt(expected));
                }
            } else {
                final var trace = new StringBuilder();
                final var checksum = "generated".equals(engine) ? evaluateGenerated(i, trace) : evaluateJdk(i, trace);
                try {
                    // Fixed-width UTF-16 code units preserve even unpaired surrogates exactly.
                    // Include the actual timed return value, not just a hash of the trace.
                    output.writeInt(i);
                    output.writeLong(checksum);
                    output.writeInt(trace.length());
                    for (var c = 0; c < trace.length(); c++) {
                        output.writeChar(trace.charAt(c));
                    }
                    output.flush();
                } catch (final IOException failure) {
                    throw new UncheckedIOException(failure);
                }
                System.out.println("ENGINE " + engine + " seed=" + i + " DONE checksum=" + checksum);
                System.out.flush();
            }
        }
        cursor = 0;
    }

    @Benchmark
    public long generated() {
        return evaluateGenerated(cursor++ & 7, null);
    }

    @Benchmark
    public long jdk() {
        return evaluateJdk(cursor++ & 7, null);
    }

    private long evaluateGenerated(final int index, final StringBuilder trace) {
        final var input = inputs[index];
        final var matcher = selected.operation() == ProductionWorkload.Operation.SPLIT || selected.operation() == ProductionWorkload.Operation.STRING_SPLIT ||
                (selected.operation() == ProductionWorkload.Operation.MATCHES && !"reused".equals(lifecycle)) ? null :
                "reused".equals(lifecycle) ? generatedMatcher.reset(input) : selected.regex().matcher(input);
        switch (selected.operation()) {
            case MATCHES: {
                final var matched = matcher == null ? selected.regex().matches(input) : matcher.matches();
                if (trace != null) {
                    trace.append(matched);
                }
                return matched ? 1 : 0;
            }
            case MATCH_CAPTURES: {
                final var matched = matcher.matches();
                if (trace != null) {
                    trace.append(matched);
                }
                return matched ? captures(matcher, trace) : 0;
            }
            case FIND_CAPTURES: {
                long sum = 1;
                while (matcher.find()) {
                    sum = 31 * sum + captures(matcher, trace);
                }
                return sum;
            }
            case FIND_FROM: {
                long sum = 1;
                var start = 0;
                while (start <= input.length() && matcher.find(start)) {
                    sum = 31 * sum + captures(matcher, trace);
                    final var end = matcher.end();
                    start = end == matcher.start() ? end + 1 : end;
                }
                return sum;
            }
            case REGION_LOOKING_AT, REGION_MATCHES, ESCAPED_LOOKING_AT: {
                long sum = 1;
                final var bounded = selected.operation() == ProductionWorkload.Operation.REGION_MATCHES;
                if (selected.operation() == ProductionWorkload.Operation.ESCAPED_LOOKING_AT) {
                    matcher.useTransparentBounds(true).useAnchoringBounds(false);
                }
                for (var p = 0; p < starts[index].length; p++) {
                    matcher.region(starts[index][p], bounded ? ends[index][p] : input.length());
                    final var matched = bounded ? matcher.matches() : matcher.lookingAt();
                    if (trace != null) {
                        trace.append(matched).append(';');
                    }
                    sum = 31 * sum + (matched ? captures(matcher, trace) : 0);
                }
                return sum;
            }
            case NATIVE_PREFIX_FIND: {
                long sum = 1;
                matcher.useTransparentBounds(true).useAnchoringBounds(true);
                for (final var bracket : starts[index]) {
                    matcher.region(0, bracket + 1);
                    if (matcher.find()) {
                        sum = 31 * sum + captures(matcher, trace);
                    } else {
                        sum = 31 * sum;
                        if (trace != null) {
                            trace.append("false;");
                        }
                    }
                }
                return sum;
            }
            case TRANSPARENT_FIND: {
                long sum = 1;
                matcher.useTransparentBounds(true).useAnchoringBounds(false);
                var start = 0;
                while (start <= input.length()) {
                    matcher.region(start, input.length());
                    if (!matcher.find()) {
                        break;
                    }
                    sum = 31 * sum + captures(matcher, trace);
                    final var end = matcher.end();
                    start = end == matcher.start() ? end + 1 : end;
                }
                return sum;
            }
            case REPLACE_ALL: {
                return output(matcher.replaceAll(selected.replacement()), trace);
            }
            case REPLACE_FIRST: {
                return output(matcher.replaceFirst(selected.replacement()), trace);
            }
            case FUNCTIONAL_REPLACE: {
                return output(matcher.replaceAll(match -> java.util.regex.Matcher.quoteReplacement(match.group(1))), trace);
            }
            case SPLIT, STRING_SPLIT: {
                final var parts = selected.regex().split(input, selected.limit());
                long sum = 1;
                for (final var part : parts) {
                    sum = 31 * sum + output(part, trace);
                }
                return sum;
            }
            default: {
                throw new IllegalStateException(selected.operation().name());
            }
        }
    }

    private long evaluateJdk(final int index, final StringBuilder trace) {
        final var input = inputs[index];
        final var matcher = selected.operation() == ProductionWorkload.Operation.SPLIT || selected.operation() == ProductionWorkload.Operation.STRING_SPLIT ? null :
                "reused".equals(lifecycle) ? jdkMatcher.reset(input) : jdkPattern.matcher(input);
        switch (selected.operation()) {
            case MATCHES: {
                final var matched = matcher.matches();
                if (trace != null) {
                    trace.append(matched);
                }
                return matched ? 1 : 0;
            }
            case MATCH_CAPTURES: {
                final var matched = matcher.matches();
                if (trace != null) {
                    trace.append(matched);
                }
                return matched ? captures(matcher, trace) : 0;
            }
            case FIND_CAPTURES: {
                long sum = 1;
                while (matcher.find()) {
                    sum = 31 * sum + captures(matcher, trace);
                }
                return sum;
            }
            case FIND_FROM: {
                long sum = 1;
                var start = 0;
                while (start <= input.length() && matcher.find(start)) {
                    sum = 31 * sum + captures(matcher, trace);
                    final var end = matcher.end();
                    start = end == matcher.start() ? end + 1 : end;
                }
                return sum;
            }
            case REGION_LOOKING_AT, REGION_MATCHES, ESCAPED_LOOKING_AT: {
                long sum = 1;
                final var bounded = selected.operation() == ProductionWorkload.Operation.REGION_MATCHES;
                if (selected.operation() == ProductionWorkload.Operation.ESCAPED_LOOKING_AT) {
                    matcher.useTransparentBounds(true).useAnchoringBounds(false);
                }
                for (var p = 0; p < starts[index].length; p++) {
                    matcher.region(starts[index][p], bounded ? ends[index][p] : input.length());
                    final var matched = bounded ? matcher.matches() : matcher.lookingAt();
                    if (trace != null) {
                        trace.append(matched).append(';');
                    }
                    sum = 31 * sum + (matched ? captures(matcher, trace) : 0);
                }
                return sum;
            }
            case NATIVE_PREFIX_FIND: {
                long sum = 1;
                matcher.useTransparentBounds(true).useAnchoringBounds(true);
                for (final var bracket : starts[index]) {
                    matcher.region(0, bracket + 1);
                    if (matcher.find()) {
                        sum = 31 * sum + captures(matcher, trace);
                    } else {
                        sum = 31 * sum;
                        if (trace != null) {
                            trace.append("false;");
                        }
                    }
                }
                return sum;
            }
            case TRANSPARENT_FIND: {
                long sum = 1;
                matcher.useTransparentBounds(true).useAnchoringBounds(false);
                var start = 0;
                while (start <= input.length()) {
                    matcher.region(start, input.length());
                    if (!matcher.find()) {
                        break;
                    }
                    sum = 31 * sum + captures(matcher, trace);
                    final var end = matcher.end();
                    start = end == matcher.start() ? end + 1 : end;
                }
                return sum;
            }
            case REPLACE_ALL: {
                return output(matcher.replaceAll(selected.replacement()), trace);
            }
            case REPLACE_FIRST: {
                return output(matcher.replaceFirst(selected.replacement()), trace);
            }
            case FUNCTIONAL_REPLACE: {
                return output(matcher.replaceAll(match -> java.util.regex.Matcher.quoteReplacement(match.group(1))), trace);
            }
            case SPLIT, STRING_SPLIT: {
                // Benchmark the actual JDK String API too: literal separators have fast paths.
                final var parts = selected.operation() == ProductionWorkload.Operation.STRING_SPLIT ?
                        input.split(selected.regex().pattern(), selected.limit()) : jdkPattern.split(input, selected.limit());
                long sum = 1;
                for (final var part : parts) {
                    sum = 31 * sum + output(part, trace);
                }
                return sum;
            }
            default: {
                throw new IllegalStateException(selected.operation().name());
            }
        }
    }

    private static long output(final String text, final StringBuilder trace) {
        if (trace != null) {
            trace.append(text == null ? -1 : text.length()).append(':').append(text).append(';');
        }
        return text == null ? 0 : text.hashCode();
    }

    private static String excerpt(final StringBuilder text) {
        return text.substring(0, Math.min(256, text.length()));
    }

    private static long captures(final io.yupiik.regex.api.MatchResult matcher, final StringBuilder trace) {
        long sum = 1;
        for (var group = 0; group <= matcher.groupCount(); group++) {
            final var start = matcher.start(group);
            final var end = matcher.end(group);
            if (trace != null) {
                trace.append(start).append(',').append(end).append(':');
            }
            sum = 31 * sum + start;
            sum = 31 * sum + end;
            sum = 31 * sum + output(matcher.group(group), trace);
        }
        return sum;
    }

    private static long captures(final java.util.regex.MatchResult matcher, final StringBuilder trace) {
        long sum = 1;
        for (var group = 0; group <= matcher.groupCount(); group++) {
            final var start = matcher.start(group);
            final var end = matcher.end(group);
            if (trace != null) {
                trace.append(start).append(',').append(end).append(':');
            }
            sum = 31 * sum + start;
            sum = 31 * sum + end;
            sum = 31 * sum + output(matcher.group(group), trace);
        }
        return sum;
    }

    public static void main(final String[] args) {
        if (args.length > 0 && args[0].equals("--trace")) {
            if (args.length != 6 || !("generated".equals(args[1]) || "jdk".equals(args[1]))) {
                throw new IllegalArgumentException("Expected --trace generated|jdk workload inputSize lifecycle output");
            }
            final var benchmark = new ProductionRegexBenchmark();
            benchmark.workload = args[2];
            benchmark.inputSize = args[3];
            benchmark.lifecycle = args[4];
            System.out.println("ENGINE " + args[1] + " PREPARE pid=" + ProcessHandle.current().pid() +
                    " " + benchmark.workload + "/" + benchmark.inputSize + "/" + benchmark.lifecycle);
            System.out.flush();
            try (final var output = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(Path.of(args[5]))))) {
                benchmark.prepare(args[1], output);
                output.writeInt(-1); // Only successful completion writes the terminator.
            } catch (final IOException failure) {
                throw new UncheckedIOException(failure);
            }
            return;
        }
        final var entries = cases();
        if (args.length > 0 && args[0].equals("--list")) {
            System.out.println(String.join(",", entries.stream().map(ProductionWorkload::name).toList()));
            return;
        }
        var passed = 0;
        final var failures = new ArrayList<String>();
        final var sizes = args.length > 0 ? args : new String[]{"seed", "1k", "64k"};
        for (final var entry : entries) {
            for (final var size : sizes) {
                for (final var lifecycle : new String[]{"fresh", "reused"}) {
                    final var benchmark = new ProductionRegexBenchmark();
                    benchmark.workload = entry.name();
                    benchmark.inputSize = size;
                    benchmark.lifecycle = lifecycle;
                    try {
                        benchmark.setup();
                        passed++;
                        System.out.println("PARITY OK " + entry.name() + "/" + size + "/" + lifecycle + " " + entry.operation());
                    } catch (final RuntimeException | StackOverflowError failure) {
                        failures.add(entry.name() + "/" + size + "/" + lifecycle + ": " + failure);
                        System.err.println("PARITY FAIL " + failures.get(failures.size() - 1));
                    }
                }
            }
        }
        System.out.println("Parity cases passed=" + passed + " failed=" + failures.size());
        if (!failures.isEmpty()) {
            throw new IllegalStateException(String.join("\n", failures));
        }
    }
}

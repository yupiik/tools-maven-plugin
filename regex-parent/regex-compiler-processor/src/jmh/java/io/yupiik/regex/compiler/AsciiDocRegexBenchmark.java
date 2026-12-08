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

import io.yupiik.regex.api.Regex;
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

import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Warm fresh-call APIs on a fixed, repeatedly reused eight-string corpus per case.
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(value = 2, jvmArgsAppend = {"-Xms256m", "-Xmx256m", "-XX:+UseG1GC"})
public class AsciiDocRegexBenchmark {
    @Param({"integer", "length", "attributeDefinition", "headerMacro", "attributeReference", "email", "grapheme"})
    public String pattern;

    @Param({"short", "long"})
    public String inputSize;

    private Regex generated;
    private Pattern jdk;
    private boolean findAll;
    private String[] inputs;
    private int cursor;

    @Setup(Level.Trial)
    public void setup() {
        final var patterns = AsciiDocPatternsImpl.INSTANCE;
        generated = switch (pattern) {
            case "integer" -> patterns.integer();
            case "length" -> patterns.length();
            case "attributeDefinition" -> patterns.attributeDefinition();
            case "headerMacro" -> patterns.headerMacro();
            case "attributeReference" -> patterns.attributeReference();
            case "email" -> patterns.email();
            case "grapheme" -> patterns.grapheme();
            default -> throw new IllegalArgumentException(pattern);
        };
        jdk = Pattern.compile(generated.pattern());
        findAll = pattern.equals("attributeReference") || pattern.equals("email") || pattern.equals("grapheme");
        final var large = inputSize.equals("long");
        final var digits = large ? "1234567890".repeat(16) : "1234";
        final var name = large ? "document-name-".repeat(10) : "toc";
        final var text = large ? "Some ordinary document text. ".repeat(12) : "Text ";
        inputs = switch (pattern) {
            case "integer" -> new String[]{digits, "+" + digits, "-" + digits, "0", digits + "x", "x" + digits, "+", ""};
            case "length" -> new String[]{digits + "px", digits + ".25em", "100%", "42", digits + "pixels", digits + ".", "auto", ""};
            case "attributeDefinition" -> new String[]{":" + name + ": " + text, ":toc:", ":title: " + text, ":author: Jane Doe", name + ": " + text, ":" + name, ":\tbad: x", ""};
            case "headerMacro" -> new String[]{"image::" + name + ".png[" + text + "]", "include::chapter.adoc[]", "video::clip.mp4[width=640]", "plantuml::diagram[]  ", "image:" + name + "[]", "image::" + name + "[", text, ""};
            case "attributeReference" -> new String[]{text + "{docname} " + text, "{toc}{title}{author}", text + "{revision}" + text + "{date}", "{file-name}", text, "{unclosed" + text, "{contains space}", ""};
            case "email" -> new String[]{text + "jane.doe@example.org " + text, "a@b.io c.d+tag@example.com", text + "support@yupiik.com", "first.last+tag@sub.example.net", text, "not-an-email@example", "invalid @ example . org", ""};
            case "grapheme" -> new String[]{"Plain ASCII text.", "Cafe\u0301 and re\u0301sume\u0301", "\ud83d\udc69\u200d\ud83d\udcbb \ud83d\udc68\u200d\ud83d\udc69\u200d\ud83d\udc67", "\ud83c\uddeb\ud83c\uddf7 \ud83c\uddfa\ud83c\uddf8", "\ud83d\udc4d\ud83c\udffd", "\u6f22\u5b57\u304b\u306a", "line\r\nnext\n", ""};
            default -> throw new IllegalArgumentException(pattern);
        };
        if (large && pattern.equals("grapheme")) {
            for (var i = 0; i < inputs.length; i++) {
                inputs[i] = inputs[i].repeat(24);
            }
        }
        validate();
    }

    private void validate() {
        for (final var input : inputs) {
            final var actual = generated.matcher(input);
            final var expected = jdk.matcher(input);
            if (generated.matches(input) != jdk.matcher(input).matches()) {
                throw new IllegalStateException("matches parity: " + pattern + "/" + inputSize + " input=" + input);
            }
            for (;;) {
                final var a = actual.find();
                final var b = expected.find();
                if (a != b) {
                    throw new IllegalStateException("find parity: " + pattern + "/" + inputSize + " input=" + input);
                }
                if (!a) {
                    break;
                }
                if (actual.groupCount() != expected.groupCount()) {
                    throw new IllegalStateException("group-count parity");
                }
                for (var group = 0; group <= actual.groupCount(); group++) {
                    if (actual.start(group) != expected.start(group) || actual.end(group) != expected.end(group) ||
                            !Objects.equals(actual.group(group), expected.group(group))) {
                        throw new IllegalStateException("capture parity: " + pattern + "/" + inputSize + " group=" + group);
                    }
                }
            }
            if (evaluateGenerated(input) != evaluateJdk(input)) {
                throw new IllegalStateException("checksum parity");
            }
        }
        cursor = 0;
    }

    @Benchmark
    public long generated() {
        return evaluateGenerated(inputs[cursor++ & 7]);
    }

    @Benchmark
    public long jdk() {
        return evaluateJdk(inputs[cursor++ & 7]);
    }

    private long evaluateGenerated(final String input) {
        if (!findAll) {
            return generated.matches(input) ? 1L : 0L;
        }
        final var matcher = generated.matcher(input);
        long checksum = 1;
        while (matcher.find()) {
            checksum = 31 * checksum + matcher.start();
            checksum = 31 * checksum + matcher.end();
        }
        return checksum;
    }

    private long evaluateJdk(final String input) {
        if (!findAll) {
            return jdk.matcher(input).matches() ? 1L : 0L;
        }
        final var matcher = jdk.matcher(input);
        long checksum = 1;
        while (matcher.find()) {
            checksum = 31 * checksum + matcher.start();
            checksum = 31 * checksum + matcher.end();
        }
        return checksum;
    }

    public static void main(final String[] args) {
        for (final var pattern : new String[]{"integer", "length", "attributeDefinition", "headerMacro", "attributeReference", "email", "grapheme"}) {
            for (final var size : new String[]{"short", "long"}) {
                final var benchmark = new AsciiDocRegexBenchmark();
                benchmark.pattern = pattern;
                benchmark.inputSize = size;
                benchmark.setup();
                var minimum = Integer.MAX_VALUE;
                var maximum = 0;
                var sum = 0;
                var hits = 0;
                for (final var input : benchmark.inputs) {
                    minimum = Math.min(minimum, input.length());
                    maximum = Math.max(maximum, input.length());
                    sum += input.length();
                    if (benchmark.jdk.matcher(input).find()) {
                        hits++;
                    }
                }
                System.out.printf("PARITY OK %-20s %-5s operation=%-7s corpus=8 length[min/mean/max]=%d/%.1f/%d findHits=%d%n",
                        pattern, size, benchmark.findAll ? "findAll" : "matches", minimum, sum / 8.0, maximum, hits);
            }
        }
    }
}

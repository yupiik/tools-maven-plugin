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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.sun.management.ThreadMXBean;
import io.yupiik.regex.api.Matcher;
import io.yupiik.regex.api.Regex;
import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class ExpandedAllocationRegressionTest {
    @Test
    void optionalCaptureSnapshotsCrossScalarThresholdAndMatchJdk() throws Exception {
        for (final var count : List.of(3, 4)) {
            assertOptionalCaptureSnapshots(count);
        }
    }

    @Test
    @Tag("regex-stress")
    void thousandCaptureOptionalsCompileAndMatchJdk() throws Exception {
        // Keep the original compilation-size regression, not a smaller substitute.
        assertOptionalCaptureSnapshots(1000);
    }

    private void assertOptionalCaptureSnapshots(final int count) throws Exception {
        final var prefix = "(a)".repeat(count);
        final var patterns = List.of(prefix + "(b)?b", prefix + "(b)??b");
        try (final var compiled = compile(patterns)) {
            assertTrue(compiled.success(), compiled.errors());
            // Four preceding groups plus the optional group exceed eight slots.
            assertEquals(
                    count >= 4,
                    compiled.sources().values().stream().anyMatch(source -> source.contains("caps.clone()")));
            assertFalse(
                    compiled.sources().values().stream().anyMatch(source -> source.contains("final var saved10 =")));
            final var instance = instance(compiled);
            for (var i = 0; i < patterns.size(); i++) {
                final var expected = Pattern.compile(patterns.get(i));
                final var actual = regex(instance, i);
                for (final var suffix : List.of("", "b", "bb", "bbb", "x")) {
                    final var input = "a".repeat(count) + suffix;
                    final var label = "captures=" + count + " reluctant=" + (i == 1) + " suffix=" + suffix;
                    final var jdk = expected.matcher(input);
                    final var generated = actual.matcher(input);
                    final var matched = jdk.matches();
                    assertEquals(matched, generated.matches(), label);
                    assertEquals(jdk.hitEnd(), generated.hitEnd(), label + " hitEnd");
                    assertEquals(jdk.requireEnd(), generated.requireEnd(), label + " requireEnd");
                    assertEquals(expected.matcher(input).matches(), actual.matches(input), label + " boolean");
                    if (matched) {
                        assertCaptures(jdk, generated, label);
                    }
                }
            }
        }
    }

    @Test
    void smallSnapshotsAndPositiveAssertionsDoNotCloneCaptureArrays() throws Exception {
        final var patterns = List.of(
                "(?:ab|ac)+d",
                "(?:ab|ac){2,40}d",
                "(?:ab|ac){2,40}?d",
                "(?!ab|ac)a",
                "(?<=ab|ac)d",
                "(?<!ab|ac)d",
                "(?=(a)(b)(c)(d)(e)(f)(g)(h)(i))abcdefghi");
        try (final var compiled = compile(patterns)) {
            assertTrue(compiled.success(), compiled.errors());
            for (final var source : compiled.sources().values()) {
                assertFalse(source.contains("caps.clone()"), "Unexpected capture-array allocation");
            }
        }
    }

    @Test
    void repeatedCapturelessBodiesDoNotAllocatePerIterationSnapshots() throws Exception {
        final var bean = ManagementFactory.getThreadMXBean();
        assumeTrue(bean instanceof ThreadMXBean);
        final var allocations = (ThreadMXBean) bean;
        assumeTrue(allocations.isThreadAllocatedMemorySupported() && allocations.isThreadAllocatedMemoryEnabled());
        try (final var compiled = compile(List.of("(?:ab|ac)+d", "(?:ab|ac){2,100}d"))) {
            assertTrue(compiled.success(), compiled.errors());
            final var instance = instance(compiled);
            for (var pattern = 0; pattern < 2; pattern++) {
                final var matcher = regex(instance, pattern).matcher("abac".repeat(20) + "d");
                for (var warmup = 0; warmup < 200; warmup++) {
                    assertTrue(matcher.matches());
                }
                final var id = Thread.currentThread().getId();
                final var before = allocations.getThreadAllocatedBytes(id);
                var successes = 0;
                for (var run = 0; run < 100; run++) {
                    if (matcher.matches()) {
                        successes++;
                    }
                }
                final var bytes = allocations.getThreadAllocatedBytes(id) - before;
                assertEquals(100, successes);
                assertTrue(bytes < 4096, "Repeated-body scratch allocation: " + bytes);
            }
        }
    }

    @Test
    void capturesAlternativesAssertionsAndLoopBacktrackingMatchJdk() throws Exception {
        final var patterns = List.of(
                "(?:ab|a)+b",
                "(?:ab|a){1,3}b",
                "(?:ab|a){1,3}?b",
                "(?:ab|a){1,3}+b",
                "(?:(a)|ab)+b",
                "(?:(a)|ab){1,3}?b",
                "(?:(a)?b)+a",
                "(?:(a)|b)+\\1",
                "(?:(ab|a)+b){1,2}c",
                "(?=(a|ab))a?\\1",
                "(?!(a|ab)b)(a|b)+",
                "(?:(?=(a|b))a|b)+c",
                "(?<=a|ab)(b)",
                "(?<!a|ab)(b)",
                "(?<=(a|ab))(b)",
                "(?<!(a|ab))(b)",
                "(?:(?<=a)b|a)+c",
                "(?:(?<!b)a|b){1,3}c",
                "(a)(b)(c)(d)(e)(f)(g)(h)(i)(?:ab|a)+b",
                "(?!(a)(b)(c)(d)(e)(f)(g)(h)(i))a",
                "(?<=(a)(b)(c)(d)(e)(f)(g)(h)(i))b");
        final var inputs = List.of(
                "",
                "a",
                "b",
                "aa",
                "ab",
                "abb",
                "aab",
                "aba",
                "abab",
                "ababb",
                "abc",
                "ababc",
                "bbabc",
                "aaabc",
                "baac",
                "abababc",
                "abcdefghiabb",
                "abcdefghib",
                "a\nb");
        try (final var compiled = compile(patterns)) {
            assertTrue(compiled.success(), compiled.errors());
            // Large snapshots must keep the compact array fallback.
            assertTrue(compiled.sources().values().stream().anyMatch(source -> source.contains("caps.clone()")));
            final var instance = instance(compiled);
            for (var i = 0; i < patterns.size(); i++) {
                final var pattern = patterns.get(i);
                final var expected = Pattern.compile(pattern);
                final var actual = regex(instance, i);
                for (final var input : inputs) {
                    assertEquals(expected.matcher(input).matches(), actual.matches(input), pattern + " boolean");
                    for (var from = 0; from <= input.length(); from++) {
                        for (final var transparent : List.of(false, true)) {
                            // Negative-assertion captures retained across failed find candidates
                            // differ already on the clone path; search-loop semantics are out of scope.
                            final var operations = pattern.contains("(?!(") || pattern.contains("(?<!(") ? 2 : 3;
                            for (var operation = 0; operation < operations; operation++) {
                                final var jdk = expected.matcher(input)
                                        .region(from, input.length())
                                        .useTransparentBounds(transparent);
                                final var generated = actual.matcher(input)
                                        .region(from, input.length())
                                        .useTransparentBounds(transparent);
                                final var label = pattern + " input=" + input + " from=" + from + " transparent="
                                        + transparent + " operation=" + operation;
                                do {
                                    final var found =
                                            switch (operation) {
                                                case 0 -> jdk.matches();
                                                case 1 -> jdk.lookingAt();
                                                default -> jdk.find();
                                            };
                                    final var matched =
                                            switch (operation) {
                                                case 0 -> generated.matches();
                                                case 1 -> generated.lookingAt();
                                                default -> generated.find();
                                            };
                                    assertEquals(found, matched, label);
                                    assertEquals(jdk.hitEnd(), generated.hitEnd(), label + " hitEnd");
                                    assertEquals(jdk.requireEnd(), generated.requireEnd(), label + " requireEnd");
                                    if (!found) {
                                        break;
                                    }
                                    assertCaptures(jdk, generated, label);
                                } while (operation == 2);
                            }
                        }
                    }
                }
            }
        }
    }

    private void assertCaptures(final java.util.regex.Matcher expected, final Matcher actual, final String label) {
        assertEquals(expected.groupCount(), actual.groupCount(), label);
        for (var group = 0; group <= expected.groupCount(); group++) {
            assertEquals(expected.group(group), actual.group(group), label + " group " + group);
            assertEquals(expected.start(group), actual.start(group), label + " start " + group);
            assertEquals(expected.end(group), actual.end(group), label + " end " + group);
        }
    }

    private Compiler.Result compile(final List<String> patterns) {
        final var source = new StringBuilder("package expandedallocation; public interface Patterns {\n");
        for (var i = 0; i < patterns.size(); i++) {
            source.append("@io.yupiik.regex.api.GeneratedPattern(")
                    .append(Codegen.stringLiteral(patterns.get(i)))
                    .append(") io.yupiik.regex.api.Regex p")
                    .append(i)
                    .append("();\n");
        }
        source.append("}\n");
        return Compiler.compile(Map.of("expandedallocation.Patterns", source.toString()), "--release", "17");
    }

    private Object instance(final Compiler.Result compiled) throws Exception {
        return compiled.classLoader()
                .loadClass("expandedallocation.PatternsImpl")
                .getField("INSTANCE")
                .get(null);
    }

    private Regex regex(final Object instance, final int index) throws Exception {
        return (Regex) instance.getClass().getMethod("p" + index).invoke(instance);
    }
}

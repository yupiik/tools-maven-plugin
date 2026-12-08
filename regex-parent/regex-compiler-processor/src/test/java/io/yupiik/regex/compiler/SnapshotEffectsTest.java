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

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.sun.management.ThreadMXBean;
import io.yupiik.regex.api.Regex;
import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

public class SnapshotEffectsTest {
    private static final String PREFIX = "(a*)(b)(c)(d)(e)(f)(g)(h)(i)(j)(k)(l)(m)(n)(o)(p)";

    @Test
    public void terminalOptionalEffectsAndFallbacksMatchJdk() throws Exception {
        final var patterns = List.of(
                PREFIX + "(q)?",
                PREFIX + "(q)??",
                PREFIX + "(?:(q)|(r))?",
                PREFIX + "(?:(q)(?=s))?",
                PREFIX + "(?:(q)\\16)?",
                PREFIX + "(?:(q)?r)?",
                PREFIX + "(?:(q)(r))*",
                PREFIX + "(q)?r",
                "(a(b)?)+",
                "(?:(a)|(b))?",
                "(?:(a)?b)?",
                "(?:(?=(a))a)?");
        final var inputs = List.of(
                "",
                "a",
                "aa",
                "ab",
                "aba",
                "abb",
                "b",
                "r",
                "q",
                "ar",
                "bcdefghijklmnop",
                "abcdefghijklmnop",
                "abcdefghijklmnopq",
                "abcdefghijklmnopr",
                "abcdefghijklmnopqr",
                "abcdefghijklmnopqs",
                "abcdefghijklmnopqp",
                "aabcdefghijklmnopq",
                "abcdefghijklmnop\ud800",
                "\ud83d\ude00abcdefghijklmnopq");
        try (final var compiled = compile(patterns)) {
            assertTrue(compiled.success(), compiled.errors());
            final var instance = compiled.classLoader()
                    .loadClass("snapshotprobe.PatternsImpl")
                    .getField("INSTANCE")
                    .get(null);
            for (var index = 0; index < patterns.size(); index++) {
                final var pattern = Pattern.compile(patterns.get(index));
                final var regex =
                        (Regex) instance.getClass().getMethod("p" + index).invoke(instance);
                for (final var input : inputs) {
                    assertEquals(
                            pattern.matcher(input).matches(), regex.matches(input), patterns.get(index) + " boolean");
                    for (var start = 0; start <= input.length(); start++) {
                        for (final var transparent : List.of(false, true)) {
                            for (final var anchoring : List.of(false, true)) {
                                for (var operation = 0; operation < 3; operation++) {
                                    final var expected = pattern.matcher(input)
                                            .region(start, input.length())
                                            .useTransparentBounds(transparent)
                                            .useAnchoringBounds(anchoring);
                                    final var actual = regex.matcher(input)
                                            .region(start, input.length())
                                            .useTransparentBounds(transparent)
                                            .useAnchoringBounds(anchoring);
                                    final var label = patterns.get(index) + " start=" + start + " op=" + operation;
                                    var steps = 0;
                                    while (true) {
                                        final var e = operation == 0
                                                ? expected.matches()
                                                : operation == 1 ? expected.lookingAt() : expected.find();
                                        final var a = operation == 0
                                                ? actual.matches()
                                                : operation == 1 ? actual.lookingAt() : actual.find();
                                        assertEquals(e, a, label);
                                        assertEquals(expected.hitEnd(), actual.hitEnd(), label + " hitEnd");
                                        assertEquals(expected.requireEnd(), actual.requireEnd(), label + " requireEnd");
                                        if (e) {
                                            for (var group = 0; group <= expected.groupCount(); group++) {
                                                assertEquals(expected.start(group), actual.start(group), label);
                                                assertEquals(expected.end(group), actual.end(group), label);
                                                assertEquals(expected.group(group), actual.group(group), label);
                                            }
                                        }
                                        if (operation != 2 || !e) {
                                            break;
                                        }
                                        assertTrue(++steps <= input.length() + 1);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    public void readOnlyCapturesDoNotForceAnOptionalClone() throws Exception {
        try (final var compiled = compile(List.of(PREFIX + "(q)?"))) {
            assertTrue(compiled.success(), compiled.errors());
            final var source = compiled.generated("snapshotprobe.PatternsImpl");
            assertFalse(source.contains("caps.clone()"));
            assertFalse(source.contains("final var saved2 ="));
            assertTrue(source.contains("final var saved34 ="));
            final var instance = compiled.classLoader()
                    .loadClass("snapshotprobe.PatternsImpl")
                    .getField("INSTANCE")
                    .get(null);
            final var regex = (Regex) instance.getClass().getMethod("p0").invoke(instance);
            final var matcher = regex.matcher("abcdefghijklmnopq");
            final var bean = ManagementFactory.getThreadMXBean();
            assumeTrue(bean instanceof ThreadMXBean);
            final var allocations = (ThreadMXBean) bean;
            assumeTrue(allocations.isThreadAllocatedMemorySupported() && allocations.isThreadAllocatedMemoryEnabled());
            for (var warm = 0; warm < 10000; warm++) {
                matcher.matches();
            }
            final var id = Thread.currentThread().getId();
            final var before = allocations.getThreadAllocatedBytes(id);
            var successes = 0;
            for (var run = 0; run < 1000; run++) {
                if (matcher.matches()) {
                    successes++;
                }
            }
            final var bytes = allocations.getThreadAllocatedBytes(id) - before;
            assertEquals(1000, successes);
            assertTrue(bytes < 8192, "Snapshot scratch: " + bytes);
        }
    }

    @Test
    public void unknownContinuationAndLargeWriteSetsRetainFallback() throws Exception {
        try (final var compiled = compile(List.of(PREFIX + "(q)?r", "(?:(a)(b)(c)(d)(e))?"))) {
            assertTrue(compiled.success(), compiled.errors());
            assertTrue(compiled.generated("snapshotprobe.PatternsImpl").contains("caps.clone()"));
        }
    }

    private static Compiler.Result compile(final List<String> patterns) {
        final var source = new StringBuilder("package snapshotprobe; public interface Patterns {");
        for (var i = 0; i < patterns.size(); i++) {
            source.append("@io.yupiik.regex.api.GeneratedPattern(\"")
                    .append(patterns.get(i).replace("\\", "\\\\").replace("\"", "\\\""))
                    .append("\") io.yupiik.regex.api.Regex p")
                    .append(i)
                    .append("();");
        }
        return Compiler.compile(
                Map.of("snapshotprobe.Patterns", source.append("}").toString()),
                "--release",
                "17",
                "-Aregex.report=false");
    }
}

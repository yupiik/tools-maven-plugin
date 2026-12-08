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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.sun.management.ThreadMXBean;
import io.yupiik.regex.api.Matcher;
import io.yupiik.regex.api.Regex;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class SearchPerformanceTest {
    private static final List<String> PATTERNS = List.of(
            "[ab]+c",
            "[ab]+a",
            "[ab]{2,}c",
            "[ab]+?(c)",
            "[ab]++c",
            "(a+)b\\1",
            "[\\w.+-]+@[\\w.-]+\\.[a-zA-Z]{2,}",
            "\\{(?<name>[^ }]+)}",
            "a(?=b)|b$",
            "(?:ab|a)*c");

    @Test
    void searchesRegionsAndReusedStateMatchJdk() throws Exception {
        final var inputs = new ArrayList<>(List.of(
                "",
                "a",
                "aaabcaabc",
                "abbac",
                "aabac",
                "abc\nabc",
                "a\ud83d\ude00bc",
                "{one}{two} broken {bad name} {three}",
                "not-an-email@example jane@example.org",
                "prefix a@b.io c.d+tag@example.com suffix",
                "abac abaa",
                "aaaa!aaac"));
        for (var value = 0; value < 256; value++) {
            var encoded = value;
            final var input = new StringBuilder();
            for (var i = 0; i < 4; i++) {
                input.append("abc!".charAt(encoded & 3));
                encoded >>>= 2;
            }
            inputs.add(input.toString());
        }
        try (final var compiled = compile()) {
            assertTrue(compiled.success(), compiled.errors());
            final var instance = compiled.classLoader()
                    .loadClass("searchperf.PatternsImpl")
                    .getField("INSTANCE")
                    .get(null);
            for (var i = 0; i < PATTERNS.size(); i++) {
                final var pattern = PATTERNS.get(i);
                final var regex = (Regex) instance.getClass().getMethod("p" + i).invoke(instance);
                final var oracle = Pattern.compile(pattern);
                final var actual = regex.matcher("");
                final var expected = oracle.matcher("");
                for (final var input : inputs) {
                    actual.reset(input);
                    expected.reset(input);
                    compareFinds(expected, actual, pattern + " / " + input);
                    for (var start = 0; start <= Math.min(input.length(), 4); start++) {
                        assertEquals(expected.find(start), actual.find(start), pattern + " find(int)");
                        compareMatch(expected, actual, pattern);
                        actual.region(start, input.length());
                        expected.region(start, input.length());
                        compareFinds(expected, actual, pattern + " region");
                        actual.reset();
                        expected.reset();
                    }
                }
            }
        }
    }

    @Test
    void failedAsciiRunsAreNotRetriedAtEveryCharacter() throws Exception {
        try (final var compiled = compile()) {
            assertTrue(compiled.success(), compiled.errors());
            final var instance = compiled.classLoader()
                    .loadClass("searchperf.PatternsImpl")
                    .getField("INSTANCE")
                    .get(null);
            final var regex = (Regex) instance.getClass().getMethod("p6").invoke(instance);
            final var text = "ordinaryword".repeat(1000) + "! jane@example.org";
            final var input = new CountingInput(text);
            final var actual = regex.matcher(input);
            assertTrue(actual.find());
            assertEquals("jane@example.org", actual.group());
            assertTrue(input.reads < 12 * text.length(), "search must be linear, reads=" + input.reads);
        }
    }

    @Test
    void repeatedFindsDoNotAllocatePerMatchScratchArrays() throws Exception {
        final var bean = ManagementFactory.getThreadMXBean();
        assumeTrue(bean instanceof ThreadMXBean);
        final var allocations = (ThreadMXBean) bean;
        assumeTrue(allocations.isThreadAllocatedMemorySupported() && allocations.isThreadAllocatedMemoryEnabled());
        try (final var compiled = compile()) {
            assertTrue(compiled.success(), compiled.errors());
            final var instance = compiled.classLoader()
                    .loadClass("searchperf.PatternsImpl")
                    .getField("INSTANCE")
                    .get(null);
            final var regex = (Regex) instance.getClass().getMethod("p7").invoke(instance);
            final var matcher = regex.matcher("{name} ".repeat(1000));
            for (var i = 0; i < 100; i++) {
                assertEquals(1000, count(matcher));
            }
            final var id = Thread.currentThread().getId();
            final var before = allocations.getThreadAllocatedBytes(id);
            final var found = count(matcher);
            final var bytes = allocations.getThreadAllocatedBytes(id) - before;
            assertEquals(1000, found);
            assertTrue(bytes < 1024, "scratch allocation must not scale with matches, allocated=" + bytes);
        }
    }

    private static int count(final Matcher matcher) {
        matcher.reset();
        var count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private static Compiler.Result compile() throws Exception {
        final var source = new StringBuilder("package searchperf; public interface Patterns {\n");
        for (var i = 0; i < PATTERNS.size(); i++) {
            source.append("@io.yupiik.regex.api.GeneratedPattern(")
                    .append(Codegen.stringLiteral(PATTERNS.get(i)))
                    .append(") io.yupiik.regex.api.Regex p")
                    .append(i)
                    .append("();\n");
        }
        return Compiler.compile(
                Map.of("searchperf.Patterns", source.append("}\n").toString()));
    }

    private static void compareFinds(final java.util.regex.Matcher expected, final Matcher actual, final String label) {
        while (true) {
            final var found = expected.find();
            assertEquals(found, actual.find(), label);
            compareMatch(expected, actual, label);
            assertEquals(expected.hitEnd(), actual.hitEnd(), label + " hitEnd");
            assertEquals(expected.requireEnd(), actual.requireEnd(), label + " requireEnd");
            if (!found) {
                break;
            }
        }
    }

    private static void compareMatch(final java.util.regex.Matcher expected, final Matcher actual, final String label) {
        if (actual.hasMatch()) {
            for (var group = 0; group <= actual.groupCount(); group++) {
                assertEquals(expected.start(group), actual.start(group), label);
                assertEquals(expected.end(group), actual.end(group), label);
                assertEquals(expected.group(group), actual.group(group), label);
            }
        }
    }

    private static final class CountingInput implements CharSequence {
        private final String text;
        private int reads;

        private CountingInput(final String text) {
            this.text = text;
        }

        @Override
        public int length() {
            return text.length();
        }

        @Override
        public char charAt(final int index) {
            reads++;
            return text.charAt(index);
        }

        @Override
        public CharSequence subSequence(final int start, final int end) {
            return text.subSequence(start, end);
        }
    }
}

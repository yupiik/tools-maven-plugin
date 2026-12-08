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

import io.yupiik.regex.api.Regex;
import io.yupiik.regex.api.RegexFlags;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

public class DuplicateImplementationTest {
    @Test
    public void aliasesPreserveMetadataFlagsCapturesAndBooleanSignatures() throws Exception {
        final var source = """
                package dedupprobe;
                import io.yupiik.regex.api.*;
                public interface Aliases {
                    @GeneratedPattern(value="(?<value>a+)b", comments="getter one") Regex first();
                    @GeneratedPattern(value="(?<value>a+)b", comments="getter two") Regex second();
                    @GeneratedPattern(value="(?<value>a+)b", comments="boolean string") boolean string(String input);
                    @GeneratedPattern(value="(?<value>a+)b", comments="boolean sequence") boolean sequence(CharSequence input);
                    @GeneratedPattern(value="(?<value>a+)b", flags=RegexFlags.CASE_INSENSITIVE) Regex insensitive();
                    @GeneratedPattern("(?<value>\\\\x61+)b") Regex differentlySpelled();
                }
                """;
        try (final var compiled =
                Compiler.compile(Map.of("dedupprobe.Aliases", source), "--release", "17", "-Aregex.report=false")) {
            assertTrue(compiled.success(), compiled.errors());
            final var instance = compiled.classLoader()
                    .loadClass("dedupprobe.AliasesImpl")
                    .getField("INSTANCE")
                    .get(null);
            final var first = (Regex) instance.getClass().getMethod("first").invoke(instance);
            final var second = (Regex) instance.getClass().getMethod("second").invoke(instance);
            final var insensitive =
                    (Regex) instance.getClass().getMethod("insensitive").invoke(instance);
            final var spelled =
                    (Regex) instance.getClass().getMethod("differentlySpelled").invoke(instance);
            assertEquals("(?<value>a+)b", first.pattern());
            assertEquals(first.pattern(), second.pattern());
            assertEquals(Set.of(), first.flags());
            assertEquals(Set.of(RegexFlags.CASE_INSENSITIVE), insensitive.flags());
            assertEquals("(?<value>\\x61+)b", spelled.pattern());
            assertFalse(first.matches("AAB"));
            assertTrue(insensitive.matches("AAB"));
            assertTrue(spelled.matches("aab"));
            for (final var regex : List.of(first, second, insensitive, spelled)) {
                final var matcher = regex.matcher("!aaab?");
                assertTrue(matcher.find());
                assertEquals(1, matcher.start());
                assertEquals(5, matcher.end());
                assertEquals("aaa", matcher.group("value"));
                assertFalse(matcher.find());
            }
            for (final var input : List.of("", "ab", "aab", "aaa", "AAB", "!ab")) {
                assertEquals(
                        first.matches(input),
                        instance.getClass().getMethod("string", String.class).invoke(instance, input));
                assertEquals(
                        first.matches(input),
                        instance.getClass()
                                .getMethod("sequence", CharSequence.class)
                                .invoke(instance, new StringBuilder(input)));
            }
            final var generated = compiled.generated("dedupprobe.AliasesImpl");
            for (final var comment : List.of("getter one", "getter two", "boolean string", "boolean sequence")) {
                assertTrue(generated.contains(comment));
            }
            final var executor = Executors.newFixedThreadPool(2);
            try {
                final Callable<Boolean> task = () -> {
                    for (var i = 0; i < 1000; i++) {
                        final var left = first.matcher("aaab");
                        final var right = second.matcher("ab");
                        if (!left.matches()
                                || !right.matches()
                                || !"aaa".equals(left.group("value"))
                                || !"a".equals(right.group("value"))) {
                            return false;
                        }
                    }
                    return true;
                };
                final var left = executor.submit(task);
                final var right = executor.submit(task);
                assertTrue(left.get(10, TimeUnit.SECONDS));
                assertTrue(right.get(10, TimeUnit.SECONDS));
            } finally {
                executor.shutdownNow();
                assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS));
            }
        }
    }

    @Test
    public void duplicateCountDoesNotMultiplyMatchingCode() throws Exception {
        long oneSource = 0;
        long oneBytes = 0;
        for (final var count : List.of(1, 10, 100)) {
            final var source = new StringBuilder("package dedupprobe; public interface Many {");
            for (var i = 0; i < count; i++) {
                source.append("@io.yupiik.regex.api.GeneratedPattern(\"(?<value>a+)b\") io.yupiik.regex.api.Regex p")
                        .append(i)
                        .append("();");
            }
            try (final var compiled = Compiler.compile(
                    Map.of("dedupprobe.Many", source.append("}").toString()),
                    "--release",
                    "17",
                    "-Aregex.report=false")) {
                assertTrue(compiled.success(), compiled.errors());
                final var generated = compiled.generated("dedupprobe.ManyImpl").length();
                long bytes = 0;
                try (final var paths = Files.walk(compiled.root())) {
                    for (final var file : paths.filter(path -> path.toString().endsWith(".class"))
                            .toList()) {
                        bytes += Files.size(file);
                    }
                }
                System.out.println("FOOTPRINT duplicates=" + count + " source=" + generated + " classes=" + bytes);
                if (count == 1) {
                    oneSource = generated;
                    oneBytes = bytes;
                }
                assertTrue(generated < oneSource * 6);
                assertTrue(bytes < oneBytes * 6);
                final var instance = compiled.classLoader()
                        .loadClass("dedupprobe.ManyImpl")
                        .getField("INSTANCE")
                        .get(null);
                for (var i = 0; i < count; i++) {
                    final var regex =
                            (Regex) instance.getClass().getMethod("p" + i).invoke(instance);
                    assertTrue(regex.matches("aaab"));
                    assertFalse(regex.matches("aaa"));
                }
            }
        }
    }
}

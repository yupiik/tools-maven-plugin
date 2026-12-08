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
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Warm matching only: compilation and class loading happen outside measurement.
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(2)
public class RegexBenchmark {
    @Param({"literal", "letters", "prefix"})
    public String pattern;

    @Param({"matching", "nonmatching", "embedded"})
    public String inputKind;

    private Compiler.Result compilation;
    private Regex generated;
    private Pattern jdk;
    private String input;

    @Setup(Level.Trial)
    public void setup() throws Exception {
        final var expression = switch (pattern) {
            case "literal" -> "literal";
            case "letters" -> "[a-z]+";
            case "prefix" -> "literal.*";
            default -> throw new IllegalArgumentException(pattern);
        };
        final var matching = "prefix".equals(pattern) ? "literal123" : "literal";
        input = switch (inputKind) {
            case "matching" -> matching;
            case "nonmatching" -> "0123456789";
            case "embedded" -> "123" + matching + "456";
            default -> throw new IllegalArgumentException(inputKind);
        };
        jdk = Pattern.compile(expression);
        compilation = Compiler.compile(Map.of("bench.Patterns", """
                package bench;
                import io.yupiik.regex.api.GeneratedPattern;
                import io.yupiik.regex.api.Regex;
                public interface Patterns {
                    @GeneratedPattern("%s") Regex regex();
                }
                """.formatted(expression)));
        try {
            if (!compilation.success()) {
                throw new IllegalStateException(compilation.errors());
            }
            if (compilation.generated("bench.PatternsImpl").contains("java.util.regex")) {
                throw new IllegalStateException("Generated matcher must not delegate to java.util.regex");
            }
            final var implementation = compilation.classLoader().loadClass("bench.PatternsImpl");
            final var instance = implementation.getField("INSTANCE").get(null);
            generated = (Regex) implementation.getMethod("regex").invoke(instance);
            final var expectedMatch = "matching".equals(inputKind);
            final var expectedFind = !"nonmatching".equals(inputKind);
            if (generated.matches(input) != expectedMatch || jdk.matcher(input).matches() != expectedMatch ||
                    generated.matcher(input).find() != expectedFind || jdk.matcher(input).find() != expectedFind) {
                throw new IllegalStateException("Unexpected matching behavior for " + pattern + "/" + inputKind);
            }
        } catch (final Exception | Error failure) {
            compilation.close();
            compilation = null;
            throw failure;
        }
    }

    @TearDown(Level.Trial)
    public void tearDown() {
        if (compilation != null) {
            compilation.close();
            compilation = null;
        }
    }

    @Benchmark
    public boolean generatedMatches() {
        return generated.matches(input);
    }

    @Benchmark
    public boolean generatedFind() {
        return generated.matcher(input).find();
    }

    @Benchmark
    public boolean jdkMatches() {
        return jdk.matcher(input).matches();
    }

    @Benchmark
    public boolean jdkFind() {
        return jdk.matcher(input).find();
    }
}

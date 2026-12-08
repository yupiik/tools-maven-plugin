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
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Warmup;

import java.io.File;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * End-to-end child JVM startup, class loading and first match, not isolated regex initialization.
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.SingleShotTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 0)
@Measurement(iterations = 5)
@Fork(1)
public class RegexColdStartBenchmark {
    private Compiler.Result compilation;
    private String java;
    private String classpath;

    @Setup(Level.Trial)
    public void setup() throws Exception {
        compilation = Compiler.compile(Map.of(
                "coldbench.Patterns", """
                        package coldbench;
                        import io.yupiik.regex.api.GeneratedPattern;
                        import io.yupiik.regex.api.Regex;
                        public interface Patterns {
                            @GeneratedPattern("[a-z]+") Regex regex();
                        }
                        """,
                "coldbench.GeneratedMain", """
                        package coldbench;
                        public class GeneratedMain {
                            public static void main(final String[] args) {
                                if (!PatternsImpl.INSTANCE.regex().matches(args[0])) {
                                    throw new IllegalStateException("Expected a match");
                                }
                            }
                        }
                        """,
                "coldbench.JdkMain", """
                        package coldbench;
                        public class JdkMain {
                            public static void main(final String[] args) {
                                if (!java.util.regex.Pattern.compile("[a-z]+").matcher(args[0]).matches()) {
                                    throw new IllegalStateException("Expected a match");
                                }
                            }
                        }
                        """));
        try {
            if (!compilation.success()) {
                throw new IllegalStateException(compilation.errors());
            }
            if (compilation.generated("coldbench.PatternsImpl").contains("java.util.regex")) {
                throw new IllegalStateException("Generated matcher must not delegate to java.util.regex");
            }
            java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
            final var api = Path.of(Regex.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            classpath = compilation.root() + File.pathSeparator + api;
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
    public void generatedColdStart() throws Exception {
        run("coldbench.GeneratedMain");
    }

    @Benchmark
    public void jdkColdStart() throws Exception {
        run("coldbench.JdkMain");
    }

    private void run(final String main) throws Exception {
        final var process = new ProcessBuilder(java, "-cp", classpath, main, "literal")
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
        try {
            process.getOutputStream().close();
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Child JVM timed out: " + main);
            }
            if (process.exitValue() != 0) {
                throw new IllegalStateException("Child JVM failed: " + main + " (exit " + process.exitValue() + ")");
            }
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                // Reap the child even if the benchmark thread is interrupted.
                boolean interrupted = false;
                while (true) {
                    try {
                        process.waitFor();
                        break;
                    } catch (final InterruptedException interruption) {
                        interrupted = true;
                    }
                }
                if (interrupted) {
                    Thread.currentThread().interrupt();
                }
            }
        }
    }
}

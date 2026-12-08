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

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

/**
 * Compiles sources in memory, with the processor and the {@code regex-api} on the classpath,
 * so tests both check the generated code and run it.
 */
final class Compiler {
    private Compiler() {
        // no instantiation
    }

    /**
     * The outcome of a compilation.
     *
     * @param success      {@code true} if the compilation succeeded.
     * @param diagnostics the diagnostics, in order.
     * @param sources     the generated sources, by qualified name.
     * @param root        the compiled classes directory.
     * @param loaders     class loaders owned by this result.
     */
    record Result(
            boolean success,
            List<Diagnostic<? extends JavaFileObject>> diagnostics,
            Map<String, String> sources,
            Path root,
            List<URLClassLoader> loaders)
            implements AutoCloseable {

        String errors() {
            final var out = new StringBuilder();
            for (final var diagnostic : diagnostics) {
                if (diagnostic.getKind() == Diagnostic.Kind.ERROR) {
                    out.append(diagnostic.getMessage(null)).append('\n');
                }
            }
            return out.toString();
        }

        String generated(final String qualifiedName) {
            final var source = sources.get(qualifiedName);
            if (source == null) {
                throw new AssertionError("No generated source " + qualifiedName + ", got " + sources.keySet()
                        + (success ? "" : "\nerrors:\n" + errors()));
            }
            return source;
        }

        @Override
        public void close() {
            try {
                for (final var loader : loaders) {
                    loader.close();
                }
                try (final var files = Files.walk(root.getParent())) {
                    for (final var file :
                            files.sorted(Comparator.reverseOrder()).toList()) {
                        Files.deleteIfExists(file);
                    }
                }
            } catch (final IOException e) {
                throw new UncheckedIOException(e);
            }
        }

        ClassLoader classLoader() {
            try {
                if (loaders.isEmpty()) {
                    loaders.add(new URLClassLoader(new URL[] {root.toUri().toURL()}, Compiler.class.getClassLoader()));
                }
                return loaders.get(0);
            } catch (final IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    /**
     * @param sources the sources to compile, keyed by qualified name.
     * @param options the javac options, e.g. {@code -Aregex.report=false}.
     * @return the compilation outcome.
     */
    static Result compile(final Map<String, String> sources, final String... options) {
        final var compiler = ToolProvider.getSystemJavaCompiler();
        if (compiler == null) {
            throw new IllegalStateException("No system Java compiler, run the tests on a JDK");
        }
        try {
            final var root = Files.createTempDirectory("regex-compiler-test");
            final var classes = root.resolve("classes");
            final var generatedDir = root.resolve("generated");
            Files.createDirectories(classes);
            Files.createDirectories(generatedDir);
            final var diagnostics = new DiagnosticCollector<JavaFileObject>();
            final var units = new ArrayList<JavaFileObject>();
            for (final var entry : sources.entrySet()) {
                units.add(new Source(entry.getKey(), entry.getValue()));
            }
            final var arguments = new ArrayList<>(Arrays.asList(
                    "-classpath",
                    System.getProperty("java.class.path"),
                    "-proc:full",
                    "-Xlint:all",
                    "-d",
                    classes.toString(),
                    "-s",
                    generatedDir.toString()));
            arguments.addAll(Arrays.asList(options));
            try (final var fileManager = compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
                final var success = compiler.getTask(null, fileManager, diagnostics, arguments, null, units)
                        .call();
                return new Result(
                        Boolean.TRUE.equals(success),
                        diagnostics.getDiagnostics(),
                        readSources(generatedDir),
                        classes,
                        new ArrayList<>());
            }
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Map<String, String> readSources(final Path directory) {
        final var sources = new LinkedHashMap<String, String>();
        try (final var files = Files.walk(directory)) {
            files.filter(it -> it.toString().endsWith(".java")).sorted().forEach(file -> {
                try {
                    final var relative = directory.relativize(file).toString();
                    final var name = relative.substring(0, relative.length() - ".java".length())
                            .replace(File.separatorChar, '.');
                    sources.put(name, Files.readString(file));
                } catch (final IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
        } catch (final IOException e) {
            throw new UncheckedIOException(e);
        }
        return sources;
    }

    /**
     * A source in memory.
     */
    private static final class Source extends SimpleJavaFileObject {
        private final String content;

        private Source(final String qualifiedName, final String content) {
            super(URI.create("string:///" + qualifiedName.replace('.', '/') + ".java"), Kind.SOURCE);
            this.content = content;
        }

        @Override
        public CharSequence getCharContent(final boolean ignoreEncodingErrors) {
            return content;
        }
    }
}

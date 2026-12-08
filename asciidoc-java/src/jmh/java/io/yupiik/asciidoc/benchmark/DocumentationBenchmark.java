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
package io.yupiik.asciidoc.benchmark;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.internal.LocalContextResolver;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

/** Real, externally staged documentation, using only APIs present in release 1.3.0. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 5, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(3)
public class DocumentationBenchmark {
    @Param({"fusion-configuration", "fusion-handlebars", "fusion-tracing", "quarkus-getting-started", "tools-quickstart"})
    public String workload;

    @Param({"false", "true"})
    public boolean sourceTracking;

    private Parser parser;
    private Parser.ParserContext context;
    private Path documentPath;
    private List<String> lines;
    private Document document;
    private AsciidoctorLikeHtmlRenderer.Configuration rendererConfiguration;

    @Setup
    public void setup() throws IOException, NoSuchAlgorithmException {
        final var inputRoot = System.getProperty("asciidoc.benchmark.inputs");
        if (inputRoot == null || inputRoot.isBlank()) {
            throw new IllegalArgumentException("Set asciidoc.benchmark.inputs in both launcher and fork JVMs");
        }
        final var root = Path.of(inputRoot).toRealPath();
        final var manifest = new Properties();
        try (final var reader = Files.newBufferedReader(root.resolve("benchmarks.properties"), StandardCharsets.UTF_8)) {
            manifest.load(reader);
        }
        documentPath = root.resolve(required(manifest, workload + ".source")).toRealPath();
        if (!documentPath.startsWith(root)) {
            throw new IllegalArgumentException("Documentation source outside the staged input root: " + documentPath);
        }
        final var bytes = Files.readAllBytes(documentPath);
        final var digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        if (!digest.equals(required(manifest, workload + ".sha256"))) {
            throw new IllegalStateException("Documentation digest mismatch: " + workload);
        }
        lines = new String(bytes, StandardCharsets.UTF_8).lines().toList();
        final var attributes = new LinkedHashMap<String, String>();
        final var prefix = workload + ".attribute.";
        for (final var key : manifest.stringPropertyNames()) {
            if (key.startsWith(prefix)) {
                attributes.put(key.substring(prefix.length()), manifest.getProperty(key).replace("${root}", root.toString()));
            }
        }
        parser = new Parser(Map.copyOf(attributes));
        context = new Parser.ParserContext(new LocalContextResolver(documentPath.getParent()),
                sourceTracking ? (element, span) -> { } : null);
        document = parse();
        rendererConfiguration = new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "nofooter", "true"));
        // Fail setup, rather than reporting a fast rendering exception as a measurement.
        render();
    }

    @Benchmark
    public Document parse() {
        return parser.parse(documentPath, lines, context);
    }

    @Benchmark
    public String render() {
        final var renderer = new AsciidoctorLikeHtmlRenderer(rendererConfiguration);
        renderer.visit(document);
        return renderer.result();
    }

    @Benchmark
    public String parseAndRender() {
        final var renderer = new AsciidoctorLikeHtmlRenderer(rendererConfiguration);
        renderer.visit(parse());
        return renderer.result();
    }

    private String required(final Properties manifest, final String name) {
        final var value = manifest.getProperty(name);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Missing documentation benchmark property: " + name);
        }
        return value;
    }
}

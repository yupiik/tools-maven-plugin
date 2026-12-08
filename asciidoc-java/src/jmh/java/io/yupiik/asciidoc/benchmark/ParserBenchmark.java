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
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.internal.Reader;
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

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/** Fixed, offline workloads shared by baseline and candidate measurements. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(2)
public class ParserBenchmark {
    @Param({"plain", "mixed", "table", "unmatched", "include"})
    public String workload;

    @Param({"false", "true"})
    public boolean sourceTracking;

    @Param({"1"})
    public int scale;

    private Parser parser;
    private Parser.ParserContext context;
    private String source;
    private List<String> lines;
    private Document document;
    private AsciidoctorLikeHtmlRenderer.Configuration rendererConfiguration;

    @Setup
    public void setup() {
        parser = new Parser();
        final var resolverContent = List.of("Included *text* and https://example.org[link].", "");
        context = new Parser.ParserContext((ref, encoding) -> Optional.of(resolverContent),
                sourceTracking ? (element, span) -> { } : null);
        source = "= Benchmark\n:version: 1\n\n" + (switch (workload) {
            case "plain" -> "A plain paragraph with several words and no inline markup.\n\n".repeat(32);
            case "mixed" -> ("== Section\n\nA *bold* word, _emphasis_, `code`, {version}, " +
                    "https://example.org[link] and an image:icon.png[icon].\n\n" +
                    "* First\n* Second\n\n[source,java]\n----\nint value = 42;\n----\n\n").repeat(12);
            case "table" -> "[cols=\"1,1,1\",options=header]\n|===\n|Key |Value |Description\n" +
                    "|alpha |beta |A plain cell\n".repeat(128) + "|===\n";
            case "unmatched" -> "Literal unmatched brackets: [abc [def [ghi and {unbound}.\n\n".repeat(128);
            case "include" -> "include::part.adoc[]\n\n".repeat(32);
            default -> throw new IllegalArgumentException(workload);
        }).repeat(scale);
        lines = source.lines().toList();
        document = parser.parse(source, context);
        rendererConfiguration = new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true"));
    }

    @Benchmark
    public Parser initialize() {
        return new Parser();
    }

    @Benchmark
    public Header header() {
        return parser.parseHeader(new Reader(lines), context);
    }

    @Benchmark
    public Document parse() {
        return parser.parse(source, context);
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
        renderer.visit(parser.parse(source, context));
        return renderer.result();
    }
}

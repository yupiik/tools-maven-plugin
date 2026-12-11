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
import io.yupiik.asciidoc.parser.extension.AttributeSnapshot;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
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

import java.util.concurrent.TimeUnit;

/** Issue #292: declining recognition with many document attributes, with and without reading them. */
@State(Scope.Thread)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MILLISECONDS)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Fork(2)
public class ExtensionAttributesBenchmark {
    @Param({"0", "100", "1000"})
    public int attributes;

    @Param({"none", "inline-decline", "inline-read", "block-decline", "block-read"})
    public String registration;

    private Parser parser;
    private String source;
    private Document document;

    @Setup
    public void setup() {
        final var doc = new StringBuilder();
        for (int i = 0; i < attributes; i++) {
            doc.append(":attr-").append(i).append(": value ").append(i).append('\n');
        }
        doc.append('\n');
        for (int i = 0; i < 1000; i++) {
            doc.append("Paragraph ").append(i).append(" with *bold*, `code` and a link:https://example.com[link].\n\n");
        }
        source = doc.toString();

        final var config = new Parser.Configuration();
        switch (registration) {
            case "none" -> { }
            case "inline-decline" -> config.registerInlineParser("noop", InlineStage.MACROS,
                    Precedence.AFTER_BUILTINS, () -> input -> ParseAttempt.decline());
            case "inline-read" -> config.registerInlineParser("read", InlineStage.MACROS,
                    Precedence.AFTER_BUILTINS, () -> input -> readAndDecline(input.attributes()));
            case "block-decline" -> config.registerBlockParser("noop", Precedence.AFTER_BUILTINS,
                    () -> input -> ParseAttempt.decline());
            case "block-read" -> config.registerBlockParser("read", Precedence.AFTER_BUILTINS,
                    () -> input -> readAndDecline(input.attributes()));
            default -> throw new IllegalArgumentException(registration);
        }
        parser = new Parser(config);
        document = parse();
    }

    private <T> ParseAttempt<T> readAndDecline(final AttributeSnapshot snapshot) {
        final var expected = attributes == 0 ? null : "value 0";
        if (!java.util.Objects.equals(expected, snapshot.value("attr-0"))) {
            throw new IllegalStateException("Unexpected attribute value");
        }
        return ParseAttempt.decline();
    }

    @Benchmark
    public Document parse() {
        return parser.parse(source, new Parser.ParserContext(null));
    }

    @Benchmark
    public String renderHtml() {
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visit(document);
        return renderer.result();
    }

    @Benchmark
    public String renderMarkdown() {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }
}

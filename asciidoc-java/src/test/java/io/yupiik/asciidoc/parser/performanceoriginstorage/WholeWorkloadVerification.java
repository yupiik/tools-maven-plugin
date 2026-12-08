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
package io.yupiik.asciidoc.parser.performanceoriginstorage;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceListener;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.engine.SourceStream;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.internal.LocalContextResolver;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;

/** Untimed whole-document equivalence evidence, executed unchanged against each private release. */
public final class WholeWorkloadVerification {
    private static final List<String> WORKLOADS = List.of("fusion-configuration", "fusion-handlebars", "fusion-tracing", "quarkus-getting-started", "tools-quickstart");

    public static void main(final String[] args) throws Exception {
        final var root = Path.of(args[0]).toRealPath();
        final var out = Path.of(args[1]);
        Files.createDirectories(out);
        final var properties = new Properties();
        try (final var reader = Files.newBufferedReader(root.resolve("benchmarks.properties"))) {
            properties.load(reader);
        }
        final var report = new StringBuilder("workload\ttracking\tdeclining\trepetition\tcallbacks\tincludes\tdeclines\tstatus\n");
        for (final var workload : WORKLOADS) {
            final var path = root.resolve(properties.getProperty(workload + ".source")).toRealPath();
            require(hash(Files.readAllBytes(path)).equals(properties.getProperty(workload + ".sha256")), "Input digest: " + path);
            final var lines = new ArrayList<>(Files.readAllLines(path));
            final var original = List.copyOf(lines);
            final var attributes = new LinkedHashMap<String, String>();
            final var prefix = workload + ".attribute.";
            for (final var key : properties.stringPropertyNames()) {
                if (key.startsWith(prefix)) {
                    attributes.put(key.substring(prefix.length()), properties.getProperty(key).replace("${root}", root.toString()));
                }
            }
            for (final boolean tracking : List.of(false, true)) {
                for (final boolean declining : List.of(false, true)) {
                    final var stem = workload + "-tracking-" + tracking + "-declining-" + declining;
                    final long[] declines = {0};
                    final var configuration = new Parser.Configuration().setGlobalAttributes(attributes);
                    if (declining) {
                        for (final var precedence : Precedence.values()) {
                            configuration.registerBlockParser("block-" + precedence, precedence, () -> input -> {
                                declines[0]++;
                                return ParseAttempt.decline();
                            });
                            for (final var stage : InlineStage.values()) {
                                configuration.registerInlineParser(stage + "-" + precedence, stage, precedence, () -> input -> {
                                    declines[0]++;
                                    return ParseAttempt.decline();
                                });
                            }
                        }
                    }
                    final var parser = new DispatchParser(configuration);
                    Map<String, String> previous = null;
                    for (int repetition = 0; repetition < 2; repetition++) {
                        final var includes = new ArrayList<String>();
                        final var snapshots = new IdentityHashMap<List<String>, List<String>>();
                        final var delegate = new LocalContextResolver(path.getParent());
                        final RelativeContentResolver resolver = (parent, reference, charset) -> {
                            require(!reference.contains("://"), "Network forbidden: " + reference);
                            final var resolved = delegate.resolve(parent, reference, charset).orElseThrow();
                            final var real = resolved.path().toAbsolutePath().normalize();
                            require(real.startsWith(root), "Include escaped root: " + real);
                            includes.add(encode(parent) + "\t" + encode(reference) + "\t" + charset + "\t" + encode(real) + "\t" + encode(resolved.content()));
                            snapshots.put(resolved.content(), List.copyOf(resolved.content()));
                            return Optional.of(resolved);
                        };
                        final var identities = new IdentityHashMap<Element, Integer>();
                        final var callbacks = new ArrayList<String>();
                        final SourceListener listener = tracking ? (element, span) -> {
                            final int id = identities.computeIfAbsent(element, key -> identities.size());
                            callbacks.add(id + "\t" + element.getClass().getName() + "\t" + encode(span));
                        } : null;
                        parser.dispatch.clear();
                        declines[0] = 0;
                        final var document = parser.parse(path, lines, new Parser.ParserContext(resolver, listener));
                        require(original.equals(lines), "Root lines mutated");
                        snapshots.forEach((value, snapshot) -> require(value.equals(snapshot), "Include lines mutated"));
                        require(!tracking || !callbacks.isEmpty(), "No tracked callbacks");
                        if (tracking) {
                            for (final var element : document.body().children()) {
                                require(identities.containsKey(element), "Retained body identity not reported");
                            }
                        }
                        require(!declining || declines[0] > 0, "Declining recognizers never invoked");
                        final var outputs = new LinkedHashMap<String, String>();
                        outputs.put("html", html(document));
                        outputs.put("md", markdown(document));
                        outputs.put("callbacks", String.join("\n", callbacks));
                        outputs.put("resolver", String.join("\n", includes));
                        outputs.put("dispatch", String.join("\n", parser.dispatch));
                        outputs.put("declines", Long.toString(declines[0]));
                        if (previous != null) {
                            require(previous.equals(outputs), "Repeated invocation differs: " + stem);
                        }
                        previous = outputs;
                        for (final var entry : outputs.entrySet()) {
                            Files.writeString(out.resolve(stem + "." + entry.getKey()), entry.getValue());
                        }
                        report.append(workload).append('\t').append(tracking).append('\t').append(declining).append('\t').append(repetition)
                                .append('\t').append(callbacks.size()).append('\t').append(includes.size()).append('\t').append(declines[0]).append("\tPASS\n");
                    }
                }
            }
        }
        Files.writeString(out.resolve("summary.tsv"), report);
        Files.writeString(out.resolve("input-root.txt"), root.toString());
        System.out.print(report);
    }

    private static String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "nofooter", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private static String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }

    private static String encode(final Object value) {
        final var string = String.valueOf(value);
        return string.length() + ":" + string;
    }

    private static String hash(final byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    private static void require(final boolean condition, final String message) {
        if (!condition) {
            throw new IllegalStateException(message);
        }
    }

    private static final class DispatchParser extends Parser {
        private final List<String> dispatch = new ArrayList<>();

        private DispatchParser(final Configuration configuration) {
            super(configuration);
        }

        @Override
        public Header parseHeader(final Path path, final Reader reader, final ParserContext context) {
            dispatch.add("header\t" + path + "\t" + reader.getLineOffset());
            return super.parseHeader(path, reader, context);
        }

        @Override
        public Body parseBody(final Reader reader, final ContentResolver resolver, final Map<String, String> attributes) {
            dispatch.add("body\t" + reader.getFile() + "\t" + reader.getLineOffset());
            if (reader instanceof SourceStream.SourceReader source) {
                final int count = source.getLineOffset() + source.getNextLines().size();
                for (int i = 0; i < count; i++) {
                    dispatch.add(i + "\t" + encode(source.document(i)) + "\t" + source.includes(i) + "\t" + source.group(i, i + 1) + "\t" +
                            source.continuesIncludedFragment(i) + "\t" + encode(source.sourceLine(i)) + "\t" +
                            (source.getSourceListener() == null ? "untracked" : encode(source.originAtOffset(i))));
                }
            }
            return super.parseBody(reader, resolver, attributes);
        }
    }
}

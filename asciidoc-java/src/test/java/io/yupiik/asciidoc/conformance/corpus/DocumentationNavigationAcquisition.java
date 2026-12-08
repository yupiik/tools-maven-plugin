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
package io.yupiik.asciidoc.conformance.corpus;

import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Bounded, opt-in public HTML acquisition. No browser, script execution, dependencies or generators. */
public final class DocumentationNavigationAcquisition {
    public static final String BASE = "https://docs.asciidoctor.org/asciidoc/latest/";
    private static final String METADATA_HEADER = """
            #
            # Copyright (c) 2020 - present - Yupiik SAS - https://www.yupiik.com
            # Licensed under the Apache License, Version 2.0 (the "License");
            # you may not use this file except in compliance
            # with the License.  You may obtain a copy of the License at
            #
            #  http://www.apache.org/licenses/LICENSE-2.0
            #
            # Unless required by applicable law or agreed to in writing,
            # software distributed under the License is distributed on an
            # "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
            # KIND, either express or implied.  See the License for the
            # specific language governing permissions and limitations
            # under the License.
            #

            """;
    public static final List<String> SELECTED = List.of("text/bold/", "text/italic/", "text/monospace/", "text/highlight/",
            "text/subscript-and-superscript/", "lists/unordered/", "verbatim/literal-blocks/", "tables/build-a-basic-table/");
    private static final Pattern TOKENS = Pattern.compile("<li\\b[^>]*>|</li>|<a\\b[^>]*class=\"[^\"]*\\bnav-link\\b[^\"]*\"[^>]*href=\"([^\"]*)\"[^>]*>(.*?)</a>", Pattern.DOTALL);
    private static final Pattern EXAMPLES = Pattern.compile("<pre\\b[^>]*>\\s*<code\\b[^>]*data-lang=\"asciidoc\"[^>]*>(.*?)</code>\\s*</pre>", Pattern.DOTALL);
    private static final Pattern ENTITY = Pattern.compile("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);");
    private static final Pattern TAG = Pattern.compile("<[^>]+>");
    private static final Map<String, String> ENTITIES = Map.of("amp", "&", "lt", "<", "gt", ">", "quot", "\"", "apos", "'", "nbsp", "\u00a0");

    private DocumentationNavigationAcquisition() {
        // no instances
    }

    public static void main(final String[] args) throws Exception {
        if (args.length != 2 || !"--acquire".equals(args[0])) {
            throw new IllegalArgumentException("Usage: java DocumentationNavigationAcquisition.java --acquire NEW-resource-directory");
        }
        final var root = Path.of(args[1]);
        Files.createDirectory(root); // refusal includes partial captures
        Files.createDirectory(root.resolve("snapshots"));
        Files.createDirectory(root.resolve("examples"));
        final var started = Instant.now();
        final var index = fetch(BASE);
        write(root.resolve("snapshots/index.html"), index);
        final var pages = navigation(index);
        final var snapshots = new LinkedHashMap<String, String>();
        final var snapshotFiles = new LinkedHashMap<String, String>();
        for (final var selected : SELECTED) {
            final var url = BASE + selected;
            if (pages.stream().noneMatch(page -> page.url().equals(url) && page.leaf())) {
                throw new IllegalStateException("Selected page is not a navigation leaf: " + url);
            }
            final var html = fetch(url);
            final var file = "snapshots/" + selected.substring(0, selected.length() - 1).replace('/', '-') + ".html";
            write(root.resolve(file), html);
            snapshots.put(url, html);
            snapshotFiles.put(url, file);
        }
        final var navigation = new StringBuilder("url\ttitle\tnavigation-kind\tvisit-status\tsnapshot\tsha256\n");
        for (final var page : pages) {
            final var snapshot = snapshots.get(page.url());
            navigation.append(page.url()).append('\t').append(page.title()).append('\t').append(page.leaf() ? "LEAF" : "BRANCH")
                    .append('\t').append(snapshot == null ? "UNVISITED" : "VISITED").append('\t')
                    .append(snapshot == null ? "-" : snapshotFiles.get(page.url())).append('\t')
                    .append(snapshot == null ? "-" : digest(snapshot)).append('\n');
        }
        write(root.resolve("navigation.tsv"), navigation.toString());
        final var examples = new StringBuilder("id\tpage\tblock\tstatus\tsource\tsha256\n");
        final var manifest = new StringBuilder(METADATA_HEADER + "schema=1\nids=");
        final var ready = new ArrayList<String>();
        final var details = new StringBuilder();
        for (final var entry : snapshots.entrySet()) {
            final var extracted = examples(entry.getValue());
            for (var i = 0; i < extracted.size(); i++) {
                final var example = extracted.get(i);
                final var id = entry.getKey().substring(BASE.length()).replace('/', '-') + "example-" + (i + 1);
                final var file = "examples/" + id + (example.exact() ? ".adoc" : ".html");
                final var source = example.source();
                // Only the first extractable displayed block per selected leaf enters the Ruby snippet lane.
                // Other blocks are retained but are NOT asserted to be standalone complete examples.
                final var oracle = i == 0 && example.exact() && !source.contains("include::") && !source.contains("${");
                final var status = !example.exact() ? "BLOCKED_EMBEDDED_HTML" : oracle ? "RUBY_SNIPPET" : "EXTRACTED_UNTESTED_CONTEXT";
                write(root.resolve(file), source);
                examples.append(id).append('\t').append(entry.getKey()).append('\t').append(i + 1).append('\t')
                        .append(status).append('\t').append(file).append('\t').append(digest(source)).append('\n');
                if (oracle) {
                    ready.add(id);
                    details.append(id).append(".source=").append(file).append('\n')
                            .append(id).append(".sha256=").append(digest(source)).append('\n')
                            .append(id).append(".status=ready\n")
                            .append(id).append(".origin=").append(entry.getKey()).append('\n')
                            .append(id).append(".range=displayed AsciiDoc code block ").append(i + 1).append(" (one-based); HTML entities decoded\n");
                }
            }
        }
        write(root.resolve("examples.tsv"), examples.toString());
        manifest.append(String.join(",", ready)).append('\n').append(details);
        write(root.resolve("manifest.properties"), manifest.toString());
        write(root.resolve("capture.properties"), METADATA_HEADER + """
                schema=1
                source.url=%s
                source.status=VISITED
                acquisition.started=%s
                acquisition.finished=%s
                source.sha256=%s
                scope=One navigation snapshot; eight explicitly selected navigation leaves; not an exhaustive crawl or language coverage claim
                revision=live-latest-URL-content-addressed-snapshot-not-an-immutable-upstream-revision
                attribution=Dan Allen, Sarah White, and individual Asciidoctor contributors; displayed documentation content CC BY 4.0; see snapshot footers
                license.content=https://creativecommons.org/licenses/by/4.0/
                license.ui=MPL-2.0; included icons may have MIT terms; snapshots retained only as acquisition evidence
                transformation=HTML entity decoding only for markup-free displayed AsciiDoc code blocks; embedded HTML blocks retained as blocked evidence, never stripped or fabricated
                """.formatted(BASE, started, Instant.now(), digest(index)));
    }

    /** Discover the linked navigation items, marking items without nested list items as leaves. */
    public static List<Page> navigation(final String html) {
        final var start = html.indexOf("<aside class=\"nav\">");
        final var end = html.indexOf("</aside>", start);
        if (start < 0 || end < 0) {
            throw new IllegalArgumentException("Expected Antora navigation aside missing");
        }
        final var matcher = TOKENS.matcher(html.substring(start, end));
        final var stack = new ArrayDeque<NavigationItem>();
        final var items = new ArrayList<NavigationItem>();
        while (matcher.find()) {
            if (matcher.group().startsWith("<li")) {
                if (!stack.isEmpty()) {
                    stack.peek().children = true;
                }
                final var item = new NavigationItem();
                stack.push(item);
                items.add(item);
            } else if ("</li>".equals(matcher.group())) {
                if (stack.isEmpty()) {
                    throw new IllegalArgumentException("Unbalanced navigation list");
                }
                stack.pop();
            } else if (!stack.isEmpty()) {
                final var url = URI.create(BASE).resolve(decode(matcher.group(1))).normalize().toString();
                if (url.startsWith(BASE) && !url.contains("#") && !url.contains("?")) {
                    stack.peek().url = url;
                    stack.peek().title = decode(TAG.matcher(matcher.group(2)).replaceAll("")).strip();
                }
            }
        }
        if (!stack.isEmpty()) {
            throw new IllegalArgumentException("Unclosed navigation list");
        }
        final var pages = new LinkedHashMap<String, Page>();
        for (final var item : items) {
            if (item.url != null) {
                pages.putIfAbsent(item.url, new Page(item.url, item.title, !item.children));
            }
        }
        if (pages.isEmpty()) {
            throw new IllegalArgumentException("No navigation links found");
        }
        return List.copyOf(pages.values());
    }

    /** Displayed code is not necessarily a self-contained source document. Preserve that distinction. */
    public static List<Example> examples(final String html) {
        final var matcher = EXAMPLES.matcher(html);
        final var result = new ArrayList<Example>();
        while (matcher.find()) {
            final var body = matcher.group(1);
            final var exact = !TAG.matcher(body).find();
            result.add(new Example(exact ? decode(body) : body, exact));
        }
        return List.copyOf(result);
    }

    private static String decode(final String html) {
        return ENTITY.matcher(html).replaceAll(match -> {
            final var entity = match.group(1);
            final String decoded;
            if (entity.startsWith("#x")) {
                decoded = new String(Character.toChars(Integer.parseInt(entity.substring(2), 16)));
            } else if (entity.startsWith("#")) {
                decoded = new String(Character.toChars(Integer.parseInt(entity.substring(1))));
            } else {
                decoded = ENTITIES.get(entity);
                if (decoded == null) {
                    throw new IllegalArgumentException("Unsupported HTML entity: " + entity);
                }
            }
            return Matcher.quoteReplacement(decoded);
        });
    }

    private static String fetch(final String url) throws Exception {
        if (!url.startsWith(BASE)) {
            throw new IllegalArgumentException("Outside bounded documentation scope: " + url);
        }
        final var connection = (HttpURLConnection) URI.create(url).toURL().openConnection();
        connection.setConnectTimeout(30_000);
        connection.setReadTimeout(60_000);
        connection.setInstanceFollowRedirects(false);
        try {
            if (connection.getResponseCode() != 200) {
                throw new IllegalStateException("Public docs acquisition failed: " + url + ": " + connection.getResponseCode());
            }
            try (final var stream = connection.getInputStream()) {
                return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            }
        } finally {
            connection.disconnect();
        }
    }

    private static void write(final Path path, final String text) throws Exception {
        Files.writeString(path, text, StandardOpenOption.CREATE_NEW);
    }

    private static String digest(final String text) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static final class NavigationItem {
        private String url;
        private String title;
        private boolean children;
    }

    public record Page(String url, String title, boolean leaf) {
    }

    public record Example(String source, boolean exact) {
    }
}

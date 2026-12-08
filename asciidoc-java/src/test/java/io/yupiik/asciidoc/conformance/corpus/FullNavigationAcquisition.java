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
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Pattern;

/** Opt-in HTTP acquisition only. Never executes HTML, installs software, or invokes the candidate. */
public final class FullNavigationAcquisition {
    private static final String BASE = DocumentationNavigationAcquisition.BASE;
    private static final Pattern CODE = Pattern.compile("<pre\\b[^>]*>\\s*<code\\b[^>]*data-lang=\"(?:asciidoc|adoc)\"[^>]*>.*?</code>\\s*</pre>", Pattern.DOTALL);
    private static final Pattern PRE = Pattern.compile("<pre\\b[^>]*>.*?</pre>", Pattern.DOTALL);
    private static final Pattern LANGUAGE = Pattern.compile("<code\\b[^>]*data-lang=\"([^\"]+)\"");
    private static final Pattern EXTERNAL = Pattern.compile("(?m)^[ \\t]*(?:include::|image::?|video::|audio::|ifdef::|ifndef::|ifeval::|endif::)|(?:https?://|ftp://)|(?m)^:[^:]+:(?:.*)$");
    private static final Pattern ATTRIBUTE = Pattern.compile("(?<!\\\\)\\{[a-zA-Z][a-zA-Z0-9_-]*}");
    private static final Pattern MACRO = Pattern.compile("\\b[a-zA-Z][a-zA-Z0-9_-]*:{1,2}[^ \\n\\[]*\\[");
    private static final String NAV_HEADER = "url\ttitle\tnavigation-kind\tvisit-status\tsnapshot\tsha256\tdisplayed\tdisplayed-sha256\tblocks\tfetched-at\tdetail\n";
    private static final String EXAMPLE_HEADER = "id\tpage\tblock\tstatus\tsource\tsha256\treason\n";

    private FullNavigationAcquisition() {
        // no instances
    }

    public static void main(final String[] args) throws Exception {
        if (args.length == 3 && "--acquire".equals(args[0])) {
            acquire(Path.of(args[1]), Path.of(args[2]));
        } else if (args.length == 2 && "--prepare".equals(args[0])) {
            prepare(Path.of(args[1]));
        } else if (args.length == 3 && "--index-pre".equals(args[0])) {
            indexPre(Path.of(args[1]), Path.of(args[2]));
        } else {
            throw new IllegalArgumentException("Usage: java FullNavigationAcquisition.java --acquire NEW-resource-directory NEW-evidence-directory | --prepare resource-directory | --index-pre resource-directory evidence-directory");
        }
    }

    private static void acquire(final Path root, final Path evidence) throws Exception {
        Files.createDirectory(root);
        Files.createDirectories(evidence.getParent());
        Files.createDirectory(evidence);
        Files.createDirectory(evidence.resolve("snapshots"));
        Files.createDirectory(root.resolve("displayed"));
        Files.createDirectory(root.resolve("examples"));
        final var started = Instant.now();
        final var index = fetch(BASE);
        write(root.resolve("index.html"), index);
        write(evidence.resolve("snapshots/index.html"), index);
        final var pages = DocumentationNavigationAcquisition.navigation(index);
        final var navigation = new StringBuilder(NAV_HEADER);
        final var examples = new StringBuilder(EXAMPLE_HEADER);
        var failed = 0;
        for (var n = 0; n < pages.size(); n++) {
            final var page = pages.get(n);
            final var name = page.url().equals(BASE) ? "index" : page.url().substring(BASE.length()).replace('/', '-');
            final var snapshot = "snapshots/" + name + ".html";
            final var displayed = "displayed/" + name + ".html";
            final String html;
            try {
                html = page.url().equals(BASE) ? index : fetch(page.url());
            } catch (final Exception error) {
                failed++;
                navigation.append(page.url()).append('\t').append(clean(page.title())).append('\t').append(page.leaf() ? "LEAF" : "BRANCH")
                        .append("\tFETCH_FAILED\t-\t-\t-\t-\t0\t").append(Instant.now()).append('\t').append(clean(error.toString())).append('\n');
                continue;
            }
            if (!page.url().equals(BASE)) {
                write(evidence.resolve(snapshot), html);
            }
            final var fragments = displayed(html);
            final var fragment = String.join("\n", fragments);
            write(root.resolve(displayed), fragment);
            final var blocks = extract(fragment);
            for (var i = 0; i < blocks.size(); i++) {
                final var block = blocks.get(i);
                final var id = name + "example-" + (i + 1);
                final var file = "examples/" + id + (block.exact() ? ".adoc" : ".html");
                write(root.resolve(file), block.source());
                final var disposition = classify(block);
                examples.append(id).append('\t').append(page.url()).append('\t').append(i + 1).append('\t')
                        .append(disposition.status()).append('\t').append(file).append('\t').append(digest(block.source())).append('\t')
                        .append(disposition.reason()).append('\n');
            }
            navigation.append(page.url()).append('\t').append(clean(page.title())).append('\t').append(page.leaf() ? "LEAF" : "BRANCH")
                    .append("\tVISITED\t").append(snapshot).append('\t').append(digest(html)).append('\t').append(displayed).append('\t')
                    .append(digest(fragment)).append('\t').append(blocks.size()).append('\t').append(Instant.now()).append("\tHTTP_200\n");
            System.out.println((n + 1) + "/" + pages.size() + " " + page.url() + " blocks=" + blocks.size());
            Thread.sleep(100); // one request at a time; no browser or recursive crawl
        }
        write(root.resolve("navigation.tsv"), navigation.toString());
        write(root.resolve("examples.tsv"), examples.toString());
        write(root.resolve("capture.properties"), """
                schema=1
                source.url=%s
                source.sha256=%s
                acquisition.started=%s
                acquisition.finished=%s
                navigation.targets=%d
                navigation.leaves=%d
                fetch.failed=%d
                revision=live-latest-URL-content-addressed-snapshot-not-an-immutable-upstream-revision
                scope=All unique in-scope linked targets in the captured Antora navigation; no recursive article-link crawl
                evidence=Full HTTP response bodies live in a separate evidence directory; snapshot paths in navigation.tsv are relative to that directory
                attribution=Dan Allen, Sarah White, and individual Asciidoctor contributors; documentation CC BY 4.0; upstream attribution retained in index.html and full snapshots
                license.content=https://creativecommons.org/licenses/by/4.0/
                license.ui=MPL-2.0; included icons may have MIT terms; inert HTML evidence only
                transformation=Only displayed pre/code data-lang asciidoc or adoc; entity decoding for markup-free blocks; markup or unsupported entities retained verbatim as blocked HTML
                classification=Conservative mechanical exclusions plus explicit reviewed self-contained allowlist; unreviewed sources are not Ruby fixtures
                """.formatted(BASE, digest(index), started, Instant.now(), pages.size(), pages.stream().filter(DocumentationNavigationAcquisition.Page::leaf).count(), failed));
        System.out.println("Acquired targets=" + pages.size() + " failed=" + failed);
        indexPre(root, evidence);
    }

    private static void indexPre(final Path root, final Path evidence) throws Exception {
        Files.createDirectory(root.resolve("preformatted"));
        final var inventory = new StringBuilder("page\tpre-block\tlanguage\tstatus\tevidence\tsha256\n");
        for (final var page : rows(root.resolve("navigation.tsv"))) {
            if (!"VISITED".equals(page[3])) {
                continue;
            }
            final var html = Files.readString(evidence.resolve(page[4]));
            if (!digest(html).equals(page[5])) {
                throw new IllegalArgumentException("Snapshot changed: " + page[0]);
            }
            final var blocks = preformatted(html);
            final var file = page[4].replace("snapshots/", "preformatted/");
            write(root.resolve(file), String.join("\n", blocks));
            for (var i = 0; i < blocks.size(); i++) {
                final var block = blocks.get(i);
                final var language = LANGUAGE.matcher(block);
                final var name = language.find() ? language.group(1) : "UNLABELLED";
                inventory.append(page[0]).append('\t').append(i + 1).append('\t').append(name).append('\t')
                        .append(List.of("asciidoc", "adoc").contains(name) ? "ASCIIDOC_INVENTORIED" :
                                "UNLABELLED".equals(name) ? "CONTEXT_UNLABELLED_DISPLAY" : "OTHER_LANGUAGE_DISPLAY")
                        .append('\t').append(file).append('\t').append(digest(block)).append('\n');
            }
        }
        write(root.resolve("preformatted.tsv"), inventory.toString());
    }

    public static List<String> preformatted(final String html) {
        return PRE.matcher(html).results().map(result -> result.group()).toList();
    }

    /** Exact displayed HTML fragments, without page boilerplate. This evidence is inert text, never executed. */
    public static List<String> displayed(final String html) {
        return CODE.matcher(html).results().map(result -> result.group()).toList();
    }

    /** Reuse the bounded corpus decoder, preserving unsupported entities or embedded tags as blocked evidence. */
    public static List<DocumentationNavigationAcquisition.Example> extract(final String html) {
        final var result = new ArrayList<DocumentationNavigationAcquisition.Example>();
        for (final var fragment : displayed(html)) {
            final var codeEnd = fragment.indexOf('>', fragment.indexOf("<code")) + 1;
            final var normalized = fragment.substring(0, codeEnd).replace("data-lang=\"adoc\"", "data-lang=\"asciidoc\"") + fragment.substring(codeEnd);
            try {
                result.addAll(DocumentationNavigationAcquisition.examples(normalized));
            } catch (final IllegalArgumentException error) {
                final var start = fragment.indexOf('>', fragment.indexOf("<code")) + 1;
                result.add(new DocumentationNavigationAcquisition.Example(fragment.substring(start, fragment.lastIndexOf("</code>")), false));
            }
        }
        return List.copyOf(result);
    }

    public static Disposition classify(final DocumentationNavigationAcquisition.Example block) {
        if (!block.exact()) {
            return new Disposition("BLOCKED_DISPLAY_MARKUP", "Embedded HTML/callouts/highlighting or unsupported entity; no tag stripping or source reconstruction");
        }
        final var source = block.source();
        if (EXTERNAL.matcher(source).find()) {
            return new Disposition("CONTEXT_EXTERNAL_OR_ATTRIBUTES", "Includes/media/URLs/conditionals/attribute declarations require page context or external inputs; not a standalone oracle");
        }
        if (ATTRIBUTE.matcher(source).find()) {
            return new Disposition("CONTEXT_ATTRIBUTE_REFERENCE", "Unresolved document attribute or substitution token requires contextual review");
        }
        if (MACRO.matcher(source).find()) {
            return new Disposition("CONTEXT_MACRO_OR_REFERENCE", "Macro/reference target or extension requires contextual review");
        }
        return new Disposition("CONTEXT_REVIEW", "Displayed example has not been demonstrated self-contained; no automatic standalone claim");
    }

    private static void prepare(final Path root) throws Exception {
        if (Files.exists(root.resolve("manifest.properties"))) {
            throw new IllegalStateException("Refusing to overwrite an existing manifest; use a new acquisition/review directory");
        }
        final var reviewed = new LinkedHashMap<String, String>();
        for (final var row : rows(root.resolve("self-contained.tsv"))) {
            if (row.length != 2 || row[1].isBlank() || reviewed.put(row[0], row[1]) != null) {
                throw new IllegalArgumentException("Invalid or duplicate self-contained review");
            }
        }
        final var examples = new StringBuilder(EXAMPLE_HEADER);
        final var details = new StringBuilder();
        final var ids = new ArrayList<String>();
        for (final var row : rows(root.resolve("examples.tsv"))) {
            final var reason = reviewed.remove(row[0]);
            final var source = Files.readString(root.resolve(row[4]));
            if (!digest(source).equals(row[5])) {
                throw new IllegalArgumentException("Digest mismatch: " + row[0]);
            }
            final var disposition = classify(new DocumentationNavigationAcquisition.Example(source, row[4].endsWith(".adoc")));
            row[3] = disposition.status();
            row[6] = disposition.reason();
            if (reason != null) {
                if (!"CONTEXT_REVIEW".equals(disposition.status())) {
                    throw new IllegalArgumentException("Review cannot override mechanical dependency exclusions: " + row[0]);
                }
                row[3] = "RUBY_SELF_CONTAINED";
                row[6] = reason;
                ids.add(row[0]);
                details.append(row[0]).append(".source=").append(row[4]).append('\n')
                        .append(row[0]).append(".sha256=").append(row[5]).append('\n')
                        .append(row[0]).append(".status=ready\n")
                        .append(row[0]).append(".origin=").append(row[1]).append('\n')
                        .append(row[0]).append(".range=displayed AsciiDoc code block ").append(row[2]).append(" (one-based); HTML entities decoded\n");
            }
            examples.append(String.join("\t", row)).append('\n');
        }
        if (!reviewed.isEmpty()) {
            throw new IllegalArgumentException("Review references unknown examples: " + reviewed.keySet());
        }
        // Explicit prepare only updates this newly acquired corpus; never touches historical manifests.
        Files.writeString(root.resolve("examples.tsv"), examples.toString());
        write(root.resolve("manifest.properties"), "schema=1\nids=" + String.join(",", ids) + '\n' + details);
        System.out.println("Prepared " + ids.size() + " explicitly reviewed standalone Ruby fixtures");
    }

    public static List<String[]> rows(final Path file) throws Exception {
        return Files.readAllLines(file).stream().skip(1).map(line -> line.split("\t", -1)).toList();
    }

    public static String digest(final String text) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    }

    private static String fetch(final String url) throws Exception {
        final var uri = URI.create(url);
        if (!url.startsWith(BASE) || uri.getRawQuery() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException("Outside navigation scope: " + url);
        }
        Exception failure = null;
        for (var attempt = 0; attempt < 3; attempt++) {
            final var connection = (HttpURLConnection) uri.toURL().openConnection();
            connection.setConnectTimeout(30_000);
            connection.setReadTimeout(60_000);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("User-Agent", "Yupiik-AsciiDoc-conformance-evidence/1.0 (JDK; no scripts)");
            try {
                final var status = connection.getResponseCode();
                if (status != 200) {
                    throw new IllegalStateException("HTTP " + status + " at " + url);
                }
                try (final var stream = connection.getInputStream()) {
                    final var bytes = stream.readNBytes(4 * 1024 * 1024 + 1);
                    if (bytes.length > 4 * 1024 * 1024) {
                        throw new IllegalStateException("Page exceeds 4 MiB limit: " + url);
                    }
                    return new String(bytes, StandardCharsets.UTF_8);
                }
            } catch (final Exception error) {
                failure = error;
            } finally {
                connection.disconnect();
            }
            Thread.sleep(1000L * (attempt + 1));
        }
        throw failure;
    }

    private static void write(final Path path, final String text) throws Exception {
        Files.writeString(path, text, StandardOpenOption.CREATE_NEW);
    }

    private static String clean(final String text) {
        return text.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ');
    }

    public record Disposition(String status, String reason) {
    }
}

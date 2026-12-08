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

import org.w3c.dom.Element;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Explicit development acquisition, runnable with the JDK source launcher; never invoked by tests. */
public final class QuarkusConceptAcquisition {
    public static final String REVISION = "0ad1acdb779f301300fffc1f33394e77f46cafa0";
    private static final String RAW = "https://raw.githubusercontent.com/quarkusio/quarkus/" + REVISION + '/';
    private static final String DOCS = "docs/src/main/asciidoc/";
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
    private static final Pattern PROPERTY = Pattern.compile("\\$\\{([^}]+)}");
    private static final Pattern NUMERIC_VERSION = Pattern.compile("([0-9]+)\\.([0-9]+)\\..*");
    private static final List<String> POMS = List.of("bom/application/pom.xml", "independent-projects/parent/pom.xml",
            "pom.xml", "build-parent/pom.xml", "docs/pom.xml");
    public static final List<String> INPUTS = List.of(DOCS + "doc-concept.adoc", DOCS + "_attributes.adoc",
            DOCS + "_attributes-local.adoc", "bom/application/pom.xml", "independent-projects/parent/pom.xml",
            "pom.xml", "build-parent/pom.xml", "docs/pom.xml", "LICENSE");

    private QuarkusConceptAcquisition() {
        // no instances
    }

    public static void main(final String[] args) throws Exception {
        if (args.length != 2 || !"--acquire".equals(args[0])) {
            throw new IllegalArgumentException("Usage: java QuarkusConceptAcquisition.java --acquire NEW-resource-directory");
        }
        final var output = Path.of(args[1]);
        Files.createDirectory(output); // refuse existing acquisition, including partial captures
        final var inputs = new LinkedHashMap<String, String>();
        final var evidence = new StringBuilder(METADATA_HEADER + "schema=1\nrevision=" + REVISION + "\n");
        for (final var path : INPUTS) {
            final var connection = (HttpURLConnection) URI.create(RAW + path).toURL().openConnection();
            connection.setConnectTimeout(30_000);
            connection.setReadTimeout(60_000);
            connection.setInstanceFollowRedirects(false);
            try {
                if (connection.getResponseCode() != 200) {
                    throw new IllegalStateException("Acquisition failed: " + path + ": " + connection.getResponseCode());
                }
                final byte[] bytes;
                try (final var stream = connection.getInputStream()) {
                    bytes = stream.readAllBytes();
                }
                final var file = output.resolve("inputs").resolve(path.endsWith(".xml") || "LICENSE".equals(path) ? path + ".txt" : path);
                Files.createDirectories(file.getParent());
                Files.write(file, bytes, StandardOpenOption.CREATE_NEW);
                inputs.put(path, new String(bytes, StandardCharsets.UTF_8));
                evidence.append(path).append(".url=").append(RAW).append(path).append('\n')
                        .append(path).append(".sha256=").append(digest(bytes)).append('\n');
            } finally {
                connection.disconnect();
            }
        }
        final var assembled = assemble(inputs);
        Files.writeString(output.resolve("inputs.properties"), evidence, StandardOpenOption.CREATE_NEW);
        Files.writeString(output.resolve("filtered-attributes.adoc"), assembled.attributes(), StandardOpenOption.CREATE_NEW);
        Files.writeString(output.resolve("filter-values.tsv"), assembled.filters(), StandardOpenOption.CREATE_NEW);
        Files.writeString(output.resolve("quarkus-concept-complete.adoc"), assembled.source(), StandardOpenOption.CREATE_NEW);
        Files.writeString(output.resolve("LICENSE.txt"), inputs.get("LICENSE"), StandardOpenOption.CREATE_NEW);
        final var sourceDigest = digest(assembled.source().getBytes(StandardCharsets.UTF_8));
        Files.writeString(output.resolve("manifest.properties"), METADATA_HEADER + """
                schema=1
                ids=quarkus-concept-complete
                repository=https://github.com/quarkusio/quarkus
                revision=%s
                license=Apache-2.0
                attribution=Quarkus contributors; exact inputs under inputs/; static filter projection and include expansion documented in corpus-completion.adoc
                quarkus-concept-complete.source=quarkus-concept-complete.adoc
                quarkus-concept-complete.sha256=%s
                quarkus-concept-complete.upstream.sha256=%s
                quarkus-concept-complete.origin=docs/src/main/asciidoc/doc-concept.adoc
                quarkus-concept-complete.range=1-93; entire source with exact include closure expanded and explicitly pinned property projection
                quarkus-concept-complete.kind=complete-document
                quarkus-concept-complete.status=ready
                quarkus-concept-complete.generated=not-required
                quarkus-concept-complete.missing=none
                """.formatted(REVISION, sourceDigest, digest(inputs.get(DOCS + "doc-concept.adoc").getBytes(StandardCharsets.UTF_8))),
                StandardOpenOption.CREATE_NEW);
    }

    /** Deterministic, network-free static projection, not a Maven effective-model implementation. */
    public static Assembly assemble(final Map<String, String> inputs) throws Exception {
        final var values = new LinkedHashMap<String, String>();
        final var origins = new LinkedHashMap<String, String>();
        final var factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        for (final var path : POMS) {
            final Element project;
            try (final var stream = new ByteArrayInputStream(required(inputs, path).getBytes(StandardCharsets.UTF_8))) {
                project = factory.newDocumentBuilder().parse(stream).getDocumentElement();
            }
            for (var child = project.getFirstChild(); child != null; child = child.getNextSibling()) {
                if (child instanceof Element element && "properties".equals(element.getTagName())) {
                    for (var property = element.getFirstChild(); property != null; property = property.getNextSibling()) {
                        if (property instanceof Element entry) {
                            values.put(entry.getTagName(), entry.getTextContent().strip());
                            origins.put(entry.getTagName(), path + "#/project/properties/" + entry.getTagName());
                        }
                    }
                }
                if (child instanceof Element element && "version".equals(element.getTagName()) && "pom.xml".equals(path)) {
                    values.put("project.version", element.getTextContent().strip());
                    origins.put("project.version", path + "#/project/version");
                }
            }
        }
        // Only the five numeric major/minor projections declared by the pinned docs POM.
        final var derived = Map.of("hibernate-orm", "hibernate-orm.version", "hibernate-search", "hibernate-search.version",
                "hibernate-validator", "hibernate-validator.version", "jakarta-persistence", "jakarta.persistence-api.version",
                "jakarta-data", "jakarta.data-api.version");
        final var used = new TreeMap<String, String>();
        for (final var entry : new TreeMap<>(derived).entrySet()) {
            final var prefix = entry.getKey();
            final var key = entry.getValue();
            final var declaration = "<propertyPrefix>" + prefix + "</propertyPrefix>";
            if (!required(inputs, "docs/pom.xml").contains(declaration) ||
                    !required(inputs, "docs/pom.xml").contains("<versionString>${" + key + "}</versionString>")) {
                throw new IllegalStateException("Missing pinned parse-version declaration: " + prefix);
            }
            final var version = filter(required(values, key), values, origins, used, 0);
            final var matcher = NUMERIC_VERSION.matcher(version);
            if (!matcher.matches()) {
                throw new IllegalStateException("Unsupported pinned version: " + version);
            }
            used.put(key, version);
            values.put(prefix + ".majorVersion", matcher.group(1));
            values.put(prefix + ".minorVersion", matcher.group(2));
            origins.put(prefix + ".majorVersion", "docs/pom.xml#parse-version-" + prefix + "; numeric major of " + key);
            origins.put(prefix + ".minorVersion", "docs/pom.xml#parse-version-" + prefix + "; numeric minor of " + key);
        }
        final var attributes = filter(required(inputs, DOCS + "_attributes.adoc"), values, origins, used, 0);
        final var local = required(inputs, DOCS + "_attributes-local.adoc");
        final var closure = expand(attributes, "include::_attributes-local.adoc[]", local);
        final var source = expand(required(inputs, DOCS + "doc-concept.adoc"), "include::_attributes.adoc[]", closure);
        if (source.lines().anyMatch(line -> line.startsWith("include::")) || PROPERTY.matcher(source).find()) {
            throw new IllegalStateException("Unresolved include or property; refusing incomplete staged guide");
        }
        final var filters = new StringBuilder("property\tresolved-value\torigin\n");
        used.forEach((key, value) -> filters.append(key).append('\t').append(value).append('\t').append(origins.get(key)).append('\n'));
        return new Assembly(source, closure, filters.toString());
    }

    private static String filter(final String text, final Map<String, String> values, final Map<String, String> origins,
                                 final Map<String, String> used, final int depth) {
        if (depth > 20) {
            throw new IllegalStateException("Cyclic property projection");
        }
        return PROPERTY.matcher(text).replaceAll(match -> {
            final var key = match.group(1);
            final var raw = required(values, key);
            final var value = filter(raw, values, origins, used, depth + 1);
            used.put(key, value);
            return Matcher.quoteReplacement(value);
        });
    }

    private static String expand(final String text, final String directive, final String content) {
        if (text.lines().filter(directive::equals).count() != 1) {
            throw new IllegalStateException("Expected exactly one pinned include: " + directive);
        }
        // Replace the directive AND its newline: avoid a blank line ending the document header.
        return text.replace(directive + '\n', content.endsWith("\n") ? content : content + '\n');
    }

    private static String required(final Map<String, String> values, final String key) {
        final var value = values.get(key);
        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException("Missing pinned input/property: " + key);
        }
        return value;
    }

    private static String digest(final byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    public record Assembly(String source, String attributes, String filters) {
    }
}

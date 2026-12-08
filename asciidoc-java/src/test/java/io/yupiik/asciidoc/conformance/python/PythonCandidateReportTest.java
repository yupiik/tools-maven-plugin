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
package io.yupiik.asciidoc.conformance.python;

import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

/** Explicit report only: differences are evidence, not silently blessed Java expectations. */
class PythonCandidateReportTest {
    @TestFactory
    Stream<DynamicTest> explicitlyConfiguredCandidateReport() {
        if (!Boolean.getBoolean("asciidoc.python.report")) {
            return Stream.empty();
        }
        return Stream.of(dynamicTest("report Java snapshot against independent Python and Ruby captures (NOT a parity assertion)", () -> {
            final var output = explicitPath("asciidoc.python.report.output");
            final var metadata = explicitPath("asciidoc.python.java.metadata");
            assertFalse(Files.exists(output), "Report requires a NEW output directory");
            assertTrue(Files.isRegularFile(metadata), "Explicit snapshot/build metadata required");
            Files.createDirectories(output);
            Files.copy(metadata, output.resolve("java-snapshot.sha256"));
            final var manifest = new Properties();
            try (final var reader = new StringReader(resource("manifest.properties"))) {
                manifest.load(reader);
            }
            final var rows = new ArrayList<String>();
            rows.add("id\tclassification\tjava-profile\tstatus\tpython-html5-exact\tpython-xhtml11-exact\truby-html5-exact\tdetail");
            for (final var id : manifest.getProperty("ids").split(",")) {
                if (manifest.getProperty(id + ".status").equals("BLOCKED")) {
                    rows.add(id + '\t' + manifest.getProperty(id + ".classification") + "\tnone\tBLOCKED\tn/a\tn/a\tn/a\tnot executed");
                    continue;
                }
                for (final var profile : List.of("ASCIIDOCTOR-html5", "BROAD-html5")) {
                    final var warnings = new ArrayList<String>();
                    final var started = System.nanoTime();
                    try {
                        final var attrs = id.equals("external-attribute-lock") ? Map.of("product", "external") : Map.<String, String>of();
                        final var syntax = profile.startsWith("ASCIIDOCTOR") ? Parser.SyntaxProfile.ASCIIDOCTOR : Parser.SyntaxProfile.BROAD;
                        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(syntax).setGlobalAttributes(attrs).setWarning(warnings::add));
                        final var files = manifest.getProperty(id + ".files");
                        final var allowed = files.isEmpty() ? List.<String>of() : Arrays.asList(files.split(","));
                        final var document = parser.parse(resource("inputs/" + id + "/case.adoc"), new Parser.ParserContext((ref, encoding) -> {
                            if (id.equals("missing-include-policy") && ref.equals("absent.adoc")) {
                                return Optional.empty(); // Authored absence, not a harness-generated resolver exception.
                            }
                            if (!allowed.contains(ref)) {
                                throw new IllegalStateException("Unstaged resolver request: " + ref);
                            }
                            try {
                                return Optional.of(Arrays.asList(resource("inputs/" + id + '/' + ref).split("\n", -1)));
                            } catch (final IOException e) {
                                throw new IllegalStateException(e);
                            }
                        }));
                        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                                .setAttributes(Map.of("noheader", "true")));
                        renderer.visit(document);
                        final var html = renderer.result();
                        Files.writeString(output.resolve(id + "--" + profile + ".html"), html);
                        rows.add(id + '\t' + manifest.getProperty(id + ".classification") + '\t' + profile + "\tRENDERED\t" +
                                equal(html, resource("captures/" + id + "--python-html5-fragment/stdout.html")) + '\t' +
                                equal(html, resource("captures/" + id + "--python-xhtml11-fragment/stdout.html")) + '\t' +
                                equal(html, resource("captures/" + id + "--ruby-html5-fragment/stdout.html")) + "\tCRLF and outer whitespace only normalized; not DOM parity");
                    } catch (final RuntimeException e) {
                        final var trace = new StringWriter();
                        try (final var writer = new PrintWriter(trace)) {
                            e.printStackTrace(writer);
                        }
                        warnings.add(trace.toString());
                        rows.add(id + '\t' + manifest.getProperty(id + ".classification") + '\t' + profile + "\tFAILED\tn/a\tn/a\tn/a\t" + e.toString().replace('\t', ' ').replace('\n', ' '));
                    }
                    Files.writeString(output.resolve(id + "--" + profile + ".diagnostics.txt"), String.join("\n", warnings));
                    Files.writeString(output.resolve(id + "--" + profile + ".timing.txt"), "duration.nanos=" + (System.nanoTime() - started) + '\n');
                }
            }
            Files.write(output.resolve("report.tsv"), rows, StandardCharsets.UTF_8);
            Files.writeString(output.resolve("profile.txt"), "Java in-process snapshot; ASCIIDOCTOR-html5, BROAD-html5; one HTML serializer\n" +
                    "Parser external attributes are not assumed to be CLI locks; renderer noheader=true\n" +
                    "Resolver admits only manifest-staged plain-data resources, no host filesystem or network reads\n" +
                    "BLOCKED and BROAD features excluded from common-subset claims; no aggregate parity denominator\n" +
                    "Java runtime=" + System.getProperty("java.runtime.version") + '\n');
        }));
    }

    private static boolean equal(final String first, final String second) {
        return first.replace("\r\n", "\n").strip().equals(second.replace("\r\n", "\n").strip());
    }

    private static String resource(final String name) throws IOException {
        try (final var in = PythonCandidateReportTest.class.getResourceAsStream("/conformance/python/" + name)) {
            if (in == null) {
                throw new IOException("Missing fixture: " + name);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static Path explicitPath(final String property) {
        final var value = System.getProperty(property);
        assertTrue(value != null && !value.isBlank(), "Explicit path required: " + property);
        final var path = Path.of(value);
        assertTrue(path.isAbsolute(), "Absolute path required: " + property);
        return path.normalize();
    }
}

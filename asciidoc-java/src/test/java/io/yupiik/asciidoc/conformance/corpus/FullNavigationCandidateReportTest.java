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

import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static io.yupiik.asciidoc.conformance.corpus.FullNavigationAcquisition.digest;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Optional snippet comparison only: never generates or updates Ruby expected output. */
class FullNavigationCandidateReportTest {
    private static final String FOLDER = "corpus/asciidoc-full-navigation/";

    @Test
    void optionalCandidateReportOrStrictSnippetComparison() throws Exception {
        final var mode = System.getProperty("asciidoc.fullNavigation", "off");
        assumeTrue(!"off".equals(mode), "Candidate comparison is off by default; offline inventory tests are separate");
        assertTrue(List.of("report", "strict").contains(mode), "asciidoc.fullNavigation must be off, report or strict");
        final var destination = System.getProperty("asciidoc.fullNavigation.output");
        assertNotNull(destination, "An explicit new output directory is required; no shared target writes");
        final var label = System.getProperty("asciidoc.fullNavigation.candidateLabel");
        assertNotNull(label, "Label the candidate compilation/revision honestly");
        final var output = Path.of(destination).toAbsolutePath();
        Files.createDirectory(output); // refuse to overwrite previous reports
        final var report = new ArrayList<String>();
        report.add("id\tstatus\tdetail");
        var matches = 0;
        var differences = 0;
        var unsupported = 0;
        for (final var row : resource("examples.tsv").lines().skip(1).map(line -> line.split("\t", -1)).toList()) {
            if (!"RUBY_SELF_CONTAINED".equals(row[3])) {
                report.add(row[0] + '\t' + row[3] + '\t' + row[6]);
                continue;
            }
            final var source = resource(row[4]);
            assertEquals(row[5], digest(source));
            final var expected = resource("golden/" + row[0] + ".html");
            Files.writeString(output.resolve(row[0] + ".expected.html"), expected);
            try {
                final var document = new Parser().parse(source, new Parser.ParserContext((ref, encoding) -> {
                    throw new IllegalStateException("Unstaged input requested by snippet " + row[0] + ": " + ref);
                }));
                final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                        .setAttributes(Map.of("noheader", "true")));
                renderer.visit(document);
                final var actual = renderer.result();
                Files.writeString(output.resolve(row[0] + ".actual.html"), actual);
                final var match = expected.replace("\r\n", "\n").strip().equals(actual.replace("\r\n", "\n").strip());
                if (match) {
                    matches++;
                } else {
                    differences++;
                }
                report.add(row[0] + (match ? "\tMATCH\t" : "\tDIFFERENT\t") +
                        "Ruby 2.0.26 secure fragment; normalize CRLF and outer whitespace only; not a full-page assertion");
            } catch (final RuntimeException | StackOverflowError error) {
                unsupported++;
                report.add(row[0] + "\tUNSUPPORTED\t" + error.toString().replace('\t', ' ').replace('\n', ' ').replace('\r', ' '));
            }
        }
        Files.write(output.resolve("report.tsv"), report);
        Files.writeString(output.resolve("navigation.tsv"), resource("navigation.tsv"));
        Files.writeString(output.resolve("examples.tsv"), resource("examples.tsv"));
        Files.writeString(output.resolve("summary.txt"), """
                Candidate label: %s
                Runtime: %s
                Reported at: %s
                Snippet comparison: MATCH=%d DIFFERENT=%d UNSUPPORTED=%d
                CRLF and outer whitespace only normalized. Contextual/blocked examples were not run.
                Report-only success does not imply parity, language completeness, browser appearance, or website success.
                """.formatted(label, Runtime.version(), Instant.now(), matches, differences, unsupported));
        System.out.println("Full navigation snippet report: " + output + "; MATCH=" + matches +
                " DIFFERENT=" + differences + " UNSUPPORTED=" + unsupported + "; NOT a website-success assertion");
        if ("strict".equals(mode)) {
            assertEquals(0, differences + unsupported, "Selected standalone snippets differ; inspect " + output.resolve("report.tsv"));
        }
    }

    private static String resource(final String name) throws Exception {
        try (final var stream = FullNavigationCandidateReportTest.class.getResourceAsStream('/' + FOLDER + name)) {
            assertNotNull(stream, name);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}

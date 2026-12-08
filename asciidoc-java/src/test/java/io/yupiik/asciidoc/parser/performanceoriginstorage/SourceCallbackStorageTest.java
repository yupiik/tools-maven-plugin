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
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class SourceCallbackStorageTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void callbacksAndPublicDispatchSurviveForwardJoinsIncludesConditionalsAndTables(final Parser.SyntaxProfile profile) {
        final var root = Path.of("virtual/root.adoc");
        final var part = Path.of("virtual/part.adoc");
        final var input = new ArrayList<>(List.of(("""
                = Title
                :on:
                :joined: first \\
                 second

                ifdef::off[]
                include::never.adoc[]
                endif::[]
                ifdef::on[* conditional {joined}]
                ** nested

                include::part.adoc[]

                [cols="a,a"]
                |===
                |plain
                |second
                |===

                [source,java,subs=attributes]
                ----
                {joined}
                ----
                """).split("\n")));
        final var original = List.copyOf(input);
        List<String> expectedTrace = null;
        for (final boolean declining : List.of(false, true)) {
            List<String> expected = null;
            final int[] declines = {0};
            final var configuration = new Parser.Configuration().setSyntaxProfile(profile);
            if (declining) {
                for (final var precedence : Precedence.values()) {
                    configuration.registerBlockParser("block" + precedence, precedence, () -> value -> {
                        declines[0]++;
                        return ParseAttempt.decline();
                    });
                    for (final var stage : InlineStage.values()) {
                        configuration.registerInlineParser(stage + ":" + precedence, stage, precedence, () -> value -> {
                            declines[0]++;
                            return ParseAttempt.decline();
                        });
                    }
                }
            }
            final var parser = new DispatchParser(configuration);
            for (int repetition = 0; repetition < 2; repetition++) {
                final var resolutions = new ArrayList<String>();
                final var included = new ArrayList<>(List.of("included {joined}", "", "* child"));
                final RelativeContentResolver resolver = (parent, reference, charset) -> {
                    resolutions.add(parent + ":" + reference);
                    return Optional.of(new RelativeContentResolver.Resolved(part, included));
                };
                final var ids = new IdentityHashMap<Element, Integer>();
                final var counts = new IdentityHashMap<Element, Integer>();
                final var spans = new ArrayList<SourceSpan>();
                final var trace = new ArrayList<String>();
                final var document = parser.parse(root, input, new Parser.ParserContext(resolver, (element, span) -> {
                    final int id = ids.computeIfAbsent(element, key -> ids.size());
                    counts.merge(element, 1, Integer::sum);
                    trace.add(id + ":" + element.type() + ":" + span);
                    spans.add(span);
                }));
                assertEquals(List.of(root + ":part.adoc"), resolutions);
                assertEquals(original, input);
                assertEquals(List.of("included {joined}", "", "* child"), included);
                assertEquals(repetition + 1, parser.headers);
                assertEquals(repetition + 1, parser.bodies);
                for (final var element : document.body().children()) {
                    assertTrue(ids.containsKey(element), "callback must use retained AST identity");
                }
                assertTrue(counts.values().stream().anyMatch(count -> count == 2), "plain table cell is reported twice by identity");
                assertTrue(counts.values().stream().allMatch(count -> count <= 2));
                assertTrue(spans.stream().anyMatch(span -> part.equals(span.file()) && span.startLine() == 1 && span.source().equals("included {joined}")));
                assertTrue(spans.stream().anyMatch(span -> span.source().contains("ifdef::on[* conditional {joined}]")));
                final var html = html(document);
                final var markdown = markdown(document);
                assertTrue(html.contains("first second"), html);
                assertTrue(markdown.contains("first second"), markdown);
                assertFalse(html.contains("never.adoc"));
                if (expectedTrace == null) {
                    expectedTrace = List.copyOf(trace);
                } else {
                    assertEquals(expectedTrace, trace);
                }
                // The frozen parent has a declining-registry Markdown nested-list difference.
                // Preserve repeated output within each mode; whole-workload checks compare each mode to its parent.
                final var actual = new ArrayList<>(trace);
                actual.add(html);
                actual.add(markdown);
                actual.addAll(resolutions);
                if (expected == null) {
                    expected = List.copyOf(actual);
                } else {
                    assertEquals(expected, actual);
                }
            }
            assertEquals(declining, declines[0] > 0);
        }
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

    private static final class DispatchParser extends Parser {
        private int headers;
        private int bodies;

        private DispatchParser(final Configuration configuration) {
            super(configuration);
        }

        @Override
        public Header parseHeader(final Path path, final Reader reader, final ParserContext context) {
            headers++;
            return super.parseHeader(path, reader, context);
        }

        @Override
        public Body parseBody(final Reader reader, final ContentResolver resolver, final Map<String, String> attributes) {
            bodies++;
            return super.parseBody(reader, resolver, attributes);
        }
    }
}

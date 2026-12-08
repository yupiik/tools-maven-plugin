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
package io.yupiik.asciidoc.parser.readerstorage;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class ReaderStorageOutputTest {
    @Test
    void parserHooksCallbacksAndBothRenderersRemainStable() throws IOException {
        final var transcript = new StringBuilder();
        for (final boolean subclass : List.of(false, true)) {
            for (final boolean tracking : List.of(false, true)) {
                final var calls = new ArrayList<String>();
                final var parser = subclass ? new HookParser(calls) : new Parser();
                final var input = new ArrayList<>(List.of(("""
                        = Reader ownership
                        :on:
                        :value: LOCAL

                        * first {value}
                        ifdef::on[* conditional {value}]
                        ** nested child

                        include::part.adoc[]

                        [cols="a,a"]
                        |===
                        |* cell {value}
                        |second cell
                        |===

                        [source,java,subs=attributes]
                        ----
                        {value} <raw>
                        ----
                        """).split("\n")));
                final var original = List.copyOf(input);
                final var included = new ArrayList<>(List.of("included {value}", "", "* included item"));
                final RelativeContentResolver resolver = (parent, ref, charset) -> {
                    calls.add("resolve " + parent + " -> " + ref);
                    return Optional.of(new RelativeContentResolver.Resolved(Path.of("virtual/part.adoc"), included));
                };
                final var document = parser.parse(Path.of("virtual/root.adoc"), input, new Parser.ParserContext(resolver,
                        tracking ? (element, span) -> calls.add("source " + element.getClass().getSimpleName() + " " + span) : null));
                assertEquals(original, input);
                assertEquals(List.of("included {value}", "", "* included item"), included);
                assertEquals(1, calls.stream().filter(call -> call.startsWith("resolve ")).count());
                if (subclass) {
                    assertEquals(1, calls.stream().filter(call -> call.equals("parseBody")).count());
                }
                assertEquals(tracking, calls.stream().anyMatch(call -> call.startsWith("source ")));
                final var html = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                        .setAttributes(Map.of("noheader", "true", "nofooter", "true")));
                html.visit(document);
                final var markdown = new GithubFlavoredMarkdownRenderer();
                markdown.visit(document);
                assertTrue(html.result().contains("LOCAL"));
                assertTrue(markdown.result().contains("LOCAL"));
                transcript.append("subclass=").append(subclass).append(" tracking=").append(tracking).append('\n')
                        .append(String.join("\n", calls)).append("\nHTML\n").append(html.result())
                        .append("\nMARKDOWN\n").append(markdown.result()).append('\n');
            }
        }
        final var output = System.getProperty("reader.storage.transcript");
        if (output != null) {
            Files.writeString(Path.of(output), transcript);
        }
    }

    private static final class HookParser extends Parser {
        private final List<String> calls;

        private HookParser(final List<String> calls) {
            this.calls = calls;
        }

        @Override
        public Body parseBody(final Reader reader, final ContentResolver resolver, final Map<String, String> attributes) {
            calls.add("parseBody");
            return super.parseBody(reader, resolver, attributes);
        }
    }
}

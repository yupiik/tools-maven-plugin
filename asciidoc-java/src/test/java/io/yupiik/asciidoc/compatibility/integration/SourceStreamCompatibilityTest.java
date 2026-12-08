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
package io.yupiik.asciidoc.compatibility.integration;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceStreamCompatibilityTest {
    @Test
    void includedAssignmentControlsTheNextIncludeTargetExactlyOnce() {
        final var references = new ArrayList<String>();
        final var document = new Parser().parse("""
                = Source stream

                include::settings.adoc[]
                include::{part}.adoc[]
                """, new Parser.ParserContext((reference, charset) -> {
            references.add(reference);
            return switch (reference) {
                case "settings.adoc" -> Optional.of(List.of(":part: selected"));
                case "selected.adoc" -> Optional.of(List.of("Selected content."));
                default -> throw new IllegalArgumentException("Unexpected include: " + reference);
            };
        }));
        assertEquals(List.of("settings.adoc", "selected.adoc"), references);
        assertTrue(render(document).contains("Selected content."));
    }

    @Test
    void excludedIncludeHasNoResolutionSideEffects() {
        final var calls = new AtomicInteger();
        final var document = new Parser().parse("""
                = Source stream

                ifdef::absent[]
                include::unreachable.adoc[]
                endif::[]
                Retained content.
                """, new Parser.ParserContext((reference, charset) -> {
            calls.incrementAndGet();
            throw new IllegalStateException("Excluded source must never be resolved");
        }));
        assertEquals(0, calls.get());
        assertTrue(render(document).contains("Retained content."));
    }

    @Test
    void repeatedIncludeOccurrencesResolveOnceEachNotOncePerUniquePath() {
        final var calls = new AtomicInteger();
        final var document = new Parser().parse("""
                = Source stream

                include::part.adoc[]

                include::part.adoc[]
                """, new Parser.ParserContext((reference, charset) ->
                Optional.of(List.of("Occurrence " + calls.incrementAndGet() + "."))));
        assertEquals(2, calls.get());
        final var html = render(document);
        assertTrue(html.contains("Occurrence 1."), html);
        assertTrue(html.contains("Occurrence 2."), html);
    }

    @Test
    void directivesInCommentBlocksNeverResolveOrCommitAttributes() {
        final var calls = new AtomicInteger();
        final var document = new Parser().parse("""
                = Source stream

                ////
                include::hidden.adoc[]
                :feature: hidden
                ////
                ifdef::feature[]
                HIDDEN_CONTENT
                endif::[]
                Visible content.
                """, new Parser.ParserContext((reference, charset) -> {
            calls.incrementAndGet();
            return Optional.of(List.of("HIDDEN_INCLUDE"));
        }));
        assertEquals(0, calls.get());
        final var html = render(document);
        assertTrue(html.contains("Visible content."), html);
        assertFalse(html.contains("HIDDEN_"), html);
    }

    private String render(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    @Test
    void includedAndEnclosingItemsBelongToOneList() {
        final var calls = new AtomicInteger();
        final var document = new Parser().parse("""
                = Source stream

                include::first.adoc[]
                * Second
                """, new Parser.ParserContext((reference, charset) -> {
            calls.incrementAndGet();
            return Optional.of(List.of("* First"));
        }));
        assertEquals(1, calls.get(), "A lookahead must not resolve an include a second time");
        assertEquals(1, document.body().children().size());
        assertEquals(2, assertInstanceOf(UnOrderedList.class, document.body().children().get(0)).children().size());
    }

    @Test
    void fenceOpenedByIncludeCanBeClosedInEnclosingSource() {
        final var document = new Parser().parse("""
                = Source stream

                include::opening.adoc[]
                int second = 2;
                ----
                """, new Parser.ParserContext((reference, charset) -> Optional.of(List.of("----", "int first = 1;"))));
        assertEquals(1, document.body().children().size());
        final var code = assertInstanceOf(Code.class, document.body().children().get(0));
        assertEquals("int first = 1;\nint second = 2;\n", code.value());
    }

    @Test
    void includedAssignmentCommitsBeforeFollowingConditional() {
        final var calls = new AtomicInteger();
        final var document = new Parser().parse("""
                = Source stream

                include::attributes.adoc[]
                ifdef::feature[]
                Visible after include.
                endif::[]
                """, new Parser.ParserContext((reference, charset) -> {
            calls.incrementAndGet();
            return Optional.of(List.of(":feature: enabled"));
        }));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        assertEquals(1, calls.get());
        assertTrue(renderer.result().contains("Visible after include."), renderer.result());
    }

    @Test
    void apparentAssignmentsInsideVerbatimBlocksDoNotCommit() {
        final var document = new Parser().parse("""
                = Source stream

                ----
                :feature: not-an-assignment
                ----

                ifdef::feature[]
                SHOULD_NOT_APPEAR
                endif::[]
                """, new Parser.ParserContext(null));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        assertTrue(renderer.result().contains(":feature: not-an-assignment"), renderer.result());
        assertFalse(renderer.result().contains("SHOULD_NOT_APPEAR"), renderer.result());
    }
}

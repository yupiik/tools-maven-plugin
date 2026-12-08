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
package io.yupiik.asciidoc.parser.preprocessor;

import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConditionalSourceTest {
    private final TextScanner scanner = new TextScanner();
    private final ArrayList<String> warnings = new ArrayList<>();
    private final ConditionalParser conditionals = new ConditionalParser(scanner,
            new ParserSibling(Map.of(), scanner), Map.of(), warnings::add);

    @Test
    void longerCommentFenceProtectsDirectivesUntilItsExactClosingFence() {
        final var input = List.of("/////", "////", "ifeval::[broken expression]", "/////", "ifndef::missing[visible]");
        final var reader = new Reader(input);
        conditionals.evaluate(reader, input.size(), Map.of());
        assertEquals(List.of("/////", "////", "ifeval::[broken expression]", "/////", "visible"), reader.getNextLines());
        assertEquals("visible", reader.skipComments());
        assertTrue(warnings.isEmpty());
    }

    @Test
    void slashPrefixedParagraphDoesNotSuppressItsFollowingDirective() {
        final var input = List.of("//// trailing", "ifndef::missing[visible]");
        final var reader = new Reader(input);
        conditionals.evaluate(reader, input.size(), Map.of());
        assertEquals(List.of("//// trailing", "visible"), reader.getNextLines());
        assertTrue(warnings.isEmpty());
    }

    @Test
    void inlineConsumerReadsEachBranchOnceThroughTheSharedConditionalContract() {
        final var reader = new Reader(List.of("first", "else::[]", "second", "endif::a[]", "tail"));
        final var conditional = conditionals.read(new Macro("ifdef", "a", Map.of(), false), "", reader, Map.of());
        assertEquals(List.of("first"), conditional.content());
        assertEquals(1, conditional.elseBranches().size());
        assertEquals(List.of("second"), conditional.elseBranches().get(0).content());
        assertTrue(conditional.condition().test(name -> "a".equals(name) ? "" : null));
        assertEquals("tail", reader.nextLine());
        assertEquals(6, reader.getLineNumber());
        assertTrue(warnings.isEmpty());
    }

    @Test
    void explicitVerbatimContextEvaluatesDirectivesButNotApparentAttributeEntries() {
        final var input = List.of(":enabled: yes", "// code", "////", "ifdef::enabled[wrong]", "////",
                "ifndef::enabled[right]", "after");
        final var known = new HashMap<String, String>();
        final var raw = new Reader(input);
        conditionals.evaluate(raw, input.size(), known, ConditionalParser.ReadContext.VERBATIM);
        assertEquals(List.of(":enabled: yes", "// code", "////", "////", "right", "after"), raw.getNextLines());
        assertTrue(known.isEmpty());
        assertEquals(0, raw.getLineOffset());
        assertTrue(warnings.isEmpty());
    }

    @Test
    void commentContextPreservesAllTextAndDoesNotRunConditionsOrWarnings() {
        final var input = List.of("ifeval::[broken expression]", ":a: b", "ifdef::never[]");
        final var reader = new Reader(input);
        conditionals.evaluate(reader, Integer.MAX_VALUE, Map.of(), ConditionalParser.ReadContext.COMMENT);
        assertEquals(input, reader.getNextLines());
        assertEquals(0, reader.getLineOffset());
        assertTrue(warnings.isEmpty());
    }

    @Test
    void boundedPassStopsAfterItsConditionalAndPreservesOriginsAcrossLaterPasses() {
        final var input = List.of("ifdef::yes[]", "first", "endif::[]", "middle", "ifdef::no[]", "hidden", "endif::[]", "last");
        final var events = new ArrayList<String>();
        final var reader = new Reader(input, null, (element, span) -> events.add(span.source()));
        conditionals.evaluate(reader, 1, Map.of("yes", ""));
        assertEquals(List.of("first", "middle", "ifdef::no[]", "hidden", "endif::[]", "last"), reader.getNextLines());
        assertEquals("first", reader.nextLine());
        assertEquals(3, reader.getLineNumber());
        assertEquals("middle", reader.nextLine());
        assertEquals(5, reader.getLineNumber());
        conditionals.evaluate(reader, 1, Map.of("yes", ""));
        assertEquals(List.of("last"), reader.getNextLines());
        assertEquals("last", reader.nextLine());
        assertEquals(9, reader.getLineNumber());
        reader.rewind();
        assertEquals("last", reader.nextLine());
        assertEquals(input, reader.getOriginalLines());
        assertTrue(events.isEmpty());
        assertTrue(warnings.isEmpty());
    }

    @Test
    void normalContextUsesPreviewAttributesWithoutMutatingOrLeakingBetweenReaders() {
        final var known = new HashMap<>(Map.of("base", "old"));
        final var input = List.of(":base: new", "ifdef::base[{base}]", "ifeval::[\"{base}\" == \"new\"]", "kept", "endif::[]");
        final var reader = new Reader(input);
        conditionals.evaluate(reader, input.size(), known);
        assertEquals(List.of(":base: new", "{base}", "kept"), reader.getNextLines());
        assertEquals(Map.of("base", "old"), known);
        final var independent = new Reader(List.of("ifdef::base[hidden]", "tail"));
        conditionals.evaluate(independent, 2, Map.of());
        assertEquals(List.of("tail"), independent.getNextLines());
    }
}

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

import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.engine.SourceStream;
import io.yupiik.asciidoc.parser.internal.IncludeConfiguration;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.preprocessor.ConditionalParser;
import io.yupiik.asciidoc.parser.preprocessor.IncludeParser;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

class SourceOriginStorageTest {
    private static final Path ROOT = Path.of("virtual/root.adoc");
    private static final Path PART = Path.of("virtual/part.adoc");
    private static final Path NESTED = Path.of("virtual/nested.adoc");

    @Test
    void longIdentityRetainsEveryPhysicalLineAndOwnsImmutableLexicalInput() {
        final var input = new ArrayList<>(IntStream.rangeClosed(1, 1200).mapToObj(i -> "line " + i).toList());
        final var source = expand(new Reader(input, ROOT, (element, span) -> { }), null, null);
        input.clear();
        for (int i = 0; i < 1200; i++) {
            assertEquals("line " + (i + 1), source.sourceLine(i));
            assertEquals(ROOT, source.document(i));
            assertEquals(new IncludeState(0, true), source.includes(i));
            assertEquals(new SourceSpan(ROOT, i + 1, i + 1, "line " + (i + 1)), source.originAtOffset(i));
            assertEquals("line " + (i + 1), source.nextLine());
        }
        assertNull(source.nextLine());
        assertEquals(1201, source.getLineNumber());
        source.getOriginalLines().set(600, "caller mutation");
        assertEquals("line 601", source.sourceLine(600));
        assertEquals(new SourceSpan(ROOT, 601, 601, "caller mutation"), source.originAtOffset(600));
        source.resetOffset();
        source.nextLine();
        source.setPreviousValue("parser rewrite");
        assertEquals("line 1", source.sourceLine(0));
        assertEquals("line 1", source.getOriginalLines().get(0));
    }

    @Test
    void filteredAndInlineConditionalsKeepRawDirectivesAndVirtualPositions() {
        final var source = expand(new Reader(List.of("first", "ifdef::off[]", "discarded", "endif::[]",
                "ifdef::on[inline]", "last", ""), ROOT, (element, span) -> { }), null, null);
        assertEquals(List.of("first", "inline", "last", ""), source.getNextLines());
        assertEquals(7, source.getOriginalLines().size());
        assertEquals("inline", source.sourceLine(1));
        assertEquals(new SourceSpan(ROOT, 5, 5, "ifdef::on[inline]"), source.originAtOffset(1));
        assertEquals(new SourceSpan(ROOT, 6, 6, "last"), source.originAtOffset(2));
        assertEquals(new SourceSpan(ROOT, 1, 6, "first\nifdef::off[]\ndiscarded\nendif::[]\nifdef::on[inline]\nlast"), source.span(1, 7));
        assertEquals("first", source.nextLine());
        assertEquals("inline", source.nextLine());
        assertEquals(6, source.getLineNumber());
        final var child = source.project(List.of("body", "last"), List.of(1, 2), true);
        assertEquals("body", child.sourceLine(0));
        assertEquals(new SourceSpan(ROOT, 1, 1, "ifdef::on[inline]"), child.originAtOffset(0));
        final var nested = child.project(List.of("nested"), List.of(0), false);
        assertEquals("nested", nested.sourceLine(0));
        assertEquals("ifdef::on[inline]", nested.getOriginalLines().get(0));
    }

    @Test
    void nestedIncludesKeepGroupsDepthsAndReturningRootCoordinates() {
        final var calls = new ArrayList<String>();
        final RelativeContentResolver resolver = (parent, ref, charset) -> {
            calls.add(parent + " -> " + ref);
            return Optional.of(new RelativeContentResolver.Resolved(ref.equals("part.adoc") ? PART : NESTED,
                    ref.equals("part.adoc") ? List.of("part first", "include::nested.adoc[]", "part last") : List.of("nested")));
        };
        final var source = expand(new Reader(List.of("root first", "include::part.adoc[]", "root last", "include::part.adoc[]"),
                ROOT, (element, span) -> { }), resolver, null);
        assertEquals(List.of(ROOT + " -> part.adoc", PART + " -> nested.adoc", ROOT + " -> part.adoc", PART + " -> nested.adoc"), calls);
        assertEquals(List.of("root first", "part first", "nested", "part last", "root last", "part first", "nested", "part last"), source.getNextLines());
        final var files = List.of(ROOT, PART, NESTED, PART, ROOT, PART, NESTED, PART);
        final int[] numbers = {1, 1, 1, 3, 3, 1, 1, 3};
        final int[] depths = {0, 1, 2, 1, 0, 1, 2, 1};
        for (int i = 0; i < files.size(); i++) {
            assertEquals(files.get(i), source.document(i));
            assertEquals(numbers[i], source.originAtOffset(i).startLine());
            assertEquals(new IncludeState(depths[i], true), source.includes(i));
        }
        assertEquals(1, source.group(1, 4));
        assertEquals(2, source.group(5, 8));
        assertEquals(0, source.group(0, 8));
        assertTrue(source.continuesIncludedFragment(2));
        assertTrue(source.continuesIncludedFragment(3));
        assertFalse(source.continuesIncludedFragment(4));
        assertTrue(source.endsIncludedFragment(4));
        assertTrue(source.endsIncludedFragment(8));
        assertFalse(source.endsIncludedFragment(3));
        assertEquals(new SourceSpan(PART, 1, 1, "part first"), source.span(2, 4));
        final var mixed = source.project(List.of("part", "nested", "last", "root"), List.of(1, 2, 3, 4), true);
        assertEquals(new SourceSpan(PART, 3, 3, "last"), mixed.originAtOffset(2));
        assertEquals(new SourceSpan(ROOT, 3, 3, "root"), mixed.originAtOffset(3));
        assertEquals(0, mixed.group(0, 3));
        final var ordinary = source.project(List.of("part", "last"), List.of(1, 3), false);
        assertEquals(new SourceSpan(PART, 1, 2, "part\nlast"), ordinary.span(1, 2));
        assertEquals(new IncludeState(1, true), ordinary.includes(1));
    }

    @Test
    void filteredReaderPreservesItsPublicNextNumberSemantics() {
        final var reader = new Reader(List.of("one", "drop", "three", "four", "drop", "six"), ROOT, (element, span) -> { });
        final var next = reader.getNextLines();
        next.set(1, "three");
        next.set(2, "four");
        next.set(3, "six");
        reader.keepNextLines(4, 6, List.of(new Reader.LineRange(0, 0), new Reader.LineRange(1, 2), new Reader.LineRange(3, 5)));
        final var source = expand(reader, null, null);
        // Expansion consumes the public pre-read number, including its legacy gap behavior.
        assertEquals(new SourceSpan(ROOT, 2, 4, "three\nfour"), source.span(2, 3));
        assertEquals(new SourceSpan(ROOT, 5, 5, "six"), source.originAtOffset(3));
    }

    @Test
    void headerPrefixIsAnImmutableProvenanceSnapshot() {
        final var prefixes = new ArrayList<SourceStream.SourceReader>();
        final var source = expand(new Reader(List.of("= Title", ":on:", "", "body", "tail"), ROOT, (element, span) -> { }), null, prefix -> {
            prefixes.add((SourceStream.SourceReader) prefix);
            prefix.nextLine();
            prefix.nextLine();
            prefix.nextLine();
            return Map.of("on", "");
        });
        assertEquals(1, prefixes.size());
        final var prefix = prefixes.get(0);
        assertEquals(3, prefix.getOriginalLines().size());
        assertNull(prefix.span(4, 4));
        assertEquals(new SourceSpan(ROOT, 1, 2, "= Title\n:on:"), prefix.span(1, 100));
        assertEquals("body", source.nextLine());
        assertEquals(new SourceSpan(ROOT, 5, 5, "tail"), source.originAtOffset(4));
    }

    @Test
    void projectionHandlesReorderedDuplicateAndSyntheticOffsetsAndCallerMutation() {
        final var source = expand(new Reader(List.of("a", "b", "c"), ROOT, (element, span) -> { }), null, null);
        final var lines = new ArrayList<>(List.of("third", "first", "third again", "synthetic"));
        final var offsets = new ArrayList<>(List.of(2, 0, 2, -1));
        final var child = source.project(lines, offsets, false);
        lines.clear();
        offsets.clear();
        assertEquals(List.of("third", "first", "third again", "synthetic"), child.getNextLines());
        child.getOriginalLines().set(0, "visible mutation");
        assertEquals("third", child.sourceLine(0));
        assertEquals(new SourceSpan(ROOT, 1, 1, "visible mutation"), child.originAtOffset(0));
        assertEquals(new IncludeState(0, false), child.includes(3));
        assertEquals(new IncludeState(0, true), child.includes(2));
        assertNull(source.project(List.of(), List.of(), false).span(1, 1));
        assertEquals(ROOT, source.document(-1));
        assertEquals(new IncludeState(0, false), source.includes(100));
    }

    @Test
    void missingListenerStillRetainsLexicalInputWithoutPublicOriginalLines() {
        final var source = expand(new Reader(List.of("ifdef::on[body]", "tail")), null, null);
        assertNull(source.getOriginalLines());
        assertEquals("body", source.sourceLine(0));
        assertEquals("tail", source.sourceLine(1));
        assertEquals("body", source.nextLine());
        source.setPreviousValue("changed");
        assertEquals("body", source.sourceLine(0));
    }

    @Test
    void fragmentedVirtualRangesTranslateBeyondBoxedIntegerCacheAndProjectInAnyOrder() {
        final var physical = new ArrayList<String>();
        for (int i = 0; i < 360; i++) {
            physical.add("ifdef::off[]");
            physical.add("hidden " + i);
            physical.add("endif::[]");
            physical.add(i % 3 == 0 ? "ifdef::on[value " + i + "]" : "value " + i);
        }
        final var source = expand(new Reader(physical, ROOT, (element, span) -> { }), null, null);
        assertEquals(1440, source.getOriginalLines().size());
        assertEquals(360, source.getNextLines().size());
        final var offsets = new ArrayList<Integer>();
        final var projected = new ArrayList<String>();
        for (int i = 359; i >= 0; i--) {
            assertEquals("value " + i, source.sourceLine(i));
            assertEquals(new SourceSpan(ROOT, 4 * (i + 1), 4 * (i + 1), physical.get(4 * i + 3)), source.originAtOffset(i));
            offsets.add(i);
            projected.add("projected " + i);
        }
        final var child = source.project(projected, offsets, false);
        offsets.clear();
        projected.clear();
        for (int i = 0; i < 360; i++) {
            assertEquals("projected " + (359 - i), child.sourceLine(i));
            final var raw = (359 - i) % 3 == 0 ? physical.get(4 * (359 - i) + 3) : "projected " + (359 - i);
            assertEquals(new SourceSpan(ROOT, i + 1, i + 1, raw), child.originAtOffset(i));
        }
    }

    private static SourceStream.SourceReader expand(final Reader reader, final RelativeContentResolver resolver,
                                                    final Function<Reader, Map<String, String>> header) {
        final var scanner = new TextScanner();
        final var sibling = new ParserSibling(Map.of(), scanner);
        final var conditional = new ConditionalParser(scanner, sibling, Map.of(), message -> fail(message));
        final var includes = new IncludeParser(scanner, sibling, new OptionsParser(scanner), new IncludeConfiguration(Map.of()),
                conditional, Map.of(), message -> fail(message), true, null);
        return (SourceStream.SourceReader) new SourceStream(scanner, sibling, conditional, Map.of(), message -> fail(message))
                .expand(reader, new IncludeState(0, true), Map.of("on", ""), includes, resolver, header);
    }
}

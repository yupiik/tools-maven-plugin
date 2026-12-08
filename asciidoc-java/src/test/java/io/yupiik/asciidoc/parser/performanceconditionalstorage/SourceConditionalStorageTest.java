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
package io.yupiik.asciidoc.parser.performanceconditionalstorage;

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

class SourceConditionalStorageTest {
    private static final Path ROOT = Path.of("virtual/root.adoc");
    private static final Path PART = Path.of("virtual/part.adoc");

    @Test
    void identityExpansionRetainsIndependentLexicalCurrentAndReportedViews() {
        for (final boolean tracking : List.of(false, true)) {
            final var input = new ArrayList<>(IntStream.range(0, 900).mapToObj(i -> "line " + i).toList());
            final var source = expand(reader(input, tracking), null, null);
            input.clear();
            assertEquals("line 0", source.nextLine());
            source.setPreviousValue("rewritten");
            assertEquals("line 0", source.sourceLine(0));
            source.getNextLines().set(500, "later rewrite");
            assertEquals("line 501", source.sourceLine(501));
            source.resetOffset();
            assertEquals("rewritten", source.nextLine());
            if (tracking) {
                assertEquals("line 0", source.getOriginalLines().get(0));
                source.getOriginalLines().set(0, "reported rewrite");
                assertEquals("line 0", source.sourceLine(0));
                assertEquals(new SourceSpan(ROOT, 1, 1, "reported rewrite"), source.originAtOffset(0));
            } else {
                assertNull(source.getOriginalLines());
            }
        }
    }

    @Test
    void originalViewCanBeMutatedBeforeAnyCurrentViewIsRequested() {
        final var source = expand(reader(List.of("first", "last"), true), null, null);
        source.getOriginalLines().set(0, "reported only");
        assertEquals("first", source.nextLine());
        assertEquals("first", source.sourceLine(0));
        source.setPreviousValue("current only");
        assertEquals("reported only", source.getOriginalLines().get(0));
        assertEquals("first", source.sourceLine(0));
    }

    @Test
    void firstDivergenceAtBeginningMiddleOrEndRetainsEveryPriorAndFollowingLine() {
        for (final int at : List.of(0, 450, 900)) {
            for (final boolean tracking : List.of(false, true)) {
                final var input = new ArrayList<>(IntStream.range(0, 900).mapToObj(i -> "line " + i).toList());
                input.addAll(at, List.of("ifdef::off[]", "discarded", "endif::[]", "ifdef::on[inline]"));
                final var expected = new ArrayList<>(IntStream.range(0, 900).mapToObj(i -> "line " + i).toList());
                expected.add(at, "inline");
                final var source = expand(reader(input, tracking), null, null);
                assertEquals(expected, source.getNextLines());
                for (int i = 0; i < expected.size(); i++) {
                    assertEquals(expected.get(i), source.sourceLine(i));
                }
                if (tracking) {
                    assertEquals(input, source.getOriginalLines());
                    assertEquals(new SourceSpan(ROOT, at + 4, at + 4, "ifdef::on[inline]"), source.originAtOffset(at));
                }
            }
        }
    }

    @Test
    void escapeWithoutFilteringSplitsCurrentInputButKeepsItsLexicalContract() {
        final var source = expand(reader(List.of("before", "\\include::part.adoc[]", "after"), true), null, null);
        assertEquals(List.of("before", "include::part.adoc[]", "after"), source.getNextLines());
        assertEquals("\\include::part.adoc[]", source.sourceLine(1));
        assertEquals(new SourceSpan(ROOT, 2, 2, "\\include::part.adoc[]"), source.originAtOffset(1));
        final var child = source.project(List.of("projected"), List.of(1), false);
        assertEquals("projected", child.sourceLine(0));
    }

    @Test
    void identicalValuesAfterFilteringStillRetainPhysicalNumbers() {
        final var source = expand(reader(List.of("same", "ifdef::off[]", "hidden", "endif::[]", "same", "same"), true), null, null);
        assertEquals(List.of("same", "same", "same"), source.getNextLines());
        assertEquals(new SourceSpan(ROOT, 5, 5, "same"), source.originAtOffset(1));
        assertEquals(new SourceSpan(ROOT, 6, 6, "same"), source.originAtOffset(2));
        source.nextLine();
        source.nextLine();
        assertEquals(6, source.getLineNumber());
    }

    @Test
    void filteringPreservesSelectedStringInstancesEvenWhenTheirValuesAreEqual() {
        final var first = new String(new char[] { 's', 'a', 'm', 'e' });
        final var second = new String(new char[] { 's', 'a', 'm', 'e' });
        final var source = expand(reader(List.of("ifdef::off[]", "discarded", "endif::[]", first, second), false), null, null);
        final var next = source.getNextLines();
        assertSame(first, next.get(0));
        assertSame(second, next.get(1));
        assertSame(first, source.sourceLine(0));
        assertSame(second, source.sourceLine(1));
    }

    @Test
    void headerPrefixRemainsIndependentWhenBodyLaterDiverges() {
        final var prefixes = new ArrayList<SourceStream.SourceReader>();
        final var source = expand(reader(List.of("= Title", ":on:", "", "before", "ifdef::on[body]", "after"), true), null, prefix -> {
            prefixes.add((SourceStream.SourceReader) prefix);
            assertEquals(List.of("= Title", ":on:", ""), prefix.getNextLines());
            prefix.nextLine();
            prefix.setPreviousValue("prefix mutation");
            prefix.nextLine();
            prefix.nextLine();
            return Map.of("on", "");
        });
        assertEquals(1, prefixes.size());
        assertEquals(List.of("before", "body", "after"), source.getNextLines());
        assertEquals("= Title", source.sourceLine(0));
        assertEquals("= Title", source.getOriginalLines().get(0));
        assertEquals(3, prefixes.get(0).getOriginalLines().size());
        assertNull(prefixes.get(0).span(4, 4));
    }

    @Test
    void previewAttributesStillSelectAndResolveIncludesBeforeFinalMaterialization() {
        final var calls = new ArrayList<String>();
        final RelativeContentResolver resolver = (parent, ref, charset) -> {
            calls.add(parent + " -> " + ref);
            return Optional.of(new RelativeContentResolver.Resolved(PART, List.of("part", "ifdef::on[inside]")));
        };
        final var source = expand(reader(List.of(":target: part", "ifdef::on[]", "include::{target}.adoc[]", "endif::[]", "tail"), true), resolver, null);
        assertEquals(List.of(ROOT + " -> part.adoc"), calls);
        assertEquals(List.of(":target: part", "part", "inside", "tail"), source.getNextLines());
        assertEquals(PART, source.document(1));
        assertEquals(new IncludeState(1, true), source.includes(2));
        assertEquals(new SourceSpan(PART, 2, 2, "ifdef::on[inside]"), source.originAtOffset(2));
        assertEquals(ROOT, source.document(3));
        assertEquals(new SourceSpan(ROOT, 5, 5, "tail"), source.originAtOffset(3));
    }

    @Test
    void unchangedIncludeExpansionStillRetainsItsDistinctPhysicalIdentity() {
        final RelativeContentResolver resolver = (parent, ref, charset) -> Optional.of(
                new RelativeContentResolver.Resolved(PART, List.of("part", "last")));
        final var source = expand(reader(List.of("root", "include::part.adoc[]", "tail"), true), resolver, null);
        assertEquals(List.of("root", "part", "last", "tail"), source.getNextLines());
        assertEquals(new SourceSpan(PART, 1, 2, "part\nlast"), source.span(2, 3));
        assertEquals(new SourceSpan(ROOT, 3, 3, "tail"), source.originAtOffset(3));
        assertEquals(1, source.group(1, 3));
        assertTrue(source.endsIncludedFragment(3));
    }

    private static Reader reader(final List<String> lines, final boolean tracking) {
        return new Reader(lines, ROOT, tracking ? (element, span) -> { } : null);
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

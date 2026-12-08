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
package io.yupiik.asciidoc.parser.parallelpositions;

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
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

class SourcePositionCursorTest {
    private static final Path PART = Path.of("virtual/part.adoc");
    private static final int COUNT = 96;

    @Test
    void forwardReverseDistantRepeatedAndRewoundQueriesKeepExactPhysicalOrigins() {
        final var fixture = fixture("root");
        final var source = fixture.source();
        for (int i = 0; i < fixture.expected().size(); i++) {
            check(fixture, i);
            check(fixture, i);
            assertEquals(fixture.expected().get(i).value(), source.nextLine());
            source.rewind();
            assertEquals(fixture.expected().get(i).value(), source.nextLine());
        }
        assertNull(source.nextLine());
        source.resetOffset();
        assertEquals("root 0", source.nextLine());
        for (int i = fixture.expected().size() - 1; i >= 0; i--) {
            check(fixture, i);
            check(fixture, fixture.expected().size() - 1 - i);
        }
        final var random = new Random(413);
        for (int i = 0; i < 3000; i++) {
            check(fixture, random.nextInt(fixture.expected().size()));
        }
        assertThrows(IndexOutOfBoundsException.class, () -> source.sourceLine(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> source.originAtOffset(fixture.expected().size()));
        assertEquals(fixture.root(), source.document(-1));
        assertEquals(new IncludeState(0, false), source.includes(fixture.expected().size()));
        check(fixture, 0);
        check(fixture, fixture.expected().size() - 1);
        assertEquals(COUNT, fixture.calls().size());
    }

    @Test
    void reorderedProjectionAndMutableViewsDoNotShareSnapshotsOrCursorState() {
        final var fixture = fixture("projection");
        final var source = fixture.source();
        final int last = fixture.expected().size() - 2;
        final var offsets = new ArrayList<>(List.of(last, 0, last, 2, -1));
        final var lines = new ArrayList<>(List.of("last", "first", "duplicate", "inline body", "synthetic"));
        final var projected = source.project(lines, offsets, true);
        final var independent = source.project(lines, offsets, true);
        offsets.clear();
        lines.clear();
        assertEquals(List.of("last", "first", "duplicate", "inline body", "synthetic"), projected.getNextLines());
        assertEquals(new SourceSpan(PART, 3, 3, "last"), projected.originAtOffset(0));
        assertEquals(new SourceSpan(fixture.root(), 1, 1, "first"), projected.originAtOffset(1));
        assertEquals(new SourceSpan(PART, 2, 2, "ifdef::on[body 0]"), projected.originAtOffset(3));
        projected.getOriginalLines().set(0, "reported only");
        projected.nextLine();
        projected.setPreviousValue("current only");
        assertEquals("last", projected.sourceLine(0));
        assertEquals(new SourceSpan(PART, 3, 3, "reported only"), projected.originAtOffset(0));
        assertEquals(new SourceSpan(PART, 3, 3, "last"), independent.originAtOffset(0));
        for (int i = fixture.expected().size() - 1; i >= 0; i--) {
            check(fixture, i);
        }
    }

    @Test
    void concurrentReadOnlyRandomQueriesCannotTurnHintsIntoSemanticState() throws Exception {
        final var fixture = fixture("shared");
        final var executor = Executors.newFixedThreadPool(4);
        try {
            final var tasks = new ArrayList<Callable<Void>>();
            for (int worker = 0; worker < 4; worker++) {
                final int seed = worker;
                tasks.add(() -> {
                    final var random = new Random(seed);
                    for (int i = 0; i < 2500; i++) {
                        check(fixture, random.nextInt(fixture.expected().size()));
                    }
                    return null;
                });
            }
            for (final var result : executor.invokeAll(tasks)) {
                result.get();
            }
        } finally {
            executor.shutdownNow();
        }
        assertEquals(COUNT, fixture.calls().size());
    }

    @Test
    void parallelExpansionsKeepResolversAndSessionCoordinatesIndependent() throws Exception {
        final var executor = Executors.newFixedThreadPool(4);
        try {
            final var tasks = new ArrayList<Callable<Void>>();
            for (int worker = 0; worker < 8; worker++) {
                final int session = worker;
                tasks.add(() -> {
                    final var fixture = fixture("session-" + session);
                    for (int i = fixture.expected().size() - 1; i >= 0; i--) {
                        check(fixture, i);
                    }
                    return null;
                });
            }
            for (final var result : executor.invokeAll(tasks)) {
                result.get();
            }
        } finally {
            executor.shutdownNow();
        }
    }

    private static void check(final Fixture fixture, final int offset) {
        final var expected = fixture.expected().get(offset);
        final var source = fixture.source();
        assertEquals(expected.value(), source.sourceLine(offset));
        assertEquals(expected.file(), source.document(offset));
        assertEquals(new IncludeState(expected.depth(), true), source.includes(offset));
        assertEquals(new SourceSpan(expected.file(), expected.line(), expected.line(), expected.raw()), source.originAtOffset(offset));
    }

    private static Fixture fixture(final String name) {
        final var root = Path.of("virtual/" + name + ".adoc");
        final var input = new ArrayList<String>();
        final var expected = new ArrayList<Expected>();
        final var calls = new ArrayList<String>();
        for (int i = 0; i < COUNT; i++) {
            input.addAll(List.of("root " + i, "include::part.adoc[]", "ifdef::off[]", "hidden", "endif::[]", "tail " + i));
            expected.add(new Expected(root, 6 * i + 1, 0, "root " + i, "root " + i));
            expected.add(new Expected(PART, 1, 1, "part " + i, "part " + i));
            expected.add(new Expected(PART, 2, 1, "body " + i, "ifdef::on[body " + i + "]"));
            expected.add(new Expected(PART, 3, 1, "last " + i, "last " + i));
            expected.add(new Expected(root, 6 * i + 6, 0, "tail " + i, "tail " + i));
        }
        final RelativeContentResolver resolver = (parent, ref, charset) -> {
            final int call = calls.size();
            calls.add(parent + " -> " + ref);
            return Optional.of(new RelativeContentResolver.Resolved(PART,
                    List.of("part " + call, "ifdef::on[body " + call + "]", "last " + call)));
        };
        final var scanner = new TextScanner();
        final var sibling = new ParserSibling(Map.of(), scanner);
        final var conditional = new ConditionalParser(scanner, sibling, Map.of(), message -> fail(message));
        final var includes = new IncludeParser(scanner, sibling, new OptionsParser(scanner), new IncludeConfiguration(Map.of()),
                conditional, Map.of(), message -> fail(message), true, null);
        final var source = (SourceStream.SourceReader) new SourceStream(scanner, sibling, conditional, Map.of(), message -> fail(message))
                .expand(new Reader(input, root, (element, span) -> { }), new IncludeState(0, true), Map.of("on", ""), includes, resolver, null);
        input.clear();
        assertEquals(Collections.nCopies(COUNT, root + " -> part.adoc"), calls);
        assertEquals(expected.size(), source.getNextLines().size());
        return new Fixture(root, source, expected, calls);
    }

    private record Expected(Path file, int line, int depth, String value, String raw) {
    }

    private record Fixture(Path root, SourceStream.SourceReader source, List<Expected> expected, List<String> calls) {
    }
}

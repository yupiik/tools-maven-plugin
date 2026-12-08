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
package io.yupiik.asciidoc.parser.registration;

import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.extension.BlockInput;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.ParserRegistry;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import io.yupiik.asciidoc.parser.internal.Reader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

class BlockLookaheadScalingTest {
    @ParameterizedTest
    @ValueSource(ints = {100, 200, 400, 800})
    void constantTimeDeclinesScanAndCaptureTheSourceOnlyOnce(final int paragraphs) {
        final var visits = new AtomicInteger();
        final var origins = new AtomicInteger();
        final var calls = new AtomicInteger();
        final var captured = new ArrayList<BlockInput>();
        final var input = new ArrayList<String>();
        for (int i = 0; i < paragraphs; i++) {
            input.add("paragraph " + i);
            input.add("");
        }
        final var reader = new Reader(input, Path.of("root.adoc"), (element, span) -> {}) {
            @Override
            public String sourceLine(final int offset) {
                origins.incrementAndGet();
                return super.sourceLine(offset);
            }
        };
        final Predicate<String> continues = line -> {
            visits.incrementAndGet();
            return true;
        };
        final var context = context(reader, continues);
        final var builder = new ParserRegistry.Builder();
        builder.block("decline", Precedence.AFTER_BUILTINS, () -> block -> {
            calls.incrementAndGet();
            assertTrue(block.lineCount() > 0);
            assertTrue(block.line(0).startsWith("paragraph "));
            captured.add(block);
            return ParseAttempt.decline();
        });
        final var registry = builder.snapshot();
        for (int i = 0; i < paragraphs; i++) {
            final var raw = reader.nextLine();
            assertNull(registry.block(null, context, raw, Map.of(), Precedence.BEFORE_BUILTINS));
            assertNull(registry.block(null, context, raw, Map.of(), Precedence.AFTER_BUILTINS));
            assertEquals("", reader.nextLine());
        }
        assertEquals(paragraphs, calls.get());
        assertEquals(input.size(), origins.get(), "Physical origins are captured once, not once per suffix");
        assertEquals(input.size() - 1, visits.get(), "Container lookahead is scanned once across cursor advances");
        assertEquals(input.size(), captured.get(0).lineCount());
        assertEquals(2, captured.get(paragraphs - 1).lineCount());
        assertEquals("paragraph 0", captured.get(0).line(0));
        assertEquals(new SourceSpan(Path.of("root.adoc"), 1, 1, "paragraph 0"), captured.get(0).origin(0));
    }

    @Test
    void snapshotsSurviveCursorRewritesAndBackedViewMutations() {
        final var reader = new Reader(List.of("first", "second", "third"));
        final Predicate<String> all = line -> true;
        final var original = snapshot(reader, all);
        reader.setPreviousValue("FIRST");
        final var rewritten = reader.lookahead(all, index -> fail("No listener means no origin work"));
        assertEquals("FIRST", rewritten.line(0));
        assertEquals("first", original.line(0));
        final var next = reader.getNextLines();
        next.set(0, "SECOND");
        final var changed = reader.lookahead(all, index -> null);
        assertEquals("SECOND", changed.line(1));
        assertEquals("second", original.line(1));
        next.subList(1, 2).clear();
        assertEquals(2, reader.lookahead(all, index -> null).lineCount());
        assertEquals(3, original.lineCount());
        assertEquals("third", original.line(2));
        assertNull(original.origin(2));
        assertThrows(IndexOutOfBoundsException.class, () -> original.line(3));
        assertThrows(IndexOutOfBoundsException.class, () -> original.origin(-1));
    }

    @Test
    void filteredSnapshotsKeepCapturedOriginsAndContainerBounds() {
        final var reader = new Reader(List.of("first", "drop", "third", "END", "outside"),
                Path.of("part.adoc"), (element, span) -> {});
        final var visits = new AtomicInteger();
        final Predicate<String> untilEnd = line -> {
            visits.incrementAndGet();
            assertNotEquals("outside", line, "A boundary probe must stop at the container fence");
            return !line.equals("END");
        };
        reader.nextLine();
        final var original = reader.lookahead(untilEnd,
                offset -> new SourceSpan(Path.of("part.adoc"), offset + 1, offset + 1, reader.sourceLine(offset)));
        assertEquals(3, original.lineCount());
        assertEquals(3, visits.get());
        final var next = reader.getNextLines();
        next.set(0, "third");
        reader.keepNextLines(1, 2, List.of(new Reader.LineRange(0, 1)));
        final var filtered = reader.lookahead(untilEnd,
                offset -> new SourceSpan(Path.of("part.adoc"), offset + 1, offset + 1, reader.sourceLine(offset)));
        assertEquals(2, filtered.lineCount());
        assertEquals("third", filtered.line(1));
        assertEquals("drop", original.line(1));
        assertEquals("third", original.line(2));
        assertEquals("third", original.origin(2).source());
        assertThrows(IndexOutOfBoundsException.class, () -> filtered.line(2));
    }

    @Test
    void acceptedLookaheadIsCompleteAndRetainedAfterTheParse() {
        final var captured = new ArrayList<BlockInput>();
        final var parser = new Parser(new Parser.Configuration().registerBlockParser(
                "pair", Precedence.BEFORE_BUILTINS, () -> input -> {
                    if (!input.line(0).equals("CUSTOM")) {
                        return ParseAttempt.decline();
                    }
                    captured.add(input);
                    return ParseAttempt.match(2, commit -> List.of(new Text(List.of(),
                            commit.line(0) + " " + commit.line(1), Map.of())));
                }));
        final var document = parser.parse("CUSTOM\npayload\n\nfollowing", new Parser.ParserContext(null));
        assertEquals("CUSTOM payload", ((Text) document.body().children().get(0)).value());
        assertEquals("following", ((Text) document.body().children().get(1)).value());
        assertEquals(4, captured.get(0).lineCount());
        assertEquals("following", captured.get(0).line(3));
    }

    @ParameterizedTest
    @ValueSource(ints = {100, 200, 400, 800})
    void headingNormalizationSharesFutureSourceAndRetainsEarlierInputs(final int headings) {
        final var input = new ArrayList<String>();
        for (int i = 0; i < headings; i++) {
            input.add("# Heading " + i);
            input.add("");
        }
        final var origins = new AtomicInteger();
        final var reader = new Reader(input, Path.of("headings.adoc"), (element, span) -> {}) {
            @Override
            public String sourceLine(final int offset) {
                origins.incrementAndGet();
                return super.sourceLine(offset);
            }
        };
        final Predicate<String> all = line -> true;
        Reader.Lookahead first = null;
        for (int i = 0; i < headings; i++) {
            reader.nextLine();
            final var before = reader.lookahead(all, index -> new SourceSpan(reader.getFile(), index + 1,
                    index + 1, reader.sourceLine(index)));
            if (first == null) {
                first = before;
            }
            reader.setPreviousValue("= Heading " + i);
            reader.rewind();
            reader.nextLine();
            final var after = reader.lookahead(all, index -> new SourceSpan(reader.getFile(), index + 1,
                    index + 1, reader.sourceLine(index)));
            assertEquals("= Heading " + i, after.line(0));
            assertEquals("# Heading " + i, before.line(0));
            reader.nextLine();
        }
        assertEquals(input.size(), origins.get(), "Point normalization must not rebuild each whole-reader snapshot");
        assertEquals("# Heading " + (headings - 1), first.line(input.size() - 2));
        reader.resetOffset();
        reader.nextLine();
        final var rewound = reader.lookahead(all, index -> null);
        assertEquals("= Heading " + (headings - 1), rewound.line(input.size() - 2),
                "A rewind that exposes rewritten future lines must take a new snapshot");
    }

    @Test
    void changedLevelOffsetCannotLetAnExtensionConsumeTheFollowingSection() {
        final var parser = new Parser(new Parser.Configuration().registerBlockParser(
                "bounded", Precedence.BEFORE_BUILTINS, () -> input ->
                        input.line(0).equals("CUSTOM") ? ParseAttempt.match(4,
                                commit -> List.of(new Text(List.of(), "EXT", Map.of()))) : ParseAttempt.decline()));
        final var failure = assertThrows(IllegalStateException.class, () -> parser.parse(
                "== Outer\n\nfirst\n\n:leveloffset: -1\n\nCUSTOM\npayload\n\n=== Next\n\noutside",
                new Parser.ParserContext(null)));
        assertInstanceOf(IllegalArgumentException.class, failure.getCause());
        assertTrue(failure.getCause().getMessage().contains("Out-of-bounds block consumption"), failure.toString());
    }

    private Reader.Lookahead snapshot(final Reader reader, final Predicate<String> continues) {
        reader.nextLine();
        return reader.lookahead(continues, index -> fail("No listener means no origin work"));
    }

    @Test
    void attributeDependentContainerBoundsAreRecheckedAfterAssignments() {
        final var attributes = new HashMap<>(Map.of("leveloffset", "0"));
        final var reader = new Reader(List.of("paragraph", "== heading", "tail"));
        reader.nextLine();
        final Predicate<String> continues = line -> !line.startsWith("==") ||
                Integer.parseInt(attributes.get("leveloffset")) > 0;
        final var original = reader.lookahead(continues, attributes, index -> null);
        assertEquals(1, original.lineCount());
        attributes.put("leveloffset", "1");
        final var expanded = reader.lookahead(continues, attributes, index -> null);
        assertEquals(3, expanded.lineCount());
        assertEquals(1, original.lineCount(), "An already supplied input retains its original bound");
        attributes.put("leveloffset", "0");
        assertEquals(1, reader.lookahead(continues, attributes, index -> null).lineCount());
    }

    private ParsingContext context(final Reader reader, final Predicate<String> continues) {
        return ParsingContext.blocks(reader.getFile(), reader, continues, null, new IncludeState(0, false),
                Map.of(), true, false, false, false, false, false, false, null, null);
    }
}

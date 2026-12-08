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
package io.yupiik.asciidoc.parser.performanceattributestream;

import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.SelectiveAttributes;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AttributeStreamTest {
    @Test
    void cancelledLinesStillResolveInOrderAndGeneratedReferencesAreNotScanned() {
        final var calls = new ArrayList<String>();
        final var result = SelectiveAttributes.apply(InlineSource.literal("before\n{missing}{x}\nafter {x}"),
                new TextScanner(), name -> {
                    calls.add(name);
                    return name.equals("missing") ? null : "{counter:seq}";
                }, true);
        assertEquals("before\nafter {counter:seq}", result.text());
        assertEquals(List.of("missing", "x", "x"), calls);
    }

    @Test
    void generatedLineFeedsEndCancellationWithoutRescanning() {
        final var result = SelectiveAttributes.apply(InlineSource.literal("{missing}{split}tail\nlast"),
                new TextScanner(), name -> name.equals("split") ? "lost\nkept\n" : null, true);
        assertEquals("kept\ntail\nlast", result.text());
    }

    @Test
    void opaqueLineFeedsStayHiddenAndCancelledOpaqueRangesAreRemoved() {
        final var text = "keep\n+hidden\n{secret}+{missing}\n+retained\n{secret}+";
        final var firstEnd = text.indexOf('+', 6) + 1;
        final var secondStart = text.indexOf('+', firstEnd);
        final var source = new InlineSource(text, List.of(
                new InlineSource.OpaqueRange(5, firstEnd, 1),
                new InlineSource.OpaqueRange(secondStart, text.length(), 1)));
        final var calls = new ArrayList<String>();
        final var result = SelectiveAttributes.apply(source, new TextScanner(), name -> {
            calls.add(name);
            return null;
        }, true);
        assertEquals("keep\n+retained\n{secret}+", result.text());
        assertEquals(List.of(new InlineSource.OpaqueRange(5, result.text().length(), 1)), result.opaqueRanges());
        assertEquals(List.of("missing"), calls);
    }

    @Test
    void zeroWidthSlotsBelongToTheirLinesAndSurviveAtBothRetainedEdges() {
        final var text = "{missing}\n{x}\n{missing}";
        final var source = new InlineSource(text, List.of(
                new InlineSource.OpaqueRange(0, 0, 0),
                new InlineSource.OpaqueRange(text.indexOf('\n') + 1, text.indexOf('\n') + 1, 0),
                new InlineSource.OpaqueRange(text.lastIndexOf('\n'), text.lastIndexOf('\n'), 0),
                new InlineSource.OpaqueRange(text.length(), text.length(), 0)));
        final var result = SelectiveAttributes.apply(source, new TextScanner(), name -> name.equals("x") ? "X" : null, true);
        assertEquals(new InlineSource("X", List.of(new InlineSource.OpaqueRange(0, 0, 0),
                new InlineSource.OpaqueRange(1, 1, 0))), result);
        assertEquals(text, source.text());
        assertEquals(4, source.opaqueRanges().size());
        assertThrows(UnsupportedOperationException.class, () -> result.opaqueRanges().clear());
        SelectiveAttributes.apply(source, new TextScanner(), name -> "different\nvalue", false);
        assertEquals("X", result.text());
        assertEquals(2, result.opaqueRanges().size());
    }

    @Test
    void finalEmptyAndCancelledLinesHaveDifferentSeparators() {
        final var cases = Map.of(
                "\n{missing}", "",
                "a\n{missing}", "a",
                "a\n{missing}\n", "a\n",
                "\n{missing}\n", "\n",
                "{missing}\n", "",
                "{missing}\n\n", "\n",
                "a\n\n{missing}", "a\n",
                "{missing}\n{missing}", "");
        cases.forEach((source, expected) -> assertEquals(expected,
                SelectiveAttributes.apply(InlineSource.literal(source), new TextScanner(), name -> null, true).text(), source));
    }

    @Test
    void scannerCallsRemainSubstringLocalIncludingAdjacentEmptyChunks() {
        final var trace = new ArrayList<String>();
        final var scanner = new TracingScanner(trace, false);
        final var source = new InlineSource("{x}+opaque+{x}", List.of(
                new InlineSource.OpaqueRange(0, 0, 0),
                new InlineSource.OpaqueRange(3, 11, 1),
                new InlineSource.OpaqueRange(11, 11, 0),
                new InlineSource.OpaqueRange(14, 14, 0)));
        final var result = SelectiveAttributes.apply(source, scanner, name -> {
            trace.add("resolve:" + name);
            return "X";
        }, false);
        assertEquals("X+opaque+X", result.text());
        final var expected = new ArrayList<String>();
        expected.add("next::0");
        for (int i = 0; i < 2; i++) {
            expected.add("next:{x}:0");
            expected.add("escape:{x}:0");
            expected.add("name:x");
            expected.add("resolve:x");
            expected.add("next:{x}:3");
            expected.add("next::0");
        }
        assertEquals(expected, trace);
    }

    @Test
    void simpleStringOverloadAllocatesOutputOnlyForEditsAndKeepsItsDistinctRules() {
        final var plain = new String("plain\ntext");
        assertSame(plain, SelectiveAttributes.apply(plain, name -> {
            throw new AssertionError(name);
        }));
        final var unresolved = new String("{missing} {self}");
        final var calls = new ArrayList<String>();
        assertSame(unresolved, SelectiveAttributes.apply(unresolved, name -> {
            calls.add(name);
            return name.equals("self") ? "prefix{self}suffix" : null;
        }));
        assertEquals(List.of("missing", "self"), calls);
        assertEquals("{x} X {x} {missing}", SelectiveAttributes.apply("\\{x} {x} {x\\} {missing}",
                name -> name.equals("x") ? "X" : null));
        assertEquals("{missing}\n", SelectiveAttributes.apply("{x}", name -> "{missing}\n"));
    }

    @Test
    void deterministicCorpusMatchesFrozenEventReducerIncludingResolverAndScannerTraces() {
        final var random = new Random(0x51ec71beL);
        final var tokens = List.of("", "plain", "\n", "\n\n", "\r\n", "{x}", "{missing}", "{split}",
                "{empty}", "{self}", "{counter:n}", "{counter2:n}", "{{x}}", "\\{x}", "{x\\}",
                "{bad:name}", "{custom:name}", "{multi\nline}", "{", "}", "\\", "{x y}", "{unicode}", "!{x}");
        for (int sample = 0; sample < 5_000; sample++) {
            final var text = new StringBuilder();
            final var ranges = new ArrayList<InlineSource.OpaqueRange>();
            final int count = 1 + random.nextInt(24);
            for (int piece = 0; piece < count; piece++) {
                final var token = tokens.get(random.nextInt(tokens.size()));
                final int kind = random.nextInt(5);
                final int start = text.length();
                if (kind == 0) {
                    ranges.add(new InlineSource.OpaqueRange(start, start, 0));
                    text.append(token);
                } else if (kind == 1) {
                    final int signs = random.nextInt(4);
                    text.append("+".repeat(signs)).append(token).append("+".repeat(signs));
                    ranges.add(new InlineSource.OpaqueRange(start, text.length(), signs));
                } else {
                    text.append(token);
                }
            }
            final var source = new InlineSource(text.toString(), ranges);
            for (final boolean drop : List.of(false, true)) {
                for (int mode = 0; mode < 3; mode++) {
                    final var expectedTrace = new ArrayList<String>();
                    final var actualTrace = new ArrayList<String>();
                    final var expected = FrozenEvents.apply(source, scanner(mode, expectedTrace), resolver(expectedTrace), drop);
                    final var actual = SelectiveAttributes.apply(source, scanner(mode, actualTrace), resolver(actualTrace), drop);
                    final var context = "sample=" + sample + ", drop=" + drop + ", scanner=" + mode + ", source=" + source;
                    assertEquals(expected, actual, context);
                    assertEquals(expectedTrace, actualTrace, context);
                }
            }
            final var expectedTrace = new ArrayList<String>();
            final var actualTrace = new ArrayList<String>();
            assertEquals(FrozenEvents.apply(source.text(), resolver(expectedTrace)),
                    SelectiveAttributes.apply(source.text(), resolver(actualTrace)), "string sample=" + sample);
            assertEquals(expectedTrace, actualTrace, "string resolver sample=" + sample);
        }
    }

    private static TextScanner scanner(final int mode, final List<String> trace) {
        return mode == 0 ? new TextScanner() : new TracingScanner(trace, mode == 2);
    }

    private static Function<String, String> resolver(final List<String> trace) {
        return name -> {
            trace.add("resolve:" + name);
            return switch (name) {
                case "x" -> "X";
                case "empty" -> "";
                case "split" -> "head\n\nend";
                case "self" -> "{missing}\n{counter:n}";
                case "counter:n", "counter2:n" -> Integer.toString(trace.size());
                case "unicode" -> "\u00fc\u0000";
                case "custom:name", "multi\nline" -> "custom\nvalue";
                default -> null;
            };
        };
    }

    private static final class TracingScanner extends TextScanner {
        private final List<String> trace;
        private final boolean custom;

        private TracingScanner(final List<String> trace, final boolean custom) {
            this.trace = trace;
            this.custom = custom;
        }

        @Override
        public AttributeReference nextAttributeReference(final String text, final int from) {
            trace.add("next:" + text + ':' + from);
            final var reference = super.nextAttributeReference(text, from);
            // Deliberately report the outer start: whole-scope substitution uses the last opener.
            return custom && reference != null ? new AttributeReference(from, reference.end()) : reference;
        }

        @Override
        public boolean isEscaped(final String text, final int index) {
            trace.add("escape:" + text + ':' + index);
            return super.isEscaped(text, index) || custom && index > 0 && text.charAt(index - 1) == '!';
        }

        @Override
        public boolean isAttributeReferenceName(final CharSequence name) {
            trace.add("name:" + name);
            return super.isAttributeReferenceName(name) || custom && (name.toString().equals("custom:name") ||
                    name.toString().equals("multi\nline"));
        }
    }

    /** Frozen pre-streaming implementation: an independent event-and-line reduction oracle. */
    private static final class FrozenEvents {
        private static String apply(final String source, final Function<String, String> attributes) {
            final var scanner = new TextScanner();
            final var out = new StringBuilder(source.length());
            int copied = 0;
            int next = 0;
            TextScanner.AttributeReference reference;
            while ((reference = scanner.nextAttributeReference(source, next)) != null) {
                next = reference.end();
                final var name = source.substring(reference.start() + 1, reference.end() - 1);
                final boolean escapedStart = scanner.isEscaped(source, reference.start());
                final boolean escapedEnd = name.endsWith("\\");
                final var plainName = escapedEnd ? name.substring(0, name.length() - 1) : name;
                if ((escapedStart || escapedEnd) && scanner.isAttributeReferenceName(plainName)) {
                    out.append(source, copied, escapedStart ? reference.start() - 1 : reference.start())
                            .append('{').append(plainName).append('}');
                    copied = reference.end();
                    continue;
                }
                final var value = attributes.apply(name);
                if (value == null || value.contains('{' + name + '}')) {
                    continue;
                }
                out.append(source, copied, reference.start()).append(value);
                copied = reference.end();
            }
            return out.append(source, copied, source.length()).toString();
        }

        private static InlineSource apply(final InlineSource source, final TextScanner scanner,
                                          final Function<String, String> attributes, final boolean dropLine) {
            if (scanner.getClass() == TextScanner.class && source.text().indexOf('{') < 0) {
                return source;
            }
            final var events = new ArrayList<Event>();
            int copied = 0;
            for (final var range : source.opaqueRanges()) {
                substitute(source.text().substring(copied, range.start()), scanner, attributes, dropLine, events);
                events.add(new Opaque(source.text().substring(range.start(), range.end()), range.signs()));
                copied = range.end();
            }
            substitute(source.text().substring(copied), scanner, attributes, dropLine, events);
            return reduce(events);
        }

        private static void substitute(final String source, final TextScanner scanner,
                                       final Function<String, String> attributes, final boolean dropLine,
                                       final List<Event> events) {
            int copied = 0;
            int next = 0;
            TextScanner.AttributeReference reference;
            while ((reference = scanner.nextAttributeReference(source, next)) != null) {
                next = reference.end();
                final int referenceStart = source.lastIndexOf('{', reference.end() - 1);
                final var name = source.substring(referenceStart + 1, reference.end() - 1);
                final boolean escapedStart = scanner.isEscaped(source, referenceStart);
                final boolean escapedEnd = name.endsWith("\\");
                final var plainName = escapedEnd ? name.substring(0, name.length() - 1) : name;
                final boolean counter = name.startsWith("counter:") || name.startsWith("counter2:");
                if (!scanner.isAttributeReferenceName(plainName) && !counter) {
                    continue;
                }
                events.add(new Literal(source.substring(copied, escapedStart ? referenceStart - 1 : referenceStart)));
                if (escapedStart || escapedEnd) {
                    events.add(new Literal('{' + plainName + '}'));
                } else {
                    final var value = attributes.apply(name);
                    events.add(value != null ? new Literal(value) : dropLine ? new Cancel() : new Literal('{' + name + '}'));
                }
                copied = reference.end();
            }
            events.add(new Literal(source.substring(copied)));
        }

        private sealed interface Event permits Literal, Opaque, Cancel { }
        private record Literal(String value) implements Event { }
        private record Opaque(String value, int signs) implements Event { }
        private record Cancel() implements Event { }

        private static InlineSource reduce(final List<Event> events) {
            final var output = new StringBuilder();
            final var ranges = new ArrayList<InlineSource.OpaqueRange>();
            final var line = new ArrayList<Event>();
            boolean cancelled = false;
            boolean retained = false;
            for (final var event : events) {
                if (event instanceof Cancel) {
                    cancelled = true;
                } else if (event instanceof Literal literal) {
                    int start = 0;
                    int end;
                    while ((end = literal.value().indexOf('\n', start)) >= 0) {
                        line.add(new Literal(literal.value().substring(start, end)));
                        if (!cancelled) {
                            appendLine(output, ranges, line, retained);
                            retained = true;
                        }
                        line.clear();
                        cancelled = false;
                        start = end + 1;
                    }
                    line.add(new Literal(literal.value().substring(start)));
                } else {
                    line.add(event);
                }
            }
            if (!cancelled) {
                appendLine(output, ranges, line, retained);
            }
            return new InlineSource(output.toString(), ranges);
        }

        private static void appendLine(final StringBuilder output, final List<InlineSource.OpaqueRange> ranges,
                                       final List<Event> line, final boolean separator) {
            if (separator) {
                output.append('\n');
            }
            for (final var event : line) {
                if (event instanceof Literal literal) {
                    output.append(literal.value());
                } else if (event instanceof Opaque opaque) {
                    final int start = output.length();
                    output.append(opaque.value());
                    ranges.add(new InlineSource.OpaqueRange(start, output.length(), opaque.signs()));
                }
            }
        }
    }
}

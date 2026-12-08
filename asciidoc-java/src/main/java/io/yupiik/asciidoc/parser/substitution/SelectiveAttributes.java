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
package io.yupiik.asciidoc.parser.substitution;

import io.yupiik.asciidoc.parser.internal.TextScanner;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Attribute-family execution for lexical chunks and whole extracted substitution scopes. */
public final class SelectiveAttributes {
    private SelectiveAttributes() {
        // no state
    }

    /**
     * Execute one attributes invocation and reduce its output lines. Opaque source ranges
     * contribute neither candidates nor line feeds to this invocation. Resolver calls continue
     * in source order, including calls on lines which have already encountered a missing value.
     * Replacement text is output, not another input to the reference scanner.
     */
    public static InlineSource apply(final InlineSource source, final TextScanner scanner,
                                     final Function<String, String> attributes, final boolean dropLine) {
        // No references can be produced without an opener under the base grammar. Preserve the
        // immutable source (including opaque LF/zero-width ranges) instead of rebuilding it.
        if (scanner.getClass() == TextScanner.class && source.text().indexOf('{') < 0) {
            return source;
        }
        final var output = new Output();
        int copied = 0;
        for (final var range : source.opaqueRanges()) {
            // Keep substring-local inputs and all virtual scanner calls, including empty chunks.
            substitute(source.text().substring(copied, range.start()), scanner, attributes, dropLine, output);
            output.opaque(source.text(), range);
            copied = range.end();
        }
        substitute(source.text().substring(copied), scanner, attributes, dropLine, output);
        return output.finish();
    }

    private static void substitute(final String source, final TextScanner scanner,
                                   final Function<String, String> attributes, final boolean dropLine,
                                   final Output output) {
        int copied = 0;
        int next = 0;
        TextScanner.AttributeReference reference;
        while ((reference = scanner.nextAttributeReference(source, next)) != null) {
            next = reference.end();
            // A run such as {{name}} retains its outer brace while the inner reference matches.
            final int referenceStart = source.lastIndexOf('{', reference.end() - 1);
            final var name = source.substring(referenceStart + 1, reference.end() - 1);
            final boolean escapedStart = scanner.isEscaped(source, referenceStart);
            final boolean escapedEnd = name.endsWith("\\");
            final var plainName = escapedEnd ? name.substring(0, name.length() - 1) : name;
            final boolean counter = name.startsWith("counter:") || name.startsWith("counter2:");
            if (!scanner.isAttributeReferenceName(plainName) && !counter) {
                continue;
            }
            output.literal(source, copied, escapedStart ? referenceStart - 1 : referenceStart);
            if (escapedStart || escapedEnd) {
                output.literal("{");
                output.literal(plainName);
                output.literal("}");
            } else {
                final var value = attributes.apply(name);
                if (value != null) {
                    output.literal(value);
                } else if (dropLine) {
                    output.cancel();
                } else {
                    output.literal(source, referenceStart, reference.end());
                }
            }
            copied = reference.end();
        }
        output.literal(source, copied, source.length());
    }

    /** One tentative output line; cancellation rolls back its text, separator and ranges. */
    private static final class Output {
        private final StringBuilder text = new StringBuilder();
        private final List<InlineSource.OpaqueRange> ranges = new ArrayList<>();
        private int lineStart;
        private int lineRangeStart;
        private boolean cancelled;
        private boolean retained;

        private void literal(final String value) {
            literal(value, 0, value.length());
        }

        private void literal(final String value, final int from, final int to) {
            int start = from;
            for (int end = from; end < to; end++) {
                if (value.charAt(end) != '\n') {
                    continue;
                }
                if (!cancelled) {
                    text.append(value, start, end);
                    retained = true;
                }
                // Include the tentative separator in the next line's rollback interval.
                // It survives even for an empty final line, but not a cancelled final line.
                lineStart = text.length();
                lineRangeStart = ranges.size();
                cancelled = false;
                if (retained) {
                    text.append('\n');
                }
                start = end + 1;
            }
            if (!cancelled) {
                text.append(value, start, to);
            }
        }

        private void opaque(final String value, final InlineSource.OpaqueRange range) {
            if (!cancelled) {
                final int start = text.length();
                text.append(value, range.start(), range.end());
                ranges.add(new InlineSource.OpaqueRange(start, text.length(), range.signs()));
            }
        }

        private void cancel() {
            if (!cancelled) {
                text.setLength(lineStart);
                while (ranges.size() > lineRangeStart) {
                    ranges.remove(ranges.size() - 1);
                }
                cancelled = true;
            }
        }

        private InlineSource finish() {
            return new InlineSource(text.toString(), ranges);
        }
    }

    public static String apply(final String source, final Function<String, String> attributes) {
        final var scanner = new TextScanner();
        StringBuilder out = null;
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
                if (out == null) {
                    out = new StringBuilder(source.length());
                }
                out.append(source, copied, escapedStart ? reference.start() - 1 : reference.start())
                        .append('{').append(plainName).append('}');
                copied = reference.end();
                continue;
            }
            final var value = attributes.apply(name);
            if (value == null || value.contains('{' + name + '}')) {
                continue;
            }
            if (out == null) {
                out = new StringBuilder(source.length());
            }
            out.append(source, copied, reference.start()).append(value);
            copied = reference.end();
        }
        return out == null ? source : out.append(source, copied, source.length()).toString();
    }
}

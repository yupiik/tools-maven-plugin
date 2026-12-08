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
package io.yupiik.asciidoc.parser.performanceliteralruns;

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.ParserRegistry;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.inline.InlineParser;
import io.yupiik.asciidoc.parser.internal.IncludeConfiguration;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.PassthroughPolicy;
import io.yupiik.asciidoc.parser.substitution.SubstitutionParser;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** The same observable probe is loaded with actual frozen classes and candidate classes. */
public final class LiteralRunProbe {
    private LiteralRunProbe() {
    }

    public static String evaluate(final String source, final int mode) throws Exception {
        final var trace = new ArrayList<String>();
        try {
            return evaluate(source, mode, trace);
        } catch (final RuntimeException failure) {
            // Malformed inputs have observable failures too; retain hooks reached before failure.
            return "THROWS " + failure.getClass().getName() + ":" + failure.getMessage() + "\nHOOKS\n" + trace;
        }
    }

    private static String evaluate(final String source, final int mode, final List<String> trace) throws Exception {
        final var scanner = mode == 6 || mode == 7 ? new ObservingScanner(trace) : new TextScanner();
        final var registry = new ParserRegistry.Builder();
        if (mode == 5 || mode == 7) {
            for (final var stage : InlineStage.values()) {
                for (final var precedence : Precedence.values()) {
                    registry.inline(stage.name() + precedence.name(), stage, precedence, () -> input -> {
                        trace.add(stage + ":" + precedence + ":" + input.text());
                        return ParseAttempt.decline();
                    });
                }
            }
        }
        final var parser = parser(scanner, registry.snapshot(), trace);
        final var context = new ParsingContext(null, null, null, null, Map.of("name", "value"), false,
                mode == 9, source, null, null, null, false);
        final List<Element> result;
        if (mode == 2 || mode == 5 || mode == 8) {
            result = parser.parseFamily(context, Family.QUOTES, mode == 8 ? PassthroughPolicy.EXTRACT : PassthroughPolicy.LITERAL);
        } else if (mode == 3) {
            result = parser.parseFamily(context, Family.MACROS, PassthroughPolicy.LITERAL);
        } else if (mode == 4) {
            final int middle = source.length() / 2;
            final var ranges = new ArrayList<InlineSource.OpaqueRange>();
            ranges.add(new InlineSource.OpaqueRange(0, 0, 0));
            ranges.add(new InlineSource.OpaqueRange(middle, middle, 0));
            if (middle < source.length()) {
                ranges.add(new InlineSource.OpaqueRange(middle, middle + 1, 0));
            }
            ranges.add(new InlineSource.OpaqueRange(source.length(), source.length(), 0));
            result = parser.parseFamily(context, Family.QUOTES, new InlineSource(source, ranges));
        } else {
            result = parser.parseNormalStaged(context, SubstitutionParser.normalBlockFamilies(mode == 1 ? "-macros" : null));
        }
        return canonical(result) + "\nHOOKS\n" + trace;
    }

    public static InlineParser parser(final TextScanner scanner, final ParserRegistry registry, final List<String> trace) {
        return new InlineParser(scanner, new ParserSibling(Map.of(), scanner), new OptionsParser(scanner),
                new IncludeConfiguration(Map.of()), Map.of(), trace::add, null, null, false, registry);
    }

    private static String canonical(final Object value) throws Exception {
        if (value == null) {
            return "null";
        }
        if (value instanceof Attribute attribute) {
            return "Attribute(" + attribute.attribute() + "," + canonical(attribute.evaluator().apply("value")) + ")";
        }
        if (value instanceof Map<?, ?> map) {
            final var sorted = new TreeMap<String, String>();
            for (final var entry : map.entrySet()) {
                sorted.put(String.valueOf(entry.getKey()), canonical(entry.getValue()));
            }
            return sorted.toString();
        }
        if (value instanceof Iterable<?> values) {
            final var parts = new ArrayList<String>();
            for (final var item : values) {
                parts.add(canonical(item));
            }
            return parts.toString();
        }
        if (value.getClass().isRecord()) {
            final var out = new StringBuilder(value.getClass().getSimpleName()).append('(');
            for (final var component : value.getClass().getRecordComponents()) {
                out.append(component.getName()).append('=').append(canonical(component.getAccessor().invoke(value))).append(';');
            }
            return out.append(')').toString();
        }
        return value.getClass().getSimpleName() + ":" + value;
    }

    /** Effects, not just passive hooks: alter quote words, quote closure and macro-state policy. */
    public static final class ObservingScanner extends TextScanner {
        private final List<String> trace;

        public ObservingScanner(final List<String> trace) {
            this.trace = trace;
        }

        @Override
        public boolean isWordCharacter(final char value) {
            trace.add("word:" + (int) value);
            return value == '@' || super.isWordCharacter(value);
        }

        @Override
        public boolean isEscaped(final String text, final int offset) {
            trace.add("escaped:" + offset);
            return super.isEscaped(text, offset);
        }

        @Override
        public int constrainedEnd(final String text, final int open, final char mark) {
            trace.add("constrained:" + open + ":" + mark);
            return mark == '_' ? -1 : super.constrainedEnd(text, open, mark);
        }

        @Override
        public int unconstrainedEnd(final String text, final int open, final String mark, final int from) {
            trace.add("unconstrained:" + open + ":" + mark + ":" + from);
            return super.unconstrainedEnd(text, open, mark, from);
        }

        @Override
        public boolean isMacroNameChar(final char value) {
            trace.add("macroName:" + (int) value);
            return value == '@' || super.isMacroNameChar(value);
        }

        @Override
        public boolean isMacroTarget(final String text, final int from) {
            trace.add("macroTarget:" + from);
            return from < text.length() && text.charAt(from) == '?' || super.isMacroTarget(text, from);
        }

        @Override
        public InlinePassthrough passthroughAt(final String text, final int start, final int limit) {
            trace.add("pass:" + start + ":" + limit);
            return super.passthroughAt(text, start, limit);
        }

        @Override
        public int runLength(final String text, final int from, final char mark) {
            trace.add("run:" + from + ":" + mark);
            return super.runLength(text, from, mark);
        }
    }
}

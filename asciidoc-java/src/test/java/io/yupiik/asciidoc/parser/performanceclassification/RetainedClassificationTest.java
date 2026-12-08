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
package io.yupiik.asciidoc.parser.performanceclassification;

import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineReplacements;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.substitution.SubstitutionParser;
import org.junit.jupiter.api.Test;

import java.io.PrintWriter;
import java.lang.reflect.RecordComponent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class RetainedClassificationTest {
    private static final List<String> SOURCES = List.of(
            "", "ordinary BODY", "plain\nsecond", "*bold* _em_ `code`", "{name} &amp; <tag>",
            "+literal+", "++literal++", "+++literal+++", "+", "++", "+++", "a+b", "\\+literal+",
            "pass:m[footnote:[note]]", "pass:normal[*{name}*]", "pass:q[*bold*]", "pass:[raw]",
            "pass:macros[]", "pass:m[unterminated", "pass: m[x]", "xpass:m[x]", "\\pass:m[x]",
            "pass:m[escaped\\]tail]", "pass:a[{counter:seq}]", "{counter:seq} {counter2:seq}",
            "footnote:[{counter:seq}] pass:m[footnote:[{counter:seq}]]",
            "link:https://example.test[{counter:seq}] +opaque+", "[[[ref,*label*]]]", "line +\nnext", "line  \nnext",
            "pass:m[one] pass:m[two]", "+pass:m[hidden]+", "{generated}");

    @Test
    void ordinaryClassificationDoesNotInvokePassScannerWithoutPhysicalSyntax() {
        final var scanner = new CountingScanner(false);
        for (final var source : List.of("", "ordinary BODY", "*bold*", "{name}", "&#43;", "PASS:m[text]", "pass")) {
            final var program = program(source, SubstitutionParser.orderedBlockFamilies(null), scanner, false, Map.of());
            for (int i = 0; i < 3; i++) {
                assertFalse(program.requiresStageExecution(false), source);
                assertFalse(program.requiresExecution(false), source);
                assertTrue(program.defaultInlineSubstitutions(), source);
            }
        }
        assertEquals(0, scanner.matchers);
        assertEquals(List.of(), scanner.effects);
    }

    @Test
    void literalGuardIsOnlyNecessaryAndStillDelegatesToCustomScanner() {
        final var nativeScanner = new CountingScanner(false);
        final var ordinary = program("pass:m[raw]", SubstitutionParser.orderedBlockFamilies(null), nativeScanner, false, Map.of());
        assertTrue(ordinary.requiresStageExecution(false));
        assertTrue(nativeScanner.matchers > 0);
        final var customScanner = new CountingScanner(true);
        final var rejected = program("pass:m[raw]", SubstitutionParser.orderedBlockFamilies(null), customScanner, false, Map.of());
        assertFalse(rejected.requiresStageExecution(false));
        assertTrue(customScanner.effects.stream().anyMatch(it -> it.startsWith("escape:")));
        for (final var source : List.of("+", "++", "+literal+", "pass:q[*bold*]", "xpass:m[raw]", "\\pass:m[raw]")) {
            assertFalse(program(source, SubstitutionParser.orderedBlockFamilies(null), new CountingScanner(false), false, Map.of())
                    .requiresStageExecution(false), source);
        }
    }

    @Test
    void orderedDefaultsAreExactAndProgramsSnapshotCallerState() {
        final var normal = List.of(Family.values());
        final var withoutMacros = normal.stream().filter(it -> it != Family.MACROS).toList();
        assertEquals(normal, SubstitutionParser.orderedBlockFamilies(null));
        assertEquals(withoutMacros, SubstitutionParser.orderedBlockFamilies("-macros"));
        final var families = new ArrayList<>(normal);
        final var attributes = new LinkedHashMap<>(Map.of("name", "before"));
        final var defaults = new LinkedHashMap<>(Map.of("fallback", "before"));
        final var options = new LinkedHashMap<String, String>();
        final var scanner = new CountingScanner(false);
        final var program = new NormalSubstitutionProgram("{name}", attributes, defaults, families, scanner,
                new InlineLeafParser(scanner), false, options);
        families.clear();
        attributes.put("name", "after");
        defaults.put("fallback", "after");
        options.put("subs", "none");
        assertEquals(normal, program.families());
        assertEquals("before", program.attribute("name", it -> null));
        assertEquals("before", program.attribute("fallback", it -> null));
        assertTrue(program.defaultInlineSubstitutions());
        assertFalse(program.requiresStageExecution(false));
        assertThrows(UnsupportedOperationException.class, () -> program.families().clear());
        final var reversed = new ArrayList<>(normal);
        Collections.reverse(reversed);
        assertFalse(program("plain", reversed, scanner, false, Map.of()).defaultInlineSubstitutions());
        assertTrue(program("plain", reversed, scanner, false, Map.of()).requiresStageExecution(false));
        assertFalse(program("plain", withoutMacros, scanner, false, Map.of()).requiresStageExecution(false));
        assertTrue(program("plain", normal, scanner, false, Map.of("subs", "+attributes")).requiresStageExecution(false));
        assertFalse(program("plain", normal, scanner, false, Map.of("subs", "normal")).defaultInlineSubstitutions());
    }

    @Test
    void classificationDoesNotConsumeOriginalOptionProduction() {
        final var scanner = new CountingScanner(false);
        final var source = "plain options";
        final var program = program(source, SubstitutionParser.orderedBlockFamilies(null), scanner, false, Map.of());
        assertFalse(program.originalOptions());
        assertFalse(program.requiresStageExecution(false));
        assertEquals(Map.of("", source), program.produceOptions(0, source.length(), input -> new OptionsParser(scanner).parseMacroFields("link:", input, true).options()));
        assertTrue(program.originalOptions());
        assertFalse(program.requiresStageExecution(false));
        assertTrue(program.originalOptions());
        assertEquals(List.of(new NormalSubstitutionProgram.Source(source)), program.execute(name -> null, false));
        assertTrue(program.originalOptions());
    }

    @Test
    void preliminaryPhasesKeepResolverEffectsAndDoNotModifyCallerAttributes() {
        final var scanner = new CountingScanner(false);
        final var attributes = AttributeEnvironment.copyOf(Map.of("unchanged", "value"));
        attributes.remove("imagesdir");
        final var before = new LinkedHashMap<>(attributes);
        final var program = NormalSubstitutionProgram.selectedField("{first}", 2, attributes, Map.of(), scanner, new InlineLeafParser(scanner));
        final var session = new TraceSession(false);
        assertEquals(List.of(new NormalSubstitutionProgram.Source("resolved")), program.execute(session, false));
        assertEquals(List.of("attribute:first", "attribute:second", "replace:resolved:true:true", "macros:[Source[value=\"resolved\"]]"), session.effects);
        assertEquals(before, attributes);
        assertTrue(AttributeEnvironment.isExplicitlyUnset(attributes, "imagesdir"));
        assertFalse(program.originalOptions());
        assertTrue(program.defaultInlineSubstitutions());
    }

    /** Same test bytecode runs in separate frozen-baseline/candidate JVMs; output is compared byte-for-byte. */
    public static void main(final String[] args) throws Exception {
        try (final var out = new PrintWriter(Files.newBufferedWriter(Path.of(args[0]), StandardCharsets.UTF_8))) {
            final var selections = selections();
            int cases = 0;
            for (final var source : SOURCES) {
                for (final var families : selections) {
                    for (final var dropLine : List.of(false, true)) {
                        for (final var custom : List.of(false, true)) {
                            final var scanner = new CountingScanner(custom);
                            final var attributes = AttributeEnvironment.copyOf(Map.of("name", "value", "generated", "pass:m[generated]"));
                            attributes.remove("imagesdir");
                            final var before = new LinkedHashMap<>(attributes);
                            final var program = new NormalSubstitutionProgram(source, attributes, Map.of("fallback", "default"), families,
                                    scanner, new InlineLeafParser(scanner), false, Map.of());
                            trace(out, ++cases, program, scanner, dropLine);
                            assertEquals(before, attributes);
                            assertTrue(AttributeEnvironment.isExplicitlyUnset(attributes, "imagesdir"));
                        }
                    }
                }
            }
            // Phase-affecting block selections, hardbreaks, verbatim and selected fields are not folded into the default BODY case.
            for (final var source : SOURCES) {
                for (final var options : List.of(Map.<String, String>of(), Map.of("subs", "normal"), Map.of("subs", "+attributes"),
                        Map.of("subs", "attributes+"), Map.of("subs", "none"))) {
                    for (final var hardbreaks : List.of(false, true)) {
                        final var scanner = new CountingScanner(false);
                        trace(out, ++cases, program(source, SubstitutionParser.orderedBlockFamilies(null), scanner, hardbreaks, options), scanner, false);
                    }
                    final var scanner = new CountingScanner(false);
                    final var retained = NormalSubstitutionProgram.retainVerbatim(source, options, Map.of(), Map.of(), scanner, new InlineLeafParser(scanner));
                    final var verbatim = NormalSubstitutionProgram.from(retained);
                    if (verbatim != null) {
                        trace(out, ++cases, verbatim, scanner, false);
                    }
                }
                for (int phases = 0; phases <= 2; phases++) {
                    final var scanner = new CountingScanner(false);
                    trace(out, ++cases, NormalSubstitutionProgram.selectedField(source + " {first}", phases, Map.of(), Map.of(), scanner,
                            new InlineLeafParser(scanner)), scanner, false);
                }
            }
            final var scanner = new CountingScanner(false);
            final var options = program("plain options", SubstitutionParser.orderedBlockFamilies(null), scanner, false, Map.of());
            trace(out, ++cases, options, scanner, false);
            out.println("options=" + canonical(options.produceOptions(0, options.source().length(), input -> new OptionsParser(scanner).parseMacroFields("link:", input, true).options())));
            trace(out, ++cases, options, scanner, false);
            out.println("CASES=" + cases);
        }
    }

    private static void trace(final PrintWriter out, final int id, final NormalSubstitutionProgram program,
                              final CountingScanner scanner, final boolean dropLine) throws Exception {
        out.println(id + ":" + canonical(program.source()) + ":" + program.families() + ":" + dropLine + ":custom=" + scanner.rejectPass);
        out.println("classification=" + program.defaultInlineSubstitutions() + ":" + program.preservesAttributeReplacementText() + ":" +
                program.requiresStageExecution(dropLine) + ":" + program.requiresExecution(dropLine) + ":" + program.verbatim() + ":" + program.originalOptions());
        // The eliminated empty-input matcher construction has no semantic result. Compare all candidate scanner effects exactly.
        if (program.source().contains("+") || program.source().contains("pass:")) {
            out.println("classification-scanner=" + scanner.matchers + ":" + scanner.effects);
        }
        scanner.effects.clear();
        scanner.matchers = 0;
        out.println("produced=" + outcome(program::produce));
        out.println("producer-state=" + program.originalOptions());
        for (final var physical : List.of(false, true)) {
            final var session = new TraceSession(physical);
            out.println("executed=" + outcome(() -> program.execute(session, dropLine)));
            out.println("effects=" + canonical(session.effects));
        }
        out.println("execution-scanner=" + scanner.matchers + ":" + canonical(scanner.effects));
        out.println("classification-after=" + program.defaultInlineSubstitutions() + ":" + program.requiresStageExecution(dropLine) + ":" + program.originalOptions());
    }

    private static String outcome(final Supplier<List<NormalSubstitutionProgram.Event>> action) throws Exception {
        try {
            return canonical(action.get());
        } catch (final RuntimeException failure) {
            // Some arbitrary family permutations/custom scanners already reject opaque ranges in the frozen baseline.
            // Compare that observable exception too, without treating it as successful execution.
            return "THREW:" + failure.getClass().getName() + ":" + canonical(failure.getMessage());
        }
    }

    private static List<List<Family>> selections() {
        final var result = new ArrayList<List<Family>>();
        final var values = Family.values();
        for (int mask = 0; mask < (1 << values.length); mask++) {
            final var selected = new ArrayList<Family>();
            for (int i = 0; i < values.length; i++) {
                if ((mask & (1 << i)) != 0) {
                    selected.add(values[i]);
                }
            }
            result.add(List.copyOf(selected));
            Collections.reverse(selected);
            if (!result.get(result.size() - 1).equals(selected)) {
                result.add(List.copyOf(selected));
            }
        }
        result.add(List.of(Family.ATTRIBUTES, Family.ATTRIBUTES, Family.MACROS));
        return List.copyOf(result);
    }

    private static NormalSubstitutionProgram program(final String source, final List<Family> families,
                                                      final TextScanner scanner, final boolean hardbreaks, final Map<String, String> options) {
        return new NormalSubstitutionProgram(source, Map.of(), Map.of(), families, scanner, new InlineLeafParser(scanner), hardbreaks, options);
    }

    private static String canonical(final Object value) throws Exception {
        if (value == null) {
            return "null";
        }
        if (value instanceof String text) {
            return '"' + text.replace("\\", "\\\\").replace("\n", "\\n").replace("\r", "\\r").replace("\"", "\\\"") + '"';
        }
        if (value instanceof Map<?, ?> map) {
            final var sorted = new TreeMap<String, String>();
            for (final var entry : map.entrySet()) {
                sorted.put(canonical(entry.getKey()), canonical(entry.getValue()));
            }
            return sorted.toString();
        }
        if (value instanceof List<?> list) {
            final var items = new ArrayList<String>();
            for (final var item : list) {
                items.add(canonical(item));
            }
            return items.toString();
        }
        if (value.getClass().isRecord()) {
            final var fields = new ArrayList<String>();
            for (final RecordComponent field : value.getClass().getRecordComponents()) {
                final var accessor = field.getAccessor();
                accessor.setAccessible(true);
                fields.add(field.getName() + "=" + canonical(accessor.invoke(value)));
            }
            return value.getClass().getSimpleName() + fields;
        }
        return value.toString();
    }

    private static final class CountingScanner extends TextScanner {
        private int matchers;
        private final boolean rejectPass;
        private final List<String> effects = new ArrayList<>();

        private CountingScanner(final boolean rejectPass) {
            this.rejectPass = rejectPass;
        }

        @Override
        public PassthroughMatcher passthroughMatcher(final String source) {
            matchers++;
            return super.passthroughMatcher(source);
        }

        @Override
        public boolean isEscaped(final String source, final int offset) {
            effects.add("escape:" + source + ":" + offset);
            return rejectPass && source.startsWith("pass:", offset) || super.isEscaped(source, offset);
        }
    }

    private static final class TraceSession extends NormalSubstitutionProgram.Session {
        private final List<String> effects = new ArrayList<>();
        private final boolean physical;
        private int counter;

        private TraceSession(final boolean physical) {
            this.physical = physical;
        }

        @Override
        protected boolean physicalLineBoundaries() {
            return physical;
        }

        @Override
        protected boolean preserveCodeReferences() {
            return physical;
        }

        @Override
        protected String attribute(final String name) {
            effects.add("attribute:" + name);
            return switch (name) {
                case "name" -> "value";
                case "first" -> "{second}";
                case "second" -> "resolved";
                case "generated" -> "pass:m[generated]";
                default -> name.startsWith("counter:") || name.startsWith("counter2:") ? Integer.toString(++counter) : null;
            };
        }

        @Override
        protected String replace(final String source, final boolean start, final boolean end) {
            effects.add("replace:" + source + ":" + start + ":" + end);
            return InlineReplacements.applyPassthrough(source);
        }

        @Override
        protected void macros(final List<NormalSubstitutionProgram.Event> events) {
            try {
                effects.add("macros:" + canonical(events));
            } catch (final Exception error) {
                throw new IllegalStateException(error);
            }
        }
    }
}

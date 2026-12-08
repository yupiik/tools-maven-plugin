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
package io.yupiik.asciidoc.parser.stagedsubs;

import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan;
import io.yupiik.asciidoc.parser.substitution.SelectiveAttributes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AttributesInvocationTest {
    @ParameterizedTest
    @MethodSource("cancelledLines")
    void executesAllReferencesBeforeReducing(final String source, final String expected, final int effects) {
        final var counter = new AtomicInteger();
        final var scanner = new TextScanner();
        final var result = SelectiveAttributes.apply(InlineSource.extract(source, scanner), scanner,
                name -> name.equals("counter:seq") ? Integer.toString(counter.incrementAndGet()) : null, true);
        assertEquals(expected, result.restore());
        assertEquals(effects, counter.get());
    }

    private static Stream<Arguments> cancelledLines() {
        return Stream.of(
                Arguments.of("{counter:seq} {missing}", "", 1),
                Arguments.of("{missing} {counter:seq}", "", 1),
                Arguments.of("{missing} {counter:seq} {other} {counter:seq}", "", 2),
                Arguments.of("first\n{missing} {counter:seq}\nlast", "first\nlast", 1),
                Arguments.of("{missing}\ncenter\n{other}", "center", 0),
                Arguments.of("{missing} {counter:seq}\n{other} {counter:seq}", "", 2),
                Arguments.of("\n{missing}\n", "\n", 0),
                Arguments.of("first\n{missing}", "first", 0),
                Arguments.of("{missing}\nlast\n", "last\n", 0),
                Arguments.of("before +{counter:seq}\nhidden+ {missing}\nlast {counter:seq}", "last 1", 1),
                Arguments.of("before +{missing}+ {counter:seq}\nlast", "before {missing} 1\nlast", 1));
    }

    @Test
    void replacementLineFeedsDefineTheReductionDomainWithoutRescanningReferences() {
        final var scanner = new TextScanner();
        final var counter = new AtomicInteger();
        final var values = Map.of("value", "X\nY", "refs", "{missing} {counter:seq}", "empty", "");
        final java.util.function.Function<String, String> resolver = name -> name.equals("counter:seq") ?
                Integer.toString(counter.incrementAndGet()) : values.get(name);
        assertEquals("before X\nlast", SelectiveAttributes.apply(InlineSource.literal(
                "before {value} {missing} {counter:seq}\nlast"), scanner, resolver, true).text());
        assertEquals("Y 2\nlast", SelectiveAttributes.apply(InlineSource.literal(
                "before {missing} {value} {counter:seq}\nlast"), scanner, resolver, true).text());
        assertEquals("{missing} {counter:seq}", SelectiveAttributes.apply(InlineSource.literal("{refs}"), scanner, resolver, true).text());
        assertEquals("a  b", SelectiveAttributes.apply(InlineSource.literal("a {empty} b"), scanner, resolver, true).text());
        assertEquals("{{}}", SelectiveAttributes.apply(InlineSource.literal("{{{empty}}}"), scanner, resolver, true).text());
        assertEquals("{{unbound}}", SelectiveAttributes.apply(InlineSource.literal("{{unbound}}"), scanner, resolver, false).text());
        assertEquals(2, counter.get());
    }

    @Test
    void escapedReferencesHaveNoEffects() {
        final var calls = new ArrayList<String>();
        final var result = SelectiveAttributes.apply(InlineSource.literal("\\{missing} {missing\\} {counter:seq}"),
                new TextScanner(), name -> {
                    calls.add(name);
                    return "1";
                }, true);
        assertEquals("{missing} {missing} 1", result.text());
        assertEquals(List.of("counter:seq"), calls);
    }

    @Test
    void rebasesOnlySurvivingOpaqueOriginsAndDoesNotExtractGeneratedPluses() {
        final var scanner = new TextScanner();
        final var source = InlineSource.extract("{missing} +gone+\n{value} ++<x>++ +++<raw>+++", scanner);
        final var result = SelectiveAttributes.apply(source, scanner, name -> name.equals("value") ? "+generated+" : null, true);
        assertEquals("+generated+ &lt;x&gt; <raw>", result.restore());
        assertEquals(2, result.opaqueRanges().size());
        assertEquals(source.text(), "{missing} +gone+\n{value} ++<x>++ +++<raw>+++");
    }

    @Test
    void scopeCallbackRunsOnceAcrossOpaqueChunksAndPreservesOrderedStages() {
        final var calls = new ArrayList<String>();
        final var scanner = new TextScanner();
        final var plan = InlineSubstitutionPlan.resolve("a,r,m", message -> { });
        final var result = plan.executeWithOrigins("before +hidden+ {missing}\nlast", scanner, (family, source) -> {
            calls.add(family.name());
            return source;
        }, source -> {
            calls.add("ATTRIBUTES");
            return SelectiveAttributes.apply(source, scanner, name -> null, true);
        });
        assertEquals("last", result);
        assertEquals(List.of("ATTRIBUTES", "REPLACEMENTS", "MACROS"), calls);
    }

    @Test
    void suppliedScannerOwnsReferenceDispatch() {
        final var calls = new AtomicInteger();
        final var scanner = new TextScanner() {
            @Override
            public AttributeReference nextAttributeReference(final String value, final int from) {
                calls.incrementAndGet();
                return null;
            }
        };
        assertEquals("{missing}", SelectiveAttributes.apply(InlineSource.literal("{missing}"), scanner, name -> null, true).text());
        assertTrue(calls.get() > 0);
    }

    @Test
    void largeInvocationKeepsAllEffectsAndTheImmutableInput() {
        final var scanner = new TextScanner();
        final var input = InlineSource.extract("{missing} +hidden\nline+ {counter:seq}\n".repeat(5000) + "last", scanner);
        final var counter = new AtomicInteger();
        final var result = SelectiveAttributes.apply(input, scanner,
                name -> name.equals("counter:seq") ? Integer.toString(counter.incrementAndGet()) : null, true);
        assertEquals("last", result.text());
        assertEquals(5000, counter.get());
        assertEquals(5000, input.opaqueRanges().size());
    }

    @Test
    void missingWithoutDropLineRemainsLiteral() {
        assertEquals("a {missing} b", SelectiveAttributes.apply(InlineSource.literal("a {missing} b"),
                new TextScanner(), name -> null, false).text());
    }
}

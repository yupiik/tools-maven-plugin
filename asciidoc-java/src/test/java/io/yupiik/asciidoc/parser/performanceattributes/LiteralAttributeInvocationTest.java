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
package io.yupiik.asciidoc.parser.performanceattributes;

import io.yupiik.asciidoc.parser.attribute.HeaderAttributeEffects;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.SelectiveAttributes;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

class LiteralAttributeInvocationTest {
    @Test
    void literalsRetainLinesRangesAndImmutableIdentity() {
        final var scanner = new TextScanner();
        for (final var text : List.of("", "plain", "a\n\nb\n", "+opaque\nline+\nlast", "braces } and \\ and ü")) {
            final var source = InlineSource.extract(text, scanner);
            for (final boolean drop : List.of(false, true)) {
                final var result = SelectiveAttributes.apply(source, scanner, name -> {
                    throw new AssertionError("Unexpected lookup: " + name);
                }, drop);
                assertEquals(source, result);
                assertSame(source, result);
            }
        }
        final var edges = new InlineSource("a\nb", List.of(new InlineSource.OpaqueRange(1, 1, 0),
                new InlineSource.OpaqueRange(2, 2, 0)));
        assertSame(edges, SelectiveAttributes.apply(edges, scanner, name -> null, true));
    }

    @Test
    void headerLiteralsDoNotMutateAttributesOrWarnUnderAnyMissingPolicy() {
        final var warnings = new ArrayList<String>();
        for (final var policy : List.of("drop-line", "drop", "warn", "skip")) {
            final var effects = new HeaderAttributeEffects(new TextScanner(), Map.of("attribute-missing", policy), warnings::add);
            final var attributes = new HashMap<>(Map.of("seq", "7"));
            final var value = new String("literal\nsecond\n");
            assertSame(value, effects.evaluate(value, attributes));
            assertEquals(Map.of("seq", "7"), attributes);
        }
        assertEquals(List.of(), warnings);
    }

    @Test
    void customScannerStillSeesLiteralInvocations() {
        final var calls = new AtomicInteger();
        final var scanner = new TextScanner() {
            @Override
            public AttributeReference nextAttributeReference(final String text, final int from) {
                calls.incrementAndGet();
                return super.nextAttributeReference(text, from);
            }
        };
        assertEquals("plain", SelectiveAttributes.apply(InlineSource.literal("plain"), scanner, name -> null, true).text());
        assertEquals(1, calls.get());
        assertEquals("plain", new HeaderAttributeEffects(scanner, Map.of(), message -> { })
                .evaluate("plain", new HashMap<>()));
        assertEquals(2, calls.get());
    }

    @Test
    void referenceEffectsFinishBeforeMissingLineReductionAndAreNotRescanned() {
        final var attributes = new HashMap<String, String>();
        final var effects = new HeaderAttributeEffects(new TextScanner(), Map.of("attribute-missing", "drop-line"), message -> { });
        assertEquals("next 2", effects.evaluate("{missing} {counter:seq}\nnext {counter:seq}", attributes));
        assertEquals("2", attributes.get("seq"));
        attributes.put("value", "{counter:seq}");
        assertEquals("{counter:seq}", effects.evaluate("{value}", attributes));
        assertEquals("2", attributes.get("seq"));
        assertEquals("{missing}", effects.evaluate("\\{missing}", attributes));
    }
}

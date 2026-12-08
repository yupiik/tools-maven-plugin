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
package io.yupiik.asciidoc.parser.performancecontext;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.internal.Reader;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParsingContextProjectionTest {
    @Test
    void repeatedDefaultProjectionPreservesEveryScopeComponent() {
        final var context = context();
        assertEquals(context, context.projection(true, null).projection(true, null));
        assertTrue(context.blocks().unwrapSingle());
    }

    @Test
    void changingProjectionDoesNotMutateTheEnclosingScope() {
        final var context = context();
        final var projected = context.projection(false, null);
        assertFalse(projected.blocks().unwrapSingle());
        assertTrue(context.blocks().unwrapSingle());
        assertEquals(context, projected.projection(true, null));
    }

    @Test
    void repeatedAndReplacedInterceptorsRemainInvocationScoped() {
        final var first = new AtomicInteger();
        final var second = new AtomicInteger();
        final BiConsumer<List<Element>, List<SourceSpan>> firstReport = (elements, spans) -> first.incrementAndGet();
        final BiConsumer<List<Element>, List<SourceSpan>> secondReport = (elements, spans) -> second.incrementAndGet();
        final var original = context().projection(false, firstReport);
        final var repeated = original.projection(false, firstReport);
        final var replaced = repeated.projection(false, secondReport);
        repeated.blocks().report().accept(List.of(), List.of());
        replaced.blocks().report().accept(List.of(), List.of());
        assertEquals(1, first.get());
        assertEquals(1, second.get());
        assertEquals(original, repeated);
        assertEquals(original, replaced.projection(false, firstReport));
    }

    private ParsingContext context() {
        return ParsingContext.blocks(Path.of("source.adoc"), new Reader(List.of("body")),
                line -> !line.isBlank(), null, null, Map.of("example", "value"),
                true, false, true, false, true, true, true, null, null);
    }
}

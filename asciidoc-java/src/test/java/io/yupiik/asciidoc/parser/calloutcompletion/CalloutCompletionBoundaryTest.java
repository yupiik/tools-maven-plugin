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
package io.yupiik.asciidoc.parser.calloutcompletion;

import io.yupiik.asciidoc.model.CallOut;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.block.CalloutParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** B10 boundaries, not an assertion that the host retains duplicate source descriptions. */
class CalloutCompletionBoundaryTest {
    private static final String SOURCE = "----\nx <1>\n----\n<1> first\n<1> second";

    @Test
    void lexicalParserKeepsTheDuplicateNumbersAndBothDescriptionStrings() {
        final var parser = new CalloutParser();
        assertEquals(new CalloutParser.Item("1", "first"), parser.item("<1> first"));
        assertEquals(new CalloutParser.Item("1", "second"), parser.item("<1> second"));
        assertEquals(new CalloutParser.Content("x\n", List.of(List.of(1)), List.of(List.of(false))), parser.parse("x <1>\n"));
    }

    @Test
    void publicModelRetainsTwoDistinctDescriptionsWithoutFabricatedNumbers() {
        final var first = new CallOut(1, text("first"));
        final var second = new CallOut(1, text("second"));
        final var code = new Code("x\n", Map.of(), false, List.of(List.of(first, second)));
        assertEquals(List.of(List.of(first, second)), code.lineCallOuts());
        assertEquals(List.of(first, second), code.callOuts());
        assertSame(first, code.callOuts().get(0));
        assertSame(second, code.callOuts().get(1));
    }

    @Test
    void listenerSeesBothDescriptionIdentitiesAndTheReturnedCodeOnce() {
        for (final var ignore : List.of(false, true)) {
            final var elements = new ArrayList<Element>();
            final var spans = new ArrayList<SourceSpan>();
            final var document = new Parser(ignore ? Map.of("callout-mismatch", "ignore") : Map.of())
                    .parse(SOURCE, new Parser.ParserContext((ref, charset) -> Optional.empty(),
                            (element, span) -> { elements.add(element); spans.add(span); }));
            final var code = assertInstanceOf(Code.class, document.body().children().get(0));
            final var descriptions = elements.stream().filter(Text.class::isInstance).map(Text.class::cast).toList();
            assertEquals(List.of(text("first"), text("second")), descriptions);
            assertNotSame(descriptions.get(0), descriptions.get(1));
            assertEquals(1, elements.stream().filter(e -> e == code).count());
            assertSame(descriptions.get(0), code.callOuts().get(0).text());
            final var codeSpan = spans.get(elements.indexOf(code));
            assertEquals(new SourceSpan(null, 1, 5, SOURCE), codeSpan);
            // Deliberately do not bless a lost second description or synthetic description coordinates.
        }
    }

    @Test
    void strictUnmatchedPolicyStillRejectsBothDirections() {
        for (final var source : List.of("----\nx <1>\n----\n<2> other", "----\nx <1> <2>\n----\n<1> first")) {
            final var failure = assertThrows(IllegalStateException.class, () -> parse(source, false));
            assertInstanceOf(IllegalArgumentException.class, failure.getCause());
            assertTrue(failure.getCause().getMessage().startsWith("Invalid callout references"));
        }
    }

    @Test
    void ignoreUnmatchedPolicyStillDropsOnlyUnmatchedReferencesAndItems() {
        final var disjoint = parse("----\nx <1>\n----\n<2> other", true);
        assertEquals(List.of(List.of()), disjoint.lineCallOuts());
        assertTrue(disjoint.callOuts().isEmpty());
        final var partial = parse("----\nx <1> <2>\n----\n<1> first", true);
        assertEquals(List.of(new CallOut(1, text("first"))), partial.callOuts());
        assertEquals(List.of(partial.callOuts()), partial.lineCallOuts());
        assertFalse(partial.value().contains("<2>"));
    }

    private Code parse(final String source, final boolean ignore) {
        return (Code) new Parser(ignore ? Map.of("callout-mismatch", "ignore") : Map.of())
                .parse(source, new Parser.ParserContext((ref, charset) -> Optional.empty())).body().children().get(0);
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }
}

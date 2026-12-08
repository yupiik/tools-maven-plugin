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
package io.yupiik.asciidoc.parser.performancehotspots;

import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram.Edge;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram.Event;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram.Leaf;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram.Source;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.fail;

class RetainedReferenceRunsTest {
    @Test
    void preservesSourceRunsAndZeroWidthEdgesWithoutReferences() {
        final var program = new NormalSubstitutionProgram("", Map.of(), Map.of(), List.of(), new TextScanner(), null, false, Map.of());
        final var random = new Random(20261205L);
        final var fragments = new String[]{"", "alpha", "&lt;", "&lt;&lt;unclosed", "\n", null};
        final var leaf = new Leaf(new Text(List.of(), "barrier", Map.of()));
        final var open = new Edge(List.of(Text.Style.BOLD), Map.of("role", "red"), false, true);
        final var close = new Edge(List.of(Text.Style.BOLD), Map.of("role", "red"), false, false);
        for (int test = 0; test < 2000; test++) {
            final var events = new ArrayList<Event>();
            final var expected = new ArrayList<Event>();
            final var pending = new StringBuilder();
            for (int i = 0, size = random.nextInt(20); i < size; i++) {
                switch (random.nextInt(5)) {
                    case 0, 1, 2 -> {
                        final var value = fragments[random.nextInt(fragments.length)];
                        events.add(new Source(value));
                        pending.append(value);
                    }
                    case 3 -> {
                        final var edge = random.nextBoolean() ? open : close;
                        events.add(edge);
                        expected.add(new Source(pending.toString()));
                        pending.setLength(0);
                        expected.add(edge);
                    }
                    default -> {
                        events.add(leaf);
                        expected.add(new Source(pending.toString()));
                        pending.setLength(0);
                        expected.add(leaf);
                    }
                }
            }
            expected.add(new Source(pending.toString()));
            program.completeEncodedReferences(events, edge -> {
                fail("No complete reference should consume an edge");
                return "";
            }, anchor -> {
                fail("No complete reference should invoke reference rendering");
                return null;
            }, null);
            assertEquals(expected, events, "case " + test);
        }
    }

    @Test
    void retainsTheExistingSourceStringForASingleRun() {
        final var program = new NormalSubstitutionProgram("", Map.of(), Map.of(), List.of(), new TextScanner(), null, false, Map.of());
        final var value = new String(new char[]{'a', 'b', 'c'});
        final var events = new ArrayList<Event>(List.of(new Source(value)));
        program.completeEncodedReferences(events, edge -> "", anchor -> null, null);
        assertEquals(List.of(new Source("abc")), events);
        assertSame(value, ((Source) events.get(0)).value());
    }
}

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
package io.yupiik.asciidoc.parser.finalacceptance;

import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.engine.BlockEngine;
import io.yupiik.asciidoc.parser.internal.IncludeConfiguration;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.preprocessor.ConditionalParser;
import io.yupiik.asciidoc.parser.preprocessor.IncludeParser;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import org.junit.jupiter.api.Test;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** B14 Java compatibility characterization ONLY, not Ruby newline equivalence.
 * Raw insertion appends a newline. Strict rendered Ruby differences remain external.
 */
class BoundedLegacyIncludeAcceptanceTest {
    @Test
    void rawLegacyInsertionRoutesRetainTheirAuthoredTerminalBlankAndResolveExactlyOnce() {
        for (final boolean broad : List.of(false, true)) {
            for (final boolean blank : List.of(false, true)) {
                for (int route = 0; route < 3; route++) {
                    final var scanner = new TextScanner();
                    final var sibling = new ParserSibling(Map.of(), scanner);
                    final var options = new OptionsParser(scanner);
                    final var warnings = new ArrayList<String>();
                    final var includes = new IncludeParser(scanner, sibling, options, new IncludeConfiguration(Map.of()),
                            new ConditionalParser(scanner, sibling, Map.of(), warnings::add), Map.of(), warnings::add, broad,
                            new BlockEngine(scanner, sibling, options, Map.of(), warnings::add, broad));
                    final var calls = new ArrayList<String>();
                    final RelativeContentResolver resolver = (parent, ref, charset) -> {
                        calls.add(ref);
                        return Optional.of(new RelativeContentResolver.Resolved(Path.of("virtual", "part.adoc"),
                                blank ? List.of("one", "two", "") : List.of("one", "two")));
                    };
                    final var state = new IncludeState(0, true);
                    final var macro = new Macro("include", "part.adoc", Map.of(), false);
                    final var actual = switch (route) {
                        case 0 -> includes.doInclude(null, macro, resolver, state, Map.of(), false);
                        case 1 -> includes.doInclude(null, macro, resolver, state, Map.of(), false, new Reader(List.of("include::part.adoc[]")));
                        default -> includes.handleIncludes(null, "include::part.adoc[]\n", resolver, state, Map.of(), false);
                    };
                    assertEquals(List.of(new Text(List.of(), blank ? "one\ntwo\n\n" : "one\ntwo\n", Map.of())), actual);
                    assertEquals(List.of("part.adoc"), calls);
                    assertEquals(List.of(), warnings);
                }
            }
        }
    }
}

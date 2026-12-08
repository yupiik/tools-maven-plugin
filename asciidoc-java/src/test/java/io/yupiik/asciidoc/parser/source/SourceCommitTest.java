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
package io.yupiik.asciidoc.parser.source;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceCommitTest {
    @Test
    void speculativeHeaderAndConditionalPassesPublishOnlyFinalBodyIdentities() {
        final var events = new IdentityHashMap<Element, SourceSpan>();
        final var document = new Parser().parse("= Title\n:v: value\n\nifdef::v[]\nfirst {v}\nendif::[]\n\nlast\n",
                new Parser.ParserContext(null, (element, span) -> assertNull(events.put(element, span))));
        assertEquals(2, document.body().children().size());
        assertEquals(2, events.size());
        assertEquals(new SourceSpan(null, 5, 5, "first {v}"), events.get(document.body().children().get(0)));
        assertEquals(new SourceSpan(null, 8, 8, "last"), events.get(document.body().children().get(1)));
    }

    @Test
    void headerLookaheadDoesNotResolveOrPublishAnIncludeTwiceAndParseCallsAreIsolated() {
        final var parser = new Parser();
        final var resolutions = new ArrayList<String>();
        final var included = Path.of("virtual", "part.adoc");
        final RelativeContentResolver resolver = (parent, ref, charset) -> {
            resolutions.add(ref);
            return Optional.of(new RelativeContentResolver.Resolved(included, List.of("included {v}")));
        };
        for (final var value : List.of("first", "second")) {
            final var events = new IdentityHashMap<Element, SourceSpan>();
            final var document = parser.parse("= Title\n:v: " + value + "\n\ninclude::part.adoc[]\n\nlast {v}\n",
                    new Parser.ParserContext(resolver, (element, span) -> assertNull(events.put(element, span),
                            "a retained element must only be reported once")));
            assertEquals(List.of(new Text(List.of(), "included " + value, Map.of()),
                    new Text(List.of(), "last " + value, Map.of())), document.body().children());
            // Legacy include projection reports a child-source identity and a parent include-line identity.
            // Validate physical origin reporting independently of that Parser-owned projection convention.
            assertEquals(1, events.values().stream().filter(span -> included.equals(span.file())).count());
            assertEquals(new SourceSpan(included, 1, 1, "included {v}"),
                    events.values().stream().filter(span -> included.equals(span.file())).findFirst().orElseThrow());
            for (final var retained : document.body().children()) {
                assertTrue(events.containsKey(retained));
            }
            assertEquals(new SourceSpan(null, 6, 6, "last {v}"), events.get(document.body().children().get(1)));
        }
        assertEquals(List.of("part.adoc", "part.adoc"), resolutions);
        assertNull(parser.parse("= Next\n\nplain\n", new Parser.ParserContext(null)).header().attributes().get("v"));
    }
}

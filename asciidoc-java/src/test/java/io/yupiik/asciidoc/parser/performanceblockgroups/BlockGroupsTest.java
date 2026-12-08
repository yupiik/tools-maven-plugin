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
package io.yupiik.asciidoc.parser.performanceblockgroups;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BlockGroupsTest {
    @Test
    void rootBlocksBeforeAndAfterAnIncludedFragmentKeepTheirOrderAndEnvelope() {
        final var calls = new ArrayList<String>();
        final var parser = new Parser();
        final var context = new Parser.ParserContext((ref, charset) -> {
            calls.add(ref);
            return Optional.of(List.of("inside", "", "next"));
        });
        final var document = parser.parse("alpha\n\nbeta\n\ninclude::part.adoc[]\n\nomega", context);
        assertEquals(List.of(text("alpha"), text("beta"), text("inside next"), text("omega")),
                document.body().children());
        assertEquals(List.of("part.adoc"), calls);
    }

    @Test
    void separateFragmentsAreNotCoalescedWithRootBlocksOrEachOther() {
        final var parser = new Parser();
        final var context = new Parser.ParserContext((ref, charset) -> Optional.of(List.of(ref, "", "tail")));
        final var document = parser.parse("include::one.adoc[]\n\nroot\n\ninclude::two.adoc[]", context);
        assertEquals(List.of(text("one.adoc tail"), text("root"), text("two.adoc tail")),
                document.body().children());
    }

    @Test
    void ordinaryScopesAndEmptyIncludesRemainIndependentAcrossReuse() {
        final var parser = new Parser();
        final var context = new Parser.ParserContext((ref, charset) -> Optional.of(List.of()));
        final var expected = List.<Element>of(text("one"), text("two"), text("three"));
        assertEquals(expected, parser.parse("one\n\ntwo\n\nthree", context).body().children());
        assertEquals(expected, parser.parse("one\n\ninclude::empty.adoc[]\n\ntwo\n\nthree", context).body().children());
        assertEquals(expected, parser.parse("one\n\ntwo\n\nthree", context).body().children());
    }

    private static Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }
}

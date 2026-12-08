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
package io.yupiik.asciidoc.parser.performancecodecontent;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.parser.Parser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

public class CodeContentAssemblyTest {
    @Test
    void plainAndEmptyCodeKeepExactTrailingLineFeeds() {
        final var parser = new Parser();
        for (final var value : List.of("", "alpha\n", "alpha\n\n", "<xml> & \"quotes\"\n", "\u6771\u4eac\n")) {
            final var document = parser.parse("[source,text]\n----\n" + value + "----\n", new Parser.ParserContext(null));
            final var code = (Code) document.body().children().get(0);
            assertEquals(value, code.value());
            assertEquals("text", code.options().get("language"));
            assertEquals(List.of(), code.lineCallOuts());
        }
    }

    @Test
    void includeAssemblyPreservesEveryFragmentAndResolutionOrder() {
        final var paths = new ArrayList<String>();
        final var document = new Parser().parse("[source,text]\n----\nbefore\ninclude::first.txt[]\nbetween\ninclude::second.txt[]\nafter\n----\n",
                new Parser.ParserContext((path, charset) -> {
                    paths.add(path);
                    return Optional.of(List.of(path.equals("first.txt") ? "first" : "second"));
                }));
        final var code = (Code) document.body().children().get(0);
        assertEquals("before\nfirst\nbetween\nsecond\nafter\n", code.value());
        assertEquals(List.of("first.txt", "second.txt"), paths);
    }

    @Test
    void escapedIncludeStaysLiteralWithoutCallingResolver() {
        final var paths = new ArrayList<String>();
        final var document = new Parser().parse("----\n\\include::sample.txt[]\n----\n",
                new Parser.ParserContext((path, charset) -> {
                    paths.add(path);
                    return Optional.empty();
                }));
        assertEquals("include::sample.txt[]\n", ((Code) document.body().children().get(0)).value());
        assertEquals(List.of(), paths);
    }
}

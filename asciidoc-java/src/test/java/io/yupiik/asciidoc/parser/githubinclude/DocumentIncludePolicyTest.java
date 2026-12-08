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
package io.yupiik.asciidoc.parser.githubinclude;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class DocumentIncludePolicyTest {
    @Test
    void bodyCannotWidenOrNarrowConstructorAllowlist() {
        for (final boolean subclass : List.of(false, true)) {
            for (final var value : List.of("java", "*", "", "adoc")) {
                final var calls = new ArrayList<String>();
                final var body = parser(subclass, Map.of("include-extensions", "adoc")).parseBody(
                        ":include-extensions: " + value + "\n\ninclude::s.java[]\n\ninclude::s.adoc[]\n\n:include-extensions!:\n\ninclude::s.java[]",
                        new Parser.ParserContext((ref, charset) -> {
                            calls.add(ref);
                            return Optional.of(List.of("allowed"));
                        }));
                assertEquals(List.of(text("include::s.java[]"), text("allowed"), text("include::s.java[]")), body.children());
                assertEquals(List.of("s.adoc"), calls);
            }
        }
    }

    @Test
    void headerCannotWidenConstructorAllowlistAndParserReuseDoesNotLeakPolicy() {
        final var calls = new ArrayList<String>();
        final var parser = new Parser(Map.of("include-extensions", "adoc"));
        final var context = new Parser.ParserContext((ref, charset) -> {
            calls.add(ref);
            return Optional.of(List.of("unexpected"));
        });
        for (final var header : List.of(":include-extensions: java", ":include-extensions: *", ":include-extensions!:", "")) {
            final var document = parser.parse("= Title\n" + header + "\n\ninclude::s.java[]", context);
            assertEquals(List.of(text("include::s.java[]")), document.body().children());
        }
        assertEquals(List.of(), calls);
    }

    @Test
    void includedAssignmentsCannotChangeNestedOrFollowingPolicy() {
        for (final var prefix : List.of("= Title\n", "= Title\n\n")) {
            final var calls = new ArrayList<String>();
            final var document = new Parser(Map.of("include-extensions", "adoc", "include-extension-adoc-maxdepth", "2"))
                    .parse(prefix + "include::policy.adoc[]\n\ninclude::s.java[]", new Parser.ParserContext((ref, charset) -> {
                        calls.add(ref);
                        return Optional.of(switch (ref) {
                            case "policy.adoc" -> List.of(":include-extensions: *", ":include-extension-adoc-maxdepth: -1", "",
                                    "include::s.java[]", "", "include::child.adoc[]");
                            case "child.adoc" -> List.of("include::never.adoc[]");
                            default -> throw new AssertionError("Blocked target resolved: " + ref);
                        });
                    }));
            assertEquals(List.of("policy.adoc", "child.adoc"), calls);
            assertEquals(List.of(text("include::s.java[] include::never.adoc[]"), text("include::s.java[]")),
                    document.body().children());
        }
    }

    @Test
    void documentDepthAssignmentsAndUnsetsCannotOverrideConstructor() {
        for (final boolean subclass : List.of(false, true)) {
            for (final var key : List.of("include-extension-maxdepth", "include-extension-java-maxdepth")) {
                for (final var value : List.of("-1", "0", "2048", "invalid", "")) {
                    final var calls = new ArrayList<String>();
                    final var body = parser(subclass, Map.of(key, "1")).parseBody(
                            ":" + key + ": " + value + "\n\ninclude::s.java[]\n\n:" + key + "!:\n\ninclude::s.java[]",
                            new Parser.ParserContext((ref, charset) -> {
                                calls.add(ref);
                                assertEquals("s.java", ref);
                                return Optional.of(List.of("j", "include::never.adoc[]"));
                            }));
                    assertEquals(List.of(text("j\ninclude::never.adoc[]"), text("j\ninclude::never.adoc[]")), body.children());
                    assertEquals(List.of("s.java", "s.java"), calls);
                }
            }
        }
    }

    @Test
    void listingCannotWidenConstructorAllowlist() {
        for (final boolean subclass : List.of(false, true)) {
            final var calls = new ArrayList<String>();
            final var body = parser(subclass, Map.of("include-extensions", "adoc")).parseBody("""
                    :include-extensions: *

                    [source,java]
                    ----
                    include::s.java[]
                    ----
                    """, new Parser.ParserContext((ref, charset) -> {
                calls.add(ref);
                throw new AssertionError("Blocked listing target resolved: " + ref);
            }));
            assertEquals("include::s.java[]\n", assertInstanceOf(Code.class, body.children().get(0)).value());
            assertEquals(List.of(), calls);
        }
    }

    @Test
    void listingUsesConstructorSpecificDepthAndPreservesNestedDirective() {
        for (final boolean subclass : List.of(false, true)) {
            final var calls = new ArrayList<String>();
            final var body = parser(subclass, Map.of("include-extension-adoctxt-maxdepth", "1")).parseBody("""
                    :include-extension-adoctxt-maxdepth: -1

                    [source,asciidoc]
                    ----
                    include::sample.adoctxt[]
                    ----
                    """, new Parser.ParserContext((ref, charset) -> {
                calls.add(ref);
                assertEquals("sample.adoctxt", ref);
                return Optional.of(List.of("= Sample", "include::Missing.java[tag=x]"));
            }));
            assertEquals("= Sample\ninclude::Missing.java[tag=x]\n", assertInstanceOf(Code.class, body.children().get(0)).value());
            assertEquals(List.of("sample.adoctxt"), calls);
        }
    }

    @Test
    @Timeout(10)
    void recursiveIncludesDefaultTo64DespiteDocumentRequestForUnlimitedDepth() {
        for (final boolean subclass : List.of(false, true)) {
            final var calls = new ArrayList<String>();
            final var body = parser(subclass, Map.of()).parseBody(":include-extension-maxdepth: -1\n\ninclude::cycle.adoc[]",
                    new Parser.ParserContext((ref, charset) -> {
                        calls.add(ref);
                        if (calls.size() > 64) {
                            throw new AssertionError("Default depth exceeded");
                        }
                        return Optional.of(List.of("include::cycle.adoc[]"));
                    }));
            assertEquals(64, calls.size());
            assertEquals(List.of(text("include::cycle.adoc[]")), body.children());
        }
    }

    @Test
    @Timeout(10)
    void explicitConstructorDepthCanExceedDefaultOrDisableLimit() {
        for (final var limit : List.of("128", "0", "-1")) {
            final var calls = new ArrayList<String>();
            final var body = new Parser(Map.of("include-extension-maxdepth", limit)).parseBody("include::cycle.adoc[]",
                    new Parser.ParserContext((ref, charset) -> {
                        calls.add(ref);
                        return Optional.of(List.of(calls.size() < 100 ? "include::cycle.adoc[]" : "done"));
                    }));
            assertEquals(100, calls.size());
            assertEquals(List.of(text("done")), body.children());
        }
    }

    private Parser parser(final boolean subclass, final Map<String, String> attributes) {
        return subclass ? new Parser(attributes) { } : new Parser(attributes);
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }
}

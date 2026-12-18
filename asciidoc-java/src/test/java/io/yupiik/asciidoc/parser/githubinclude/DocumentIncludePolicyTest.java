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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DocumentIncludePolicyTest {
    @Test
    void headerAllowlistComesBeforeConstructorAllowlistAndBodyAssignmentsDoNotChangeIt() {
        // value in the header -> the targets read; the policy is resolved once, so the unset in the body changes nothing
        final var expected = Map.of(
                "java", List.of("s.java", "s.java"),
                "*", List.of("s.java", "s.adoc", "s.java"),
                "", List.of("s.java", "s.adoc", "s.java"),
                "adoc", List.of("s.adoc"));
        for (final boolean subclass : List.of(false, true)) {
            for (final var entry : expected.entrySet()) {
                final var calls = new ArrayList<String>();
                final var body = parser(subclass, Map.of("include-extensions", "adoc")).parse(
                        "= Title\n:include-extensions: " + entry.getKey() + "\n\ninclude::s.java[]\n\ninclude::s.adoc[]\n\n:include-extensions!:\n\ninclude::s.java[]",
                        new Parser.ParserContext((ref, charset) -> {
                            calls.add(ref);
                            return Optional.of(List.of("allowed"));
                        })).body();
                final boolean java = entry.getValue().contains("s.java");
                final boolean adoc = entry.getValue().contains("s.adoc");
                assertEquals(
                        List.of(
                                java ? text("allowed") : text("include::s.java[]"),
                                adoc ? text("allowed") : text("include::s.adoc[]"),
                                java ? text("allowed") : text("include::s.java[]")),
                        body.children(), entry.getKey());
                assertEquals(entry.getValue(), calls, entry.getKey());
            }
        }
    }

    @Test
    void bodyAssignmentsCannotWidenOrNarrowTheConstructorAllowlist() {
        for (final boolean subclass : List.of(false, true)) {
            for (final var value : List.of("java", "*", "", "adoc")) {
                final var calls = new ArrayList<String>();
                final var body = parser(subclass, Map.of("include-extensions", "adoc")).parseBody(
                        ":include-extensions: " + value + "\n\ninclude::s.java[]\n\ninclude::s.adoc[]\n\n:include-extensions!:\n\ninclude::s.java[]",
                        new Parser.ParserContext((ref, charset) -> {
                            calls.add(ref);
                            return Optional.of(List.of("allowed"));
                        }));
                assertEquals(List.of(text("include::s.java[]"), text("allowed"), text("include::s.java[]")), body.children(), value);
                assertEquals(List.of("s.adoc"), calls, value);
            }
        }
    }

    @Test
    void headerAllowlistAndParserReuseDoesNotLeakIt() {
        final var calls = new ArrayList<String>();
        final var parser = new Parser(Map.of("include-extensions", "adoc"));
        final var context = new Parser.ParserContext((ref, charset) -> {
            calls.add(ref);
            return Optional.of(List.of("included"));
        });
        for (final var header : List.of(":include-extensions: java", ":include-extensions: *", ":include-extensions!:", "")) {
            final var document = parser.parse("= Title\n" + header + "\n\ninclude::s.java[]", context);
            assertEquals(List.of(header.endsWith("java") || header.endsWith("*") ? text("included") : text("include::s.java[]")),
                    document.body().children(), header);
        }
        assertEquals(List.of("s.java", "s.java"), calls);
    }

    @Test
    void bodyIncludedAssignmentsCannotChangeNestedOrFollowingPolicy() {
        for (final var prefix : List.of("= Title\n\n")) {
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
    void assignmentsOfAnIncludeOfTheHeaderAreHeaderAttributes() {
        final var calls = new ArrayList<String>();
        final var document = new Parser(Map.of("include-extensions", "adoc"))
                .parse("= Title\ninclude::policy.adoc[]\n\ninclude::s.java[]", new Parser.ParserContext((ref, charset) -> {
                    calls.add(ref);
                    return Optional.of("policy.adoc".equals(ref) ? List.of(":include-extensions: *") : List.of("j"));
                }));
        assertEquals(List.of("policy.adoc", "s.java"), calls);
        assertEquals(List.of(text("j")), document.body().children());
    }

    @Test
    void headerDepthComesBeforeConstructorAndBodyAssignmentsDoNotChangeIt() {
        for (final boolean subclass : List.of(false, true)) {
            for (final var key : List.of("include-extension-maxdepth", "include-extension-java-maxdepth")) {
                // value in the header -> whether the include line of s.java is read, for both lines, the unset changes nothing
                for (final var entry : Map.of("-1", true, "0", true, "2048", true, "", false).entrySet()) {
                    final var calls = new ArrayList<String>();
                    final var body = parser(subclass, Map.of(key, "1")).parse(
                            "= Title\n:" + key + ": " + entry.getKey() + "\n\ninclude::s.java[]\n\n:" + key + "!:\n\ninclude::s.java[]",
                            new Parser.ParserContext((ref, charset) -> {
                                calls.add(ref);
                                return Optional.of("s.java".equals(ref) ? List.of("j", "include::never.adoc[]") : List.of("n"));
                            })).body();
                    final boolean read = entry.getValue();
                    assertEquals(
                            List.of(read ? text("j\nn") : text("j\ninclude::never.adoc[]"), read ? text("j\nn") : text("j\ninclude::never.adoc[]")),
                            body.children(), key + "=" + entry.getKey());
                    assertEquals(read ? List.of("s.java", "never.adoc", "s.java", "never.adoc") : List.of("s.java", "s.java"), calls);
                }
                final var error = assertThrows(IllegalStateException.class, () -> parser(subclass, Map.of(key, "1")).parse(
                        "= Title\n:" + key + ": invalid\n\ninclude::s.java[]", new Parser.ParserContext((ref, charset) -> Optional.of(List.of("j")))));
                assertInstanceOf(NumberFormatException.class, error.getCause());
                assertTrue(error.getCause().getMessage().contains(key), error.getCause()::getMessage);
            }
        }
    }

    @Test
    void bodyDepthAssignmentsCannotOverrideConstructor() {
        for (final boolean subclass : List.of(false, true)) {
            for (final var key : List.of("include-extension-maxdepth", "include-extension-java-maxdepth")) {
                final var calls = new ArrayList<String>();
                final var body = parser(subclass, Map.of(key, "1")).parseBody(
                        ":" + key + ": -1\n\ninclude::s.java[]\n\n:" + key + "!:\n\ninclude::s.java[]",
                        new Parser.ParserContext((ref, charset) -> {
                            calls.add(ref);
                            return Optional.of(List.of("j", "include::never.adoc[]"));
                        }));
                assertEquals(List.of(text("j\ninclude::never.adoc[]"), text("j\ninclude::never.adoc[]")), body.children());
                assertEquals(List.of("s.java", "s.java"), calls);
            }
        }
    }

    @Test
    void listingHeaderAllowlistComesBeforeConstructorAllowlist() {
        for (final boolean subclass : List.of(false, true)) {
            final var calls = new ArrayList<String>();
            final var body = parser(subclass, Map.of("include-extensions", "adoc")).parse("""
                    = Title
                    :include-extensions: *

                    [source,java]
                    ----
                    include::s.java[]
                    ----
                    """, new Parser.ParserContext((ref, charset) -> {
                calls.add(ref);
                return Optional.of(List.of("j"));
            })).body();
            assertEquals("j\n", assertInstanceOf(Code.class, body.children().get(0)).value());
            assertEquals(List.of("s.java"), calls);
        }
    }

    @Test
    void listingHeaderDepthComesBeforeConstructorDepth() {
        for (final boolean subclass : List.of(false, true)) {
            final var calls = new ArrayList<String>();
            final var body = parser(subclass, Map.of("include-extension-adoctxt-maxdepth", "1")).parse("""
                    = Title
                    :include-extension-adoctxt-maxdepth: -1

                    [source,asciidoc]
                    ----
                    include::sample.adoctxt[]
                    ----
                    """, new Parser.ParserContext((ref, charset) -> {
                calls.add(ref);
                return Optional.of("sample.adoctxt".equals(ref) ? List.of("= Sample", "include::Missing.java[]") : List.of("missing"));
            })).body();
            assertEquals("= Sample\nmissing\n", assertInstanceOf(Code.class, body.children().get(0)).value());
            assertEquals(List.of("sample.adoctxt", "Missing.java"), calls);
        }
    }

    @Test
    @Timeout(10)
    void headerDepthCanExceedDefault() {
        for (final boolean subclass : List.of(false, true)) {
            final var calls = new ArrayList<String>();
            final var body = parser(subclass, Map.of()).parse("= Title\n:include-extension-maxdepth: 100\n\ninclude::cycle.adoc[]",
                    new Parser.ParserContext((ref, charset) -> {
                        calls.add(ref);
                        return Optional.of(List.of(calls.size() < 100 ? "include::cycle.adoc[]" : "done"));
                    })).body();
            assertEquals(100, calls.size());
            assertEquals(List.of(text("done")), body.children());
        }
    }

    @Test
    @Timeout(10)
    void bodyDepthRequestForUnlimitedDepthKeepsTheDefault() {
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

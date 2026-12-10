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
    void bodyDocumentAllowlistComesBeforeConstructorAllowlist() {
        // value of the document -> the targets read, the constructor allowlist applies again once the attribute is unset
        final var expected = Map.of(
                "java", List.of("s.java"),
                "*", List.of("s.java", "s.adoc"),
                "", List.of("s.java", "s.adoc"),
                "adoc", List.of("s.adoc"));
        for (final boolean subclass : List.of(false, true)) {
            for (final var entry : expected.entrySet()) {
                final var calls = new ArrayList<String>();
                final var body = parser(subclass, Map.of("include-extensions", "adoc")).parseBody(
                        ":include-extensions: " + entry.getKey() + "\n\ninclude::s.java[]\n\ninclude::s.adoc[]\n\n:include-extensions!:\n\ninclude::s.java[]",
                        new Parser.ParserContext((ref, charset) -> {
                            calls.add(ref);
                            return Optional.of(List.of("allowed"));
                        }));
                assertEquals(
                        List.of(
                                entry.getValue().contains("s.java") ? text("allowed") : text("include::s.java[]"),
                                entry.getValue().contains("s.adoc") ? text("allowed") : text("include::s.adoc[]"),
                                text("include::s.java[]")),
                        body.children(), entry.getKey());
                assertEquals(entry.getValue(), calls, entry.getKey());
            }
        }
    }

    @Test
    void headerDocumentAllowlistComesBeforeConstructorAllowlistAndParserReuseDoesNotLeakIt() {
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
    void includedAssignmentsApplyToTheLinesThatFollowThem() {
        final var calls = new ArrayList<String>();
        final var document = new Parser(Map.of("include-extensions", "adoc", "include-extension-adoc-maxdepth", "2"))
                .parse("include::policy.adoc[]\n\ninclude::s.java[]", new Parser.ParserContext((ref, charset) -> {
                    calls.add(ref);
                    return Optional.of(switch (ref) {
                        case "policy.adoc" -> List.of(":include-extensions: *", ":include-extension-adoc-maxdepth: -1", "",
                                "include::s.java[]", "", "include::child.adoc[]");
                        case "child.adoc" -> List.of("include::grandchild.adoc[]");
                        case "grandchild.adoc" -> List.of("end");
                        case "s.java" -> List.of("j");
                        default -> throw new AssertionError("Unexpected target resolved: " + ref);
                    });
                }));
        // the assignments of policy.adoc allow s.java and lift the depth limit for the lines after them
        assertEquals(List.of("policy.adoc", "s.java", "child.adoc", "grandchild.adoc", "s.java"), calls);
    }

    @Test
    void documentDepthAssignmentsComeBeforeConstructorAndUnsetsGoBackToIt() {
        for (final boolean subclass : List.of(false, true)) {
            for (final var key : List.of("include-extension-maxdepth", "include-extension-java-maxdepth")) {
                // value of the document -> whether the include line of s.java is read
                for (final var entry : Map.of("-1", true, "0", true, "2048", true, "", false).entrySet()) {
                    final var calls = new ArrayList<String>();
                    final var body = parser(subclass, Map.of(key, "1")).parseBody(
                            ":" + key + ": " + entry.getKey() + "\n\ninclude::s.java[]\n\n:" + key + "!:\n\ninclude::s.java[]",
                            new Parser.ParserContext((ref, charset) -> {
                                calls.add(ref);
                                return Optional.of("s.java".equals(ref) ? List.of("j", "include::never.adoc[]") : List.of("n"));
                            }));
                    assertEquals(
                            List.of(entry.getValue() ? text("j\nn") : text("j\ninclude::never.adoc[]"), text("j\ninclude::never.adoc[]")),
                            body.children(), key + "=" + entry.getKey());
                    assertEquals(entry.getValue() ? List.of("s.java", "never.adoc", "s.java") : List.of("s.java", "s.java"), calls);
                }
                final var error = assertThrows(NumberFormatException.class, () -> parser(subclass, Map.of(key, "1")).parseBody(
                        ":" + key + ": invalid\n\ninclude::s.java[]", new Parser.ParserContext((ref, charset) -> Optional.of(List.of("j")))));
                assertTrue(error.getMessage().contains(key), error::getMessage);
            }
        }
    }

    @Test
    void listingDocumentAllowlistComesBeforeConstructorAllowlist() {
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
                return Optional.of(List.of("j"));
            }));
            assertEquals("j\n", assertInstanceOf(Code.class, body.children().get(0)).value());
            assertEquals(List.of("s.java"), calls);
        }
    }

    @Test
    void listingDocumentDepthComesBeforeConstructorDepth() {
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
                return Optional.of("sample.adoctxt".equals(ref) ? List.of("= Sample", "include::Missing.java[]") : List.of("missing"));
            }));
            assertEquals("= Sample\nmissing\n", assertInstanceOf(Code.class, body.children().get(0)).value());
            assertEquals(List.of("sample.adoctxt", "Missing.java"), calls);
        }
    }

    @Test
    @Timeout(10)
    void documentDepthCanExceedDefault() {
        for (final boolean subclass : List.of(false, true)) {
            final var calls = new ArrayList<String>();
            final var body = parser(subclass, Map.of()).parseBody(":include-extension-maxdepth: 100\n\ninclude::cycle.adoc[]",
                    new Parser.ParserContext((ref, charset) -> {
                        calls.add(ref);
                        return Optional.of(List.of(calls.size() < 100 ? "include::cycle.adoc[]" : "done"));
                    }));
            assertEquals(100, calls.size());
            assertEquals(List.of(text("done")), body.children());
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

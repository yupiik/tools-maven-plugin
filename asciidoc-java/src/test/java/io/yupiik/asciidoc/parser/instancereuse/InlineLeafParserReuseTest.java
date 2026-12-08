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
package io.yupiik.asciidoc.parser.instancereuse;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.inline.InlineParser;
import io.yupiik.asciidoc.parser.internal.IncludeConfiguration;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.PassthroughPolicy;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class InlineLeafParserReuseTest {
    @Test
    void reusedInstanceMatchesFormerConstructionAcrossFamiliesAndAttributes() {
        final var reused = new InlineLeafParser();
        final var unset = AttributeEnvironment.copyOf(Map.of("imagesdir", "old"));
        unset.remove("imagesdir");
        final var environments = List.<Map<String, String>>of(Map.of(), Map.of("imagesdir", "one"),
                Map.of("imagesdir", "two", "unstyled-hash-format", "unquoted", "inline-macro-raw-content", "raw"),
                Map.of("blank-target-macros", "custom", "imagesdir", "{base}", "base", "img"), unset);
        final var sources = List.of("plain {counter:seq} {missing}", "*bold* _em_ #hash# `code`", "[.role]#*bold*#",
                "image:a.png[alt] icon:star[]", "custom:two words[label] raw:x[ a,b=c ]",
                "link:https://example.org[\"say \\\"hi\\\"\",role=x]", "link:x[+{missing}+,role=x]",
                "+++raw+++ +literal+ pass:a[{counter:seq}]", "include::x.adoc[] ifdef::x[hidden]",
                "((visible)) (((hidden))) ((visible))", "\\{name} a---b &copy;");
        for (int repeat = 0; repeat < 3; repeat++) {
            for (final var attributes : environments) {
                for (final var source : sources) {
                    for (final var family : List.of(Family.QUOTES, Family.MACROS)) {
                        for (final var policy : PassthroughPolicy.values()) {
                            assertEquals(former(source, family, attributes, policy, null), reused.parse(source, family, attributes, policy),
                                    () -> family + ": " + policy + ": " + source + ": " + attributes);
                        }
                    }
                }
            }
        }
    }

    @Test
    void originsAndRepeatedLabelsNeverLeakIntoNextInvocation() {
        final var parser = new InlineLeafParser();
        for (final var text : List.of("link:x[+{missing}+,role=x] link:x[+{missing}+,role=y]", "*before +literal+ after*", "")) {
            final var source = InlineSource.extract(text, new TextScanner());
            for (final var family : List.of(Family.QUOTES, Family.MACROS)) {
                assertEquals(former(text, family, Map.of(), PassthroughPolicy.LITERAL, source), parser.parse(source, family, Map.of()));
                assertEquals(former(text, family, Map.of(), PassthroughPolicy.LITERAL, null),
                        parser.parse(text, family, Map.of(), PassthroughPolicy.LITERAL));
            }
        }
    }

    @Test
    void customScannerOwnsMacroOptionDispatch() {
        final var scanner = new TextScanner() {
            @Override
            public boolean containsOutsideMacrosAndPassthroughs(final String text, final String separator) {
                return false;
            }
        };
        final var parser = new InlineLeafParser(scanner);
        for (int i = 0; i < 3; i++) {
            assertEquals(new InlineParser(scanner, new ParserSibling(Map.of(), scanner), new OptionsParser(scanner),
                            new IncludeConfiguration(Map.of()), Map.of(), message -> { })
                            .parseFamily(ParsingContext.lexical("link:x[label,role=x]", Map.of()), Family.MACROS, PassthroughPolicy.LITERAL),
                    parser.parse("link:x[label,role=x]", Family.MACROS, Map.of(), PassthroughPolicy.LITERAL));
        }
    }

    @Test
    void callerMutationAndFailedSelectionDoNotPoisonNextCall() {
        final var parser = new InlineLeafParser();
        final var attributes = new HashMap<>(Map.of("imagesdir", "one"));
        final var first = parser.parse("image:a.png[]", Family.MACROS, attributes, PassthroughPolicy.LITERAL);
        attributes.put("imagesdir", "two");
        assertEquals("one", ((Macro) first.get(0)).options().get("imagesdir"));
        assertEquals("two", ((Macro) parser.parse("image:a.png[]", Family.MACROS, attributes, PassthroughPolicy.LITERAL).get(0)).options().get("imagesdir"));
        assertThrows(IllegalArgumentException.class, () -> parser.parse("bad", Family.ATTRIBUTES, attributes, PassthroughPolicy.LITERAL));
        assertEquals(former("image:a.png[]", Family.MACROS, Map.of(), PassthroughPolicy.LITERAL, null),
                parser.parse("image:a.png[]", Family.MACROS, Map.of(), PassthroughPolicy.LITERAL));
    }

    @Test
    void concurrentCallsKeepTheirOwnGrammarEnvironmentAndOrigins() throws Exception {
        final var parser = new InlineLeafParser();
        final var executor = Executors.newFixedThreadPool(4);
        try {
            final var calls = new ArrayList<Callable<Void>>();
            for (int i = 0; i < 100; i++) {
                final var attributes = Map.of("imagesdir", "dir-" + i);
                calls.add(() -> {
                    final var text = "image:a.png[] link:x[+{counter:seq}+,role=x]";
                    final var source = InlineSource.extract(text, new TextScanner());
                    assertEquals(former(text, Family.MACROS, attributes, PassthroughPolicy.LITERAL, source),
                            parser.parse(source, Family.MACROS, attributes));
                    return null;
                });
            }
            for (final var future : executor.invokeAll(calls)) {
                future.get();
            }
        } finally {
            executor.shutdownNow();
        }
    }

    private List<Element> former(final String text, final Family family, final Map<String, String> attributes,
                                 final PassthroughPolicy policy, final InlineSource origins) {
        final var scanner = new TextScanner();
        final var parser = new InlineParser(scanner, new ParserSibling(attributes, scanner), new OptionsParser(scanner),
                new IncludeConfiguration(Map.of()), attributes, message -> { });
        final var context = ParsingContext.lexical(text, attributes);
        return origins == null ? parser.parseFamily(context, family, policy) : parser.parseFamily(context, family, origins);
    }
}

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
package io.yupiik.asciidoc.parser.architecture;

import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.PassthroughPolicy;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SharedParsingContextTest {
    private final InlineLeafParser leafParser = new InlineLeafParser();
    @Test
    void lexicalScopeRejectsSourceOperations() {
        final var context = ParsingContext.lexical("include::absent.adoc[]", Map.of());
        assertFalse(context.sourceCapable());
        assertThrows(IllegalStateException.class, context::source);
        assertThrows(IllegalArgumentException.class, () -> context.withLine(null,
                new Reader(List.of("source")), "source", null, null, Map.of(), false));
    }

    @Test
    void lexicalLinkLabelsCannotResolveIncludeEvaluateConditionalOrParseBlocks() {
        final var attributes = new HashMap<>(Map.of("flag", "original"));
        for (final var label : List.of("include::absent.adoc[]", "ifdef::flag[conditional]", ":flag: changed",
                "== Not a section", "* Not a list")) {
            final var parsed = leafParser.parse("link:target[" + label + "]", Family.MACROS,
                    attributes, PassthroughPolicy.LITERAL);
            assertEquals(1, parsed.size(), label);
            final var link = assertInstanceOf(Link.class, parsed.get(0), label);
            assertEquals("target", link.url());
            assertEquals(new Text(List.of(), label, Map.of()), link.label(), label);
            assertEquals(Map.of("flag", "original"), attributes, label);
        }
        assertEquals(List.of(new Text(List.of(), "[role]\nnext", Map.of())),
                leafParser.parse("[role]\nnext", Family.MACROS, attributes, PassthroughPolicy.LITERAL));
    }

    @Test
    void deferredSelectionsAndAttributeEnvironmentsStayIsolatedAcrossConcurrentFacadeReuse() throws Exception {
        final var parser = new Parser();
        final var pool = Executors.newFixedThreadPool(4);
        try {
            final var jobs = new ArrayList<Callable<String>>();
            for (int i = 0; i < 48; i++) {
                final int id = i;
                jobs.add(() -> {
                    final var selected = id % 2 == 0;
                    final var document = parser.parse("= Example\n:imagesdir: dir-" + id + "\n\n" +
                            (selected ? "[subs=\"-macros\"]\n" : "") + "{late}", new Parser.ParserContext(null));
                    // Parse another scope before evaluating the first one's renderer-only value.
                    parser.parseBody(":imagesdir: unrelated\n\n[subs=\"-macros\"]\nignored", new Parser.ParserContext(null));
                    final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                            .setAttributes(Map.of("late", "image:pic.png[alt] link:target[label] *bold*")));
                    renderer.visit(document);
                    final var html = renderer.result();
                    assertTrue(html.contains("*bold*"), html);
                    if (selected) {
                        assertTrue(html.contains("image:pic.png[alt] link:target[label]"), html);
                        assertFalse(html.contains("<img"), html);
                        assertFalse(html.contains("href=\"target\""), html);
                    } else {
                        assertTrue(html.contains("src=\"dir-" + id + "/pic.png\""), html);
                        assertTrue(html.contains("href=\"target\">label</a>"), html);
                        assertFalse(html.contains("unrelated/pic.png"), html);
                    }
                    return "scope-" + id;
                });
            }
            final var results = pool.invokeAll(jobs);
            for (int i = 0; i < results.size(); i++) {
                assertEquals("scope-" + i, results.get(i).get());
            }
        } finally {
            pool.shutdownNow();
        }
    }
}

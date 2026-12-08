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

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SourceStreamReuseTest {
    @Test
    void normalLeafInvocationsDoNotRetainAttributesOrRenderCounters() {
        final var parser = new InlineLeafParser();
        for (final var name : List.of("first", "second", "first")) {
            final var elements = parser.parseNormal("scope {name}; next {counter:n}", Map.of("name", name));
            final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                    .setAttributes(Map.of("noheader", "true", "name", name)));
            renderer.visitBody(new Body(List.of(new Paragraph(elements, Map.of()))));
            assertTrue(renderer.result().contains("scope " + name + "; next 1"), renderer.result());
        }
    }

    @Test
    void failedExpansionDoesNotRetainHeaderStateBetweenInvocations() {
        final var parser = new Parser();
        assertThrows(IllegalStateException.class, () -> parser.parse(
                "= Failed\n:which: failed\n:seq: {counter:n}\ninclude::missing.adoc[]",
                new Parser.ParserContext((target, encoding) -> Optional.empty())));
        for (int i = 0; i < 16; i++) {
            assertDocument(parser, i);
        }
    }

    @Test
    void reusedExpansionComponentsKeepConcurrentInvocationsIsolated() throws Exception {
        final var parser = new Parser();
        final var pool = Executors.newFixedThreadPool(4);
        try {
            final var tasks = IntStream.range(0, 32).<Callable<Void>>mapToObj(index -> () -> {
                assertDocument(parser, index);
                return null;
            }).toList();
            for (final var future : pool.invokeAll(tasks)) {
                future.get();
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private void assertDocument(final Parser parser, final int index) {
        final var name = "doc-" + index;
        final var requests = new ArrayList<String>();
        final var document = parser.parse("= Title\n:which: " + name +
                        "\ninclude::part-{which}.adoc[]\n\n{which} {seq}",
                new Parser.ParserContext((target, encoding) -> {
                    requests.add(target);
                    return Optional.of(List.of(":seq: {counter:n}"));
                }));
        assertEquals(List.of("part-" + name + ".adoc"), requests);
        assertEquals(name, document.header().attributes().get("which"));
        assertEquals("1", document.header().attributes().get("seq"));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        assertTrue(renderer.result().contains("<p>" + name + " 1</p>"), renderer.result());
    }
}

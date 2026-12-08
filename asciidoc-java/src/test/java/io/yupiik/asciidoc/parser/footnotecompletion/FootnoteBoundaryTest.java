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
package io.yupiik.asciidoc.parser.footnotecompletion;

import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FootnoteBoundaryTest {
    @Test
    void namedUrlOwnsItsBracketAndDoesNotLeakTheNoteSuffix() {
        final var document = new Parser().parse("Text footnote:n[See https://x.test[X].] again footnote:n[].",
                new Parser.ParserContext((ref, charset) -> Optional.empty()));
        final var paragraph = (Paragraph) document.body().children().get(0);
        assertEquals(List.of(text("Text "), new Macro("footnote", "n", Map.of("", "See https://x.test[X]."), true),
                text(" again "), new Macro("footnote", "n", Map.of(), true), text(".")), paragraph.children());
    }

    @Test
    void renderingDoesNotInventSourceCallbacksOrResolveNoteTextAsADocument() {
        final var callbacks = new ArrayList<String>();
        final var resolutions = new ArrayList<String>();
        final var document = new Parser().parse("Text footnote:n[See https://x.test[X].] again footnote:n[].",
                new Parser.ParserContext((ref, charset) -> {
                    resolutions.add(ref);
                    return Optional.empty();
                }, (element, span) -> callbacks.add(element.type() + ":" + span)));
        final var before = List.copyOf(callbacks);
        final var ast = document.toString();
        final var html = new AsciidoctorLikeHtmlRenderer();
        html.visit(document);
        final var markdown = new GithubFlavoredMarkdownRenderer();
        markdown.visit(document);
        assertEquals(before, callbacks);
        assertEquals(1, callbacks.size());
        assertEquals(List.of(), resolutions);
        assertEquals(ast, document.toString());
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }
}

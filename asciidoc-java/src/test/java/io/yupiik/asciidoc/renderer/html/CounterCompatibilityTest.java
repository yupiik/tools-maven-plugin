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
package io.yupiik.asciidoc.renderer.html;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.parser.Parser;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Counter expectations independently captured with Ruby Asciidoctor 2.0.26. */
class CounterCompatibilityTest {
    @Test
    void counter2IsSilentButIncrementsTheSharedCounter() {
        assertEquals("Before after 2.", paragraph("Before {counter2:num}after {counter:num}."));
        assertEquals("Start middle end 7.", paragraph("Start {counter2:num:5}middle {counter2:num}end {counter:num}."));
    }

    @Test
    void silentCounterParagraphAndFollowingValueArePreserved() {
        assertEquals("""
                <div class="paragraph">
                 <p></p>
                 </div>
                 <div class="paragraph">
                 <p>Next 6.</p>
                 </div>""", render(parse("{counter2:num:5}\n\nNext {counter:num}.")).strip());
    }

    @Test
    void renderingTheSameModelWithFreshRenderersDoesNotShareCounters() {
        final var document = parse("Before {counter2:num}after {counter:num}.");
        assertEquals(render(document), render(document));
        assertEquals("Before after 2.", paragraph("Before {counter2:num}after {counter:num}."));
    }

    private String paragraph(final String source) {
        final var html = render(parse(source));
        return html.substring(html.indexOf("<p>") + 3, html.indexOf("</p>"));
    }

    private Document parse(final String source) {
        return new Parser().parse(source, new Parser.ParserContext((ref, charset) -> Optional.empty()));
    }

    private String render(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }
}

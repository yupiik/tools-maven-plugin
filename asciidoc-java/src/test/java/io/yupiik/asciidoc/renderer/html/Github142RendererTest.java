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

import io.yupiik.asciidoc.model.OpenBlock;
import io.yupiik.asciidoc.parser.Parser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Renderer-owned issue #142 caption contracts, independently checked with Ruby Asciidoctor 2.0.26. */
class Github142RendererTest {
    @Test
    void imageCaptionsFollowContentAndOnlyTitledImagesAdvanceTheCounter() {
        assertRenderingContent("""
                .A *picture*
                image::a.png[A]

                image::b.png[B]

                .Second
                image::c.png[C]
                """, """
                 <div class="imageblock">
                 <div class="content">
                 <img src="a.png" alt="A">
                 </div>
                <div class="title">Figure 1. A <strong>picture</strong></div>
                 </div>
                 <div class="imageblock">
                 <div class="content">
                 <img src="b.png" alt="B">
                 </div>
                 </div>
                 <div class="imageblock">
                 <div class="content">
                 <img src="c.png" alt="C">
                 </div>
                <div class="title">Figure 2. Second</div>
                 </div>
                """);
    }

    @Test
    void explicitImageCaptionDoesNotConsumeAnAutomaticNumber() {
        assertRenderingContent("""
                :figure-caption: Art

                [caption=""]
                .Unnumbered
                image::a.png[A]

                [caption="Special: "]
                .Custom
                image::b.png[B]

                .Automatic
                image::c.png[C]
                """, """
                 <div class="imageblock">
                 <div class="content">
                 <img src="a.png" alt="A">
                 </div>
                <div class="title">Unnumbered</div>
                 </div>
                 <div class="imageblock">
                 <div class="content">
                 <img src="b.png" alt="B">
                 </div>
                <div class="title">Special: Custom</div>
                 </div>
                 <div class="imageblock">
                 <div class="content">
                 <img src="c.png" alt="C">
                 </div>
                <div class="title">Art 1. Automatic</div>
                 </div>
                """);
    }

    @Test
    void exampleCaptionsNumberOnlyTitledBlocks() {
        // Empty public AST blocks isolate captions from parser-owned paragraph retention.
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration());
        renderer.visitElement(example(Map.of("", "example", "title", "First *example*")));
        renderer.visitElement(example(Map.of("", "example")));
        renderer.visitElement(example(Map.of("", "example", "title", "Second")));
        assertEquals("""
                 <div class="exampleblock">
                  <div class="title">Example 1. First <strong>example</strong></div>
                  <div class="content">
                  </div>
                 </div>
                 <div class="exampleblock">
                  <div class="content">
                  </div>
                 </div>
                 <div class="exampleblock">
                  <div class="title">Example 2. Second</div>
                  <div class="content">
                  </div>
                 </div>
                """, renderer.result());
    }

    private OpenBlock example(final Map<String, String> options) {
        return new OpenBlock(List.of(), options);
    }

    private void assertRenderingContent(final String source, final String expected) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(new Parser().parse(source, new Parser.ParserContext((ref, charset) -> Optional.empty())));
        assertEquals(expected, renderer.result());
    }
}

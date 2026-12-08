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

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CodeEscapeChunkPreservationTest {
    @Test
    void quotedCodeKeepsLiteralQuotesAndOriginalEscapeHookChunks() {
        final var value = "\"<x>\"\" &quot;\"";
        final var renderer = new ChunkRenderer();
        renderer.visitCodeText(value);
        assertEquals("<code>\"&lt;x&gt;\"\" &quot;\"</code>", renderer.result());
        assertEquals(List.of("", "<x>", "", " &quot;", ""), renderer.chunks);
    }

    @Test
    void plainCodeIsOneEscapeHookInvocation() {
        final var renderer = new ChunkRenderer();
        renderer.visitCodeText("plain &amp; <x>");
        assertEquals("<code>plain &amp; &lt;x&gt;</code>", renderer.result());
        assertEquals(List.of("plain &amp; <x>"), renderer.chunks);
    }

    private static final class ChunkRenderer extends AsciidoctorLikeHtmlRenderer {
        private final List<String> chunks = new ArrayList<>();

        private ChunkRenderer() {
            super(new Configuration().setAttributes(Map.of("noheader", "true")).setSkipGlobalContentWrapper(true));
        }

        private void visitCodeText(final String value) {
            // Initialize the ordinary public renderer lifecycle before exercising the protected span hook.
            visit(new Document(new Header("", List.of(), null, Map.of()), new Body(List.of())));
            chunks.clear();
            writeStyledText(new Text(List.of(), value, Map.of(InlineSource.QUOTED_CODE, "true")), true);
        }

        @Override
        protected String escape(final String value) {
            chunks.add(value);
            return super.escape(value);
        }
    }
}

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
package io.yupiik.asciidoc.renderer.fieldprogramcompletion;

import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CaptionFieldHookTest {
    private static final String SOURCE = ".Titled {counter:seq}\nimage::photo.png[]\n\n" +
            ".Other {counter:seq}\n====\nbody {counter:seq}\n====";

    @Test
    void captionFieldsKeepVirtualDispatchAndPrefixedVisibleOptions() {
        final var renderer = new HookRenderer();
        renderer.visit(new Parser().parse(SOURCE, new Parser.ParserContext(null)));
        assertOutput(renderer);
    }

    @Test
    void captionScopeIsRestoredWhenACustomHookFails() {
        final var renderer = new HookRenderer();
        renderer.fail = true;
        assertThrows(IllegalStateException.class, () -> renderer.visit(new Parser().parse(SOURCE, new Parser.ParserContext(null))));
        renderer.result(); // finish the failed output session before reusing the renderer
        renderer.titles.clear();
        renderer.visit(new Parser().parse(".Plain {counter:seq}\ntext {counter:seq}", new Parser.ParserContext(null)));
        assertEquals(List.of("Plain {counter:seq}"), renderer.titles);
        final var html = renderer.result();
        assertTrue(html.contains(">Plain 1</div>"), html);
        assertTrue(html.contains("text 2"), html);
    }

    private void assertOutput(final HookRenderer renderer) {
        assertEquals(List.of("Figure 1. Titled {counter:seq}", "Example 1. Other {counter:seq}"), renderer.titles);
        final var html = renderer.result();
        assertTrue(html.contains(">Figure 1. Titled 1</div>"), html);
        assertTrue(html.contains(">Example 1. Other 2</div>"), html);
        assertTrue(html.contains("body 3"), html);
    }

    private static final class HookRenderer extends AsciidoctorLikeHtmlRenderer {
        private final List<String> titles = new ArrayList<>();
        private boolean fail;

        private HookRenderer() {
            super(new Configuration().setAttributes(Map.of("noheader", "true")));
        }

        @Override
        protected void writeBlockTitle(final Map<String, String> options) {
            if (options.containsKey("title")) {
                titles.add(options.get("title"));
                if (fail) {
                    fail = false;
                    throw new IllegalStateException("custom title failure");
                }
            }
            super.writeBlockTitle(options);
        }
    }
}

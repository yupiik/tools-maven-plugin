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

import io.yupiik.asciidoc.model.Text;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HtmlCommonAttributesTest {
    @Test
    void dataAttributesKeepMapOrderAndSkipNullAndUnrelatedValues() {
        final var options = new LinkedHashMap<String, String>();
        options.put("role", "alpha.beta");
        options.put("data-z", "first");
        options.put("unrelated", "ignored");
        options.put("data-null", null);
        options.put("id", "sample");
        options.put("data-a", "second");
        assertEquals(" class=\"alpha beta\" id=\"sample\" data-z=\"first\" data-a=\"second\"",
                render(options, true));
    }

    @Test
    void disabledDataAttributesKeepOrdinaryAttributes() {
        assertEquals(" class=\"alpha beta\" id=\"sample\"",
                render(Map.of("role", "alpha.beta", "id", "sample", "data-value", "ignored"), false));
    }

    @Test
    void emptyDataValueIsNotMissing() {
        assertEquals(" data-empty=\"\"", render(Map.of("data-empty", ""), true));
    }

    private String render(final Map<String, String> options, final boolean data) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(
                new AsciidoctorLikeHtmlRenderer.Configuration().setSupportDataAttributes(data)) {
            @Override
            public void visitText(final Text text) {
                writeCommonAttributes(text.options(), null);
            }
        };
        renderer.visitText(new Text(List.of(), "unused", options));
        return renderer.result();
    }
}

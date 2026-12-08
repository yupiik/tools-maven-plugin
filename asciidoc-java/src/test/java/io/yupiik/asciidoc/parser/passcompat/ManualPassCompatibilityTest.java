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
package io.yupiik.asciidoc.parser.passcompat;

import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Ruby apply_subs captures exercise manual macros without the outer pass extraction grammar. */
class ManualPassCompatibilityTest {
    @ParameterizedTest(name = "{0}")
    @MethodSource("observations")
    void manualMacroNeedsNoParser(final String id, final String subs, final String source, final String expected) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of()));
        renderer.visitMacro(new Macro("pass", source, Map.of(Parser.PASS_SUBS_OPTION, subs), true));
        assertEquals(expected, renderer.result());
    }

    private static Stream<Arguments> observations() {
        return Stream.of(
                Arguments.of("comma-link", "m", "link:https://example.org[\"one, two\"]", "<a href=\"https://example.org\">\"one, two\"</a>"),
                Arguments.of("label-families", "m", "link:https://example.org[*bold* ... {name}]", "<a href=\"https://example.org\">*bold* ... {name}</a>"),
                Arguments.of("quotes", "q", "<b>*bold*</b> {name} ... https://example.org", "<b><strong>bold</strong></b> {name} ... https://example.org"),
                Arguments.of("order", "q,c", "*bold* <x>", "&lt;strong&gt;bold&lt;/strong&gt; &lt;x&gt;"),
                Arguments.of("protected", "normal", "*before +<i>raw...</i>+ after*", "<strong>before &lt;i&gt;raw...&lt;/i&gt; after</strong>"),
                Arguments.of("protected-r", "normal", "+*bold* (C) ...+ and ...", "*bold* (C) ... and &#8230;&#8203;"),
                Arguments.of("escapes", "m", "\\link:https://example.org[label]", "\\<a href=\"https://example.org\">label</a>"),
                Arguments.of("attribute", "a", "{name}", "{name}"),
                Arguments.of("line-breaks", "p", "one +\ntwo", "one<br>\ntwo"),
                Arguments.of("xref-label", "m", "xref:somewhere[*bold* ... {name}]", "<a href=\"#somewhere\">*bold* ... {name}</a>"),
                Arguments.of("xref-q-disabled", "m", "xref:somewhere[*bold*] and *ordinary*", "<a href=\"#somewhere\">*bold*</a> and *ordinary*"),
                Arguments.of("include-is-not-inline", "m", "include::missing.adoc[tags=x]", "include::missing.adoc[tags=x]"),
                Arguments.of("attributes-only-no-counter", "q", "{counter:x} *bold*", "{counter:x} <strong>bold</strong>"),
                Arguments.of("raw-literal", "", "<x>*bold* ... {name}</x>", "<x>*bold* ... {name}</x>"),
                Arguments.of("explicit-normal-no-plus", "normal", "*bold* ... <x>", "<strong>bold</strong> &#8230;&#8203; &lt;x&gt;"));
    }
}

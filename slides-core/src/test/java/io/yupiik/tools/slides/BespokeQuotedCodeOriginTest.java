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
package io.yupiik.tools.slides;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BespokeQuotedCodeOriginTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void quotedMacroKeepsCodeEnvelope(final Parser.SyntaxProfile profile) {
        assertEquals("use <code>mark</code> and <code><a href=\"https://yupiik.com\">Yupiik</a></code> to highlight key words.",
                render(profile, "use `mark` and `link:https://yupiik.com[Yupiik]` to highlight key words."));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void quotedPassChildrenKeepProtection(final Parser.SyntaxProfile profile) {
        final var examples = Map.of(
                "+<b>*x*</b>+", "&lt;b&gt;*x*&lt;/b&gt;",
                "+++<b>*x*</b>+++", "<b>*x*</b>",
                "pass:[<b>*x*</b>]", "<b>*x*</b>",
                "pass:specialcharacters[<b>*x*</b>]", "&lt;b&gt;*x*&lt;/b&gt;");
        for (final var example : examples.entrySet()) {
            for (final var delimiter : List.of("`", "``")) {
                assertEquals("before <code>" + example.getValue() + "</code> after",
                        render(profile, "before " + delimiter + example.getKey() + delimiter + " after"), example.getKey());
            }
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void quotedRolesAndStylesUseSharedEnvelopePolicy(final Parser.SyntaxProfile profile) {
        assertEquals("before <code class=\"sample\"><a href=\"https://yupiik.com\">Yupiik</a></code> after",
                render(profile, "before [.sample]`link:https://yupiik.com[Yupiik]` after"));
        assertEquals("before <code><strong>see <a href=\"https://yupiik.com\">Yupiik</a> now</strong></code> after",
                render(profile, "before `*see link:https://yupiik.com[Yupiik] now*` after"));
    }

    @Test
    void manualParagraphStillFlattensWithoutCodeOrBlockWrappers() {
        final var renderer = new BespokeSlideRenderer();
        renderer.visitParagraph(new Paragraph(List.of(
                new Text(List.of(), "see ", Map.of()),
                new Macro("link", "https://yupiik.com", Map.of("", "Yupiik"), true),
                new Text(List.of(), " now", Map.of())), Map.of("role", "sample")));
        assertEquals("see  <a href=\"https://yupiik.com\">Yupiik</a>\n now", renderer.result());
    }

    @Test
    void manualStyledParagraphAndProseStayInline() {
        final var renderer = new BespokeSlideRenderer();
        renderer.visitParagraph(new Paragraph(List.of(
                new Text(List.of(), "see ", Map.of()),
                new Macro("link", "https://yupiik.com", Map.of("", "Yupiik"), true),
                new Text(List.of(), " now...", Map.of())), Map.of("BOLD", "true")));
        assertEquals("<strong>see  <a href=\"https://yupiik.com\">Yupiik</a>\n now&hellip;&#8203;</strong>", renderer.result());
    }

    @Test
    void oldInlineCodeHookStillResolvesLinks() {
        final var renderer = new BespokeSlideRenderer();
        renderer.visitCode(new Code("link:https://yupiik.com[Yupiik] <raw>", Map.of("role", "sample"), true, List.of()));
        assertEquals("<code><a href=\"https://yupiik.com\">Yupiik</a> &lt;raw&gt;</code>", renderer.result());
    }

    private String render(final Parser.SyntaxProfile profile, final String source) {
        final var renderer = new BespokeSlideRenderer();
        renderer.visitBody(new Parser(new Parser.Configuration().setSyntaxProfile(profile))
                .parse(source, new Parser.ParserContext(null)).body());
        return renderer.result();
    }
}

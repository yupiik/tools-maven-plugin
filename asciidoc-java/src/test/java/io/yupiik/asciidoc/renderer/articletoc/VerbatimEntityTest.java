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
package io.yupiik.asciidoc.renderer.articletoc;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.html.HtmlEscaping;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VerbatimEntityTest {
    private static final String REFERENCES = "&#64;BuildStep &amp; &#x40; &copy; a < b && c > d";
    private static final String ESCAPED = "&amp;#64;BuildStep &amp;amp; &amp;#x40; &amp;copy; a &lt; b &amp;&amp; c &gt; d";

    @ParameterizedTest
    @ValueSource(strings = {"[source]\n----\n", "----\n", "....\n", "[literal]\n"})
    void nativeVerbatimDoesNotRestoreCharacterReferences(final String start) {
        final var end = start.endsWith("----\n") ? "\n----" : start.equals("....\n") ? "\n...." : "";
        assertTrue(render(start + REFERENCES + end).contains(ESCAPED));
    }

    @Test
    void indentedLiteralKeepsTheAuthoredEntitySpelling() {
        assertTrue(render(" " + REFERENCES).contains(ESCAPED));
    }

    @Test
    void sourceInsideAsciiDocCellKeepsItsOwnSpecialCharacterPhase() {
        final var html = render("[cols=a]\n|===\n|\n[source]\n----\n" + REFERENCES + "\n----\n|===");
        assertTrue(html.contains("<code>" + ESCAPED + "</code>"), html);
    }

    @Test
    void parsedCalloutDoesNotChangeTheCodeEscapingPhase() {
        final var html = render("[source]\n----\n&#64;BuildStep &amp; <1>\n----\n<1> Explanation");
        assertTrue(html.contains("<code>&amp;#64;BuildStep &amp;amp; <b class=\"conum\">(1)</b></code>"), html);
        assertTrue(html.contains("<p>Explanation</p>"), html);
    }

    @ParameterizedTest
    @ValueSource(strings = {"none", "normal"})
    void explicitSubstitutionsRemainAuthoritative(final String subs) {
        final var html = render("[source,subs=" + subs + "]\n----\n&#64;BuildStep &amp;\n----");
        assertTrue(html.contains("<code>&#64;BuildStep &amp;</code>"), html);
    }

    @Test
    void manualModelAndGenericEscaperKeepTheirEstablishedContract() {
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visitCode(new Code("&#64;BuildStep", Map.of(), true, List.of()));
        assertEquals("<code>&#64;BuildStep</code>", renderer.result());
        assertEquals("&#64;BuildStep", HtmlEscaping.INSTANCE.apply("&#64;BuildStep"));
        final var literal = new AsciidoctorLikeHtmlRenderer();
        literal.visitListing(new Listing("&#64;BuildStep", Map.of()));
        assertTrue(literal.result().contains("<pre>&#64;BuildStep</pre>"), literal.result());
    }

    @ParameterizedTest
    @ValueSource(strings = {"----", "...."})
    void markdownFencesKeepRawVerbatimRatherThanHtmlEscaping(final String delimiter) {
        final var document = new Parser().parse(delimiter + "\n" + REFERENCES + "\n" + delimiter, new Parser.ParserContext(null));
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        assertEquals("```\n" + REFERENCES + "\n```\n", renderer.result());
    }

    private String render(final String source) {
        final var document = new Parser().parse(source, new Parser.ParserContext(null));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")).setSkipGlobalContentWrapper(true));
        renderer.visit(document);
        return renderer.result();
    }
}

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

import io.yupiik.asciidoc.parser.Parser;
import org.junit.jupiter.api.Test;
import org.xml.sax.InputSource;

import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.xpath.XPathFactory;
import java.io.StringReader;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Offline regressions independently checked with the installed Ruby Asciidoctor 2.0.26 HTML5 converter. */
class Html5DefaultTest {
    @Test
    void sourceHasNoImplicitHighlighterOrSyntheticLastLine() {
        assertEquals("""
                 <div class="listingblock">
                 <div class="content">
                 <pre class="highlight"><code class="language-java" data-lang="java">code</code></pre>
                 </div>
                 </div>
                """, render("[source,java,linenums]\n----\ncode\n----", Map.of()));
    }

    @Test
    void highlightjsRequiresAnExplicitSelection() {
        assertEquals("""
                 <div class="listingblock">
                 <div class="content">
                 <pre class="highlightjs highlight"><code class="language-java hljs" data-lang="java">code</code></pre>
                 </div>
                 </div>
                """, render("[source,java]\n----\ncode\n----", Map.of("source-highlighter", "highlightjs")));
    }

    @Test
    void highlightjsAcceptsTheDottedName() {
        assertEquals(
                render("[source,java]\n----\ncode\n----", Map.of("source-highlighter", "highlightjs")),
                render("[source,java]\n----\ncode\n----", Map.of("source-highlighter", "highlight.js")));
    }

    @Test
    void listingDoesNotHaveSourceCodeClassesOrAnExtraCodeTag() {
        assertEquals("""
                 <div class="listingblock">
                 <div class="content">
                 <pre>code</pre>
                 </div>
                 </div>
                """, render("[listing]\n----\ncode\n----", Map.of()));
    }

    @Test
    void untitledFragmentWithSectionsDoesNotHaveAPreamble() {
        final var html = render("Intro\n\nMore\n\n== Section\n\nBody", Map.of());
        assertFalse(html.contains("id=\"preamble\""), html);
        assertFalse(html.contains("<p> <div"), html);
    }

    @Test
    void titledPreambleContainsEveryIntroductoryBlockAndNoSection() throws Exception {
        final var html = render("= Title\n\nIntro\n\n[source,java]\n----\ncode\n----\n\nMore\n\n== Section\n\nBody", Map.of());
        final var dom = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new InputSource(new StringReader("<root>" + html + "</root>")));
        final var xpath = XPathFactory.newInstance().newXPath();
        assertEquals("3", xpath.evaluate("count(/root/div[@id='preamble']/div[@class='sectionbody']/div)", dom));
        assertEquals("0", xpath.evaluate("count(//p/div)", dom));
        assertEquals("1", xpath.evaluate("count(/root/div[@id='preamble']/following-sibling::div[@class='sect1'])", dom));
        assertEquals("Intro", xpath.evaluate("/root/div[@id='preamble']/div/div[1]/p", dom).strip());
        assertEquals("More", xpath.evaluate("/root/div[@id='preamble']/div/div[3]/p", dom).strip());
    }

    @Test
    void titleWithoutSectionsHasNoPreamble() {
        assertFalse(render("= Title\n\nIntro", Map.of()).contains("id=\"preamble\""));
    }

    private String render(final String source, final Map<String, String> attributes) {
        final var options = new HashMap<>(attributes);
        options.put("noheader", "true");
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(options));
        renderer.visit(new Parser().parse(source, new Parser.ParserContext((ref, charset) -> Optional.empty())));
        return renderer.result();
    }
}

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
package io.yupiik.asciidoc.parser.macrooptionphasefinalization;

import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLDocument;
import javax.swing.text.html.HTMLEditorKit;
import java.io.StringReader;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exact native consumer outputs backed by installed Ruby 2.0.26 physical-source captures. */
class NativeOptionConsumerTest {
    private record Case(String source, String html, String markdown) { }

    private static Stream<Arguments> cases() {
        final var cases = List.of(
                new Case("link:examples.adoc[Text,id=pass:[ident]]", " <div class=\"paragraph\">\n <p>Probe <a href=\"examples.adoc\" id=\"ident\">Text</a></p>\n </div>\n", "Probe [Text](examples.adoc)\n"),
                new Case("link:examples.adoc[Text,id=`ident`]", " <div class=\"paragraph\">\n <p>Probe <a href=\"examples.adoc\" id=\"<code>ident</code>\">Text</a></p>\n </div>\n", "Probe [Text](examples.adoc)\n"),
                new Case("link:examples.adoc[Text,opts=pass:[nofollow]]", " <div class=\"paragraph\">\n <p>Probe <a href=\"examples.adoc\">Text</a></p>\n </div>\n", "Probe [Text](examples.adoc)\n"),
                new Case("link:examples.adoc[Text,opts=`nofollow`]", " <div class=\"paragraph\">\n <p>Probe <a href=\"examples.adoc\">Text</a></p>\n </div>\n", "Probe [Text](examples.adoc)\n"),
                new Case("link:examples.adoc[Text,window=pass:[_blank]]", " <div class=\"paragraph\">\n <p>Probe <a href=\"examples.adoc\" target=\"_blank\">Text</a></p>\n </div>\n", "Probe [Text](examples.adoc)\n"),
                new Case("link:examples.adoc[Text,window=`blank`]", " <div class=\"paragraph\">\n <p>Probe <a href=\"examples.adoc\" target=\"<code>blank</code>\">Text</a></p>\n </div>\n", "Probe [Text](examples.adoc)\n"),
                new Case("xref:examples.adoc[Text,id=pass:[ident]]", " <div class=\"paragraph\">\n <p>Probe <a href=\"examples.html\">Text</a></p>\n </div>\n", "Probe [Text](examples.md)\n"),
                new Case("xref:examples.adoc[Text,id=`ident`]", " <div class=\"paragraph\">\n <p>Probe <a href=\"examples.html\">Text</a></p>\n </div>\n", "Probe [Text](examples.md)\n"),
                new Case("xref:examples.adoc[Text,opts=pass:[nofollow]]", " <div class=\"paragraph\">\n <p>Probe <a href=\"examples.html\">Text</a></p>\n </div>\n", "Probe [Text](examples.md)\n"),
                new Case("xref:examples.adoc[Text,opts=`nofollow`]", " <div class=\"paragraph\">\n <p>Probe <a href=\"examples.html\">Text</a></p>\n </div>\n", "Probe [Text](examples.md)\n"),
                new Case("xref:examples.adoc[Text,window=pass:[_blank]]", " <div class=\"paragraph\">\n <p>Probe <a href=\"examples.html\" target=\"_blank\">Text</a></p>\n </div>\n", "Probe [Text](examples.md)\n"),
                new Case("xref:examples.adoc[Text,window=`blank`]", " <div class=\"paragraph\">\n <p>Probe <a href=\"examples.html\" target=\"<code>blank</code>\">Text</a></p>\n </div>\n", "Probe [Text](examples.md)\n"),
                new Case("mailto:a@b.c[Text,id=pass:[ident]]", " <div class=\"paragraph\">\n <p>Probe <a href=\"mailto:a@b.c\" id=\"ident\">Text</a></p>\n </div>\n", "Probe [Text](mailto:a@b.c)\n"),
                new Case("mailto:a@b.c[Text,id=`ident`]", " <div class=\"paragraph\">\n <p>Probe <a href=\"mailto:a@b.c\" id=\"<code>ident</code>\">Text</a></p>\n </div>\n", "Probe [Text](mailto:a@b.c)\n"),
                new Case("mailto:a@b.c[Text,opts=pass:[nofollow]]", " <div class=\"paragraph\">\n <p>Probe <a href=\"mailto:a@b.c\">Text</a></p>\n </div>\n", "Probe [Text](mailto:a@b.c)\n"),
                new Case("mailto:a@b.c[Text,opts=`nofollow`]", " <div class=\"paragraph\">\n <p>Probe <a href=\"mailto:a@b.c\">Text</a></p>\n </div>\n", "Probe [Text](mailto:a@b.c)\n"),
                new Case("mailto:a@b.c[Text,window=pass:[_blank]]", " <div class=\"paragraph\">\n <p>Probe <a href=\"mailto:a@b.c\" target=\"_blank\">Text</a></p>\n </div>\n", "Probe [Text](mailto:a@b.c)\n"),
                new Case("mailto:a@b.c[Text,window=`blank`]", " <div class=\"paragraph\">\n <p>Probe <a href=\"mailto:a@b.c\" target=\"<code>blank</code>\">Text</a></p>\n </div>\n", "Probe [Text](mailto:a@b.c)\n"),
                new Case("link:examples.adoc[Text,id=\"`ident`\",window=\"`blank`\",opts=\"`nofollow`\"]", " <div class=\"paragraph\">\n <p>Probe <a href=\"examples.adoc\" id=\"\u201cident\u201d\" target=\"\u201cblank\u201d\">Text</a></p>\n </div>\n", "Probe [Text](examples.adoc)\n"),
                new Case("mailto:a@b.c[Text,body=pass:[Body]]", " <div class=\"paragraph\">\n <p>Probe <a href=\"mailto:a@b.c\">Text</a></p>\n </div>\n", "Probe [Text](mailto:a@b.c)\n"),
                new Case("mailto:a@b.c[Text,body=`Body`]", " <div class=\"paragraph\">\n <p>Probe <a href=\"mailto:a@b.c\">Text</a></p>\n </div>\n", "Probe [Text](mailto:a@b.c)\n"),
                new Case("mailto:a@b.c[Text,subject=`Subject`,body=`Body`]", " <div class=\"paragraph\">\n <p>Probe <a href=\"mailto:a@b.c\">Text</a></p>\n </div>\n", "Probe [Text](mailto:a@b.c)\n"),
                new Case("mailto:a@b.c[pass:a[{counter:n}],subject=pass:a[{counter:n}],body=pass:a[{counter:n}]] {counter:n}", " <div class=\"paragraph\">\n <p>Probe <a href=\"mailto:a@b.c\">2</a> 1</p>\n </div>\n", "Probe [2](mailto:a@b.c) 1\n"),
                new Case("pass:[outside] mailto:a@b.c[Text,pass:[Subject],pass:[Body]]", " <div class=\"paragraph\">\n <p>Probe outside <a href=\"mailto:a@b.c?subject=%C2%961%C2%97&amp;body=%C2%962%C2%97\">Text</a></p>\n </div>\n", "Probe outside [Text](mailto:a@b.c?subject=%C2%961%C2%97&body=%C2%962%C2%97)\n"),
                new Case("mailto:a@b.c[Text,`Subject`,`Body`]", " <div class=\"paragraph\">\n <p>Probe <a href=\"mailto:a@b.c?subject=%3Ccode%3ESubject%3C%2Fcode%3E&amp;body=%3Ccode%3EBody%3C%2Fcode%3E\">Text</a></p>\n </div>\n", "Probe [Text](mailto:a@b.c?subject=%3Ccode%3ESubject%3C%2Fcode%3E&body=%3Ccode%3EBody%3C%2Fcode%3E)\n"),
                new Case("mailto:a@b.c[Text,pass:[Subject],pass:[Body]]", " <div class=\"paragraph\">\n <p>Probe <a href=\"mailto:a@b.c?subject=%C2%960%C2%97&amp;body=%C2%961%C2%97\">Text</a></p>\n </div>\n", "Probe [Text](mailto:a@b.c?subject=%C2%960%C2%97&body=%C2%961%C2%97)\n"),
                new Case("mailto:a@b.c[pass:a[{counter:n}],pass:a[{counter:n}],pass:a[{counter:n}]] {counter:n}", " <div class=\"paragraph\">\n <p>Probe <a href=\"mailto:a@b.c?subject=%C2%961%C2%97&amp;body=%C2%962%C2%97\">2</a> 1</p>\n </div>\n", "Probe [2](mailto:a@b.c?subject=%C2%961%C2%97&body=%C2%962%C2%97) 1\n"),
                new Case("xref:examples.adoc[pass:a[{counter:n}],id=pass:a[{counter:n}],window=pass:a[{counter:n}]] {counter:n}", " <div class=\"paragraph\">\n <p>Probe <a href=\"examples.html\" target=\"2\">3</a> 1</p>\n </div>\n", "Probe [3](examples.md) 1\n"),
                new Case("mailto:a@b.c[Text,*Subject*,_Body_]", " <div class=\"paragraph\">\n <p>Probe <a href=\"mailto:a@b.c?subject=%3Cstrong%3ESubject%3C%2Fstrong%3E&amp;body=%3Cem%3EBody%3C%2Fem%3E\">Text</a></p>\n </div>\n", "Probe [Text](mailto:a@b.c?subject=%3Cstrong%3ESubject%3C%2Fstrong%3E&body=%3Cem%3EBody%3C%2Fem%3E)\n"),
                new Case("link:examples.adoc[pass:a[{counter:n}],id=pass:a[{counter:n}],window=pass:a[{counter:n}],opts=pass:a[{counter:n}]] {counter:n}", " <div class=\"paragraph\">\n <p>Probe <a href=\"examples.adoc\" id=\"2\" target=\"3\">4</a> 1</p>\n </div>\n", "Probe [4](examples.adoc) 1\n"),
                new Case("mailto:a@b.c[Text,subject=pass:[Subject]]", " <div class=\"paragraph\">\n <p>Probe <a href=\"mailto:a@b.c\">Text</a></p>\n </div>\n", "Probe [Text](mailto:a@b.c)\n"),
                new Case("mailto:a@b.c[Text,subject=`Subject`]", " <div class=\"paragraph\">\n <p>Probe <a href=\"mailto:a@b.c\">Text</a></p>\n </div>\n", "Probe [Text](mailto:a@b.c)\n"),
                new Case("xref:examples.adoc[Text,role=`other`,id=pass:a[{counter:n}],window=pass:a[{counter:n}]] {counter:n}", " <div class=\"paragraph\">\n <p>Probe <a href=\"examples.html\" class=\"<code>other</code>\" target=\"2\">Text</a> 1</p>\n </div>\n", "Probe [Text](examples.md) 1\n"));
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.of(false, true).flatMap(registry ->
                Stream.of(false, true).flatMap(markdown -> cases.stream().map(c -> Arguments.of(profile, registry, markdown, c)))));
    }

    private static Stream<Arguments> quoteSafetyCases() {
        return Stream.of(Parser.SyntaxProfile.values()).flatMap(profile -> Stream.of(false, true).flatMap(registry ->
                Stream.of("title", "role", "id", "window").map(key -> Arguments.of(profile, registry, key))));
    }

    @ParameterizedTest(name = "safe attribute {0} registry={1} {2}")
    @MethodSource("quoteSafetyCases")
    void typedOptionQuotesCannotInjectAttributes(final Parser.SyntaxProfile profile, final boolean registry,
                                                final String key) throws Exception {
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile);
        if (registry) {
            configuration.registerInlineParser("safety-decliner", InlineStage.MACROS,
                    Precedence.BEFORE_BUILTINS, () -> input -> ParseAttempt.decline());
        }
        final var payload = "safe\" onmouseover=\"alert(1)";
        final var source = "Probe link:examples.adoc[Text," + key + "=pass:[" + payload + "]]";
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")).setSkipGlobalContentWrapper(true));
        renderer.visit(new Parser(configuration).parse(source, new Parser.ParserContext(null)));
        final var attribute = switch (key) {
            case "role" -> "class";
            case "window" -> "target";
            default -> key;
        };
        assertEquals(" <div class=\"paragraph\">\n <p>Probe <a href=\"examples.adoc\" " + attribute +
                "=\"safe&quot; onmouseover=&quot;alert(1)\">Text</a></p>\n </div>\n", renderer.result());
        // JDK HTML parser -> document attributes: quotes stay inside one value, never a new attribute.
        final var kit = new HTMLEditorKit();
        final var dom = (HTMLDocument) kit.createDefaultDocument();
        try (final var input = new StringReader(renderer.result())) {
            kit.read(input, dom, 0);
        }
        final var anchors = dom.getIterator(HTML.Tag.A);
        assertTrue(anchors.isValid());
        final var attributes = anchors.getAttributes();
        assertEquals("examples.adoc", attributes.getAttribute(HTML.Attribute.HREF));
        assertEquals(payload, attributes.getAttribute(HTML.getAttributeKey(attribute)));
        assertEquals(2, attributes.getAttributeCount());
        assertNull(attributes.getAttribute("onmouseover"));
        assertNull(attributes.getAttribute(HTML.getAttributeKey("onmouseover")));
        anchors.next();
        assertFalse(anchors.isValid());
    }

    @ParameterizedTest(name = "{0} registry={1} markdown={2} {3}")
    @MethodSource("cases")
    void consumedChannels(final Parser.SyntaxProfile profile, final boolean registry, final boolean markdown, final Case c) {
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile);
        if (registry) {
            configuration.registerInlineParser("option-decliner", InlineStage.MACROS,
                    Precedence.BEFORE_BUILTINS, () -> input -> ParseAttempt.decline());
        }
        final var document = new Parser(configuration).parse("Probe " + c.source(), new Parser.ParserContext(null));
        if (markdown) {
            final var renderer = new GithubFlavoredMarkdownRenderer();
            renderer.visit(document);
            assertEquals(c.markdown(), renderer.result());
        } else {
            final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                    .setAttributes(Map.of("noheader", "true")).setSkipGlobalContentWrapper(true));
            renderer.visit(document);
            assertEquals(c.html(), renderer.result());
        }
    }
}

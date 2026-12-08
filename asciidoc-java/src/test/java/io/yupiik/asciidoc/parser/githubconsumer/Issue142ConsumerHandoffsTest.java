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
package io.yupiik.asciidoc.parser.githubconsumer;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.inline.PassAttributeContext;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ruby-first sources plus pinned sandboxed Python captures: issue142-consumer-handoffs under local outputs. */
class Issue142ConsumerHandoffsTest {
    private static final Parser.ParserContext CONTEXT = new Parser.ParserContext(null);

    @Test
    void indextermsHaveVisibilityNotInventedAnchors() {
        assertEquals(paragraph("visible "), html("((visible)) (((hidden)))"));
        assertEquals(paragraph("visible "), html("indexterm2:[visible] indexterm:[hidden]"));
        assertEquals(paragraph("Before visible and  after."), html("Before ((visible)) and (((hidden, secondary, tertiary))) after."));
        assertEquals(paragraph("A &amp; B &lt;C&gt; A &amp; B &lt;C&gt;"), html("((A & B <C>)) indexterm2:[A & B <C>]"));
    }

    @Test
    void indextermProtectionAndQuotesRemainOwnedByTheInlineGrammar() {
        assertEquals(paragraph("((escaped)) ((literal)) (((opaque))) ((raw))  visible"),
                html("\\((escaped)) +((literal))+ ++(((opaque)))++ pass:[((raw))] indexterm:[hidden] indexterm2:[visible]"));
        assertEquals(paragraph("<strong>bold</strong> two words  ((unclosed) (ordinary)"),
                html("*((bold))* ((two words)) (((hidden))) ((unclosed) (ordinary)"));
    }

    @Test
    void selectiveMacrosReachBothConsumersWithoutEnablingQuotes() {
        final var source = "pass:m[Before ((visible)) and (((hidden))) after.]";
        assertEquals(paragraph("Before visible and  after."), html(source));
        assertEquals("Before visible and  after.\n", markdown(source));
        assertEquals("*((visible))*\n", markdown("pass:q[*((visible))*]"));
        assertEquals("((visible))\n", markdown("pass:[((visible))]"));
        assertEquals("*visible*\n", markdown("pass:m[*((visible))*]"));
    }

    @Test
    void selectiveMacroOriginsRemainOpaqueAcrossAttributeStages() {
        assertEquals("((literal)) visible\n", markdown("pass:m[+((literal))+ ((visible)) (((hidden)))]"));
        assertEquals("((literal)) visible\n", markdown("pass:m,a[+((literal))+ ((visible)) (((hidden)))]"));
        assertEquals("((literal)) visible\n", markdown("pass:a,m[+((literal))+ ((visible)) (((hidden)))]"));
        assertEquals("{name} visible\n", markdown(":name: value\n\npass:m,a[+{name}+ ((visible))]"));
        assertEquals("+visible+\n", markdown(":plus: +\n\npass:a,m[{plus}((visible)){plus}]"));
    }

    @Test
    void manualHtmlPassCountersShareTheDocumentStateAndResetBetweenDocuments() {
        final var header = new Parser().parse("body", CONTEXT).header();
        final var counter = new Macro("pass", "{counter:c}", Map.of(Parser.PASS_SUBS_OPTION, "attributes"), true);
        final var manual = new Document(header, new Body(List.of(new Paragraph(List.of(counter,
                new Text(List.of(), " ", Map.of()), counter), Map.of()))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(manual);
        assertEquals(paragraph("1 2"), renderer.result());
        renderer.visit(manual);
        // HTML retains the output buffer across visits, but each document resets the counters.
        assertEquals(paragraph("1 2") + paragraph("1 2"), renderer.result());
    }

    @Test
    void selectivePassUsesItsSourcePositionAttributesAndExplicitUnset() {
        final var source = ":name: first\n\npass:a,m[{name} ((visible))]\n\n:name!:\n\npass:a,m[{name} ((visible))]";
        assertEquals("first visible\n\n{name} visible\n", markdown(source));
        assertEquals(paragraph("first visible") + paragraph("{name} visible"), html(source));
    }

    @Test
    void selectiveMacroImagesKeepTheirProjectedDirectories() {
        // Complete macro labels supplied by a model producer, not a change to the first-close-bracket source grammar.
        final var header = new Parser().parse(":imagesdir: final\n\nbody", CONTEXT).header();
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(new Document(header, new Body(List.of(projectedImage("one", "first"), projectedImage("two", "second")))));
        assertEquals("![one](first/one.png)\n\n![two](second/two.png)\n", renderer.result());
    }

    private Macro projectedImage(final String name, final String directory) {
        final var label = "image:" + name + ".png[" + name + "]";
        return new Macro("pass", label, PassAttributeContext.project(label, Map.of(Parser.PASS_SUBS_OPTION, "macros"),
                Map.of("imagesdir", directory), Map.of(), new TextScanner()), true);
    }

    @Test
    void manualPassAstAndRendererReuseStillWork() {
        final var parserDocument = new Parser().parse("body", CONTEXT);
        final var manual = new Document(parserDocument.header(), new Body(List.of(
                new Macro("pass", "Before ((visible)) and (((hidden))) after.", Map.of(Parser.PASS_SUBS_OPTION, "macros"), true))));
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(manual);
        assertEquals("Before visible and  after.\n", renderer.result());
        renderer.visit(new Parser().parse("next", CONTEXT));
        assertEquals("next\n", renderer.result());
        renderer.visit(manual);
        assertEquals("Before visible and  after.\n", renderer.result());
    }

    @ParameterizedTest
    @CsvSource({"java,slash", "java,hash", "sh,slash", "sh,hash", "none,slash", "none,hash"})
    void fontCalloutsRemoveOnlyTheirTrailingShellAcrossAllLanguages(final String language, final String shell) {
        final var line = "slash".equals(shell) ? "start(); // <1>" : "key=value # <1>";
        final var prefix = "slash".equals(shell) ? "start(); //" : "key=value #";
        final var content = "slash".equals(shell) ? "start();" : "key=value";
        final var block = "[source" + ("none".equals(language) ? "" : "," + language) + "]\n----\n" + line + "\n----\n<1> note";
        final var plain = new Parser().parse(block, CONTEXT);
        final var font = new Parser().parse(":icons: font\n\n" + block, CONTEXT);
        final var code = assertInstanceOf(Code.class, font.body().children().get(0));
        assertEquals(assertInstanceOf(Code.class, plain.body().children().get(0)), code);
        assertEquals(prefix + "\n", code.value());
        assertEquals(List.of(1), code.lineCallOuts().get(0).stream().map(it -> it.number()).toList());
        final var fontHtml = html(font);
        assertTrue(fontHtml.contains(">" + content + " <i class=\"conum\" data-value=\"1\"></i><b>(1)</b></code>"), fontHtml);
        assertFalse(fontHtml.contains(prefix), fontHtml);
        assertTrue(html(plain).contains(prefix + " <b class=\"conum\">(1)</b>"));
        assertEquals(markdown(block), markdown(":icons: font\n\n" + block));
    }

    @Test
    void fontPolicyDoesNotTouchUnmarkedEscapedOrXmlSource() {
        final var source = ":icons: font\n\n[source,java]\n----\nkeep //\nstart(); // <1>\nkeep #\nkey=value # <1>\nkeep \\<1>\n<node/> <!--1-->\n----\n<1> note";
        final var document = new Parser().parse(source, CONTEXT);
        final var code = assertInstanceOf(Code.class, document.body().children().get(0));
        assertEquals("keep //\nstart(); //\nkeep #\nkey=value #\nkeep <1>\n<node/>\n", code.value());
        assertEquals(List.of(0, 1, 0, 1, 0, 1), code.lineCallOuts().stream().map(List::size).toList());
        final var html = html(document);
        assertTrue(html.contains("keep //\nstart(); <i class=\"conum\""), html);
        assertTrue(html.contains("keep #\nkey=value <i class=\"conum\""), html);
        assertTrue(html.contains("keep &lt;1&gt;\n&lt;node/&gt; <i class=\"conum\""), html);
    }

    @Test
    void trailingHeadingAnchorBecomesSectionMetadataWithoutChangingSourceCallbacks() {
        final var source = "== Service Binding [[service_binding]]";
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var body = new Parser().parseBody(source, new Parser.ParserContext(null, spans::put));
        final var section = assertInstanceOf(Section.class, body.children().get(0));
        assertEquals("service_binding", section.options().get("id"));
        assertEquals(new Text(List.of(), "Service Binding", Map.of()), section.title());
        assertEquals(source, spans.get(section).source());
        assertEquals(1, spans.get(section).startLine());
        assertEquals(1, spans.get(section).endLine());
        assertTrue(html(source).contains("<h2 id=\"service_binding\">Service Binding</h2>"));
        assertEquals("<a id=\"service_binding\"></a>\n## Service Binding\n", markdown(source));
    }

    @Test
    void explicitBlockIdStillWins() {
        final var source = "[#before]\n== Service Binding [[service_binding]]";
        final var section = assertInstanceOf(Section.class, new Parser().parseBody(source, CONTEXT).children().get(0));
        assertEquals("before", section.options().get("id"));
        final var html = html(source);
        assertTrue(html.contains("<h2 id=\"before\">Service Binding"), html);
    }

    @Test
    void explicitTrailingIdSurvivesSectidsUnsetAndReservesAutomaticIds() {
        final var unset = html(":sectids!:\n\n== Service Binding [[service_binding]]\n\n== Automatic");
        assertTrue(unset.contains("<h2 id=\"service_binding\">Service Binding</h2>"), unset);
        assertTrue(unset.contains("<h2>Automatic</h2>"), unset);
        final var unique = html("== Same [[_same]]\n\n== Same\n\n== Same");
        assertTrue(unique.contains("id=\"_same\""), unique);
        assertTrue(unique.contains("id=\"_same_2\""), unique);
        assertTrue(unique.contains("id=\"_same_3\""), unique);
    }

    private String paragraph(final String content) {
        return " <div class=\"paragraph\">\n <p>" + content + "</p>\n </div>\n";
    }

    private String html(final String source) {
        return html(new Parser().parse(source, CONTEXT));
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private String markdown(final String source) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(new Parser().parse(source, CONTEXT));
        return renderer.result();
    }
}

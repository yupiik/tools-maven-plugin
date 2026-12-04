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
import io.yupiik.asciidoc.renderer.UnknownMacro;
import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.CallOut;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.ConditionalBlock;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.renderer.VisitorSibling;
import io.yupiik.asciidoc.renderer.VisitorState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AsciidoctorLikeHtmlRendererTest {
    @Test
    void relativeResolution(@TempDir final Path srcPath) throws IOException {
        final var partials = srcPath.resolve("_partials");
        Files.createDirectories(partials);
        Files.writeString(partials.resolve("i1.adoc"), """
                partial 1
                
                include::i2.adoc[]
                """);
        Files.writeString(partials.resolve("i2.adoc"), """
                partial 2
                """);
        final var doc = new Parser().parse(
                """
                        = Index
                        
                        include::_partials/i1.adoc[]
                        """,
                new Parser.ParserContext(ContentResolver.of(srcPath)));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(doc);
        assertEquals(
                """
                         <div class="paragraph">
                         <p>
                        partial 1 partial 2
                         </p>
                         </div>
                        """,
                renderer.result());
    }
    @Test
    void renderInlineSvg() {
        final var doc = new Parser().parseBody(
                " image:data:image/svg+xml,%3C!DOCTYPE svg PUBLIC '-//W3C//DTD SVG 1.1//EN' 'http://www.w3.org/Graphics/SVG/1.1/DTD/svg11.dtd'%3E%3Csvg width='306px' height='112px' version='1.1' xmlns='http://www.w3.org/2000/svg' xmlns:xlink='http://www.w3.org/1999/xlink'%3E%3Cdefs%3E%3Cfilter id='dsFilter' width='150%25' height='150%25'%3E%3CfeOffset result='offOut' in='SourceGraphic' dx='2' dy='2'/%3E%3CfeColorMatrix result='matrixOut' in='offOut' type='matrix' values='0.2 0 0 0 0 0 0.2 0 0 0 0 0 0.2 0 0 0 0 0 1 0'/%3E%3CfeGaussianBlur result='blurOut' in='matrixOut' stdDeviation='3'/%3E%3CfeBlend in='SourceGraphic' in2='blurOut' mode='normal'/%3E%3C/filter%3E%3Cmarker id='iPointer' viewBox='0 0 10 10' refX='5' refY='5' markerUnits='strokeWidth' markerWidth='8' markerHeight='15' orient='auto'%3E%3Cpath d='M 10 0 L 10 10 L 0 5 z' /%3E%3C/marker%3E%3Cmarker id='Pointer' viewBox='0 0 10 10' refX='5' refY='5' markerUnits='strokeWidth' markerWidth='8' markerHeight='15' orient='auto'%3E%3Cpath d='M 0 0 L 10 5 L 0 10 z' /%3E%3C/marker%3E%3C/defs%3E%3Cg id='closed' stroke='%23000' stroke-width='2' fill='none'%3E%3Cpath id='closed0' fill='%23aa4444' d='M 4.5 18.0 Q 4.5 8.0 14.5 8.0 L 13.5 8.0 L 22.5 8.0 L 31.5 8.0 L 40.5 8.0 L 49.5 8.0 L 58.5 8.0 L 67.5 8.0 L 76.5 8.0 L 85.5 8.0 L 94.5 8.0 L 103.5 8.0 L 112.5 8.0 L 121.5 8.0 L 120.5 8.0 Q 130.5 8.0 130.5 18.0 L 130.5 24.0 L 130.5 30.0 Q 130.5 40.0 120.5 40.0 L 121.5 40.0 L 112.5 40.0 L 103.5 40.0 L 94.5 40.0 L 85.5 40.0 L 76.5 40.0 L 67.5 40.0 L 58.5 40.0 L 49.5 40.0 L 40.5 40.0 L 31.5 40.0 L 22.5 40.0 L 13.5 40.0 L 14.5 40.0 Q 4.5 40.0 4.5 30.0 L 4.5 24.0 Z' /%3E%3Cpath id='closed1' fill='%23ccccff' d='M 157.5 18.0 Q 157.5 8.0 167.5 8.0 L 166.5 8.0 L 175.5 8.0 L 184.5 8.0 L 193.5 8.0 L 202.5 8.0 L 211.5 8.0 L 220.5 8.0 L 229.5 8.0 L 238.5 8.0 L 247.5 8.0 L 256.5 8.0 L 265.5 8.0 L 274.5 8.0 L 283.5 8.0 L 282.5 8.0 Q 292.5 8.0 292.5 18.0 L 292.5 24.0 L 292.5 30.0 Q 292.5 40.0 282.5 40.0 L 283.5 40.0 L 274.5 40.0 L 265.5 40.0 L 256.5 40.0 L 247.5 40.0 L 238.5 40.0 L 229.5 40.0 L 220.5 40.0 L 211.5 40.0 L 202.5 40.0 L 193.5 40.0 L 184.5 40.0 L 175.5 40.0 L 166.5 40.0 L 167.5 40.0 Q 157.5 40.0 157.5 30.0 L 157.5 24.0 Z' /%3E%3C/g%3E%3Cg id='lines' stroke='%23000' stroke-width='2' fill='none'%3E%3C/g%3E%3Cg id='text' stroke='none' style='font-family:monospace;font-size:15.2px' %3E%3Ctext id='obj2' x='13.5' y='24.0' fill='%23fff'%3E%5BRed Box%5D%3C/text%3E%3Ctext id='obj3' x='166.5' y='24.0' fill='%23000'%3E%5BBlue Box%5D%3C/text%3E%3C/g%3E%3C/svg%3E%0A[alt=\"svg\"] test",
                new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setDataUriForAscii2Svg(true)
                .setAttributes(Map.of("noheader", "true")));
        renderer.visitBody(doc);
        assertEquals(
                " <div class=\"paragraph\">\n" +
                        " <p>  <span class=\"image\"><img src=\"data:image/svg+xml,%3C!DOCTYPE svg PUBLIC '-//W3C//DTD SVG 1.1//EN' 'http://www.w3.org/Graphics/SVG/1.1/DTD/svg11.dtd'%3E%3Csvg width='306px' height='112px' version='1.1' xmlns='http://www.w3.org/2000/svg' xmlns:xlink='http://www.w3.org/1999/xlink'%3E%3Cdefs%3E%3Cfilter id='dsFilter' width='150%25' height='150%25'%3E%3CfeOffset result='offOut' in='SourceGraphic' dx='2' dy='2'/%3E%3CfeColorMatrix result='matrixOut' in='offOut' type='matrix' values='0.2 0 0 0 0 0 0.2 0 0 0 0 0 0.2 0 0 0 0 0 1 0'/%3E%3CfeGaussianBlur result='blurOut' in='matrixOut' stdDeviation='3'/%3E%3CfeBlend in='SourceGraphic' in2='blurOut' mode='normal'/%3E%3C/filter%3E%3Cmarker id='iPointer' viewBox='0 0 10 10' refX='5' refY='5' markerUnits='strokeWidth' markerWidth='8' markerHeight='15' orient='auto'%3E%3Cpath d='M 10 0 L 10 10 L 0 5 z' /%3E%3C/marker%3E%3Cmarker id='Pointer' viewBox='0 0 10 10' refX='5' refY='5' markerUnits='strokeWidth' markerWidth='8' markerHeight='15' orient='auto'%3E%3Cpath d='M 0 0 L 10 5 L 0 10 z' /%3E%3C/marker%3E%3C/defs%3E%3Cg id='closed' stroke='%23000' stroke-width='2' fill='none'%3E%3Cpath id='closed0' fill='%23aa4444' d='M 4.5 18.0 Q 4.5 8.0 14.5 8.0 L 13.5 8.0 L 22.5 8.0 L 31.5 8.0 L 40.5 8.0 L 49.5 8.0 L 58.5 8.0 L 67.5 8.0 L 76.5 8.0 L 85.5 8.0 L 94.5 8.0 L 103.5 8.0 L 112.5 8.0 L 121.5 8.0 L 120.5 8.0 Q 130.5 8.0 130.5 18.0 L 130.5 24.0 L 130.5 30.0 Q 130.5 40.0 120.5 40.0 L 121.5 40.0 L 112.5 40.0 L 103.5 40.0 L 94.5 40.0 L 85.5 40.0 L 76.5 40.0 L 67.5 40.0 L 58.5 40.0 L 49.5 40.0 L 40.5 40.0 L 31.5 40.0 L 22.5 40.0 L 13.5 40.0 L 14.5 40.0 Q 4.5 40.0 4.5 30.0 L 4.5 24.0 Z' /%3E%3Cpath id='closed1' fill='%23ccccff' d='M 157.5 18.0 Q 157.5 8.0 167.5 8.0 L 166.5 8.0 L 175.5 8.0 L 184.5 8.0 L 193.5 8.0 L 202.5 8.0 L 211.5 8.0 L 220.5 8.0 L 229.5 8.0 L 238.5 8.0 L 247.5 8.0 L 256.5 8.0 L 265.5 8.0 L 274.5 8.0 L 283.5 8.0 L 282.5 8.0 Q 292.5 8.0 292.5 18.0 L 292.5 24.0 L 292.5 30.0 Q 292.5 40.0 282.5 40.0 L 283.5 40.0 L 274.5 40.0 L 265.5 40.0 L 256.5 40.0 L 247.5 40.0 L 238.5 40.0 L 229.5 40.0 L 220.5 40.0 L 211.5 40.0 L 202.5 40.0 L 193.5 40.0 L 184.5 40.0 L 175.5 40.0 L 166.5 40.0 L 167.5 40.0 Q 157.5 40.0 157.5 30.0 L 157.5 24.0 Z' /%3E%3C/g%3E%3Cg id='lines' stroke='%23000' stroke-width='2' fill='none'%3E%3C/g%3E%3Cg id='text' stroke='none' style='font-family:monospace;font-size:15.2px' %3E%3Ctext id='obj2' x='13.5' y='24.0' fill='%23fff'%3E%5BRed Box%5D%3C/text%3E%3Ctext id='obj3' x='166.5' y='24.0' fill='%23000'%3E%5BBlue Box%5D%3C/text%3E%3C/g%3E%3C/svg%3E%0A\" alt=\"svg\"></span>\n" +
                        " test</p>\n" +
                        " </div>\n",
                renderer.result());
    }

    @Test
    void passthroughsInACodeSpan() { // as asciidoctor, the signs go and the text stays as written, escaped by the renderer
        assertRenderingContent("""
                :name: value

                A `+{name}+` B `+++quarkus.log.level+++` C `quarkus.tls.<name>.++*++` D {name}.
                """, """
                 <div class="paragraph">
                 <p>A <code>{name}</code> B <code>quarkus.log.level</code> C <code>quarkus.tls.&lt;name&gt;.*</code> D value.</p>
                 </div>
                """);
    }

    @Test
    void undefinedAndNestedAttributeReferences() { // literal handlebars-like {{...}} and unresolvable {name} stay as-is, as asciidoctor
        assertRenderingContent("""
                :name: value

                soloUndef: {foo} here.
                dblUndef: {{foo}} here.
                triUndef: {{{foo}}} here.
                soloDef: {name} here.
                dblDef: {{name}} here.
                triDef: {{{name}}} here.
                handlebars: {{systemProperty "user.name"}} and {{#if (eq x "y")}}yes{{/if}} here.
                """, """
                 <div class="paragraph">
                 <p>soloUndef: {foo} here. dblUndef: {{foo}} here. triUndef: {{{foo}}} here. soloDef: value here. dblDef: {value} here. triDef: {{value}} here. handlebars: {{systemProperty "user.name"}} and {{#if (eq x "y")}}yes{{/if}} here.</p>
                 </div>
                """);
    }

    @Test
    void inlineCodeInDefinitionLst() {
        assertRenderingContent("""
                        `scheduler.tasks` (env: `SCHEDULER_TASKS`)::
                        Default tasks to run. Key is the command and value the frequency. `once_a_day` is supported today and means at 11:00AM, `at_startup` means at startup of the server whenever it is. Default: `check-zulu-releases = once_a_day`.""",
                """
                 <div class="dlist">
                  <dl>
                    <dt class="hdlist1"> <div class="paragraph">
                <code>scheduler.tasks</code> (env: <code>SCHEDULER_TASKS</code>) </div>
                </dt>
                    <dd>
                 <div class="paragraph">
                 <p>Default tasks to run. Key is the command and value the frequency. <code>once_a_day</code> is supported today and means at 11:00AM, <code>at_startup</code> means at startup of the server whenever it is. Default: <code>check-zulu-releases = once_a_day</code>.</p>
                 </div>
                </dd>
                  </dl>
                 </div>
                """);
    }

    @Test
    void passthroughIncludeJson(@TempDir final Path work) throws IOException {
        final var json = "{\n  \"openapi\":\"3.0.1\"\n}\n";
        Files.writeString(work.resolve("openapi.json"), json);
        assertRenderingContent("""
                ++++
                SwaggerUIBundle({
                    spec:
                include::openapi.json[]
                ,
                    dom_id: '#swagger-ui',
                    deepLinking: true,
                    presets: [
                      SwaggerUIBundle.presets.apis,
                      SwaggerUIBundle.SwaggerUIStandalonePreset,
                    ],
                    plugins: [
                      SwaggerUIBundle.plugins.DownloadUrl,
                    ],
                });
                ++++
                """, """
                                
                SwaggerUIBundle({
                    spec:
                {
                  "openapi":"3.0.1"
                }
                                
                ,
                    dom_id: '#swagger-ui',
                    deepLinking: true,
                    presets: [
                      SwaggerUIBundle.presets.apis,
                      SwaggerUIBundle.SwaggerUIStandalonePreset,
                    ],
                    plugins: [
                      SwaggerUIBundle.plugins.DownloadUrl,
                    ],
                });
                """, work);
    }

    @Test
    void metaInPreamble() {
        // this is not a strict preamble as of today but this concept should likely be revisited since
        // it fakes rendering too much in style and enforces an undesired id in several cases
        assertRendering("""
                = Yupiik Fusion 1.0.8 Released
                                
                [.metadata]
                [.mr-2.category-release]#icon:fas fa-gift[]#, [.metadata-authors]#link:http://localhost:4200/blog/author/francois-papon/page-1.html[Francois Papon]#, [.metadata-published]#2023-09-26#, [.metadata-readingtime]#49 sec read#
                                
                [abstract]
                Blabla.
                                
                == What's new?
                                
                * [dependencies] Upgrade to Apache Tomcat 10.1.13.
                """, """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                 <meta charset="UTF-8">
                 <meta name="viewport" content="width=device-width, initial-scale=1.0">
                 <meta name="generator" content="Asciidoctor ">
                 <title>Yupiik Fusion 1.0.8 Released</title>
                </head>
                <body class="article">
                 <div id="header">
                 <h1>Yupiik Fusion 1.0.8 Released</h1>
                 </div>
                 <div id="content">
                 <div id="preamble">
                 <div class="sectionbody">
                 <div class="paragraph metadata">
                 <p><span class="mr-2 category-release"><span class="icon"><i class="fas fa-gift"></i></span></span>, <a href="http://localhost:4200/blog/author/francois-papon/page-1.html" class="metadata-authors">Francois Papon</a>, <span class="metadata-published">2023-09-26</span>, <span class="metadata-readingtime">49 sec read</span></p>
                 </div>
                 </div>
                 </div>
                 <div class="sect1">
                 <div class="quoteblock abstract">
                  <blockquote>
                Blabla.  </blockquote>
                 </div> </div>
                 <div class="sect1">
                  <h2 id="_whats_new">What's new?</h2>
                 <div class="sectionbody">
                 <div class="ulist">
                 <ul>
                  <li>
                 <p>
                [dependencies] Upgrade to Apache Tomcat 10.1.13.
                 </p>
                  </li>
                 </ul>
                 </div>
                 </div>
                 </div>
                 </div>
                 <div id="footer">
                  <div id="footer-text">
                  </div>
                 </div>
                </body>
                </html>
                """);
    }

    @Test
    void renderHtml() {
        assertRendering("""
                        = Main title
                                        
                        Some text.
                                        
                        == Second part
                                        
                        This is a snippet:
                                        
                        [source,java]
                        ----
                        public record Foo() {}
                        ----
                        """,
                """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                 <meta charset="UTF-8">
                 <meta name="viewport" content="width=device-width, initial-scale=1.0">
                 <meta name="generator" content="Asciidoctor ">
                 <title>Main title</title>
                </head>
                <body class="article">
                 <div id="header">
                 <h1>Main title</h1>
                 </div>
                 <div id="content">
                 <div id="preamble">
                 <div class="sectionbody">
                 <p> <div class="paragraph">
                 <p>
                Some text.
                 </p>
                 </div>
                </p>
                 </div>
                 </div>
                 <div class="sect1">
                  <h2 id="_second_part">Second part</h2>
                 <div class="sectionbody">
                 <div class="paragraph">
                 <p>
                This is a snippet:
                 </p>
                 </div>
                 <div class="listingblock">
                 <div class="content">
                 <pre class="highlightjs highlight"><code class="language-java hljs" data-lang="java">public record Foo() {}
                </code></pre>
                 </div>
                 </div>
                 </div>
                 </div>
                 </div>
                 <div id="footer">
                  <div id="footer-text">
                  </div>
                 </div>
                </body>
                </html>
                """);
    }

    @Test
    void footerWithLastUpdateLabel() {
        assertRendering("""
                        = Test
                        :last-update-label: Last updated
                        :docdatetime: 2024-01-01 12:00:00 UTC

                        content
                        """,
                """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                 <meta charset="UTF-8">
                 <meta name="viewport" content="width=device-width, initial-scale=1.0">
                 <meta name="generator" content="Asciidoctor ">
                 <title>Test</title>
                </head>
                <body class="article">
                 <div id="header">
                 <h1>Test</h1>
                 </div>
                 <div id="content">
                 <div class="paragraph">
                 <p>
                content
                 </p>
                 </div>
                 </div>
                 <div id="footer">
                  <div id="footer-text">
                   Last updated 2024-01-01 12:00:00 UTC<br>
                  </div>
                 </div>
                </body>
                </html>
                """);
    }

    @Test
    void footerWithReproducible() {
        assertRendering("""
                        = Test
                        :last-update-label: Last updated
                        :docdatetime: 2024-01-01 12:00:00 UTC
                        :reproducible:

                        content
                        """,
                """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                 <meta charset="UTF-8">
                 <meta name="viewport" content="width=device-width, initial-scale=1.0">
                 <meta name="generator" content="Asciidoctor ">
                 <title>Test</title>
                </head>
                <body class="article">
                 <div id="header">
                 <h1>Test</h1>
                 </div>
                 <div id="content">
                 <div class="paragraph">
                 <p>
                content
                 </p>
                 </div>
                 </div>
                 <div id="footer">
                  <div id="footer-text">
                  </div>
                 </div>
                </body>
                </html>
                """);
    }

    @Test
    void blockAttributesBeforeTitle() {
        assertRendering("""
                        [id=foo]
                        = Fighter

                        Yes the music band.
                        """,
                """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                 <meta charset="UTF-8">
                 <meta name="viewport" content="width=device-width, initial-scale=1.0">
                 <meta name="generator" content="Asciidoctor ">
                 <title>Fighter</title>
                </head>
                <body id="foo" class="article">
                 <div id="header">
                 <h1>Fighter</h1>
                 </div>
                 <div id="content">
                 <div class="paragraph">
                 <p>
                Yes the music band.
                 </p>
                 </div>
                 </div>
                 <div id="footer">
                  <div id="footer-text">
                  </div>
                 </div>
                </body>
                </html>
                """);
    }

    @Test
    void customIdPrefix() {
        assertRenderingContent("""
                        :idprefix: my-

                        == Section Title

                        content""",
                """
                 <div class="sect1">
                  <h2 id="my_section_title">Section Title</h2>
                 <div class="sectionbody">
                 <div class="paragraph">
                 <p>
                content
                 </p>
                 </div>
                 </div>
                 </div>
                """);
    }

    @Test
    void sectionAnchors() {
        assertRenderingContent("""
                        :sectanchors:

                        == Directory Structure

                        [#custom,role=important]
                        === Sub Section

                        content""",
                """
                 <div class="sect1">
                  <h2 id="_directory_structure"><a class="anchor" href="#_directory_structure"></a>Directory Structure</h2>
                 <div class="sectionbody">
                 <div class="sect2 important">
                  <h3 id="custom"><a class="anchor" href="#custom"></a>Sub Section</h3>
                 <div class="sectionbody">
                 <div class="paragraph">
                 <p>
                content
                 </p>
                 </div>
                 </div>
                 </div>
                 </div>
                 </div>
                """);
    }

    @Test
    void sectionLinksAndAnchorsAfter() {
        assertRenderingContent("""
                        :sectanchors: after
                        :sectlinks:

                        [#custom]
                        == Directory Structure

                        content""",
                """
                 <div class="sect1">
                  <h2 id="custom"><a class="link" href="#custom">Directory Structure<a class="anchor" href="#custom"></a></a></h2>
                 <div class="sectionbody">
                 <div class="paragraph">
                 <p>
                content
                 </p>
                 </div>
                 </div>
                 </div>
                """);
    }

    @Test
    void sectionIdOnSectionTag() {
        final var doc = new Parser().parseBody(
                "== Directory Structure\n\n[#custom,role=important]\n=== Sub Section\n\ncontent",
                new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setSectionIdOnTitle(false)
                .setAttributes(Map.of("noheader", "true", "sectanchors", "")));
        renderer.visitBody(doc);
        assertEquals("""
                 <div class="sect1" id="_directory_structure">
                  <h2><a class="anchor" href="#_directory_structure"></a>Directory Structure</h2>
                 <div class="sectionbody">
                 <div class="sect2 important" id="custom">
                  <h3><a class="anchor" href="#custom"></a>Sub Section</h3>
                 <div class="sectionbody">
                 <div class="paragraph">
                 <p>
                content
                 </p>
                 </div>
                 </div>
                 </div>
                 </div>
                 </div>
                """, renderer.result());
    }

    @Test
    void sectionIdOnSectionTagIsTheIdOfItsLinks() {
        final var doc = new Parser().parseBody(
                "[id=\" spaced \"]\n== Title\n\ncontent",
                new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setSectionIdOnTitle(false)
                .setAttributes(Map.of("noheader", "true", "sectanchors", "")));
        renderer.visitBody(doc);
        assertEquals("""
                 <div class="sect1" id="spaced">
                  <h2><a class="anchor" href="#spaced"></a>Title</h2>
                 <div class="sectionbody">
                 <div class="paragraph">
                 <p>
                content
                 </p>
                 </div>
                 </div>
                 </div>
                """, renderer.result());
    }

    @Test
    void repeatedTitlesAreNumberedAsAsciidoctorDoes() { // same ids, table of contents and link as asciidoctor 2.0.26
        assertRendering("""
                        = Test
                        :toc:

                        == Same

                        See <<_same_2>>.

                        == Same

                        === Same
                        """,
                """
                        <!DOCTYPE html>
                        <html lang="en">
                        <head>
                         <meta charset="UTF-8">
                         <meta name="viewport" content="width=device-width, initial-scale=1.0">
                         <meta name="generator" content="Asciidoctor ">
                         <title>Test</title>
                        </head>
                        <body class="article">
                         <div id="header">
                         <h1>Test</h1>
                         <div id="toc" class="toc">
                          <div id="toctitle">Table of Contents</div>
                         <ul class="sectlevel1">
                         <li><a href="#_same">Same</a>
                         </li>
                         <li><a href="#_same_2">Same</a>
                         <ul class="sectlevel2">
                         <li><a href="#_same_3">Same</a></li>
                         </ul>
                         </li>
                         </ul>
                         </div>
                         </div>
                         <div id="content">
                         <div class="sect1">
                          <h2 id="_same">Same</h2>
                         <div class="sectionbody">
                         <div class="paragraph">
                        See <a href="#_same_2">Same</a>. </div>
                         </div>
                         </div>
                         <div class="sect1">
                          <h2 id="_same_2">Same</h2>
                         <div class="sectionbody">
                         <div class="sect2">
                          <h3 id="_same_3">Same</h3>
                         <div class="sectionbody">
                         </div>
                         </div>
                         </div>
                         </div>
                         </div>
                         <div id="footer">
                          <div id="footer-text">
                          </div>
                         </div>
                        </body>
                        </html>
                        """);
    }

    @Test
    void numberedIdSkipsTheIdsInUse() { // asciidoctor 2.0.26: an explicit id and a numbered-looking title count
        assertRenderingContent("""
                        :idprefix:
                        :idseparator: -

                        [[same]]
                        == Intro

                        == Same 2

                        == Same
                        """,
                """
                         <div class="sect1">
                          <h2 id="same">Intro</h2>
                         <div class="sectionbody">
                         </div>
                         </div>
                         <div class="sect1">
                          <h2 id="same-2">Same 2</h2>
                         <div class="sectionbody">
                         </div>
                         </div>
                         <div class="sect1">
                          <h2 id="same-3">Same</h2>
                         <div class="sectionbody">
                         </div>
                         </div>
                        """);
    }

    @Test
    void discreteHeadingGetsTheIdTheIndexGivesIt() { // asciidoctor 2.0.26: _same for the heading, _same_2 for the section
        assertRenderingContent("""
                        [discrete]
                        == Same

                        == Same

                        See <<_same>>.""",
                """
                         <h2 class="discrete" id="_same">Same</h2>
                         <div class="sect1">
                          <h2 id="_same_2">Same</h2>
                         <div class="sectionbody">
                         <div class="paragraph">
                        See <a href="#_same">Same</a>. </div>
                         </div>
                         </div>
                        """);
    }

    @Test
    void sectionIdOnSectionTagStaysBeforeTheOtherAttributes() {
        final var doc = new Parser().parseBody(
                "[#s1,data-foo=bar]\n== Slide\n\ncontent",
                new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setSectionIdOnTitle(false)
                .setAttributes(Map.of("noheader", "true")));
        renderer.visitBody(doc);
        assertEquals("""
                 <div class="sect1" id="s1" data-foo="bar">
                  <h2>Slide</h2>
                 <div class="sectionbody">
                 <div class="paragraph">
                 <p>
                content
                 </p>
                 </div>
                 </div>
                 </div>
                """, renderer.result());
    }

    @Test
    void customIdSeparator() {
        assertRenderingContent("""
                        :idseparator: -

                        == Section Title

                        content""",
                """
                 <div class="sect1">
                  <h2 id="_section-title">Section Title</h2>
                 <div class="sectionbody">
                 <div class="paragraph">
                 <p>
                content
                 </p>
                 </div>
                 </div>
                 </div>
                """);
    }

    @Test
    void customIdPrefixAndEmptySeparator() {
        assertRenderingContent("""
                        :idprefix:
                        :idseparator: -

                        == Section Title

                        content""",
                """
                 <div class="sect1">
                  <h2 id="section-title">Section Title</h2>
                 <div class="sectionbody">
                 <div class="paragraph">
                 <p>
                content
                 </p>
                 </div>
                 </div>
                 </div>
                """);
    }

    @Test
    void idSeparatorAsInTheQuarkusGuides() { // each quarkus.io guide includes an empty idprefix and idseparator -
        assertRenderingContent("""
                        :idprefix:
                        :idseparator: -

                        == Vert.x and the Getting-started guide

                        See <<café-société>> and <<using-unit>>.

                        == Café Société

                        Text.

                        == Using `Uni<T>`

                        Text.""",
                """
                 <div class="sect1">
                  <h2 id="vert-x-and-the-getting-started-guide">Vert.x and the Getting-started guide</h2>
                 <div class="sectionbody">
                 <div class="paragraph">
                See <a href="#café-société">Caf&eacute; Soci&eacute;t&eacute;</a> and <a href="#using-unit">Using Uni&lt;T&gt;</a>. </div>
                 </div>
                 </div>
                 <div class="sect1">
                  <h2 id="café-société">Caf&eacute; Soci&eacute;t&eacute;</h2>
                 <div class="sectionbody">
                 <div class="paragraph">
                 <p>
                Text.
                 </p>
                 </div>
                 </div>
                 </div>
                 <div class="sect1">
                  <h2 id="using-unit">Using <code>Uni&lt;T&gt;</code></h2>
                 <div class="sectionbody">
                 <div class="paragraph">
                 <p>
                Text.
                 </p>
                 </div>
                 </div>
                 </div>
                """);
    }

    @Test
    void emptyIdSeparatorOnlyRemovesTheSpaces() {
        assertRenderingContent("""
                        :idseparator:

                        == Version 1.2.3

                        content""",
                """
                 <div class="sect1">
                  <h2 id="_version1.2.3">Version 1.2.3</h2>
                 <div class="sectionbody">
                 <div class="paragraph">
                 <p>
                content
                 </p>
                 </div>
                 </div>
                 </div>
                """);
    }

    @Test
    void sectionNumberAndTableOfContentsKeepTheSectionId() {
        assertRendering("""
                        = Doc
                        :sectnums:
                        :toc:
                        :idprefix:
                        :idseparator: -

                        == First

                        See <<sub-part>>.

                        === Sub part

                        Text.
                        """,
                """
                        <!DOCTYPE html>
                        <html lang="en">
                        <head>
                         <meta charset="UTF-8">
                         <meta name="viewport" content="width=device-width, initial-scale=1.0">
                         <meta name="generator" content="Asciidoctor ">
                         <title>Doc</title>
                        </head>
                        <body class="article">
                         <div id="header">
                         <h1>Doc</h1>
                         <div id="toc" class="toc">
                          <div id="toctitle">Table of Contents</div>
                         <ul class="sectlevel1">
                         <li><a href="#first">First</a>
                         <ul class="sectlevel2">
                         <li><a href="#sub-part">Sub part</a></li>
                         </ul>
                         </li>
                         </ul>
                         </div>
                         </div>
                         <div id="content">
                         <div class="sect1">
                          <h2 id="first">1. First</h2>
                         <div class="sectionbody">
                         <div class="paragraph">
                        See <a href="#sub-part">Sub part</a>. </div>
                         <div class="sect2">
                          <h3 id="sub-part">1.1. Sub part</h3>
                         <div class="sectionbody">
                         <div class="paragraph">
                         <p>
                        Text.
                         </p>
                         </div>
                         </div>
                         </div>
                         </div>
                         </div>
                         </div>
                         <div id="footer">
                          <div id="footer-text">
                          </div>
                         </div>
                        </body>
                        </html>
                        """);
    }

    @Test
    void callout() {
        assertRenderingContent("""
                == Enums
                                                            
                Enumerations (de)serialization behavior can be customized by using some specific methods:
                           
                [source,java]
                ----
                public enum MyEnum {
                    A, B;
                           
                    public String toJsonString() { <1>
                        return this == A ? "first" : "second";
                    }
                           
                    public static MyEnum fromJsonString(final String v) { <2>
                        return switch (v) {
                            case "first" -> MyEnum.A;
                            case "second" -> MyEnum.B;
                            default -> throw new IllegalArgumentException("Unsupported '" + v + "'");
                        };
                    }
                }
                ----
                <.> `toJsonString` is an instance method with no parameter used to replace `.name()` call during serialization,
                <.> `fromJsonString` is a static method with a `String` parameter used to replace `.valueOf(String)` call during deserialization.
                """, """
                 <div class="sect1">
                  <h2 id="_enums">Enums</h2>
                 <div class="sectionbody">
                 <div class="paragraph">
                 <p>
                Enumerations (de)serialization behavior can be customized by using some specific methods:
                 </p>
                 </div>
                 <div class="listingblock">
                 <div class="content">
                 <pre class="highlightjs highlight"><code class="language-java hljs" data-lang="java">public enum MyEnum {
                    A, B;
                                
                    public String toJsonString() { <b class="conum">(1)</b>
                        return this == A ? &quot;first&quot; : &quot;second&quot;;
                    }
                                
                    public static MyEnum fromJsonString(final String v) { <b class="conum">(2)</b>
                        return switch (v) {
                            case &quot;first&quot; -&gt; MyEnum.A;
                            case &quot;second&quot; -&gt; MyEnum.B;
                            default -&gt; throw new IllegalArgumentException(&quot;Unsupported '&quot; + v + &quot;'&quot;);
                        };
                    }
                }
                </code></pre>
                 </div>
                 </div>
                 <div class="colist arabic">
                  <ol>
                   <li>
                <code>toJsonString</code> <span>
                 is an instance method with no parameter used to replace\s
                 </span>
                <code>.name()</code> <span>
                 call during serialization,
                 </span>
                   </li>
                   <li>
                <code>fromJsonString</code> <span>
                 is a static method with a\s
                 </span>
                <code>String</code> <span>
                 parameter used to replace\s
                 </span>
                <code>.valueOf(String)</code> <span>
                 call during deserialization.
                 </span>
                   </li>
                  </ol>
                 </div>
                 </div>
                 </div>
                """);
    }

    @Test
    void calloutSubstitutionDisabled() {
        assertRenderingContent("""
                [source,java,subs="-callouts"]
                ----
                foo(); // <1>
                ----

                <1> not a callout, the block dropped that substitution.
                """, """
                 <div class="listingblock">
                 <div class="content">
                 <pre class="highlightjs highlight"><code class="language-java hljs" data-lang="java">foo(); // &lt;1&gt;
                </code></pre>
                 </div>
                 </div>
                 <div class="paragraph">
                 <p>
                &lt;1&gt; not a callout, the block dropped that substitution.
                 </p>
                 </div>
                """);
    }

    @Test
    void calloutWithIcons() { // as of asciidoctor, icons make the markers conums and the callout list a table
        assertRenderingContent("""
                :icons: font
                                
                [source,properties]
                ----
                a=b <1>
                c=d <2>
                ----
                <1> one,
                <2> two.
                """, """
                 <div class="listingblock">
                 <div class="content">
                 <pre class="highlightjs highlight"><code class="language-properties hljs" data-lang="properties">a=b <i class="conum" data-value="1"></i><b>(1)</b>
                c=d <i class="conum" data-value="2"></i><b>(2)</b>
                </code></pre>
                 </div>
                 </div>
                 <div class="colist arabic">
                  <table>
                   <tr>
                    <td><i class="conum" data-value="1"></i><b>1</b></td>
                    <td>
                 <span>
                one,
                 </span>
                    </td>
                   </tr>
                   <tr>
                    <td><i class="conum" data-value="2"></i><b>2</b></td>
                    <td>
                 <span>
                two.
                 </span>
                    </td>
                   </tr>
                  </table>
                 </div>
                """);
    }

    @Test
    void inlineIfdef() { // ifdef::attr[content] renders its content when the attribute is set and never swallows what follows
        final var body = List.<Element>of(
                new Paragraph(List.of(ifdef("foo", text("Only with foo. ")), text("Always there.")), Map.of()),
                text("Last paragraph."));
        {
            final var html = renderModel(body, Map.of());
            assertFalse(html.contains("Only with foo."), html);
            assertTrue(html.contains("Always there.") && html.contains("Last paragraph."), html);
        }
        {
            final var html = renderModel(body, Map.of("foo", ""));
            assertTrue(html.contains("Only with foo.") && html.contains("Always there.") && html.contains("Last paragraph."), html);
        }
    }

    @Test
    void conditionalBlockParagraph() { // the content of a conditional block is a paragraph as if the directives were not there
        final var last = """
                 <div class="paragraph">
                 <p>
                last
                 </p>
                 </div>
                """;
        assertRenderingContent("""
                        :foo:

                        ifdef::foo[]
                        conditional line
                        endif::[]

                        last
                        """,
                """
                         <div class="paragraph">
                         <p>
                        conditional line
                         </p>
                         </div>
                        """ + last);
        assertRenderingContent("""
                        ifdef::foo[]
                        conditional line
                        endif::[]

                        last
                        """,
                last);
        assertRenderingContent("""
                        :version: 2

                        ifeval::[{version} > 1]
                        conditional line
                        endif::[]

                        last
                        """,
                """
                         <div class="paragraph">
                         <p>
                        conditional line
                         </p>
                         </div>
                        """ + last);
        assertRenderingContent("""
                        :version: 1

                        ifeval::[{version} > 1]
                        conditional line
                        endif::[]

                        last
                        """,
                last);
    }

    @Test
    void conditionalBlockInAParagraph() { // the directive lines were line ends around the content, the model keeps them as spaces
        final var paragraph = " <div class=\"paragraph\">\n <p>%s</p>\n </div>\n";
        final var opening = List.<Element>of(new Paragraph(List.of(ifdef("foo", text("conditional line ")), text("following line")), Map.of()));
        assertEquals(paragraph.formatted("conditional line following line"), renderModel(opening, Map.of("foo", "")));
        assertEquals(paragraph.formatted("following line"), renderModel(opening, Map.of()));

        final var closing = List.<Element>of(new Paragraph(List.of(text("first line"), ifdef("foo", text(" conditional line"))), Map.of()));
        assertEquals(paragraph.formatted("first line conditional line"), renderModel(closing, Map.of("foo", "")));
        assertEquals(paragraph.formatted("first line"), renderModel(closing, Map.of()));

        final var inline = List.<Element>of(new Paragraph(List.of(ifdef("foo", text("Only with foo. ")), text("Always there.")), Map.of()));
        assertEquals(paragraph.formatted("Only with foo. Always there."), renderModel(inline, Map.of("foo", "")));
        assertEquals(paragraph.formatted("Always there."), renderModel(inline, Map.of()));
    }

    @Test
    void conditionalLinesOfSeveralInlineElementsInAParagraph() { // the parser wraps such a line in a Paragraph, the enclosing paragraph stays the only one
        assertRenderingContent("""
                        == Key

                        [source,bash]
                        ----
                        quarkus ext add security
                        ----

                        The framework provides mechanisms.
                        ifndef::no-webauthn[]
                        You can also use xref:other.adoc#x[mechanisms], such as WebAuthn.
                        endif::no-webauthn[]
                        ifdef::no-webauthn[]
                        You can also use xref:other.adoc#x[mechanisms], such as OIDC.
                        endif::no-webauthn[]
                        Mechanisms depend on xref:idp.adoc[providers].
                        """,
                """
                         <div class="sect1">
                          <h2 id="_key">Key</h2>
                         <div class="sectionbody">
                         <div class="listingblock">
                         <div class="content">
                         <pre class="highlightjs highlight"><code class="language-bash hljs" data-lang="bash">quarkus ext add security
                        </code></pre>
                         </div>
                         </div>
                         <div class="paragraph">
                         <p>The framework provides mechanisms. You can also use <a href="other.html#x">mechanisms</a>, such as WebAuthn. Mechanisms depend on <a href="idp.html">providers</a>.</p>
                         </div>
                         </div>
                         </div>
                        """);
        assertRenderingContent("""
                        :no-webauthn:

                        == Key

                        [source,bash]
                        ----
                        quarkus ext add security
                        ----

                        The framework provides mechanisms.
                        ifndef::no-webauthn[]
                        You can also use xref:other.adoc#x[mechanisms], such as WebAuthn.
                        endif::no-webauthn[]
                        ifdef::no-webauthn[]
                        You can also use xref:other.adoc#x[mechanisms], such as OIDC.
                        endif::no-webauthn[]
                        Mechanisms depend on xref:idp.adoc[providers].
                        """,
                """
                         <div class="sect1">
                          <h2 id="_key">Key</h2>
                         <div class="sectionbody">
                         <div class="listingblock">
                         <div class="content">
                         <pre class="highlightjs highlight"><code class="language-bash hljs" data-lang="bash">quarkus ext add security
                        </code></pre>
                         </div>
                         </div>
                         <div class="paragraph">
                         <p>The framework provides mechanisms. You can also use <a href="other.html#x">mechanisms</a>, such as OIDC. Mechanisms depend on <a href="idp.html">providers</a>.</p>
                         </div>
                         </div>
                         </div>
                        """);
    }

    @Test
    void linksAndCrossReferencesKeepTheSpacingOfTheSource() { // no blank next to a bracket, a quote, a slash or a dot
        assertRenderingContent("""
                        See the guide (link:https://example.com[site]) and 'https://example.org[the other]', or
                        this/link:https://example.com/a[one]/link:https://example.com/b[two].
                        Read xref:other.adoc[the page], (xref:other.adoc#part[its part]) and <<install>>.
                        The link:https://example.com[site] has (<<install,a label>>), <<install,one>> <<install,two>>
                        and <<install,three>><<install,four>>, then https://example.com/c
                        on the next line.

                        * link:https://example.com[site] starts the item
                        * see (<<install,the section>>)

                        link:https://example.com[term]:: link:https://example.org[description]

                        [[install]]
                        == Install (link:https://example.com[site])
                        """,
                """
                         <div class="paragraph">
                         <p>See the guide (<a href="https://example.com">site</a>) and '<a href="https://example.org">the other</a>', or this/<a href="https://example.com/a">one</a>/<a href="https://example.com/b">two</a>. Read <a href="other.html">the page</a>, (<a href="other.html#part">its part</a>) and <a href="#install">Install (site)</a>. The <a href="https://example.com">site</a> has (<a href="#install">a label</a>), <a href="#install">one</a> <a href="#install">two</a> and <a href="#install">three</a><a href="#install">four</a>, then <a href="https://example.com/c">https://example.com/c</a> on the next line.</p>
                         </div>
                         <div class="ulist">
                         <ul>
                          <li>
                         <div class="paragraph">
                         <p><a href="https://example.com">site</a> starts the item</p>
                         </div>
                          </li>
                          <li>
                         <div class="paragraph">
                         <p>see (<a href="#install">the section</a>)</p>
                         </div>
                          </li>
                         </ul>
                         </div>
                         <div class="dlist">
                          <dl>
                            <dt class="hdlist1"><a href="https://example.com">term</a></dt>
                            <dd>
                        <p><a href="https://example.org">description</a></p>
                        </dd>
                          </dl>
                         </div>
                         <div class="sect1">
                          <h2 id="install">Install (<a href="https://example.com">site</a>)</h2>
                         <div class="sectionbody">
                         </div>
                         </div>
                        """);
    }

    @Test
    void linkParagraphsStayApart() { // a link that is a paragraph of its own keeps its line end, a link in a text adds none
        assertRenderingContent("""
                        link:https://example.com[one]

                        xref:other.adoc[two]

                        ====
                        link:https://example.com[three]

                        link:https://example.org[four]
                        ====

                        See (xref:other.adoc[the (link:https://example.com[site]) page]).
                        """,
                """
                         <a href="https://example.com">one</a>
                         <a href="other.html">two</a>
                         <div class="exampleblock">
                          <div class="content">
                         <a href="https://example.com">three</a>
                         <a href="https://example.org">four</a>
                          </div>
                         </div>
                         <div class="paragraph">
                         <p>See (<a href="other.html">the (<a href="https://example.com">site</a>) page</a>).</p>
                         </div>
                        """);
    }

    @Test
    void lineEndNextToAnInlineElement() { // a line that starts or ends with code, bold text or a link keeps its line end
        assertRenderingContent("""
                        The connector converts incoming messages into `Message<T>` instances.
                        `T` depends on the content type.
                        This enables exact assertions with `isEqualTo()`
                        instead of fuzzy matching, and *bold*
                        text, see link:https://example.com[the site]
                        and xref:other.adoc[other]
                        pages.
                        """,
                """
                         <div class="paragraph">
                         <p>The connector converts incoming messages into <code>Message&lt;T&gt;</code> instances. <code>T</code> depends on the content type. This enables exact assertions with <code>isEqualTo()</code> instead of fuzzy matching, and <strong>bold</strong> text, see <a href="https://example.com">the site</a> and <a href="other.html">other</a> pages.</p>
                         </div>
                        """);
    }

    @Test
    void lineEndNextToAConditionalHoldingABlockOrALineBreak() { // the line end does not depend on what the branches hold
        final var block = new Code("code\n", Map.of(), false, List.of());
        final var body = List.<Element>of(
                new Paragraph(List.of(
                        text("first line"),
                        ifdef("foo", text(" cond line")),
                        ifdef("bar", new Macro("image", "x.png", Map.of(), false)),
                        text(" last line.")), Map.of()),
                new Paragraph(List.of(
                        text("first line"),
                        ifdef("foo", text(" cond"), new LineBreak()),
                        text(" "),
                        new Code("code", Map.of(), true, List.of()),
                        text(" after.")), Map.of()),
                new Paragraph(List.of(
                        text("first"),
                        ifdef("foo", new ConditionalBlock(new ConditionalBlock.Ifndef("foo"), List.of(text(" x")), Map.of())),
                        text(" "),
                        new Code("code", Map.of(), true, List.of()),
                        text(".")), Map.of()),
                new Paragraph(List.of(
                        text("before"),
                        ifdef("foo", text(" "), ifdef("bar", text("y ")), text("x")),
                        text(" after.")), Map.of()),
                new Paragraph(List.of(text("a"), ifdef("foo", text(" b"), block), text(" c.")), Map.of()),
                new Paragraph(List.of(ifdef("foo", block, text("d ")), text("e.")), Map.of()));
        assertEquals("""
                 <div class="paragraph">
                 <p>first line cond line last line.</p>
                 </div>
                 <div class="paragraph">
                 <p>first line cond<br>
                 <code>code</code> after.</p>
                 </div>
                 <div class="paragraph">
                 <p>first <code>code</code>.</p>
                 </div>
                 <div class="paragraph">
                 <p>before x after.</p>
                 </div>
                 <div class="paragraph">
                a b <div class="literalblock">
                 <div class="content">
                 <pre>code
                </pre>
                 </div>
                 </div>
                 c. </div>
                 <div class="paragraph">
                 <div class="literalblock">
                 <div class="content">
                 <pre>code
                </pre>
                 </div>
                 </div>
                d e. </div>
                """, renderModel(body, Map.of("foo", "")));
        assertEquals("""
                 <div class="paragraph">
                 <p>first line last line.</p>
                 </div>
                 <div class="paragraph">
                 <p>first line <code>code</code> after.</p>
                 </div>
                 <div class="paragraph">
                 <p>first <code>code</code>.</p>
                 </div>
                 <div class="paragraph">
                 <p>before after.</p>
                 </div>
                 <div class="paragraph">
                 <p>a c.</p>
                 </div>
                 <div class="paragraph">
                 <p>e.</p>
                 </div>
                """, renderModel(body, Map.of()));
    }

    @Test
    void conditionalBlocksOpeningAParagraph() { // a branch that renders nothing leaves no space at the start of the paragraph
        final var body = List.<Element>of(new Paragraph(List.of(
                new ConditionalBlock(new ConditionalBlock.Ifndef("foo"), List.of(text("A ")), Map.of()),
                ifdef("foo", text("B ")),
                text("c")), Map.of()));
        assertEquals("""
                 <div class="paragraph">
                 <p>B c</p>
                 </div>
                """, renderModel(body, Map.of("foo", "")));
        assertEquals("""
                 <div class="paragraph">
                 <p>A c</p>
                 </div>
                """, renderModel(body, Map.of()));
    }

    @Test
    void severalCalloutMarkersOnTheSameLine() { // `a=b <1><2>` in the source
        final var one = new CallOut(1, new Text(List.of(), "one,", Map.of()));
        final var two = new CallOut(2, new Text(List.of(), "two.", Map.of()));
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visitCode(new Code("a=b\n", Map.of("language", "properties"), false, List.of(List.of(one, two))));
        assertTrue(
                renderer.result().contains("a=b <b class=\"conum\">(1)</b><b class=\"conum\">(2)</b>"),
                renderer::result);
    }

    @Test
    void ol() {
        assertRenderingContent("""
                . first
                . second
                . third""", """
                 <div class="olist">
                 <ol>
                  <li>
                 <p>
                first
                 </p>
                  </li>
                  <li>
                 <p>
                second
                 </p>
                  </li>
                  <li>
                 <p>
                third
                 </p>
                  </li>
                 </ol>
                 </div>
                """);
    }

    @Test
    void olLowerAlpha() {
        assertRenderingContent("""
                a. item 1
                b. item 2""", """
                 <div class="olist loweralpha">
                 <ol class="loweralpha" type="a">
                  <li>
                 <p>
                item 1
                 </p>
                  </li>
                  <li>
                 <p>
                item 2
                 </p>
                  </li>
                 </ol>
                 </div>
                """);
    }

    @Test
    void olUpperAlpha() {
        assertRenderingContent("""
                A. item 1
                B. item 2""", """
                 <div class="olist upperalpha">
                 <ol class="upperalpha" type="A">
                  <li>
                 <p>
                item 1
                 </p>
                  </li>
                  <li>
                 <p>
                item 2
                 </p>
                  </li>
                 </ol>
                 </div>
                """);
    }

    @Test
    void olLowerRoman() {
        assertRenderingContent("""
                i) item 1
                ii) item 2""", """
                 <div class="olist lowerroman">
                 <ol class="lowerroman" type="i">
                  <li>
                 <p>
                item 1
                 </p>
                  </li>
                  <li>
                 <p>
                item 2
                 </p>
                  </li>
                 </ol>
                 </div>
                """);
    }

    @Test
    void olUpperRoman() {
        assertRenderingContent("""
                I) item 1
                II) item 2""", """
                 <div class="olist upperroman">
                 <ol class="upperroman" type="I">
                  <li>
                 <p>
                item 1
                 </p>
                  </li>
                  <li>
                 <p>
                item 2
                 </p>
                  </li>
                 </ol>
                 </div>
                """);
    }

    @Test
    void ul() {
        assertRenderingContent("""
                * first
                * second
                * third""", """
                 <div class="ulist">
                 <ul>
                  <li>
                 <p>
                first
                 </p>
                  </li>
                  <li>
                 <p>
                second
                 </p>
                  </li>
                  <li>
                 <p>
                third
                 </p>
                  </li>
                 </ul>
                 </div>
                """);
    }

    @Test
    void ulWithOptions() {
        assertRenderingContent("""
                [role="blog-links blog-links-page"]
                * link:http://localhost:4200/blog/index.html[All posts,role="blog-link-all"]
                * link:http://localhost:4200/blog/page-2.html[Next,role="blog-link-next"]
                """, """
                 <div class="ulist blog-links blog-links-page">
                 <ul>
                  <li>
                 <p><a href="http://localhost:4200/blog/index.html" class="blog-link-all">All posts</a></p>  </li>
                  <li>
                 <p><a href="http://localhost:4200/blog/page-2.html" class="blog-link-next">Next</a></p>  </li>
                 </ul>
                 </div>
                """);
    }

    @Test
    void checkList() {
        assertRenderingContent("""
                * [x] checked item
                * [ ] unchecked item""", """
                  <div class="ulist checklist">
                  <ul class="checklist">
                   <li>
                    <p>&#10003; checked item</p>
                   </li>
                   <li>
                    <p>&#10063; unchecked item</p>
                   </li>
                  </ul>
                  </div>
                 """);
    }

    @Test
    void dl() {
        assertRenderingContent("""
                first:: one
                second:: two""",                 """
                 <div class="dlist">
                  <dl>
                    <dt class="hdlist1">first</dt>
                    <dd>
                <p>one</p>
                </dd>
                    <dt class="hdlist1">second</dt>
                    <dd>
                <p>two</p>
                </dd>
                  </dl>
                 </div>
                """);
    }

    @Test
    void dlWithSemicolons() {
        assertRenderingContent("""
                first;; one
                second;; two""", """
                 <div class="dlist">
                  <dl>
                    <dt class="hdlist1">first</dt>
                    <dd>
                <p>one</p>
                </dd>
                    <dt class="hdlist1">second</dt>
                    <dd>
                <p>two</p>
                </dd>
                  </dl>
                 </div>
                """);
    }

    @Test
    void admonition() {
        assertRenderingContent("NOTE: this is an important note.", """
                 <div class="admonitionblock note">
                  <table>
                    <tbody>
                     <tr>
                      <td class="icon">
                     <div class="title">NOTE</div>
                       </td>
                      <td class="content">
                this is an important note.    </td>
                   </tr>
                      </tbody>
                  </table>
                 </div>
                """);
    }

    @Test
    void admonitionBlock() {
        assertRenderingContent("[WARNING]\n" +
                "====\n" +
                "An admonition block may contain complex content.\n" +
                "====", """
                 <div class="admonitionblock warning">
                  <table>
                    <tbody>
                     <tr>
                      <td class="icon">
                     <div class="title">WARNING</div>
                       </td>
                      <td class="content">
                An admonition block may contain complex content.    </td>
                   </tr>
                      </tbody>
                  </table>
                 </div>
                """);
    }

    @Test
    void groupParagraphsKeptByDefault() { // with keep-paragraphs false, both list items give one paragraph
        final var adoc = """
                [WARNING]
                ====
                **First**

                Second
                ====

                * **First**
                +
                Second
                * **First**Second
                """;
        assertRenderingContent(":keep-paragraphs: false\n\n" + adoc, """
                 <div class="admonitionblock warning">
                  <table>
                    <tbody>
                     <tr>
                      <td class="icon">
                     <div class="title">WARNING</div>
                       </td>
                      <td class="content">
                 <div class="paragraph">
                <strong>First</strong>Second </div>
                    </td>
                   </tr>
                      </tbody>
                  </table>
                 </div>
                 <div class="ulist">
                 <ul>
                  <li>
                 <div class="paragraph">
                <strong>First</strong>Second </div>
                  </li>
                  <li>
                 <div class="paragraph">
                <strong>First</strong>Second </div>
                  </li>
                 </ul>
                 </div>
                """);
        assertRenderingContent(adoc, """
                 <div class="admonitionblock warning">
                  <table>
                    <tbody>
                     <tr>
                      <td class="icon">
                     <div class="title">WARNING</div>
                       </td>
                      <td class="content">
                 <div class="paragraph">
                 <div class="paragraph">
                <strong>First</strong> </div>
                 <div class="paragraph">
                Second </div>
                 </div>
                    </td>
                   </tr>
                      </tbody>
                  </table>
                 </div>
                 <div class="ulist">
                 <ul>
                  <li>
                 <div class="paragraph">
                 <div class="paragraph">
                <strong>First</strong> </div>
                 <div class="paragraph">
                Second </div>
                 </div>
                  </li>
                  <li>
                 <div class="paragraph">
                <strong>First</strong>Second </div>
                  </li>
                 </ul>
                 </div>
                """);
    }

    @Test
    void checklistItemParagraphsKept() { // the item texts stay in the <p> of the checkbox, with the parser attribute false too
        final var html = """
                 <div class="ulist checklist">
                 <ul class="checklist">
                  <li>
                   <p>&#10003; DoneMore</p>
                  </li>
                 </ul>
                 </div>
                """;
        assertRenderingContent("* [x] Done\n+\nMore", html);
        assertRenderingContent(":keep-paragraphs: false\n\n* [x] Done\n+\nMore", html);

        final var link = """
                 <div class="ulist checklist">
                 <ul class="checklist">
                  <li>
                   <p>&#10063; Read <p><a href="https://yupiik.io">the site</a></p></p>
                  </li>
                 </ul>
                 </div>
                """;
        assertRenderingContent("* [ ] Read\n+\nhttps://yupiik.io[the site]", link);
        assertRenderingContent(":keep-paragraphs: false\n\n* [ ] Read\n+\nhttps://yupiik.io[the site]", link);

        final var xref = """
                 <div class="ulist checklist">
                 <ul class="checklist">
                  <li>
                   <p>&#10003; Done <div class="paragraph">
                <a href="#sec">Section</a> </div>
                </p>
                  </li>
                 </ul>
                 </div>
                """;
        assertRenderingContent("* [x] Done\n+\n<<sec,Section>>", xref);
        assertRenderingContent(":keep-paragraphs: false\n\n* [x] Done\n+\n<<sec,Section>>", xref);
    }

    @Test
    void calloutItemParagraphsKept() { // the callout texts keep their role, with the parser attribute false too
        final var adoc = "[source,java]\n----\na(); <1>\n----\n<1> First\n+\n[.extra]\nSecond";
        final var html = """
                 <div class="listingblock">
                 <div class="content">
                 <pre class="highlightjs highlight"><code class="language-java hljs" data-lang="java">a(); <b class="conum">(1)</b>
                </code></pre>
                 </div>
                 </div>
                 <div class="colist arabic">
                  <ol>
                   <li>
                 <span>
                First
                 </span>
                 <span class="extra">
                Second
                 </span>
                   </li>
                  </ol>
                 </div>
                """;
        assertRenderingContent(adoc, html);
        assertRenderingContent(":keep-paragraphs: false\n\n" + adoc, html);
    }

    @Test
    void indexterm() {
        assertRenderingContent("indexterm::[term]\n\nhello", """
                 <a id="indexterm-1"></a>
                 <div class="paragraph">
                 <p>
                hello
                 </p>
                 </div>
                """);
    }

    @Test
    void indexterm2() {
        assertRenderingContent("indexterm2::[primary, secondary]\n\nhello", """
                 <a id="indexterm-1"></a>
                 <div class="paragraph">
                 <p>
                hello
                 </p>
                 </div>
                """);
    }

    @Test
    void inlineCounter() {
        assertRenderingContent("{counter:num} {counter:num} {counter:num}", """
                 <div class="paragraph">
                 <p>1 2 3</p>
                 </div>
                """);
    }

    @Test
    void inlineCounter2() {
        assertRenderingContent("{counter2:num} {counter2:num} {counter2:num}", """
                 <div class="paragraph">
                 <p>0 1 2</p>
                 </div>
                """);
    }

    @Test
    void inlineCounterWithStart() {
        assertRenderingContent("{counter:seq:5} {counter:seq}", """
                 <div class="paragraph">
                 <p>5 6</p>
                 </div>
                """);
    }

    @Test
    void passMacroInParagraph() {
        assertRenderingContent("""
                before pass:[<span style="color: #eee">foo</span>] after
                """, """
                 <div class="paragraph">
                 <p>before <span style="color: #eee">foo</span> after</p>
                 </div>
                """);
    }

    @Test
    void passMacroSubstitutions() {
        assertRenderingContent("""
                :wip: WIP
                c pass:c[<b>raw</b>]
                q pass:q[plain *bold*]
                a pass:a[{wip} only]
                n pass:n[<b>&</b> *bold*]
                m pass:m[text https://example.org]
                """, """
                 <div class="paragraph">
                 <p>c &lt;b&gt;raw&lt;/b&gt; q plain <strong>bold</strong> a WIP only n &lt;b&gt;&amp;&lt;/b&gt; <strong>bold</strong> m text <a href="https://example.org">https://example.org</a></p>
                 </div>
                """);
    }

    @Test
    void passMacroInTableCell() {
        assertRenderingContent("""
                [cols="1,1"]
                |===
                |left pass:[<span style="color: #eee">foo</span>]
                |right

                |pass:q[cell *bold*]
                |d
                |===
                """, """
                 <table class="tableblock frame-all grid-all stretch">
                  <colgroup>
                   <col style="width: 50%;">
                   <col style="width: 50%;">
                  </colgroup>
                  <thead>
                   <tr>
                    <th class="tableblock halign-left">
                left <span style="color: #eee">foo</span>    </th>
                    <th class="tableblock halign-left">
                right    </th>
                   </tr>
                  </thead>
                  <tbody>
                   <tr>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                cell <strong>bold</strong></p>
                    </td>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                d</p>
                    </td>
                   </tr>
                  </tbody>
                 </table>
                """);
    }

    @Test
    void table() {
        assertRenderingContent("""
                [cols="1,1"]
                |===
                |Cell in column 1, header row |Cell in column 2, header row\s
                                
                |Cell in column 1, row 2
                |Cell in column 2, row 2
                                
                |Cell in column 1, row 3
                |Cell in column 2, row 3
                                
                |Cell in column 1, row 4
                |Cell in column 2, row 4
                |===""",                 """
                 <table class="tableblock frame-all grid-all stretch">
                  <colgroup>
                   <col style="width: 50%;">
                   <col style="width: 50%;">
                  </colgroup>
                  <thead>
                   <tr>
                    <th class="tableblock halign-left">
                Cell in column 1, header row    </th>
                    <th class="tableblock halign-left">
                Cell in column 2, header row    </th>
                   </tr>
                  </thead>
                  <tbody>
                   <tr>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                Cell in column 1, row 2</p>
                    </td>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                Cell in column 2, row 2</p>
                    </td>
                   </tr>
                   <tr>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                Cell in column 1, row 3</p>
                    </td>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                Cell in column 2, row 3</p>
                    </td>
                   </tr>
                   <tr>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                Cell in column 1, row 4</p>
                    </td>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                Cell in column 2, row 4</p>
                    </td>
                   </tr>
                  </tbody>
                 </table>
                """);
    }

    @Test
    void quoteWithAttributionAndCitetitle() {
        assertRenderingContent("""
                [quote, Albert Einstein, Relativity]
                ____
                A man should look for what is, and not for what he thinks should be.
                ____
                """, """
                 <div class="quoteblock">
                  <blockquote>
                A man should look for what is, and not for what he thinks should be.  </blockquote>
                  <div class="attribution">
                &#8212; Albert Einstein<br>
                <cite>Relativity</cite>
                  </div>
                 </div>""");
    }

    @Test
    void quote() {
        assertRenderingContent("""
                > > What's new?
                >
                > I've got Markdown in my AsciiDoc!
                >
                > > Like what?
                >
                > * Blockquotes
                > * Headings
                > * Fenced code blocks
                >
                > > Is there more?
                >
                > Yep. AsciiDoc and Markdown share a lot of common syntax already.""", """
                 <div>
                  <blockquote>
                 <div>
                  <blockquote>
                What's new?  </blockquote>
                 </div>I've got Markdown in my AsciiDoc! <div>
                  <blockquote>
                Like what?  </blockquote>
                 </div> <div class="ulist">
                 <ul>
                  <li>
                 <p>
                Blockquotes
                 </p>
                  </li>
                  <li>
                 <p>
                Headings
                 </p>
                  </li>
                  <li>
                 <p>
                Fenced code blocks
                 </p>
                  </li>
                 </ul>
                 </div>
                 <div>
                  <blockquote>
                Is there more?  </blockquote>
                 </div>Yep. AsciiDoc and Markdown share a lot of common syntax already.  </blockquote>
                 </div>""");
    }

    @Test
    void passthrough() {
        assertRenderingContent("""
                ++++
                <div id="test">Content</div>
                ++++""", """
                                
                <div id="test">Content</div>
                """);
    }

    @Test
    void stem() {
        assertRenderingContent("""
                = Some formulas
                
                [stem]
                ++++
                sqrt(4) = 2
                ++++
                                
                And inline stem:[[[a,b\\],[c,d\\]\\]((n),(k))] too.
                """, """
                 <div class="sect0">
                  <h1 id="_some_formulas">Some formulas</h1>
                 <div class="sectionbody">
                 <div class="stemblock">
                  <div class="content">
                 \\$sqrt(4) = 2\\$   </div>
                 </div>
                 <div class="paragraph">
                 <p>And inline  \\$[[a,b\\],[c,d\\]\\]((n),(k))\\$  too.</p>
                 </div>
                 </div>
                 </div>
                """);
    }

    @Test
    void stemLatexmathBlock() {
        assertRenderingContent("""
                [latexmath]
                ++++
                \\sqrt{4} = 2
                ++++
                """, """
                 <div class="stemblock">
                  <div class="content">
                 \\[\\sqrt{4} = 2\\]   </div>
                 </div>
                """);
    }

    @Test
    void stemAsciimathBlock() {
        assertRenderingContent("""
                [asciimath]
                ++++
                sqrt(4) = 2
                ++++
                """, """
                 <div class="stemblock">
                  <div class="content">
                 \\$sqrt(4) = 2\\$   </div>
                 </div>
                """);
    }

    @Test
    void stemWithSemicolon() {
        assertRenderingContent("""        
                And inline stem:[a:b/2].
                """, """
                 <div class="paragraph">
                 <p>And inline  \\$a:b/2\\$ .</p>
                 </div>
                """);
    }

    @Test
    void xref() {
        assertRenderingContent("xref:foo.adoc[Bar]", " <a href=\"foo.html\">Bar</a>\n");
    }

    @Test
    void xrefAttrs() {
        assertRenderingContent("""
                :relfileprefix: ../
                :relfilesuffix: /
                
                xref:foo.adoc[Bar]
                    """,
                " <a href=\"../foo/\">Bar</a>\n");
    }

    @Test
    void blockAnchor() {
        assertRenderingContent("""
                [[install]]
                == Install

                [[configuration]]
                [NOTE]
                ====
                Configure it.
                ====
                """,
                """
                         <div class="sect1">
                          <h2 id="install">Install</h2>
                         <div class="sectionbody">
                         <div id="configuration" class="admonitionblock note">
                          <table>
                            <tbody>
                             <tr>
                              <td class="icon">
                             <div class="title">NOTE</div>
                               </td>
                              <td class="content">
                        Configure it.    </td>
                           </tr>
                              </tbody>
                          </table>
                         </div>
                         </div>
                         </div>
                        """);
    }


    @Test
    void embeddedImage(@TempDir final Path work) throws IOException {
        final var base64 = "iVBORw0KGgoAAAANSUhEUgAAACQAAAAkCAYAAADhAJiYAAAAAXNSR0IArs4c6QAAAIRlWElmTU0AKgAAAAgABQESAAMAAAABAAEAAAEaAAUAAAABAAAASgEbAAUAAAABAAAAUgEoAAMAAAABAAIAAIdpAAQAAAABAAAAWgAAAAAAAACWAAAAAQAAAJYAAAABAAOgAQADAAAAAQABAACgAgAEAAAAAQAAACSgAwAEAAAAAQAAACQAAAAAWFiVFgAAAAlwSFlzAAAXEgAAFxIBZ5/SUgAAAVlpVFh0WE1MOmNvbS5hZG9iZS54bXAAAAAAADx4OnhtcG1ldGEgeG1sbnM6eD0iYWRvYmU6bnM6bWV0YS8iIHg6eG1wdGs9IlhNUCBDb3JlIDUuNC4wIj4KICAgPHJkZjpSREYgeG1sbnM6cmRmPSJodHRwOi8vd3d3LnczLm9yZy8xOTk5LzAyLzIyLXJkZi1zeW50YXgtbnMjIj4KICAgICAgPHJkZjpEZXNjcmlwdGlvbiByZGY6YWJvdXQ9IiIKICAgICAgICAgICAgeG1sbnM6dGlmZj0iaHR0cDovL25zLmFkb2JlLmNvbS90aWZmLzEuMC8iPgogICAgICAgICA8dGlmZjpPcmllbnRhdGlvbj4xPC90aWZmOk9yaWVudGF0aW9uPgogICAgICA8L3JkZjpEZXNjcmlwdGlvbj4KICAgPC9yZGY6UkRGPgo8L3g6eG1wbWV0YT4KTMInWQAACC9JREFUWAm1WHuMXFUZ/92Zfczszmu7rlowgCZC20TXpA1afND6QqFbEGlNFF8pUohRREGqS0wLcWspJkI0kbd/NIKLJs7e2ZZX3YKPaG01qCGoaazBUOxj595578zcOf6+c++5Ozu7Lbs1Pcmde+53vu873/t8Z4D/Z2xXkXnkagHYPKRzATDCPFcYhO38nM9+2CdX6K3GVfRcbHlmnlOqSyPY+Sx+qxQO8LGdl2aJlDU7X/xsvskXQyvCrLeayLlXIJbYiLyrUOSTSK+E7X5VszgEX+DF8GvDOTuBRBgZSu1CjPu28AfOJ6G5qe/gKXcZ1lgNGLe2bfh606ULdEh1a6Y59yvoTw2jJrKpbVD1G1CglZLpQdTV3RpnOc5xLBmNxQI59ziel7hxs6HWOWd3EEst2PlhDV9igC/NQkbjRusuJFJDKBYagHVHKFB/egeKzjGk0gxo654Qfk4mRtN9pXcym1qBJe7Ve0mQP3DId6XtfAn7PYVn6grZ/LXh+iKFWpqFhGmzuVtboFh4Fa3GDr1PEn6Ki0tHMg+hUjyIXsoXiYwx2CM6I9XZlYGF9ZitOZ/QmosFxBIyxlVPSLR9yk/1vcXLsa+sMKVr0za9bpIhRD7bidFMtLedl/1Adg5qdibIs/mNDO7PaJg5Omzn8QDXxVMnls/BP4Msr++yw0GBW+1+k4XvElQqzPLo7f4GlmTT1zGQyWIgtQc558ewCJMRYSkouBW6N4V615iGXe5XKj0/qx9jgV9Qw5zjBBo/EfLKls+j1WqYLCpMOB6emaErT60N1yfyO7TbJgtcP/UeDTfJESLNnZzZQssP+4Wtp/u7tE5aa9yk5mZEmjuRTvei5Z1kWB9DN8PJ6tptltF1coxHylEkkgL3y8BLUOH6kiZTQYBOuu/WFpAAzbl+Vgkju7BWw18gfCL/NUy6H8OvOH+uKXjXh3vZ7qc1rB3+QFDtQ6TFTMLgzL+gXTXh/At7VW9ImnN/E7jwCPb+04dPOM8HsKN0VSzEncjPwg0Pkywhkj9Z2GVS5CQ4JXPiyfej4dHk1iiutGY0mZ3/HGL970Wd55iGv92Hw7oNxSLo3gtRcr4d7mVFbg/hnnOnhptkCZFONzGSiyY5WkXOqxw1N2P8lTgD+d+BJaY0WILfuMHOPxqslTFZvdCQkeaRAF5hArxVw40XQiQmZ9vcnz4YpLlXGKWmF6FEjZXlp7lgxJJ38kS/gOeYUPvwVTqkaUaOenMUBafAdO9jB/A9DZOfSH2UAe4SHueXDz9wYP7+IYFMxsf9rBINbKfia5T/SYiTc97GgK0G59hDGm7OMPkw1XjS2aYDPMd2xHY+FNLbzrd0GdhXkTLxQQ03yRMgdUi4KQCrHbRCnGnuIKZuCRkq7EIyFaOmDnqioxp+bLVvGflYDWmOgD+m70HZPYLzU/xos+5IZidK7suI00gRdZfGXbeO9LPn3Nw2c1NQIyxLnMDBZr0WeRy56Z1ANIVo13UBxi5ckTyu42YrO0MzLEvxbItis+WxLNyK/xRXYCTt1yV7+n3cdytR34imlmGlzk6LiSJxq/ej+IaXfhtmWecjjI+f0UoDkKPTKQNes4TevgRmyn/DyMA7NL6462JW6fXrfcsI/RB5mhZXkHKOqHkremJrkWR1EPELbpOwm7Ax80iogGbYKZAAJWO2M+Wffq0f9Z7P0rY3oS85DIverUiAq9f47EF35GF8PPV3zUc0fJIqiGVkZE+cx8p8A0vCFvSlLkCL8taqsvYPWKSt1x7GtW8+7luGVm0bcy1kFoylzPcvT12GaIRHhjWCTNqHOtSS+vP5IXug/Ro46ayBp75MQa7jkZLQ9i/XaJUZD9FoFJ63mrh/0ride2jgQhYKFiC9zXa6YiL/BTL+M930IvYWV8Fr3UwzXY94IsMGTCwGVEu/47uEnt6P0jV0L41RLdW5+ARa1h4G8GNIZ86H6+TIZ2Re7Jk9T/sW6WWIAE9Xlb4ImvuWIZKG3uYJL6f9sw2l21bbmWF1l7Psp9rlBtfO36LLgLS1dmFEg03TZ3CCd0fad6x63r2IUeNp979s6h/Uq1m6xc7/gEF5DS0UoaV6Uat4tEgDsb4edLF1Va0PoBG7nz31ek0zMnAfy8BhxGXN84uiDvzZdDc7z48hcysVTWLxCbYWrL61G+ndF0l0Nzl+GMvSER0fpwpyhh3gs44x1ktXSSwNYzD9Br4B9mdoNn7PxBij2xpoqRwzN8pz7jZsGPi+vhhsXTNbNkgyVyBdD4JaEnf/inj/SlTLJeIdofbD6KOGjAwyfJWke9jk34dIb52Z8wotFUO5dCm6jv8FraFv0IKfZ3ZejBidIDRF3vst602MsUE0ai5mGivxyaFjYVYTRcZcl0nqyujLX4Z+3tOrpSqZJDCQHtbBO02zl92tqDYuYbbcgauHePNQGZ2+EtyK8yt58m/IjKGaXoVqcTPdPYUKdRrMrKI7eautlXiepdHTfZXey9z19Ac6/hDYxFu6jAqopXMUyzIX8Y+EFqYdG1HrRxTi2YCOAc9uQNoRS9GnfMS1URUUSHYEm60qcZ/Uj+1einzhZsbWp5htCRQKNbQiv9a8boQHqd/BmGshKf1SGDcvcxHtXgvH2QKrNYyNA9fgKgojLpXqLO+Duub6bKLdfehnSVdSPWW8RVLe4kHaRVze1dIHsSH9RcJWsBPYAq/+LlzNoip7mUuBT3iaX0FsH1IGOk5lvaHBkTSXnil7gs0zhwjcPjQ9hWsfnXu0ry04FwLfGnOFm4PcsbGsdQrTjr8Inv8D6yTlAwxy6EMAAAAASUVORK5CYII=";
        Files.createDirectories(work.resolve("images"));
        Files.write(work.resolve("images/img.png"), Base64.getDecoder().decode(base64));
        final var doc = new Parser().parseBody("""
                = Test
                                
                image::img.png[logo]
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAssetsBase(work)
                .setAttributes(Map.of("noheader", "true", "data-uri", "", "imagesdir", "images")));
        renderer.visitBody(doc);
        assertEquals("""
                 <div class="sect0">
                  <h1 id="_test">Test</h1>
                 <div class="sectionbody">
                 <div class="imageblock">
                 <div class="content">
                 <img src="data:image/png;base64,$base64" alt="logo">
                 </div>
                 </div>
                 </div>
                 </div>
                """.replace("$base64", base64), renderer.result());
    }

    @Test
    void imageWidthAndHeight() {
        final var doc = new Parser().parseBody("""
                = Test
                                
                image::img.png[logo,width=80,height=150,.center.w80]
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visitBody(doc);
        assertEquals("""
                 <div class="sect0">
                  <h1 id="_test">Test</h1>
                 <div class="sectionbody">
                 <div class="imageblock center w80">
                 <div class="content">
                 <img src="img.png" alt="logo" width="80" height="150">
                 </div>
                 </div>
                 </div>
                 </div>
                """, renderer.result());
    }

    @Test
    void imageNoDefaultAlt() {
        final var doc = new Parser().parseBody("""
                = Test
                                
                image::img.png[alt=logo, TUTU]
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visitBody(doc);
        assertEquals("""
                 <div class="sect0">
                  <h1 id="_test">Test</h1>
                 <div class="sectionbody">
                 <div class="imageblock">
                 <div class="content">
                 <img src="img.png" alt="logo">
                 </div>
                 </div>
                 </div>
                 </div>
                """, renderer.result());
    }

    @Test
    void imageRole() {
        final var doc = new Parser().parseBody("""
                = Test
                                
                image::img.png[logo,.center.w80]
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visitBody(doc);
        assertEquals("""
                 <div class="sect0">
                  <h1 id="_test">Test</h1>
                 <div class="sectionbody">
                 <div class="imageblock center w80">
                 <div class="content">
                 <img src="img.png" alt="logo">
                 </div>
                 </div>
                 </div>
                 </div>
                """, renderer.result());
    }

    @Test
    void imageUnderscores() {
        final var doc = new Parser().parseBody("""
                = Test
                                
                * image:Apache_Feather_Logo.png[romain_asf,role="w32"] link:https://home.apache.org/committer-index.html#rmannibucau[ASF Member]
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visitBody(doc);
        assertEquals("""
                 <div class="sect0">
                  <h1 id="_test">Test</h1>
                 <div class="sectionbody">
                 <div class="ulist">
                 <ul>
                  <li>
                 <div class="paragraph">
                 <p> <span class="image w32"><img src="Apache_Feather_Logo.png" alt="romain_asf"></span>
                 <a href="https://home.apache.org/committer-index.html#rmannibucau">ASF Member</a></p>
                 </div>
                  </li>
                 </ul>
                 </div>
                 </div>
                 </div>
                """, renderer.result());
    }

    @Test
    void imageLink() {
        final var doc = new Parser().parseBody("""
                image::img.png[logo,link=www.website.com]
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                                                               .setAttributes(Map.of("noheader", "true")));
        renderer.visitBody(doc);

        assertEquals("""
                 <div class="imageblock">
                 <div class="content">
                 <a href="www.website.com">
                  <img src="img.png" alt="logo">
                 </a>
                 </div>
                 </div>
                """, renderer.result());
    }

    @Test
    void imageLinkMacro() {
        final var doc = new Parser().parseBody("""
                [link=www.website.com]
                image::img.png[LogoWithMacro]
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                                                               .setAttributes(Map.of("noheader", "true")));
        renderer.visitBody(doc);

        assertEquals("""
                 <div class="imageblock">
                 <div class="content">
                 <a href="www.website.com">
                  <img src="img.png" alt="LogoWithMacro">
                 </a>
                 </div>
                 </div>
                """, renderer.result());
    }

    @Test
    void imageWithLinkTarget() {
        final var doc = new Parser().parseBody("""
                image::img.png[MyImage,link=www.website.com,window=_blank]
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                                                               .setAttributes(Map.of("noheader", "true")));
        renderer.visitBody(doc);

        assertEquals("""
                 <div class="imageblock">
                 <div class="content">
                 <a href="www.website.com" target="_blank" rel="noopener">
                  <img src="img.png" alt="MyImage">
                 </a>
                 </div>
                 </div>
                """, renderer.result());
    }

    @Test
    void imageWithLinkNoFollowOption() {
        final var doc = new Parser().parseBody("""
                image::img.png[MyImage,link=www.website.com,opts=nofollow]
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                                                               .setAttributes(Map.of("noheader", "true")));
        renderer.visitBody(doc);

        assertEquals("""
                 <div class="imageblock">
                 <div class="content">
                 <a href="www.website.com" rel="nofollow">
                  <img src="img.png" alt="MyImage">
                 </a>
                 </div>
                 </div>
                """, renderer.result());
    }

    @Test
    void imageWithLinkAllOptions() {
        final var doc = new Parser().parseBody("""
                image::img.png[MyImage,link=www.website.com,opts=nofollow,noopener]
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                                                               .setAttributes(Map.of("noheader", "true")));
        renderer.visitBody(doc);

        assertEquals("""
                 <div class="imageblock">
                 <div class="content">
                 <a href="www.website.com" rel="nofollow noopener">
                  <img src="img.png" alt="MyImage">
                 </a>
                 </div>
                 </div>
                """, renderer.result());
    }

    @Test
    void carbonNowImage() {
        final var doc = new Parser().parseBody("""
                = Test
                                
                [source,carbonNowBaseUrl="auto",alt="image"]
                ----
                public record UserId(String name) {}
                ----
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "data-uri", "false"/*true would mean we depend on the http url at test time, we don't want that*/)));
        renderer.visitBody(doc);
        assertEquals("""
                 <div class="sect0">
                  <h1 id="_test">Test</h1>
                 <div class="sectionbody">
                                
                  <iframe
                    src="https://carbon.now.sh/embed?bg=rgba%28171%2C184%2C195%2C100%29&t=vscode&wt=none&l=text%2Fx-java&width=680&ds=true&dsyoff=20px&dsblur=68px&wc=true&wa=true&pv=48px&ph=32px&ln=true&fl=1&fm=Droid+Sans+Mono&fs=13px&lh=133%25&si=false&es=2x&wm=false&code=public+record+UserId%28String+name%29+%7B%7D%0A"
                    style="width: 1024px; height: 473px; border:0; transform: scale(1); overflow:hidden;"
                    sandbox="allow-scripts allow-same-origin">
                  </iframe>
                 </div>
                 </div>
                """, renderer.result());
    }

    @Test
    void imageWithAnEmptyAltKeepsIt() { // alt="" marks a decorative image, as asciidoctor writes it; without an alt, or with a blank one, the file name is the alt as before
        assertRenderingContent("See image:a.png[alt=\"\"], image:b.png[] and image:c.png[alt=\"  \"] here.", """
                 <div class="paragraph">
                 <p>See  <span class="image"><img src="a.png" alt=""></span>
                ,  <span class="image"><img src="b.png" alt="b"></span>
                 and  <span class="image"><img src="c.png" alt="c"></span>
                 here.</p>
                 </div>
                """);
    }

    @Test
    void ascii2svgEmptyOptionsAreTheDefaults() { // tabWidth=, scaleX= and font= are empty values, which the diagram reads as its defaults
        final var diagram = """
                ....
                .---.
                | a |
                '---'
                ....
                """;
        final var defaults = renderBody("[a2s, format=\"svg\"]\n" + diagram);
        assertTrue(defaults.contains("data:image/svg+xml;base64,"), defaults);
        assertEquals(defaults, renderBody("[a2s, format=\"svg\", tabWidth=, scaleX=, font=]\n" + diagram));
        final var scaled = renderBody("[a2s, format=\"svg\", scaleX=1]\n" + diagram);
        assertTrue(!scaled.equals(defaults) && !renderBody("[a2s, format=\"svg\", scaleX=1, scaleY=40]\n" + diagram).equals(scaled), scaled); // scaleY is read on its own
    }

    private String renderBody(final String adoc) {
        return render(adoc, null, UnaryOperator.identity());
    }

    @Test
    void ascii2svg() {
        assertRenderingContent("""
                = Test
                                
                [a2s, format="svg"]
                ....
                .-------------------------.
                |                         |
                | .---.-. .-----. .-----. |
                | | .-. | +-->  | |  <--| |
                | | '-' | |  <--| +-->  | |
                | '---'-' '-----' '-----' |
                |  ascii     2      svg   |
                |                         |
                '-------------------------'
                ....
                """, """
                 <div class="sect0">
                  <h1 id="_test">Test</h1>
                 <div class="sectionbody">
                 <img src="data:image/svg+xml;base64,PCFET0NUWVBFIHN2ZyBQVUJMSUMgIi0vL1czQy8vRFREIFNWRyAxLjEvL0VOIiAiaHR0cDovL3d3dy53My5vcmcvR3JhcGhpY3MvU1ZHLzEuMS9EVEQvc3ZnMTEuZHRkIj4KPHN2ZyB3aWR0aD0iMjUycHgiIGhlaWdodD0iMTYwcHgiIHZlcnNpb249IjEuMSIgeG1sbnM9Imh0dHA6Ly93d3cudzMub3JnLzIwMDAvc3ZnIiB4bWxuczp4bGluaz0iaHR0cDovL3d3dy53My5vcmcvMTk5OS94bGluayI+CjxkZWZzPgogICAgPGZpbHRlciBpZD0iZHNGaWx0ZXIiIHdpZHRoPSIxNTAlIiBoZWlnaHQ9IjE1MCUiPgogICAgICA8ZmVPZmZzZXQgcmVzdWx0PSJvZmZPdXQiIGluPSJTb3VyY2VHcmFwaGljIiBkeD0iMiIgZHk9IjIiLz4KICAgICAgPGZlQ29sb3JNYXRyaXggcmVzdWx0PSJtYXRyaXhPdXQiIGluPSJvZmZPdXQiIHR5cGU9Im1hdHJpeCIgdmFsdWVzPSIwLjIgMCAwIDAgMCAwIDAuMiAwIDAgMCAwIDAgMC4yIDAgMCAwIDAgMCAxIDAiLz4KICAgICAgPGZlR2F1c3NpYW5CbHVyIHJlc3VsdD0iYmx1ck91dCIgaW49Im1hdHJpeE91dCIgc3RkRGV2aWF0aW9uPSIzIi8+CiAgICAgIDxmZUJsZW5kIGluPSJTb3VyY2VHcmFwaGljIiBpbjI9ImJsdXJPdXQiIG1vZGU9Im5vcm1hbCIvPgogICAgPC9maWx0ZXI+CiAgICA8bWFya2VyIGlkPSJpUG9pbnRlciIKICAgICAgdmlld0JveD0iMCAwIDEwIDEwIiByZWZYPSI1IiByZWZZPSI1IgogICAgICBtYXJrZXJVbml0cz0ic3Ryb2tlV2lkdGgiCiAgICAgIG1hcmtlcldpZHRoPSI4IiBtYXJrZXJIZWlnaHQ9IjE1IgogICAgb3JpZW50PSJhdXRvIj4KICAgIDxwYXRoIGQ9Ik0gMTAgMCBMIDEwIDEwIEwgMCA1IHoiIC8+CiAgPC9tYXJrZXI+CiAgPG1hcmtlciBpZD0iUG9pbnRlciIKICAgIHZpZXdCb3g9IjAgMCAxMCAxMCIgcmVmWD0iNSIgcmVmWT0iNSIKICAgIG1hcmtlclVuaXRzPSJzdHJva2VXaWR0aCIKICAgIG1hcmtlcldpZHRoPSI4IiBtYXJrZXJIZWlnaHQ9IjE1IgogICAgb3JpZW50PSJhdXRvIj4KICAgIDxwYXRoIGQ9Ik0gMCAwIEwgMTAgNSBMIDAgMTAgeiIgLz4KICA8L21hcmtlcj4KPC9kZWZzPiAgPGcgaWQ9ImNsb3NlZCIgc3Ryb2tlPSIjMDAwIiBzdHJva2Utd2lkdGg9IjIiIGZpbGw9Im5vbmUiPgogICAgPHBhdGggaWQ9ImNsb3NlZDAiIGZpbGw9IiNmZmYiIGQ9Ik0gNC41IDE4LjAgUSA0LjUgOC4wIDE0LjUgOC4wIEwgMTMuNSA4LjAgIEwgMjIuNSA4LjAgIEwgMzEuNSA4LjAgIEwgNDAuNSA4LjAgIEwgNDkuNSA4LjAgIEwgNTguNSA4LjAgIEwgNjcuNSA4LjAgIEwgNzYuNSA4LjAgIEwgODUuNSA4LjAgIEwgOTQuNSA4LjAgIEwgMTAzLjUgOC4wICBMIDExMi41IDguMCAgTCAxMjEuNSA4LjAgIEwgMTMwLjUgOC4wICBMIDEzOS41IDguMCAgTCAxNDguNSA4LjAgIEwgMTU3LjUgOC4wICBMIDE2Ni41IDguMCAgTCAxNzUuNSA4LjAgIEwgMTg0LjUgOC4wICBMIDE5My41IDguMCAgTCAyMDIuNSA4LjAgIEwgMjExLjUgOC4wICBMIDIyMC41IDguMCAgTCAyMjkuNSA4LjAgIEwgMjI4LjUgOC4wIFEgMjM4LjUgOC4wIDIzOC41IDE4LjAgIEwgMjM4LjUgMjQuMCAgTCAyMzguNSA0MC4wICBMIDIzOC41IDU2LjAgIEwgMjM4LjUgNzIuMCAgTCAyMzguNSA4OC4wICBMIDIzOC41IDEwNC4wICBMIDIzOC41IDEyMC4wICBMIDIzOC41IDEyNi4wIFEgMjM4LjUgMTM2LjAgMjI4LjUgMTM2LjAgIEwgMjI5LjUgMTM2LjAgIEwgMjIwLjUgMTM2LjAgIEwgMjExLjUgMTM2LjAgIEwgMjAyLjUgMTM2LjAgIEwgMTkzLjUgMTM2LjAgIEwgMTg0LjUgMTM2LjAgIEwgMTc1LjUgMTM2LjAgIEwgMTY2LjUgMTM2LjAgIEwgMTU3LjUgMTM2LjAgIEwgMTQ4LjUgMTM2LjAgIEwgMTM5LjUgMTM2LjAgIEwgMTMwLjUgMTM2LjAgIEwgMTIxLjUgMTM2LjAgIEwgMTEyLjUgMTM2LjAgIEwgMTAzLjUgMTM2LjAgIEwgOTQuNSAxMzYuMCAgTCA4NS41IDEzNi4wICBMIDc2LjUgMTM2LjAgIEwgNjcuNSAxMzYuMCAgTCA1OC41IDEzNi4wICBMIDQ5LjUgMTM2LjAgIEwgNDAuNSAxMzYuMCAgTCAzMS41IDEzNi4wICBMIDIyLjUgMTM2LjAgIEwgMTMuNSAxMzYuMCAgTCAxNC41IDEzNi4wIFEgNC41IDEzNi4wIDQuNSAxMjYuMCAgTCA0LjUgMTIwLjAgIEwgNC41IDEwNC4wICBMIDQuNSA4OC4wICBMIDQuNSA3Mi4wICBMIDQuNSA1Ni4wICBMIDQuNSA0MC4wICBMIDQuNSAyNC4wIFoiIC8+CiAgICA8cGF0aCBpZD0iY2xvc2VkMSIgZmlsbD0iI2ZmZiIgZD0iTSAyMi41IDUwLjAgUSAyMi41IDQwLjAgMzIuNSA0MC4wIEwgMzEuNSA0MC4wICBMIDQwLjUgNDAuMCAgTCA0OS41IDQwLjAgIEwgNTguNSA0MC4wICBMIDY3LjUgNDAuMCAgTCA2Ni41IDQwLjAgUSA3Ni41IDQwLjAgNzYuNSA1MC4wICBMIDc2LjUgNTYuMCAgTCA3Ni41IDcyLjAgIEwgNzYuNSA3OC4wIFEgNzYuNSA4OC4wIDY2LjUgODguMCAgTCA2Ny41IDg4LjAgIEwgNTguNSA4OC4wICBMIDQ5LjUgODguMCAgTCA0MC41IDg4LjAgIEwgMzEuNSA4OC4wICBMIDMyLjUgODguMCBRIDIyLjUgODguMCAyMi41IDc4LjAgIEwgMjIuNSA3Mi4wICBMIDIyLjUgNTYuMCBaIiAvPgogICAgPHBhdGggaWQ9ImNsb3NlZDMiIGZpbGw9IiNmZmYiIGQ9Ik0gOTQuNSA1MC4wIFEgOTQuNSA0MC4wIDEwNC41IDQwLjAgTCAxMDMuNSA0MC4wICBMIDExMi41IDQwLjAgIEwgMTIxLjUgNDAuMCAgTCAxMzAuNSA0MC4wICBMIDEzOS41IDQwLjAgIEwgMTM4LjUgNDAuMCBRIDE0OC41IDQwLjAgMTQ4LjUgNTAuMCAgTCAxNDguNSA1Ni4wICBMIDE0OC41IDcyLjAgIEwgMTQ4LjUgNzguMCBRIDE0OC41IDg4LjAgMTM4LjUgODguMCAgTCAxMzkuNSA4OC4wICBMIDEzMC41IDg4LjAgIEwgMTIxLjUgODguMCAgTCAxMTIuNSA4OC4wICBMIDEwMy41IDg4LjAgIEwgMTA0LjUgODguMCBRIDk0LjUgODguMCA5NC41IDc4LjAgIEwgOTQuNSA3Mi4wICBMIDk0LjUgNTYuMCBaIiAvPgogICAgPHBhdGggaWQ9ImNsb3NlZDUiIGZpbGw9IiNmZmYiIGQ9Ik0gMTY2LjUgNTAuMCBRIDE2Ni41IDQwLjAgMTc2LjUgNDAuMCBMIDE3NS41IDQwLjAgIEwgMTg0LjUgNDAuMCAgTCAxOTMuNSA0MC4wICBMIDIwMi41IDQwLjAgIEwgMjExLjUgNDAuMCAgTCAyMTAuNSA0MC4wIFEgMjIwLjUgNDAuMCAyMjAuNSA1MC4wICBMIDIyMC41IDU2LjAgIEwgMjIwLjUgNzIuMCAgTCAyMjAuNSA3OC4wIFEgMjIwLjUgODguMCAyMTAuNSA4OC4wICBMIDIxMS41IDg4LjAgIEwgMjAyLjUgODguMCAgTCAxOTMuNSA4OC4wICBMIDE4NC41IDg4LjAgIEwgMTc1LjUgODguMCAgTCAxNzYuNSA4OC4wIFEgMTY2LjUgODguMCAxNjYuNSA3OC4wICBMIDE2Ni41IDcyLjAgIEwgMTY2LjUgNTYuMCBaIiAvPgogIDwvZz4KICA8ZyBpZD0ibGluZXMiIHN0cm9rZT0iIzAwMCIgc3Ryb2tlLXdpZHRoPSIyIiBmaWxsPSJub25lIj4KICAgIDxwYXRoIGlkPSJvcGVuMiIgZD0iTSAyMi41IDUwLjAgUSAyMi41IDQwLjAgMzIuNSA0MC4wIEwgMzEuNSA0MC4wICBMIDQwLjUgNDAuMCAgTCA0OS41IDQwLjAgIEwgNTguNSA0MC4wICBMIDY3LjUgNDAuMCAgTCA2Ni41IDQwLjAgUSA3Ni41IDQwLjAgNzYuNSA1MC4wICBMIDc2LjUgNTYuMCAgTCA3Ni41IDcyLjAgIEwgNzYuNSA3OC4wIFEgNzYuNSA4OC4wIDY2LjUgODguMCAgTCA2Ny41IDg4LjAgIEwgNjguNSA4OC4wIFEgNTguNSA4OC4wIDU4LjUgNzguMCAgTCA1OC41IDgyLjAgUSA1OC41IDcyLjAgNDguNSA3Mi4wICBMIDQ5LjUgNzIuMCAgTCA1MC41IDcyLjAgUSA0MC41IDcyLjAgNDAuNSA2Mi4wICBMIDQwLjUgNjYuMCBRIDQwLjUgNTYuMCA1MC41IDU2LjAgIEwgNDkuNSA1Ni4wICBMIDQ4LjUgNTYuMCBRIDU4LjUgNTYuMCA1OC41IDQ2LjAgIiAvPgogICAgPHBhdGggaWQ9Im9wZW40IiBtYXJrZXItZW5kPSJ1cmwoI1BvaW50ZXIpIiAgZD0iTSAxNjYuNSA1MC4wIFEgMTY2LjUgNDAuMCAxNzYuNSA0MC4wIEwgMTc1LjUgNDAuMCAgTCAxODQuNSA0MC4wICBMIDE5My41IDQwLjAgIEwgMjAyLjUgNDAuMCAgTCAyMTEuNSA0MC4wICBMIDIxMC41IDQwLjAgUSAyMjAuNSA0MC4wIDIyMC41IDUwLjAgIEwgMjIwLjUgNTYuMCAgTCAyMjAuNSA3Mi4wICBMIDIyMC41IDc4LjAgUSAyMjAuNSA4OC4wIDIxMC41IDg4LjAgIEwgMjExLjUgODguMCAgTCAyMDIuNSA4OC4wICBMIDE5My41IDg4LjAgIEwgMTg0LjUgODguMCAgTCAxNzUuNSA4OC4wICBMIDE3Ni41IDg4LjAgUSAxNjYuNSA4OC4wIDE2Ni41IDc4LjAgIEwgMTY2LjUgNzIuMCAgTCAxNzUuNSA3Mi4wICBMIDE4NC41IDcyLjAgIEwgMTkzLjUgNzIuMCAiIC8+CiAgICA8cGF0aCBpZD0ib3BlbjYiIG1hcmtlci1lbmQ9InVybCgjUG9pbnRlcikiICBkPSJNIDk0LjUgNTYuMCBMIDEwMy41IDU2LjAgIEwgMTEyLjUgNTYuMCAgTCAxMjEuNSA1Ni4wICIgLz4KICAgIDxwYXRoIGlkPSJvcGVuNyIgbWFya2VyLXN0YXJ0PSJ1cmwoI2lQb2ludGVyKSIgIGQ9Ik0gMTkzLjUgNTYuMCBMIDIwMi41IDU2LjAgIEwgMjExLjUgNTYuMCAiIC8+CiAgICA8cGF0aCBpZD0ib3BlbjgiIG1hcmtlci1zdGFydD0idXJsKCNpUG9pbnRlcikiICBkPSJNIDEyMS41IDcyLjAgTCAxMzAuNSA3Mi4wICBMIDEzOS41IDcyLjAgIiAvPgogIDwvZz4KICA8ZyBpZD0idGV4dCIgc3Ryb2tlPSJub25lIiBzdHlsZT0iZm9udC1mYW1pbHk6Q29uc29sYXMsTW9uYWNvLEFub255bW91cyBQcm8sQW5vbnltb3VzLEJpdHN0cmVhbSBTYW5zIE1vbm8sbW9ub3NwYWNlO2ZvbnQtc2l6ZToxNS4ycHgiID4KICAgIDx0ZXh0IGlkPSJvYmo5IiB4PSIzMS41IiB5PSIxMDQuMCIgZmlsbD0iIzAwMCI+YXNjaWk8L3RleHQ+CiAgICA8dGV4dCBpZD0ib2JqMTAiIHg9IjEyMS41IiB5PSIxMDQuMCIgZmlsbD0iIzAwMCI+MjwvdGV4dD4KICAgIDx0ZXh0IGlkPSJvYmoxMSIgeD0iMTg0LjUiIHk9IjEwNC4wIiBmaWxsPSIjMDAwIj5zdmc8L3RleHQ+CiAgPC9nPgo8L3N2Zz4K" alt="a2s">
                 </div>
                 </div>
                """);
    }

    @Test
    void icon() {
        assertRenderingContent("icon:fas fa-gift[]", "<span class=\"icon\"><i class=\"fas fa-gift\"></i></span>");
    }

    @Test
    void iconWithFont() { // the attribute picks the font awesome 4 classes, as asciidoctor writes them: `fa fa-<name>`, flip wins over rotate
        assertRenderingContent("""
                        :icons: font
                        :yupiik-renderer-fontHandler: font-awesome-4

                        john icon:at[] example.com, icon:lock[title=Fixed at build time] and icon:my_icon[2x]
                        then icon:heart[size=2x,flip=horizontal,rotate=90] and icon:heart[rotate=90] and icon:a<b[title=a <b>]
                        and icon:facebook[] and icon:fa[] and icon:fax[role=red] and icon:check[link=https://example.org/?a&b]
                        but icon:fas fa-gift[size=2x] and icon:fa-gift[] and icon:fa-solid fa-gift[] and icon:fass fa-gift[] keep their font awesome 5 classes,
                        and icon:facebook fa-2x[] and icon:fa-gift fa-fw[] get their style.""",
                """
                 <div class="paragraph">
                 <p>john <span class="icon"><i class="fa fa-at"></i></span> example.com, <span class="icon"><i class="fa fa-lock" title="Fixed at build time"></i></span> and <span class="icon"><i class="fa fa-my_icon fa-2x"></i></span> then <span class="icon"><i class="fa fa-heart fa-2x fa-flip-horizontal"></i></span> and <span class="icon"><i class="fa fa-heart fa-rotate-90"></i></span> and <span class="icon"><i class="fa fa-a&lt;b" title="a &lt;b&gt;"></i></span> and <span class="icon"><i class="fa fa-facebook"></i></span> and <span class="icon"><i class="fa fa-fa"></i></span> and <span class="red"><span class="icon"><i class="fa fa-fax"></i></span></span> and <a href="https://example.org/?a&amp;b"><span class="icon"><i class="fa fa-check"></i></span></a> but <span class="icon"><i class="fas fa-gift fa-2x"></i></span> and <span class="icon"><i class="fa fa-gift"></i></span> and <span class="icon"><i class="fa-solid fa-gift"></i></span> and <span class="icon"><i class="fass fa-gift"></i></span> keep their font awesome 5 classes, and <span class="icon"><i class="fa fa-facebook fa-2x"></i></span> and <span class="icon"><i class="fa fa-gift fa-fw"></i></span> get their style.</p>
                 </div>
                """);
    }

    @Test
    void iconWithoutIconsAttribute() { // the default handler, font awesome 5 classes, applies without `icons` too: the renderer always writes the tag, where asciidoctor writes the text `[at]`
        assertRenderingContent("""
                        john icon:at[] example.com, icon:lock[title=Fixed at build time] and icon:my_icon[2x] and icon:facebook[] and icon:fa-gift[] and icon:fab fa-github[]""",
                """
                 <div class="paragraph">
                 <p>john <span class="icon"><i class="fas fa-at"></i></span> example.com, <span class="icon"><i class="fas fa-lock" title="Fixed at build time"></i></span> and <span class="icon"><i class="fas fa-my_icon fa-2x"></i></span> and <span class="icon"><i class="fas fa-facebook"></i></span> and <span class="icon"><i class="fas fa-gift"></i></span> and <span class="icon"><i class="fab fa-github"></i></span></p>
                 </div>
                """);
    }

    @Test
    void iconFontHandlerAttributeWinsOverTheConfiguration() { // both directions: the configuration alone, then the attribute over it
        final var adoc = "see icon:lock[] here";
        assertRenderingContent(adoc, new FontAwesome6Handler(), """
                 <div class="paragraph">
                 <p>see <span class="icon"><i class="fa-solid fa-lock"></i></span> here</p>
                 </div>
                """);
        assertRenderingContent(":yupiik-renderer-fontHandler: Font-Awesome-4\n\n" + adoc, """
                 <div class="paragraph">
                 <p>see <span class="icon"><i class="fa fa-lock"></i></span> here</p>
                 </div>
                """, null, c -> c.setFontHandler(new FontAwesome6Handler()));
    }

    @Test
    void iconFontStylesheetFollowsTheHandler() { // the head links the stylesheet of the classes the icons get, unless iconfont-cdn says otherwise
        final var ctx = new Parser.ParserContext(ContentResolver.of(Path.of("target/missing")));
        final var byDefault = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration());
        byDefault.visit(new Parser().parse("= Title\n:icons: font\n:iconfont-remote:\n\nicon:lock[]", ctx));
        assertTrue(byDefault.result().contains("<link rel=\"stylesheet\" href=\"https://cdnjs.cloudflare.com/ajax/libs/font-awesome/5.15.4/css/all.min.css\">"), byDefault.result());
        assertTrue(byDefault.result().contains("<i class=\"fas fa-lock\">"), byDefault.result());
        final var v4 = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration());
        v4.visit(new Parser().parse("= Title\n:icons: font\n:iconfont-remote:\n:yupiik-renderer-fontHandler: font-awesome-4\n\nicon:lock[]", ctx));
        assertTrue(v4.result().contains("<link rel=\"stylesheet\" href=\"https://cdnjs.cloudflare.com/ajax/libs/font-awesome/4.7.0/css/font-awesome.min.css\">"), v4.result());
        assertTrue(v4.result().contains("<i class=\"fa fa-lock\">"), v4.result());
        final var v6 = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration());
        v6.visit(new Parser().parse("= Title\n:icons: font\n:iconfont-remote:\n:yupiik-renderer-fontHandler: font-awesome-6\n\nicon:lock[]", ctx));
        assertTrue(v6.result().contains("<link rel=\"stylesheet\" href=\"https://cdnjs.cloudflare.com/ajax/libs/font-awesome/6.7.2/css/all.min.css\">"), v6.result());
        assertTrue(v6.result().contains("<i class=\"fa-solid fa-lock\">"), v6.result());
        final var v7 = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration());
        v7.visit(new Parser().parse("= Title\n:icons: font\n:iconfont-remote:\n:yupiik-renderer-fontHandler: font-awesome-7\n\nicon:lock[]", ctx));
        assertTrue(v7.result().contains("<link rel=\"stylesheet\" href=\"https://cdnjs.cloudflare.com/ajax/libs/font-awesome/7.3.1/css/all.min.css\">"), v7.result());
        assertTrue(v7.result().contains("<i class=\"fa-solid fa-lock\">"), v7.result());
        final var regular = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setFontHandler(new FontAwesomeHandler("far")));
        regular.visit(new Parser().parse("= Title\n:icons: font\n:iconfont-remote:\n\nicon:lock[]", ctx));
        assertTrue(regular.result().contains("<link rel=\"stylesheet\" href=\"https://cdnjs.cloudflare.com/ajax/libs/font-awesome/5.15.4/css/all.min.css\">"), regular.result()); // a style of your own keeps the all bundle, which reads it
        assertTrue(regular.result().contains("<i class=\"far fa-lock\">"), regular.result());
        final var custom = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration());
        custom.visit(new Parser().parse("= Title\n:icons: font\n:iconfont-remote:\n:iconfont-cdn: /css/icons.css\n\nicon:lock[]", ctx));
        assertTrue(custom.result().contains("<link rel=\"stylesheet\" href=\"/css/icons.css\">"), custom.result());
        final var otherFont = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setFontHandler((name, options) -> "bi bi-" + name));
        otherFont.visit(new Parser().parse("= Title\n:icons: font\n:iconfont-remote:\n\nicon:lock[]", ctx));
        assertTrue(otherFont.result().contains("<link rel=\"stylesheet\" href=\"https://cdnjs.cloudflare.com/ajax/libs/font-awesome/4.7.0/css/font-awesome.min.css\">"), otherFont.result()); // a handler without a stylesheet keeps asciidoctor's default link
        assertTrue(otherFont.result().contains("<i class=\"bi bi-lock\">"), otherFont.result());
    }

    @Test
    void iconFontHandlerReachesNestedRenderersAndIsForgottenWithTheDocument() {
        final var ctx = new Parser.ParserContext(ContentResolver.of(Path.of("target/missing")));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
        renderer.visit(new Parser().parse(":yupiik-renderer-fontHandler: font-awesome-4\n\n== icon:lock[] Title\n\n[discrete]\n=== icon:key[] Floating\n\n|===\n|icon:check[] cell\n|===", ctx));
        final var page = renderer.result();
        assertEquals(3, page.split("<i class=\"fa fa-", -1).length - 1, page); // the section title, the discrete title and the cell, rendered by nested renderers
        renderer.visitBody(new Parser().parseBody("icon:lock[]", ctx)); // after result(), the previous document and its handler are forgotten
        assertTrue(renderer.result().endsWith("<span class=\"icon\"><i class=\"fas fa-lock\"></i></span>"), renderer.result());
    }

    @Test
    void iconInTocFollowsTheAttributeThroughTheRenderer() { // the renderer resolves the handler once and hands it to its table of contents; a table of contents built apart, without a handler, uses the default
        final var doc = new Parser().parse(":toc:\n:yupiik-renderer-fontHandler: font-awesome-4\n\n== icon:lock[] Secure\n\ntext", new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
        renderer.visit(doc);
        final var toc = new TocVisitor(renderer.state, 2, 1); // before result(), which releases the document from the state
        toc.visitBody(doc.body());
        assertEquals("""
                 <ul class="sectlevel1">
                 <li><a href="#_secure"><span class="icon"><i class="fas fa-lock"></i></span> Secure</a>
                 </li>
                 </ul>
                """, toc.result().toString());
        assertEquals("""
                 <div id="toc" class="toc">
                  <div id="toctitle">Table of Contents</div>
                 <ul class="sectlevel1">
                 <li><a href="#_secure"><span class="icon"><i class="fa fa-lock"></i></span> Secure</a>
                 </li>
                 </ul>
                 </div>
                 <div class="sect1">
                  <h2 id="_secure"><span class="icon"><i class="fa fa-lock"></i></span> Secure</h2>
                 <div class="sectionbody">
                 <div class="paragraph">
                 <p>
                text
                 </p>
                 </div>
                 </div>
                 </div>
                """, renderer.result());
    }

    @Test
    void iconInStandaloneTocUsesTheConfiguredHandler() { // the table of contents reads no attribute: the caller resolves the handler, as the renderer does for its own table of contents
        final var doc = new Parser().parse(":yupiik-renderer-fontHandler: font-awesome-4\n\n== icon:lock[] Secure\n\ntext\n\n=== icon:key[] Keys\n\nmore", new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var configured = new TocVisitor(new TocVisitor.Configuration()
                .setState(new VisitorState(new VisitorSibling(), doc.header().attributes()::get))
                .setIndexes(true)
                .setFontHandler(new FontAwesome6Handler()));
        configured.visitBody(doc.body());
        assertEquals("""
                 <ul class="sectlevel1">
                 <li><a href="#_secure"><span class="icon"><i class="fa-solid fa-lock"></i></span> Secure</a>
                 <ul class="sectlevel2">
                 <li><a href="#_keys"><span class="icon"><i class="fa-solid fa-key"></i></span> Keys</a></li>
                 </ul>
                 </li>
                 </ul>
                """, configured.result().toString());
        final var resolved = new TocVisitor(new TocVisitor.Configuration()
                .setState(new VisitorState(new VisitorSibling(), doc.header().attributes()::get))
                .setIndexes(true)
                .setFontHandler(new FontHandlers().resolve(doc.header().attributes()::get, null)));
        resolved.visitBody(doc.body());
        assertEquals("""
                 <ul class="sectlevel1">
                 <li><a href="#_secure"><span class="icon"><i class="fa fa-lock"></i></span> Secure</a>
                 <ul class="sectlevel2">
                 <li><a href="#_keys"><span class="icon"><i class="fa fa-key"></i></span> Keys</a></li>
                 </ul>
                 </li>
                 </ul>
                """, resolved.result().toString());
    }

    @Test
    void iconFontHandlerAttributeValueMustBeKnown() { // an alias or the name of a FontHandler class, else the document fails
        final var expected = "Unknown value '%s' for the attribute yupiik-renderer-fontHandler, expected font-awesome-4, font-awesome-5, font-awesome-6, font-awesome-7 or the name of a FontHandler class with a public no-arg constructor";
        final var doc = new Parser().parseBody("icon:lock[]", new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "yupiik-renderer-fontHandler", "font-awesome-3")));
        final var error = assertThrows(IllegalArgumentException.class, () -> renderer.visitBody(doc));
        assertEquals(expected.formatted("font-awesome-3"), error.getMessage());
        final var withoutIcon = new Parser().parse("= Title\n:yupiik-renderer-fontHandler: font-awesome-3\n\ntext", new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var page = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration());
        assertEquals(error.getMessage(), assertThrows(IllegalArgumentException.class, () -> page.visit(withoutIcon)).getMessage()); // visit() fails the document even without an icon
        final var notAHandler = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "yupiik-renderer-fontHandler", "java.lang.String")));
        assertEquals(expected.formatted("java.lang.String"), assertThrows(IllegalArgumentException.class, () -> notAHandler.visitBody(doc)).getMessage()); // a class that is not a FontHandler
        final var textOnly = new Parser().parseBody("text", new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        assertEquals(expected.formatted("font-awesome-3"), assertThrows(IllegalArgumentException.class, () -> renderer.visitBody(textOnly)).getMessage()); // visitBody() fails the body even without an icon, as visit()
        final var broken = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "yupiik-renderer-fontHandler", "io.yupiik.asciidoc.renderer.html.BootstrapIconsHandler$Broken")));
        assertEquals("The constructor of 'io.yupiik.asciidoc.renderer.html.BootstrapIconsHandler$Broken', named by the attribute yupiik-renderer-fontHandler, failed: java.lang.IllegalStateException: missing icon map",
                assertThrows(IllegalArgumentException.class, () -> broken.visitBody(doc)).getMessage()); // a handler of your own that fails names itself, not the accepted values
    }

    @Test
    void iconFontHandlerAttributeLoadsAClassName() { // a handler of your own, picked by the document or the configuration attributes without code; blanks around the name are ignored
        assertRenderingContent(":yupiik-renderer-fontHandler: io.yupiik.asciidoc.renderer.html.BootstrapIconsHandler\n\nsee icon:lock[] here", """
                 <div class="paragraph">
                 <p>see <span class="icon"><i class="bi bi-lock"></i></span> here</p>
                 </div>
                """);
        assertRenderingContent("see icon:lock[] here", """
                 <div class="paragraph">
                 <p>see <span class="icon"><i class="bi bi-lock"></i></span> here</p>
                 </div>
                """, null, c -> c.setAttributes(Map.of("noheader", "true", "yupiik-renderer-fontHandler", " io.yupiik.asciidoc.renderer.html.BootstrapIconsHandler ")));
    }

    @Test
    void iconFontAwesomeVersions() { // one handler per version, a name already holding its classes is kept by all of them
        final var adoc = "icon:lock[2x] icon:fa-gift[] icon:fab fa-github[flip=horizontal] icon:fa-solid fa-gift[]";
        assertRenderingContent(adoc, new FontAwesome4Handler(), """
                 <div class="paragraph">
                 <p><span class="icon"><i class="fa fa-lock fa-2x"></i></span> <span class="icon"><i class="fa fa-gift"></i></span> <span class="icon"><i class="fab fa-github fa-flip-horizontal"></i></span> <span class="icon"><i class="fa-solid fa-gift"></i></span></p>
                 </div>
                """);
        assertRenderingContent(adoc, new FontAwesome5Handler(), """
                 <div class="paragraph">
                 <p><span class="icon"><i class="fas fa-lock fa-2x"></i></span> <span class="icon"><i class="fas fa-gift"></i></span> <span class="icon"><i class="fab fa-github fa-flip-horizontal"></i></span> <span class="icon"><i class="fa-solid fa-gift"></i></span></p>
                 </div>
                """);
        assertRenderingContent(adoc, new FontAwesome6Handler(), """
                 <div class="paragraph">
                 <p><span class="icon"><i class="fa-solid fa-lock fa-2x"></i></span> <span class="icon"><i class="fa-solid fa-gift"></i></span> <span class="icon"><i class="fab fa-github fa-flip-horizontal"></i></span> <span class="icon"><i class="fa-solid fa-gift"></i></span></p>
                 </div>
                """);
        assertRenderingContent(adoc, new FontAwesome7Handler(), """
                 <div class="paragraph">
                 <p><span class="icon"><i class="fa-solid fa-lock fa-2x"></i></span> <span class="icon"><i class="fa-solid fa-gift"></i></span> <span class="icon"><i class="fab fa-github fa-flip-horizontal"></i></span> <span class="icon"><i class="fa-solid fa-gift"></i></span></p>
                 </div>
                """);
    }

    @Test
    void iconInSectionTitleAndToc() { // the table of contents renders a title, at any level, with the configuration of the page
        final var doc = new Parser().parse(":toc:\n\n== icon:lock[] Secure\n\ntext\n\n=== icon:key[] Keys\n\nmore", new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setFontHandler(new FontAwesome5Handler())
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(doc);
        assertEquals("""
                 <div id="toc" class="toc">
                  <div id="toctitle">Table of Contents</div>
                 <ul class="sectlevel1">
                 <li><a href="#_secure"><span class="icon"><i class="fas fa-lock"></i></span> Secure</a>
                 <ul class="sectlevel2">
                 <li><a href="#_keys"><span class="icon"><i class="fas fa-key"></i></span> Keys</a></li>
                 </ul>
                 </li>
                 </ul>
                 </div>
                 <div class="sect1">
                  <h2 id="_secure"><span class="icon"><i class="fas fa-lock"></i></span> Secure</h2>
                 <div class="sectionbody">
                 <div class="paragraph">
                 <p>
                text
                 </p>
                 </div>
                 <div class="sect2">
                  <h3 id="_keys"><span class="icon"><i class="fas fa-key"></i></span> Keys</h3>
                 <div class="sectionbody">
                 <div class="paragraph">
                 <p>
                more
                 </p>
                 </div>
                 </div>
                 </div>
                 </div>
                 </div>
                """, renderer.result());
    }

    @Test
    void iconOtherFont() { // a handler of the site for another icon font, Bootstrap Icons here
        assertRenderingContent("icon:lock[title=Locked] and icon:a<b[]", (name, options) -> "bi bi-" + name, """
                 <div class="paragraph">
                 <p><span class="icon"><i class="bi bi-lock" title="Locked"></i></span> and <span class="icon"><i class="bi bi-a&lt;b"></i></span></p>
                 </div>
                """);
    }

    @Test
    void codeInSectionTitle() {
        assertRenderingContent("== Section `#1`", """
                 <div class="sect1">
                  <h2 id="_section_1">Section <code>#1</code></h2>
                 <div class="sectionbody">
                 </div>
                 </div>
                """);
    }

    @Test
    void codeInSectionTitleComplex() {
        assertRenderingContent("""
                == Title :: foo `bar.json`
                                
                foo""", """
                 <div class="sect1">
                  <h2 id="_title_foo_bar_json">Title :: foo <code>bar.json</code></h2>
                 <div class="sectionbody">
                 <div class="paragraph">
                 <p>
                foo
                 </p>
                 </div>
                 </div>
                 </div>
                """);
    }

    @Test
    void linkWithImage() {
        assertRenderingContent(
                "link:http://foo.bar[this is image:foo.png[alt]]",
                """
                         <a href="http://foo.bar">this is  <span class="image"><img src="foo.png" alt="alt"></span>
                        </a>
                        """);
    }

    @Test
    void linkWithCode() {
        assertRenderingContent(
                "link:http://foo.bar[`test`]",
                " <a href=\"http://foo.bar\"><code>test</code></a>\n");
    }

    @Test
    void xrefWithCode() {
        assertRenderingContent(
                "xref:foo.adoc[`test`]",
                " <a href=\"foo.html\"><code>test</code></a>\n");
    }

    @Test
    void simpleLink() {
        assertRenderingContent(
                "http://foo.bar",
                " <a href=\"http://foo.bar\">http://foo.bar</a>\n");
        assertRenderingContent(
                "link:http://foo.bar[http://foo.bar]",
                " <a href=\"http://foo.bar\">http://foo.bar</a>\n");
    }

    @Test
    void linkTextIsAnAttributeListOnlyWithAnEqualsSign() { // as asciidoctor, the text keeps its quotes, its commas and a style word
        assertRenderingContent("""
                        The link:#quarkus-log_quarkus-log-category-categories-level[`quarkus.log.category."categories".level`] property sets the level, as link:https://quarkus.io/blog/kafka-avro/[How to Use Kafka, Schema Registry and Avro with Quarkus] shows.
                        See the Prometheus link:https://github.com/prometheus/prometheus[example], https://github.com/quarkusio/quarkus/issues/15782[#15782] and xref:logging.adoc[Logging, the reference].""",
                """
                         <div class="paragraph">
                         <p>The <a href="#quarkus-log_quarkus-log-category-categories-level"><code>quarkus.log.category.&quot;categories&quot;.level</code></a> property sets the level, as <a href="https://quarkus.io/blog/kafka-avro/">How to Use Kafka, Schema Registry and Avro with Quarkus</a> shows. See the Prometheus <a href="https://github.com/prometheus/prometheus">example</a>, <a href="https://github.com/quarkusio/quarkus/issues/15782">#15782</a> and <a href="logging.html">Logging, the reference</a>.</p>
                         </div>
                        """);
    }

    @Test
    void linkTextWithAnEqualsSignIsAnAttributeListWhoseFirstValueIsTheText() { // never a block style or shorthand; a '=' after a non-name is text
        assertRenderingContent(
                "Visit link:https://quarkus.io[\"Quarkus, the site\",role=external,window=_blank], https://quarkus.io/guides/[\"a, b\",window=_blank], " +
                        "link:https://quarkus.io[source,role=x], link:https://quarkus.io[50%,role=x], link:https://quarkus.io[.foo,role=x], " +
                        "https://quarkus.io[`quarkus.http.port=8080`] and ftp://host/file[a, b], " +
                        "or mailto:team@example.org[Ask us, Subject here] and mailto:team@example.org[Hi=there].",
                """
                         <div class="paragraph">
                         <p>Visit <a href="https://quarkus.io" class="external" target="_blank" rel="noopener">Quarkus, the site</a>, <a href="https://quarkus.io/guides/" target="_blank" rel="noopener">a, b</a>, <a href="https://quarkus.io" class="x">source</a>, <a href="https://quarkus.io" class="x">50%</a>, <a href="https://quarkus.io" class="x">.foo</a>, <a href="https://quarkus.io"><code>quarkus.http.port=8080</code></a> and <a href="ftp://host/file">a, b</a>, or <a href="mailto:team@example.org?subject=Subject%20here">Ask us</a> and <a href="mailto:team@example.org">Hi=there</a>.</p>
                         </div>
                        """);
    }

    @Test
    void quotesInALinkTextWithAnEqualsSign() { // a quote inside a run is text, a quoted run is the whole value, the rest up to ',' is dropped
        assertRenderingContent(
                "See link:#id[`quarkus.log.category.\"categories\".level=DEBUG`], link:#id[a.\"b\".c=d], link:https://u.io[\"a, b\" and c=d], " +
                        "link:https://u.io[\"\",role=x] and link:https://u.io[\"unclosed, role=x].",
                """
                         <div class="paragraph">
                         <p>See <a href="#id"><code>quarkus.log.category.&quot;categories&quot;.level=DEBUG</code></a>, <a href="#id">a.&quot;b&quot;.c=d</a>, <a href="https://u.io">a, b</a>, <a href="https://u.io" class="x">https://u.io</a> and <a href="https://u.io" class="x">&quot;unclosed</a>.</p>
                         </div>
                        """);
    }

    @Test
    void escapedQuoteInADoubleQuotedAttributeValue() { // as asciidoctor, \" is a quote inside the value
        assertRenderingContent(
                """
                        [source,java,title="say \\"hi\\""]
                        ----
                        x
                        ----""",
                """
                         <div class="listingblock">
                          <div class="title">say &quot;hi&quot;</div>
                         <div class="content">
                         <pre class="highlightjs highlight"><code class="language-java hljs" data-lang="java">x
                        </code></pre>
                         </div>
                         </div>
                        """);
    }

    @Test
    void linkTextWithAnUnclosedBracketEndsAtTheFirstClosingOne() { // as asciidoctor; master threw StringIndexOutOfBoundsException
        assertRenderingContent(
                "See link:https://x.io/a[a [b] here.",
                """
                         <div class="paragraph">
                         <p>See <a href="https://x.io/a">a [b</a> here.</p>
                         </div>
                        """);
    }

    @Test
    void nestedMacrosKeepTheirBracketsInLinkTextsAndALoneBracketEndsTheText() { // as asciidoctor, for link:, URL and xref: texts, with or without a '='
        assertRenderingContent(
                """
                        :icons: font

                        See link:https://x.io[image:a.png[alt,width=100],window=_blank], https://x.io[image:a.png[alt,width=100]] and xref:t[icon:question-circle[title=More]] here, then link:https://u.io[a [b, role=x] c] d.""",
                """
                         <div class="paragraph">
                         <p>See <a href="https://x.io" target="_blank" rel="noopener"> <span class="image"><img src="a.png" alt="alt" width="100"></span>
                        </a>, <a href="https://x.io"> <span class="image"><img src="a.png" alt="alt" width="100"></span>
                        </a> and <a href="#t"><span class="icon"><i class="fas fa-question-circle" title="More"></i></span></a> here, then <a href="https://u.io" class="x">a [b</a> c] d.</p>
                         </div>
                        """);
    }

    @Test
    void passthroughInALinkTextKeepsItsBrackets() { // the generated configuration tables: link:#id[`+++quarkus.http.proxy.trusted-proxy[i].subject-dn+++`]
        assertRenderingContent(
                "See link:#id[`+++quarkus.http.proxy.trusted-proxy[i].subject-dn+++`] and link:https://u.io[`+++a, b+++`, role=x] here.",
                """
                         <div class="paragraph">
                         <p>See <a href="#id"><code>quarkus.http.proxy.trusted-proxy[i].subject-dn</code></a> and <a href="https://u.io" class="x"><code>a, b</code></a> here.</p>
                         </div>
                        """);
    }

    @Test
    void passthroughOfAnySignCountInALinkTextIsOneRun() { // as asciidoctor, which reads +, ++ and +++ passthroughs before the links, so their ']' and ',' belong to the text; the backtick form matches asciidoctor's output
        assertRenderingContent(
                "See link:#id[`+a[i].b+`] and https://u.io[`+a[i]+`] and xref:t[`+a[i]+`] and link:https://u.io[`+a, b+`, role=x] here.",
                """
                         <div class="paragraph">
                         <p>See <a href="#id"><code>a[i].b</code></a> and <a href="https://u.io"><code>a[i]</code></a> and <a href="#t"><code>a[i]</code></a> and <a href="https://u.io" class="x"><code>a, b</code></a> here.</p>
                         </div>
                        """);
        assertRenderingContent( // outside a code span the text stays whole; its signs stay too, where asciidoctor drops them (a passthrough outside backticks is not substituted yet)
                "See link:#id[+a[i].b+] and link:#id[++a[i]++] here.",
                """
                         <div class="paragraph">
                         <p>See <a href="#id">+a[i].b+</a> and <a href="#id">++a[i]++</a> here.</p>
                         </div>
                        """);
        assertRenderingContent( // a passthrough closed after another '[' would swallow the next link, so the text ends at its ']' as on master (asciidoctor's passthrough extraction merges the two links into one)
                "See https://x.io[C++] and https://y.io[C++] here, then link:#id[`+a[i].b+`] and link:#x[`+c[j]+`], and link:#y[`+a[i][j]+`] and https://u.io[`+++b[i][j]+++`].",
                """
                         <div class="paragraph">
                         <p>See <a href="https://x.io">C++</a> and <a href="https://y.io">C++</a> here, then <a href="#id"><code>a[i].b</code></a> and <a href="#x"><code>c[j]</code></a>, and <a href="#y"><code>a[i][j]</code></a> and <a href="https://u.io"><code>b[i][j]</code></a>.</p>
                         </div>
                        """);
        assertRenderingContent( // a ',' or '=' inside the passthrough does not make the text an attribute list, as asciidoctor, which extracts the passthroughs first
                "See link:https://u.io[a, +b=c+] and link:https://u.io[\"quoted\" +a=b+] here.",
                """
                         <div class="paragraph">
                         <p>See <a href="https://u.io">a, +b=c+</a> and <a href="https://u.io">&quot;quoted&quot; +a=b+</a> here.</p>
                         </div>
                        """);
    }

    @Test
    void namedValueNoneSetsNothing() { // as asciidoctor's AttributeList: role=None is no role, on a block line as in a macro
        assertRenderingContent("[role=None]\nparagraph", """
                 <div class="paragraph">
                 <p>
                paragraph
                 </p>
                 </div>
                """);
        assertRenderingContent("[role=x]\nparagraph", """
                 <div class="paragraph x">
                 <p class="x">
                paragraph
                 </p>
                 </div>
                """);
        for (final var quoted : List.of("[title=\"None\"]\nparagraph", "[title='None']\nparagraph")) { // a quoted None is the value
            assertRenderingContent(quoted, """
                     <div class="paragraph">
                      <div class="title">None</div>
                     <p>
                    paragraph
                     </p>
                     </div>
                    """);
        }
        assertRenderingContent("See link:https://u.io[role=None,Text] here.", """
                 <div class="paragraph">
                 <p>See <a href="https://u.io">https://u.io</a> here.</p>
                 </div>
                """); // the positional value after a named one shows the URL as the text, as asciidoctor, which also writes class="bare" there
    }

    @Test
    void textAfterAClosingQuoteIsTheNextValue() { // as asciidoctor's AttributeList, which skips only blanks and a ',' after the quote and reads what follows as the next attribute
        assertRenderingContent("See mailto:a@b.c[\"Hi\" there, Subject] and link:https://u.io[\"a\" b, role=x] here.", """
                 <div class="paragraph">
                 <p>See <a href="mailto:a@b.c?subject=there&amp;body=Subject">Hi</a> and <a href="https://u.io" class="x">a</a> here.</p>
                 </div>
                """);
    }

    @Test
    void mailtoTextWritesTheSubjectAndTheBodyOnTheLink() { // as asciidoctor, percent-encoded; a second value is never a link option, an empty text shows the address, a body without a subject writes no query, a quoted "" is an empty subject
        assertRenderingContent(
                "Write to mailto:a@b.c[Text, Sub ject & co?, Body/\u00e9+1=2], mailto:a@b.c[Ask us, noopener], mailto:a@b.c[,Subject only], mailto:a@b.c[Text, role=x, Body], mailto:a@b.c[Text,\"\",Body] and mailto:a@b.c[].",
                """
                         <div class="paragraph">
                         <p>Write to <a href="mailto:a@b.c?subject=Sub%20ject%20%26%20co%3F&amp;body=Body%2F%C3%A9%2B1%3D2">Text</a>, <a href="mailto:a@b.c?subject=noopener">Ask us</a>, <a href="mailto:a@b.c?subject=Subject%20only">a@b.c</a>, <a href="mailto:a@b.c" class="x">Text</a>, <a href="mailto:a@b.c?subject=&amp;body=Body">Text</a> and <a href="mailto:a@b.c">a@b.c</a>.</p>
                         </div>
                        """);
    }

    @Test
    void linkTextAttributeListEdgeCases() { // as asciidoctor: a last quote is text, a positional after a named one is not the text, a positional after the text is not an option, a quoted opts keeps its blank, a '=' after a non-name keeps its blanks; name= sets an empty value; this renderer's own: rel="noopener" without a window and no title attribute (rows DG and DC)
        assertRenderingContent(
                "See link:https://u.io[title=\"] after, link:https://u.io[x=] after, link:https://u.io[role=x,Text], https://u.io[window=_blank,\"a, b\"], " +
                        "link:https://u.io[text, noopener, role=x] and link:https://u.io[text,opts=\"nofollow, noopener\"], then link:https://u.io[see a = b, role=x].",
                """
                         <div class="paragraph">
                         <p>See <a href="https://u.io">https://u.io</a> after, <a href="https://u.io">https://u.io</a> after, <a href="https://u.io" class="x">https://u.io</a>, <a href="https://u.io" target="_blank" rel="noopener">https://u.io</a>, <a href="https://u.io" class="x">text</a> and <a href="https://u.io" rel="nofollow noopener">text</a>, then <a href="https://u.io" class="x">see a = b</a>.</p>
                         </div>
                        """);
    }

    @Test
    void macrosInsideALinkTextKeepTheirOwnAttributes() { // the generated configuration tables: link:#id[icon:question-circle[title=...]]
        assertRenderingContent(
                """
                        :icons: font

                        The type is link:#x[icon:question-circle[title=More information]] here, see link:https://x.io/a[image:a.png[x] image:b.png[y]] too.""",
                """
                         <div class="paragraph">
                         <p>The type is <a href="#x"><span class="icon"><i class="fas fa-question-circle" title="More information"></i></span></a> here, see <a href="https://x.io/a"> <span class="image"><img src="a.png" alt="x"></span>
                          <span class="image"><img src="b.png" alt="y"></span>
                        </a> too.</p>
                         </div>
                        """);
    }

    @Test
    void imagesDirs() { // as asciidoctor, the default alt text is the file name without its extension, - and _ read as spaces
        assertRenderingContent(
                """
                        = Foo
                        :imagesdir: /assets
                        
                        image::relative.png[]
                        """,
                """
                         <div class="sect0">
                          <h1 id="_foo">Foo</h1>
                         <div class="sectionbody">
                         <div class="imageblock">
                         <div class="content">
                         <img src="/assets/relative.png" alt="relative">
                         </div>
                         </div>
                         </div>
                         </div>
                        """);
    }

    @Test
    void imagesDirsTrailingSlash() {
        assertRenderingContent(
                """
                        = Foo
                        :imagesdir: /assets/
                        
                        image::relative.png[]
                        """,
                """
                         <div class="sect0">
                          <h1 id="_foo">Foo</h1>
                         <div class="sectionbody">
                         <div class="imageblock">
                         <div class="content">
                         <img src="/assets/relative.png" alt="relative">
                         </div>
                         </div>
                         </div>
                         </div>
                        """);
    }

    @Test
    void callouts() {
        assertRenderingContent("""
                        [source,properties]
                        ----
                        prefix.version = 1.2.3 <1>
                        ----
                        <.> Version of the tool to install, using `relaxed` option it can be a version prefix (`21.` for ex),""",
                """
                 <div class="listingblock">
                 <div class="content">
                 <pre class="highlightjs highlight"><code class="language-properties hljs" data-lang="properties">prefix.version = 1.2.3 <b class="conum">(1)</b>
                </code></pre>
                 </div>
                 </div>
                 <div class="colist arabic">
                  <ol>
                   <li>
                 <span>
                Version of the tool to install, using\s
                 </span>
                <code>relaxed</code> <span>
                 option it can be a version prefix (
                 </span>
                <code>21.</code> <span>
                 for ex),
                 </span>
                   </li>
                  </ol>
                 </div>
                """);
    }

    @Test
    void jsonSchemaMinisiteGeneratorSupport() {
        assertRenderingContent("= io.yupiik.test.MyRootObject\n" +
                        "\n" +
                        "[cols=\"2a,2m,1,5\", options=\"header\"]\n" +
                        ".io.yupiik.test.MyRootObject\n" +
                        "|===\n" +
                        "|Name|JSON Name|Type|Description\n" +
                        "|<<io.yupiik.test.MyObject>>|aliases|array of object|-\n" +
                        "|===\n" +
                        "\n" +
                        "[#io.yupiik.test.MyObject]\n" +
                        "== io.yupiik.test.MyObject\n",
                """
                         <div class="sect0">
                          <h1 id="_io_yupiik_test_myrootobject">io.yupiik.test.MyRootObject</h1>
                         <div class="sectionbody">
                         <table class="tableblock frame-all grid-all stretch">
                          <caption class="title">io.yupiik.test.MyRootObject</caption>
                          <colgroup>
                           <col style="width: 20%;">
                           <col style="width: 20%;">
                           <col style="width: 10%;">
                           <col style="width: 50%;">
                          </colgroup>
                          <thead>
                           <tr>
                            <th class="tableblock halign-left">
                        Name    </th>
                            <th class="tableblock halign-left">
                        JSON Name    </th>
                            <th class="tableblock halign-left">
                        Type    </th>
                            <th class="tableblock halign-left">
                        Description    </th>
                           </tr>
                          </thead>
                          <tbody>
                           <tr>
                            <td class="tableblock halign-left">
                        <p class="tableblock">
                        <a href="#io.yupiik.test.MyObject">io.yupiik.test.MyObject</a></p>
                            </td>
                            <td class="tableblock halign-left">
                        <p class="tableblock">
                        <code>aliases</code></p>
                            </td>
                            <td class="tableblock halign-left">
                        <p class="tableblock">
                        array of object</p>
                            </td>
                            <td class="tableblock halign-left">
                        <p class="tableblock">
                        -</p>
                            </td>
                           </tr>
                          </tbody>
                         </table>
                         <div class="sect1">
                          <h2 id="io.yupiik.test.MyObject">io.yupiik.test.MyObject</h2>
                         <div class="sectionbody">
                         </div>
                         </div>
                         </div>
                         </div>
                        """);
    }

    @Test
    void noHeaderAndShowTitle() {
        final var doc = new Parser().parse("""
                = Test
                                
                Hello
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "showtitle", "true")));
        renderer.visit(doc);
        assertEquals("""
                 <h1>Test</h1>
                 <div class="paragraph">
                 <p>
                Hello
                 </p>
                 </div>
                """, renderer.result());
    }

    @Test
    void noHeaderWithoutShowTitle() {
        final var doc = new Parser().parse("""
                = Test
                                
                Hello
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(doc);
        assertEquals("""
                 <div class="paragraph">
                 <p>
                Hello
                 </p>
                 </div>
                """, renderer.result());
    }

    @Test
    void mermaid(@TempDir final Path srcPath) {
        final var doc = new Parser().parse(
                """
                        = Index
                        
                        [mermaid]
                        ....
                        graph TD;
                            id1["`first`"]
                            id2["`pre`"]
                            id3["`second`"]
                            id1 --> id3
                            id2 --> id3
                        ....
                        """,
                new Parser.ParserContext(ContentResolver.of(srcPath)));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration());
        renderer.visit(doc);
        assertEquals(
                """
                        <!DOCTYPE html>
                        <html lang="en">
                        <head>
                         <meta charset="UTF-8">
                         <meta name="viewport" content="width=device-width, initial-scale=1.0">
                         <meta name="generator" content="Asciidoctor ">
                         <title>Index</title>
                        </head>
                        <body class="article">
                         <div id="header">
                         <h1>Index</h1>
                         </div>
                         <div id="content">
                          <pre class="mermaid">
                        graph TD;
                            id1["`first`"]
                            id2["`pre`"]
                            id3["`second`"]
                            id1 --> id3
                            id2 --> id3
                          </pre>
                         </div>
                         <div id="footer">
                          <div id="footer-text">
                          </div>
                         </div>
                        <script type="module">import mermaid from 'https://cdn.jsdelivr.net/npm/mermaid@11/dist/mermaid.esm.min.mjs';</script></body>
                        </html>
                        """,
                renderer.result());
    }

    @Test
    void audioAndVideoWithControls() {
        final var doc = new Parser().parseBody("""
                = Test
                                
                video::video.mp4[]
                
                audio::audio.mp3[]
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visitBody(doc);
        assertEquals("""
             <div class="sect0">
              <h1 id="_test">Test</h1>
             <div class="sectionbody">
             <div class="videoblock">
             <div class="content">
              <video src="video.mp4" controls>
              Your browser does not support the video tag.
              </video>
             </div>
             </div>
             <div class="audioblock">
             <div class="content">
              <audio src="audio.mp3" controls>
              Your browser does not support the audio tag.
              </audio>
             </div>
             </div>
             </div>
             </div>
            """, renderer.result());
    }


    @Test
    void audioAndVideoWithNoControls() {
        final var doc = new Parser().parseBody("""
                = Test
                                
                video::video.mp4[nocontrols=1]
                
                audio::audio.mp3[nocontrols=1]
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visitBody(doc);
        assertEquals("""
                <div class="sect0">
                 <h1 id="_test">Test</h1>
                <div class="sectionbody">
                <div class="videoblock">
                <div class="content">
                 <video src="video.mp4">
                 Your browser does not support the video tag.
                 </video>
                </div>
                </div>
                <div class="audioblock">
                <div class="content">
                 <audio src="audio.mp3">
                 Your browser does not support the audio tag.
                 </audio>
                </div>
                </div>
                </div>
                </div>
               """, renderer.result());
    }

    @Test
    void markdownBold() {
        assertRenderingContent(
                "This is **bold** text.",
                " <div class=\"paragraph\">\n" +
                        " <p>This is <strong>bold</strong> text.</p>\n" +
                        " </div>\n");
    }

    @Test
    void inlineMarkWithRoleRendersAsSpan() {
        // a #…# span with a role prefix is a <span>, a bare one stays a <mark>
        assertRenderingContent(
                "[red]#*in\u00e9vitable*# = fin.",
                " <div class=\"paragraph\">\n" +
                        " <p><span class=\"red\"><strong>in&eacute;vitable</strong></span> = fin.</p>\n" +
                        " </div>\n");
        assertRenderingContent(
                "#in\u00e9vitable# = fin.",
                " <div class=\"paragraph\">\n" +
                        " <p><mark>in&eacute;vitable</mark> = fin.</p>\n" +
                        " </div>\n");
    }
    @Test
    void markdownStrikethrough() {
        assertRenderingContent(
                "This is ~~deleted~~ text.",
                " <div class=\"paragraph\">\n" +
                        " <p>This is <del>deleted</del> text.</p>\n" +
                        " </div>\n");
    }

    @Test
    void markdownLink() {
        assertRenderingContent(
                "click [here](https://example.com) now",
                " <div class=\"paragraph\">\n" +
                        " <p>click <a href=\"https://example.com\">here</a>" +
                        " now</p>\n" +
                        " </div>\n");
    }

    @Test
    void markdownImage() {
        assertRenderingContent(
                "look ![alt](image.png) now",
                " <div class=\"paragraph\">\n" +
                         " <p>look  <span class=\"image\"><img src=\"image.png\" alt=\"alt\"></span>\n" +
                        " now</p>\n" +
                        " </div>\n");
    }

    @Test
    void horizontalRule() {
        assertRenderingContent(
                "Before\n\n---\n\nAfter",
                " <div class=\"paragraph\">\n" +
                        " <p>\n" +
                        "Before\n" +
                        " </p>\n" +
                        " </div>\n" +
                        " <hr>\n" +
                        " <div class=\"paragraph\">\n" +
                        " <p>\n" +
                        "After\n" +
                        " </p>\n" +
                        " </div>\n");
    }

    @Test
    void markdownHeading() {
        assertRenderingContent(
                "# Title\n\nContent.",
                " <div class=\"sect0\">\n" +
                        "  <h1 id=\"_title\">Title</h1>\n" +
                        " <div class=\"sectionbody\">\n" +
                        " <div class=\"paragraph\">\n" +
                        " <p>\n" +
                        "Content.\n" +
                        " </p>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " </div>\n");
    }

    @Test
    void sidebarBlock() {
        assertRenderingContent(
                "[sidebar]\n****\nSidebar content\n****",
                " <div class=\"sidebarblock\">\n" +
                        "  <div class=\"content\">\n" +
                        "Sidebar content  </div>\n" +
                        " </div>\n");
    }

    @Test
    void trailingSpacesHardBreak() { // a paragraph with a hard line break is still a paragraph, so it gets its <p> as in asciidoctor
        assertRenderingContent(
                "First line  \nSecond line",
                " <div class=\"paragraph\">\n" +
                        " <p>First line<br>\n" +
                        "Second line</p>\n" +
                        " </div>\n");
    }

    @Test
    void menu() {
        assertRenderingContent("menu:File[Save]",
                " <span class=\"menuseq\"><b class=\"menu\">File</b>&#160;<b class=\"caret\">&#8250;</b> <b class=\"menuitem\">Save</b></span>\n");
    }

    @Test
    void menuWithSubmenu() {
        assertRenderingContent("menu:File>Edit[Save]",
                " <span class=\"menuseq\"><b class=\"menu\">Edit</b>&#160;<b class=\"caret\">&#8250;</b> <b class=\"submenu\">File</b>&#160;<b class=\"caret\">&#8250;</b> <b class=\"menuitem\">Save</b></span>\n");
    }

    @Test
    void menuNoItem() {
        assertRenderingContent("menu:File[]",
                " <b class=\"menuref\">File</b>\n");
    }

    @Test
    void footnoteAnonymous() {
        assertRenderingContent("Some text footnote:[A note.]",
                " <div class=\"paragraph\">\n" +
                        " <p>Some text  <sup class=\"footnote\">[<a id=\"_footnoteref_1\" class=\"footnote\" href=\"#_footnotedef_1\" title=\"View footnote.\">1</a>]</sup>\n" +
                        "</p>\n" +
                        " </div>\n" +
                        " <div id=\"footnotes\">\n" +
                        "  <hr>\n" +
                        "  <div class=\"footnote\" id=\"_footnotedef_1\">\n" +
                        "   <a href=\"#_footnoteref_1\">1</a>. A note.\n" +
                        "  </div>\n" +
                        " </div>\n");
    }

    @Test
    void footnoteWithId() {
        assertRenderingContent("Some text footnote:mynote[A note with id.]",
                " <div class=\"paragraph\">\n" +
                        " <p>Some text  <sup class=\"footnote\" id=\"_footnote_mynote\">[<a id=\"_footnoteref_1\" class=\"footnote\" href=\"#_footnotedef_1\" title=\"View footnote.\">1</a>]</sup>\n" +
                        "</p>\n" +
                        " </div>\n" +
                        " <div id=\"footnotes\">\n" +
                        "  <hr>\n" +
                        "  <div class=\"footnote\" id=\"_footnotedef_1\">\n" +
                        "   <a href=\"#_footnoteref_1\">1</a>. A note with id.\n" +
                        "  </div>\n" +
                        " </div>\n");
    }

    @Test
    void footnoteXref() {
        assertRenderingContent("First footnote:mynote[First ref.] And footnote:mynote[] again.",
                " <div class=\"paragraph\">\n" +
                        " <p>First  <sup class=\"footnote\" id=\"_footnote_mynote\">[<a id=\"_footnoteref_1\" class=\"footnote\" href=\"#_footnotedef_1\" title=\"View footnote.\">1</a>]</sup>\n" +
                        " And  <sup class=\"footnoteref\">[<a class=\"footnote\" href=\"#_footnotedef_1\" title=\"View footnote.\">1</a>]</sup>\n" +
                        " again.</p>\n" +
                        " </div>\n" +
                        " <div id=\"footnotes\">\n" +
                        "  <hr>\n" +
                        "  <div class=\"footnote\" id=\"_footnotedef_1\">\n" +
                        "   <a href=\"#_footnoteref_1\">1</a>. First ref.\n" +
                        "  </div>\n" +
                        " </div>\n");
    }

    @Test
    void footnoteSecondDefinitionRefersToTheFirst() {
        assertRenderingContent("First footnote:dup[First.] And footnote:dup[Second.] again.",
                " <div class=\"paragraph\">\n" +
                        " <p>First  <sup class=\"footnote\" id=\"_footnote_dup\">[<a id=\"_footnoteref_1\" class=\"footnote\" href=\"#_footnotedef_1\" title=\"View footnote.\">1</a>]</sup>\n" +
                        " And  <sup class=\"footnoteref\">[<a class=\"footnote\" href=\"#_footnotedef_1\" title=\"View footnote.\">1</a>]</sup>\n" +
                        " again.</p>\n" +
                        " </div>\n" +
                        " <div id=\"footnotes\">\n" +
                        "  <hr>\n" +
                        "  <div class=\"footnote\" id=\"_footnotedef_1\">\n" +
                        "   <a href=\"#_footnoteref_1\">1</a>. First.\n" +
                        "  </div>\n" +
                        " </div>\n");
    }

    @Test
    void footnoteUnresolvedReference() {
        assertRenderingContent("A footnote:none[] B",
                " <div class=\"paragraph\">\n" +
                        " <p>A  <sup class=\"footnoteref red\" title=\"Unresolved footnote reference.\">[none]</sup>\n" +
                        " B</p>\n" +
                        " </div>\n");
    }

    @Test
    void footnoteBeforeItsTextIsUnresolved() {
        assertRenderingContent("A footnote:fw[] B footnote:fw[The text.] C",
                " <div class=\"paragraph\">\n" +
                        " <p>A  <sup class=\"footnoteref red\" title=\"Unresolved footnote reference.\">[fw]</sup>\n" +
                        " B  <sup class=\"footnote\" id=\"_footnote_fw\">[<a id=\"_footnoteref_1\" class=\"footnote\" href=\"#_footnotedef_1\" title=\"View footnote.\">1</a>]</sup>\n" +
                        " C</p>\n" +
                        " </div>\n" +
                        " <div id=\"footnotes\">\n" +
                        "  <hr>\n" +
                        "  <div class=\"footnote\" id=\"_footnotedef_1\">\n" +
                        "   <a href=\"#_footnoteref_1\">1</a>. The text.\n" +
                        "  </div>\n" +
                        " </div>\n");
    }

    @Test
    void footnoterefLegacy() {
        assertRenderingContent("Some text footnoteref:[myid,A note.] And footnote:myid[] again.",
                " <div class=\"paragraph\">\n" +
                        " <p>Some text  <sup class=\"footnote\" id=\"_footnote_myid\">[<a id=\"_footnoteref_1\" class=\"footnote\" href=\"#_footnotedef_1\" title=\"View footnote.\">1</a>]</sup>\n" +
                        " And  <sup class=\"footnoteref\">[<a class=\"footnote\" href=\"#_footnotedef_1\" title=\"View footnote.\">1</a>]</sup>\n" +
                        " again.</p>\n" +
                        " </div>\n" +
                        " <div id=\"footnotes\">\n" +
                        "  <hr>\n" +
                        "  <div class=\"footnote\" id=\"_footnotedef_1\">\n" +
                        "   <a href=\"#_footnoteref_1\">1</a>. A note.\n" +
                        "  </div>\n" +
                        " </div>\n");
    }

    @Test
    void multipleFootnotes() {
        assertRenderingContent("First footnote:[First note.] Second footnote:[Second note.]",
                " <div class=\"paragraph\">\n" +
                        " <p>First  <sup class=\"footnote\">[<a id=\"_footnoteref_1\" class=\"footnote\" href=\"#_footnotedef_1\" title=\"View footnote.\">1</a>]</sup>\n" +
                        " Second  <sup class=\"footnote\">[<a id=\"_footnoteref_2\" class=\"footnote\" href=\"#_footnotedef_2\" title=\"View footnote.\">2</a>]</sup>\n" +
                        "</p>\n" +
                        " </div>\n" +
                        " <div id=\"footnotes\">\n" +
                        "  <hr>\n" +
                        "  <div class=\"footnote\" id=\"_footnotedef_1\">\n" +
                        "   <a href=\"#_footnoteref_1\">1</a>. First note.\n" +
                        "  </div>\n" +
                        "  <div class=\"footnote\" id=\"_footnotedef_2\">\n" +
                        "   <a href=\"#_footnoteref_2\">2</a>. Second note.\n" +
                        "  </div>\n" +
                        " </div>\n");
    }

    @Test
    void tocMacro() {
        assertRendering("= Test\n\nbefore\n\ntoc::[]\n\n== Section A\n\ncontent",
                "<!DOCTYPE html>\n" +
                        "<html lang=\"en\">\n" +
                        "<head>\n" +
                        " <meta charset=\"UTF-8\">\n" +
                        " <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n" +
                        " <meta name=\"generator\" content=\"Asciidoctor \">\n" +
                        " <title>Test</title>\n" +
                        "</head>\n" +
                        "<body class=\"article\">\n" +
                        " <div id=\"header\">\n" +
                        " <h1>Test</h1>\n" +
                        " </div>\n" +
                        " <div id=\"content\">\n" +
                        " <div id=\"preamble\">\n" +
                        " <div class=\"sectionbody\">\n" +
                        " <p> <div class=\"paragraph\">\n" +
                        " <p>\n" +
                        "before\n" +
                        " </p>\n" +
                        " </div>\n" +
                        "</p>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " <div id=\"toc\" class=\"toc\">\n" +
                        "  <div id=\"toctitle\">Table of Contents</div>\n" +
                        " <ul class=\"sectlevel1\">\n" +
                        " <li><a href=\"#_section_a\">Section A</a>\n" +
                        " </li>\n" +
                        " </ul>\n" +
                        " </div>\n" +
                        " <div class=\"sect1\">\n" +
                        "  <h2 id=\"_section_a\">Section A</h2>\n" +
                        " <div class=\"sectionbody\">\n" +
                        " <div class=\"paragraph\">\n" +
                        " <p>\n" +
                        "content\n" +
                        " </p>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " <div id=\"footer\">\n" +
                        "  <div id=\"footer-text\">\n" +
                        "  </div>\n" +
                        " </div>\n" +
                        "</body>\n" +
                        "</html>\n");
    }

    @Test
    void floatingTitle() {
        assertRenderingContent("[discrete]\n== A Title\n\ncontent",
                " <h2 class=\"discrete\" id=\"_a_title\">A Title</h2>\n" +
                        " <div class=\"paragraph\">\n" +
                        " <p>\n" +
                        "content\n" +
                        " </p>\n" +
                        " </div>\n");
    }

    @Test
    void discreteHeadingStaysInItsSection() {
        assertRenderingContent("== Section A\n\npara A\n\n[discrete]\n== Same level as the section\n\npara B\n\n== Section D\n\npara D",
                " <div class=\"sect1\">\n" +
                        "  <h2 id=\"_section_a\">Section A</h2>\n" +
                        " <div class=\"sectionbody\">\n" +
                        " <div class=\"paragraph\">\n" +
                        " <p>\n" +
                        "para A\n" +
                        " </p>\n" +
                        " </div>\n" +
                        " <h2 class=\"discrete\" id=\"_same_level_as_the_section\">Same level as the section</h2>\n" +
                        " <div class=\"paragraph\">\n" +
                        " <p>\n" +
                        "para B\n" +
                        " </p>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " <div class=\"sect1\">\n" +
                        "  <h2 id=\"_section_d\">Section D</h2>\n" +
                        " <div class=\"sectionbody\">\n" +
                        " <div class=\"paragraph\">\n" +
                        " <p>\n" +
                        "para D\n" +
                        " </p>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " </div>\n");
    }

    @Test
    void openBlock() {
        assertRenderingContent("--\ncontent\n--",
                " <div class=\"openblock\">\n" +
                        "  <div class=\"content\">\n" +
                        "content  </div>\n" +
                        " </div>\n");
    }

    @Test
    void exampleBlock() {
        assertRenderingContent("====\ncontent\n====",
                " <div class=\"exampleblock\">\n" +
                        "  <div class=\"content\">\n" +
                        "content  </div>\n" +
                        " </div>\n");
    }

    @Test
    void nestedOrderedList() {
        assertRenderingContent(". item 1\n.. nested 1.1\n.. nested 1.2\n. item 2",
                " <div class=\"olist\">\n" +
                        " <ol>\n" +
                        "  <li>\n" +
                        " <div class=\"paragraph\">\n" +
                        "item 1 <div class=\"olist\">\n" +
                        " <ol>\n" +
                        "  <li>\n" +
                        " <p>\n" +
                        "nested 1.1\n" +
                        " </p>\n" +
                        "  </li>\n" +
                        "  <li>\n" +
                        " <p>\n" +
                        "nested 1.2\n" +
                        " </p>\n" +
                        "  </li>\n" +
                        " </ol>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        "  </li>\n" +
                        "  <li>\n" +
                        " <p>\n" +
                        "item 2\n" +
                        " </p>\n" +
                        "  </li>\n" +
                        " </ol>\n" +
                        " </div>\n");
    }

    void nestedUnorderedList() {
        assertRenderingContent("* item 1\n** nested 1.1\n** nested 1.2\n* item 2",
                " <div class=\"ulist\">\n" +
                        " <ul>\n" +
                        "  <li>\n" +
                        " <div class=\"paragraph\">\n" +
                        "item 1 <div class=\"ulist\">\n" +
                        " <ul>\n" +
                        "  <li>\n" +
                        " <p>\n" +
                        "nested 1.1\n" +
                        " </p>\n" +
                        "  </li>\n" +
                        "  <li>\n" +
                        " <p>\n" +
                        "nested 1.2\n" +
                        " </p>\n" +
                        "  </li>\n" +
                        " </ul>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        "  </li>\n" +
                        "  <li>\n" +
                        " <p>\n" +
                        "item 2\n" +
                        " </p>\n" +
                        "  </li>\n" +
                        " </ul>\n" +
                        " </div>\n");
    }

    @Test
    void verseBlock() {
        assertRenderingContent("[verse]\n____\nA line\nAnother line\n____",
                " <div class=\"verseblock\">\n" +
                        "  <pre class=\"content\">\n" +
                        "A line Another line  </pre>\n" +
                        " </div>");
    }

    @Test
    void quoteBlockNoArgs() {
        assertRenderingContent("[quote]\n____\nBe yourself\n____",
                " <div class=\"quoteblock\">\n" +
                        "  <blockquote>\n" +
                        "Be yourself  </blockquote>\n" +
                        " </div>");
    }

    @Test
    void btnMacro() {
        assertRenderingContent("Press btn:[OK] to continue.",
                " <div class=\"paragraph\">\n" +
                        " <p>Press  <b class=\"button\">OK</b>\n to continue.</p>\n" +
                        " </div>\n");
    }

    @Test
    void kbdMacro() {
        assertRenderingContent("Press kbd:[F5] to refresh.",
                " <div class=\"paragraph\">\n" +
                        " <p>Press  <kbd>F5</kbd>\n to refresh.</p>\n" +
                        " </div>\n");
    }

    @Test
    void kbdMacroCombo() {
        assertRenderingContent("Press kbd:[Ctrl+F5] to refresh.",
                " <div class=\"paragraph\">\n" +
                        " <p>Press <kbd>Ctrl</kbd> + <kbd>F5</kbd>\n to refresh.</p>\n" +
                        " </div>\n");
    }

    @Test
    void unknownMacroIsWrittenAsTextByDefault() { // as asciidoctor writes a macro no extension registers
        assertRenderingContent("Set tooltip:foo[a hint] and config_property_copy_button:quarkus.http.port[] here.",
                " <div class=\"paragraph\">\n" +
                        " <p>Set tooltip:foo[a hint] and config_property_copy_button:quarkus.http.port[] here.</p>\n" +
                        " </div>\n");
    }

    @Test
    void unknownMacroFailsWhenExplicitlyRequested() { // most often a mistake in the document, so the attribute can fail it
        final var error = assertThrows(IllegalArgumentException.class,
                () -> assertRenderingContent(":yupiik-renderer-asciidoctorlikehtml-unknownMacro: fail\n\nSet tooltip:foo[a hint] here.", ""));
        assertEquals("Unknown macro 'tooltip' in 'tooltip:foo[a hint]', set the attribute " +
                "yupiik-renderer-asciidoctorlikehtml-unknownMacro or Configuration.setUnknownMacro() to 'text' or 'ignore' to render it",
                error.getMessage());
    }

    @Test
    void unknownMacroIgnored() {
        assertRenderingContent(":yupiik-renderer-asciidoctorlikehtml-unknownMacro: ignore\n\nSet tooltip:foo[a hint] here.",
                " <div class=\"paragraph\">\n" +
                        " <p>Set  here.</p>\n" +
                        " </div>\n");
    }

    @Test
    void unknownInlineMacroIsWrittenAsTextWhenRequested() { // the attribute is still honored
        assertRenderingContent(":yupiik-renderer-asciidoctorlikehtml-unknownMacro: text\n\n" +
                        "Set tooltip:foo[a hint] and config_property_copy_button:quarkus.http.port[] here.",
                " <div class=\"paragraph\">\n" +
                        " <p>Set tooltip:foo[a hint] and config_property_copy_button:quarkus.http.port[] here.</p>\n" +
                        " </div>\n");
    }

    @Test
    void unknownInlineMacroKeepsItsAttributesAndEscapesItsText() {
        assertRenderingContent(":yupiik-renderer-asciidoctorlikehtml-unknownMacro: TEXT\n\nSee tooltip:foo[a <b> & c,role=x].",
                " <div class=\"paragraph\">\n" +
                        " <p>See tooltip:foo[a &lt;b&gt; &amp; c,role=x].</p>\n" +
                        " </div>\n");
    }

    @Test
    void unknownMacroTextKeepsTheAttributeListAsWritten() { // a raw text macro, as asciidoctor, with its blanks, its quotes and each value in its place, escaped
        final var rawTooltip = Map.of("raw-text-macros", "tooltip");
        assertEquals(" <div class=\"paragraph\">\n" +
                        " <p>See tooltip:x[Otherwise, fail the build.] and tooltip:y[&quot;a &lt;b&gt;&quot;, c].</p>\n" +
                        " </div>\n",
                render(":yupiik-renderer-asciidoctorlikehtml-unknownMacro: text\n\n" +
                        "See tooltip:x[Otherwise, fail the build.] and tooltip:y[\"a <b>\", c].", null, UnaryOperator.identity(), rawTooltip));
        assertEquals(" <div class=\"paragraph\">\n <p>\ntooltip::z[a\\] b, c]\n </p>\n </div>\n",
                render(":yupiik-renderer-asciidoctorlikehtml-unknownMacro: text\n\ntooltip::z[a\\] b, c]\n", null, UnaryOperator.identity(), rawTooltip));
        final var error = assertThrows(IllegalArgumentException.class,
                () -> render(":yupiik-renderer-asciidoctorlikehtml-unknownMacro: fail\n\nSee tooltip:x[a, b] here.", null, UnaryOperator.identity(), rawTooltip));
        assertEquals("Unknown macro 'tooltip' in 'tooltip:x[a, b]', set the attribute " +
                        "yupiik-renderer-asciidoctorlikehtml-unknownMacro or Configuration.setUnknownMacro() to 'text' or 'ignore' to render it",
                error.getMessage());
    }

    @Test
    void unknownBlockMacroIsAParagraph() { // asciidoctor reads foo::bar[baz] as a paragraph, not as a block
        assertRenderingContent(":yupiik-renderer-asciidoctorlikehtml-unknownMacro: text\n\nbefore\n\nfoo::bar[baz]\n\nafter\n",
                " <div class=\"paragraph\">\n <p>\nbefore\n </p>\n </div>\n" +
                        " <div class=\"paragraph\">\n <p>\nfoo::bar[baz]\n </p>\n </div>\n" +
                        " <div class=\"paragraph\">\n <p>\nafter\n </p>\n </div>\n");
    }

    @Test
    void unknownMacroModeFromTheConfiguration() { // the setter, when no attribute is set
        final var doc = new Parser().parseBody("Set tooltip:foo[a hint] here.",
                new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setUnknownMacro(UnknownMacro.TEXT)
                .setAttributes(Map.of("noheader", "true")));
        renderer.visitBody(doc);
        assertEquals(" <div class=\"paragraph\">\n <p>Set tooltip:foo[a hint] here.</p>\n </div>\n", renderer.result());
    }

    @Test
    void unknownMacroAttributeValueMustBeKnown() {
        final var error = assertThrows(IllegalArgumentException.class,
                () -> assertRenderingContent(":yupiik-renderer-asciidoctorlikehtml-unknownMacro: foo\n\nSet tooltip:foo[a hint] here.", ""));
        assertEquals("Unknown value 'foo' for the attribute yupiik-renderer-asciidoctorlikehtml-unknownMacro, expected fail, ignore or text",
                error.getMessage());
    }

    @Test
    void unknownBlockMacroIgnored() { // nothing, not even the empty block the renderer wrote before
        assertRenderingContent(":yupiik-renderer-asciidoctorlikehtml-unknownMacro: ignore\n\nbefore\n\nfoo::bar[baz]\n\nafter\n",
                " <div class=\"paragraph\">\n <p>\nbefore\n </p>\n </div>\n" +
                        " <div class=\"paragraph\">\n <p>\nafter\n </p>\n </div>\n");
    }

    @Test
    void unknownMacroAttributeFromTheConfigurationAttributes() { // the attribute can come with the configuration, not only the document
        final var doc = new Parser().parseBody("Set tooltip:foo[a hint] here.",
                new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", AsciidoctorLikeHtmlRenderer.UNKNOWN_MACRO_ATTRIBUTE, "text")));
        renderer.visitBody(doc);
        assertEquals(" <div class=\"paragraph\">\n <p>Set tooltip:foo[a hint] here.</p>\n </div>\n", renderer.result());
    }

    @Test
    void unknownMacroAttributeWinsOverTheConfigurationOption() { // a document sets the attribute, the application the option
        final var doc = new Parser().parse(":yupiik-renderer-asciidoctorlikehtml-unknownMacro: ignore\n\nSet tooltip:foo[a hint] here.\n",
                new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setUnknownMacro(UnknownMacro.TEXT)
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(doc);
        assertTrue(renderer.result().contains(" <p>Set  here.</p>\n"), renderer.result());
    }

    @Test
    void preprocessorDirectiveLeftByTheParserKeepsItsEmptyBlock() { // an endif::[] after a list item, a parser gap; not an unknown macro
        assertRenderingContent("* item\nendif::[]\n",
                " <div class=\"ulist\">\n <ul>\n  <li>\n <div class=\"paragraph\">\nitem <div class=\"endifblock\">\n" +
                        " <div class=\"content\">\n </div>\n </div>\n </div>\n  </li>\n </ul>\n </div>\n");
    }

    @Test
    void onMissingMacroRendersTheMacrosOfASubclass() { // the extension point for the macros an application defines
        final var doc = new Parser().parseBody("Set tooltip:foo[a hint] and other:x[] here.",
                new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setUnknownMacro(UnknownMacro.TEXT)
                .setAttributes(Map.of("noheader", "true"))) {
            @Override
            protected void onMissingMacro(final Macro element) {
                if ("tooltip".equals(element.name())) {
                    builder.append("<span title=\"").append(escape(element.options().get(""))).append("\">")
                            .append(escape(element.label())).append("</span>");
                    return;
                }
                super.onMissingMacro(element);
            }
        };
        renderer.visitBody(doc);
        assertEquals(" <div class=\"paragraph\">\n <p>Set <span title=\"a hint\">foo</span> and other:x[] here.</p>\n </div>\n",
                renderer.result());
    }

    @Test
    void kbdMacroKeys() { // as asciidoctor, the keys are split on the first , or + after the first character
        assertRenderingContent("Press kbd:[Ctrl,Shift] to select.",
                " <div class=\"paragraph\">\n" +
                        " <p>Press <kbd>Ctrl</kbd> + <kbd>Shift</kbd>\n to select.</p>\n" +
                        " </div>\n");
        assertRenderingContent("Press kbd:[Ctrl+Shift+T] to reopen.",
                " <div class=\"paragraph\">\n" +
                        " <p>Press <kbd>Ctrl</kbd> + <kbd>Shift</kbd> + <kbd>T</kbd>\n to reopen.</p>\n" +
                        " </div>\n");
    }

    @Test
    void kbdMacroTrailingDelimiterIsAKey() { // kbd:[Ctrl++] is Ctrl and +, kbd:[Ctrl + ,] is Ctrl and ,
        assertRenderingContent("Press kbd:[Ctrl++] to zoom.",
                " <div class=\"paragraph\">\n" +
                        " <p>Press <kbd>Ctrl</kbd> + <kbd>+</kbd>\n to zoom.</p>\n" +
                        " </div>\n");
        assertRenderingContent("Press kbd:[Ctrl + ,] to open the settings.",
                " <div class=\"paragraph\">\n" +
                        " <p>Press <kbd>Ctrl</kbd> + <kbd>,</kbd>\n to open the settings.</p>\n" +
                        " </div>\n");
        assertRenderingContent("Press kbd:[+] to add.",
                " <div class=\"paragraph\">\n" +
                        " <p>Press  <kbd>+</kbd>\n to add.</p>\n" +
                        " </div>\n");
    }

    @Test
    void qAndADescriptionList() {
        assertRenderingContent("[qanda]\nQ1:: A1\nQ2:: A2\n",
                " <div class=\"qlist qanda\">\n" +
                        "  <ol>\n" +
                        "   <li>\n" +
                        "    <p><em>Q1</em></p>\n" +
                        "    <p>A1</p>\n" +
                        "   </li>\n" +
                        "   <li>\n" +
                        "    <p><em>Q2</em></p>\n" +
                        "    <p>A2</p>\n" +
                        "   </li>\n" +
                        "  </ol>\n" +
                        " </div>\n");
    }

    @Test
    void horizontalDescriptionList() {
        assertRenderingContent("[horizontal]\nT1:: D1\nT2:: D2\n",
                " <div class=\"hdlist\">\n" +
                        "  <table>\n" +
                        "   <tr>\n" +
                        "    <td class=\"hdlist1\">T1</td>\n" +
                        "    <td class=\"hdlist2\">\nD1    </td>\n" +
                        "   </tr>\n" +
                        "   <tr>\n" +
                        "    <td class=\"hdlist1\">T2</td>\n" +
                        "    <td class=\"hdlist2\">\nD2    </td>\n" +
                        "   </tr>\n" +
                        "  </table>\n" +
                        " </div>\n");
    }

    @Test
    void descriptionListsWithDocumentAttributes() {
        final var doc = new Parser().parse("""
                [id=user-guide]
                = User guide
                :title: Custom title
                :role: guide

                CPU:: The brain of the computer.

                .Shortcuts
                [horizontal,role=keys]
                Save:: Ctrl+S
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(doc);
        assertEquals("""
                 <div class="dlist">
                  <dl>
                    <dt class="hdlist1">CPU</dt>
                    <dd>
                <p>The brain of the computer.</p>
                </dd>
                  </dl>
                 </div>
                 <div class="hdlist keys">
                  <div class="title">Shortcuts</div>
                  <table>
                   <tr>
                    <td class="hdlist1">Save</td>
                    <td class="hdlist2">
                Ctrl+S    </td>
                   </tr>
                  </table>
                 </div>
                """, renderer.result());
    }

    @Test
    void simpleTable() {
        assertRenderingContent("|===\n| A1 | B1\n| A2 | B2\n|===\n",
                " <table class=\"tableblock frame-all grid-all stretch\">\n" +
                        "  <colgroup>\n" +
                        "  </colgroup>\n" +
                        "  <thead>\n" +
                        "   <tr>\n" +
                        "    <th class=\"tableblock halign-left\">\nA1    </th>\n" +
                        "    <th class=\"tableblock halign-left\">\nB1    </th>\n" +
                        "   </tr>\n" +
                        "  </thead>\n" +
                        "  <tbody>\n" +
                        "   <tr>\n" +
                        "    <td class=\"tableblock halign-left\">\n<p class=\"tableblock\">\nA2</p>\n" +
                        "    </td>\n" +
                        "    <td class=\"tableblock halign-left\">\n<p class=\"tableblock\">\nB2</p>\n" +
                        "    </td>\n" +
                        "   </tr>\n" +
                        "  </tbody>\n" +
                        " </table>\n");
    }

    @Test
    void aCellWithoutAColumnStyleShowsItsMarkup() { // a table with no cols still parses its cell text
        assertRenderingContent("""
                        |===
                        |name |`code` and *bold*
                        |===
                        """,
                """
                         <table class="tableblock frame-all grid-all stretch">
                          <colgroup>
                          </colgroup>
                          <thead>
                           <tr>
                            <th class="tableblock halign-left">
                        name    </th>
                            <th class="tableblock halign-left">
                        <code>code</code> and <strong>bold</strong>    </th>
                           </tr>
                          </thead>
                         </table>
                        """);
    }

    @Test
    void tableRowInAConditional() { // the directive lines leave nothing in the cells, the row shows only when the condition holds (#190)
        final var table = """
                |===
                | A1 | B1

                | A2 | B2

                ifndef::no-db2[]
                | A3 | B3
                endif::no-db2[]
                |===
                """;
        final var header = " <table class=\"tableblock frame-all grid-all stretch\">\n" +
                "  <colgroup>\n" +
                "  </colgroup>\n" +
                "  <thead>\n" +
                "   <tr>\n" +
                "    <th class=\"tableblock halign-left\">\nA1    </th>\n" +
                "    <th class=\"tableblock halign-left\">\nB1    </th>\n" +
                "   </tr>\n" +
                "  </thead>\n" +
                "  <tbody>\n" +
                "   <tr>\n" +
                "    <td class=\"tableblock halign-left\">\n<p class=\"tableblock\">\nA2</p>\n" +
                "    </td>\n" +
                "    <td class=\"tableblock halign-left\">\n<p class=\"tableblock\">\nB2</p>\n" +
                "    </td>\n" +
                "   </tr>\n";
        assertRenderingContent(":no-db2:\n\n" + table, header +
                "  </tbody>\n" +
                " </table>\n");
        assertRenderingContent(table, header +
                "   <tr>\n" +
                "    <td class=\"tableblock halign-left\">\n<p class=\"tableblock\">\nA3</p>\n" +
                "    </td>\n" +
                "    <td class=\"tableblock halign-left\">\n<p class=\"tableblock\">\nB3</p>\n" +
                "    </td>\n" +
                "   </tr>\n" +
                "  </tbody>\n" +
                " </table>\n");
    }

    @Test
    void tableCellParagraphOfOneElementAmongBlocks() { // as asciidoctor, each paragraph of an a| cell is a paragraph, even with one element
        assertRenderingContent("""
                        Before.

                        [cols="1",options="noheader"]
                        |===
                        a|First `one`

                        `second`

                        [.description]
                        --
                        Desc.
                        --
                        |===
                        """,
                """
                         <div class="paragraph">
                         <p>
                        Before.
                         </p>
                         </div>
                         <table class="tableblock frame-all grid-all stretch">
                          <colgroup>
                           <col style="width: 100%;">
                          </colgroup>
                          <tbody>
                           <tr>
                            <td class="tableblock halign-left">
                        <div class="content">
                         <div class="paragraph">
                         <p>First <code>one</code></p>
                         </div>
                         <div class="paragraph">
                         <p><code>second</code></p>
                         </div>
                         <div class="openblock description">
                          <div class="content description">
                        Desc.  </div>
                         </div>
                        </div>
                            </td>
                           </tr>
                          </tbody>
                         </table>
                        """);
    }

    @Test
    void tableCellParagraphInTheFirstTableOfADocument() { // the paragraph of a cell is nested, so it never becomes the preamble of the document; its <p> waits for the preamble as every nested paragraph does
        assertRendering("""
                        = Title

                        [options="noheader"]
                        |===
                        a|text

                        * item
                        |===

                        == Section

                        Body.
                        """,
                """
                        <!DOCTYPE html>
                        <html lang="en">
                        <head>
                         <meta charset="UTF-8">
                         <meta name="viewport" content="width=device-width, initial-scale=1.0">
                         <meta name="generator" content="Asciidoctor ">
                         <title>Title</title>
                        </head>
                        <body class="article">
                         <div id="header">
                         <h1>Title</h1>
                         </div>
                         <div id="content">
                         <table class="tableblock frame-all grid-all stretch">
                          <colgroup>
                          </colgroup>
                          <tbody>
                           <tr>
                            <td class="tableblock halign-left">
                        <div class="content">
                         <div class="paragraph">
                        text </div>
                         <div class="ulist">
                         <ul>
                          <li>
                         <p>
                        item
                         </p>
                          </li>
                         </ul>
                         </div>
                        </div>
                            </td>
                           </tr>
                          </tbody>
                         </table>
                         <div class="sect1">
                          <h2 id="_section">Section</h2>
                         <div class="sectionbody">
                         <div class="paragraph">
                         <p>
                        Body.
                         </p>
                         </div>
                         </div>
                         </div>
                         </div>
                         <div id="footer">
                          <div id="footer-text">
                          </div>
                         </div>
                        </body>
                        </html>
                        """);
    }

    @Test
    void tableColspan() {
        assertRenderingContent("|===\n|2+| Spans two | Last\n|===\n",
                " <table class=\"tableblock frame-all grid-all stretch\">\n" +
                        "  <colgroup>\n" +
                        "  </colgroup>\n" +
                        "  <thead>\n" +
                        "   <tr>\n" +
                        "    <th class=\"tableblock halign-left\" colspan=\"2\">\nSpans two    </th>\n" +
                        "    <th class=\"tableblock halign-left\">\nLast    </th>\n" +
                        "   </tr>\n" +
                        "  </thead>\n" +
                        " </table>\n");
    }

    @Test
    void tableRowspan() {
        assertRenderingContent("|===\n|.2+| Rows two | B\n| C | D\n|===\n",
                " <table class=\"tableblock frame-all grid-all stretch\">\n" +
                        "  <colgroup>\n" +
                        "  </colgroup>\n" +
                        "  <thead>\n" +
                        "   <tr>\n" +
                        "    <th class=\"tableblock halign-left\" rowspan=\"2\">\nRows two    </th>\n" +
                        "    <th class=\"tableblock halign-left\">\nB    </th>\n" +
                        "   </tr>\n" +
                        "  </thead>\n" +
                        "  <tbody>\n" +
                        "   <tr>\n" +
                        "    <td class=\"tableblock halign-left\">\n<p class=\"tableblock\">\nC</p>\n" +
                        "    </td>\n" +
                        "    <td class=\"tableblock halign-left\">\n<p class=\"tableblock\">\nD</p>\n" +
                        "    </td>\n" +
                        "   </tr>\n" +
                        "  </tbody>\n" +
                        " </table>\n");
    }

    @Test
    void tableHeaderOption() {
        assertRenderingContent("[%header]\n|===\n| Name | Value\n| A | 1\n|===\n",
                " <table class=\"tableblock frame-all grid-all stretch\">\n" +
                        "  <colgroup>\n" +
                        "  </colgroup>\n" +
                        "  <thead>\n" +
                        "   <tr>\n" +
                        "    <th class=\"tableblock halign-left\">\nName    </th>\n" +
                        "    <th class=\"tableblock halign-left\">\nValue    </th>\n" +
                        "   </tr>\n" +
                        "  </thead>\n" +
                        "  <tbody>\n" +
                        "   <tr>\n" +
                        "    <td class=\"tableblock halign-left\">\n<p class=\"tableblock\">\nA</p>\n" +
                        "    </td>\n" +
                        "    <td class=\"tableblock halign-left\">\n<p class=\"tableblock\">\n1</p>\n" +
                        "    </td>\n" +
                        "   </tr>\n" +
                        "  </tbody>\n" +
                        " </table>\n");
    }

    @Test
    void tableAutowidth() {
        assertRenderingContent("[%autowidth]\n|===\n| A | B\n| C | D\n|===\n",
                " <table class=\"tableblock frame-all grid-all stretch\">\n" +
                        "  <colgroup>\n" +
                        "  </colgroup>\n" +
                        "  <thead>\n" +
                        "   <tr>\n" +
                        "    <th class=\"tableblock halign-left\">\nA    </th>\n" +
                        "    <th class=\"tableblock halign-left\">\nB    </th>\n" +
                        "   </tr>\n" +
                        "  </thead>\n" +
                        "  <tbody>\n" +
                        "   <tr>\n" +
                        "    <td class=\"tableblock halign-left\">\n<p class=\"tableblock\">\nC</p>\n" +
                        "    </td>\n" +
                        "    <td class=\"tableblock halign-left\">\n<p class=\"tableblock\">\nD</p>\n" +
                        "    </td>\n" +
                        "   </tr>\n" +
                        "  </tbody>\n" +
                        " </table>\n");
    }

    @Test
    void tableStripes() {
        assertRenderingContent("[stripes=even,frame=topbot,grid=cols]\n|===\n| H1 | H2\n| A1 | A2\n| B1 | B2\n|===\n",
                " <table class=\"tableblock frame-ends grid-cols stripes-even stretch\">\n" +
                        "  <colgroup>\n" +
                        "  </colgroup>\n" +
                        "  <thead>\n" +
                        "   <tr>\n" +
                        "    <th class=\"tableblock halign-left\">\nH1    </th>\n" +
                        "    <th class=\"tableblock halign-left\">\nH2    </th>\n" +
                        "   </tr>\n" +
                        "  </thead>\n" +
                        "  <tbody>\n" +
                        "   <tr>\n" +
                        "    <td class=\"tableblock halign-left\">\n<p class=\"tableblock\">\nA1</p>\n" +
                        "    </td>\n" +
                        "    <td class=\"tableblock halign-left\">\n<p class=\"tableblock\">\nA2</p>\n" +
                        "    </td>\n" +
                        "   </tr>\n" +
                        "   <tr>\n" +
                        "    <td class=\"tableblock halign-left\">\n<p class=\"tableblock\">\nB1</p>\n" +
                        "    </td>\n" +
                        "    <td class=\"tableblock halign-left\">\n<p class=\"tableblock\">\nB2</p>\n" +
                        "    </td>\n" +
                        "   </tr>\n" +
                        "  </tbody>\n" +
                        " </table>\n");
    }

    @Test
    void tableColsAlignment() {
        assertRenderingContent("[cols=\"^,>\"]\n|===\n| Center | Right\n|===\n",
                " <table class=\"tableblock frame-all grid-all stretch\">\n" +
                        "  <colgroup>\n" +
                        "   <col style=\"width: 50%;\">\n" +
                        "   <col style=\"width: 50%;\">\n" +
                        "  </colgroup>\n" +
                        "  <thead>\n" +
                        "   <tr>\n" +
                        "    <th class=\"tableblock halign-center\">\nCenter    </th>\n" +
                        "    <th class=\"tableblock halign-right\">\nRight    </th>\n" +
                        "   </tr>\n" +
                        "  </thead>\n" +
                        " </table>\n");
    }

    @Test
    void tableColumnVerticalAlignment() { // the generated configuration tables: in cols="80,.^10,.^10" the .^ is a vertical alignment and 10 the width
        assertRenderingContent("""
                [.configuration-reference.searchable, cols="80,.^10,.^10"]
                |===

                h|Configuration property
                h|Type
                h|Default

                a|[[quarkus-http-port]] [.property-path]##link:#quarkus-http-port[`quarkus.http.port`]##

                [.description]
                --
                The HTTP port.
                --
                |int
                |`8080`
                |===
                """, """
                 <table class="tableblock frame-all grid-all stretch configuration-reference searchable">
                  <colgroup>
                   <col style="width: 80%;">
                   <col style="width: 10%;">
                   <col style="width: 10%;">
                  </colgroup>
                  <tbody>
                   <tr>
                    <th class="tableblock halign-left">
                <p class="tableblock">
                Configuration property</p>
                    </th>
                    <th class="tableblock halign-left valign-middle">
                <p class="tableblock">
                Type</p>
                    </th>
                    <th class="tableblock halign-left valign-middle">
                <p class="tableblock">
                Default</p>
                    </th>
                   </tr>
                   <tr>
                    <td class="tableblock halign-left">
                <div class="content">
                 <div class="paragraph">
                <a id="quarkus-http-port"></a>
                 <a href="#quarkus-http-port" class="property-path"><code>quarkus.http.port</code></a> </div>
                 <div class="openblock description">
                  <div class="content description">
                The HTTP port.  </div>
                 </div>
                </div>
                    </td>
                    <td class="tableblock halign-left valign-middle">
                <p class="tableblock">
                int</p>
                    </td>
                    <td class="tableblock halign-left valign-middle">
                <p class="tableblock">
                <code>8080</code></p>
                    </td>
                   </tr>
                  </tbody>
                 </table>
                """);
    }

    @Test
    void tableBuiltWithoutColumns() { // a Table built with the two-argument constructor, as before the column specifiers, renders as a table without cols
        final var parsed = (Table) new Parser().parseBody(new Reader(List.of("""
                [cols="^.^10,>90"]
                |===

                |a |b
                |===
                """.split("\n"))), null).children().get(0);
        final var legacy = new Table(parsed.elements(), parsed.options());
        assertEquals(Map.of("cols", "^.^10,>90", "noheader-option", ""), legacy.options());
        assertEquals(List.of(), legacy.columns());

        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
        renderer.visitBody(new Body(List.of(legacy)));
        assertEquals("""
                 <table class="tableblock frame-all grid-all stretch">
                  <colgroup>
                  </colgroup>
                  <tbody>
                   <tr>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                a</p>
                    </td>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                b</p>
                    </td>
                   </tr>
                  </tbody>
                 </table>
                """, renderer.result());

        final var withColumns = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
        withColumns.visitBody(new Body(List.of(parsed)));
        assertEquals("""
                 <table class="tableblock frame-all grid-all stretch">
                  <colgroup>
                   <col style="width: 10%;">
                   <col style="width: 90%;">
                  </colgroup>
                  <tbody>
                   <tr>
                    <td class="tableblock halign-center valign-middle">
                <p class="tableblock">
                a</p>
                    </td>
                    <td class="tableblock halign-right">
                <p class="tableblock">
                b</p>
                    </td>
                   </tr>
                  </tbody>
                 </table>
                """, withColumns.result());
    }

    @Test
    void tableCellAlignmentOverridesColumnAlignment() { // cols=".^,>.<" aligns the cells of each column, the specifier of a cell (^.>|, <|) wins
        assertRenderingContent("""
                [cols=".^,>.<"]
                |===
                |Name |Value

                ^.>|port <|8080
                |===
                """, """
                 <table class="tableblock frame-all grid-all stretch">
                  <colgroup>
                   <col style="width: 50%;">
                   <col style="width: 50%;">
                  </colgroup>
                  <thead>
                   <tr>
                    <th class="tableblock halign-left valign-middle">
                Name    </th>
                    <th class="tableblock halign-right valign-top">
                Value    </th>
                   </tr>
                  </thead>
                  <tbody>
                   <tr>
                    <td class="tableblock halign-center valign-bottom">
                <p class="tableblock">
                port</p>
                    </td>
                    <td class="tableblock halign-left valign-top">
                <p class="tableblock">
                8080</p>
                    </td>
                   </tr>
                  </tbody>
                 </table>
                """);
    }

    @Test
    void tableColumnMultiplierAlignment() { // cols="3*^" is three centered columns, not one column holding the alignment
        assertRenderingContent("""
                [cols="3*^"]
                |===
                |A |B |C

                |1 |2 |3
                |===
                """, """
                 <table class="tableblock frame-all grid-all stretch">
                  <colgroup>
                   <col style="width: 33%;">
                   <col style="width: 33%;">
                   <col style="width: 33%;">
                  </colgroup>
                  <thead>
                   <tr>
                    <th class="tableblock halign-center">
                A    </th>
                    <th class="tableblock halign-center">
                B    </th>
                    <th class="tableblock halign-center">
                C    </th>
                   </tr>
                  </thead>
                  <tbody>
                   <tr>
                    <td class="tableblock halign-center">
                <p class="tableblock">
                1</p>
                    </td>
                    <td class="tableblock halign-center">
                <p class="tableblock">
                2</p>
                    </td>
                    <td class="tableblock halign-center">
                <p class="tableblock">
                3</p>
                    </td>
                   </tr>
                  </tbody>
                 </table>
                """);
    }

    @Test
    void tableAutowidthColumn() { // cols="~,1": as asciidoctor, the ~ column has no width and the other widths are percentages
        assertRenderingContent("""
                [cols="~,1"]
                |===
                |Name |Description

                |port |The HTTP port
                |===
                """, """
                 <table class="tableblock frame-all grid-all stretch">
                  <colgroup>
                   <col>
                   <col style="width: 1%;">
                  </colgroup>
                  <thead>
                   <tr>
                    <th class="tableblock halign-left">
                Name    </th>
                    <th class="tableblock halign-left">
                Description    </th>
                   </tr>
                  </thead>
                  <tbody>
                   <tr>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                port</p>
                    </td>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                The HTTP port</p>
                    </td>
                   </tr>
                  </tbody>
                 </table>
                """);
    }

    @Test
    void tableColumnWidthsAreSharesOfTheirSum() { // as asciidoctor: 15%,15% is two halves, all-zero widths spread evenly, and next to a ~ column widths summing above 100 are shares too
        final var twoHalves = """
                  <colgroup>
                   <col style="width: 50%;">
                   <col style="width: 50%;">
                  </colgroup>
                  <tbody>
                   <tr>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                a</p>
                    </td>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                b</p>
                    </td>
                   </tr>
                  </tbody>
                 </table>
                """;
        assertRenderingContent("[cols=\"15%,15%\"]\n|===\n\n|a |b\n|===\n", " <table class=\"tableblock frame-all grid-all stretch\">\n" + twoHalves);
        assertRenderingContent("[cols=\"0,0\"]\n|===\n\n|a |b\n|===\n", " <table class=\"tableblock frame-all grid-all stretch\">\n" + twoHalves);
        assertRenderingContent("[cols=\"~,60,60\"]\n|===\n\n|a |b |c\n|===\n", """
                 <table class="tableblock frame-all grid-all stretch">
                  <colgroup>
                   <col>
                   <col style="width: 50%;">
                   <col style="width: 50%;">
                  </colgroup>
                  <tbody>
                   <tr>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                a</p>
                    </td>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                b</p>
                    </td>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                c</p>
                    </td>
                   </tr>
                  </tbody>
                 </table>
                """);
    }

    @Test
    void bibliographyEntry() {
        assertRenderingContent("See [[[ref]]] for details.",
                " <div class=\"paragraph\">\n" +
                        " <p>See <a id=\"ref\"></a>\n" +
                        " for details.</p>\n" +
                        " </div>\n");
    }

    @Test
    void inlineAnchorInTheMiddleOfALine() {
        assertRenderingContent("Text [[my-anchor]] more text.",
                " <div class=\"paragraph\">\n" +
                        " <p>Text <a id=\"my-anchor\"></a>\n" +
                        " more text.</p>\n" +
                        " </div>\n");
    }

    @Test
    void inlineAnchorAtTheStartOfAParagraph() {
        assertRenderingContent("[[top]] see link:#top[the top] now",
                " <div class=\"paragraph\">\n" +
                        " <p><a id=\"top\"></a>\n" +
                        " see <a href=\"#top\">the top</a>" +
                        " now</p>\n" +
                        " </div>\n");
    }

    @Test
    void inlineAnchorAtTheStartOfAHeading() { // an explicit section id, so only the anchor is checked
        assertRenderingContent("[#s]\n== [[a]] Title *b*",
                " <div class=\"sect1\">\n" +
                        "  <h2 id=\"s\"><a id=\"a\"></a>\n" +
                        " Title <strong>b</strong></h2>\n" +
                        " <div class=\"sectionbody\">\n" +
                        " </div>\n" +
                        " </div>\n");
    }

    @Test
    void inlineAnchorAtTheStartOfAListItem() {
        assertRenderingContent("* [[a]] item *b*",
                " <div class=\"ulist\">\n" +
                        " <ul>\n" +
                        "  <li>\n" +
                        " <div class=\"paragraph\">\n" +
                        "<a id=\"a\"></a>\n" +
                        " item <strong>b</strong> </div>\n" +
                        "  </li>\n" +
                        " </ul>\n" +
                        " </div>\n");
    }

    @Test
    void urlFollowedByTextInCode() { // security-openid-connect-providers.adoc, the span was dropped; asciidoctor links "https://<your" inside the code
        assertRenderingContent("Navigate to your application `https://<your ngrok instance>.ngrok-free.app/`.",
                " <div class=\"paragraph\">\n" +
                        " <p>Navigate to your application <code>https://&lt;your ngrok instance&gt;.ngrok-free.app/</code>.</p>\n" +
                        " </div>\n");
    }

    @Test
    void styledSpanAroundElements() { // as asciidoctor, the style tag holds the links, cross references and code of the run
        assertRenderingContent("""
                The use of *the https://opentelemetry.io/docs/instrumentation/java/automatic/[OpenTelemetry Agent] is not needed nor recommended*.

                _For more information, please refer to xref:cli-tooling.adoc[the Quarkus CLI guide]._

                _This property is deprecated since `3.29` (see https://github.com/quarkusio/quarkus/issues/41016)._

                [.red]#See <<sec>> first.#

                *Do not _ever_ commit secrets.*
                """,
                " <div class=\"paragraph\">\n" +
                        " <p>The use of <strong>the <a href=\"https://opentelemetry.io/docs/instrumentation/java/automatic/\">OpenTelemetry Agent</a>" +
                        " is not needed nor recommended</strong>.</p>\n" +
                        " </div>\n" +
                        " <div class=\"paragraph\">\n" +
                        " <p><em>For more information, please refer to <a href=\"cli-tooling.html\">the Quarkus CLI guide</a>" +
                        ".</em></p>\n" +
                        " </div>\n" +
                        " <div class=\"paragraph\">\n" +
                        " <p><em>This property is deprecated since <code>3.29</code> (see <a href=\"https://github.com/quarkusio/quarkus/issues/41016\">https://github.com/quarkusio/quarkus/issues/41016</a>" +
                        ").</em></p>\n" +
                        " </div>\n" +
                        " <div class=\"paragraph\">\n" +
                        " <p><span class=\"red\">See <a href=\"#sec\">[sec]</a>" +
                        " first.</span></p>\n" +
                        " </div>\n" +
                        " <div class=\"paragraph\">\n" +
                        " <p><strong>Do not <em>ever</em> commit secrets.</strong></p>\n" +
                        " </div>\n");
    }

    @Test
    void styledSpanWithRoles() { // the role stays on the run that carries it
        assertRenderingContent("""
                Run [.red]*_the link:https://a.io[tool]_* first.

                *See [.red]#this# now.*

                Mind *[.red]#this#* too, and [.blue]*[.red]#that#*.
                """,
                " <div class=\"paragraph\">\n" +
                        " <p>Run <strong class=\"red\"><em>the <a href=\"https://a.io\">tool</a>" +
                        "</em></strong> first.</p>\n" +
                        " </div>\n" +
                        " <div class=\"paragraph\">\n" +
                        " <p><strong>See <span class=\"red\">this</span> now.</strong></p>\n" +
                        " </div>\n" +
                        " <div class=\"paragraph\">\n" +
                        " <p>Mind <strong><span class=\"red\">this</span></strong> too, and <strong class=\"blue\"><span class=\"red\">that</span></strong>.</p>\n" +
                        " </div>\n");
    }

    @Test
    void styledSpanAloneInThePreamble() { // the parser keeps a paragraph around the span, which writes the preamble as asciidoctor
        assertRendering("= T\n\n*see link:https://a.io[y] now*\n\n== S\n\ntext",
                "<!DOCTYPE html>\n" +
                        "<html lang=\"en\">\n" +
                        "<head>\n" +
                        " <meta charset=\"UTF-8\">\n" +
                        " <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n" +
                        " <meta name=\"generator\" content=\"Asciidoctor \">\n" +
                        " <title>T</title>\n" +
                        "</head>\n" +
                        "<body class=\"article\">\n" +
                        " <div id=\"header\">\n" +
                        " <h1>T</h1>\n" +
                        " </div>\n" +
                        " <div id=\"content\">\n" +
                        " <div id=\"preamble\">\n" +
                        " <div class=\"sectionbody\">\n" +
                        " <div class=\"paragraph\">\n" +
                        " <p><strong>see <a href=\"https://a.io\">y</a> now</strong></p>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " <div class=\"sect1\">\n" +
                        "  <h2 id=\"_s\">S</h2>\n" +
                        " <div class=\"sectionbody\">\n" +
                        " <div class=\"paragraph\">\n" +
                        " <p>\n" +
                        "text\n" +
                        " </p>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " <div id=\"footer\">\n" +
                        "  <div id=\"footer-text\">\n" +
                        "  </div>\n" +
                        " </div>\n" +
                        "</body>\n" +
                        "</html>\n");
    }

    @Test
    void styledSpanWithOptionsInAStrongCell() { // a strong span stays one span with its role or its id; an emphasis span keeps them inside the style of the cell
        assertRenderingContent("""
                [cols="1s,1s,1s"]
                |===
                |Role |Id |Emphasis

                |[.r]*see link:https://a.io[y] now* |[#i]*see link:https://a.io[y] now* |[.r]_see link:https://a.io[y] now_
                |===
                """,
                " <table class=\"tableblock frame-all grid-all stretch\">\n" +
                        "  <colgroup>\n" +
                        "   <col style=\"width: 33%;\">\n" +
                        "   <col style=\"width: 33%;\">\n" +
                        "   <col style=\"width: 33%;\">\n" +
                        "  </colgroup>\n" +
                        "  <thead>\n" +
                        "   <tr>\n" +
                        "    <th class=\"tableblock halign-left\">\n" +
                        "<strong>Role</strong>    </th>\n" +
                        "    <th class=\"tableblock halign-left\">\n" +
                        "<strong>Id</strong>    </th>\n" +
                        "    <th class=\"tableblock halign-left\">\n" +
                        "<strong>Emphasis</strong>    </th>\n" +
                        "   </tr>\n" +
                        "  </thead>\n" +
                        "  <tbody>\n" +
                        "   <tr>\n" +
                        "    <td class=\"tableblock halign-left\">\n" +
                        "<p class=\"tableblock\">\n" +
                        "<strong class=\"r\">see <a href=\"https://a.io\">y</a> now</strong></p>\n" +
                        "    </td>\n" +
                        "    <td class=\"tableblock halign-left\">\n" +
                        "<p class=\"tableblock\">\n" +
                        "<strong id=\"i\">see <a href=\"https://a.io\">y</a> now</strong></p>\n" +
                        "    </td>\n" +
                        "    <td class=\"tableblock halign-left\">\n" +
                        "<p class=\"tableblock\">\n" +
                        "<strong><em class=\"r\">see <a href=\"https://a.io\">y</a> now</em></strong></p>\n" +
                        "    </td>\n" +
                        "   </tr>\n" +
                        "  </tbody>\n" +
                        " </table>\n");
    }

    @Test
    void styledTextInAStyledCell() { // a text of the style of the cell keeps it once, a text of another style gets both
        assertRenderingContent("""
                [cols="1s,1e"]
                |===
                |Name |Note

                |see *x* and _y_ now |see _x_ and *y* now
                |===
                """,
                " <table class=\"tableblock frame-all grid-all stretch\">\n" +
                        "  <colgroup>\n" +
                        "   <col style=\"width: 50%;\">\n" +
                        "   <col style=\"width: 50%;\">\n" +
                        "  </colgroup>\n" +
                        "  <thead>\n" +
                        "   <tr>\n" +
                        "    <th class=\"tableblock halign-left\">\n" +
                        "<strong>Name</strong>    </th>\n" +
                        "    <th class=\"tableblock halign-left\">\n" +
                        "<em>Note</em>    </th>\n" +
                        "   </tr>\n" +
                        "  </thead>\n" +
                        "  <tbody>\n" +
                        "   <tr>\n" +
                        "    <td class=\"tableblock halign-left\">\n" +
                        "<p class=\"tableblock\">\n" +
                        "<strong>see </strong><strong>x</strong><strong> and </strong><strong><em>y</em></strong><strong> now</strong></p>\n" +
                        "    </td>\n" +
                        "    <td class=\"tableblock halign-left\">\n" +
                        "<p class=\"tableblock\">\n" +
                        "<em>see </em><em>x</em><em> and </em><em><strong>y</strong></em><em> now</em></p>\n" +
                        "    </td>\n" +
                        "   </tr>\n" +
                        "  </tbody>\n" +
                        " </table>\n");
    }

    @Test
    void styledSpanInAStrongCell() { // a span of the style of the cell stays one span
        assertRenderingContent("""
                [cols="1s,1e"]
                |===
                |Name |Note

                |*see link:https://a.io[y] now* |_see `x` now_
                |===
                """,
                " <table class=\"tableblock frame-all grid-all stretch\">\n" +
                        "  <colgroup>\n" +
                        "   <col style=\"width: 50%;\">\n" +
                        "   <col style=\"width: 50%;\">\n" +
                        "  </colgroup>\n" +
                        "  <thead>\n" +
                        "   <tr>\n" +
                        "    <th class=\"tableblock halign-left\">\n" +
                        "<strong>Name</strong>    </th>\n" +
                        "    <th class=\"tableblock halign-left\">\n" +
                        "<em>Note</em>    </th>\n" +
                        "   </tr>\n" +
                        "  </thead>\n" +
                        "  <tbody>\n" +
                        "   <tr>\n" +
                        "    <td class=\"tableblock halign-left\">\n" +
                        "<p class=\"tableblock\">\n" +
                        "<strong>see <a href=\"https://a.io\">y</a>" +
                        " now</strong></p>\n" +
                        "    </td>\n" +
                        "    <td class=\"tableblock halign-left\">\n" +
                        "<p class=\"tableblock\">\n" +
                        "<em>see <code>x</code> now</em></p>\n" +
                        "    </td>\n" +
                        "   </tr>\n" +
                        "  </tbody>\n" +
                        " </table>\n");
    }

    @Test
    void styledSpanInACallOut() { // the texts of the span get no <span> of their own, unlike the other texts of a callout
        assertRenderingContent("""
                [source,java]
                ----
                var template = engine.getTemplate("item$item_aliases"); // <1>
                ----
                <1> The identifier is translated as: _Use the fragment `item_aliases` from the template `item`._
                """,
                " <div class=\"listingblock\">\n" +
                        " <div class=\"content\">\n" +
                        " <pre class=\"highlightjs highlight\"><code class=\"language-java hljs\" data-lang=\"java\">var template = engine.getTemplate(&quot;item$item_aliases&quot;); // <b class=\"conum\">(1)</b>\n" +
                        "</code></pre>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " <div class=\"colist arabic\">\n" +
                        "  <ol>\n" +
                        "   <li>\n" +
                        " <span>\n" +
                        "The identifier is translated as: \n" +
                        " </span>\n" +
                        "<em>Use the fragment <code>item_aliases</code> from the template <code>item</code>.</em>   </li>\n" +
                        "  </ol>\n" +
                        " </div>\n");
    }

    @Test
    void inlineAnchorAtTheStartOfAStyledRun() { // the anchor is written, with no empty <strong> for it, and the code is bold as asciidoctor
        assertRenderingContent("*[[a]] bold `c` text*",
                " <div class=\"paragraph\">\n" +
                        " <p><strong><a id=\"a\"></a>\n" +
                        " bold <code>c</code> text</strong></p>\n" +
                        " </div>\n");
    }

    @Test
    void inlineAnchorAtTheStartOfAParagraphOfSeveralLines() {
        assertRenderingContent("[[a]] first\nsecond",
                " <div class=\"paragraph\">\n" +
                        " <p><a id=\"a\"></a>\n" +
                        " first second</p>\n" +
                        " </div>\n");
    }

    @Test
    void inlineAnchorBeforePlainTextInAHeadingKeepsTheTableOfContentsLink() {
        assertRendering("= Test\n\ntoc::[]\n\n== [[a]] Title\n\ncontent",
                "<!DOCTYPE html>\n" +
                        "<html lang=\"en\">\n" +
                        "<head>\n" +
                        " <meta charset=\"UTF-8\">\n" +
                        " <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n" +
                        " <meta name=\"generator\" content=\"Asciidoctor \">\n" +
                        " <title>Test</title>\n" +
                        "</head>\n" +
                        "<body class=\"article\">\n" +
                        " <div id=\"header\">\n" +
                        " <h1>Test</h1>\n" +
                        " </div>\n" +
                        " <div id=\"content\">\n" +
                        " <div id=\"toc\" class=\"toc\">\n" +
                        "  <div id=\"toctitle\">Table of Contents</div>\n" +
                        " <ul class=\"sectlevel1\">\n" +
                        " <li><a href=\"#_title\">\n" +
                        " Title</a>\n" +
                        " </li>\n" +
                        " </ul>\n" +
                        " </div>\n" +
                        " <div class=\"sect1\">\n" +
                        "  <h2 id=\"_title\"><a id=\"a\"></a>\n" +
                        " Title</h2>\n" +
                        " <div class=\"sectionbody\">\n" +
                        " <div class=\"paragraph\">\n" +
                        " <p>\n" +
                        "content\n" +
                        " </p>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " <div id=\"footer\">\n" +
                        "  <div id=\"footer-text\">\n" +
                        "  </div>\n" +
                        " </div>\n" +
                        "</body>\n" +
                        "</html>\n");
    }

    @Test
    void inlineAnchorBeforePlainTextInACell() { // no <p id> inside the cell paragraph
        assertRenderingContent("|===\n|h\n\n|[[top]] text\n|===",
                " <table class=\"tableblock frame-all grid-all stretch\">\n" +
                        "  <colgroup>\n" +
                        "  </colgroup>\n" +
                        "  <thead>\n" +
                        "   <tr>\n" +
                        "    <th class=\"tableblock halign-left\">\n" +
                        "h    </th>\n" +
                        "   </tr>\n" +
                        "  </thead>\n" +
                        "  <tbody>\n" +
                        "   <tr>\n" +
                        "    <td class=\"tableblock halign-left\">\n" +
                        "<p class=\"tableblock\">\n" +
                        "<a id=\"top\"></a>\n" +
                        " text</p>\n" +
                        "    </td>\n" +
                        "   </tr>\n" +
                        "  </tbody>\n" +
                        " </table>\n");
    }

    @Test
    void bibliographyEntryAloneInAStyledRun() {
        assertRenderingContent("*[[[ref]]]* text",
                " <div class=\"paragraph\">\n" +
                        " <p><a id=\"ref\"></a>\n" +
                        " text</p>\n" +
                        " </div>\n");
    }

    @Test
    void bibliographyEntryInAStyledRun() { // the anchor is written, with no empty <strong> for it, and the code is bold as asciidoctor
        assertRenderingContent("*see [[[ref]]] x `c`*",
                " <div class=\"paragraph\">\n" +
                        " <p><strong>see <a id=\"ref\"></a>\n" +
                        " x <code>c</code></strong></p>\n" +
                        " </div>\n");
    }

    @Test
    void inlineAnchorAtTheStartOfACellParagraph() { // no empty <p id> inside the paragraph, as asciidoctor
        assertRenderingContent("""
                == S

                |===
                |h

                a| [[top]] [.property-path]##link:#top[`+++q.top+++`]##

                [.description]
                --
                d
                --
                |===
                """,
                " <div class=\"sect1\">\n" +
                        "  <h2 id=\"_s\">S</h2>\n" +
                        " <div class=\"sectionbody\">\n" +
                        " <table class=\"tableblock frame-all grid-all stretch\">\n" +
                        "  <colgroup>\n" +
                        "  </colgroup>\n" +
                        "  <thead>\n" +
                        "   <tr>\n" +
                        "    <th class=\"tableblock halign-left\">\n" +
                        "h    </th>\n" +
                        "   </tr>\n" +
                        "  </thead>\n" +
                        "  <tbody>\n" +
                        "   <tr>\n" +
                        "    <td class=\"tableblock halign-left\">\n" +
                        "<div class=\"content\">\n" +
                        " <div class=\"paragraph\">\n" +
                        " <p><a id=\"top\"></a>\n" +
                        " <a href=\"#top\" class=\"property-path\"><code>q.top</code></a>" +
                        "</p>\n" +
                        " </div>\n" +
                        " <div class=\"openblock description\">\n" +
                        "  <div class=\"content description\">\n" +
                        "d  </div>\n" +
                        " </div>\n" +
                        "</div>\n" +
                        "    </td>\n" +
                        "   </tr>\n" +
                        "  </tbody>\n" +
                        " </table>\n" +
                        " </div>\n" +
                        " </div>\n");
    }

    @Test
    void pipeTable() {
        assertRenderingContent("| A | B | C |\n|---|---|---|\n| 1 | 2 | 3 |\n| 4 | 5 | 6 |",
                " <table class=\"tableblock frame-all grid-all stretch\">\n" +
                        "  <colgroup>\n" +
                        "   <col style=\"width: 33%;\">\n" +
                        "   <col style=\"width: 33%;\">\n" +
                        "   <col style=\"width: 33%;\">\n" +
                        "  </colgroup>\n" +
                        "  <thead>\n" +
                        "   <tr>\n" +
                        "    <th class=\"tableblock halign-left\">\n" +
                        "A    </th>\n" +
                        "    <th class=\"tableblock halign-left\">\n" +
                        "B    </th>\n" +
                        "    <th class=\"tableblock halign-left\">\n" +
                        "C    </th>\n" +
                        "   </tr>\n" +
                        "  </thead>\n" +
                        "  <tbody>\n" +
                        "   <tr>\n" +
                        "    <td class=\"tableblock halign-left\">\n" +
                        "<p class=\"tableblock\">\n" +
                        "1</p>\n" +
                        "    </td>\n" +
                        "    <td class=\"tableblock halign-left\">\n" +
                        "<p class=\"tableblock\">\n" +
                        "2</p>\n" +
                        "    </td>\n" +
                        "    <td class=\"tableblock halign-left\">\n" +
                        "<p class=\"tableblock\">\n" +
                        "3</p>\n" +
                        "    </td>\n" +
                        "   </tr>\n" +
                        "   <tr>\n" +
                        "    <td class=\"tableblock halign-left\">\n" +
                        "<p class=\"tableblock\">\n" +
                        "4</p>\n" +
                        "    </td>\n" +
                        "    <td class=\"tableblock halign-left\">\n" +
                        "<p class=\"tableblock\">\n" +
                        "5</p>\n" +
                        "    </td>\n" +
                        "    <td class=\"tableblock halign-left\">\n" +
                        "<p class=\"tableblock\">\n" +
                        "6</p>\n" +
                        "    </td>\n" +
                        "   </tr>\n" +
                        "  </tbody>\n" +
                        " </table>\n");
    }

    @Test
    void tableCellSpecifiers() { // a header cell of a body row is a th, the alignment and the span come from the cell
        assertRenderingContent("[cols=\"3*\"]\n|===\n\nh|Name ^|Value .>|Note\n\n2+a|\n* one\n* two\n>|right\n|===", """
                 <table class="tableblock frame-all grid-all stretch">
                  <colgroup>
                   <col style="width: 33%;">
                   <col style="width: 33%;">
                   <col style="width: 33%;">
                  </colgroup>
                  <tbody>
                   <tr>
                    <th class="tableblock halign-left">
                <p class="tableblock">
                Name</p>
                    </th>
                    <td class="tableblock halign-center">
                <p class="tableblock">
                Value</p>
                    </td>
                    <td class="tableblock halign-left valign-bottom">
                <p class="tableblock">
                Note</p>
                    </td>
                   </tr>
                   <tr>
                    <td class="tableblock halign-left" colspan="2">
                <div class="content">
                 <div class="ulist">
                 <ul>
                  <li>
                 <p>
                one
                 </p>
                  </li>
                  <li>
                 <p>
                two
                 </p>
                  </li>
                 </ul>
                 </div>
                </div>
                    </td>
                    <td class="tableblock halign-right">
                <p class="tableblock">
                right</p>
                    </td>
                   </tr>
                  </tbody>
                 </table>
                """);
    }

    @Test
    void tableCellContent() { // as asciidoctor: text in one paragraph per paragraph, blocks in a div, nothing for an empty cell
        assertRenderingContent("[cols=\"2*\",options=\"noheader\"]\n|===\n|`code` and *bold*\na|NOTE: an admonition\n\n|\nh|link:https://example.com[Example]\n\n|first `code`\n\nsecond *bold*\na|[.myrole]\nSome *text*\n|===", """
                 <table class="tableblock frame-all grid-all stretch">
                  <colgroup>
                   <col style="width: 50%;">
                   <col style="width: 50%;">
                  </colgroup>
                  <tbody>
                   <tr>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                <code>code</code> and <strong>bold</strong></p>
                    </td>
                    <td class="tableblock halign-left">
                <div class="content">
                 <div class="admonitionblock note">
                  <table>
                    <tbody>
                     <tr>
                      <td class="icon">
                     <div class="title">NOTE</div>
                       </td>
                      <td class="content">
                an admonition    </td>
                   </tr>
                      </tbody>
                  </table>
                 </div>
                </div>
                    </td>
                   </tr>
                   <tr>
                    <td class="tableblock halign-left">
                    </td>
                    <th class="tableblock halign-left">
                <p class="tableblock">
                <a href="https://example.com">Example</a></p>
                    </th>
                   </tr>
                   <tr>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                first <code>code</code></p>
                <p class="tableblock">
                second <strong>bold</strong></p>
                    </td>
                    <td class="tableblock halign-left">
                <div class="content">
                 <div class="paragraph myrole">
                 <p>Some <strong>text</strong></p>
                 </div>
                </div>
                    </td>
                   </tr>
                  </tbody>
                 </table>
                """);
    }

    @Test
    void tableHeaderRowCells() { // as asciidoctor: the text of a header row cell has no paragraph, whatever its specifier
        assertRenderingContent("[cols=\"4*\",options=\"header\"]\n|===\n^|Centered h|Header style |Name `code` |\n|a |b |c |d\n|===", """
                 <table class="tableblock frame-all grid-all stretch">
                  <colgroup>
                   <col style="width: 25%;">
                   <col style="width: 25%;">
                   <col style="width: 25%;">
                   <col style="width: 25%;">
                  </colgroup>
                  <thead>
                   <tr>
                    <th class="tableblock halign-center">
                Centered    </th>
                    <th class="tableblock halign-left">
                Header style    </th>
                    <th class="tableblock halign-left">
                Name <code>code</code>    </th>
                    <th class="tableblock halign-left">
                    </th>
                   </tr>
                  </thead>
                  <tbody>
                   <tr>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                a</p>
                    </td>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                b</p>
                    </td>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                c</p>
                    </td>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                d</p>
                    </td>
                   </tr>
                  </tbody>
                 </table>
                """);
    }

    @Test
    void tableWithEscapedPipe() {
        assertRenderingContent("[cols=\"1,1\"]\n|===\n|Red|cat \\| dog\n|Blue|fish \\| turtle\n|===",
                " <table class=\"tableblock frame-all grid-all stretch\">\n" +
                        "  <colgroup>\n" +
                        "   <col style=\"width: 50%;\">\n" +
                        "   <col style=\"width: 50%;\">\n" +
                        "  </colgroup>\n" +
                        "  <thead>\n" +
                        "   <tr>\n" +
                        "    <th class=\"tableblock halign-left\">\nRed    </th>\n" +
                        "    <th class=\"tableblock halign-left\">\ncat | dog    </th>\n" +
                        "   </tr>\n" +
                        "  </thead>\n" +
                        "  <tbody>\n" +
                        "   <tr>\n" +
                        "    <td class=\"tableblock halign-left\">\n<p class=\"tableblock\">\nBlue</p>\n" +
                        "    </td>\n" +
                        "    <td class=\"tableblock halign-left\">\n<p class=\"tableblock\">\nfish | turtle</p>\n" +
                        "    </td>\n" +
                        "   </tr>\n" +
                        "  </tbody>\n" +
                        " </table>\n");
    }

    @Test
    void pipeTableWithEscapedPipe() {
        assertRenderingContent("| Red | cat \\| dog |\n|---|---|\n| Blue | fish \\| turtle |",
                " <table class=\"tableblock frame-all grid-all stretch\">\n" +
                        "  <colgroup>\n" +
                        "   <col style=\"width: 50%;\">\n" +
                        "   <col style=\"width: 50%;\">\n" +
                        "  </colgroup>\n" +
                        "  <thead>\n" +
                        "   <tr>\n" +
                        "    <th class=\"tableblock halign-left\">\nRed    </th>\n" +
                        "    <th class=\"tableblock halign-left\">\ncat | dog    </th>\n" +
                        "   </tr>\n" +
                        "  </thead>\n" +
                        "  <tbody>\n" +
                        "   <tr>\n" +
                        "    <td class=\"tableblock halign-left\">\n<p class=\"tableblock\">\nBlue</p>\n" +
                        "    </td>\n" +
                        "    <td class=\"tableblock halign-left\">\n<p class=\"tableblock\">\nfish | turtle</p>\n" +
                        "    </td>\n" +
                        "   </tr>\n" +
                        "  </tbody>\n" +
                        " </table>\n");
    }

    @Test
    void videoYoutube() {
        assertRenderingContent("video::dQw4w9WgXcQ[youtube]",
                " <div class=\"videoblock\">\n" +
                        " <div class=\"content\">\n" +
                        "  <iframe src=\"https://www.youtube.com/embed/dQw4w9WgXcQ?rel=0\" frameborder=\"0\" allowfullscreen>\n" +
                        "  </iframe>\n" +
                        " </div>\n" +
                        " </div>\n");
    }

    @Test
    void videoVimeo() {
        assertRenderingContent("video::76979871[vimeo]",
                " <div class=\"videoblock\">\n" +
                        " <div class=\"content\">\n" +
                        "  <iframe src=\"https://player.vimeo.com/video/76979871\" frameborder=\"0\" allowfullscreen>\n" +
                        "  </iframe>\n" +
                        " </div>\n" +
                        " </div>\n");
    }

    @Test
    void videoYoutubeWithOptions() {
        assertRenderingContent("video::dQw4w9WgXcQ[youtube,start=10,end=20,autoplay=1]",
                " <div class=\"videoblock\">\n" +
                        " <div class=\"content\">\n" +
                        "  <iframe src=\"https://www.youtube.com/embed/dQw4w9WgXcQ?rel=0&amp;start=10&amp;end=20&amp;autoplay=1\" frameborder=\"0\" allowfullscreen>\n" +
                        "  </iframe>\n" +
                        " </div>\n" +
                        " </div>\n");
    }

    @Test
    void manPageFullRender() {
        final var parser = new Parser();
        final var header = parser.parseHeader(new Reader(List.of("= ls(1)")));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(header.attributes()));
        renderer.visit(new Document(header, new Body(List.of())));
        final var result = renderer.result();
        assertTrue(result.contains("class=\"manpage\""),
                () -> "Expected 'manpage' body class in:\n" + result);
        assertTrue(result.contains("ls"),
                () -> "Expected 'ls' in title:\n" + result);
    }

    @Test
    void sourceWithLinenums() {
        assertRenderingContent("[%linenums]\n[source,java]\n----\nline1\nline2\n----",
                " <div class=\"listingblock\">\n" +
                        " <div class=\"content\">\n" +
                        " <pre class=\"highlightjs highlight linenums\"><code class=\"language-java hljs\" data-lang=\"java\" data-linenums=\"true\"><span class=\"linenums\">1</span>line1\n<span class=\"linenums\">2</span>line2\n</code></pre>\n" +
                        " </div>\n" +
                        " </div>\n");
    }

    @Test
    void sourceWithNowrap() { // %nowrap in the style or options="nowrap" reaches the pre, as for a literal block and as asciidoctor writes it
        final var expected = " <div class=\"listingblock\">\n" +
                " <div class=\"content\">\n" +
                " <pre class=\"highlightjs highlight nowrap\"><code class=\"language-java hljs\" data-lang=\"java\">line\n</code></pre>\n" +
                " </div>\n" +
                " </div>\n";
        assertRenderingContent("[source%nowrap,java]\n----\nline\n----", expected);
        assertRenderingContent("[source,java,options=\"nowrap\"]\n----\nline\n----", expected);
        assertRenderingContent("[source,java]\n----\nline\n----", expected.replace(" nowrap", ""));
    }

    @Test
    void codeBlockTitle() { // the title line can be before or after the attribute line, and a literal block has one too
        assertRenderingContent("""
                Add the extension to your build file:

                .pom.xml
                [source,xml]
                ----
                <dependency>
                    <groupId>io.quarkus</groupId>
                    <artifactId>quarkus-rest</artifactId>
                </dependency>
                ----

                Then build the application:

                [source,bash]
                .CLI
                ----
                quarkus build
                ----

                .Build output
                ....
                BUILD SUCCESS
                ....

                [source,properties]
                ----
                quarkus.http.port=8081
                ----
                """, """
                 <div class="paragraph">
                 <p>
                Add the extension to your build file:
                 </p>
                 </div>
                 <div class="listingblock">
                  <div class="title">pom.xml</div>
                 <div class="content">
                 <pre class="highlightjs highlight"><code class="language-xml hljs" data-lang="xml">&lt;dependency&gt;
                    &lt;groupId&gt;io.quarkus&lt;/groupId&gt;
                    &lt;artifactId&gt;quarkus-rest&lt;/artifactId&gt;
                &lt;/dependency&gt;
                </code></pre>
                 </div>
                 </div>
                 <div class="paragraph">
                 <p>
                Then build the application:
                 </p>
                 </div>
                 <div class="listingblock">
                  <div class="title">CLI</div>
                 <div class="content">
                 <pre class="highlightjs highlight"><code class="language-bash hljs" data-lang="bash">quarkus build
                </code></pre>
                 </div>
                 </div>
                 <div class="literalblock">
                  <div class="title">Build output</div>
                 <div class="content">
                 <pre>BUILD SUCCESS</pre>
                 </div>
                 </div>
                 <div class="listingblock">
                 <div class="content">
                 <pre class="highlightjs highlight"><code class="language-properties hljs" data-lang="properties">quarkus.http.port=8081
                </code></pre>
                 </div>
                 </div>
                """);
    }

    @Test
    void attributeReferencesInBlockTitleAndAttributeLine() {
        assertRenderingContent("""
                :product: Quarkus
                :lang: properties

                .{product} configuration
                [source,{lang}]
                ----
                quarkus.http.port=8081
                ----
                """, """
                 <div class="listingblock">
                  <div class="title">Quarkus configuration</div>
                 <div class="content">
                 <pre class="highlightjs highlight"><code class="language-properties hljs" data-lang="properties">quarkus.http.port=8081
                </code></pre>
                 </div>
                 </div>
                """);
    }

    @Test
    void percentOptionPrefix() {
        assertRendering("[%collapsible]\n====\nSome text\n====",
                "<!DOCTYPE html>\n" +
                        "<html lang=\"en\">\n" +
                        "<head>\n" +
                        " <meta charset=\"UTF-8\">\n" +
                        " <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n" +
                        " <meta name=\"generator\" content=\"Asciidoctor \">\n" +
                        "</head>\n" +
                        "<body class=\"article\">\n" +
                        " <div id=\"header\">\n" +
                        " </div>\n" +
                        " <div id=\"content\">\n" +
                        " <details>\n" +
                        "  <summary class=\"title\">Details</summary>\n" +
                        "  <div class=\"content\">\n" +
                        "Some text  </div>\n" +
                        " </details>\n" +
                        " </div>\n" +
                        " <div id=\"footer\">\n" +
                        "  <div id=\"footer-text\">\n" +
                        "  </div>\n" +
                        " </div>\n" +
                        "</body>\n" +
                        "</html>\n");
    }

    @Test
    void escapedAttributeReferenceInAMacroTarget() { // the parser drops the backslash, the renderer substitutes nothing
        assertRenderingContent(":name: value\n\nimage::\\{name}.png[]\n\nSee xref:\\{name}[].\n",
                " <div class=\"imageblock\">\n" +
                        " <div class=\"content\">\n" +
                        " <img src=\"{name}.png\" alt=\"{name}\">\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " <div class=\"paragraph\">\n" +
                        " <p>See <a href=\"#{name}\">[{name}]</a>" +
                        ".</p>\n" +
                        " </div>\n");
        assertRenderingContent(":name: value\n\nimage::{name}.png[]\n\nSee xref:{name}[].\n",
                " <div class=\"imageblock\">\n" +
                        " <div class=\"content\">\n" +
                        " <img src=\"value.png\" alt=\"value\">\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " <div class=\"paragraph\">\n" +
                        " <p>See <a href=\"#value\">[value]</a>" +
                        ".</p>\n" +
                        " </div>\n");
    }

    @Test
    void styleShorthands() { // [NOTE#id.role] is an admonition, [source#id,java] keeps its language, %a%b is two options
        assertRenderingContent("[NOTE#note.important%collapsible]\n====\nRead it.\n====\n\n" +
                        "[source#main,java]\n----\nrun();\n----\n\n" +
                        "[%collapsible%open]\n.Details\n====\nShown.\n====\n",
                        " <div id=\"note\" class=\"admonitionblock note important\">\n" +
                        "  <table>\n" +
                        "    <tbody>\n" +
                        "     <tr>\n" +
                        "      <td class=\"icon\">\n" +
                        "     <div class=\"title\">NOTE</div>\n" +
                        "       </td>\n" +
                        "      <td class=\"content\">\n" +
                        "Read it.    </td>\n" +
                        "   </tr>\n" +
                        "      </tbody>\n" +
                        "  </table>\n" +
                        " </div>\n" +
                        " <div class=\"listingblock\" id=\"main\">\n" +
                        " <div class=\"content\">\n" +
                        " <pre class=\"highlightjs highlight\"><code class=\"language-java hljs\" data-lang=\"java\">run();\n" +
                        "</code></pre>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " <details open>\n" +
                        "  <summary class=\"title\">Details</summary>\n" +
                        "  <div class=\"content\">\n" +
                        "Shown.  </div>\n" +
                        " </details>\n");
    }

    @Test
    void authorAttributes() {
        assertRendering("= My Title\n:author: Dave Grohl\n:email: grohl@foofighter.com\n\nSome content here.",
                "<!DOCTYPE html>\n" +
                        "<html lang=\"en\">\n" +
                        "<head>\n" +
                        " <meta charset=\"UTF-8\">\n" +
                        " <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n" +
                        " <meta name=\"generator\" content=\"Asciidoctor \">\n" +
                        " <meta name=\"author\" content=\"Dave Grohl\">\n" +
                        " <title>My Title</title>\n" +
                        "</head>\n" +
                        "<body class=\"article\">\n" +
                        " <div id=\"header\">\n" +
                        " <h1>My Title</h1>\n" +
                        "  <div class=\"details\">\n" +
                        "   <span id=\"author\" class=\"author\">Dave Grohl</span><br>\n" +
                        "   <span id=\"email\" class=\"email\"><a href=\"mailto:grohl@foofighter.com\">grohl@foofighter.com</a></span><br>\n" +
                        "  </div>\n" +
                        " </div>\n" +
                        " <div id=\"content\">\n" +
                        " <div class=\"paragraph\">\n" +
                        " <p>\n" +
                        "Some content here.\n" +
                        " </p>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " <div id=\"footer\">\n" +
                        "  <div id=\"footer-text\">\n" +
                        "  </div>\n" +
                        " </div>\n" +
                        "</body>\n" +
                        "</html>\n");
    }

    @Test
    void revisionLineRendering() { // the revision number is prefixed by the version-label attribute
        assertRenderingContainsLines("= T\nDoc Writer\nv2.9, 2013-01-01: Ring in the new year\n\ncontent",
                "<span id=\"revnumber\">version 2.9,</span>",
                "<span id=\"revdate\">2013-01-01</span>",
                "<br><span id=\"revremark\">Ring in the new year</span>");
    }

    @Test
    void revisionLineRenderingWithoutDate() { // no comma after the number then
        assertRenderingContainsLines("= T\nDoc Writer\nv2.9\n\ncontent",
                "<span id=\"revnumber\">version 2.9</span>");
    }

    @Test
    void revisionLineRenderingWithACustomVersionLabel() {
        assertRenderingContainsLines("= T\n:version-label: Release\nDoc Writer\nv2.9\n\ncontent",
                "<span id=\"revnumber\">release 2.9</span>");
    }

    @Test
    void mailAsAnUrlIsRenderedAsABareLink() {
        assertRenderingContainsLines("= T\n:author: Doc\n:email: https://example.com/me\n\ncontent",
                "<span id=\"email\" class=\"email\"><a href=\"https://example.com/me\" class=\"bare\">https://example.com/me</a></span><br>");
    }

    @Test
    void authorWithAMailInItsName() { // the mail is not extracted from :author: so it is escaped in the output
        assertRenderingContainsLines("= T\n:author: Dave Grohl <grohl@foofighter.com>\n\ncontent",
                " <meta name=\"author\" content=\"Dave Grohl &lt;grohl@foofighter.com&gt;\">",
                "<span id=\"author\" class=\"author\">Dave Grohl &lt;grohl@foofighter.com&gt;</span><br>");
    }

    @Test
    void authorNameWithACharacterReference() { // as of asciidoctor character references are not escaped
        assertRenderingContainsLines("= T\n:reg: &#174;\nAsciiDoc{reg} WG\n\ncontent",
                " <meta name=\"author\" content=\"AsciiDoc&#174; WG\">",
                "<span id=\"author\" class=\"author\">AsciiDoc&#174; WG</span><br>");
    }

    @Test
    void multipleAuthorsLine() {
        assertRendering("= The Intrepid Chronicles\nKismet R. Lee <kismet@asciidoctor.org>; B. Steppenwolf; Pax Draeke <pax@asciidoctor.org>\n\nSome content here.",
                "<!DOCTYPE html>\n" +
                        "<html lang=\"en\">\n" +
                        "<head>\n" +
                        " <meta charset=\"UTF-8\">\n" +
                        " <meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\">\n" +
                        " <meta name=\"generator\" content=\"Asciidoctor \">\n" +
                        " <meta name=\"author\" content=\"Kismet R. Lee, B. Steppenwolf, Pax Draeke\">\n" +
                        " <title>The Intrepid Chronicles</title>\n" +
                        "</head>\n" +
                        "<body class=\"article\">\n" +
                        " <div id=\"header\">\n" +
                        " <h1>The Intrepid Chronicles</h1>\n" +
                        "  <div class=\"details\">\n" +
                        "   <span id=\"author\" class=\"author\">Kismet R. Lee</span><br>\n" +
                        "   <span id=\"email\" class=\"email\"><a href=\"mailto:kismet@asciidoctor.org\">kismet@asciidoctor.org</a></span><br>\n" +
                        "   <span id=\"author2\" class=\"author\">B. Steppenwolf</span><br>\n" +
                        "   <span id=\"author3\" class=\"author\">Pax Draeke</span><br>\n" +
                        "   <span id=\"email3\" class=\"email\"><a href=\"mailto:pax@asciidoctor.org\">pax@asciidoctor.org</a></span><br>\n" +
                        "  </div>\n" +
                        " </div>\n" +
                        " <div id=\"content\">\n" +
                        " <div class=\"paragraph\">\n" +
                        " <p>\n" +
                        "Some content here.\n" +
                        " </p>\n" +
                        " </div>\n" +
                        " </div>\n" +
                        " <div id=\"footer\">\n" +
                        "  <div id=\"footer-text\">\n" +
                        "  </div>\n" +
                        " </div>\n" +
                        "</body>\n" +
                        "</html>\n");
    }

    @Test
    void selfReferencingAttribute() { // #122, "a" is unknown when it is assigned so the reference stays in the value, which is then text
        assertRenderingContainsLines("""
                :a: ${a}
                
                See {a} here.
                """, "<p>See ${a} here.</p>");
    }

    @Test
    void selfReferencingAttributeWithSurroundingText() {
        assertRenderingContainsLines("""
                :a: x{a}y
                
                See {a} here.
                """, "<p>See x{a}y here.</p>");
    }

    @Test
    void attributeValueWithSeveralElements() { // the evaluated value is inline content, not a nested paragraph
        final var doc = new Parser().parseBody("Hi {x}.", new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "x", "*bold* text")));
        renderer.visitBody(doc);
        assertEquals("""
                 <div class="paragraph">
                 <p>Hi <strong>bold</strong> text.</p>
                 </div>
                """, renderer.result());
    }

    @Test
    void attributeCycleInTheRendererConfiguration() { // the names are unknown to the parser so the cycle only exists when rendering
        final var doc = new Parser().parseBody("Cycle: {x}.", new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true", "x", "{y}", "y", "{x}")));
        renderer.visitBody(doc);
        assertEquals("""
                 <div class="paragraph">
                 <p>Cycle: {x}.</p>
                 </div>
                """, renderer.result());
    }

    @Test
    void singleQuotedBlockAttributeValues() { // as asciidoctor, the quotes are not part of the value and protect its commas
        assertRenderingContent("""
                        [id='build-items']
                        == Build items

                        [title='Producing, consuming']
                        A paragraph.

                        [title='It\\'s a build step']
                        A step.""",
                """
                         <div class="sect1">
                          <h2 id="build-items">Build items</h2>
                         <div class="sectionbody">
                         <div class="paragraph">
                          <div class="title">Producing, consuming</div>
                         <p>
                        A paragraph.
                         </p>
                         </div>
                         <div class="paragraph">
                          <div class="title">It's a build step</div>
                         <p>
                        A step.
                         </p>
                         </div>
                         </div>
                         </div>
                        """);
    }

    @Test
    void literalBlockWithoutAttributeLine() { // as asciidoctor, a literalblock div; it failed with a NullPointerException, as '<<<' in a cell did
        assertRenderingContent("""
                == Build

                Run the build, it prints:

                ....
                [INFO] BUILD SUCCESS
                  <1 module> & *done*
                ....

                * Check the log:
                +
                ....
                Total time: 2 s
                ....

                ====
                ....
                in an example
                ....
                ====

                [cols="1,1a"]
                |===
                | Step | Output

                | build
                |
                ....
                in a cell
                ....

                | print
                |
                <<<
                |===

                .Last output
                ....
                with a title
                ....
                """, """
                 <div class="sect1">
                  <h2 id="_build">Build</h2>
                 <div class="sectionbody">
                 <div class="paragraph">
                 <p>
                Run the build, it prints:
                 </p>
                 </div>
                 <div class="literalblock">
                 <div class="content">
                 <pre>[INFO] BUILD SUCCESS
                  &lt;1 module&gt; &amp; *done*</pre>
                 </div>
                 </div>
                 <div class="ulist">
                 <ul>
                  <li>
                 <div class="paragraph">
                 <div class="paragraph">
                 <p>Check the log:</p>
                 </div>
                 <div class="literalblock">
                 <div class="content">
                 <pre>Total time: 2 s</pre>
                 </div>
                 </div>
                 </div>
                  </li>
                 </ul>
                 </div>
                 <div class="exampleblock">
                  <div class="content">
                 <div class="literalblock">
                 <div class="content">
                 <pre>in an example</pre>
                 </div>
                 </div>
                  </div>
                 </div>
                 <table class="tableblock frame-all grid-all stretch">
                  <colgroup>
                   <col style="width: 50%;">
                   <col style="width: 50%;">
                  </colgroup>
                  <thead>
                   <tr>
                    <th class="tableblock halign-left">
                Step    </th>
                    <th class="tableblock halign-left">
                Output    </th>
                   </tr>
                  </thead>
                  <tbody>
                   <tr>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                build</p>
                    </td>
                    <td class="tableblock halign-left">
                <div class="content">
                 <div class="literalblock">
                 <div class="content">
                 <pre>in a cell</pre>
                 </div>
                 </div>
                </div>
                    </td>
                   </tr>
                   <tr>
                    <td class="tableblock halign-left">
                <p class="tableblock">
                print</p>
                    </td>
                    <td class="tableblock halign-left">
                <div class="content">
                 <div class="page-break"></div>
                </div>
                    </td>
                   </tr>
                  </tbody>
                 </table>
                 <div class="literalblock">
                  <div class="title">Last output</div>
                 <div class="content">
                 <pre>with a title</pre>
                 </div>
                 </div>
                 </div>
                 </div>
                """);
    }

    @Test
    void listingDelimitedByFiveDashes() { // as asciidoctor, a ---- line is content of a ----- listing, not an <hr>
        assertRenderingContent("""
                [source,asciidoc]
                -----
                == Inner title
                ----
                nested
                ----
                -----

                after
                """, """
                 <div class="listingblock">
                 <div class="content">
                 <pre class="highlightjs highlight"><code class="language-asciidoc hljs" data-lang="asciidoc">== Inner title
                ----
                nested
                ----
                </code></pre>
                 </div>
                 </div>
                 <div class="paragraph">
                 <p>
                after
                 </p>
                 </div>
                """);
    }

    private void assertRenderingContainsLines(final String adoc, final String... lines) {
        final var doc = new Parser().parse(adoc, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visit(doc);
        final var result = renderer.result();
        for (final var line : lines) {
            assertTrue(result.lines().anyMatch(it -> line.strip().equals(it.strip())), () -> "Missing '" + line + "' in:\n" + result);
        }
    }

    private void assertRendering(final String adoc, final String html) {
        final var doc = new Parser().parse(adoc, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visit(doc);
        assertEquals(html, renderer.result());
    }

    @Test
    void crossReferencesReadAsAsciidoctorReadsThem() { // an id without # links the page, a document without extension gets the suffix
        assertRenderingContent("""
                        = Guide

                        [#install]
                        == Install

                        === Other details

                        See <<_other_details>>, xref:install[] and xref:cli-tooling#dev-mode[the CLI].
                        """,
                """
                         <div class="sect0">
                          <h1 id="_guide">Guide</h1>
                         <div class="sectionbody">
                         <div class="sect1">
                          <h2 id="install">Install</h2>
                         <div class="sectionbody">
                         <div class="sect2">
                          <h3 id="_other_details">Other details</h3>
                         <div class="sectionbody">
                         <div class="paragraph">
                         <p>See <a href="#_other_details">Other details</a>, <a href="#install">Install</a> and <a href="cli-tooling.html#dev-mode">the CLI</a>.</p>
                         </div>
                         </div>
                         </div>
                         </div>
                         </div>
                         </div>
                         </div>
                        """);
    }

    @Test
    void shorthandCrossReferencesReadAsAsciidoctorReadsThem() { // a # ends a document name, a target without # is an id
        assertRenderingContent("""
                        = Guide

                        [#openshift]
                        == OpenShift

                        See <<cdi-reference.adoc#remove_unused_beans,unused beans>>, <<config-reference#property-expressions>>, <<#openshift,the section>>, <<#openshift>>, <<guide.adoc>> and xref:cdi-reference.adoc#bean_discovery[].
                        """,
                """
                         <div class="sect0">
                          <h1 id="_guide">Guide</h1>
                         <div class="sectionbody">
                         <div class="sect1">
                          <h2 id="openshift">OpenShift</h2>
                         <div class="sectionbody">
                         <div class="paragraph">
                         <p>See <a href="cdi-reference.html#remove_unused_beans">unused beans</a>, <a href="config-reference.html#property-expressions">config-reference.html</a>, <a href="#openshift">the section</a>, <a href="#openshift">OpenShift</a>, <a href="#guide.adoc">[guide.adoc]</a> and <a href="cdi-reference.html#bean_discovery">cdi-reference.html</a>.</p>
                         </div>
                         </div>
                         </div>
                         </div>
                         </div>
                        """);
        assertRenderingContent("""
                        :relfileprefix: ../
                        :relfilesuffix: /

                        See <<cdi-reference.adoc#remove_unused_beans,unused beans>>.
                        """,
                """
                         <div class="paragraph">
                         <p>See <a href="../cdi-reference/#remove_unused_beans">unused beans</a>.</p>
                         </div>
                        """);
    }

    @Test
    void aCrossReferenceTextIsNotSubstitutedASecondTime() { // the parser already resolved it, escape included
        assertRenderingContent("""
                        :name: value

                        .My \\{name} title
                        [[t]]
                        Some text.

                        See <<t>>.
                        """,
                """
                         <div class="paragraph">
                          <div class="title">My {name} title</div>
                         <p id="t">
                        Some text.
                         </p>
                         </div>
                         <div class="paragraph">
                         <p>See <a href="#t">My {name} title</a>.</p>
                         </div>
                        """);
    }

    @Test
    void crossReferenceTextComesFromTheTarget() { // its reftext, else its title, else the id between brackets
        assertRenderingContent("""
                        [[intro,The introduction]]
                        Some *bold* text.

                        .Ports of the service
                        [[ports]]
                        |===
                        | a | b
                        |===

                        [[plain]]
                        Some *other* text.

                        See <<intro>>, <<ports>>, <<plain>> and xref:plain[].
                        """,
                """
                         <div class="paragraph" id="intro">
                         <p>Some <strong>bold</strong> text.</p>
                         </div>
                         <table class="tableblock frame-all grid-all stretch" id="ports">
                          <caption class="title">Ports of the service</caption>
                          <colgroup>
                          </colgroup>
                          <thead>
                           <tr>
                            <th class="tableblock halign-left">
                        a    </th>
                            <th class="tableblock halign-left">
                        b    </th>
                           </tr>
                          </thead>
                         </table>
                         <div class="paragraph" id="plain">
                         <p>Some <strong>other</strong> text.</p>
                         </div>
                         <div class="paragraph">
                         <p>See <a href="#intro">The introduction</a>, <a href="#ports">Ports of the service</a>, <a href="#plain">[plain]</a> and <a href="#plain">[plain]</a>.</p>
                         </div>
                        """);
    }

    @Test
    void imageUriTarget() { // imagesdir is not added to a URI or to an absolute path
        assertRenderingContent("""
                        :imagesdir: /assets

                        image::https://example.org/logo.png[]

                        image::/abs/icon.png[]
                        """,
                """
                         <div class="imageblock">
                         <div class="content">
                         <img src="https://example.org/logo.png" alt="logo">
                         </div>
                         </div>
                         <div class="imageblock">
                         <div class="content">
                         <img src="/abs/icon.png" alt="icon">
                         </div>
                         </div>
                        """);
    }

    @Test
    void optionsInTheStyleOrGrouped() { // [NOTE#note] is an admonition, %collapsible%open opens, %autowidth%noheader has no header, linenums is positional
        assertRenderingContent("""
                        [NOTE#note]
                        ====
                        A note.
                        ====

                        [%collapsible%open]
                        .Details
                        ====
                        Shown.
                        ====

                        [%autowidth%noheader]
                        |===
                        |a |b
                        |===

                        [source,properties,linenums]
                        ----
                        a=b
                        ----
                        """,
                """
                         <div id="note" class="admonitionblock note">
                          <table>
                            <tbody>
                             <tr>
                              <td class="icon">
                             <div class="title">NOTE</div>
                               </td>
                              <td class="content">
                        A note.    </td>
                           </tr>
                              </tbody>
                          </table>
                         </div>
                         <details open>
                          <summary class="title">Details</summary>
                          <div class="content">
                        Shown.  </div>
                         </details>
                         <table class="tableblock frame-all grid-all stretch">
                          <colgroup>
                          </colgroup>
                          <tbody>
                           <tr>
                            <td class="tableblock halign-left">
                        <p class="tableblock">
                        a</p>
                            </td>
                            <td class="tableblock halign-left">
                        <p class="tableblock">
                        b</p>
                            </td>
                           </tr>
                          </tbody>
                         </table>
                         <div class="listingblock">
                         <div class="content">
                         <pre class="highlightjs highlight linenums"><code class="language-properties hljs" data-lang="properties" data-linenums="true"><span class="linenums">1</span>a=b
                        </code></pre>
                         </div>
                         </div>
                        """);
    }

    @Test
    void blockTitles() { // as asciidoctor, the title of a paragraph, an admonition or a list is the first child of its wrapper
        assertRenderingContent("""
                        .Read this first
                        A paragraph with a title.

                        .Mind the gap
                        NOTE: Mind the gap.

                        .Two paragraphs
                        [WARNING]
                        ====
                        First.

                        Second.
                        ====

                        .Steps
                        . Build.
                        . Run.

                        .Tools & <parts>
                        * Maven
                        * Java
                        """,
                """
                         <div class="paragraph">
                          <div class="title">Read this first</div>
                         <p>
                        A paragraph with a title.
                         </p>
                         </div>
                         <div class="admonitionblock note">
                          <table>
                            <tbody>
                             <tr>
                              <td class="icon">
                             <div class="title">NOTE</div>
                               </td>
                              <td class="content">
                          <div class="title">Mind the gap</div>
                        Mind the gap.    </td>
                           </tr>
                              </tbody>
                          </table>
                         </div>
                         <div class="admonitionblock warning">
                          <table>
                            <tbody>
                             <tr>
                              <td class="icon">
                             <div class="title">WARNING</div>
                               </td>
                              <td class="content">
                          <div class="title">Two paragraphs</div>
                         <div class="paragraph">
                         <div class="paragraph">
                         <p>First.</p>
                         </div>
                         <div class="paragraph">
                         <p>Second.</p>
                         </div>
                         </div>
                            </td>
                           </tr>
                              </tbody>
                          </table>
                         </div>
                         <div class="olist">
                          <div class="title">Steps</div>
                         <ol>
                          <li>
                         <p>
                        Build.
                         </p>
                          </li>
                          <li>
                         <p>
                        Run.
                         </p>
                          </li>
                         </ol>
                         </div>
                         <div class="ulist">
                          <div class="title">Tools &amp; &lt;parts&gt;</div>
                         <ul>
                          <li>
                         <p>
                        Maven
                         </p>
                          </li>
                          <li>
                         <p>
                        Java
                         </p>
                          </li>
                         </ul>
                         </div>
                        """);
    }

    @Test
    void abstractTitle() { // an abstract paragraph becomes a quote block, and its title goes with it
        assertRenderingContent("""
                        .Abstract title
                        [abstract]
                        An abstract paragraph.
                        """,
                """
                         <div class="quoteblock abstract">
                          <div class="title">Abstract title</div>
                          <blockquote>
                        An abstract paragraph.  </blockquote>
                         </div>""");
    }

    @Test
    void linkTitleIsNotABlockTitle() { // the title attribute of a link or an inline image is not the title of the paragraph
        assertRenderingContent("""
                        .Read this first
                        See link:https://x.org[the site,title="Site tooltip"] and image:a.png[Alt,title="Image tooltip"] here.
                        """,
                """
                         <div class="paragraph">
                          <div class="title">Read this first</div>
                         <p>See <a href="https://x.org">the site</a> and  <span class="image"><img src="a.png" alt="Alt"></span>
                         here.</p>
                         </div>
                        """);
    }

    @Test
    void linksAfterATextWithAColon() { // 'Path' used to be read as the macro name, so the default mode failed on the line
        assertRenderingContent("Path: link:https://example.com[a], Type: link:https://example.org[b]",
                " <div class=\"paragraph\">\n <p>Path: <a href=\"https://example.com\">a</a>, Type: <a href=\"https://example.org\">b</a></p>\n </div>\n");
    }

    @Test
    void textWithAColonAndBracketsIsNotAMacro() { // 'Time' used to be read as a macro name, so the default mode failed on the line
        assertRenderingContent("Time: 10:00 [foo] bar", " <div class=\"paragraph\">\n <p>\nTime: 10:00 [foo] bar\n </p>\n </div>\n");
    }

    @Test
    void codeBlockRoleOnTheListingBlock() { // asciidoctor writes the role and the id on the block, not on <code>; a [listing] without a language keeps <code class="hljs"> for the minisite copy button
        assertRenderingContent("""
                        [source,xml,role="primary asciidoc-tabs-target-sync-cli"]
                        ----
                        <a/>
                        ----

                        .Build
                        [source#build.secondary,gradle]
                        ----
                        run()
                        ----

                        [source,java]
                        ----
                        plain();
                        ----

                        [listing,role=plain-listing]
                        ----
                        $ ls
                        ----

                        [listing%linenums]
                        ----
                        $ ls
                        ----

                        [role=lit]
                        ....
                        literal
                        ....
                        """,
                """
                         <div class="listingblock primary asciidoc-tabs-target-sync-cli">
                         <div class="content">
                         <pre class="highlightjs highlight"><code class="language-xml hljs" data-lang="xml">&lt;a/&gt;
                        </code></pre>
                         </div>
                         </div>
                         <div class="listingblock secondary" id="build">
                          <div class="title">Build</div>
                         <div class="content">
                         <pre class="highlightjs highlight"><code class="language-gradle hljs" data-lang="gradle">run()
                        </code></pre>
                         </div>
                         </div>
                         <div class="listingblock">
                         <div class="content">
                         <pre class="highlightjs highlight"><code class="language-java hljs" data-lang="java">plain();
                        </code></pre>
                         </div>
                         </div>
                         <div class="listingblock plain-listing">
                         <div class="content">
                         <pre class="highlightjs highlight"><code class="hljs">$ ls
                        </code></pre>
                         </div>
                         </div>
                         <div class="listingblock">
                         <div class="content">
                         <pre class="highlightjs highlight linenums"><code class="hljs" data-linenums="true"><span class="linenums">1</span>$ ls
                        </code></pre>
                         </div>
                         </div>
                         <div class="literalblock lit">
                         <div class="content">
                         <pre>literal</pre>
                         </div>
                         </div>
                        """);
    }

    @Test
    void codeBlockDataAttributesOnTheListingBlock() { // supportDataAttributes, true by default, forwards them with the role and the id
        final var adoc = """
                [source,java,data-line=3]
                ----
                run();
                ----
                """;
        assertRenderingContent(adoc, """
                 <div class="listingblock" data-line="3">
                 <div class="content">
                 <pre class="highlightjs highlight"><code class="language-java hljs" data-lang="java">run();
                </code></pre>
                 </div>
                 </div>
                """);
        assertRenderingContent(adoc, """
                 <div class="listingblock">
                 <div class="content">
                 <pre class="highlightjs highlight"><code class="language-java hljs" data-lang="java">run();
                </code></pre>
                 </div>
                 </div>
                """, null, c -> c.setSupportDataAttributes(false));
    }

    private void assertRenderingContent(final String adoc, final String html) {
        assertRenderingContent(adoc, html, null);
    }

    private void assertRenderingContent(final String adoc, final FontHandler fontHandler, final String html) {
        assertRenderingContent(adoc, html, null, c -> c.setFontHandler(fontHandler));
    }

    private void assertRenderingContent(final String adoc, final String html, final Path work) {
        assertRenderingContent(adoc, html, work, UnaryOperator.identity());
    }

    private void assertRenderingContent(final String adoc, final String html, final Path work,
                                        final UnaryOperator<AsciidoctorLikeHtmlRenderer.Configuration> customizer) {
        assertEquals(html, render(adoc, work, customizer));
    }

    private String render(final String adoc, final Path work, final UnaryOperator<AsciidoctorLikeHtmlRenderer.Configuration> customizer) {
        return render(adoc, work, customizer, Map.of());
    }

    private String render(final String adoc, final Path work, final UnaryOperator<AsciidoctorLikeHtmlRenderer.Configuration> customizer,
                          final Map<String, String> parserAttributes) {
        final var doc = new Parser(parserAttributes).parseBody(adoc, new Parser.ParserContext(ContentResolver.of(work != null ? work : Path.of("target/missing"))));
        final var attributes = new Parser().parseHeader(new Reader(List.of(adoc.split("\n")))).attributes();
        final var renderer = new AsciidoctorLikeHtmlRenderer(customizer.apply(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(new HashMap<>(attributes) {{
                    put("noheader", "true");
                }})));
        renderer.visitBody(doc);
        return renderer.result();
    }

    // the parser evaluates a conditional directive when it reads its line, so only a model built by hand still holds a
    // ConditionalBlock, and the renderer evaluates it with its own attributes
    private String renderModel(final List<Element> elements, final Map<String, String> attributes) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(new HashMap<>(attributes) {{
                    put("noheader", "true");
                }}));
        renderer.visitBody(new Body(elements));
        return renderer.result();
    }

    private ConditionalBlock ifdef(final String attribute, final Element... children) {
        return new ConditionalBlock(new ConditionalBlock.Ifdef(attribute), List.of(children), Map.of());
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }
}

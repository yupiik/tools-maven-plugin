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
package io.yupiik.tools.minisite.language;

import io.yupiik.tools.minisite.MiniSiteConfiguration;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class YupiikAsciidocNativePolicyTest {
    @Test
    void unmarkedShellExamplesAreLiteralParagraphs(final @TempDir Path source) {
        final var language = new YupiikAsciidoc();
        final var options = language.createOptions(MiniSiteConfiguration.builder().source(source).build());
        language.withInstance(null, instance -> {
            // Gallop fdb73e0, getting-started.adoc:39,48; no dependency on staged sources.
            for (final var example : List.of("ex: $ gallop start $$ 8 60 true &",
                    "ex: $ gallop exec $$ /opt/bin/myexec run \"my task\"")) {
                final var html = instance.convert("= Gallop\n\n" + example, options);
                final var paragraphs = Jsoup.parseBodyFragment(html).select("p");
                assertEquals(1, paragraphs.size(), html);
                assertEquals(example, paragraphs.get(0).text(), html);
                assertFalse(html.contains("\\$"), html);
                assertFalse(html.contains("MathJax"), html);
            }
            return null;
        });
    }

    @Test
    void actualGallopCommandListKeepsPrincipalsAndPhysicalContinuations(final @TempDir Path source) {
        // Verbatim Gallop fdb73e0 getting-started.adoc:34-48, including unseparated NOTE lines.
        final var content = """
                = Gallop
                :minisite-index: 100
                :minisite-index-title: Getting Started

                - `start <id> <concurrency> <timeout in seconds> <check exit code>`: starts gallop background process for the enclosing script. It will stop when `gallop await` is called and all tasks are done or when the timeout is reached.
                * id: identifier of the gallop process, you can use `$$` to get the script pid (recommended)
                * concurrency: how many tasks can be executed concurrently (matches a number of threads internally)
                * timeout in seconds: the timeout gallop can stay alive, negative or zero means infinite (not recommended)
                * check exit code: `true` or `false`, if `true` it will check the exit code of `exec` command is `0`
                ex: $ gallop start $$ 8 60 true &
                NOTE: it is important to start gallop with `&` (as a background process) since it will start a socket and keep running tasks. Also don't forget to use `wait` at the end of your script to await it.
                - `await <id>`: synchronization point for all the submitted tasks, will force gallop to not accept any new task until it is started again.
                * id: identifier of the gallop process, you can use `$$` to get the script pid (recommended)
                ex: $ gallop await
                NOTE: it is a blocking operation.
                - `exec <id> <command>`: force the execution of a command in gallop scheduler
                * id: gallop scheduler identifier (must match start value)
                * command: the command
                ex: $ gallop exec $$ /opt/bin/myexec run "my task"
                """;
        final var language = new YupiikAsciidoc();
        final var options = language.createOptions(MiniSiteConfiguration.builder().source(source).build());
        language.withInstance(null, instance -> {
            final var header = instance.header(content, options);
            assertEquals("Gallop", header.getTitle());
            assertEquals("100", header.getAttributes().get("minisite-index"));
            assertEquals("Getting Started", header.getAttributes().get("minisite-index-title"));
            final var html = instance.convert(content, options);
            final var dom = Jsoup.parseBodyFragment(html);
            final var list = dom.selectFirst(".ulist > ul");
            assertNotNull(list, html);
            final var items = list.children();
            assertEquals(3, items.size(), html);
            final var start = items.get(0).child(0);
            assertEquals("p", start.tagName(), html);
            assertEquals("start <id> <concurrency> <timeout in seconds> <check exit code>: starts gallop background process for the enclosing script. It will stop when gallop await is called and all tasks are done or when the timeout is reached.", start.text());
            assertEquals(List.of("start <id> <concurrency> <timeout in seconds> <check exit code>", "gallop await"),
                    start.select("code").eachText());
            assertTrue(start.nextElementSibling().hasClass("ulist"), html);
            final var startChildren = start.nextElementSibling().select("li > p");
            assertEquals(4, startChildren.size(), html);
            assertTrue(startChildren.get(3).text().contains("ex: $ gallop start $$ 8 60 true &"), html);
            assertTrue(startChildren.get(3).text().contains("NOTE: it is important to start gallop"), html);
            assertEquals("await <id>: synchronization point for all the submitted tasks, will force gallop to not accept any new task until it is started again.",
                    items.get(1).child(0).text());
            assertTrue(items.get(1).select(".ulist p").text().contains("ex: $ gallop await NOTE: it is a blocking operation."), html);
            assertEquals("exec <id> <command>: force the execution of a command in gallop scheduler", items.get(2).child(0).text());
            assertTrue(items.get(2).select(".ulist p").text().contains("ex: $ gallop exec $$ /opt/bin/myexec run \"my task\""), html);
            assertTrue(dom.select(".admonitionblock").isEmpty(), html);
            assertFalse(html.contains("\\$"), html);
            assertFalse(html.contains("MathJax"), html);
            return null;
        });
    }

    @Test
    void nativeSyntaxHeaderAttributesIncludesAndDollarCodeSurvive(final @TempDir Path source) throws IOException {
        Files.writeString(source.resolve("fragment.adoc"), """
                == Installation

                Use `$$` as the script pid, ex `$$_pool1`.
                Version `$major.$minor.x`, project {projectVersion}, {product}.

                *Native* _AsciiDoc_ link:guide.html[Guide].
                """);
        final var content = """
                = {product} $major.$minor.x
                :minisite-index: 100
                :minisite-title: {product} guide

                include::fragment.adoc[]
                """;
        final var language = new YupiikAsciidoc();
        final var options = language.createOptions(MiniSiteConfiguration.builder()
                .source(source).projectVersion("1.2.3").attributes(Map.of("product", "Gallop")).build());
        language.withInstance(null, instance -> {
            final var header = instance.header(content, options);
            assertEquals("Gallop $major.$minor.x", header.getTitle());
            assertEquals("Gallop guide", header.getAttributes().get("minisite-title"));
            final var html = instance.convert(content, options);
            final var dom = Jsoup.parseBodyFragment(html);
            assertEquals("Installation", dom.selectFirst("h2").text());
            assertEquals(List.of("` as the script pid, ex `_pool1", "$major.$minor.x"), dom.select("code").eachText());
            assertTrue(dom.text().contains("project 1.2.3, Gallop."), html);
            assertEquals("Native", dom.selectFirst("strong").text());
            assertEquals("AsciiDoc", dom.selectFirst("em").text());
            assertEquals("Guide", dom.selectFirst("a[href=guide.html]").text());
            assertFalse(html.contains("include::"), html);
            assertFalse(html.contains("\\$"), html);
            assertFalse(html.contains("<!DOCTYPE"), html);
            return null;
        });
    }

    @Test
    void explicitMathStillRendersAndDoesNotLeakIntoNextConversion(final @TempDir Path source) {
        final var language = new YupiikAsciidoc();
        final var options = language.createOptions(MiniSiteConfiguration.builder().source(source).build());
        language.withInstance(null, instance -> {
            final var html = instance.convert("""
                    = Math
                    :stem: asciimath
                    :local: math-only

                    stem:[x+y] asciimath:[a+b] latexmath:[c+d]
                    """, options);
            assertTrue(html.contains("\\$x+y\\$"), html);
            assertTrue(html.contains("\\$a+b\\$"), html);
            assertTrue(html.contains("\\(c+d\\)"), html);
            assertFalse(html.contains("stem:["), html);
            assertFalse(html.contains("asciimath:["), html);
            assertFalse(html.contains("latexmath:["), html);
            final var literal = instance.convert("= Literal\n\n$x+y$ $$a+b$$ {local}", options);
            assertTrue(Jsoup.parseBodyFragment(literal).text().contains("$x+y$ a+b {local}"), literal);
            assertFalse(literal.contains("\\$"), literal);
            assertFalse(literal.contains("MathJax"), literal);
            assertFalse(literal.contains("math-only"), literal);
            return null;
        });
    }

    @Test
    void hybridMarkdownLinksAreNotEnabledByTheMinisiteAdapter(final @TempDir Path source) {
        final var language = new YupiikAsciidoc();
        final var options = language.createOptions(MiniSiteConfiguration.builder().source(source).build());
        final var html = language.withInstance(null, instance -> instance.convert("""
                = Guide

                [Markdown guide](markdown-guide.html)

                link:native-guide.html[Native guide]
                """, options));
        final var dom = Jsoup.parseBodyFragment(html);
        assertTrue(dom.select("a[href=markdown-guide.html]").isEmpty(), html);
        assertTrue(dom.text().contains("[Markdown guide](markdown-guide.html)"), html);
        assertEquals("Native guide", dom.selectFirst("a[href=native-guide.html]").text());
    }
}

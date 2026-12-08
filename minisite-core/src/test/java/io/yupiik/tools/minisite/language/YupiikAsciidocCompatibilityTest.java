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
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class YupiikAsciidocCompatibilityTest {
    @Test
    void headerDoesNotResolveBodyIncludes(final @TempDir Path source) {
        final var language = new YupiikAsciidoc();
        final var options = language.createOptions(MiniSiteConfiguration.builder().source(source).build());
        final var header = language.withInstance(null, instance -> instance.header("""
                = Configuration guide
                :minisite-index: 20
                :minisite-title: Configuration

                include::missing-generated-fragment.adoc[]
                """, options));
        assertEquals("Configuration guide", header.getTitle());
        assertEquals("20", header.getAttributes().get("minisite-index"));
        assertEquals("Configuration", header.getAttributes().get("minisite-title"));
    }

    @Test
    void generatedInputsAndNestedRelativeIncludes(final @TempDir Path source) throws IOException {
        final var generated = Files.createDirectories(source.resolve("generated"));
        final var parts = Files.createDirectories(source.resolve("parts"));
        Files.writeString(generated.resolve("configuration.adoc"), """
                [cols="1,1",options=header]
                |===
                |Property |Default
                |service.port |8080
                |===
                """);
        Files.writeString(parts.resolve("chapter.adoc"), """
                == Installation

                include::snippet.adoc[]
                """);
        Files.writeString(parts.resolve("snippet.adoc"), "Run the *application*.\n");
        final var language = new YupiikAsciidoc();
        final var options = language.createOptions(MiniSiteConfiguration.builder()
                .source(source)
                .projectVersion("1.2.3")
                .attributes(Map.of("generated-dir", generated.toString()))
                .build());
        final var html = language.withInstance(null, instance -> instance.convert("""
                = Service

                Version {projectVersion}.

                include::{generated-dir}/configuration.adoc[]

                include::parts/chapter.adoc[]
                """, options));
        final var dom = Jsoup.parseBodyFragment(html);
        assertTrue(dom.text().contains("Version 1.2.3."), html);
        assertEquals("service.port", dom.select("table td").get(0).text());
        assertEquals("8080", dom.select("table td").get(1).text());
        assertEquals("Installation", dom.selectFirst("h2").text());
        assertEquals("application", dom.selectFirst("strong").text());
        assertFalse(html.contains("include::"), html);
        assertFalse(html.contains("<!DOCTYPE"), html);
    }

    @Test
    void literalTemplatesAndConsecutiveConversionsStayIndependent(final @TempDir Path source) {
        final var language = new YupiikAsciidoc();
        final var options = language.createOptions(MiniSiteConfiguration.builder().source(source).build());
        language.withInstance(null, instance -> {
            final var first = instance.convert("""
                    = First
                    :local: first-only

                    [source,handlebars]
                    ----
                    {{#if value}}{{{value}}}{{/if}}
                    ----
                    """, options);
            assertTrue(first.contains("{{#if value}}{{{value}}}{{/if}}"), first);
            final var second = instance.convert("= Second\n\n{local}\n", options);
            assertTrue(second.contains("{local}"), second);
            assertFalse(second.contains("first-only"), second);
            return null;
        });
    }

    @Test
    void listingRolesAndTitlesExposeSiteSelectors(final @TempDir Path source) {
        final var language = new YupiikAsciidoc();
        final var options = language.createOptions(MiniSiteConfiguration.builder().source(source).build());
        final var html = language.withInstance(null, instance -> instance.convert("""
                = Tabs

                .Maven
                [source,xml,role=primary]
                ----
                <dependency/>
                ----

                .Gradle
                [source,groovy,role=secondary]
                ----
                implementation 'sample'
                ----
                """, options));
        final var dom = Jsoup.parseBodyFragment(html);
        final var primary = dom.selectFirst(".listingblock.primary");
        assertNotNull(primary, html);
        assertEquals("Maven", primary.selectFirst(".title").text());
        assertNotNull(primary.selectFirst(".content pre code"), html);
        final var secondary = primary.nextElementSibling();
        assertNotNull(secondary, html);
        assertTrue(secondary.hasClass("secondary"), html);
        assertEquals("Gradle", secondary.selectFirst(".title").text());
    }
}

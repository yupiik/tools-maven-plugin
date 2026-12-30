/*
 * Copyright (c) 2020 - Yupiik SAS - https://www.yupiik.com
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
package io.yupiik.tools.minisite;

import io.yupiik.tools.common.asciidoctor.AsciidoctorConfiguration;
import io.yupiik.tools.minisite.language.YupiikAsciidoc;
import io.yupiik.tools.minisite.test.MiniSiteConfigurationBuilderProvider;
import org.jsoup.Jsoup;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static java.util.stream.Collectors.toList;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@MiniSiteConfigurationBuilderProvider
class MiniSiteTest {
    @Test
    void indexCardGridCss(final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder,
                          final MiniSiteConfigurationBuilderProvider.Asserts asserts) {
        new MiniSite(builder
                .source(Paths.get("target/test-classes/sites/MiniSiteTest/blog")) // reuse blog fixture for the assets
                .addCodeCopyButton(true)
                .build())
                .run();
        asserts.assertThat(files -> {
            final String css = files.get("css/theme.css");
            assertTrue(css.contains("nth-last-child(2):nth-child(3n + 1)"), css);
            assertFalse(css.contains(".justify-content-center"), css);
            assertFalse(css.contains(".row > .col-lg-4 {\n    flex: none;"), css);
            assertFalse(css.contains("max-width: none"), css);

            // Code blocks and syntax highlighting follow the page theme.
            assertTrue(css.contains("--pre-bg: var(--surface-2)"), css);
            assertTrue(css.contains("--pre-bg: var(--bg)"), css);
            final String syntaxCss = files.get("css/syntax-highlighting.css");
            assertTrue(syntaxCss.contains("--sh-keyword"), syntaxCss);
            assertTrue(syntaxCss.contains("--sh-comment"), syntaxCss);
            assertTrue(syntaxCss.contains("--sh-number: light-dark(#74128F, #DF8EFA)"), syntaxCss);
            assertTrue(syntaxCss.contains(".hljs-title.class_"), syntaxCss);
            assertTrue(syntaxCss.contains(".page-content-body .hljs-keyword"), syntaxCss);

            // generated page wires the local syntax css and the highlight.js v11 + copy button
            final String page = files.get("blog1.html");
            assertTrue(page.contains("css/syntax-highlighting.css"), page);
            assertTrue(page.contains("@highlightjs/cdn-assets@11.11.2/highlight.min.js"), page);
            assertTrue(page.contains("copy-code-button"), page);
            assertTrue(page.contains("hljs.highlightElement"), page);
        });
    }

    @Test
    void defaultIndexSignalTheme(final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) throws IOException {
        final var output = builder.build().getTarget();
        for (final var siteBase : List.of("", "/docs")) {
            final var target = output.resolve(siteBase.isEmpty() ? "root" : "docs");
            new MiniSite(builder
                    .source(Paths.get("target/test-classes/sites/MiniSiteTest/defaultLeftMenu"))
                    .target(target)
                    .siteBase(siteBase)
                    .build())
                    .run();

            final var index = Jsoup.parse(Files.readString(target.resolve("index.html")));
            assertTrue(index.body().hasClass("minisite-default-menu"));
            assertTrue(Files.isRegularFile(target.resolve("css/theme.css")));
            assertEquals(List.of(siteBase + "/css/theme.css?v=1.0.0"), index.select("link#theme-style").eachAttr("href"));
            assertEquals(List.of("Index text Documentation"), index.select(".index-hero .page-heading").eachText());
            assertEquals(List.of("Index sub title"), index.select(".index-hero .page-intro").eachText());
            assertEquals(List.of("A", "B"), index.select(".index-card .card-title-text").eachText());
            final var cardLinks = index.select("a.card-title-link");
            assertEquals(List.of("Open A", "Open B"), cardLinks.eachAttr("aria-label"));
            assertEquals(List.of(siteBase + "/a.html", siteBase + "/b.html"), cardLinks.eachAttr("href"));
        }
    }

    @Test
    void indexCardPreservesTitleMarkup(final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) throws IOException {
        final var source = builder.build().getTarget().resolveSibling("source");
        final var content = Files.createDirectories(source.resolve("content"));
        Files.writeString(content.resolve("project.adoc"), """
                = Project
                :minisite-index: 1
                :minisite-index-title: Project <a href="/reference.html">reference</a>

                Project documentation.
                """);
        final var configuration = builder.source(source).asciidoc(new YupiikAsciidoc()).build();
        new MiniSite(configuration).run();

        final var index = Jsoup.parse(Files.readString(configuration.getTarget().resolve("index.html")));
        assertEquals(List.of("reference"), index.select(".index-card .card-title-text a[href='/reference.html']").eachText());
        assertEquals(List.of("Open Project"), index.select(".index-card > a.card-title-link[href='/project.html']").eachAttr("aria-label"));
    }

    @Test
    void bundledLogosFollowSiteBase(final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) throws IOException {
        final var output = builder.build().getTarget();
        for (final var siteBase : List.of("", "/docs")) {
            final var target = output.resolve(siteBase.isEmpty() ? "root" : "docs");
            new MiniSite(builder
                    .source(Paths.get("target/test-classes/sites/MiniSiteTest/defaultLeftMenu"))
                    .target(target)
                    .siteBase(siteBase)
                    .logo(siteBase.isEmpty() ? null : "{{base}}/images/logo.svg")
                    .build())
                    .run();

            final var index = Jsoup.parse(Files.readString(target.resolve("index.html")));
            final var logos = index.select("img.brand-logo-light, img.brand-logo-dark");
            assertEquals(List.of(siteBase + "/images/logo-light.png"), index.select("img.brand-logo-light").eachAttr("src"));
            assertEquals(List.of(siteBase + "/images/logo-dark.png"), index.select("img.brand-logo-dark").eachAttr("src"));
            assertEquals(List.of("544", "544"), logos.eachAttr("width"));
            assertEquals(List.of("144", "144"), logos.eachAttr("height"));
            assertTrue(Files.isRegularFile(target.resolve("images/logo-light.png")));
            assertTrue(Files.isRegularFile(target.resolve("images/logo-dark.png")));
            assertTrue(Files.isRegularFile(target.resolve("images/logo.svg")));
        }
    }

    @Test
    void customLogoOverridesBundledLogos(final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) throws IOException {
        final var output = builder.build().getTarget();
        final var defaultSource = Paths.get("target/test-classes/sites/MiniSiteTest/defaultLeftMenu");
        final var localSource = output.resolveSibling("local-logo-source");
        final var content = Files.createDirectories(localSource.resolve("content"));
        Files.writeString(content.resolve("page.adoc"), "= Project\n\nProject documentation.\n");
        final var images = Files.createDirectories(localSource.resolve("assets/images"));
        final var localSvg = "<svg xmlns=\"http://www.w3.org/2000/svg\"/>";
        Files.writeString(images.resolve("logo.svg"), localSvg);

        final var configured = builder.source(defaultSource)
                .target(output.resolve("configured")).siteBase("/docs").logo("{{base}}/images/custom.svg").build();
        final var local = builder.source(localSource)
                .target(output.resolve("local")).logo("{{base}}/images/logo.svg").build();
        final var disabled = builder.source(defaultSource)
                .target(output.resolve("disabled")).logo(null).useDefaultAssets(false).build();

        new MiniSite(configured).run();
        new MiniSite(local).run();
        new MiniSite(disabled).run();

        assertSingleLogo(configured.getTarget(), "/docs/images/custom.svg");
        assertSingleLogo(local.getTarget(), "/docs/images/logo.svg");
        assertEquals(localSvg, Files.readString(local.getTarget().resolve("images/logo.svg")));
        assertSingleLogo(disabled.getTarget(), "/docs/images/logo.svg");
        assertFalse(Files.exists(disabled.getTarget().resolve("images/logo-light.png")));
        assertFalse(Files.exists(disabled.getTarget().resolve("images/logo-dark.png")));

        Files.delete(images.resolve("logo.svg"));
        final var css = Files.createDirectories(localSource.resolve("assets/css"));
        final var customCss = ".brand-logo { height: 36px; }";
        Files.writeString(css.resolve("theme.css"), customCss);
        final var customTheme = builder.source(localSource)
                .target(output.resolve("custom-theme")).useDefaultAssets(true).build();
        new MiniSite(customTheme).run();

        assertSingleLogo(customTheme.getTarget(), "/docs/images/logo.svg");
        assertEquals(customCss, Files.readString(customTheme.getTarget().resolve("css/theme.css")));
    }

    private static void assertSingleLogo(final Path target, final String src) throws IOException {
        final var index = Jsoup.parse(Files.readString(target.resolve("index.html")));
        assertEquals(List.of(src), index.select("img.brand-logo").eachAttr("src"));
        assertTrue(index.select("img.brand-logo-light, img.brand-logo-dark").isEmpty());
    }

    @Test
    void pageNotFound404(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                         final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        new MiniSite(builder.createADefault404Page(true).build()).run();
        asserts.assertContains("404.html", "<p>Go back on <a href=\"/\">home</a>.</p>\n");
    }

    @Test
    void breadcrumb(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                    final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        new MiniSite(builder.build()).run();
        asserts.assertContains("page.html", "<nav aria-label=\"breadcrumb\" style=\"padding-left: 0;\">\n" +
                "  <ol class=\"breadcrumb\" style=\"margin-left: 0;background-color: unset;padding-left: 0;\">\n" +
                "    <li class=\"breadcrumb-item\"><a href=\"/\"><svg viewBox=\"0 0 24 24\" style=\"height: 1.4rem;position: relative;top: 1px;vertical-align: top;width: 1.1rem;\"><path d=\"M10 19v-5h4v5c0 .55.45 1 1 1h3c.55 0 1-.45 1-1v-7h1.7c.46 0 .68-.57.33-.87L12.67 3.6c-.38-.34-.96-.34-1.34 0l-8.36 7.53c-.34.3-.13.87.33.87H5v7c0 .55.45 1 1 1h3c.55 0 1-.45 1-1z\" fill=\"currentColor\"></path></svg></a></li>\n" +
                "    <li class=\"breadcrumb-item\"><a href=\"foo.html\">Foo</a></li>\n" +
                "    <li class=\"breadcrumb-item active\" aria-current=\"page\">Page 1</li>\n" +
                "  </ol>\n" +
                "</nav>");
    }

    @Test
    void footerNav(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                   final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        new MiniSite(builder.build()).run();
        asserts.assertContains("page.html", " <nav class=\"page-footer-nav\" aria-label=\"Docs pages\">\n" +
                "    <a href=\"introduction.html\" class=\"page-footer-nav-link-prev\">\n" +
                "    <div>Previous</div>\n" +
                "    <div>Introduction</div>\n" +
                "</a>\n" +
                "    <a href=\"getting-started.html\" class=\"page-footer-nav-link-next\">\n" +
                "    <div>Next</div>\n" +
                "    <div>Getting Started</div>\n" +
                "</a>\n" +
                "</nav>");
    }

    @Test
    void customTemplates(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                         final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        new MiniSite(builder
                .templateExtensionPoints(Map.of("socialLinks", "this is the replacement"))
                .build())
                .run();
        asserts.assertNotContains("page.html", "{{{socialLinks}}}");
        asserts.assertContains("page.html", "this is the replacement");
    }

    @Test
    void customHeadBasePlaceholder(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                                   final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        new MiniSite(builder
                .customHead("<link rel=\"stylesheet\" href=\"{{base}}/css/site.css\">")
                .customMenu("<li id=\"custom-menu\"><a href=\"{{base}}/custom\">Custom</a></li>")
                .customScripts("<script src=\"{{base}}/js/site.js\"></script>")
                .build())
                .run();
        asserts.assertContains("page.html", "<link rel=\"stylesheet\" href=\"/css/site.css\">");
        asserts.assertContains("page.html", "<a href=\"/custom\">Custom</a>");
        asserts.assertNotContains("page.html", "class=\"minisite-default-menu\"");
        asserts.assertContains("page.html", "<script src=\"/js/site.js\"></script>");
        asserts.assertNotContains("page.html", "{{base}}");
    }

    @Test
    void leftMenuPositions(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                           final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        final List<String> warnings = warnings(builder);
        new MiniSite(builder.attributes(MENU).build()).run();
        assertEquals(List.of(), warnings);
        assertLeftMenuPositions(asserts);
    }

    @Test
    void leftMenuPositionsYupiikAsciidoc(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                                        final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        new MiniSite(builder
                .source(Paths.get("target/test-classes/sites/MiniSiteTest/leftMenuPositions")) // same site, the other engine
                .attributes(MENU)
                .asciidoc(new YupiikAsciidoc())
                .build())
                .run();
        assertLeftMenuPositions(asserts);
    }

    private static final Map<String, Object> MENU = Map.ofEntries(
                Map.entry("minisite-menu-1", "/parent.html"),
                Map.entry("minisite-menu-1-icon", "fa-book"),
                Map.entry("minisite-menu-1-1", "/child-a.html"),
                Map.entry("minisite-menu-1-1-title", "First"),
                Map.entry("minisite-menu-1-2", "/child-b"),
                Map.entry("minisite-menu-1-2-icon", "file"),
                Map.entry("minisite-menu-2", "/other.html"),
                Map.entry("minisite-menu-3", "/api/index.html?v=2"),
                Map.entry("minisite-menu-3-title", "API"),
                Map.entry("minisite-menu-3-icon", "code"),
                Map.entry("minisite-menu-4", "https://github.com/yupiik/tools-maven-plugin"),
                Map.entry("minisite-menu-4-title", "GitHub"));

    private void assertLeftMenuPositions(final MiniSiteConfigurationBuilderProvider.Asserts asserts) {
        // the same menu on each page, the entry of the page being active, none on a page which is not an entry
        asserts.assertContains("other.html", leftMenuPositions("", "/other.html"));
        asserts.assertContains("child-a.html", leftMenuPositions("", "/child-a.html"));
        asserts.assertContains("extra.html", leftMenuPositions("", "/extra.html"));
        asserts.assertNotContains("extra.html", "aria-current");
        asserts.assertThat(files -> { // the index tiles still come from minisite-index
            final String index = files.get("index.html");
            assertTrue(index.contains("Parent"), index);
            assertTrue(index.contains("Other"), index);
            assertFalse(index.contains("First child"), index);
            assertFalse(index.contains("Second child"), index);
        });
    }

    /**
     * @param siteBase   the site base written before the entries from the root.
     * @param activePath the path of the page the menu is rendered for.
     * @return the menu of the leftMenuPositions site for that page.
     */
    private String leftMenuPositions(final String siteBase, final String activePath) {
        return "    <ul>\n" +
                "<li>\n" +
                "    <a title=\"Parent\" href=\"" + siteBase + "/parent.html\"" + current("/parent.html", activePath) + ">\n" +
                "        <i class=\"fas fa-book\"></i>Parent\n" +
                "    </a>\n" +
                "<ul>\n" +
                "<li>\n" +
                "    <a title=\"First child\" href=\"" + siteBase + "/child-a.html\"" + current("/child-a.html", activePath) + ">\n" +
                "        <i class=\"\"></i>First\n" +
                "    </a>\n" +
                "</li><li>\n" +
                "    <a title=\"Second child\" href=\"" + siteBase + "/child-b.html\"" + current("/child-b.html", activePath) + ">\n" +
                "        <i class=\"fas fa-file\"></i>Second child\n" +
                "    </a>\n" +
                "</li></ul>\n" +
                "</li><li>\n" +
                "    <a title=\"Other\" href=\"" + siteBase + "/other.html\"" + current("/other.html", activePath) + ">\n" +
                "        <i class=\"fas fa-robot\"></i>Other\n" +
                "    </a>\n" +
                "</li><li>\n" +
                "    <a title=\"API\" href=\"" + siteBase + "/api/index.html?v=2\">\n" +
                "        <i class=\"fas fa-code\"></i>API\n" +
                "    </a>\n" +
                "</li><li>\n" +
                "    <a title=\"GitHub\" href=\"https://github.com/yupiik/tools-maven-plugin\">\n" +
                "        <i class=\"\"></i>GitHub\n" +
                "    </a>\n" +
                "</li>\n" +
                "    </ul>\n";
    }

    private String current(final String path, final String activePath) {
        return path.equals(activePath) ? " aria-current=\"page\"" : "";
    }

    @Test
    void leftMenuSiteBaseTrailingSlash(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                                       final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        // a site base ending with a slash does not give a double slash before the path
        new MiniSite(builder
                .source(Paths.get("target/test-classes/sites/MiniSiteTest/leftMenuPositions"))
                .siteBase("http://localhost:4200/")
                .attributes(MENU)
                .build())
                .run();
        asserts.assertContains("other.html", leftMenuPositions("http://localhost:4200", "/other.html"));
        asserts.assertNotContains("other.html", "4200//parent.html");
    }

    @Test
    void leftMenuHome(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                      final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        // an entry ending with a slash names the index.html of that folder, so the page is found and marked
        new MiniSite(builder.build()).run();
        final String home = "    <a title=\"Docs home\" href=\"/docs/index.html\"";
        asserts.assertContains("docs/index.html", home + " aria-current=\"page\">\n        <i class=\"fas fa-download\"></i>Docs home\n");
        asserts.assertContains("docs/other.html", home + ">\n");
        asserts.assertContains("docs/other.html", "    <a title=\"Other\" href=\"/docs/other.html\" aria-current=\"page\">\n");
    }

    @Test
    void leftMenuPrefix(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                        final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        // the attributes of the page headers, with the prefix written with and without its trailing slash, completed
        // attribute by attribute by the configuration ones: the first title and the second entry come from the configuration
        new MiniSite(builder
                .attributes(Map.of("minisite-menu-1-title", "Global", "minisite-menu-2", "https://yupiik.io", "minisite-menu-2-title", "Yupiik"))
                .build())
                .run();
        asserts.assertContains("docs/child.html", "<a title=\"Yupiik\" href=\"https://yupiik.io\">");
        final String parent = "<li>\n" +
                "    <a title=\"Parent\" href=\"/docs/parent.html\"";
        final String middle = ">\n" +
                "        <i class=\"fas fa-download\"></i>Global\n" +
                "    </a>\n" +
                "<ul>\n" +
                "<li>\n" +
                "    <a title=\"Child\" href=\"/docs/child.html\"";
        final String child = ">\n" +
                "        <i class=\"\"></i>Child\n" +
                "    </a>\n" +
                "</li></ul>\n" +
                "</li>";
        asserts.assertContains("docs/child.html", parent + middle + " aria-current=\"page\"" + child);
        asserts.assertContains("docs/parent.html", parent + " aria-current=\"page\"" + middle + child);
    }

    @Test
    void leftMenuPageWinsYupiikAsciidoc(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                                       final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        // a page attribute wins over the configuration one (with asciidoctor the configuration attributes are locked by asciidoctor itself)
        new MiniSite(builder
                .source(Paths.get("target/test-classes/sites/MiniSiteTest/leftMenuPrefix"))
                .attributes(Map.of("minisite-menu-1", "/elsewhere.html", "minisite-menu-1-title", "Elsewhere"))
                .asciidoc(new YupiikAsciidoc())
                .build())
                .run();
        asserts.assertContains("docs/child.html", "<a title=\"Parent\" href=\"/docs/parent.html\">\n        <i class=\"fas fa-download\"></i>Elsewhere\n");
        asserts.assertNotContains("docs/child.html", "elsewhere.html");
    }

    @Test
    void leftMenuBrokenTemplate(final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        // the menu is rendered once before the parallel rendering, so a broken template fails the build
        final IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> new MiniSite(builder.build()).run());
        assertEquals("Missing {{/if}} at index 24", error.getMessage());
    }

    @Test
    void leftMenuLegacySiteBaseTrailingSlash(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                                             final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        // the legacy menu gets the site base without its trailing slash too
        new MiniSite(builder
                .source(Paths.get("target/test-classes/sites/MiniSiteTest/leftMenuLegacy"))
                .siteBase("http://localhost:4200/")
                .build())
                .run();
        asserts.assertContains("first.html", "    <a title=\"First\" href=\"http://localhost:4200/first.html\" aria-current=\"page\">\n");
        asserts.assertNotContains("first.html", "4200//first.html");
    }

    @Test
    void leftMenuLegacy(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                        final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        final List<String> warnings = warnings(builder);
        new MiniSite(builder.build()).run();
        assertEquals(List.of("The left menu built from the minisite-index attributes is deprecated.\n" +
                "These pages no longer define their left menu with minisite-menu attributes and should be migrated; " +
                "the full new syntax is at the end of this message:\n" +
                "- /first.html\n" +
                "- /second.html\n" +
                "\n" +
                "To apply the migration, add these attributes to the minisite configuration " +
                "or to a file included in the header of each page:\n" +
                "\n" +
                "Asciidoc:\n" +
                ":minisite-menu-1: /first.html\n" +
                ":minisite-menu-1-title: First\n" +
                ":minisite-menu-1-icon: fas fa-download\n" +
                ":minisite-menu-2: /second.html\n" +
                ":minisite-menu-2-title: Second\n" +
                ":minisite-menu-2-icon: fas fa-download\n"), warnings);
        asserts.assertContains("first.html", "    <ul>\n" + // the legacy menu marks the entry of the page too
                "<li>\n" +
                "    <a title=\"First\" href=\"/first.html\" aria-current=\"page\">\n" +
                "        <i class=\"fas fa-download\"></i>First\n" +
                "    </a>\n" +
                "</li><li>\n" +
                "    <a title=\"Second\" href=\"/second.html\">\n" +
                "        <i class=\"fas fa-download\"></i>Second\n" +
                "    </a>\n" +
                "</li>\n" +
                "    </ul>\n");
    }

    @Test
    void leftMenuPrefixInConfiguration(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                                       final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        // a prefix alone, without minisite-menu-1, defines no menu
        new MiniSite(builder
                .source(Paths.get("target/test-classes/sites/MiniSiteTest/leftMenuLegacy"))
                .attributes(Map.of("minisite-left-menu-prefix", "/docs"))
                .build())
                .run();
        asserts.assertContains("first.html", "    <a title=\"Second\" href=\"/second.html\">\n");
    }

    @Test
    void leftMenuGaps(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                      final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        new MiniSite(builder.build()).run();
        // minisite-menu-3 comes after a gap, minisite-menu-1-1-title has no minisite-menu-1-1 and minisite-menu-x is not a position;
        // the custom left-menu-item template of the site marks the entry of the page with eq, rendered through listItems
        asserts.assertContains("page.html", "    <ul>\n" +
                "<li class='current'><a href=\"/page.html\">Page</a></li>\n" +
                "    </ul>\n");
        asserts.assertNotContains("page.html", "After a gap");
        asserts.assertNotContains("page.html", "Orphan");
    }

    @Test
    void leftMenuCustomItemTemplate(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                                    final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        // a custom left-menu template reading the entries as a model instead of the rendered listItems,
        // building the links from siteBase and path and marking the entry of the page with active
        new MiniSite(builder.siteBase("/root/").build()).run();
        asserts.assertContains("parent.html", "<nav data-base=\"/root\"><a class='active' href=\"/root/parent.html\">Parent</a><a class=\"sub\" href=\"/root/child.html\">Child</a>\n" + // the engine writes a line feed between two iterations of a loop
                "<a href=\"https://yupiik.io\">Yupiik</a></nav>");
        asserts.assertContains("child.html", "<nav data-base=\"/root\"><a href=\"/root/parent.html\">Parent</a><a class=\"sub active\" href=\"/root/child.html\">Child</a></nav>");
    }

    @Test
    void leftMenuOldItemTemplate(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                                 final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        // the left-menu-item template of the previous releases has no {{{children}}}, the nested entries are not rendered
        final List<String> warnings = warnings(builder);
        new MiniSite(builder.build()).run();
        assertEquals(List.of("The left-menu-item template writes neither {{{children}}} nor the items, the nested menu entries are not rendered"), warnings);
        asserts.assertContains("parent.html", "<li>\n" +
                "    <a title=\"Parent\" href=\"/parent.html\">\n" +
                "        <i class=\"fas fa-download\"></i>Parent\n" +
                "    </a>\n" +
                "</li>");
        asserts.assertNotContains("parent.html", "child.html");
    }

    private List<String> warnings(final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        final AsciidoctorConfiguration delegate = builder.build().getAsciidoctorConfiguration();
        final List<String> warnings = new ArrayList<>();
        builder.asciidoctorConfiguration(new AsciidoctorConfiguration() {
            @Override
            public Path gems() {
                return delegate.gems();
            }

            @Override
            public String customGems() {
                return delegate.customGems();
            }

            @Override
            public List<String> requires() {
                return delegate.requires();
            }

            @Override
            public Consumer<String> info() {
                return delegate.info();
            }

            @Override
            public Consumer<String> debug() {
                return delegate.debug();
            }

            @Override
            public Consumer<String> warn() {
                return warnings::add;
            }

            @Override
            public Consumer<String> error() {
                return delegate.error();
            }
        });
        return warnings;
    }

    @Test
    void notIndexedPages(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                         final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        // the user pattern removes the root blog*.html files while the inherited defaults keep the blog index and pagination out
        new MiniSite(builder
                .source(Paths.get("target/test-classes/sites/MiniSiteTest/blog")) // reuse blog for this test
                .notIndexedPages(List.of("regex:blog\\p{Digit}.html"))
                .build()).run();
        asserts.assertThat(files -> {
            final String searchJson = files.get("search.json");
            assertTrue(searchJson.contains("\"v\":1"), "bad prefix: " + searchJson);
            assertTrue(searchJson.contains("\"u\":\"/index.html\""), "should contain index.html URL");
            assertTrue(searchJson.contains("\"t\":\"Test Site\""), "should contain Test Site title");
            assertTrue(searchJson.contains("\"i\":"), "should contain inverted index");
            // nested blog listing pages are now indexed (default only covers root blog index/pagination)
            assertEquals(List.of(
                            "/blog/author/index.html", "/blog/author/romain-manni-bucau/index.html",
                            "/blog/author/romain-manni-bucau/page-1.html", "/blog/category/index.html",
                            "/blog/category/others/index.html", "/blog/category/others/page-1.html",
                            "/blog/category/simple/index.html", "/blog/category/simple/page-1.html",
                            "/index.html"),
                    indexedUrls(searchJson));
        });
    }

    @Test
    void notIndexedPagesDefaultsOnly(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                                     final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        // no user patterns: the inherited defaults keep the root blog index and pagination out of the search index
        new MiniSite(builder
                .source(Paths.get("target/test-classes/sites/MiniSiteTest/blog")) // reuse blog for this test
                .build()).run();
        asserts.assertThat(files -> {
            final String searchJson = files.get("search.json");
            assertTrue(searchJson.contains("\"u\":\"/blog1.html\""), "root blog post should be indexed: " + searchJson);
            assertFalse(searchJson.contains("\"u\":\"/blog/index.html\""), "blog index should be excluded: " + searchJson);
            assertFalse(searchJson.contains("\"u\":\"/blog/page-1.html\""), "blog pagination should be excluded: " + searchJson);
        });
    }

    @Test
    void notIndexedPagesDefaultOptOut(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                                      final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        // "-default" removes the inherited defaults: the blog index and pagination are now indexed
        new MiniSite(builder
                .source(Paths.get("target/test-classes/sites/MiniSiteTest/blog")) // reuse blog for this test
                .notIndexedPages(List.of("-default"))
                .build()).run();
        asserts.assertThat(files -> {
            final String searchJson = files.get("search.json");
            assertTrue(searchJson.contains("\"u\":\"/blog/index.html\""), "blog index should now be indexed: " + searchJson);
            assertTrue(searchJson.contains("\"u\":\"/blog/page-1.html\""), "blog pagination should now be indexed: " + searchJson);
        });
    }

    @Test
    void notIndexedPagesLocationPatterns(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                                         final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        // a pattern containing '/' (prefix:blog/) targets the target-relative location, excluding all blog/* pages
        new MiniSite(builder
                .source(Paths.get("target/test-classes/sites/MiniSiteTest/blog")) // reuse blog for this test
                .notIndexedPages(List.of("-default", "prefix:blog/"))
                .build()).run();
        asserts.assertThat(files -> {
            final String searchJson = files.get("search.json");
            // blog1.html is at the root with no slash so it stays indexed
            assertTrue(searchJson.contains("\"u\":\"/blog1.html\""), "root blog post should remain indexed: " + searchJson);
            assertFalse(searchJson.contains("\"u\":\"/blog/\""), "no blog/* location should be indexed: " + searchJson);
        });
    }

    private static List<String> indexedUrls(final String searchJson) {
        return Pattern.compile("\"u\":\"([^\"]*)\"")
                .matcher(searchJson)
                .results()
                .map(m -> m.group(1))
                .collect(toList());
    }

    void renderingThreadsModes(final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) throws Exception {
        // same site rendered with -1 (virtual/common), 0 (sequential) and 2 (fixed) must produce identical output
        final Path source = Paths.get("target/test-classes/sites/MiniSiteTest/leftMenuActivePage");
        final List<Integer> modes = List.of(-1, 0, 2);
        final List<String> parities = new ArrayList<>();
        for (final int mode : modes) {
            final Path target = Paths.get("target/test-minisite-work/MiniSiteTest/renderingThreadsModes").resolve(String.valueOf(mode));
            if (Files.exists(target)) {
                try (final Stream<Path> walk = Files.walk(target)) {
                    walk.forEach(p -> {
                        try {
                            Files.deleteIfExists(p);
                        } catch (final IOException e) {
                            throw new IllegalStateException(e);
                        }
                    });
                }
            }
            new MiniSite(builder
                    .source(source)
                    .target(target)
                    .renderingThreads(mode)
                    .build())
                    .run();
            parities.add(renderTree(target));
        }
        for (int i = 0; i < parities.size(); i++) {
            for (int j = i + 1; j < parities.size(); j++) {
                if (!parities.get(i).equals(parities.get(j))) {
                    throw new AssertionError("renderingThreads mode " + modes.get(i) + " != " + modes.get(j));
                }
            }
        }
    }

    /** Returns a stable textual representation of the rendered tree for comparison. */
    private static String renderTree(final Path base) throws IOException {
        final StringBuilder out = new StringBuilder();
        try (final Stream<Path> walk = Files.walk(base)) {
            walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(".html") || p.getFileName().toString().endsWith(".json"))
                    .sorted()
                    .forEach(p -> {
                        try {
                            out.append(base.relativize(p).toString().replace(File.separatorChar, '/')).append('=')
                                    .append(Files.readString(p)).append('\n');
                        } catch (final IOException e) {
                            throw new IllegalStateException(e);
                        }
                    });
        }
        // normalize sitemap/timestamps that legitimately differ between runs to keep the comparison stable
        return out.toString()
                .replaceAll("(?is)(<lastmod>)[^<]*(</lastmod>)", "$1$2");
    }

    private static int countOccurrences(final String text, final String pattern) {
        int count = 0, idx = 0;
        while ((idx = text.indexOf(pattern, idx)) >= 0) {
            count++;
            idx += pattern.length();
        }
        return count;
    }


    @Test
    void defaultLeftMenuActivePage(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                                   final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        new MiniSite(builder
                .source(Paths.get("target/test-classes/sites/MiniSiteTest/defaultLeftMenu"))
                .build())
                .run();
        asserts.assertThat(files -> {
            for (final var page : List.of("a", "b", "c")) {
                final var html = files.get(page + ".html");
                assertNotNull(html);
                final var links = Jsoup.parse(html).select(".page-navigation-left > ul > li > a");
                assertEquals(2, links.size(), html);
                for (final var link : links) {
                    if (link.attr("href").equals("/" + page + ".html")) {
                        assertEquals("page", link.attr("aria-current"), html);
                    } else {
                        assertFalse(link.hasAttr("aria-current"), html);
                    }
                }
                assertEquals(page.equals("c") ? 0 : 1, links.stream().filter(it -> it.hasAttr("aria-current")).count(), html);
            }
        });
    }

    @Test
    void leftMenuActivePage(final MiniSiteConfigurationBuilderProvider.Asserts asserts,
                            final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder) {
        new MiniSite(builder
                .source(Paths.get("target/test-classes/sites/MiniSiteTest/leftMenuActivePage"))
                .build())
                .run();
        asserts.assertThat(files -> {
            // each page carries its own per-page left menu; the current page is marked active with a single write pass
            final String pageA = files.get("a.html");
            final String pageB = files.get("b.html");
            assertNotNull(pageA, "a.html should be rendered");
            assertNotNull(pageB, "b.html should be rendered");
            // no second pass leftover placeholder
            assertFalse(pageA.contains("<minisite-menu-placeholder/>"), pageA);
            assertFalse(pageB.contains("<minisite-menu-placeholder/>"), pageB);
            // a.html marks A active, B not; b.html marks B active, A not
            assertTrue(hasItem(pageA, "a.html", "active"), pageA);
            assertFalse(hasItem(pageA, "b.html", "active"), pageA);
            assertFalse(hasItem(pageB, "a.html", "active"), pageB);
            assertTrue(hasItem(pageB, "b.html", "active"), pageB);
        });
    }

    /** true when exactly the item whose href ends with {@code page} carries the {@code active} class. */
    private static boolean hasItem(final String html, final String page, final String clazz) {
        final String marker = "href=\"/" + page + "\"";
        final int href = html.indexOf(marker);
        if (href < 0) {
            return false;
        }
        final int open = html.lastIndexOf("<li", href);
        final int close = html.indexOf('>', open);
        final String liTag = open >= 0 && close > open ? html.substring(open, close) : "";
        return clazz == null || clazz.isEmpty() ? !liTag.contains("active") : liTag.contains(clazz);
    }

    @Test
    void blog(final MiniSiteConfigurationBuilderProvider.Asserts asserts) {
        asserts.assertThat(files -> assertEquals(
                List.of(
                        "404.html", "blog/author/index.html",
                        "blog/author/romain-manni-bucau/index.html", "blog/author/romain-manni-bucau/page-1.html",
                        "blog/category/index.html",
                        "blog/category/others/index.html", "blog/category/others/page-1.html",
                        "blog/category/simple/index.html", "blog/category/simple/page-1.html",
                        "blog/index.html", "blog/page-1.html", "blog/page-2.html",
                        "blog1.html", "blog2.html", "blog3.html",
                        "css/syntax-highlighting.css", "css/theme.css", "images/logo.svg", "index.html", "js/minisite.js", "search.json", "sitemap.xml"),
                files.keySet().stream().sorted().collect(toList())));
        asserts.assertContains("blog/page-1.html", "" +
                "<div class=\"card shadow-sm\">\n" +
                "  <div class=\"card-body\">\n" +
                "      <h5 class=\"card-title mb-3\">\n" +
                "          <span class=\"theme-icon-holder card-icon-holder mr-2 category-others\">\n" +
                "              <i class=\"fas fa-download\"></i>\n" +
                "          </span>\n" +
                "          <span class=\"card-title-text\">My First Post</span>\n" +
                "          <span class=\"card-subtitle-text\">, 2021-02-15</span>\n" +
                "      </h5>\n" +
                "      <div class=\"card-text\">\n" +
                "<div class=\"paragraph\">\n" +
                "<p>First post.</p>\n" +
                "</div>\n" +
                "          </div>\n" +
                "      <a class=\"card-link-mask\" href=\"/blog1.html\"></a>\n" +
                "  </div>\n" +
                "</div>\n" +
                "<div class=\"card shadow-sm\">\n" +
                "  <div class=\"card-body\">\n" +
                "      <h5 class=\"card-title mb-3\">\n" +
                "          <span class=\"theme-icon-holder card-icon-holder mr-2 category-default\">\n" +
                "              <i class=\"fas fa-download\"></i>\n" +
                "          </span>\n" +
                "          <span class=\"card-title-text\">My Second Post</span>\n" +
                "          <span class=\"card-subtitle-text\">, 2021-02-16</span>\n" +
                "      </h5>\n" +
                "      <div class=\"card-text\">\n" +
                "          </div>\n" +
                "      <a class=\"card-link-mask\" href=\"/blog3.html\"></a>\n" +
                "  </div>\n" +
                "</div>\n" +
                "<div class=\"ulist blog-links blog-links-page\">\n" +
                "<ul>\n" +
                "<li>\n" +
                "<p><a href=\"/blog/index.html\" class=\"blog-link-all\">All posts</a></p>\n" +
                "</li>\n" +
                "<li>\n" +
                "<p><a href=\"/blog/page-2.html\" class=\"blog-link-next\">Next</a></p>\n" +
                "</li>\n" +
                "</ul>\n" +
                "</div>");
        asserts.assertContains("blog/page-2.html", "" +
                "                <div class=\"card shadow-sm\">\n" +
                "  <div class=\"card-body\">\n" +
                "      <h5 class=\"card-title mb-3\">\n" +
                "          <span class=\"theme-icon-holder card-icon-holder mr-2 category-others\">\n" +
                "              <i class=\"fas fa-download\"></i>\n" +
                "          </span>\n" +
                "          <span class=\"card-title-text\">My Third Post</span>\n" +
                "          <span class=\"card-subtitle-text\">by Romain Manni-Bucau, 2021-02-16</span>\n" +
                "      </h5>\n" +
                "      <div class=\"card-text\">\n" +
                "<div class=\"paragraph\">\n" +
                "<p>Second post.</p>\n" +
                "</div>\n" +
                "          </div>\n" +
                "      <a class=\"card-link-mask\" href=\"/blog2.html\"></a>\n" +
                "  </div>\n" +
                "</div>\n" +
                "<div class=\"ulist blog-links blog-links-page\">\n" +
                "<ul>\n" +
                "<li>\n" +
                "<p><a href=\"/blog/page-1.html\" class=\"blog-link-previous\">Previous</a></p>\n" +
                "</li>\n" +
                "<li>\n" +
                "<p><a href=\"/blog/index.html\" class=\"blog-link-all\">All posts</a></p>\n" +
                "</li>\n" +
                "</ul>\n" +
                "</div>");
        // todo: assert home, authors, category etc page contents
    }

    @Test
    void llmsTxt(final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder, final MiniSiteConfigurationBuilderProvider.Asserts asserts) {
        new MiniSite(builder.createLlmsTxt(true).siteBase("https://foo.test.yupiik.com").build()).run();
        asserts.assertThat(files -> assertEquals(
                List.of(
                        "404.html", "blog/category/index.html", "blog/category/others/index.html", "blog/category/others/page-1.html",
                        "blog/index.html", "blog/page-1.html", "blog/post.html", "css/syntax-highlighting.css", "css/theme.css", "images/logo.svg", "index.html",
                        "js/minisite.js", "llms.txt", "page.html", "search.json", "sitemap.xml"),
                files.keySet().stream().sorted().collect(toList())));
        asserts.assertContains("llms.txt", "" +
                "# Description: The test rendering.\n" +
                "# Canonical: https://foo.test.yupiik.com\n" +
                "\n" +
                "/blog/post.html\n" +
                "/page.html");
    }

    @Test
    void rss(final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder, final MiniSiteConfigurationBuilderProvider.Asserts asserts) {
        new MiniSite(builder.rssFeedFile("rss.xml").siteBase("https://foo.test.yupiik.com").build()).run();
        asserts.assertThat(files -> assertEquals(
                "" +
                        "<?xml version=\"1.0\" encoding=\"UTF-8\" ?>\n" +
                        "<rss version=\"2.0\" xmlns:atom=\"http://www.w3.org/2005/Atom\">\n" +
                        "  <channel>\n" +
                        "   <atom:link href=\"https://foo.test.yupiik.com/rss.xml\" rel=\"self\" type=\"application/rss+xml\" />\n" +
                        "   <title>Test Site</title>\n" +
                        "   <description>Index sub title</description>\n" +
                        "   <link>https://foo.test.yupiik.com/rss.xml</link>\n" +
                        "   <lastBuildDate>Tue, 16 Feb 2021 16:00:00 GMT</lastBuildDate>\n" +
                        "   <pubDate>Tue, 16 Feb 2021 16:00:00 GMT</pubDate>\n" +
                        "   <ttl>1800</ttl>\n" +
                        "   <item>\n" +
                        "    <title>My Third Post</title>\n" +
                        "    <description>Second post.</description>\n" +
                        "    <link>https://foo.test.yupiik.com/blog2.html</link>\n" +
                        "    <guid isPermaLink=\"false\">/blog2.html</guid>\n" +
                        "    <pubDate>Tue, 16 Feb 2021 16:00:00 GMT</pubDate>\n" +
                        "   </item>\n" +
                        "   <item>\n" +
                        "    <title>My First Post</title>\n" +
                        "    <description>First post.</description>\n" +
                        "    <link>https://foo.test.yupiik.com/blog1.html</link>\n" +
                        "    <guid isPermaLink=\"false\">/blog1.html</guid>\n" +
                        "    <pubDate>Mon, 15 Feb 2021 00:00:00 GMT</pubDate>\n" +
                        "   </item>\n" +
                        "  </channel>\n" +
                        "</rss>\n" +
                        "",
                files.get("rss.xml")));
    }

    @Test
    void blogReadingTime(final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder, final MiniSiteConfigurationBuilderProvider.Asserts asserts) {
        new MiniSite(builder
                .injectBlogMeta(true)
                .build())
                .run();
        asserts.assertContains("blog1.html", "" +
                "<div class=\"paragraph metadata\">\n" +
                "<p><span class=\"metadata-authors\"><a href=\"/blog/author/some-body/page-1.html\">Some Body</a></span>, <span class=\"metadata-published\">2021-02-15</span>, <span class=\"metadata-readingtime\">4 sec read</span></p>\n" +
                "</div>\n");
    }

    @Test
    void blogPublicationDate(final MiniSiteConfiguration.MiniSiteConfigurationBuilder builder, final MiniSiteConfigurationBuilderProvider.Asserts asserts) {
        new MiniSite(builder
                .blogPublicationDate("2021-02-14")
                .build())
                .run();
        asserts.assertThat(m -> assertEquals(0, m.keySet().stream().filter(it -> it.startsWith("blog")).count(), m.keySet()::toString));
    }
}

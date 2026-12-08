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
package io.yupiik.asciidoc.renderer.markdown;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.ConditionalBlock;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.renderer.UnknownMacro;
import io.yupiik.asciidoc.renderer.VisitorSibling;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GithubFlavoredMarkdownRendererTest {
    @Test
    void titleAndSections() {
        assertEquals("""
                        # Page Title

                        Intro paragraph.

                        ## First section

                        Body text.

                        ### Nested

                        More text.
                        """,
                md("""
                        = Page Title

                        Intro paragraph.

                        == First section

                        Body text.

                        === Nested

                        More text.
                        """));
    }

    @Test
    void noHeaderAttributeSkipsTheTitle() {
        assertEquals("Just a paragraph.\n", md("""
                = Title

                Just a paragraph.
                """, Map.of("noheader", "true")));
    }

    @Test
    void styledSpanAroundElements() { // the markup holds the links, cross references and code of the run
        assertEquals("""
                The use of **the [OpenTelemetry Agent](https://opentelemetry.io/docs/instrumentation/java/automatic/) is not needed nor recommended**.

                *For more information, please refer to [the Quarkus CLI guide](cli-tooling.md).*

                *This property is deprecated since `3.29` (see <https://github.com/quarkusio/quarkus/issues/41016>).*

                <mark>See [\\[sec\\]](#sec) first.</mark>

                **Do not *ever* commit secrets.**
                """, md("""
                The use of *the https://opentelemetry.io/docs/instrumentation/java/automatic/[OpenTelemetry Agent] is not needed nor recommended*.

                _For more information, please refer to xref:cli-tooling.adoc[the Quarkus CLI guide]._

                _This property is deprecated since `3.29` (see https://github.com/quarkusio/quarkus/issues/41016)._

                [.red]#See <<sec>> first.#

                *Do not _ever_ commit secrets.*
                """));
    }

    @Test
    void styledSpanNextToAWord() { // commonmark reads no marker between a word and a punctuation mark, so the span gets HTML tags
        assertEquals("<strong>see [y](https://a.io)</strong>now and word<strong>`b` c</strong>\n",
                md("**see link:https://a.io[y]**now and word**`b` c**"));
    }

    @Test
    void styledSpanWithRoles() { // markdown has no role, so a role span stays a mark inside the run's markers
        assertEquals("Mind **<mark>this</mark>** too, and **<mark>that</mark>**.\n", md("Mind *[.red]#this#* too, and [.blue]*[.red]#that#*."));
    }

    @Test
    void styledSpanInAStyledCell() { // a span of the style of the cell gets one pair of markers, a span of another style gets both
        assertEquals("""
                        | **Name** | *Note* |
                        | --- | --- |
                        | **see [y](https://a.io) now** **and** **x** | *see [y](https://a.io) now* *and* ***x*** |
                        """,
                md("""
                        [cols="1s,1e"]
                        |===
                        |Name |Note

                        |*see link:https://a.io[y] now* and *x* |_see link:https://a.io[y] now_ and *x*
                        |===
                        """));
    }

    @Test
    void styledSpanNextToAMarker() { // physical spans retain formatting; styles introduced after QUOTES stay literal
        final var document = new Parser().parse("**see `x`**_more_ and word{s}", new Parser.ParserContext(null)); // s is not known when parsing
        final var renderer = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration()
                .setAttributes(Map.of("s", "**`b` c**")));
        renderer.visit(document);
        assertEquals("<strong>see `x`</strong>*more* and word\\*\\*\\`b\\` c\\*\\*\n", renderer.result());
        assertEquals("<strong>see `x`</strong>**more `y`**\n", md("**see `x`***more `y`*")); // a span after the span
    }

    @Test
    void styledSpanInAnItemACalloutAndAfterALineBreak() { // the span keeps its markers where the renderer opens a paragraph
        assertEquals("""
                - **see [y](https://a.io) now**
                  - nested item

                ```java
                int a; // <1>
                ```

                1. **[y](https://a.io)**

                first\\
                **see `x` now**
                """, md("""
                * *see link:https://a.io[y] now*
                ** nested item

                [source,java]
                ----
                int a; // <1>
                ----
                <1> *link:https://a.io[y]*

                first +
                *see `x` now*
                """));
    }

    @Test
    void inlineStyles() {
        assertEquals("Some **bold** and *italic* and `mono` text.\n", md("Some *bold* and _italic_ and `mono` text."));
    }

    @Test
    void links() {
        assertEquals("See [the site](https://yupiik.io) or <https://example.org> for more.\n",
                md("See https://yupiik.io[the site] or https://example.org for more."));
    }

    @Test
    void crossReferences() {
        final var md = md("""
                = Doc

                [#pages]
                == Pages

                See xref:advanced.adoc#editor[the editor], xref:advanced.adoc[], <<pages,the pages section>> and <<pages>>.
                """);
        assertContains("[the editor](advanced.md#editor)", md);
        assertContains("[advanced.md](advanced.md)", md);
        assertContains("[the pages section](#pages)", md);
        assertContains("[Pages](#pages)", md);
    }

    @Test
    void shorthandCrossReferencesToADocument() { // as asciidoctor reads <<target>>: a # ends a document name, a target without # is an id
        assertEquals("See [unused beans](cdi-reference.md#remove_unused_beans), [property-expressions](config-reference.md#property-expressions) " +
                        "and [\\[guide.adoc\\]](#guide.adoc).\n",
                md("See <<cdi-reference.adoc#remove_unused_beans,unused beans>>, <<config-reference#property-expressions>> and <<guide.adoc>>."));
        assertEquals("See [unused beans](../cdi-reference/index.md#remove_unused_beans).\n",
                md("See <<cdi-reference.adoc#remove_unused_beans,unused beans>>.", Map.of("relfileprefix", "../", "relfilesuffix", "/index.md")));
    }

    @Test
    void crossReferencesUseRelFileAttributes() {
        final var md = md("See xref:advanced.adoc#editor[the editor].",
                Map.of("relfileprefix", "../", "relfilesuffix", "/index.md"));
        assertContains("[the editor](../advanced/index.md#editor)", md);
    }

    @Test
    void crossReferencesToAsciiDocExtensions() { // .adoc and .asciidoc by default, another extension names a file
        assertEquals("See [B](b.md), [C](c.ad#x) and [D](d.asc).\n", md("See xref:b.asciidoc[B], xref:c.ad#x[C] and xref:d.asc[D]."));
    }

    @Test
    void crossReferencesToConfiguredAsciiDocExtensions() {
        assertEquals("# Doc\n\nSee [B](b.asciidoc), [C](c.md#x) and [D](d.md).\n", md("""
                = Doc
                :asciidoc-extensions: adoc, .ad,asc

                See xref:b.asciidoc[B], xref:c.ad#x[C] and xref:d.asc[D].
                """));
        assertEquals("See [B](b.md) and [C](c.ad#x).\n",
                md("See xref:b.adoc[B] and xref:c.ad#x[C].", Map.of("asciidoc-extensions", "adoc")));
    }

    @Test
    void crossReferencesWithoutExtensionOrToAnotherFile() { // as asciidoctor reads the xref macro
        assertEquals("See [Dev mode](../cli-tooling/index.md#development-mode), [the guide](../guide.html), " +
                        "[the section](#dir/page) and [Two](../a/index.md#s1#s2).\n",
                md("See xref:cli-tooling#development-mode[Dev mode], xref:guide.html[the guide], xref:dir/page[the section] " +
                        "and xref:a.adoc#s1#s2[Two].", Map.of("relfileprefix", "../", "relfilesuffix", "/index.md")));
    }

    @Test
    void imagesUseImagesDir() {
        final var md = md("""
                = Doc
                :imagesdir: {site-path}images/docs

                image::layouts.webp[Layouts]

                Inline image:icon.svg[] here.
                """, Map.of("site-path", "/"));
        assertContains("![Layouts](/images/docs/layouts.webp)", md);
        assertContains("![icon](/images/docs/icon.svg)", md);
    }

    @Test
    void sourceBlockWithCallouts() {
        assertEquals("""
                        **A title**

                        ```yaml
                        site:
                          title: Yupiik <1>
                          url: https://yupiik.io <2>
                        ```

                        1. The site title.
                        2. The site URL.
                        """,
                md("""
                        .A title
                        [source,yaml]
                        ----
                        site:
                          title: Yupiik <1>
                          url: https://yupiik.io <2>
                        ----
                        <1> The site title.
                        <2> The site URL.
                        """));
    }

    @Test
    void severalCalloutsOnTheSameLine() {
        assertEquals("""
                        ```properties
                        quarkus.arc.exclude-types=org.acme.Foo,org.acme.*,Bar <1><2><3>
                        ```

                        1. a class,
                        2. a package,
                        3. a pattern.
                        """,
                md("""
                        [source,properties]
                        ----
                        quarkus.arc.exclude-types=org.acme.Foo,org.acme.*,Bar <1><2><3>
                        ----
                        <1> a class,
                        <2> a package,
                        <3> a pattern.
                        """));
    }

    @Test
    void bareSourceBlockHasNoLanguage() {
        assertEquals("```\nplain text\n```\n", md("""
                [source]
                ----
                plain text
                ----
                """));
    }

    @Test
    void listingDelimitedByFiveDashes() { // as asciidoctor, a ---- line is content of a ----- listing, not a thematic break
        assertEquals("```asciidoc\n== Inner title\n----\nnested\n----\n```\n\nafter\n", md("""
                [source,asciidoc]
                -----
                == Inner title
                ----
                nested
                ----
                -----

                after
                """));
    }

    @Test
    void lists() {
        final var md = md("""
                * first
                * second
                ** nested

                . one
                . two

                * [x] done
                * [ ] todo
                """);
        assertContains("- first\n- second\n  - nested\n", md);
        assertContains("1. one\n2. two\n", md);
        assertContains("- [x] done\n- [ ] todo\n", md);
    }

    @Test
    void descriptionList() {
        assertEquals("**CPU**\\\nThe brain.\n\n**RAM**\\\nThe memory.\n", md("""
                CPU:: The brain.
                RAM:: The memory.
                """));
    }

    @Test
    void descriptionListTitle() {
        assertEquals("**Terms**\n\n**CPU**\\\nThe brain.\n", md("""
                .Terms
                CPU:: The brain.
                """));
    }

    @Test
    void descriptionListIgnoresATitleAttribute() { // the parser copies the document attributes into the list options
        assertEquals("# Doc\n\n**CPU**\\\nThe brain.\n", md("""
                = Doc
                :title: Override

                CPU:: The brain.
                """));
    }

    @Test
    void admonitions() {
        final var md = md("""
                NOTE: Mind the gap.

                [TIP]
                ====
                Use the plugin.
                ====

                [WARNING]
                --
                Open block style.
                --
                """);
        assertContains("> [!NOTE]\n> Mind the gap.\n", md);
        assertContains("> [!TIP]\n> Use the plugin.\n", md);
        assertContains("> [!WARNING]\n> Open block style.\n", md);
    }

    @Test
    void inlineAdmonitionTitle() { // the title above NOTE: is the title of the alert, not of a paragraph around it
        assertContains("> [!NOTE]\n> **Mind the gap**\n>\n> Mind the gap.\n", md("""
                .Mind the gap
                NOTE: Mind the gap.
                """));
    }

    @Test
    void paragraphTitle() { // on a paragraph of one text, of several elements, with an id, and inside other blocks
        assertEquals("""
                        # Doc

                        ## Deploy

                        **Compression pipeline**

                        The response is compressed.

                        **Kubernetes**

                        The extension writes the manifests in `target/kubernetes`.

                        **Setting up**

                        <a id="steps"></a>Start the server.

                        <a id="check"></a>
                        **Checking**

                        Open `/q/health` in a browser.

                        **Name mismatch**

                        The names differ.

                        They must match.

                        **Custom name**

                        The datasource has a custom name.

                        > [!NOTE]
                        > **Port 80**
                        >
                        > The port must be *open*.
                        >
                        > Check the firewall.

                        > **A quote**
                        >
                        > Quoted text.
                        """,
                md("""
                        = Doc

                        == Deploy

                        .Compression pipeline
                        The response is compressed.

                        .Kubernetes
                        The extension writes the manifests in `target/kubernetes`.

                        [#steps]
                        .Setting up
                        Start the server.

                        [#check]
                        .Checking
                        Open `/q/health` in a browser.

                        --
                        .Name mismatch
                        The names differ.

                        They must match.
                        --

                        ====
                        .Custom name
                        The datasource has a custom name.
                        ====

                        [NOTE]
                        ====
                        .Port 80
                        The port must be _open_.

                        Check the firewall.
                        ====

                        ____
                        .A quote
                        Quoted text.
                        ____
                        """));
    }

    @Test
    void paragraphWithoutATitle() { // the title attribute of a link is not the title of the paragraph it starts
        assertEquals("""
                        A paragraph.

                        [Example](https://example.com) starts the paragraph.

                        A **bold** paragraph.
                        """,
                md("""
                        A paragraph.

                        https://example.com[Example,title=Hover] starts the paragraph.

                        A *bold* paragraph.
                        """));
    }

    @Test
    void paragraphTitleInACell() {
        assertEquals("""
                        | Name | Notes |
                        | --- | --- |
                        | a | **Cell title**<br><br>Cell text. |
                        | b | Cell text. |
                        """,
                md("""
                        [cols="1,1a"]
                        |===
                        | Name | Notes

                        | a
                        |
                        .Cell title
                        Cell text.

                        | b
                        |
                        Cell text.
                        |===
                        """));
    }

    @Test
    void visitTextWritesItsTitle() { // a text visited alone is a paragraph
        final var titled = new GithubFlavoredMarkdownRenderer();
        titled.visitText(new Text(List.of(), "A paragraph.", Map.of("title", "Para title")));
        assertEquals("**Para title**\n\nA paragraph.\n", titled.result());

        final var untitled = new GithubFlavoredMarkdownRenderer();
        untitled.visitText(new Text(List.of(), "A paragraph.", Map.of()));
        assertEquals("A paragraph.\n", untitled.result());
    }

    @Test
    void table() {
        assertEquals("""
                        **Options**

                        | Name | Value |
                        | --- | --- |
                        | a | 1 \\| one |
                        | b | 2 |
                        """,
                md("""
                        .Options
                        [cols="1,1",options="header"]
                        |===
                        |Name |Value

                        |a
                        |1 \\| one

                        |b
                        |2
                        |===
                        """));
    }

    @Test
    void tableRowInAConditional() { // the row shows only when the condition holds, and no directive text reaches a cell (#190)
        final var table = """
                [cols="1,1",options="header"]
                |===
                |Database |Driver

                |postgresql
                |PgDriver

                ifndef::no-db2[]
                |db2
                |DB2Driver
                endif::no-db2[]
                |===
                """;
        assertEquals("""
                        | Database | Driver |
                        | --- | --- |
                        | postgresql | PgDriver |
                        """,
                md(":no-db2:\n\n" + table));
        assertEquals("""
                        | Database | Driver |
                        | --- | --- |
                        | postgresql | PgDriver |
                        | db2 | DB2Driver |
                        """,
                md(table));
    }

    @Test
    void tableCellParagraphOfOneElementAmongBlocks() { // each paragraph of an a| cell is a paragraph, even with one element
        assertEquals("""
                        |  |
                        | --- |
                        | text<br><br>`code`<br><br>- item |
                        """,
                md("""
                        [cols="1",options="noheader"]
                        |===
                        a|text

                        `code`

                        * item
                        |===
                        """));
    }

    @Test
    void quoteAndCollapsible() {
        final var md = md("""
                [quote, Someone, Somewhere]
                ____
                Words of wisdom.
                ____

                .Show me
                [%collapsible]
                ====
                Hidden text.
                ====
                """);
        assertContains("> Words of wisdom.\n>\n> — Someone, Somewhere\n", md);
        assertContains("<details>\n<summary>Show me</summary>\n\nHidden text.\n\n</details>\n", md);
    }

    @Test
    void attributesResolveOrStayLiteral() {
        assertEquals("# Doc\n\nYupiik lives at <https://yupiik.io>; {missing} stays and so does {page.title}.\n", md("""
                = Doc
                :product: Yupiik

                {product} lives at {site-url}; {missing} stays and so does {page.title}.
                """, Map.of("site-url", "https://yupiik.io")));
    }

    @Test
    void conditionals() {
        final var md = md("""
                ifdef::absent[]
                hidden text
                endif::[]
                ifndef::absent[]
                shown text
                endif::[]
                ifdef::present[]
                present text
                endif::[]
                """, Map.of("present", ""));
        assertContains("shown text", md);
        assertContains("present text", md);
        assertFalse(md.contains("hidden text"), md);
    }

    @Test
    void conditionalBlockInAParagraph() { // asciidoctor removes the directive lines before parsing, the conditional lines stay in their paragraph
        final var document = """
                == Key features

                The Quarkus Security framework provides built-in mechanisms.
                ifndef::no-webauthn-authentication[]
                You can also use other xref:security-authentication-mechanisms.adoc#other-supported-authentication-mechanisms[authentication mechanisms], such as OpenID Connect (OIDC) and WebAuthn.
                endif::no-webauthn-authentication[]
                ifdef::no-webauthn-authentication[]
                You can also use other xref:security-authentication-mechanisms.adoc#other-supported-authentication-mechanisms[authentication mechanisms], such as OpenID Connect (OIDC).
                endif::no-webauthn-authentication[]
                Authentication mechanisms depend on xref:security-identity-providers.adoc[identity providers].

                First line +
                ifdef::foo[]
                conditional line
                endif::[]
                last line.
                """;
        assertEquals("""
                        ## Key features

                        The Quarkus Security framework provides built-in mechanisms.
                        You can also use other [authentication mechanisms](security-authentication-mechanisms.md#other-supported-authentication-mechanisms), such as OpenID Connect (OIDC) and WebAuthn.
                        Authentication mechanisms depend on [identity providers](security-identity-providers.md).

                        First line\\
                        last line.
                        """,
                md(document));
        assertEquals("""
                        ## Key features

                        The Quarkus Security framework provides built-in mechanisms.
                        You can also use other [authentication mechanisms](security-authentication-mechanisms.md#other-supported-authentication-mechanisms), such as OpenID Connect (OIDC).
                        Authentication mechanisms depend on [identity providers](security-identity-providers.md).

                        First line\\
                        conditional line
                        last line.
                        """,
                md(document, Map.of("no-webauthn-authentication", "", "foo", "")));
    }

    @Test
    void conditionalBlockInAListItem() {
        final var document = """
                * To introspect the tokens remotely, you can use `quarkus-oidc`
                ifndef::no-quarkus-elytron-security-oauth2[]
                or `quarkus-elytron-security-oauth2`
                endif::no-quarkus-elytron-security-oauth2[]
                for verifying the opaque tokens.
                * item
                ifdef::foo[]
                conditional line
                endif::[]
                +
                second paragraph
                * two
                ifdef::foo[]
                +
                ----
                code
                ----
                endif::[]
                """;
        assertEquals("""
                        - To introspect the tokens remotely, you can use `quarkus-oidc`
                        or `quarkus-elytron-security-oauth2`
                        for verifying the opaque tokens.
                        - item

                          second paragraph

                        - two
                        """,
                md(document));
        assertEquals("""
                        - To introspect the tokens remotely, you can use `quarkus-oidc`
                        for verifying the opaque tokens.
                        - item
                        conditional line

                          second paragraph

                        - two

                          ```
                          code
                          ```
                        """,
                md(document, Map.of("no-quarkus-elytron-security-oauth2", "", "foo", "")));
    }

    @Test
    void conditionalBlockInATableCellAndAnAdmonition() {
        final var document = """
                [cols="1,1"]
                |===
                |Bearer access token |xref:security-oidc-bearer-token-authentication.adoc[OIDC Bearer token authentication], xref:security-jwt.adoc[JWT]
                ifndef::no-quarkus-elytron-security-oauth2[]
                , xref:security-oauth2.adoc[OAuth2]
                endif::no-quarkus-elytron-security-oauth2[]

                a|`quarkus.jlink.enabled`

                [.description]
                --
                Whether `jlink` image generation is enabled.

                ifdef::add-copy-button-to-env-var[]
                Environment variable: env_var_with_copy_button:+++QUARKUS_JLINK_ENABLED+++[]
                endif::add-copy-button-to-env-var[]
                ifndef::add-copy-button-to-env-var[]
                Environment variable: `+QUARKUS_JLINK_ENABLED+`
                endif::add-copy-button-to-env-var[]
                --
                |boolean
                |===

                [NOTE]
                ====
                First line
                ifndef::no-quarkus-elytron-security-oauth2[]
                conditional line
                endif::no-quarkus-elytron-security-oauth2[]
                last line.

                Second paragraph.
                ====
                """;
        assertEquals("""
                        | Bearer access token | [OIDC Bearer token authentication](security-oidc-bearer-token-authentication.md), [JWT](security-jwt.md)<br>, [OAuth2](security-oauth2.md) |
                        | --- | --- |
                        | `quarkus.jlink.enabled`<br><br>Whether `jlink` image generation is enabled.<br><br>Environment variable: `QUARKUS_JLINK_ENABLED` | boolean |

                        > [!NOTE]
                        > First line
                        > conditional line
                        > last line.
                        >
                        > Second paragraph.
                        """,
                md(document));
        assertEquals("""
                        | Bearer access token | [OIDC Bearer token authentication](security-oidc-bearer-token-authentication.md), [JWT](security-jwt.md) |
                        | --- | --- |
                        | `quarkus.jlink.enabled`<br><br>Whether `jlink` image generation is enabled.<br><br>Environment variable: `QUARKUS_JLINK_ENABLED` | boolean |

                        > [!NOTE]
                        > First line
                        > last line.
                        >
                        > Second paragraph.
                        """,
                md(document, Map.of("no-quarkus-elytron-security-oauth2", "")));
    }

    @Test
    void conditionalParagraphStaysAParagraph() { // blank lines around the directives keep the paragraphs apart, as asciidoctor
        final var document = """
                ifdef::foo[]
                Para one.

                Para two.
                endif::[]

                [cols="1"]
                |===
                a|Cell para one.

                ifdef::foo[]
                Cell para two.
                endif::[]

                Cell para three.
                |===

                [NOTE]
                ====
                First para.

                ifdef::foo[]
                Second para.

                Third para.
                endif::[]
                ====

                First line +
                *bold* line
                ifdef::foo[]
                cond
                endif::[]

                Next paragraph.
                """;
        assertEquals("""
                        Para one.

                        Para two.

                        | Cell para one.<br><br>Cell para two.<br><br>Cell para three. |
                        | --- |

                        > [!NOTE]
                        > First para.
                        >
                        > Second para.
                        >
                        > Third para.

                        First line\\
                        **bold** line
                        cond

                        Next paragraph.
                        """,
                md(document, Map.of("foo", "")));
        assertEquals("""
                        | Cell para one.<br><br>Cell para three. |
                        | --- |

                        > [!NOTE]
                        > First para.

                        First line\\
                        **bold** line

                        Next paragraph.
                        """,
                md(document));
    }

    @Test
    void lineEndNextToAnInlineElement() { // a line that starts or ends with code, bold text or a link keeps its line end
        final var document = """
                The connector converts incoming messages into `Message<T>` instances.
                `T` depends on the content type.
                This enables exact assertions with `isEqualTo()`
                instead of fuzzy matching, and *bold*
                text, see link:https://example.com[the site]
                and xref:other.adoc[other]
                pages.

                * item
                ifdef::foo[]
                line a
                `code`
                endif::[]
                after.

                first line
                ifdef::foo[]
                conditional line
                else::[]
                `other` line
                endif::[]
                last line
                """;
        final var lines = "The connector converts incoming messages into `Message<T>` instances.\n`T` depends on the content type." +
                "\nThis enables exact assertions with `isEqualTo()`\ninstead of fuzzy matching, and **bold**\ntext," +
                " see [the site](https://example.com)\nand [other](other.md)\npages.\n\n";
        assertEquals(lines + """
                        - item
                        line a
                        `code`
                        after.

                        first line
                        conditional line
                        last line
                        """,
                md(document, Map.of("foo", "")));
        assertEquals(lines + """
                        - item
                        after.

                        first line
                        `other` line
                        last line
                        """,
                md(document));
    }

    @Test
    void lineEndNextToAConditionalHoldingABlockOrALineBreak() { // the line end does not depend on what the branches hold
        final var document = """
                first line
                ifdef::foo[]
                image::x.png[]
                endif::[]
                last line.

                first line
                ifdef::foo[]
                cond line
                else::[]
                ----
                code block
                ----
                endif::[]
                last line.

                first line
                ifdef::foo[]
                cond line
                endif::[]
                ifdef::bar[]
                image::x.png[]
                endif::[]
                last line.

                first `code`
                ifdef::foo[]
                cond
                elsif::bar[]
                other +
                line
                endif::[]
                last.

                first
                ifdef::foo[]
                ifndef::foo[]
                x
                endif::[]
                endif::[]
                `code`.

                before
                ifdef::foo[]
                ifdef::bar[]
                y
                endif::[]
                x
                endif::[]
                after.

                foo `x`
                ifdef::foo[]
                 bar.
                endif::[]

                start
                ifdef::bar[]
                ifdef::bar[]
                *x* y
                endif::[]
                endif::[]
                `end`.

                a
                ifdef::foo[]
                b

                ----
                code
                ----
                endif::[]
                c.

                ifdef::foo[]
                ----
                code
                ----
                d
                endif::[]
                e.
                """;
        assertEquals("""
                        first line

                        ![x](x.png)

                        last line.

                        first line
                        cond line
                        last line.

                        first line
                        cond line
                        last line.

                        first `code`
                        cond
                        last.

                        first
                        `code`.

                        before
                        x
                        after.

                        foo `x`
                         bar.

                        start
                        `end`.

                        a
                        b

                        ```
                        code
                        ```

                        c.

                        ```
                        code
                        ```

                        d
                        e.
                        """,
                md(document, Map.of("foo", "")));
        assertEquals("""
                        first line
                        last line.

                        first line

                        ```
                        code block
                        ```

                        last line.

                        first line
                        last line.

                        first `code`
                        last.

                        first
                        `code`.

                        before
                        after.

                        foo `x`

                        start
                        `end`.

                        a
                        c.

                        e.
                        """,
                md(document));

        // a hard line break on a later line of a parsed paragraph lands after the line before it, a gap older than the
        // read-time evaluation of the directives, so this paragraph is a model built by hand
        final var lineBreak = new Body(List.of(new Paragraph(List.of(
                new Text(List.of(), "first line", Map.of()),
                new ConditionalBlock(new ConditionalBlock.Ifdef("foo"), List.of(new Text(List.of(), " cond", Map.of()), new LineBreak()), Map.of()),
                new Text(List.of(), " ", Map.of()),
                new Code("code", Map.of(), true, List.of()),
                new Text(List.of(), " after.", Map.of())), Map.of())));
        final var set = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration().setAttributes(Map.of("foo", "")));
        set.visitBody(lineBreak);
        assertEquals("first line cond\\\n `code` after.\n", set.result());
        final var unset = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration());
        unset.visitBody(lineBreak);
        assertEquals("first line `code` after.\n", unset.result());
    }

    @Test
    void descriptionMadeOfAConditionalBlock() { // a model built in code: the branch it renders is written after the term, as a paragraph would be
        final var list = new Body(List.of(new DescriptionList(Map.of(
                new Text(List.of(), "term", Map.of()),
                new ConditionalBlock(new ConditionalBlock.Ifdef("foo"), List.of(new Text(List.of(), "description", Map.of())), Map.of())), Map.of())));
        final var set = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration().setAttributes(Map.of("foo", "")));
        set.visitBody(list);
        assertEquals("**term**\\\ndescription\n", set.result());
        final var unset = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration());
        unset.visitBody(list);
        assertEquals("**term**\n", unset.result());
    }

    @Test
    void passthroughHorizontalRuleAndKbd() {
        assertEquals("<b>raw html</b>\n\n---\n\nPress <kbd>Ctrl</kbd>+<kbd>C</kbd> now.\n", md("""
                ++++
                <b>raw html</b>
                ++++

                '''

                Press kbd:[Ctrl+C] now.
                """));
    }

    @Test
    void footnotes() {
        assertEquals("Some text [^1] and [^mynote] and [^mynote] again.\n\n[^1]: A note.\n[^mynote]: A note with id.\n",
                md("Some text footnote:[A note.] and footnote:mynote[A note with id.] and footnote:mynote[] again."));
    }

    @Test
    void footnoteInATitledSectionIsRegisteredOnce() {
        assertEquals("""
                        # Doc

                        <a id="sec"></a>
                        ## Intro [^1] here

                        Body [^2].

                        See [Intro here](#sec).

                        [^1]: first note
                        [^2]: second note
                        """,
                md("""
                        = Doc

                        [#sec]
                        == Intro footnote:[first note] here

                        Body footnote:[second note].

                        See <<sec>>.
                        """));
    }

    @Test
    void sectionInAConditionalBlockNotRenderedIsNotIndexed() {
        assertEquals("# Doc\n\nReal [^1].\n\n[^1]: real\n", md("""
                = Doc

                ifdef::never-set[]
                [#hidden]
                == Hidden footnote:[ghost]
                endif::[]

                Real footnote:[real].
                """));
    }

    @Test
    void sectionTitleWithMarkupIsPlainTextInReferences() {
        assertContains("See [A bold link title](#sec).", md("""
                [#sec]
                == A *bold* https://example.org[link] title

                See <<sec>>.
                """));
    }

    @Test
    void crossReferenceTextComesFromTheTarget() { // its reftext, else its title, else the id between escaped brackets
        assertEquals("""
                        <a id="intro"></a>
                        Some **bold** text.

                        <a id="ports"></a>

                        **Ports of the service**

                        | a | b |
                        | --- | --- |

                        <a id="plain"></a>
                        Some **other** text.

                        See [The introduction](#intro), [Ports of the service](#ports), [\\[plain\\]](#plain) and [\\[plain\\]](#plain).
                        """,
                md("""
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
                        """));
    }

    @Test
    void aCrossReferenceTextIsNotSubstitutedASecondTime() { // the parser already resolved it, escape included
        assertEquals("**My {name} title**\n\n<a id=\"t\"></a>Some text.\n\nSee [My {name} title](#t).\n", md("""
                :name: value

                .My \\{name} title
                [[t]]
                Some text.

                See <<t>>.
                """));
    }

    @Test
    void anchorAtTheStartOfALine() { // as asciidoctor, the anchor is written before the elements that follow it
        assertEquals("""
                <a id="top"></a> see [the top](#top) now

                | h |
                | --- |
                | <a id="cell"></a> [`q.cell`](#cell) |
                """, md("""
                [[top]] see link:#top[the top] now

                |===
                |h

                a| [[cell]] [.property-path]##link:#cell[`+++q.cell+++`]##
                |===
                """));
    }

    @Test
    void bibliographyItemWithOnlyAnAnchorAndALink() { // the shape of a quarkus.io blog post, which threw
        assertEquals("""
                - <a id="jd"></a>\\[jd\\] [Jakarta Data specification](https://jakarta.ee/specifications/data/)
                - <a id="ee"></a>\\[ee\\] [Jakarta EE](https://jakarta.ee/)
                """, md("""
                [bibliography]
                * [[[jd]]] https://jakarta.ee/specifications/data/[Jakarta Data specification]
                * [[[ee]]] https://jakarta.ee/[Jakarta EE]
                """));
    }

    @Test
    void headerCellWithOnlyAnAnchorAndALink() { // the configuration table of the quarkus.io blaze-persistence guide, whose header cell was empty
        assertEquals("""
                | <a id="quarkus-blaze-persistence_configuration"></a>[Configuration property](#quarkus-blaze-persistence_configuration) | Type |
                | --- | --- |
                | `quarkus.blaze-persistence.enabled` | boolean |
                """, md("""
                [cols="80,20"]
                |===
                h|[[quarkus-blaze-persistence_configuration]]link:#quarkus-blaze-persistence_configuration[Configuration property]
                h|Type

                |`quarkus.blaze-persistence.enabled`
                |boolean
                |===
                """));
    }

    @Test
    void anchorAtTheStartOfALineBeforePlainText() {
        assertEquals("<a id=\"top\"></a> text after a space.\n", md("[[top]] text after a space.\n"));
    }

    @Test
    void paragraphsOfADelimitedAdmonitionStayApart() {
        assertEquals("""
                        > [!NOTE]
                        > line one
                        > line two
                        >
                        > Some paragraph with **bold**
                        """,
                md("""
                        [NOTE]
                        ====
                        line one
                        line two

                        Some paragraph with *bold*
                        ====
                        """));
    }

    @Test
    void unconstrainedStyleInAWordStaysInItsParagraph() {
        assertEquals("foo**bar**baz\n", md("foo**bar**baz"));
    }

    @Test
    void listItemContinuationKeepsSourceOrder() {
        assertEquals("""
                        - first

                          ```
                          code
                          ```

                          trailing text
                        """,
                md("""
                        * first
                        +
                        [source]
                        ----
                        code
                        ----
                        +
                        trailing text
                        """));
    }

    @Test
    void blockTitleInAListItem() { // the title was a paragraph ".pom.xml" that took the language and the role of the code
        assertEquals("""
                        1. Add the annotation to the test class:

                           **H2 example**

                           ```java
                           @QuarkusTestResource(H2DatabaseTestResource.class)
                           ```

                        2. Add the dependency:

                           **pom.xml**

                           ```xml
                           <artifactId>quarkus-test-h2</artifactId>
                           ```
                        """,
                md("""
                        . Add the annotation to the test class:
                        +
                        .H2 example
                        [source,java]
                        ----
                        @QuarkusTestResource(H2DatabaseTestResource.class)
                        ----
                        . Add the dependency:
                        +
                        [source,xml,role="primary"]
                        .pom.xml
                        ----
                        <artifactId>quarkus-test-h2</artifactId>
                        ----
                        """));
    }

    @Test
    void fenceIsLongerThanTheBackticksInTheCode() {
        assertEquals("`````text\n````\nnested\n```\n`````\n", md("""
                [source,text]
                ----
                ````
                nested
                ```
                ----
                """));
    }

    @Test
    void keyboardKeys() {
        assertEquals("Press <kbd>Ctrl</kbd>+<kbd>+</kbd>, <kbd>+</kbd> and <kbd>Ctrl</kbd>+<kbd>T</kbd>.\n",
                md("Press kbd:[Ctrl++], kbd:[+] and kbd:[Ctrl,T]."));
    }

    @Test
    void passAndMenuMacros() {
        assertEquals("A *raw* B <b>x</b> C **File > Save > As** D.\n",
                md("A pass:q[*raw*] B pass:[<b>x</b>] C menu:File[Save > As] D."));
    }

    @Test
    void passAttributesSubstitution() {
        assertEquals("A WIP B.\n",
                md("A pass:a[{wip}] B.", Map.of("wip", "WIP")));
    }

    @Test
    void blockAnchorIsNotAFenceLanguage() {
        // the literal block carries no title, so the reference shows the id between brackets as asciidoctor does
        assertEquals("<a id=\"snippet\"></a>\n\n```\nplain text\n```\n\nSee [\\[snippet\\]](#snippet).\n", md("""
                [[snippet]]
                ....
                plain text
                ....

                See <<snippet>>.
                """));
    }

    @Test
    void diagramBlockKeepsItsStyle() {
        assertEquals("```mermaid\ngraph TD;\n```\n", md("""
                [mermaid]
                ----
                graph TD;
                ----
                """));
    }

    @Test
    void footnoteLabelsNeverCollide() {
        assertEquals("Alpha [^2] and beta [^1] and gamma [^3].\n\n[^2]: A\n[^1]: B\n[^3]: C\n",
                md("Alpha footnote:2[A] and beta footnote:[B] and gamma footnote:[C]."));
    }

    @Test
    void namedFootnoteReusedOrReferencedBeforeItsDefinition() {
        assertEquals("A [^n] B [^n] C [^later] D [^later].\n\n[^n]: text\n[^later]: def\n",
                md("A footnote:n[text] B footnote:n[text] C footnote:later[] D footnote:later[def]."));
    }

    @Test
    void noHeaderFalseKeepsTheTitle() {
        assertEquals("# Doc\n\nBody.\n", md("""
                = Doc
                :noheader: false

                Body.
                """));
    }

    @Test
    void hardLineBreak() {
        assertEquals("first **line**\\\nsecond line\n\nThird para\n", md("""
                first *line* +
                second line

                Third para
                """));
    }

    @Test
    void nullTitleIsIgnored() {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visitTitle(null);
        assertEquals("\n", renderer.result());
    }

    @Test
    void bareLinkBetweenParagraphsStaysAParagraph() {
        assertEquals("Go to:\n\n<http://127.0.0.1:3000/hello>\n\nIn the console.\n", md("""
                Go to:

                http://127.0.0.1:3000/hello

                In the console.
                """));
    }

    @Test
    void hardLineBreakWithInlineCodeBeforePunctuation() {
        assertEquals("Use `x`.\\\nthen `y`\n\nNext paragraph.\n", md("""
                Use `x`. +
                then `y`

                Next paragraph.
                """));
    }

    @Test
    void calloutWithAnAttachedBlock() {
        assertEquals("""
                        ```java
                        call(); <1>
                        ```

                        1. Produces output like below

                           ```json
                           {"id": 1}
                           ```

                        """.stripTrailing() + "\n",
                md("""
                        [source,java]
                        ----
                        call(); <1>
                        ----
                        <1> Produces output like below
                        +
                        [source,json]
                        ....
                        {"id": 1}
                        ....
                        """));
    }

    @Test
    void calloutWithStyledTextAndAnAttachedBlock() {
        assertContains("1. Call `toNdJson()` to produce\n\n   ```json\n", md("""
                [source,java]
                ----
                call(); <1>
                ----
                <1> Call `toNdJson()` to produce
                +
                [source,json]
                ----
                {"id": 1}
                ----
                """));
    }

    @Test
    void crossReferenceToASiblingWithDotSlash() {
        assertContains("[TLS](../tls/index.md)", md("See xref:./tls.adoc[TLS].",
                Map.of("relfileprefix", "../", "relfilesuffix", "/index.md")));
    }

    @Test
    void subclassOverridesApplyInNestedBlocks() {
        final var document = new Parser().parse("""
                        image::top.png[Top]

                        NOTE: Inside image:note.png[Note].

                        * item image:item.png[Item]
                        +
                        ----
                        code
                        ----

                        |===
                        |Cell

                        |image:cell.png[Cell]
                        |===
                        """,
                new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new GithubFlavoredMarkdownRenderer() {
            @Override
            protected String image(final Macro macro) {
                return "![" + macro.options().getOrDefault("", "") + "](https://cdn.example.org/" + macro.label() + ")";
            }
        };
        renderer.visit(document);
        final var md = renderer.result();
        assertContains("![Top](https://cdn.example.org/top.png)", md);
        assertContains("> Inside ![Note](https://cdn.example.org/note.png).", md);
        assertContains("- item ![Item](https://cdn.example.org/item.png)", md);
        assertFalse(md.contains("](note.png)") || md.contains("](item.png)"), md);
    }

    @Test
    void rendererCanRenderSeveralDocuments() {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(new Parser().parse("= First\n\nOne footnote:[first note].\n", new Parser.ParserContext(ContentResolver.of(Path.of("target/missing")))));
        assertEquals("# First\n\nOne [^1].\n\n[^1]: first note\n", renderer.result());
        renderer.visit(new Parser().parse("= Second\n\nTwo footnote:[second note].\n", new Parser.ParserContext(ContentResolver.of(Path.of("target/missing")))));
        assertEquals("# Second\n\nTwo [^1].\n\n[^1]: second note\n", renderer.result());
    }

    @Test
    void visitBodyAloneKeepsSectionTitlesInLinks() {
        final var document = new Parser().parse("""
                = Doc

                [#sec]
                == Section title

                See <<sec>>.
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visitBody(document.body());
        assertEquals("<a id=\"sec\"></a>\n## Section title\n\nSee [Section title](#sec).\n", renderer.result());
    }

    @Test
    void visitBodyAloneReadsConfigurationAndPreservesParsedImageAttributes() {
        final var body = new Parser().parse("""
                = Doc
                :imagesdir: ignored

                image::logo.png[]

                See xref:other.adoc[the other page] footnote:[A note.].
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing")))).body();
        final var renderer = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration()
                .setAttributes(Map.of("imagesdir", "img", "relfilesuffix", "/")));
        renderer.visitBody(body);
        // Effective image attributes survive body-only rendering; unrelated settings still come from configuration.
        assertEquals("![logo](ignored/logo.png)\n\nSee [the other page](other/) [^1].\n\n[^1]: A note.\n", renderer.result());
    }

    @Test
    void scannerRuleAppliesToTheStyledTexts() { // commonmark counts a no-break space as whitespace, Character.isWhitespace does not: a scanner changes the rule
        final var body = new Body(List.of(new Paragraph(List.of(
                new Text(List.of(Text.Style.BOLD), "\u00a0bold\u00a0", Map.of())), Map.of())));
        final var standard = new GithubFlavoredMarkdownRenderer();
        standard.visitBody(body);
        assertEquals("**\u00a0bold\u00a0**\n", standard.result());

        final var custom = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration(), new VisitorSibling(), new TextScanner() {
            @Override
            public int skipWhitespace(final String text, final int from) {
                int next = from;
                while (next < text.length() && (text.charAt(next) == '\u00a0' || Character.isWhitespace(text.charAt(next)))) {
                    next++;
                }
                return next;
            }

            @Override
            public int trailingWhitespaceStart(final String text, final int end) {
                int start = end;
                while (start > 0 && (text.charAt(start - 1) == '\u00a0' || Character.isWhitespace(text.charAt(start - 1)))) {
                    start--;
                }
                return start;
            }
        });
        custom.visitBody(body);
        assertEquals("\u00a0**bold**\u00a0\n", custom.result());
    }

    @Test
    void siblingSectionIdAppliesToTheIndexToo() { // an override of sectionId changes the anchor and the link text
        final var renderer = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration(), new VisitorSibling() {
            @Override
            public String sectionId(final Map<String, String> options, final Element title, final ConditionalBlock.Context context) {
                return "custom-" + super.sectionId(options, title, context);
            }
        });
        renderer.visit(new Parser().parse("== Install\n\nSee <<custom-_install>>.\n", new Parser.ParserContext(null)));
        assertEquals("<a id=\"custom-_install\"></a>\n## Install\n\nSee [Install](#custom-_install).\n", renderer.result());
    }

    @Test
    void siblingReadingAppliesToTheIndexToo() { // the table of contents, the anchor and the link text use the same id
        final var renderer = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration(), new VisitorSibling() {
            @Override
            public String generatedId(final Element title, final ConditionalBlock.Context context) {
                return "custom-" + super.generatedId(title, context).substring(1);
            }
        });
        renderer.visit(new Parser().parse("""
                = Doc
                :toc:

                See <<custom-install>>.

                == Install

                Text.
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing")))));
        assertEquals("""
                # Doc

                **Table of Contents**

                - [Install](#custom-install)

                See [Install](#custom-install).

                <a id="custom-install"></a>
                ## Install

                Text.
                """, renderer.result());
    }

    @Test
    void contextOverrideAppliesToTheIndexToo() {
        final var renderer = new GithubFlavoredMarkdownRenderer() {
            @Override
            public ConditionalBlock.Context context() {
                final var attributes = super.context();
                return key -> switch (key) {
                    case "toc" -> "";
                    case "idprefix" -> "sec-";
                    default -> attributes.attribute(key);
                };
            }
        };
        final var parsed = new Parser().parse("""
                = Doc

                See <<sec_install>>.

                == Install

                Text.
                """, new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        // the parser evaluates the directives when it reads them, so the conditional section is a model built by hand
        final var body = new ArrayList<>(parsed.body().children());
        body.add(new ConditionalBlock(new ConditionalBlock.Ifdef("toc"), List.of(
                new Section(2, new Text(List.of(), "With a table of contents", Map.of()), List.of(), Map.of())), Map.of()));
        renderer.visit(new Document(parsed.header(), new Body(body)));
        assertEquals("""
                # Doc

                **Table of Contents**

                - [Install](#sec_install)
                - [With a table of contents](#sec_with_a_table_of_contents)

                See [Install](#sec_install).

                <a id="sec_install"></a>
                ## Install

                Text.

                <a id="sec_with_a_table_of_contents"></a>
                ## With a table of contents
                """, renderer.result());
    }

    @Test
    void escapedAttributeReferenceInABlockTitle() { // as asciidoctor, the escaped reference stays literal without its backslash
        assertEquals("**Title with {name} and value**\n\n```java\nrun();\n```\n", md("""
                :name: value

                .Title with \\{name} and {name}
                [source,java]
                ----
                run();
                ----
                """));
    }

    @Test
    void undefinedAndNestedAttributeReferences() { // literal handlebars-like {{...}} and unresolvable {name} stay as-is
        assertEquals("""
                soloUndef: {foo}

                dblUndef: {{foo}}

                triUndef: {{{foo}}}

                handlebars: {{#if (eq x "y")}}yes{{/if}}
                """, md("""
                soloUndef: {foo}

                dblUndef: {{foo}}

                triUndef: {{{foo}}}

                handlebars: {{#if (eq x "y")}}yes{{/if}}
                """));
    }

    @Test
    void escapedAttributeReferenceInALinkTarget() { // the parser substitutes a link url, so the renderer must not do it again
        assertEquals("[label]({name})\n", md(":name: value\n\nlink:\\{name}[label]\n"));
        assertEquals("[label](value)\n", md(":name: value\n\nlink:{name}[label]\n"));
        assertEquals("[label](https://x.org/{name})\n", md(":name: value\n\nhttps://x.org/\\{name}[label]\n"));
        assertEquals("[label](https://x.org/value)\n", md(":name: value\n\nhttps://x.org/{name}[label]\n"));
        // the parser substitutes an image target too; a link= option is still raw in the model, so it is substituted here
        assertEquals("![{name}]({name}.png)\n", md(":name: value\n\nimage::\\{name}.png[]\n"));
        assertEquals("![value](value.png)\n", md(":name: value\n\nimage::{name}.png[]\n"));
        assertEquals("[![a](a.png)]({name})\n", md(":name: value\n\nimage::a.png[link=\\{name}]\n"));
    }

    @Test
    void escapedAttributeReferenceInAMacroTarget() { // the parser substitutes a cross reference or video target, so the renderer must not do it again
        assertEquals("See [\\[{name}\\]](#{name}) and [\\[value\\]](#value).\n", md(":name: value\n\nSee xref:\\{name}[] and xref:{name}[].\n"));
        assertEquals("[{name}.mp4]({name}.mp4)\n", md(":name: value\n\nvideo::\\{name}.mp4[]\n"));
        assertEquals("[value.mp4](value.mp4)\n", md(":name: value\n\nvideo::{name}.mp4[]\n"));
    }

    @Test
    void tableWithoutHeaderRowAmongOtherOptions() { // the parser reads [%autowidth%noheader] as one option key
        final var table = """
                |===
                |a |b
                |c |d
                |===
                """;
        final var expected = "|  |  |\n| --- | --- |\n| a | b |\n| c | d |\n";
        assertEquals(expected, md("[%noheader]\n" + table));
        assertEquals(expected, md("[%autowidth%noheader]\n" + table));
    }

    @Test
    void blockIdsGetAnchors() {
        final var md = md("""
                [#tbl]
                |===
                |A

                |1
                |===

                [[list]]
                * a
                * b

                [#q]
                ____
                Words.
                ____

                [#note]
                [NOTE]
                ====
                Mind the gap.
                ====

                [TIP#tip]
                --
                Use the plugin.
                --

                [#ex]
                ====
                Example text.
                ====

                [#img]
                image::a.png[Alt]

                See <<tbl>>, <<list>>, <<q>>, <<note>>, <<tip>>, <<ex>> and <<img>>.
                """);
        assertContains("<a id=\"tbl\"></a>\n\n| A |", md);
        assertContains("<a id=\"list\"></a>\n\n- a\n- b\n", md);
        assertContains("<a id=\"q\"></a>\n\n> Words.", md);
        assertContains("<a id=\"note\"></a>\n\n> [!NOTE]\n> Mind the gap.", md);
        assertContains("<a id=\"tip\"></a>\n\n> [!TIP]\n> Use the plugin.", md);
        assertContains("<a id=\"ex\"></a>\n\nExample text.", md);
        assertContains("<a id=\"img\"></a>\n\n![Alt](a.png)", md);
    }

    @Test
    void generatedSectionIdIsAnchoredWhenTheDocumentLinksToIt() {
        assertEquals("""
                        <a id="_linked_section"></a>
                        ## Linked section

                        ## Other section

                        See [Linked section](#_linked_section) and [Linked section](#_linked_section).
                        """,
                md("""
                        == Linked section

                        == Other section

                        See <<_linked_section>> and xref:_linked_section[].
                        """));
    }

    @Test
    void repeatedTitlesAreAnchoredWithTheirNumberedIds() { // asciidoctor numbers the second id, _same_2
        assertEquals("""
                        <a id="_same"></a>
                        ## Same

                        <a id="_same_2"></a>
                        ## Same

                        See [Same](#_same) and [Same](#_same_2).
                        """,
                md("""
                        == Same

                        == Same

                        See <<_same>> and <<_same_2>>.
                        """));
    }

    @Test
    void generatedSectionIdUsesIdPrefix() { // same generator as the HTML renderer, so the two renderers agree
        assertContains("<a id=\"sec_my_section\"></a>\n## My Section", md("""
                = Doc
                :idprefix: sec_

                == My Section

                See <<sec_my_section>>.
                """));
    }

    @Test
    void idSeparatorAsInTheQuarkusGuides() { // each quarkus.io guide includes an empty idprefix and idseparator -
        assertEquals("""
                # Guide

                <a id="vert-x-and-the-getting-started-guide"></a>
                ## Vert.x and the Getting-started guide

                See [Vert.x and the Getting-started guide](#vert-x-and-the-getting-started-guide) and [Q&A: vertx.close()](#qa-vertx-close).

                <a id="qa-vertx-close"></a>
                ### Q&A: `vertx.close()`

                Text.
                """, md("""
                = Guide
                :idprefix:
                :idseparator: -

                == Vert.x and the Getting-started guide

                See <<vert-x-and-the-getting-started-guide>> and <<qa-vertx-close>>.

                === Q&A: `vertx.close()`

                Text.
                """));
    }

    @Test
    void idOfALetterOutsideAsciiOrAGenericType() { // the HTML renderer writes the same ids
        assertEquals("""
                # Guide

                ## Vert.x and the Getting-started guide

                See [Café Société](#café-société) and [Using Uni\\<T>](#using-unit).

                <a id="café-société"></a>
                ## Café Société

                Text.

                <a id="using-unit"></a>
                ## Using `Uni<T>`

                Text.
                """, md("""
                = Guide
                :idprefix:
                :idseparator: -

                == Vert.x and the Getting-started guide

                See <<café-société>> and <<using-unit>>.

                == Café Société

                Text.

                == Using `Uni<T>`

                Text.
                """));
    }

    @Test
    void indexTerms() {
        assertEquals("A  B visible C\n", md("A indexterm:[hidden term] B indexterm2:[visible] C"));
    }

    @Test
    void iconsAreWrittenAsAsciidoctorDoesWithoutAnIconFont() {
        assertEquals("""
                        - [lock] `quarkus.http.port` is fixed at build time
                        - [question circle] see the duration format
                        - [Love] and [[check]](https://example.org) and [my icon]
                        """,
                md("""
                        * icon:lock[title=Fixed at build time] `quarkus.http.port` is fixed at build time
                        * icon:question-circle[] see the duration format
                        * icon:heart[alt=Love] and icon:check[link=https://example.org] and icon:my_icon[2x]
                        """));
    }

    @Test
    void tableOfContentsAtTheMacro() {
        assertEquals("""
                        # Doc

                        Intro.

                        **Table of Contents**

                        - [One](#_one)
                          - [Two](#_two)
                        - [Four](#_four)

                        <a id="_one"></a>
                        ## One

                        <a id="_two"></a>
                        ### Two

                        #### Three

                        <a id="_four"></a>
                        ## Four
                        """,
                md("""
                        = Doc
                        :toc: macro

                        Intro.

                        toc::[]

                        == One

                        === Two

                        ==== Three

                        == Four
                        """));
        assertEquals("""
                        **Sections**

                        - [One](#_one)
                          - [Two](#_two)
                            - [Three](#_three)

                        <a id="_one"></a>
                        ## One

                        <a id="_two"></a>
                        ### Two

                        <a id="_three"></a>
                        #### Three
                        """,
                md("""
                        = Doc
                        :toc: macro

                        .Sections
                        toc::[levels=3]

                        == One

                        === Two

                        ==== Three
                        """, Map.of("noheader", "true")));
    }

    @Test
    void tableOfContentsPlacements() {
        assertEquals("""
                        # Doc

                        **Table of Contents**

                        - [One](#_one)

                        Preamble.

                        <a id="_one"></a>
                        ## One
                        """,
                md("""
                        = Doc
                        :toc:

                        Preamble.

                        toc::[]

                        == One
                        """), "at the top, the macro being ignored unless the toc attribute is macro");
        assertEquals("""
                        # Doc

                        Preamble.

                        **Contents**

                        - [One](#custom)

                        <a id="custom"></a>
                        ## One

                        ### Two
                        """,
                md("""
                        = Doc
                        :toc: preamble
                        :toc-title: Contents
                        :toclevels: 1

                        Preamble.

                        [#custom]
                        == One

                        === Two
                        """), "after the preamble");
        assertEquals("# Doc\n\n## One\n", md("""
                = Doc

                toc::[]

                == One
                """), "no toc attribute, no table of contents");
        assertEquals("# Doc\n\nJust text.\n", md("""
                = Doc
                :toc:

                Just text.
                """), "no section, no table of contents");
    }

    @Test
    void includeReachingTheRendererFails() {
        final var block = assertThrows(IllegalArgumentException.class, () -> new GithubFlavoredMarkdownRenderer()
                .visitBody(new Body(List.of(new Macro("include", "chapter.adoc", Map.of(), false)))));
        assertEquals("Unresolved include: 'chapter.adoc', the parser resolves includes before rendering", block.getMessage());
        final var inline = assertThrows(IllegalArgumentException.class, () -> new GithubFlavoredMarkdownRenderer()
                .visitBody(new Body(List.of(new Paragraph(List.of(
                        new Text(List.of(), "See ", Map.of()), new Macro("include", "part.adoc", Map.of(), true)), Map.of())))));
        assertEquals("Unresolved include: 'part.adoc', the parser resolves includes before rendering", inline.getMessage());
    }

    @Test
    void admonitionStyleIsUpperCase() { // as in asciidoctor, [note] is no admonition
        assertEquals("> [!NOTE]\n> Upper case.\n\nLower case.\n", md("""
                [NOTE]
                --
                Upper case.
                --

                [note]
                --
                Lower case.
                --
                """));
    }

    @Test
    void imageTargetsThatLookLikeAUri() { // a scheme has two characters at least, so C: starts a path
        assertEquals("![a](img/C:/images/a.png)\n\nA ![x:y](img/x:y.png) B ![a](https://example.org/a.png) C ![ab:c](ab:c.png) " +
                        "D ![a](/abs/a.png) E ![my logo file](img/my_logo-file.png)\n",
                md("""
                        image::C:/images/a.png[]

                        A image:x:y.png[] B image:https://example.org/a.png[] C image:ab:c.png[] D image:/abs/a.png[] E image:my_logo-file.png[]
                        """, Map.of("imagesdir", "img")));
    }

    @Test
    void passthroughsInACodeSpan() { // the parser drops the signs, so the code span holds the text as written
        assertEquals("A `{name}` B `quarkus.log.level` C `quarkus.tls.<name>.*` D value E `` `x` y ``.\n", md("""
                :name: value

                A `+{name}+` B `+++quarkus.log.level+++` C `quarkus.tls.<name>.++*++` D {name} E `+++`x` y+++`.
                """));
    }

    @Test
    void inlineCodeDelimiterIsLongerThanTheBackticksInTheCode() {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visitBody(new Body(List.of(new Paragraph(List.of(
                new Text(List.of(), "Use ", Map.of()),
                new Code("a``b", Map.of(), true, List.of()),
                new Text(List.of(), " or ", Map.of()),
                new Code("`c", Map.of(), true, List.of()),
                new Text(List.of(), " but not ", Map.of()),
                new Code("d", Map.of(), true, List.of()),
                new Text(List.of(), ".", Map.of())), Map.of()))));
        assertEquals("Use ``` a``b ``` or `` `c `` but not `d`.\n", renderer.result());
    }

    @Test
    void listingAndLiteralStylesNameNoLanguage() {
        assertEquals("```\ny\n```\n\n```\nz\n```\n", md("""
                [listing]
                ----
                y
                ----

                [literal]
                ....
                z
                ....
                """));
    }

    @Test
    void literalBlockWithoutAttributeLine() { // a fence without language, also in a list item
        assertEquals("""
                Run the build, it prints:

                ```
                [INFO] BUILD SUCCESS
                  <1 module> & *done*
                ```

                **Last output**

                ```
                with a title
                ```

                - Check the log:

                  ```
                  Total time: 2 s
                  ```
                """, md("""
                Run the build, it prints:

                ....
                [INFO] BUILD SUCCESS
                  <1 module> & *done*
                ....

                .Last output
                ....
                with a title
                ....

                * Check the log:
                +
                ....
                Total time: 2 s
                ....
                """));
    }

    @Test
    void linkTargetsWithSpaces() { // as in asciidoctor, the target of a link stops at a blank and the text stays literal, an image takes it
        assertEquals("See link:my file.pdf\\[the file\\] and ![Alt](<my image.png>).\n",
                md("See link:my file.pdf[the file] and image:my image.png[Alt]."));
    }

    @Test
    void linkTargetsWithSpacesWhenListed() { // the blank-target-macros attribute restores the link
        assertEquals("See [the file](<my file.pdf>) and ![Alt](<my image.png>).\n",
                md("See link:my file.pdf[the file] and image:my image.png[Alt].", Map.of("blank-target-macros", "image,icon,menu,xref,link")));
    }

    @Test
    void urlInAngleBracketsKeepsTheClosingBracketOutOfTheLink() { // from the Quarkus guide building-native-image.adoc
        // as asciidoctor, the parser drops the brackets the author wrote; the ones written are the autolink's
        assertEquals("- Download from <https://github.com/graalvm/mandrel/releases>, and unpack it.\n",
                md("* Download from <https://github.com/graalvm/mandrel/releases>, and unpack it."));
    }

    @Test
    void urlEndingWithAGreaterThanKeepsItInTheLink() { // without an opening bracket the > is part of the url, as asciidoctor reads it
        assertEquals("See [https://a.io>](<https://a.io%3E>) now.\n", md("See https://a.io> now."));
    }

    @Test
    void linkWithoutSchemeShowingItsTarget() { // an autolink needs a scheme, native-reference.adoc
        assertEquals("The [mallocstacks.py](mallocstacks.py) script.\n", md("The link:mallocstacks.py[mallocstacks.py] script."));
    }

    @Test
    void urlInBackticksIsCode() { // security-openid-connect-dev-services.adoc
        assertEquals("You add `http://localhost:8080/q/dev-ui/quarkus-oidc/<providerName>-provider` as a URL.\n",
                md("You add `http://localhost:8080/q/dev-ui/quarkus-oidc/<providerName>-provider` as a URL."));
    }

    @Test
    void urlFollowedByTextInBackticksIsCode() { // rest-data-panache.adoc
        assertEquals("Calling `http://localhost:8080/people?name=Peter Peterson` would return:\n",
                md("Calling `http://localhost:8080/people?name=Peter Peterson` would return:"));
    }
    @Test
    void bareUrlsAmidCodeTextStayLiteralButProseUrlsStillLink() {
        assertEquals("Run `curl https://example.org/a https://example.org/b now`, then visit <https://example.org/help>.\n",
                md("Run `curl https://example.org/a https://example.org/b now`, then visit https://example.org/help."));
    }

    @Test
    void quotedCodeDistinguishesBareUrlsFromExplicitLabelsMatchingTheirTargets() {
        final var url = "https://example.org";
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visitBody(new Body(List.of(new Paragraph(List.of(
                new Text(List.of(), "Value ", Map.of()),
                new Paragraph(List.of(
                        new Text(List.of(), "prefix ", Map.of()),
                        new Link(url, new Text(List.of(), url, Map.of("nowrap", "true")), Map.of()),
                        new Text(List.of(), " and ", Map.of()),
                        new Link(url, url, Map.of()),
                        new Text(List.of(), " suffix", Map.of())), Map.of(InlineSource.QUOTED_CODE, "true")),
                new Text(List.of(), " end.", Map.of())), Map.of()))));
        assertEquals("Value `prefix https://example.org and [https://example.org](https://example.org) suffix` end.\n",
                renderer.result());
    }


    @Test
    void labelledLinkInBackticksKeepsItsTarget() { // spring-web.adoc
        assertEquals("Types in the Spring [`ExceptionHandler javadoc`](https://docs.spring.io/ExceptionHandler.html) are not supported.\n",
                md("Types in the Spring `https://docs.spring.io/ExceptionHandler.html[ExceptionHandler javadoc]` are not supported."));
    }

    @Test
    void mailtoLinkWritesTheSubjectAndTheBody() { // as asciidoctor's href, percent-encoded; a mailto: without text shows its address, as a bare email does
        assertEquals("Write to [Text](mailto:a@b.c?subject=Sub%20ject&body=Body), [a@b.c](mailto:a@b.c?subject=Subject%20only) or [a@b.c](mailto:a@b.c).\n",
                md("Write to mailto:a@b.c[Text, Sub ject, Body], mailto:a@b.c[,Subject only] or mailto:a@b.c[]."));
    }

    @Test
    void linkTextWithANestedMacroOrAPassthroughIsOneValue() { // as asciidoctor: the ',' and ']' of a nested macro or a passthrough are the text's, a quoted "" is an empty subject, an empty text shows the URL
        assertEquals("See [![alt](a.png)](https://u.io), [`a[i].b`](#id), [`a, b`](mailto:a@b.c), [Text](mailto:a@b.c?subject=&body=Body) and <https://u.io> here.\n",
                md("See link:https://u.io[image:a.png[alt,width=100]], link:#id[`+a[i].b+`], mailto:a@b.c[`+a, b+`], mailto:a@b.c[Text,\"\",Body] and link:https://u.io[\"\",role=x] here."));
    }

    @Test
    void linkTextKeepsItsQuotesAndCommas() { // a property name of the generated configuration tables, as asciidoctor
        assertEquals("The [`quarkus.log.category.\"categories\".level`](#quarkus-log_quarkus-log-category-categories-level) property sets the level, " +
                        "as [How to Use Kafka, Schema Registry and Avro with Quarkus](https://quarkus.io/blog/kafka-avro/) shows.\n",
                md("The link:#quarkus-log_quarkus-log-category-categories-level[`quarkus.log.category.\"categories\".level`] property sets the level, " +
                        "as link:https://quarkus.io/blog/kafka-avro/[How to Use Kafka, Schema Registry and Avro with Quarkus] shows."));
    }

    @Test
    void balancedParenthesesStayInAPlainDestination() {
        assertEquals("See the [parse](https://docs.oracle.com/Duration.html#parse(java.lang.CharSequence)).\n",
                md("See the https://docs.oracle.com/Duration.html#parse(java.lang.CharSequence)[parse]."));
    }

    @Test
    void negativeListStartIsWrittenFromZero() {
        assertEquals("0. a\n1. b\n", md("""
                [start=-2]
                . a
                . b
                """));
    }

    @Test
    void collapsibleBlocks() {
        final var md = md("""
                .Show me
                [example,opts=collapsible]
                ====
                Hidden.
                ====

                .Shown
                [%collapsible%open]
                ====
                Visible.
                ====
                """);
        assertContains("<details>\n<summary>Show me</summary>\n\nHidden.\n\n</details>\n", md);
        assertContains("<details open>\n<summary>Shown</summary>\n\nVisible.\n\n</details>\n", md);
    }

    @Test
    void collapsibleOnlyOnAnExampleBlock() { // asciidoctor collapses an example block, not an open block or a sidebar
        assertEquals("Hidden.\n", md("""
                        [%collapsible]
                        --
                        Hidden.
                        --
                        """));
        assertEquals("Hidden.\n", md("""
                        [sidebar%collapsible]
                        ****
                        Hidden.
                        ****
                        """));
    }

    @Test
    void plainTextEscapesTheMarkupCharacters() { // commonmark reads them as markup where asciidoc does not
        assertEquals("Use a\\*b\\*c here.\n", md("Use a*b*c here."));
        assertEquals("A lone \\` backtick.\n", md("A lone ` backtick."));
        assertEquals("Compare a \\<b> c here.\n", md("Compare a <b> c here."));
        assertEquals("A \\[bracketed\\] word.\n", md("A [bracketed] word."));
    }

    @Test
    void anUnderscoreIsEscapedOnlyOutsideAWord() { // commonmark does not open emphasis with _ inside a word
        assertEquals("Use snake_case_here today.\n", md("Use snake_case_here today."));
        assertEquals("Set key:\\_value\\_ here.\n", md("Set key:_value_ here."));
    }

    @Test
    void anAmpersandStaysAsWritten() { // a character reference resolves the same way in both outputs
        assertEquals("R&D and &amp; stay.\n", md("R&D and &amp; stay."));
    }

    @Test
    void aStyledRunEscapesItsTextInsideTheMarkers() {
        assertEquals("**bold with a \\< in it**\n", md("*bold with a < in it*"));
    }

    @Test
    void aBlockMarkerAtTheStartOfALineIsEscaped() {
        assertEquals("\\# not a heading\n", md("""
                :h: #

                {h} not a heading
                """));
        assertEquals("first\\\n\\> not a quote\n", md("""
                :g: >

                first +
                {g} not a quote
                """));
    }

    @Test
    void verbatimContentIsNotEscaped() {
        assertEquals("Use `a*b*c` and `x_y_z` here.\n", md("Use `a*b*c` and `x_y_z` here."));
        assertEquals("```text\na*b*c and <div>\n```\n", md("""
                [source,text]
                ----
                a*b*c and <div>
                ----
                """));
        assertEquals("<b>a*b*c</b>\n", md("""
                ++++
                <b>a*b*c</b>
                ++++
                """));
    }

    @Test
    void aLinkEscapesItsTextAndNotItsDestination() {
        assertEquals("See [the page](https://x.org/a_b*c).\n", md("See https://x.org/a_b*c[the page]."));
        assertEquals("See [a\\*b\\*c](https://x.org).\n", md("See https://x.org[a*b*c]."));
    }

    @Test
    void aTableCellEscapesTheMarkupAndKeepsOnePipe() {
        assertEquals("| name | value |\n| --- | --- |\n| a\\*b\\*c | 1 \\| one |\n", md("""
                |===
                |name |value

                |a*b*c |1 \\| one
                |===
                """));
    }

    @Test
    void includesAreRenderedInPlace(@TempDir final Path srcPath) throws IOException {
        final var partials = Files.createDirectories(srcPath.resolve("_partials"));
        Files.writeString(partials.resolve("attributes.adoc"), """
                :doc-name: basics
                """);
        Files.writeString(partials.resolve("structure.adoc"), """
                == Directory Structure

                NOTE: Edit link:https://example.org/{doc-name}.adoc[this document].

                [source,yaml]
                ----
                content: pages <1>
                ----
                <1> The pages.
                """);
        final var doc = new Parser().parse("""
                        = The basics
                        include::_partials/attributes.adoc[]

                        By default, your site files live in the project root.

                        include::_partials/structure.adoc[]
                        """,
                new Parser.ParserContext(ContentResolver.of(srcPath)));
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(doc);
        assertEquals("""
                        # The basics

                        By default, your site files live in the project root.

                        ## Directory Structure

                        > [!NOTE]
                        > Edit [this document](https://example.org/basics.adoc).

                        ```yaml
                        content: pages <1>
                        ```

                        1. The pages.
                        """,
                renderer.result());
    }

    @Test
    void unknownMacroIsWrittenAsTextByDefault() { // as asciidoctor writes a macro no extension registers
        assertEquals("Set tooltip:foo[a hint] and config_property_copy_button:quarkus.http.port[] here.\n",
                md("Set tooltip:foo[a hint] and config_property_copy_button:quarkus.http.port[] here.\n"));
    }

    @Test
    void unknownMacroFailsWhenExplicitlyRequested() { // most often a mistake in the document, so the attribute can fail it
        final var error = assertThrows(IllegalArgumentException.class,
                () -> md(":yupiik-renderer-githubflavoredmarkdown-unknownMacro: fail\n\nSet tooltip:foo[a hint] here.\n"));
        assertEquals("Unknown macro 'tooltip' in 'tooltip:foo[a hint]', set the attribute " +
                "yupiik-renderer-githubflavoredmarkdown-unknownMacro or Configuration.setUnknownMacro() to 'text' or 'ignore' to render it",
                error.getMessage());
    }

    @Test
    void unknownMacroIgnored() {
        assertEquals("Set  here.\n", md(":yupiik-renderer-githubflavoredmarkdown-unknownMacro: ignore\n\nSet tooltip:foo[a hint] here.\n"));
    }

    @Test
    void unknownInlineMacroIsWrittenAsTextWhenRequested() { // the attribute is still honored
        assertEquals("Set tooltip:foo[a hint] and config_property_copy_button:quarkus.http.port[] here.\n",
                md(":yupiik-renderer-githubflavoredmarkdown-unknownMacro: text\n\n" +
                        "Set tooltip:foo[a hint] and config_property_copy_button:quarkus.http.port[] here.\n"));
    }

    @Test
    void unknownInlineMacroKeepsItsAttributesAsPlainText() { // not escaped, as any text of the document
        assertEquals("See tooltip:foo[a <b> & c,role=x].\n",
                md(":yupiik-renderer-githubflavoredmarkdown-unknownMacro: TEXT\n\nSee tooltip:foo[a <b> & c,role=x].\n"));
    }

    @Test
    void unknownBlockMacroIsAParagraph() { // asciidoctor reads foo::bar[baz] as a paragraph, not as a block
        assertEquals("before\n\nfoo::bar[baz]\n\nafter\n",
                md(":yupiik-renderer-githubflavoredmarkdown-unknownMacro: text\n\nbefore\n\nfoo::bar[baz]\n\nafter\n"));
    }

    @Test
    void unknownBlockMacroIgnored() {
        assertEquals("before\n\nafter\n",
                md(":yupiik-renderer-githubflavoredmarkdown-unknownMacro: ignore\n\nbefore\n\nfoo::bar[baz]\n\nafter\n"));
    }

    @Test
    void unknownMacroModeFromTheConfiguration() { // the setter, when no attribute is set
        final var body = new Parser().parseBody("Set tooltip:foo[a hint] here.\n",
                new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration()
                .setUnknownMacro(UnknownMacro.TEXT));
        renderer.visitBody(body);
        assertEquals("Set tooltip:foo[a hint] here.\n", renderer.result());
    }

    @Test
    void unknownMacroAttributeFromTheConfigurationAttributes() { // the attribute can come with the configuration, not only the document
        final var body = new Parser().parseBody("Set tooltip:foo[a hint] here.\n",
                new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration()
                .setAttributes(Map.of(GithubFlavoredMarkdownRenderer.UNKNOWN_MACRO_ATTRIBUTE, "text")));
        renderer.visitBody(body);
        assertEquals("Set tooltip:foo[a hint] here.\n", renderer.result());
    }

    @Test
    void unknownMacroAttributeWinsOverTheConfigurationOption() { // a document sets the attribute, the application the option
        final var document = new Parser().parse(
                ":yupiik-renderer-githubflavoredmarkdown-unknownMacro: ignore\n\nSet tooltip:foo[a hint] here.\n",
                new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration()
                .setUnknownMacro(UnknownMacro.TEXT));
        renderer.visit(document);
        assertEquals("Set  here.\n", renderer.result());
    }

    @Test
    void unknownMacroAttributeValueMustBeKnown() {
        final var error = assertThrows(IllegalArgumentException.class,
                () -> md(":yupiik-renderer-githubflavoredmarkdown-unknownMacro: foo\n\nSet tooltip:foo[a hint] here.\n"));
        assertEquals("Unknown value 'foo' for the attribute yupiik-renderer-githubflavoredmarkdown-unknownMacro, expected fail, ignore or text",
                error.getMessage());
    }

    @Test
    void preprocessorDirectiveLeftByTheParserWritesNothing() { // an endif::[] after a list item, a parser gap; not an unknown macro
        assertEquals("- item\n", md("* item\nendif::[]\n"));
    }

    @Test
    void onMissingMacroRendersTheMacrosOfASubclass() { // the extension point for the macros an application defines
        final var body = new Parser().parseBody("Set tooltip:foo[a hint] and other:x[] here.\n",
                new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration()
                .setUnknownMacro(UnknownMacro.TEXT)) {
            @Override
            protected String onMissingMacro(final Macro macro) {
                if ("tooltip".equals(macro.name())) {
                    return "<span title=\"" + macro.options().get("") + "\">" + macro.label() + "</span>";
                }
                return super.onMissingMacro(macro);
            }
        };
        renderer.visitBody(body);
        assertEquals("Set <span title=\"a hint\">foo</span> and other:x[] here.\n", renderer.result());
    }

    private static String md(final String asciidoc) {
        return md(asciidoc, Map.of());
    }

    private static String md(final String asciidoc, final Map<String, String> attributes) {
        final var document = new Parser(new HashMap<>(attributes)).parse(asciidoc,
                new Parser.ParserContext(ContentResolver.of(Path.of("target/missing"))));
        final var renderer = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration()
                .setAttributes(attributes));
        renderer.visit(document);
        return renderer.result();
    }

    private static void assertContains(final String expected, final String actual) {
        assertTrue(actual.contains(expected), () -> "expected to contain:\n" + expected + "\nbut was:\n" + actual);
    }
}

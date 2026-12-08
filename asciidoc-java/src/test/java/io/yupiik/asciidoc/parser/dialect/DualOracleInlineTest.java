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
package io.yupiik.asciidoc.parser.dialect;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Offline assertions consume the independent pinned captures, never execute a reference processor. */
class DualOracleInlineTest {
    private static final Parser.ParserContext CONTEXT = new Parser.ParserContext(null);

    @Test
    void modernPlusMatchesCapturedRubyInlineContent() throws IOException {
        final var source = resource("inputs/plus-formatting/case.adoc");
        assertEquals(inline(capture("plus-formatting", "ruby-html5-fragment")), render(new Parser(), source));
        assertTrue(capture("plus-formatting", "python-html5-fragment").contains("<span class=\"monospaced\">value</span>"));
        assertTrue(capture("plus-formatting", "ruby-compat").contains("<code><strong>bold</strong></code>"));
    }

    @Test
    void earlySubstitutionProtectsAllPlusWidthsAndKeepsMatcherOverride() {
        final var sibling = new ParserSibling(Map.of("name", "GLOBAL"), new TextScanner()) {
            @Override
            protected String escapedReferenceName(final String value, final Matcher matcher) {
                // A custom Matcher hook must still see complete candidates, with the original absolute offsets.
                assertEquals("{name}", value.substring(matcher.start(), matcher.end()));
                return super.escapedReferenceName(value, matcher);
            }
        };
        assertEquals("LOCAL +{name}+ ++{name}++ +++{name}+++ `+{name}+` \\{name}",
                sibling.earlyAttributeReplacement("{name} +{name}+ ++{name}++ +++{name}+++ `+{name}+` \\{name}", Map.of("name", "LOCAL")));
        assertEquals("+{name}+ GLOBAL", sibling.earlyAttributeReplacement("+{name}+ {name}", ignored -> null));
        assertEquals("\\+LOCAL+ x+LOCAL+y ++LOCAL", sibling.earlyAttributeReplacement("\\+{name}+ x+{name}+y ++{name}", Map.of("name", "LOCAL")));
    }

    @Test
    void passthroughsDoNotResolveAttributesLinksFormattingOrEscapes() {
        final var parser = new Parser(new Parser.Configuration().setGlobalAttributes(Map.of("name", "VALUE")));
        final var node = parser.parseBody("++{name} *bold* https://example.org \\{name}++", CONTEXT).children().get(0);
        assertEquals(new Paragraph(List.of(new Macro("pass", "{name} *bold* https://example.org \\{name}", Map.of("pass-subs", "specialcharacters"), true)), Map.of()), node);
        assertEquals("&lt;b&gt;&amp;{name}&lt;/b&gt;", render(parser, "+<b>&{name}</b>+"));
        assertEquals("<b>&{name}</b>", render(parser, "+++<b>&{name}</b>+++"));
        assertEquals("awordb", render(parser, "a++word++b"));
        assertEquals("<code>{name}</code>", render(parser, "`+{name}+`"));
        assertEquals("<code>VALUE</code>", render(parser, "`{name}`"));
    }

    @Test
    void explicitPassSubstitutionsRemainIndependentOfPlusAndEscapedReferences() {
        final var sibling = new ParserSibling(Map.of("name", "VALUE"), new TextScanner());
        // Deferral preserves a,q versus q,a; pass:a still renders VALUE below.
        assertEquals("pass:[{name}] pass:c[{name}] pass:a[{name}] pass:q[{name}]",
                sibling.earlyAttributeReplacement("pass:[{name}] pass:c[{name}] pass:a[{name}] pass:q[{name}]", Map.of()));
        final var parser = new Parser(new Parser.Configuration().setGlobalAttributes(Map.of("name", "VALUE")));
        assertEquals("<b>{name}</b>", render(parser, "pass:[<b>{name}</b>]"));
        assertEquals("&lt;b&gt;{name}&lt;/b&gt;", render(parser, "pass:c[<b>{name}</b>]"));
        assertEquals("VALUE", render(parser, "pass:a[{name}]"));
        assertEquals("{name}", render(parser, "\\{name}"));
        assertEquals("{name}", render(parser, "{name\\}"));
    }

    @Test
    void bareHashDefaultMatchesRubyAndOptInOnlyRemovesUnstyledMark() throws IOException {
        final var source = resource("inputs/bare-and-role-hashes/case.adoc");
        assertEquals(inline(capture("bare-and-role-hashes", "ruby-html5-fragment")), render(new Parser(), source));
        final var opted = configured("unstyled-hash-format", "unquoted");
        assertEquals("plain wide <span class=\"red\">word</span> <span class=\"red\">word</span> <span class=\"red\"><strong>bold</strong></span>", render(opted, source));
        // Python's dotted-role serialization is intentionally NOT adopted by the bare-hash policy.
        assertTrue(capture("bare-and-role-hashes", "python-html5-fragment").contains("<p>plain wide <span class=\"red\">"));
        assertEquals("<strong>bold</strong>", render(opted, "#*bold*#"));
        assertEquals("<span class=\"red\"><strong>bold</strong></span>", render(opted, "[red]#*bold*#"));
    }

    @Test
    void hashPolicyIsDocumentScopedAndDoesNotEnableOldQuotesOrAffectCode() {
        final var parser = new Parser();
        assertEquals("plain", render(parser, ":unstyled-hash-format: unquoted\n\n#plain#"));
        assertEquals("<mark>plain</mark>", render(parser, "#plain#"));
        final var configured = configured("unstyled-hash-format", "unquoted");
        assertEquals("<mark>plain</mark>", render(configured, ":unstyled-hash-format: mark\n\n#plain#"));
        assertEquals("plain", render(configured, "#plain#"));
        assertEquals("'word' <code>#plain#</code>", render(configured, "'word' `#plain#`"));
    }

    @Test
    void formerApostropheOptionHasNoEffectOnQuoteFamilies() throws IOException {
        final var source = resource("inputs/apostrophe-quote-families/case.adoc");
        final var expected = inline(capture("apostrophe-quote-families", "ruby-html5-fragment"));
        assertEquals(expected, render(new Parser(), source));
        assertEquals(expected, render(configured("legacy-apostrophe-quotes", "true"), source));
        assertEquals(expected, render(new Parser(), ":legacy-apostrophe-quotes: true\n\n" + source));
    }

    @Test
    void apostrophesStayLiteralEvenWithFormerOptionAndOtherFormattingIsUnchanged() {
        final var parser = new Parser();
        assertEquals("'word'", render(parser, ":legacy-apostrophe-quotes: true\n\n'word'"));
        assertEquals("'word'", render(parser, "'word'"));
        final var configured = configured("legacy-apostrophe-quotes", "true");
        assertEquals("'word'", render(configured, ":legacy-apostrophe-quotes: false\n\n'word'"));
        assertEquals("'word'", render(configured, "'word'"));
        assertEquals(new Text(List.of(), "'word'", Map.of()), configured.parseBody("'word'", CONTEXT).children().get(0));
        // Ruby applies normal replacements inside backticks; the plus-protected *bold* stays literal.
        assertEquals("<mark>word</mark> *bold* <code>can&rsquo;t</code>", render(configured, "#word# +*bold*+ `can't`"));
        assertEquals("<code>can&rsquo;t</code>", render(new Parser(), "`can't`"));
        assertInstanceOf(Code.class, parser.parseBody("`can't`", CONTEXT).children().get(0));
        assertEquals(new Text(List.of(), "'word'", Map.of()), parser.parseBody("'word'", CONTEXT).children().get(0));
    }

    @Test
    void literalPlusRunsAreNotEmptyPassthroughsAndPoliciesComposeWithoutLeaking() {
        assertEquals(new Text(List.of(), "+++++", Map.of()), new Parser().parseBody("+++++", CONTEXT).children().get(0));
        // Ruby's inline empty ++...++ extraction is distinct from a complete delimiter-like source line.
        assertEquals("+", render(new Parser(), "+++++"));
        final var parser = new Parser(new Parser.Configuration().setGlobalAttributes(Map.of(
                "legacy-apostrophe-quotes", "true", "unstyled-hash-format", "unquoted")));
        assertEquals("plain 'word' *bold*", render(parser, "#plain# 'word' +*bold*+"));
        assertEquals("<mark>plain</mark> 'word' *bold*", render(parser,
                ":legacy-apostrophe-quotes:\n:unstyled-hash-format: mark\n\n#plain# 'word' +*bold*+"));
        assertEquals("plain 'word' *bold*", render(parser, "#plain# 'word' +*bold*+"));
    }

    @Test
    void outsideCodeLinkPlusDelimitersAreRemovedLikeTheAdditionalRubyCapture() {
        assertEquals("See <a href=\"#id\">a[i].b</a> and <a href=\"#id\">a[i]</a> here.",
                render(new Parser(), "See link:#id[+a[i].b+] and link:#id[++a[i]++] here."));
    }

    private Parser configured(final String key, final String value) {
        return new Parser(new Parser.Configuration().setGlobalAttributes(Map.of(key, value)));
    }

    private String render(final Parser parser, final String source) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
        final int separator = source.lastIndexOf("\n\n");
        final int content = separator < 0 ? 0 : separator + 2;
        // Sentinels force a paragraph even for a single Macro/Code/Text model node in the existing renderer.
        renderer.visit(parser.parse(source.substring(0, content) + "BEGIN " + source.substring(content).stripTrailing() + " END", CONTEXT));
        final var value = inline(renderer.result());
        assertTrue(value.startsWith("BEGIN ") && value.endsWith(" END"), value);
        return value.substring(6, value.length() - 4);
    }

    // Compare paragraph inline content exactly. Wrappers, preambles and XHTML are not part of this grammar claim.
    private String inline(final String html) {
        final int start = html.indexOf("<p>");
        final int end = html.indexOf("</p>", start);
        assertTrue(start >= 0 && end >= 0, html);
        return html.substring(start + 3, end);
    }

    private String capture(final String id, final String profile) throws IOException {
        return resource("captures/" + id + "--" + profile + "/stdout.html");
    }

    private String resource(final String name) throws IOException {
        try (final var stream = getClass().getResourceAsStream("/conformance/python/" + name)) {
            if (stream == null) {
                throw new IOException(name);
            }
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}

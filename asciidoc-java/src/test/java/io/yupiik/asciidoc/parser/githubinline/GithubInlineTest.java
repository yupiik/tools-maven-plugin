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
package io.yupiik.asciidoc.parser.githubinline;

import io.yupiik.asciidoc.model.Anchor;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ruby 2.0.26 observations are retained in .yca/outputs/github-inline-substitution/capture.rb and its JSON output. */
class GithubInlineTest {
    private static final Parser.ParserContext CONTEXT = new Parser.ParserContext(null);

    @Test
    void unknownMacroTextIsOpaqueNotAnInventedAttributeList() {
        final var parser = new Parser();
        for (final var name : List.of("tooltip", "unregistered")) {
            for (final var content : List.of("a, b", "a, b = c, d", "\"a, b = c, d\"", "a\\] b", " c , d ")) {
                final var source = name + ":x[" + content + "]";
                assertEquals(new Macro(name, "x", Map.of("", content), true), single(parser, source));
                // Ruby leaves an unregistered macro as text; Java deliberately keeps a Macro for custom visitors.
                final var html = render(source);
                assertTrue(html.contains(source.replace("\"", "&quot;")), html);
                assertFalse(html.contains("opts="), html);
            }
        }
    }

    @Test
    void registeredRawContentIsAnExplicitEmptyByDefaultOptIn() {
        final var parser = new Parser(new Parser.Configuration().setGlobalAttributes(Map.of("inline-macro-raw-content", "auditraw, another")));
        final var cases = Map.of("a, b", "a, b", "a, b = c, d", "a, b = c, d", "\"a, b = c, d\"", "\"a, b = c, d\"",
                "a\\] b", "a] b", " c , d ", "c , d");
        for (final var entry : cases.entrySet()) {
            assertEquals(new Macro("auditraw", "x", Map.of("", entry.getValue()), true),
                    single(parser, "auditraw:x[" + entry.getKey() + "]"));
            assertEquals(new Macro("tooltip", "x", Map.of("", entry.getKey()), true),
                    single(parser, "tooltip:x[" + entry.getKey() + "]"), "an unrelated extension must not inherit RAW");
        }
        assertEquals(new Macro("another", "x", Map.of("", "a] b"), true), single(parser, "another:x[a\\] b]"));
        assertEquals(new Macro("auditraw", "x", Map.of(), true), single(parser, "auditraw:x[]"));
    }

    @Test
    void rawConfigurationDoesNotLeakAcrossDocumentsAndCanBeDisabled() {
        final var parser = new Parser();
        assertEquals(new Macro("auditraw", "x", Map.of("", "a] b"), true),
                single(parser, ":inline-macro-raw-content: auditraw\n\nauditraw:x[a\\] b]"));
        assertEquals(new Macro("auditraw", "x", Map.of("", "a\\] b"), true), single(parser, "auditraw:x[a\\] b]"));
        final var configured = new Parser(new Parser.Configuration().setGlobalAttributes(Map.of("inline-macro-raw-content", "auditraw")));
        assertEquals(new Macro("auditraw", "x", Map.of("", "a\\] b"), true),
                single(configured, ":inline-macro-raw-content:\n\nauditraw:x[a\\] b]"));
        assertEquals(new Macro("auditraw", "x", Map.of("", "a] b"), true), single(configured, "auditraw:x[a\\] b]"));
    }

    @Test
    void actualAttributeListsStillSupportCommasEqualsAndQuotes() {
        final var parser = new Parser();
        final var image = assertInstanceOf(Macro.class, single(parser, "image:a.png[\"a, b\",title=\"a=b\",role=r]"));
        assertEquals("a, b", image.options().get(""));
        assertEquals("a=b", image.options().get("title"));
        assertEquals("r", image.options().get("role"));
        final var link = assertInstanceOf(Link.class, single(parser, "link:https://example.org[\"a, b = c, d\",role=r]"));
        assertEquals("r", link.options().get("role"));
        assertEquals("a, b = c, d", assertInstanceOf(Text.class, link.label()).value());
        final var toc = assertInstanceOf(Macro.class, single(parser, "toc::[levels=3]"));
        assertEquals(Map.of("levels", "3"), toc.options());
    }

    @Test
    void roleSpanOwnsItsOptionsInsteadOfPassingThemToTheIcon() {
        final var children = new Parser().parseBody("[.mr-2.category-release]#icon:fas fa-gift[]#, after", CONTEXT).children();
        final var paragraph = assertInstanceOf(Paragraph.class, children.get(0));
        final var span = assertInstanceOf(Paragraph.class, paragraph.children().get(0));
        assertEquals("mr-2 category-release", span.options().get("role"));
        assertTrue(span.options().containsKey("MARK"));
        assertEquals(new Macro("icon", "fas fa-gift", Map.of(), true), span.children().get(0));
        assertTrue(render("[.mr-2.category-release]#icon:fas fa-gift[]#, after").contains(
                "<span class=\"mr-2 category-release\"><span class=\"icon\">[fas fa gift&#93;</span></span>, after"));
    }

    @Test
    void caretLinkShorthandSetsWindowButExplicitWindowWins() {
        for (final var prefix : List.of("https://example.org", "link:https://example.org")) {
            final var link = assertInstanceOf(Link.class, single(new Parser(), prefix + "[Example^]"));
            assertEquals("_blank", link.options().get("window"));
            assertEquals("Example", assertInstanceOf(Text.class, link.label()).value());
            assertTrue(render(prefix + "[Example^]").contains("target=\"_blank\" rel=\"noopener\">Example</a>"));
            final var explicit = assertInstanceOf(Link.class, single(new Parser(), prefix + "[Example^,window=other]"));
            assertEquals("other", explicit.options().get("window"));
            assertEquals("Example", assertInstanceOf(Text.class, explicit.label()).value());
            assertFalse(render(prefix + "[Example]").contains("target="));
        }
    }

    @Test
    void escapedAttributeReferenceInAngleXrefLosesOnlyItsBackslash() {
        assertEquals(new Paragraph(List.of(new Anchor("{name}", "")), Map.of()), single(new Parser(), ":name: resolved\n\n<<\\{name}>>"));
        assertTrue(render(":name: resolved\n\n<<\\{name}>>").contains("href=\"#{name}\">[{name}]</a>"));
    }

    @Test
    void doubleAngleUrlIsNotAnInternalXref() {
        final var paragraph = assertInstanceOf(Paragraph.class, single(new Parser(), "<<https://example.org>>"));
        assertEquals("<", assertInstanceOf(Text.class, paragraph.children().get(0)).value());
        assertEquals("https://example.org", assertInstanceOf(Link.class, paragraph.children().get(1)).url());
        assertEquals(">", assertInstanceOf(Text.class, paragraph.children().get(2)).value());
        assertFalse(render("<<https://example.org>>").contains("href=\"#https:"));
    }

    @Test
    void unknownReferencesAndNestedLiteralBracesRemainVisibleByDefault() {
        assertTrue(render("{{unknown}} {{{unknown}}} {unknown}").contains("{{unknown}} {{{unknown}}} {unknown}"));
    }

    @Test
    void sourceStreamPublishesRetainedIdentityAndPhysicalRawLine() {
        final var events = new IdentityHashMap<Element, SourceSpan>();
        final var raw = "tooltip:x[a, b = c, d]";
        final var document = new Parser().parse("= Title\n\n" + raw + "\n", new Parser.ParserContext(null, events::put));
        final var retained = document.body().children().get(0);
        assertEquals(new SourceSpan(null, 3, 3, raw), events.get(retained));
        assertEquals(new Macro("tooltip", "x", Map.of("", "a, b = c, d"), true), retained);
    }

    @Test
    void includedRawMacroKeepsPhysicalOriginAndResolvesOnlyOnce() {
        final var events = new IdentityHashMap<Element, SourceSpan>();
        final var calls = new ArrayList<String>();
        final var path = Path.of("virtual", "inline.adoc");
        final var raw = "auditraw:x[a\\] b, c = d]";
        final RelativeContentResolver resolver = (parent, ref, charset) -> {
            calls.add(ref);
            return Optional.of(new RelativeContentResolver.Resolved(path, List.of(raw)));
        };
        final var document = new Parser().parse("= Title\n:inline-macro-raw-content: auditraw\n\ninclude::inline.adoc[]\n",
                new Parser.ParserContext(resolver, events::put));
        assertEquals(List.of("inline.adoc"), calls);
        assertEquals(List.of(new Macro("auditraw", "x", Map.of("", "a] b, c = d"), true)), document.body().children());
        assertEquals(new SourceSpan(path, 1, 1, raw), events.get(document.body().children().get(0)));
    }

    private Element single(final Parser parser, final String source) {
        final var children = parser.parseBody(source, CONTEXT).children();
        assertEquals(1, children.size());
        return children.get(0);
    }

    private String render(final String source) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(new Parser().parse(source, CONTEXT));
        return renderer.result();
    }
}

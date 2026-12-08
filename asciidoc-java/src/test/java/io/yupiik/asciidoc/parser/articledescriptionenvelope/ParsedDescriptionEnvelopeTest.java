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
package io.yupiik.asciidoc.parser.articledescriptionenvelope;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.DescriptionList;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ParsedDescriptionEnvelopeTest {
    private static final Pattern TAG_GAP = Pattern.compile(">\\s+<");
    private static final Parser.ParserContext CONTEXT = new Parser.ParserContext((ref, charset) -> Optional.empty());

    // Executed with Ruby Asciidoctor 2.0.26 before implementation. Only inter-tag whitespace is ignored.
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void principalAndAttachedParagraphsHaveDistinctEnvelopes(final Parser.SyntaxProfile profile) {
        final var parser = parser(profile);
        for (final var style : List.of("", "horizontal", "qanda")) {
            final var prefix = style.isEmpty() ? "" : "[" + style + "]\n";
            assertEquals(envelope(style, "<p>Description with <code>code</code>.</p>"),
                    compact(html(parser.parse(prefix + "term::\n  Description with `code`.\n", CONTEXT))));
            assertEquals(envelope(style, "<p>First.</p><div class=\"paragraph\"><p>Second paragraph.</p></div>"),
                    compact(html(parser.parse(prefix + "term:: First.\n+\nSecond paragraph.\n", CONTEXT))));
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void attachedListingKeepsItsBlockWrapper(final Parser.SyntaxProfile profile) {
        assertEquals(envelope("", "<p>First.</p><div class=\"listingblock\"><div class=\"content\"><pre>code</pre></div></div>"),
                compact(html(parser(profile).parse("term:: First.\n+\n----\ncode\n----\n", CONTEXT))));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void groupedTermsAndSimpleTextStayDirect(final Parser.SyntaxProfile profile) {
        final var parser = parser(profile);
        assertEquals(envelope("", "<p>Description.</p>"), compact(html(parser.parse("term:: Description.\n", CONTEXT))));
        assertEquals("<div class=\"dlist\"><dl><dt class=\"hdlist1\">first</dt><dt class=\"hdlist1\">second</dt>" +
                        "<dd><p>Description with <code>code</code>.</p></dd></dl></div>",
                compact(html(parser.parse("first::\nsecond:: Description with `code`.\n", CONTEXT))));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void sourceCallbacksKeepTheActualPrincipalIdentity(final Parser.SyntaxProfile profile) {
        final var events = new IdentityHashMap<Element, SourceSpan>();
        final var document = parser(profile).parse("term::\n  Description with `code`.\n",
                new Parser.ParserContext((ref, charset) -> Optional.empty(), events::put));
        final var list = assertInstanceOf(DescriptionList.class, document.body().children().get(0));
        final var principal = assertInstanceOf(Paragraph.class, list.children().values().iterator().next());
        assertNotNull(events.get(principal));
        assertEquals("Description with `code`.", events.get(principal).source());
        assertEquals(envelope("", "<p>Description with <code>code</code>.</p>"), compact(html(document)));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void nestedDescriptionsStayOutsideThePrincipalParagraph(final Parser.SyntaxProfile profile) {
        for (final var principal : List.of("Parent.", "Parent with `code`.")) {
            final var rendered = principal.contains("`") ? "Parent with <code>code</code>." : principal;
            assertEquals(envelope("", "<p>" + rendered + "</p>" +
                            "<div class=\"dlist\"><dl><dt class=\"hdlist1\">child</dt><dd><p>Child.</p></dd></dl></div>"),
                    compact(html(parser(profile).parse("term:: " + principal + "\nchild::: Child.\n", CONTEXT))));
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void attachedOnlyParagraphDoesNotAcquirePrincipalProvenance(final Parser.SyntaxProfile profile) {
        for (final var style : List.of("", "horizontal")) {
            final var prefix = style.isEmpty() ? "" : "[" + style + "]\n";
            final var document = parser(profile).parse(prefix + "term::\n+\nSecond paragraph.\n", CONTEXT);
            final var list = assertInstanceOf(DescriptionList.class, document.body().children().get(0));
            assertTrue(ParsingOptions.descriptionPrincipals(list.options()).isEmpty());
        }
    }

    @Test
    void manualParagraphAndPlainMapCopyDoNotAcquireParsedOrigin() {
        final var parsed = new Parser().parse("term:: Description with `code`.\n", CONTEXT);
        final var list = assertInstanceOf(DescriptionList.class, parsed.body().children().get(0));
        final var principal = assertInstanceOf(Paragraph.class, list.children().values().iterator().next());
        final var manual = new Paragraph(principal.children(), Map.copyOf(principal.options()));
        assertEquals(principal, manual); // Public model and Map equality are unchanged.
        assertEquals(principal.options().hashCode(), manual.options().hashCode());
        assertEquals(Map.of(), principal.options());
        assertEquals(principal.options(), Map.of());
        assertTrue(ParsingOptions.descriptionPrincipals(Map.copyOf(list.options())).isEmpty());
        assertEquals(envelope("", "<div class=\"paragraph\"><p>Description with <code>code</code>.</p></div>"),
                compact(html(new Document(parsed.header(), new Body(List.of(
                        new DescriptionList(list.children(), Map.copyOf(list.options()))))))));
        assertEquals(envelope("", "<div class=\"paragraph\"><p>Description with <code>code</code>.</p></div>"),
                compact(html(new Document(parsed.header(), new Body(List.of(
                        new DescriptionList(Map.of(text("term"), manual), Map.of())))))));
        assertEquals(envelope("", "<p>Description.</p>"), compact(html(new Document(parsed.header(), new Body(List.of(
                new DescriptionList(Map.of(text("term"), text("Description.")), Map.of())))))));
    }

    @Test
    void typedOriginSurvivesOptionsProjectionWithoutBecomingAnEntry() {
        final var principal = new ParsingOptions.DescriptionPrincipal(new Paragraph(List.of(text("Description.")), Map.of()), 1);
        final var options = ParsingOptions.retainDescriptionPrincipals(Map.of("role", "answer"), List.of(principal));
        for (final var projected : List.of(ParsingOptions.project(Map.of("role", "answer"), options),
                ParsingOptions.merge(options, Map.of("id", "answer")), ParsingOptions.retain(options, null))) {
            assertEquals(List.of(principal), ParsingOptions.descriptionPrincipals(projected));
        }
        assertEquals(Map.of("role", "answer"), options);
        assertTrue(ParsingOptions.descriptionPrincipals(Map.copyOf(options)).isEmpty());
    }

    private Parser parser(final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile));
    }

    private Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private String compact(final String html) {
        return TAG_GAP.matcher(html.strip()).replaceAll("><");
    }

    private String envelope(final String style, final String description) {
        return switch (style) {
            case "horizontal" -> "<div class=\"hdlist\"><table><tr><td class=\"hdlist1\">term</td><td class=\"hdlist2\">" +
                    description + "</td></tr></table></div>";
            case "qanda" -> "<div class=\"qlist qanda\"><ol><li><p><em>term</em></p>" + description + "</li></ol></div>";
            default -> "<div class=\"dlist\"><dl><dt class=\"hdlist1\">term</dt><dd>" + description + "</dd></dl></div>";
        };
    }
}

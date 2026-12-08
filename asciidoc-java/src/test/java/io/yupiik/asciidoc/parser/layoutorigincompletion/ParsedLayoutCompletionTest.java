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
package io.yupiik.asciidoc.parser.layoutorigincompletion;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.PassthroughBlock;
import io.yupiik.asciidoc.model.Quote;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.substitution.SelectedFieldProgram;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;

import static org.junit.jupiter.api.Assertions.*;

class ParsedLayoutCompletionTest {
    @Test
    void allChannelsAreIndependentOfTheFullMapAndRecordContracts() {
        final var mutable = new HashMap<>(Map.of("title", "same", "role", "custom"));
        final var body = body("body");
        final var field = new SelectedFieldProgram("{counter:seq}", 0);
        final var options = ParsingOptions.retainLayout(NormalSubstitutionProgram.retainField(
                NormalSubstitutionProgram.retain(mutable, body), "title", field), ParsingOptions.Layout.QUOTE);
        mutable.put("role", "changed");
        final var ordinary = Map.of("title", "same", "role", "custom");
        assertEquals(ordinary, options);
        assertEquals(options, ordinary);
        assertEquals(ordinary.hashCode(), options.hashCode());
        assertEquals(ordinary.entrySet(), options.entrySet());
        assertEquals(ordinary.keySet(), options.keySet());
        assertEquals(Set.copyOf(ordinary.values()), Set.copyOf(options.values()));
        assertEquals(new Quote(List.of(), ordinary), new Quote(List.of(), options));
        assertEquals(new Quote(List.of(), ordinary).hashCode(), new Quote(List.of(), options).hashCode());
        assertThrows(UnsupportedOperationException.class, () -> options.put("x", "y"));
        assertThrows(UnsupportedOperationException.class, () -> options.entrySet().iterator().next().setValue("x"));
        assertChannels(options, body, field, ParsingOptions.Layout.QUOTE);
        assertChannels(NormalSubstitutionProgram.project(new HashMap<>(options), options), body, field, ParsingOptions.Layout.QUOTE);
        assertChannels(NormalSubstitutionProgram.merge(options, Map.of("id", "a")), body, field, ParsingOptions.Layout.QUOTE);
        final var copy = new HashMap<>(options);
        assertNull(ParsingOptions.layout(copy));
        assertNull(NormalSubstitutionProgram.from(copy));
        assertNull(NormalSubstitutionProgram.fieldFrom(copy, "title"));
        assertEquals(ordinary, copy);
    }

    @Test
    void equalVisibleValuesUseSourcePrecedenceForEveryChannel() {
        final var aBody = body("a");
        final var bBody = body("b");
        final var aField = new SelectedFieldProgram("a", 0);
        final var bField = new SelectedFieldProgram("b", 0);
        final var a = ParsingOptions.retainLayout(NormalSubstitutionProgram.retainField(
                NormalSubstitutionProgram.retain(Map.of("title", "same"), aBody), "title", aField), ParsingOptions.Layout.QUOTE);
        final var b = ParsingOptions.retainLayout(NormalSubstitutionProgram.retainField(
                NormalSubstitutionProgram.retain(Map.of("title", "same"), bBody), "title", bField), ParsingOptions.Layout.VERSE);
        assertEquals(a, b);
        assertChannels(NormalSubstitutionProgram.merge(a, b), aBody, aField, ParsingOptions.Layout.QUOTE);
        assertChannels(NormalSubstitutionProgram.merge(b, a), bBody, bField, ParsingOptions.Layout.VERSE);
        assertChannels(NormalSubstitutionProgram.project(a, b), bBody, bField, ParsingOptions.Layout.VERSE);
        assertChannels(NormalSubstitutionProgram.project(a, b, Set.of()), bBody, aField, ParsingOptions.Layout.VERSE);
        assertNull(NormalSubstitutionProgram.fieldFrom(NormalSubstitutionProgram.merge(Map.of("title", "same"), a), "title"));
        assertNull(NormalSubstitutionProgram.fieldFrom(NormalSubstitutionProgram.project(Map.of(), a), "title"));
        assertSame(a, NormalSubstitutionProgram.merge(a, null));
        assertSame(a, NormalSubstitutionProgram.merge(null, a));
    }

    @Test
    void explicitUnsetSurvivesSnapshotsAndExecutionsWithoutBecomingAnEntry() {
        final var attributes = AttributeEnvironment.copyOf(Map.of("name", "old"));
        attributes.remove("name");
        final var options = AttributeEnvironment.projectUnset(Map.of("title", "t"), attributes, "name");
        final var body = new NormalSubstitutionProgram("{name}", attributes, Map.of("name", "default"),
                List.of(), new TextScanner(),
                        new InlineLeafParser(), false, options);
        final var retained = ParsingOptions.retainLayout(NormalSubstitutionProgram.retain(options, body), ParsingOptions.Layout.QUOTE);
        attributes.put("name", "later");
        assertNull(body.attribute("name", key -> "fallback"));
        assertTrue(ParsingOptions.isExplicitlyUnset(retained, "name"));
        assertTrue(ParsingOptions.isExplicitlyUnset(NormalSubstitutionProgram.project(Map.of("title", "t"), retained), "name"));
        assertTrue(ParsingOptions.isExplicitlyUnset(NormalSubstitutionProgram.merge(retained, Map.of("id", "i")), "name"));
        assertFalse(ParsingOptions.isExplicitlyUnset(new HashMap<>(retained), "name"));
        assertEquals(Map.of("title", "t"), retained);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void onlyNativeParsedOwnersReceiveLayoutAndReuseDoesNotLeak(final Parser.SyntaxProfile profile) {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        for (int i = 0; i < 2; i++) {
            final var quote = (Quote) parser.parse("____\nquoted\n____", new Parser.ParserContext(null)).body().children().get(0);
            assertEquals(Map.of(), quote.options());
            assertEquals(ParsingOptions.Layout.QUOTE, ParsingOptions.layout(quote.options()));
            assertEquals(new Quote(quote.children(), Map.of()), quote);
            assertNull(ParsingOptions.layout(new Quote(quote.children(), Map.of()).options()));
            final var verse = (Quote) parser.parse("[verse]\n____\none\ntwo\n____", new Parser.ParserContext(null)).body().children().get(0);
            assertEquals(ParsingOptions.Layout.VERSE, ParsingOptions.layout(verse.options()));
            // Existing OptionsParser normalization is unchanged by the layout carrier.
            assertEquals(Map.of("role", "verseblock"), verse.options());
            final var custom = (Quote) parser.parse("[quote.custom]\n____\nquoted\n____", new Parser.ParserContext(null)).body().children().get(0);
            assertEquals("quoteblock custom", custom.options().get("role"));
            assertEquals(ParsingOptions.Layout.QUOTE, ParsingOptions.layout(custom.options()));
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void parsedPassRetainsAnExecutableEmptyDefaultBody(final Parser.SyntaxProfile profile) {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        final var pass = (PassthroughBlock) parser.parse("++++\n<i>raw</i>\n++++", new Parser.ParserContext(null)).body().children().get(0);
        final var program = NormalSubstitutionProgram.from(pass.options());
        assertNotNull(program);
        assertTrue(program.families().isEmpty());
        assertEquals(List.of(new NormalSubstitutionProgram.Source("<i>raw</i>")), program.execute(key -> null, false));
        assertEquals(new PassthroughBlock(pass.value(), Map.of()), pass);
        assertNull(NormalSubstitutionProgram.from(new PassthroughBlock(pass.value(), Map.of()).options()));
        assertNull(ParsingOptions.layout(pass.options()));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void sourceCallbacksKeepTheActualParsedIdentitiesAcrossRenderAndReuse(final Parser.SyntaxProfile profile) {
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile));
        final var source = "____\nquoted\n____";
        final var callbacks = new IdentityHashMap<Element, SourceSpan>();
        final var document = parser.parse(source, new Parser.ParserContext(null, callbacks::put));
        final var quote = (Quote) document.body().children().get(0);
        assertNotNull(callbacks.get(quote));
        assertEquals(source, callbacks.get(quote).source());
        final var count = callbacks.size();
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visit(document);
        final var first = renderer.result();
        renderer.visit(document);
        assertEquals(first + first, renderer.result());
        assertEquals(count, callbacks.size());
        final var fresh = new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(source, new Parser.ParserContext(null));
        assertEquals(fresh, document);
        assertEquals(document, parser.parse(source, new Parser.ParserContext(null)));
        assertSame(quote, callbacks.keySet().stream().filter(e -> e == quote).findFirst().orElseThrow());
    }

    @Test
    void manualQuoteAndPassKeepTheirOldFraming() {
        final var quote = new AsciidoctorLikeHtmlRenderer();
        quote.visitQuote(new Quote(List.of(), Map.of()));
        assertEquals(" <div>\n  <blockquote>\n</blockquote>\n </div>\n", quote.result());
        final var pass = new AsciidoctorLikeHtmlRenderer();
        pass.visitPassthroughBlock(new PassthroughBlock("raw", Map.of()));
        assertEquals("\nraw\n", pass.result());
    }

    private NormalSubstitutionProgram body(final String source) {
        return new NormalSubstitutionProgram(source, Map.of(), Map.of(), List.of(), new TextScanner(),
                new InlineLeafParser(), false, Map.of());
    }

    private void assertChannels(final Map<String, String> options, final NormalSubstitutionProgram body,
                                final SelectedFieldProgram field, final ParsingOptions.Layout layout) {
        assertSame(body, NormalSubstitutionProgram.from(options));
        assertSame(field, NormalSubstitutionProgram.fieldFrom(options, "title"));
        assertSame(layout, ParsingOptions.layout(options));
    }
}

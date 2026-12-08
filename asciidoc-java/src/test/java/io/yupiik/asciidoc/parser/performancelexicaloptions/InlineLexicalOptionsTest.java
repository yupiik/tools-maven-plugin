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
package io.yupiik.asciidoc.parser.performancelexicaloptions;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.MacroFields;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.ParserRegistry;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.inline.InlineParser;
import io.yupiik.asciidoc.parser.internal.IncludeConfiguration;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.PassthroughPolicy;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.substitution.SelectedFieldProgram;
import io.yupiik.asciidoc.parser.substitution.SubstitutionParser;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class InlineLexicalOptionsTest {
    private static InlineParser parser(final TextScanner scanner, final ParserRegistry registry) {
        return new InlineParser(scanner, new ParserSibling(Map.of(), scanner), new OptionsParser(scanner),
                new IncludeConfiguration(Map.of()), Map.of(), ignored -> { }, null, null, false, registry);
    }

    private static InlineParser parser() {
        return parser(new TextScanner(), new ParserRegistry.Builder().snapshot());
    }

    private static List<Element> normal(final InlineParser parser, final String source) {
        return parser.parseNormalStaged(ParsingContext.lexical(source, Map.of()), SubstitutionParser.normalBlockFamilies(null));
    }

    private static Code code(final InlineParser parser, final String source) {
        return assertInstanceOf(Code.class, normal(parser, source).get(0));
    }

    private static InlineParser injecting(final AtomicReference<Map<String, String>> options) {
        final var registry = new ParserRegistry.Builder();
        registry.inline("injected", InlineStage.MACROS, Precedence.BEFORE_BUILTINS, () -> input ->
                input.text().toString().startsWith("@") ? ParseAttempt.match(1,
                        ignored -> List.of(new Macro("stem", "value", options.get(), true))) : ParseAttempt.decline());
        return parser(new TextScanner(), registry.snapshot());
    }

    private static Map<String, String> emitted(final InlineParser parser) {
        return assertInstanceOf(Macro.class, parser.parseFamily(ParsingContext.lexical("@", Map.of()),
                Family.MACROS, PassthroughPolicy.LITERAL).get(0)).options();
    }

    @Test
    @Tag("lexical-options-reuse")
    void ownerReusesOnlyItsImmutableEntriesOnlyEmptySnapshot() {
        final var first = parser();
        final var second = parser();
        final var options = code(first, "`plain`").options();
        assertSame(options, code(first, "``other``").options());
        assertSame(options, assertInstanceOf(Code.class, first.parseFamily(ParsingContext.lexical("`family`", Map.of()),
                Family.QUOTES, PassthroughPolicy.LITERAL).get(0)).options());
        assertNotSame(options, code(second, "`plain`").options());
        assertSame(first.lexicalOwner(), ParsingOptions.lexical(options));
        assertSame(second.lexicalOwner(), ParsingOptions.lexical(code(second, "`plain`").options()));
        assertEquals(Map.of(), options);
        assertEquals(Map.of().hashCode(), options.hashCode());
        assertThrows(UnsupportedOperationException.class, () -> options.put("role", "changed"));
        assertTrue(code(first, "`still plain`").options().isEmpty());
    }

    @Test
    void parserOwnersRemainIsolatedAndUseFutureInvocationAttributesAndCallbacks() {
        final var seen = new ArrayList<String>();
        final var registry = new ParserRegistry.Builder();
        registry.inline("future", InlineStage.QUOTES, Precedence.BEFORE_BUILTINS, () -> input -> {
            seen.add(input.text().toString());
            return input.text().toString().equals("future") ? ParseAttempt.match(6,
                    ignored -> List.of(new Text(List.of(Text.Style.BOLD), "custom", Map.of()))) : ParseAttempt.decline();
        });
        final var custom = parser(new TextScanner(), registry.snapshot());
        final var ordinary = parser();
        final var retained = code(custom, "`plain`").options();
        final var grammar = ParsingOptions.lexical(retained);
        assertSame(custom.lexicalOwner(), grammar);
        assertNotSame(ordinary.lexicalOwner(), grammar);
        seen.clear();
        assertEquals(List.of(new Text(List.of(Text.Style.BOLD), "custom", Map.of())),
                grammar.parse("future", Family.QUOTES, Map.of(), PassthroughPolicy.LITERAL));
        assertEquals(List.of("future"), seen);
        assertEquals(List.of(new Text(List.of(), "future", Map.of())),
                ordinary.lexicalOwner().parse("future", Family.QUOTES, Map.of(), PassthroughPolicy.LITERAL));
        for (final var value : List.of("first", "second")) {
            final var image = assertInstanceOf(Macro.class, grammar.parse("image:icon.png[]", Family.MACROS,
                    Map.of("imagesdir", value), PassthroughPolicy.LITERAL).get(0));
            assertEquals(value, image.options().get("imagesdir"));
        }
        assertTrue(retained.isEmpty());
    }

    @Test
    void plainMutableInputsAreDetachedAndNonemptyOptionsStillSnapshot() {
        final var mutable = new HashMap<String, String>();
        final var source = new AtomicReference<Map<String, String>>(mutable);
        final var parser = injecting(source);
        final var empty = emitted(parser);
        mutable.put("role", "first");
        assertTrue(empty.isEmpty());
        assertEquals(Map.of("role", "first"), emitted(parser));
        final var nonempty = emitted(parser);
        mutable.put("role", "second");
        assertEquals(Map.of("role", "first"), nonempty);
        assertEquals(Map.of("role", "second"), emitted(parser));
        mutable.clear();
        assertTrue(emitted(parser).isEmpty());
        assertSame(parser.lexicalOwner(), ParsingOptions.lexical(empty));
        assertThrows(UnsupportedOperationException.class, () -> empty.put("x", "y"));
    }

    @Test
    void visiblyEmptyTypedOptionsPreserveEveryRetainedChannel() {
        final var owner = parser();
        final var body = new NormalSubstitutionProgram("body", Map.of(), Map.of(), List.of(Family.QUOTES),
                new TextScanner(), owner.lexicalOwner(), false, Map.of());
        final var field = new SelectedFieldProgram("field", 0);
        final var label = new Text(List.of(), "label", Map.of());
        final var source = new InlineSource("origin", List.of(new InlineSource.OpaqueRange(2, 2, 0)));
        final var anchor = new ParsingOptions.AnchorField(source, 0, 6, body, List.of(), List.of());
        final var list = new ParsingOptions.OptionList(source, Map.of(), body, List.of());
        final var removals = AttributeEnvironment.copyOf(Map.of("removed", "value"));
        removals.remove("removed");
        Map<String, String> typed = ParsingOptions.retain(Map.of(), body);
        typed = ParsingOptions.retainField(typed, "title", field);
        typed = ParsingOptions.retainLayout(typed, ParsingOptions.Layout.VERSE);
        typed = ParsingOptions.retainInlineField(typed, "label", label);
        typed = ParsingOptions.retainAnchorSyntax(typed, ParsingOptions.AnchorSyntax.BIBLIOGRAPHY);
        typed = ParsingOptions.retainAnchorField(typed, anchor);
        typed = ParsingOptions.retainOptionList(typed, list);
        typed = ParsingOptions.retainSectionNumbering(typed, new ParsingOptions.SectionNumbering(true, 3));
        typed = ParsingOptions.retainDescriptionPrincipals(typed, List.of(new ParsingOptions.DescriptionPrincipal(label, 1)));
        typed = MacroFields.attach(typed, List.of(new MacroFields.Field("value", MacroFields.Mode.RAW, "test", label, body, List.of())));
        typed = ParsingOptions.project(typed, removals, Set.of());
        assertTrue(typed.isEmpty());
        final var original = typed;
        final var input = new AtomicReference<>(typed);
        final var parser = injecting(input);
        final var result = emitted(parser);
        assertEquals(Map.of(), result);
        assertSame(parser.lexicalOwner(), ParsingOptions.lexical(result));
        assertSame(body, ParsingOptions.from(result));
        assertSame(field, ParsingOptions.fieldFrom(result, "title"));
        assertEquals(ParsingOptions.Layout.VERSE, ParsingOptions.layout(result));
        assertSame(ParsingOptions.inlineField(original), ParsingOptions.inlineField(result));
        assertEquals(ParsingOptions.AnchorSyntax.BIBLIOGRAPHY, ParsingOptions.anchorSyntax(result));
        assertSame(ParsingOptions.anchorField(original), ParsingOptions.anchorField(result));
        assertSame(ParsingOptions.optionList(original), ParsingOptions.optionList(result));
        assertSame(MacroFields.from(original), MacroFields.from(result));
        assertEquals(ParsingOptions.sectionNumbering(original), ParsingOptions.sectionNumbering(result));
        assertEquals(ParsingOptions.descriptionPrincipals(original), ParsingOptions.descriptionPrincipals(result));
        assertTrue(ParsingOptions.isExplicitlyUnset(result, "removed"));
        assertFalse(ParsingOptions.physicalLineBoundaries(result));
        input.set(ParsingOptions.bindLexical(original, parser.lexicalOwner()));
        assertSame(input.get(), emitted(parser));
        input.set(ParsingOptions.withPhysicalLineBoundaries(input.get()));
        assertTrue(ParsingOptions.physicalLineBoundaries(input.get()));
        final var rebound = emitted(parser);
        assertFalse(ParsingOptions.physicalLineBoundaries(rebound));
        assertSame(body, ParsingOptions.from(rebound));
        assertSame(parser.lexicalOwner(), ParsingOptions.lexical(rebound));
    }

    @Test
    void emptyAttributeEnvironmentRetainsUnsetSnapshotEvenWithoutParsingOptionsFacade() {
        final var environment = AttributeEnvironment.copyOf(Map.of("removed", "old"));
        environment.remove("removed");
        assertTrue(environment.isEmpty());
        final var parser = injecting(new AtomicReference<>(environment));
        final var result = emitted(parser);
        assertTrue(ParsingOptions.isExplicitlyUnset(result, "removed"));
        environment.put("removed", "new");
        assertTrue(ParsingOptions.isExplicitlyUnset(result, "removed"));
        assertTrue(result.isEmpty());
    }

    @Test
    void typedLexicalOnlyEmptyInputIsReboundToProducingOwner() {
        final var other = parser();
        final var input = new AtomicReference<>(ParsingOptions.bindLexical(Map.of(), other.lexicalOwner()));
        final var parser = injecting(input);
        final var result = emitted(parser);
        assertSame(parser.lexicalOwner(), ParsingOptions.lexical(result));
        assertSame(other.lexicalOwner(), ParsingOptions.lexical(input.get()));
        assertNotSame(input.get(), result);
    }

    @Test
    void allSixSchemesKeepUrlSelectionAndEarliestMatch() {
        final var parser = parser();
        for (final var scheme : List.of("http://", "https://", "ftp://", "ftps://", "irc://", "file://")) {
            final var url = scheme + "example.test/path";
            for (final var subs : List.of("normal", "macros")) {
                final var elements = subs.equals("normal") ? normal(parser, "before " + url + " after") :
                        parser.parseFamily(ParsingContext.lexical("before " + url + " after", Map.of()), Family.MACROS, PassthroughPolicy.LITERAL);
                assertEquals(List.of(new Text(List.of(), "before ", Map.of()), new Link(url, new Text(List.of(), url, Map.of("nowrap", "true")), Map.of()),
                        new Text(List.of(), " after", Map.of())), elements, scheme + subs);
            }
        }
        final var links = normal(parser, "file://first.test https://second.test ftp://third.test").stream()
                .filter(Link.class::isInstance).map(Link.class::cast).map(Link::url).toList();
        assertEquals(List.of("file://first.test", "https://second.test", "ftp://third.test"), links);
    }

    @Test
    void nonUrlColonSlashInputsAndLaterSearchOffsetsStayLiteral() {
        final var parser = parser();
        for (final var text : List.of("name:value", "path/to/file", "http:/example.test", "http:example.test", ":/ /: //",
                "unknown://example.test", "prefix: suffix/", "https//example.test", "HTTP://example.test")) {
            assertEquals(List.of(new Text(List.of(), text, Map.of())), normal(parser, text), text);
        }
        assertEquals(List.of(new Link("https://example.test", new Text(List.of(), "https://example.test", Map.of("nowrap", "true")), Map.of()),
                new Text(List.of(), " trailing: slash/", Map.of())), normal(parser, "https://example.test trailing: slash/"));
    }

    @Test
    void selectedBareLinksKeepWordBoundaryAndEmailMailtoOrder() {
        final var parser = parser();
        final var text = "xhttp://skip.test :ftp://skip.test \\irc://skip.test file://keep.test a@example.test mailto:b@example.test[B]";
        final var result = parser.parseFamily(ParsingContext.lexical(text, Map.of()), Family.MACROS, PassthroughPolicy.LITERAL);
        final var urls = result.stream().filter(Link.class::isInstance).map(Link.class::cast).map(Link::url).toList();
        assertEquals(List.of("file://keep.test", "mailto:a@example.test", "mailto:b@example.test"), urls);
    }

    @Test
    void decliningExtensionsAndCustomScannerStillObserveNonUrlsAndCodeChildren() {
        final var calls = new ArrayList<String>();
        final var scans = new ArrayList<String>();
        final var registry = new ParserRegistry.Builder();
        for (final var precedence : Precedence.values()) {
            registry.inline(precedence.name(), InlineStage.QUOTES, precedence, () -> input -> {
                calls.add(precedence + ":" + input.text());
                return ParseAttempt.decline();
            });
        }
        final var scanner = new TextScanner() {
            @Override
            public PassthroughMatcher passthroughMatcher(final String line) {
                scans.add(line);
                return super.passthroughMatcher(line);
            }
        };
        final var parser = parser(scanner, registry.snapshot());
        assertEquals(new Code("abc", Map.of(), true, List.of()), code(parser, "`abc`"));
        assertTrue(scans.contains("abc"));
        assertTrue(calls.contains("BEFORE_BUILTINS:abc"));
        assertTrue(calls.contains("AFTER_BUILTINS:bc"));
        calls.clear();
        scans.clear();
        assertEquals(List.of(new Text(List.of(), "name:value /path", Map.of())), normal(parser, "name:value /path"));
        assertFalse(calls.isEmpty());
        assertTrue(scans.contains("name:value /path"));
    }

    @Test
    void rawCodeMarkdownEqualityAndQuotedChildrenRemainUnchanged() {
        final var parser = parser();
        final var raw = code(parser, "`Message<T> &lt;`");
        assertEquals(new Code("Message<T> &lt;", Map.of(), true, List.of()), raw);
        final var markdown = new GithubFlavoredMarkdownRenderer();
        markdown.visitCode(raw);
        assertEquals("`Message<T> &lt;`\n", markdown.result());
        final var quoted = assertInstanceOf(Paragraph.class, normal(parser, "`before *bold* after`").get(0));
        assertEquals(List.of(new Text(List.of(), "before ", Map.of()), new Text(List.of(Text.Style.BOLD), "bold", Map.of()),
                new Text(List.of(), " after", Map.of())), quoted.children());
        final var origins = new InlineSource("`plain`", List.of(new InlineSource.OpaqueRange(3, 3, 0)));
        final var originCode = assertInstanceOf(Paragraph.class, parser.parseFamily(ParsingContext.lexical(origins.text(), Map.of()),
                Family.QUOTES, origins).get(0));
        assertTrue(originCode.children().stream().anyMatch(child -> child instanceof Text text && "0".equals(text.options().get(InlineSource.OPAQUE_SIGNS))));
    }
}

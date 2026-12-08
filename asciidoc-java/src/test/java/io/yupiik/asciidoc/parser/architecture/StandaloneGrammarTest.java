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
package io.yupiik.asciidoc.parser.architecture;

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Section;
import io.yupiik.asciidoc.model.Table;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.block.HeaderParser;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.engine.BlockEngine;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.engine.SourceStream;
import io.yupiik.asciidoc.parser.engine.SourceSupport;
import io.yupiik.asciidoc.parser.inline.InlineParser;
import io.yupiik.asciidoc.parser.internal.IncludeConfiguration;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.preprocessor.ConditionalParser;
import io.yupiik.asciidoc.parser.preprocessor.IncludeParser;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StandaloneGrammarTest {
    @Test
    void standaloneCompositeGrammarMatchesPublicApiAndPhysicalOrigins() {
        final var file = Path.of("virtual/root.adoc");
        final var child = Path.of("virtual/child.adoc");
        final var calls = new ArrayList<String>();
        final RelativeContentResolver resolver = (parent, reference, charset) -> {
            assertEquals(file, parent);
            calls.add(reference);
            return Optional.of(new RelativeContentResolver.Resolved(child, List.of("included")));
        };
        final var input = List.of("== Heading", "", "paragraph *bold*", "", "* item", "+", "--", "continued", "--", "",
                "----", "code <1>", "----", "<1> explanation", "", "[cols=\"1a\"]", "|===", "|cell", "|===", "", "include::child.adoc[]");
        final var components = components(Map.of());
        final var actualEvents = new IdentityHashMap<Element, SourceSpan>();
        final var environment = AttributeEnvironment.copyOf(Map.of());
        final var reader = components.includes().sourceReader(new Reader(input, file, actualEvents::put), resolver,
                new IncludeState(0, true), environment, null);
        final var actual = components.engine().blocks(scope(reader, resolver, environment, components.engine()));
        assertEquals(List.of("child.adoc"), calls);
        calls.clear();
        final var expectedEvents = new IdentityHashMap<Element, SourceSpan>();
        final var expected = new Parser().parseBody(new Reader(input, file, expectedEvents::put), resolver).children();
        assertEquals(expected, actual);
        assertEquals(List.of("child.adoc"), calls);
        final var section = assertInstanceOf(Section.class, actual.get(0));
        assertEquals(2, section.level());
        assertEquals(new Text(List.of(), "Heading", Map.of()), section.title());
        assertEquals(5, section.children().size());
        assertInstanceOf(UnOrderedList.class, section.children().get(1));
        final var code = assertInstanceOf(Code.class, section.children().get(2));
        assertEquals("code\n", code.value());
        assertEquals(1, code.callOuts().size());
        assertInstanceOf(Table.class, section.children().get(3));
        final var included = section.children().get(4);
        assertEquals(new Text(List.of(), "included", Map.of()), included);
        assertEquals(new SourceSpan(child, 1, 1, "included"), actualEvents.get(included));
        assertEquals(expectedEvents.values().stream().map(Object::toString).sorted().toList(),
                actualEvents.values().stream().map(Object::toString).sorted().toList());
    }

    @Test
    void standaloneHeaderPreservesAuthorPrecedenceUnsetsAndBodyCursor() {
        final var components = components(Map.of());
        final var reader = new Reader(List.of("[.doc]", "= Title", "Ada Lovelace <ada@example.org>", "v2, 2026-01-02: release",
                ":author: Grace Hopper", ":sectids!:", "", "body"));
        final var header = components.headers().parseHeader(null, reader, null);
        assertEquals("Title", header.title());
        assertEquals("Grace Hopper", header.author().get(0).name());
        assertEquals("2", header.revision().number());
        assertEquals("doc", header.attributes().get("role"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(header.attributes(), "sectids"));
        assertEquals("", reader.nextLine());
        assertEquals("body", reader.nextLine());
    }

    @Test
    void detachedLexicalScopesHaveNoSourceOrRecursiveBlockCapability() {
        final var components = components(Map.of());
        final ContentResolver resolver = (reference, charset) -> {
            throw new AssertionError("A lexical value must not resolve source");
        };
        final var reader = new Reader(List.of("physical"));
        final var source = scope(reader, resolver, new HashMap<>(Map.of("flag", "original")), components.engine());
        assertSame(components.engine(), source.source());
        final var lexical = source.lexicalValue("include::absent.adoc[]", source.attributes());
        assertFalse(lexical.sourceCapable());
        assertNull(lexical.document());
        assertNull(lexical.reader());
        assertNull(lexical.resolver());
        assertNull(lexical.includes());
        assertNull(lexical.blocks());
        assertNull(lexical.grammar());
        assertNull(lexical.readers());
        assertThrows(IllegalStateException.class, lexical::source);
        assertThrows(IllegalStateException.class, () -> lexical.childReader(reader, null, List.of("x")));
        assertThrows(IllegalStateException.class, () -> components.engine().blocks(lexical));
        assertThrows(IllegalStateException.class, () -> components.engine().paragraph(lexical, Map.of()));
        assertEquals(List.of(new Text(List.of(), "include::absent.adoc[]", Map.of())), components.inline().parseNormal(lexical));
        assertEquals(Map.of("flag", "original"), source.attributes());
    }

    @Test
    void standaloneInlineDeferredValuesWorkWithoutFacadeAndDoNotCaptureLaterEnvironment() {
        final var components = components(Map.of());
        final var environment = new HashMap<>(Map.of("imagesdir", "original"));
        final var context = scope(new Reader(List.of("unused")), null, environment, components.engine())
                .withLine(null, null, "{late}", null, new IncludeState(0, true), environment, false);
        final var value = assertInstanceOf(Attribute.class, components.inline().parseNormal(context).get(0));
        environment.put("imagesdir", "unrelated");
        final var parsed = value.evaluator().apply("image:pic.png[alt]");
        assertEquals("original", assertInstanceOf(Macro.class, parsed.get(0)).options().get("imagesdir"));
        final var lexical = components.inline().parseNormal(context.lexicalValue("{late}", Map.of()));
        final var lexicalValue = assertInstanceOf(Attribute.class, lexical.get(0));
        assertEquals(List.of(new Text(List.of(), "include::absent.adoc[]", Map.of())), lexicalValue.evaluator().apply("include::absent.adoc[]"));
        assertEquals(List.of(new Text(List.of(), "{late}", Map.of())), lexicalValue.evaluator().apply("{late}"));
    }

    @Test
    void defaultInlineComponentUsesInvocationGrammarForResolverOwnedSourceIncludes() {
        final var components = components(Map.of());
        final var calls = new ArrayList<String>();
        final ContentResolver resolver = (reference, charset) -> {
            calls.add(reference);
            return Optional.of(List.of("resolved"));
        };
        final var reader = new Reader(List.of("include::part.adoc[]"));
        final var line = reader.nextLine();
        final var context = scope(reader, resolver, AttributeEnvironment.copyOf(Map.of()), components.engine())
                .withLine(null, reader, line, resolver, new IncludeState(0, true), Map.of(), true);
        assertEquals(List.of(new Text(List.of(), "resolved", Map.of())), components.inline().parseNormal(context));
        assertEquals(List.of("part.adoc"), calls);
    }

    @Test
    void publicBodyRoutingRetainsAnExistingSourceReadersListItemScope() {
        final var components = components(Map.of());
        final var lines = List.of("+", "", "plain");
        final var expanded = assertInstanceOf(SourceStream.SourceReader.class, components.includes().sourceReader(
                new Reader(lines), null, new IncludeState(0, true), Map.of(), null));
        final var item = expanded.project(lines, List.of(0, 1, 2), true);
        assertEquals(List.of(new Text(List.of(), "plain", Map.of())), new Parser().parseBody(item, null).children());
    }

    @Test
    void standaloneParagraphsRetainTheNormalScopeProgramAndOwningLexicalGrammar() {
        final var components = components(Map.of());
        final var cases = List.of("{missing} {counter:seq}", "{counter:seq} {missing}",
                "pass:attributes[{counter:seq}] then {counter:seq}", "{missing} pass:attributes[{counter:seq}] {counter:seq}");
        for (int i = 0; i < cases.size(); i++) {
            final var reader = new Reader(List.of(cases.get(i)));
            final var parsed = components.engine().blocks(scope(reader, null, AttributeEnvironment.copyOf(Map.of()), components.engine()));
            final var paragraph = assertInstanceOf(Paragraph.class, parsed.get(0));
            final var program = NormalSubstitutionProgram.from(paragraph.options());
            assertNotNull(program);
            assertTrue(paragraph.options().isEmpty(), "Retained metadata must not become a user option");
            final var counter = new AtomicInteger();
            final var events = program.execute(name -> "counter:seq".equals(name) ? Integer.toString(counter.incrementAndGet()) : null, true);
            assertEquals(1, counter.get(), "Only outer counters execute, even after a missing reference");
            final var slots = events.stream().filter(NormalSubstitutionProgram.Slot.class::isInstance).count();
            assertEquals(i == 2 ? 1 : 0, slots, "Cancelled lines must not restore or execute their slots");
            final var outer = events.stream().filter(NormalSubstitutionProgram.Source.class::isInstance)
                    .map(NormalSubstitutionProgram.Source.class::cast)
                    .map(NormalSubstitutionProgram.Source::value).collect(Collectors.joining());
            assertEquals(i == 2 ? " then 1" : "", outer);
        }
    }

    @Test
    void implementationPackagesCannotDependOnConcreteFacadeOrReplacementHooks() throws IOException {
        final var root = Path.of("src/main/java/io/yupiik/asciidoc/parser");
        final var concrete = Pattern.compile("(?m)^import\\s+(?:static\\s+)?io\\.yupiik\\.asciidoc\\.parser\\.Parser(?:[.;])|\\bnew\\s+Parser\\s*\\(");
        try (final var files = Files.walk(root)) {
            final var implementations = files.filter(path -> path.toString().endsWith(".java") && !root.equals(path.getParent())).toList();
            assertTrue(implementations.size() > 25);
            for (final var file : implementations) {
                final var source = Files.readString(file)
                                // The public recognition views expose the existing profile enum,
                                // not a facade instance.
                                .replace(
                                        "import io.yupiik.asciidoc.parser.Parser.SyntaxProfile;",
                                        "");
                assertFalse(concrete.matcher(source).find(), file.toString());
                for (final var forbidden : List.of("FacadeBridge", "LegacyHooks", "CompatibilityHooks", "Parser.ParserContext", "Parser.SyntaxProfile")) {
                    assertFalse(source.contains(forbidden), file + ": " + forbidden);
                }
            }
        }
        final var facade = Files.readString(root.resolve("Parser.java"));
        for (final var forbidden : List.of("dispatchBlock(", "parseCell(", "parseCodeBlock(", "lazyAttribute(", "doInclude(", "FacadeBridge")) {
            assertFalse(facade.contains(forbidden), forbidden);
        }
    }

    private ParsingContext scope(final Reader reader, final ContentResolver resolver, final Map<String, String> attributes,
                                 final BlockEngine grammar) {
        return ParsingContext.blocks(reader.getFile(), reader, line -> true, resolver,
                new IncludeState(0, !(reader instanceof SourceStream.SourceReader)), attributes,
                true, false, false, false, false, true, false, grammar,
                grammar.sourceProjector());
    }

    private Components components(final Map<String, String> globals) {
        final var scanner = new TextScanner();
        final var sibling = new ParserSibling(globals, scanner);
        final var options = new OptionsParser(scanner);
        final var conditionals = new ConditionalParser(scanner, sibling, globals, message -> { });
        final var configuration = new IncludeConfiguration(globals);
        final var engine = new BlockEngine(scanner, sibling, options, globals, message -> { }, true);
        final var includes = new IncludeParser(scanner, sibling, options, configuration, conditionals, globals, message -> { }, true, engine);
        return new Components(engine, includes, new HeaderParser(sibling, options, conditionals, configuration, includes),
                new InlineParser(scanner, sibling, options, configuration, globals, message -> { }));
    }

    private record Components(BlockEngine engine, IncludeParser includes, HeaderParser headers, InlineParser inline) {
    }
}

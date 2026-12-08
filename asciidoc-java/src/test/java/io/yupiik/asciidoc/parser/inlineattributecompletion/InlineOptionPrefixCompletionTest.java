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
package io.yupiik.asciidoc.parser.inlineattributecompletion;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.MacroFields;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InlineOptionPrefixCompletionTest {
    // Captured against installed Asciidoctor Ruby 2.0.26: quote prefixes are [^]]+,
    // not macro attribute lists. Closing-backslash parity does not govern them.
    private static Stream<Arguments> prefixes() {
        final var cases = new ArrayList<Arguments>();
        for (final var delimiter : List.of("`", "``", "*", "**", "_", "__", "#", "##", "^", "~")) {
            final var tag = switch (delimiter) {
                case "`", "``" -> "code";
                case "*", "**" -> "strong";
                case "_", "__" -> "em";
                case "^" -> "sup";
                case "~" -> "sub";
                default -> "span";
            };
            final boolean constrained = List.of("`", "*", "_", "#").contains(delimiter);
            final var plainTag = tag.equals("span") ? "mark" : tag;
            for (int slashes = 0; slashes <= 6; slashes++) {
                final var role = "foo" + "\\".repeat(slashes);
                final var prefix = "[" + role + "]";
                cases.add(Arguments.of("lead " + prefix + delimiter + "tail" + delimiter + " end",
                        "lead <" + tag + " class=\"" + role + "\">tail</" + tag + "> end"));
                cases.add(Arguments.of("lead x" + prefix + delimiter + "tail" + delimiter + " end",
                        constrained ? "lead x" + prefix + "<" + plainTag + ">tail</" + plainTag + "> end" :
                                "lead x<" + tag + " class=\"" + role + "\">tail</" + tag + "> end"));
            }
            cases.add(Arguments.of("lead [outer[foo]" + delimiter + "tail" + delimiter + " end",
                    "lead <" + tag + " class=\"outer[foo\">tail</" + tag + "> end"));
            cases.add(Arguments.of("lead []" + delimiter + "tail" + delimiter + " end",
                    "lead []<" + plainTag + ">tail</" + plainTag + "> end"));
            cases.add(Arguments.of("lead [foo]bar]" + delimiter + "tail" + delimiter + " end",
                    "lead [foo]bar]<" + plainTag + ">tail</" + plainTag + "> end"));
            if (constrained) {
                for (int slashes = 1; slashes <= 6; slashes++) {
                    cases.add(Arguments.of("lead " + "\\".repeat(slashes) + "[foo]" + delimiter + "tail" + delimiter + " end",
                            "lead " + "\\".repeat(slashes - 1) + "[foo]<" + plainTag + ">tail</" + plainTag + "> end"));
                }
            }
        }
        return cases.stream();
    }

    @ParameterizedTest
    @MethodSource("prefixes")
    void quotePrefixUsesItsOwnLexicalBoundary(final String source, final String expected) {
        final var parser = parser(Parser.SyntaxProfile.ASCIIDOCTOR);
        assertEquals(expected, inline(render(parser.parse(source, new Parser.ParserContext(null)))), source);
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void constrainedPrefixNeverConsumesAnAdjacentOrdinaryWord(final Parser.SyntaxProfile profile) {
        for (final var prefix : List.of("word", "node", ":", ";", "}", "&")) {
            final var source = "lead " + prefix + "[role]#tail# end";
            assertEquals("lead " + prefix.replace("&", "&amp;") + "[role]<mark>tail</mark> end",
                    inline(render(parser(profile).parse(source, new Parser.ParserContext(null)))));
        }
    }

    @ParameterizedTest
    @EnumSource(value = Parser.SyntaxProfile.class, names = "ASCIIDOCTOR")
    void physicalRawMacroLabelKeepsItsOpeningBracketAndCodeChild(final Parser.SyntaxProfile profile) {
        for (final int slashes : List.of(4, 6)) {
            final var source = "hint:node[before" + "\\".repeat(slashes) + "]`tail`" + "\\".repeat(2) + "] end]";
            final var path = Path.of("hint-prefix.adoc");
            final var spans = new IdentityHashMap<Element, SourceSpan>();
            final var callbacks = new AtomicInteger();
            final var configuration = new Parser.Configuration().setSyntaxProfile(profile);
            configuration.registerInlineParser("demo", InlineStage.MACROS, Precedence.BEFORE_BUILTINS, () -> input -> {
                if (!input.text().startsWith("hint:node[")) {
                    return ParseAttempt.decline();
                }
                int close = -1;
                for (int i = 10; i < input.length(); i++) {
                    if (input.charAt(i) == ']' && input.charAt(i - 1) != '\\') {
                        close = i;
                        break;
                    }
                }
                if (close < 0) {
                    return ParseAttempt.decline();
                }
                final int end = close;
                return ParseAttempt.match(end + 1, accepted -> List.of(accepted.macroFields("hint", List.of(
                        new MacroFields.Spec("target", 5, 9, MacroFields.Mode.RAW, "Demo target is verbatim"),
                        new MacroFields.Spec("label", 10, end, MacroFields.Mode.PARSED,
                                "Demo RAW label retains prior quotes and is not an attribute list", true)))));
            });
            final var parser = new Parser(configuration);
            final var document = parser.parse(path, List.of(source), new Parser.ParserContext(null, (element, span) -> {
                callbacks.incrementAndGet();
                spans.put(element, span);
            }));
            final var original = document.toString();
            final var before = new IdentityHashMap<>(spans);
            assertEquals(1, spans.size());
            assertEquals(1, callbacks.get());
            final var span = spans.values().iterator().next();
            assertEquals(path, span.file());
            assertEquals(source, span.source());
            assertEquals(1, span.startLine());
            assertEquals(1, span.endLine());
            final var renderer = new HintRenderer();
            renderer.visit(document);
            assertEquals(1, renderer.calls);
            assertEquals("node|before" + "\\".repeat(slashes - 1) + "]<code>tail</code>\\] end", inline(renderer.result()));
            assertEquals(before, spans);
            assertEquals(1, callbacks.get());
            assertEquals(original, document.toString());

            final var inverse = parser(profile).parse(source, new Parser.ParserContext(null));
            assertTrue(hasCode(inverse.body().children()), inverse.toString());
            final var inverseHtml = render(inverse);
            assertTrue(inverseHtml.contains("hint:node[before"), inverseHtml);
            assertTrue(inverseHtml.contains("<code>tail</code>"), inverseHtml);
            assertFalse(inverseHtml.contains("class=\"before"), inverseHtml);
        }
    }

    private static boolean hasCode(final List<Element> elements) {
        return elements.stream().anyMatch(element -> element instanceof Code code && code.value().equals("tail") && code.options().isEmpty() ||
                element instanceof Paragraph paragraph && hasCode(paragraph.children()));
    }

    private static Parser parser(final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile));
    }

    private static String render(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")).setSkipGlobalContentWrapper(true));
        renderer.visit(document);
        return renderer.result();
    }

    private static String inline(final String html) {
        return html.substring(html.indexOf("<p>") + 3, html.lastIndexOf("</p>")).strip();
    }

    private static final class HintRenderer extends AsciidoctorLikeHtmlRenderer {
        private int calls;

        private HintRenderer() {
            super(new Configuration().setAttributes(Map.of("noheader", "true")).setSkipGlobalContentWrapper(true));
        }

        @Override
        public void visitMacro(final Macro macro) {
            if (macro.name().equals("hint") && MacroFields.from(macro.options()) != null &&
                    NormalSubstitutionProgram.from(macro.options()) == null) {
                calls++;
                writeRegisteredField(macro, "target");
                builder.append('|');
                writeRegisteredField(macro, "label");
            } else {
                super.visitMacro(macro);
            }
        }
    }
}

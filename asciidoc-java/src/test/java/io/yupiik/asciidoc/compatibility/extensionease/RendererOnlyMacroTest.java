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
package io.yupiik.asciidoc.compatibility.extensionease;

import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.renderer.DelegatingVisitor;
import io.yupiik.asciidoc.renderer.Visitor;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Readable public client: also compiled unchanged against the real 1.3.0 binary. */
public class RendererOnlyMacroTest {
    private static final Parser.ParserContext CONTEXT = new Parser.ParserContext(null);

    @Test
    void minimalDefaultConfigurationClient() {
        final var document = new Parser().parse("Before badge:alpha[] after", new Parser.ParserContext(null));
        final var renderer = new AsciidoctorLikeHtmlRenderer() {
            @Override
            public void visitMacro(final Macro macro) {
                if ("badge".equals(macro.name())) {
                    builder.append("<mark>").append(escape(macro.label())).append("</mark>");
                } else {
                    super.visitMacro(macro);
                }
            }
        };
        renderer.visit(document);
        final var html = renderer.result();
        assertTrue(html.contains("Before <mark>alpha</mark> after"), html);
    }

    private static Stream<Arguments> ordinaryContexts() {
        return Stream.of(
                Arguments.of("paragraph", "Before badge:alpha[] after", "Before <mark>alpha</mark> after"),
                Arguments.of("block", "badge::alpha[]", "<mark>alpha</mark>"),
                Arguments.of("list", "* Before badge:alpha[] after", "Before <mark>alpha</mark> after"),
                Arguments.of("table", "|===\n|Before badge:alpha[] after\n|===", "Before <mark>alpha</mark> after"),
                Arguments.of("link label", "link:https://example.org[badge:alpha[]]", "<mark>alpha</mark></a>"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("ordinaryContexts")
    void defaultParserNeedsOnlyOneVisitMacroOverride(final String context, final String source, final String fragment) {
        final var parser = new Parser();
        final var document = parser.parse(source, CONTEXT);
        for (int i = 0; i < 2; i++) {
            final var renderer = new BadgeRenderer();
            renderer.visit(document);
            final var html = renderer.result();
            assertTrue(html.contains(fragment), context + ": " + html);
            assertEquals(List.of("alpha"), renderer.labels, "One custom callback per render");
        }
        final var again = new BadgeRenderer();
        again.visit(parser.parse(source, CONTEXT));
        assertTrue(again.result().contains(fragment));
        assertEquals(List.of("alpha"), again.labels);
    }

    @Test
    void parserAndDocumentReuseDoNotLeakCustomHandlingIntoDefaultOrOtherRenderers() {
        final var parser = new Parser();
        final var document = parser.parse("Before badge:alpha[] after", CONTEXT);
        final var first = new BadgeRenderer();
        first.visit(document);
        assertTrue(first.result().contains("<mark>alpha</mark>"));

        final var plain = new AsciidoctorLikeHtmlRenderer(configuration());
        plain.visit(document);
        final var defaultHtml = plain.result();
        assertTrue(defaultHtml.contains("badge:alpha[]"), defaultHtml);
        assertFalse(defaultHtml.contains("<mark>"));

        final var second = new BadgeRenderer();
        second.visit(parser.parse("badge:beta[]", CONTEXT));
        final var secondHtml = second.result();
        assertTrue(secondHtml.contains("<mark>beta</mark>"), secondHtml);
        assertFalse(secondHtml.contains("alpha"));
        assertEquals(List.of("beta"), second.labels);
        assertEquals(List.of("alpha"), first.labels);
    }

    @Test
    void existingMissingMacroHookIsEnoughWithoutAVisitMacroOverride() {
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration()) {
            @Override
            protected void onMissingMacro(final Macro macro) {
                if ("badge".equals(macro.name())) {
                    builder.append("<mark>").append(escape(macro.label())).append("</mark>");
                } else {
                    super.onMissingMacro(macro);
                }
            }
        };
        renderer.visit(new Parser().parse("Before badge:alpha[] after", CONTEXT));
        assertTrue(renderer.result().contains("Before <mark>alpha</mark> after"));
    }

    @Test
    void reusedRendererEmitsTheNextCustomMacroWithoutReplayingThePreviousDocument() {
        final var parser = new Parser();
        final var renderer = new BadgeRenderer();
        renderer.visit(parser.parse("badge:alpha[]", CONTEXT));
        final var first = renderer.result();
        renderer.visit(parser.parse("badge:beta[]", CONTEXT));
        final var combined = renderer.result();
        // The existing renderer is an accumulating writer, not a reset-on-visit writer.
        assertTrue(combined.startsWith(first), combined);
        final var fresh = new BadgeRenderer();
        fresh.visit(parser.parse("badge:beta[]", CONTEXT));
        assertEquals(fresh.result(), combined.substring(first.length()));
        assertEquals(List.of("alpha", "beta"), renderer.labels);
    }

    @Test
    void defaultVisitorTraversalStillCallsCustomVisitMacroInsideAList() {
        final var labels = new ArrayList<String>();
        final Visitor<List<String>> visitor = new Visitor<>() {
            @Override
            public void visitMacro(final Macro macro) {
                labels.add(macro.label());
            }

            @Override
            public List<String> result() {
                return List.copyOf(labels);
            }
        };
        visitor.visit(new Parser().parse("* badge:alpha[]", CONTEXT));
        assertEquals(List.of("alpha"), visitor.result());
    }

    @Test
    void delegatingVisitorCanDecorateAnHtmlSubclassAtItsExistingMacroHook() {
        final var intercepted = new ArrayList<String>();
        final var renderer = new AsciidoctorLikeHtmlRenderer(configuration()) {
            private final Visitor<String> macros = new DelegatingVisitor<String>(new Visitor<>() {
                @Override
                public void visitMacro(final Macro macro) {
                    renderDefault(macro);
                }

                @Override
                public String result() {
                    return "";
                }
            }) {
                @Override
                public void visitMacro(final Macro macro) {
                    if ("badge".equals(macro.name())) {
                        intercepted.add(macro.label());
                        builder.append("<mark>").append(escape(macro.label())).append("</mark>");
                    } else {
                        super.visitMacro(macro);
                    }
                }
            };

            private void renderDefault(final Macro macro) {
                super.visitMacro(macro);
            }

            @Override
            public void visitMacro(final Macro macro) {
                macros.visitMacro(macro);
            }
        };
        renderer.visit(new Parser().parse("* badge:alpha[] and btn:[OK]", CONTEXT));
        final var html = renderer.result();
        assertTrue(html.contains("<mark>alpha</mark>"), html);
        assertTrue(html.contains("<b class=\"button\">OK</b>"), html);
        assertEquals(List.of("alpha"), intercepted);
    }

    @Test
    void aBareDelegatingVisitorForwardsTraversalRatherThanRebindingDelegateCallbacks() {
        final var callbacks = new ArrayList<String>();
        final var renderer = new BadgeRenderer();
        final var decorator = new DelegatingVisitor<String>(renderer) {
            @Override
            public void visitMacro(final Macro macro) {
                callbacks.add(macro.label());
                super.visitMacro(macro);
            }
        };
        decorator.visit(new Parser().parse("badge:alpha[]", CONTEXT));
        assertTrue(decorator.result().contains("<mark>alpha</mark>"));
        assertEquals(List.of(), callbacks, "Whole-document forwarding is not recursive interception");
        assertEquals(List.of("alpha"), renderer.labels);
    }

    private static AsciidoctorLikeHtmlRenderer.Configuration configuration() {
        return new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true"));
    }

    private static final class BadgeRenderer extends AsciidoctorLikeHtmlRenderer {
        private final List<String> labels = new ArrayList<>();

        private BadgeRenderer() {
            super(configuration());
        }

        @Override
        public void visitMacro(final Macro macro) {
            if ("badge".equals(macro.name())) {
                labels.add(macro.label());
                builder.append("<mark>").append(escape(macro.label())).append("</mark>");
            } else {
                super.visitMacro(macro);
            }
        }
    }
}

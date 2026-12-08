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
package io.yupiik.asciidoc.compatibility.baseline;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.ConditionalBlock;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Revision;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.renderer.DelegatingVisitor;
import io.yupiik.asciidoc.renderer.Visitor;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ManualAstVisitorContractTest {
    @Test
    void manualAstNeedsNoParserIdentityOrHiddenMetadataForHtmlOrMarkdown() {
        final var document = document();
        final var html = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true")));
        html.visit(document);
        assertTrue(html.result().contains("manual &amp; safe"));
        assertTrue(html.result().contains("<strong>bold</strong>"));
        final var markdown = new GithubFlavoredMarkdownRenderer(new GithubFlavoredMarkdownRenderer.Configuration());
        markdown.visit(document);
        assertTrue(markdown.result().contains("manual & safe"));
        assertTrue(markdown.result().contains("**bold**"));
    }

    @Test
    void defaultVisitorTraversesManuallyConstructedNestedElementsInOrder() {
        final var visited = new ArrayList<String>();
        final Visitor<Void> visitor = new Visitor<>() {
            @Override
            public void visitText(final Text text) {
                visited.add(text.value());
            }
        };
        visitor.visit(document());
        assertEquals(List.of("manual & safe", "bold"), visited);
    }

    @Test
    void rendererPublicDispatchOverridesAreUsedDuringNestedTraversal() {
        final var visited = new ArrayList<String>();
        final var html = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true"))) {
            @Override
            public void visitText(final Text text) {
                visited.add(text.value());
                super.visitText(text);
            }
        };
        html.visit(document());
        assertEquals(List.of("manual & safe", "bold"), visited);
        assertTrue(html.result().contains("<strong>bold</strong>"));
    }

    @Test
    void protectedHtmlLifecycleHookStillContributesToTheOutput() {
        final var calls = new ArrayList<String>();
        final var html = new AsciidoctorLikeHtmlRenderer() {
            @Override
            protected void beforeHeadEnd() {
                calls.add("head");
                builder.append("<!-- extension-head -->");
                super.beforeHeadEnd();
            }
        };
        html.visit(document());
        assertEquals(List.of("head"), calls);
        assertTrue(html.result().contains("<!-- extension-head -->"));
    }

    @Test
    void delegatingVisitorForwardsDocumentBodyElementAndResultToDelegate() {
        final var calls = new ArrayList<String>();
        final var body = document().body();
        final ConditionalBlock.Context context = name -> "context-value";
        final Visitor<String> delegate = new Visitor<>() {
            @Override
            public ConditionalBlock.Context context() {
                return context;
            }

            @Override
            public void visit(final Document document) {
                calls.add("document");
                Visitor.super.visit(document);
            }

            @Override
            public void visitText(final Text text) {
                calls.add(text.value());
            }

            @Override
            public String result() {
                return "delegate-result";
            }
        };
        final var decorator = new DelegatingVisitor<>(delegate);
        decorator.visit(document());
        decorator.visitBody(body);
        decorator.visitElement(body.children().get(0));
        assertEquals(List.of("document", "manual & safe", "bold", "manual & safe", "bold", "manual & safe", "bold"), calls);
        assertEquals("delegate-result", decorator.result());
        assertSame(context, decorator.context());
    }

    @Test
    void decoratorCanTransformExplicitTextDispatchWithoutChangingManualAst() {
        final var original = new Text(List.of(), "original", Map.of());
        final var html = new AsciidoctorLikeHtmlRenderer();
        final var decorator = new DelegatingVisitor<String>(html) {
            @Override
            public void visitText(final Text text) {
                super.visitText(new Text(text.style(), "decorated", text.options()));
            }
        };
        decorator.visitText(original);
        assertEquals("original", original.value());
        assertTrue(decorator.result().contains("decorated"));
    }

    private static Document document() {
        return new Document(new Header("", List.of(), new Revision("", "", ""), Map.of()),
                new Body(List.of(new Paragraph(List.of(
                        new Text(List.of(), "manual & safe", Map.of()),
                        new Text(List.of(Text.Style.BOLD), "bold", Map.of())), Map.of()))));
    }
}

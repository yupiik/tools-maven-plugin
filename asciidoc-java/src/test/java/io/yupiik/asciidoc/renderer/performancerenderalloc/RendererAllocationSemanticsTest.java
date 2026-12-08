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
package io.yupiik.asciidoc.renderer.performancerenderalloc;

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.model.Listing;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.PassthroughBlock;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RendererAllocationSemanticsTest {
    @Test
    void latinAndMixedUtf16BodiesKeepExactCharactersAcrossLargeAppends() {
        for (final var unicode : List.of("", "\u4e2d\ud83d\ude80")) {
            for (final boolean early : List.of(false, true)) {
                final var value = (early ? unicode : "") + "ascii ".repeat(4_000) + (early ? "" : unicode);
                final var renderer = new ExposedRenderer(configuration());
                renderer.visit(document(value));
                assertEquals(paragraph(value), renderer.result());
                assertEquals(paragraph(value), renderer.result());
            }
        }
    }

    @Test
    void entityExpansionAndReservationCapAreNotOutputLimits() {
        for (final var value : List.of("<&\"".repeat(20_000), "a".repeat(1_100_000))) {
            final var renderer = new ExposedRenderer(configuration());
            renderer.visit(document(value));
            final var expected = value.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;");
            assertEquals(paragraph(expected), renderer.result());
        }
    }

    @Test
    void bodyOnlyAndRepeatedDocumentVisitsKeepTheSameBuilderAndExistingPrefix() {
        final var renderer = new ExposedRenderer(configuration());
        renderer.prefix("\u4e2d");
        final var document = document("Latin after UTF16");
        renderer.visitBody(document.body());
        final var first = "\u4e2d" + paragraph("Latin after UTF16");
        assertEquals(first, renderer.result());
        renderer.visit(document);
        assertEquals(first + paragraph("Latin after UTF16"), renderer.result());
        renderer.prefix("\ud83d\ude80");
        assertEquals(first + paragraph("Latin after UTF16") + "\ud83d\ude80", renderer.result());
    }

    @Test
    void escapeAndCodeHooksAreNotCalledByTheIndexWalkIncludingEmptyQuoteChunks() {
        final var chunks = new ArrayList<String>();
        final var codes = new ArrayList<String>();
        final var renderer = new ExposedRenderer(configuration()) {
            @Override
            protected String escape(final String value) {
                chunks.add(value);
                return super.escape(value);
            }

            @Override
            public void visitCode(final Code code) {
                codes.add(code.value());
                super.visitCode(code);
            }
        };
        final var quoted = new Text(List.of(), "\"<x>\"\" &quot;\"", Map.of(InlineSource.QUOTED_CODE, "true"));
        final var code = new Code("<&", Map.of(), true, List.of());
        final var body = new Body(List.of(new Paragraph(List.of(quoted, code), Map.of())));
        renderer.visit(new Document(new Header("", List.of(), null, Map.of()), body));
        assertEquals(" <div class=\"paragraph\">\n <p><code>\"&lt;x&gt;\"\" &quot;\"</code><code>&lt;&amp;</code></p>\n </div>\n", renderer.result());
        assertEquals(List.of("", "<x>", "", " &quot;", "", "<&"), chunks);
        assertEquals(List.of("<&"), codes);
    }

    @Test
    void manualNullLeafValuesHandledByOverridesRemainLegal() {
        final var events = new ArrayList<String>();
        final var renderer = new ExposedRenderer(configuration()) {
            @Override
            public void visitText(final Text text) {
                events.add("text");
            }

            @Override
            public void visitCode(final Code code) {
                events.add("code");
            }

            @Override
            public void visitListing(final Listing listing) {
                events.add("listing");
            }

            @Override
            public void visitPassthroughBlock(final PassthroughBlock pass) {
                events.add("pass");
            }
        };
        renderer.visit(new Document(new Header("", List.of(), null, Map.of()), new Body(List.of(
                new Text(List.of(), null, Map.of()), new Code(null, Map.of(), true, List.of()),
                new Listing(null, Map.of()), new PassthroughBlock(null, Map.of())))));
        assertEquals("", renderer.result());
        assertEquals(List.of("text", "code", "listing", "pass"), events);
    }

    @Test
    void indexWalkDoesNotExecuteManualBodyAttributesAndMutableConfigurationStillWorks() {
        final var calls = new AtomicInteger();
        final var attributes = new HashMap<>(Map.of("noheader", "true", "label", "first"));
        final var renderer = new ExposedRenderer(configuration().setAttributes(attributes));
        final var document = new Document(new Header("", List.of(), null, Map.of()), new Body(List.of(
                new Paragraph(List.of(new Attribute("label", value -> {
                    calls.incrementAndGet();
                    return List.of(new Text(List.of(), value, Map.of()));
                })), Map.of()))));
        renderer.visit(document);
        assertEquals(paragraph("first"), renderer.result());
        assertEquals(1, calls.get());
        attributes.put("label", "\u4e2d second");
        renderer.visit(document);
        assertEquals(paragraph("first") + paragraph("\u4e2d second"), renderer.result());
        assertEquals(2, calls.get());
    }

    private static Document document(final String value) {
        return new Document(new Header("", List.of(), null, Map.of()), new Body(List.of(
                new Paragraph(List.of(new Text(List.of(), value, Map.of())), Map.of()))));
    }

    private static String paragraph(final String value) {
        return " <div class=\"paragraph\">\n <p>" + value + "</p>\n </div>\n";
    }

    private static AsciidoctorLikeHtmlRenderer.Configuration configuration() {
        return new AsciidoctorLikeHtmlRenderer.Configuration().setAttributes(Map.of("noheader", "true"))
                .setSkipGlobalContentWrapper(true);
    }

    private static class ExposedRenderer extends AsciidoctorLikeHtmlRenderer {
        private ExposedRenderer(final Configuration configuration) {
            super(configuration);
        }

        private void prefix(final String value) {
            builder.append(value);
        }
    }
}

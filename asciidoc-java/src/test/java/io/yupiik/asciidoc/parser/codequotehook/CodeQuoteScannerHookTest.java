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
package io.yupiik.asciidoc.parser.codequotehook;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.extension.ParserRegistry;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CodeQuoteScannerHookTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void disablingQuotesIsHonoredWithAndWithoutRawPasses(final Parser.SyntaxProfile profile) {
        final var calls = new AtomicInteger();
        final var scanner = disablingScanner(calls);
        final var lexical = new InlineLeafParser(scanner, new ParserRegistry.Builder().snapshot(),
                profile == Parser.SyntaxProfile.BROAD);
        for (final var source : List.of("*literal*", "+++<b>+++*literal*+++</b>+++",
                "pass:[<b>]*literal*pass:[</b>]", "*literal* +++<i>raw</i>+++")) {
            calls.set(0);
            final var output = html(lexical.parseNormal(source, Map.of()));
            assertTrue(calls.get() > 0, source);
            assertTrue(output.contains("*literal*"), output);
            assertFalse(output.contains("<strong>literal</strong>"), output);
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void disablingQuotesIsHonoredWithExplicitProtectedRanges(final Parser.SyntaxProfile profile) {
        final var calls = new AtomicInteger();
        final var lexical = new InlineLeafParser(disablingScanner(calls), new ParserRegistry.Builder().snapshot(),
                profile == Parser.SyntaxProfile.BROAD);
        final var source = new InlineSource("*literal*opaque", List.of(new InlineSource.OpaqueRange(9, 15, 0)));
        final var output = html(lexical.parse(source, Family.QUOTES, Map.of()));
        assertTrue(calls.get() > 0, output);
        assertTrue(output.contains("*literal*"), output);
        assertFalse(output.contains("<strong>literal</strong>"), output);
    }

    private static TextScanner disablingScanner(final AtomicInteger calls) {
        return new TextScanner() {
            @Override
            public int constrainedEnd(final String line, final int open, final char mark) {
                calls.incrementAndGet();
                return -1;
            }
        };
    }

    private static String html(final List<Element> elements) {
        final var empty = new Parser().parse("", new Parser.ParserContext(null));
        final var document = new Document(empty.header(), new Body(List.of(new Paragraph(elements, Map.of()))));
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }
}

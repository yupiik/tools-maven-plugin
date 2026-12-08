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
package io.yupiik.asciidoc.parser.macrooptionorigincompletion;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Private, source-observable regression inputs; failures are not release acceptance. */
class OptionOriginRegressionTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void exactNamedRoleRetainsEarlierQuoteOutput(final Parser.SyntaxProfile profile) {
        final var document = parse(profile, "xref:examples.adoc[`Wraps`,role=`other`]");
        assertTrue(html(document).contains("<a href=\"examples.html\" class=\"<code>other</code>\"><code>Wraps</code></a>"));
        assertTrue(markdown(document).contains("[`Wraps`](examples.md)"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void nativeLinkAndMailtoConsumeNamedRoleAndTitle(final Parser.SyntaxProfile profile) {
        for (final var target : List.of("link:examples.adoc", "mailto:a@b.c")) {
            final var document = parse(profile, target + "[`Wraps`,role=`other`,title=tip]");
            final var html = html(document);
            assertTrue(html.contains("class=\"<code>other</code>\""), html);
            assertTrue(html.contains("title=\"tip\""), html);
            assertTrue(html.contains("<code>Wraps</code></a>"), html);
            assertTrue(markdown(document).contains("[`Wraps`]("));
        }
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void quotedNamedAndIgnoredPositionalRangesRemainOwned(final Parser.SyntaxProfile profile) {
        final var document = parse(profile, "xref:examples.adoc[`Wraps`,title=\"tip\",ignored `tail`]");
        final var html = html(document);
        assertTrue(html.contains("<a href=\"examples.html\"><code>Wraps</code></a>"), html);
        assertTrue(markdown(document).contains("[`Wraps`](examples.md)"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void originalNamedAndLabelPassCountersUseTheExistingSession(final Parser.SyntaxProfile profile) {
        final var document = parse(profile, "xref:examples.adoc[pass:a[{counter:n}],role=pass:a[{counter:n}]] {counter:n}");
        final var html = html(document);
        assertTrue(html.contains("<a href=\"examples.html\" class=\"2\">3</a> 1"), html);
        assertTrue(markdown(document).contains("[3](examples.md) 1"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void selectedAttributesVisitNamedBeforeLabel(final Parser.SyntaxProfile profile) {
        final var document = parse(profile, "[subs=\"macros,attributes\"]\nxref:examples.adoc[label {counter:n},role={counter:n}] {counter:n}");
        final var html = html(document);
        assertTrue(html.contains("<a href=\"examples.html\" class=\"1\">label 2</a> 3"), html);
        assertTrue(markdown(document).contains("[label 2](examples.md) 3"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void physicalSourceCallbacksStayStableAcrossWriters(final Parser.SyntaxProfile profile) {
        final var source = "* Manual interception with xref:examples.adoc[`Wraps`,role=`other`] utility";
        final var spans = new IdentityHashMap<Element, SourceSpan>();
        final var calls = new AtomicInteger();
        final var document = parser(profile).parse(Path.of("macro-options.adoc"), List.of(source),
                new Parser.ParserContext(null, (element, span) -> {
                    calls.incrementAndGet();
                    spans.put(element, span);
                }));
        final var snapshot = new IdentityHashMap<>(spans);
        final int count = calls.get();
        final var model = document.toString();
        assertEquals(html(document), html(document));
        assertEquals(markdown(document), markdown(document));
        assertEquals(snapshot, spans);
        assertEquals(count, calls.get());
        assertEquals(model, document.toString());
        assertTrue(count > 0);
        assertTrue(spans.values().stream().allMatch(span -> span.file().equals(Path.of("macro-options.adoc")))) ;
        assertTrue(spans.values().stream().anyMatch(span -> span.source().equals(source)));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void noOptionAndMinimalFusionControls(final Parser.SyntaxProfile profile) {
        for (final var source : List.of("xref:examples.adoc[`Wraps`]",
                "* Manual interception and function composition with the xref:examples.adoc[`Wraps`] utility (no declarative interceptors)")) {
            final var document = parse(profile, source);
            assertTrue(html(document).contains("<a href=\"examples.html\"><code>Wraps</code></a>"));
            assertTrue(markdown(document).contains("[`Wraps`](examples.md)"));
        }
        final var quoted = parse(profile, "xref:examples.adoc[\"Wraps\",role=other]");
        assertTrue(html(quoted).contains("Wraps</a>"));
        assertTrue(markdown(quoted).contains("[Wraps](examples.md)"));
    }

    private static Parser parser(final Parser.SyntaxProfile profile) {
        final var configuration = new Parser.Configuration().setSyntaxProfile(profile);
        configuration.registerInlineParser("declining-option-origin-observer", InlineStage.MACROS,
                Precedence.BEFORE_BUILTINS, () -> input -> ParseAttempt.decline());
        return new Parser(configuration);
    }

    private static Document parse(final Parser.SyntaxProfile profile, final String source) {
        return parser(profile).parse(source, new Parser.ParserContext(null));
    }

    private static String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")).setSkipGlobalContentWrapper(true));
        renderer.visit(document);
        return renderer.result();
    }

    private static String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }
}

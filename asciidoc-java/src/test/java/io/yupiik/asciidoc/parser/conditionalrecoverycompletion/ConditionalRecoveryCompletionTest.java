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
package io.yupiik.asciidoc.parser.conditionalrecoverycompletion;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.preprocessor.ConditionalParser;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exact B13 recovery policy, captured with Ruby Asciidoctor 2.0.26 before these assertions. */
public class ConditionalRecoveryCompletionTest {
    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    public void exactFourRemainingSources(final Parser.SyntaxProfile profile) {
        verify(profile, ":yes:\n\nifdef::yes[] trailing\nkept\nendif::[]\n\nafter",
                paragraphs("ifdef::yes[] trailing\nkept", "after"), "ifdef::yes\\[\\] trailing\nkept\n\nafter\n",
                List.of("Unmatched preprocessor directive: 'endif::[]'"), Map.of("yes", ""), List.of());
        verify(profile, "ifeval::[1 == 1] trailing\nkept\nendif::[]\n\nafter",
                paragraphs("ifeval::[1 == 1] trailing\nkept", "after"), "ifeval::\\[1 == 1\\] trailing\nkept\n\nafter\n",
                List.of("Unmatched preprocessor directive: 'endif::[]'"), Map.of(), List.of());
        verify(profile, ":yes:\n\nifdef::yes[]\nkept\nendif::[] trailing\n\nafter",
                paragraphs("kept\nendif::[] trailing", "after"), "kept\nendif::\\[\\] trailing\n\nafter\n",
                List.of("Unterminated preprocessor conditional: 'ifdef::yes[]'"), Map.of("yes", ""), List.of());
        verify(profile, ":yes:\n\nifdef::yes[ifndef::no[*x* y]]",
                paragraphs("ifndef::no[<strong>x</strong> y]"), "ifndef::no\\[**x** y\\]\n",
                List.of(), Map.of("yes", ""), List.of());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    public void nestedInlineTextStillFormatsAndCountsOnce(final Parser.SyntaxProfile profile) {
        verify(profile, ":yes:\n\nifdef::yes[ifndef::yes[*x* {counter:seq}]]\n\nnext {counter:seq}",
                paragraphs("ifndef::yes[<strong>x</strong> 1]", "next 2"), "ifndef::yes\\[**x** 1\\]\n\nnext 2\n",
                List.of(), Map.of("yes", ""), List.of());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    public void unmatchedTerminatorIsConsumedWithOneDiagnostic(final Parser.SyntaxProfile profile) {
        verify(profile, "endif::[]\n\nafter", paragraphs("after"), "after\n",
                List.of("Unmatched preprocessor directive: 'endif::[]'"), Map.of(), List.of());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    public void invalidConditionIsNotEvaluatedAndDoesNotResolveDroppedIncludes(final Parser.SyntaxProfile profile) {
        verify(profile, "ifeval::[not an expression] trailing\n\nifdef::missing[]\ninclude::never.adoc[]\nendif::[]\n\ninclude::part.adoc[]",
                paragraphs("ifeval::[not an expression] trailing", "included"),
                "ifeval::\\[not an expression\\] trailing\n\nincluded\n", List.of(), Map.of(), List.of("part.adoc"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    public void inlineBodyIsNotReexecutedInHeader(final Parser.SyntaxProfile profile) {
        verify(profile, ":yes:\nifdef::yes[ifndef::no[*x* y]]\n\nafter",
                paragraphs("ifndef::no[<strong>x</strong> y]", "after"), "ifndef::no\\[**x** y\\]\n\nafter\n",
                List.of(), Map.of("yes", ""), List.of());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    public void validNestingCommaPlusEvaluationAndIncludesStaySinglePass(final Parser.SyntaxProfile profile) {
        verify(profile, ":yes:\n:other:\n:n: 2\n\nifdef::missing,yes[]\nifdef::yes+other[]\nifeval::[{n} >= 2]\ninclude::part.adoc[]\nendif::[]\nendif::[]\nendif::[]",
                paragraphs("included"), "included\n", List.of(), Map.of("yes", "", "other", "", "n", "2"), List.of("part.adoc"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    public void midlineDirectiveSpellingsAreProseNotExecutableBlocks(final Parser.SyntaxProfile profile) {
        verify(profile, ":flag:\n\nifdef::flag[]\ntext ifdef::foo[]\nendif::flag[]\n\nAfter.",
                paragraphs("text ifdef::foo[]", "After."), "text ifdef::foo\\[\\]\n\nAfter.\n",
                List.of(), Map.of("flag", ""), List.of());
        verify(profile, "text ifdef::foo[]\nhidden\nendif::[]\n\nAfter.",
                paragraphs("text ifdef::foo[]\nhidden", "After."), "text ifdef::foo\\[\\]\nhidden\n\nAfter.\n",
                List.of("Unmatched preprocessor directive: 'endif::[]'"), Map.of(), List.of());
        verify(profile, "text ifdef::foo[]\nhidden\n\nAfter.",
                paragraphs("text ifdef::foo[]\nhidden", "After."), "text ifdef::foo\\[\\]\nhidden\n\nAfter.\n",
                List.of(), Map.of(), List.of());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    public void escapedWholeLineDirectivesLoseOnlyTheirEscape(final Parser.SyntaxProfile profile) {
        verify(profile, "\\ifdef::foo[]\ntext\n\\endif::[]", paragraphs("ifdef::foo[]\ntext\nendif::[]"),
                "ifdef::foo\\[\\]\ntext\nendif::\\[\\]\n", List.of(), Map.of(), List.of());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    public void expandedInlineTextKeepsItsPhysicalSourceSpan(final Parser.SyntaxProfile profile) {
        final var spans = new ArrayList<SourceSpan>();
        final var input = ":yes:\n\nifdef::yes[ifndef::no[*x* {counter:seq}]]";
        final var document = new Parser(new Parser.Configuration().setSyntaxProfile(profile))
                .parse(input, new Parser.ParserContext(null, (element, span) -> spans.add(span)));
        assertEquals(paragraphs("ifndef::no[<strong>x</strong> 1]"), html(document));
        assertTrue(spans.contains(new SourceSpan(null, 3, 3, "ifdef::yes[ifndef::no[*x* {counter:seq}]]")), spans.toString());
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    public void configuredValuesRemainOverridableDefaults(final Parser.SyntaxProfile profile) {
        final var warnings = new ArrayList<String>();
        final var parser = new Parser(new Parser.Configuration().setSyntaxProfile(profile).setGlobalAttributes(Map.of("yes", "configured"))
                .setWarning(warnings::add));
        final var document = parser.parse(":yes: local\n\nifeval::[\"{yes}\" == \"local\"]\nkept\nendif::[]", new Parser.ParserContext(null));
        assertEquals(Map.of("yes", "local", "authorcount", "0"), document.header().attributes());
        assertEquals(paragraphs("kept"), html(document));
        assertEquals(List.of(), warnings);
    }

    @Test
    public void boundedPreprocessorReplacesInlineBodyOnceAndKeepsRawOriginsAndAttributes() {
        final var warnings = new ArrayList<String>();
        final var scanner = new TextScanner();
        final var parser = new ConditionalParser(scanner, new ParserSibling(Map.of(), scanner), Map.of(), warnings::add);
        final var source = List.of("ifdef::yes[ifndef::yes[*x* {counter:seq}]]", "tail");
        final var reader = new Reader(source, null, (element, span) -> { });
        final var attributes = new HashMap<>(Map.of("yes", ""));
        parser.evaluate(reader, 1, attributes);
        assertEquals(List.of("ifndef::yes[*x* {counter:seq}]", "tail"), reader.getNextLines());
        assertEquals(source, reader.getOriginalLines());
        assertEquals(0, reader.getLineOffset());
        assertEquals(Map.of("yes", ""), attributes);
        assertEquals(List.of(), warnings);
    }

    @Test
    public void strictRecognitionAndUnmatchedRecoveryUseScannerHook() {
        final var scans = new ArrayList<String>();
        final var scanner = new TextScanner() {
            @Override
            public int conditionalDirectiveBracket(final String line, final int from) {
                scans.add(line);
                return super.conditionalDirectiveBracket(line, from);
            }
        };
        final var warnings = new ArrayList<String>();
        final var parser = new ConditionalParser(scanner, new ParserSibling(Map.of(), scanner), Map.of(), warnings::add);
        assertFalse(parser.isDirective("ifdef::yes[] trailing"));
        assertFalse(parser.isDirective("ifeval::[broken] trailing"));
        assertTrue(parser.isDirective("ifdef::yes[content]  "));
        final var reader = new Reader(List.of("endif::[]", "endif::[] trailing", "after"));
        parser.evaluate(reader, 3, Map.of());
        assertEquals(List.of("endif::[] trailing", "after"), reader.getNextLines());
        assertEquals(List.of("Unmatched preprocessor directive: 'endif::[]'"), warnings);
        assertEquals(List.of("ifdef::yes[] trailing", "ifeval::[broken] trailing", "ifdef::yes[content]  ", "endif::[]", "endif::[] trailing"), scans);
    }

    @Test
    public void commentsAndVerbatimAttributeIsolationStayUnchanged() {
        final var scanner = new TextScanner();
        final var warnings = new ArrayList<String>();
        final var parser = new ConditionalParser(scanner, new ParserSibling(Map.of(), scanner), Map.of(), warnings::add);
        final var source = List.of(":yes:", "ifdef::yes[wrong]", "ifndef::yes[right]");
        final var reader = new Reader(source, null, (element, span) -> { });
        parser.evaluate(reader, source.size(), Map.of(), ConditionalParser.ReadContext.VERBATIM);
        assertEquals(List.of(":yes:", "right"), reader.getNextLines());
        final var comment = new Reader(List.of("endif::[]", "ifdef::yes[ifndef::no[x]]"));
        parser.evaluate(comment, 2, Map.of(), ConditionalParser.ReadContext.COMMENT);
        assertEquals(List.of("endif::[]", "ifdef::yes[ifndef::no[x]]"), comment.getNextLines());
        assertEquals(List.of(), warnings);
    }

    private void verify(final Parser.SyntaxProfile profile, final String input, final String expectedHtml,
                        final String expectedMarkdown, final List<String> expectedWarnings,
                        final Map<String, String> expectedAttributes, final List<String> expectedCalls) {
        final var warnings = new ArrayList<String>();
        final var calls = new ArrayList<String>();
        final var spans = new ArrayList<SourceSpan>();
        final RelativeContentResolver resolver = (parent, ref, charset) -> {
            calls.add(ref);
            assertEquals("part.adoc", ref);
            return Optional.of(new RelativeContentResolver.Resolved(Path.of("virtual", ref), List.of("included")));
        };
        final var document = new Parser(new Parser.Configuration().setSyntaxProfile(profile).setWarning(warnings::add))
                .parse(input, new Parser.ParserContext(resolver, (element, span) -> spans.add(span)));
        final var allExpectedAttributes = new HashMap<>(expectedAttributes);
        allExpectedAttributes.put("authorcount", "0");
        assertEquals(allExpectedAttributes, document.header().attributes());
        assertEquals(expectedHtml, html(document));
        final var markdown = new GithubFlavoredMarkdownRenderer();
        markdown.visit(document);
        assertEquals(expectedMarkdown, markdown.result());
        assertEquals(allExpectedAttributes, document.header().attributes());
        assertEquals(expectedWarnings, warnings);
        assertEquals(expectedCalls, calls);
        assertFalse(spans.isEmpty());
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private String paragraphs(final String... contents) {
        final var result = new StringBuilder();
        for (final var content : contents) {
            result.append(" <div class=\"paragraph\">\n <p>").append(content).append("</p>\n </div>\n");
        }
        return result.toString();
    }
}

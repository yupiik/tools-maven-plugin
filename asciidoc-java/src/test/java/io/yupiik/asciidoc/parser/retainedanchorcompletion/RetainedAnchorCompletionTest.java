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
package io.yupiik.asciidoc.parser.retainedanchorcompletion;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.model.UnOrderedList;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import io.yupiik.asciidoc.renderer.markdown.GithubFlavoredMarkdownRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RetainedAnchorCompletionTest {
    private static final String PREFIX = "*[[[ref, Styled *Reference*]]] text* ";
    private static final String SOURCE = PREFIX + "<<ref>>";
    private static final String TABLE = "[cols=\"a,d\"]\n|===\n|*[[[ref]]] cell* |see <<ref>>";
    private static final String HTML_PREFIX = "<strong>[<a id=\"ref\"></a>] text* ";
    private static final String HTML_REF = "<a href=\"#ref\">[ref]</a>";
    private static final String MD_PREFIX = "**\\[<a id=\"ref\"></a>\\] text\\* ";
    private static final String MD_REF = "[\\[ref\\]](#ref)";

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void ordinaryNativeCaptureMatchesRubyIncludingItsUnbalancedStyle(final Parser.SyntaxProfile profile) {
        final var doc = parse(SOURCE, profile);
        assertEquals(HTML_PREFIX + HTML_REF, paragraph(html(doc)));
        assertEquals(MD_PREFIX + MD_REF + "\n", markdown(doc));
        assertFalse(html(doc).contains("</strong>"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void counterForcedNativeCaptureConsumesTheWholeField(final Parser.SyntaxProfile profile) {
        final var doc = parse(SOURCE + " {counter:seq}", profile);
        assertEquals(HTML_PREFIX + HTML_REF + " 1", paragraph(html(doc)));
        assertEquals(MD_PREFIX + MD_REF + " 1\n", markdown(doc));
        assertEquals(html(doc), html(doc));
        assertEquals(markdown(doc), markdown(doc));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void ordinaryDefaultTableCellKeepsItsNativeReference(final Parser.SyntaxProfile profile) {
        final var doc = parse(TABLE + "\n|===", profile);
        assertEquals("| **\\[<a id=\"ref\"></a>\\] cell** | see " + MD_REF + " |\n| --- | --- |\n", markdown(doc));
        assertTrue(html(doc).contains("see " + HTML_REF));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void retainedDefaultTableCellDispatchesItsEncodedReference(final Parser.SyntaxProfile profile) {
        final var doc = parse(TABLE + " {counter:seq}\n|===", profile);
        assertEquals("| **\\[<a id=\"ref\"></a>\\] cell** | see " + MD_REF + " 1 |\n| --- | --- |\n", markdown(doc));
        assertTrue(html(doc).contains("see " + HTML_REF + " 1"));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void escapedReferenceIsLiteralRatherThanAnEncodedMacro(final Parser.SyntaxProfile profile) {
        final var doc = parse(PREFIX + "\\<<ref>>", profile);
        assertEquals(HTML_PREFIX + "&lt;&lt;ref&gt;&gt;", paragraph(html(doc)));
        assertEquals(MD_PREFIX + "&lt;&lt;ref&gt;&gt;\n", markdown(doc));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void unresolvedReferenceUsesTheExistingFallback(final Parser.SyntaxProfile profile) {
        final var doc = parse(PREFIX + "<<missing>>", profile);
        assertEquals(HTML_PREFIX + "<a href=\"#missing\">[missing]</a>", paragraph(html(doc)));
        assertEquals(MD_PREFIX + "[\\[missing\\]](#missing)\n", markdown(doc));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void explicitReferenceLabelConsumesItsOwnNestedQuoteEdges(final Parser.SyntaxProfile profile) {
        final var doc = parse(PREFIX + "<<ref, explicit _label_>>", profile);
        assertEquals(HTML_PREFIX + "<a href=\"#ref\">explicit <em>label</em></a>", paragraph(html(doc)));
        assertEquals(MD_PREFIX + "[explicit *label*](#ref)\n", markdown(doc));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void formattedReferenceBeforeAnAttribute(final Parser.SyntaxProfile profile) {
        final var doc = parse(":x: v\n\n<<a,`b`>> in {x}.", profile);
        assertEquals("<a href=\"#a\"><code>b</code></a> in v.", paragraph(html(doc)));
        assertEquals("[`b`](#a) in v.\n", markdown(doc));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void formattedReferenceKeepsShorthandTargetInBothExecutionPaths(final Parser.SyntaxProfile profile) {
        final var source = ":x: v\n\n<<guide.adoc, _read_ `this`>> in {x}.";
        final var doc = parse(source, profile);
        assertEquals("<a href=\"#guide.adoc\"><em>read</em> <code>this</code></a> in v.", paragraph(html(doc)));
        assertEquals("[*read* `this`](#guide.adoc) in v.\n", markdown(doc));

        final var retained = parse(source + " {counter:seq}", profile);
        assertEquals("<a href=\"#guide.adoc\"><em>read</em> <code>this</code></a> in v. 1", paragraph(html(retained)));
        assertEquals("[*read* `this`](#guide.adoc) in v. 1\n", markdown(retained));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void authoredEntitiesKeepTheExistingBackendStageContracts(final Parser.SyntaxProfile profile) {
        final var doc = parse(PREFIX + "&lt;&lt;ref&gt;&gt; &amp; &#60;", profile);
        assertEquals(HTML_PREFIX + HTML_REF + " &amp; &#60;", paragraph(html(doc)));
        assertEquals(MD_PREFIX + "&amp;lt;&amp;lt;ref&amp;gt;&amp;gt; &amp;amp; &amp;#60;\n", markdown(doc));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void codeRunsMacrosWhileOriginalPassSlotsRemainOpaque(final Parser.SyntaxProfile profile) {
        final var doc = parse(PREFIX + "`<<ref>>` pass:[<<ref>>]", profile);
        assertEquals(HTML_PREFIX + "<code>" + HTML_REF + "</code> <<ref>>", paragraph(html(doc)));
        assertEquals(MD_PREFIX + "`" + MD_REF + "` <<ref>>\n", markdown(doc));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void wholeFieldSlotsDoNotConsumeAnIdenticallySpelledOutsideSlot(final Parser.SyntaxProfile profile) {
        final var doc = parse("*[[[ref, pass:[A] *Reference*]]] text* pass:[A] <<ref>> {counter:seq}", profile);
        assertEquals(HTML_PREFIX + "A " + HTML_REF + " 1", paragraph(html(doc)));
        assertEquals(MD_PREFIX + "A " + MD_REF + " 1\n", markdown(doc));
    }

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void physicalLineCancellationDoesNotBalanceTheConsumedEdge(final Parser.SyntaxProfile profile) {
        final var doc = parse(":attribute-missing: drop-line\n\n" + SOURCE + "\n{missing}\nafter {counter:seq}", profile);
        assertEquals(HTML_PREFIX + HTML_REF + "\nafter 1", paragraph(html(doc)));
        assertEquals(MD_PREFIX + MD_REF + "\nafter 1\n", markdown(doc));
    }

    @Test
    void loweringKeepsTheNativeLeafItsWholeTypedFieldAndVisibleMapContract() {
        final var scanner = new TextScanner();
        final var parser = new InlineLeafParser(scanner);
        final var program = new NormalSubstitutionProgram(SOURCE, Map.of(), Map.of(), List.of(Family.values()),
                scanner, parser, false, Map.of());
        final var events = program.produce();
        final var anchor = events.stream().filter(NormalSubstitutionProgram.Leaf.class::isInstance)
                .map(NormalSubstitutionProgram.Leaf.class::cast).map(NormalSubstitutionProgram.Leaf::element)
                .filter(Text.class::isInstance).map(Text.class::cast).findFirst().orElseThrow();
        assertEquals("", anchor.value());
        assertEquals(List.of(), anchor.style());
        assertEquals(Map.of("id", "ref", "bibliography", "", "reftext", "Styled *Reference"), anchor.options());
        assertEquals(ParsingOptions.AnchorSyntax.BIBLIOGRAPHY, ParsingOptions.anchorSyntax(anchor.options()));
        final var field = ParsingOptions.anchorField(anchor.options());
        assertNotNull(field);
        assertEquals("[[[ref, Styled *Reference]]]", field.source().text());
        assertEquals(1, field.events().stream().filter(NormalSubstitutionProgram.Edge.class::isInstance).count());
        assertSame(field, ParsingOptions.anchorField(ParsingOptions.project(Map.copyOf(anchor.options()), anchor.options())));
        assertEquals(anchor.options().hashCode(), Map.copyOf(anchor.options()).hashCode());
    }

    @Test
    void replacingReftextDoesNotRenderAStaleNativeField() {
        final var scanner = new TextScanner();
        final var parser = new InlineLeafParser(scanner);
        final var program = new NormalSubstitutionProgram(SOURCE, Map.of(), Map.of(), List.of(Family.values()),
                scanner, parser, false, Map.of());
        final var anchor = program.produce().stream().filter(NormalSubstitutionProgram.Leaf.class::isInstance)
                .map(NormalSubstitutionProgram.Leaf.class::cast).map(NormalSubstitutionProgram.Leaf::element)
                .filter(Text.class::isInstance).map(Text.class::cast).findFirst().orElseThrow();
        final var entries = new HashMap<>(anchor.options());
        entries.put("reftext", "Replacement");
        final var options = ParsingOptions.project(entries, anchor.options(), Set.of("id", "bibliography"));
        final var doc = new Document(new Header("", List.of(), null, Map.of()), new Body(List.of(
                new UnOrderedList(List.of(new Paragraph(List.of(new Text(List.of(), "", options)), Map.of())), Map.of("", "bibliography")))));
        assertTrue(html(doc).contains("<a id=\"ref\"></a>[Replacement]"));
        assertTrue(markdown(doc).contains("<a id=\"ref\"></a>\\[Replacement\\]"));
        assertEquals(anchor.options().get("reftext"), "Styled *Reference");
    }

    @Test
    void equalVisibleReftextDoesNotManufactureNativeProvenance() {
        final var scanner = new TextScanner();
        final var parser = new InlineLeafParser(scanner);
        final var program = new NormalSubstitutionProgram(SOURCE, Map.of(), Map.of(), List.of(Family.values()),
                scanner, parser, false, Map.of());
        final var anchor = program.produce().stream().filter(NormalSubstitutionProgram.Leaf.class::isInstance)
                .map(NormalSubstitutionProgram.Leaf.class::cast).map(NormalSubstitutionProgram.Leaf::element)
                .filter(Text.class::isInstance).map(Text.class::cast).findFirst().orElseThrow();
        final var copied = ParsingOptions.project(Map.copyOf(anchor.options()), anchor.options());
        final var overridden = ParsingOptions.project(copied, Map.of("reftext", anchor.options().get("reftext")), Set.of("reftext"));
        assertEquals(copied, overridden);
        assertTrue(ParsingOptions.anchorField(copied).nativeReftext());
        assertFalse(ParsingOptions.anchorField(overridden).nativeReftext());
        assertEquals(ParsingOptions.anchorField(copied).events(), ParsingOptions.anchorField(overridden).events());
    }

    @Test
    void manualAnchorOptionsDoNotAcquireNativeFieldOrSyntax() {
        final var options = Map.of("id", "manual", "bibliography", "", "reftext", "Manual");
        final var doc = new Document(new Header("", List.of(), null, Map.of()),
                new Body(List.of(new Paragraph(List.of(new Text(List.of(), "", options)), Map.of()))));
        assertEquals("<a id=\"manual\"></a>[Manual]", paragraph(html(doc)));
        assertEquals("<a id=\"manual\"></a>\\[Manual\\]\n", markdown(doc));
        assertEquals(null, ParsingOptions.anchorField(options));
        assertEquals(null, ParsingOptions.anchorSyntax(options));
    }

    private Document parse(final String source, final Parser.SyntaxProfile profile) {
        return new Parser(new Parser.Configuration().setSyntaxProfile(profile)).parse(source, new Parser.ParserContext(null));
    }

    private String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }

    private String markdown(final Document document) {
        final var renderer = new GithubFlavoredMarkdownRenderer();
        renderer.visit(document);
        return renderer.result();
    }

    private String paragraph(final String html) {
        final int start = html.indexOf("<p>") + 3;
        return html.substring(start, html.indexOf("</p>", start));
    }
}

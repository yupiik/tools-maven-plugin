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
package io.yupiik.asciidoc.parser.performanceclassification;

import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.parser.Parser;
import io.yupiik.asciidoc.parser.SourceSpan;
import io.yupiik.asciidoc.parser.extension.InlineStage;
import io.yupiik.asciidoc.parser.extension.ParseAttempt;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class DecliningClassificationHtmlTest {
    private static final List<String> SOURCES = List.of(
            "ordinary BODY\nsecond physical line", "*bold* _em_ `code &amp;`", "{name} <tag> &amp;",
            "line +\nnext", "line  \nnext", "+literal+ ++literal++ +++<b>raw</b>+++",
            "pass:q[*bold*] pass:m[footnote:[note]]", "pass:normal[*{name}*]",
            "{counter:seq} pass:a[{counter:seq}] {counter2:seq}",
            "link:https://example.test[{counter:seq}] pass:m[footnote:[{counter:seq}]]",
            "[subs=-macros]\nordinary BODY\nnext", "[subs=+attributes]\n{name} {missing}",
            "[[ref]]\n== Heading\n\nxref:ref[label] footnote:[note]");

    @ParameterizedTest
    @EnumSource(Parser.SyntaxProfile.class)
    void decliningRecognizersPreserveHtmlAndDoNotTurnClassificationIntoAnEffect(final Parser.SyntaxProfile profile) {
        for (final var stage : InlineStage.values()) {
            for (final var precedence : Precedence.values()) {
                final var globals = new LinkedHashMap<>(Map.of("name", "value"));
                final var calls = new ArrayList<String>();
                final var configuration = new Parser.Configuration().setSyntaxProfile(profile).setGlobalAttributes(globals)
                        .registerInlineParser("declining-classification", stage, precedence, () -> input -> {
                            calls.add("declined");
                            return ParseAttempt.decline();
                        });
                final var parser = new Parser(configuration);
                for (final var source : SOURCES) {
                    final var expected = new Parser(new Parser.Configuration().setSyntaxProfile(profile).setGlobalAttributes(Map.of("name", "value")))
                            .parse(source, new Parser.ParserContext(null));
                    final var spans = new IdentityHashMap<Element, SourceSpan>();
                    final var document = parser.parse(source, new Parser.ParserContext(null, spans::put));
                    final var before = new IdentityHashMap<>(spans);
                    final var output = html(document);
                    assertEquals(html(expected), output, profile + ":" + stage + ":" + precedence + ":" + source);
                    assertEquals(output, html(document), "Fresh writer sessions must not share counter/pass effects");
                    assertEquals(before, spans, "Rendering must not mutate the producer's backing source map");
                    assertFalse(spans.isEmpty(), source);
                    assertEquals(Map.of("name", "value"), globals);
                }
                assertTrue(!calls.isEmpty(), "Declining recognizers must actually run");
            }
        }
    }

    private static String html(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer();
        renderer.visit(document);
        return renderer.result();
    }
}

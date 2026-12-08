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
package io.yupiik.asciidoc.parser.performancescopes;

import io.yupiik.asciidoc.model.Body;
import io.yupiik.asciidoc.model.Document;
import io.yupiik.asciidoc.model.Header;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.substitution.SubstitutionParser;
import io.yupiik.asciidoc.renderer.html.AsciidoctorLikeHtmlRenderer;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;

class LexicalEnvironmentReuseTest {
    @Test
    void mergedDefaultsRemainConstructionTimeValuesAcrossInvocations() {
        final var attributes = new HashMap<>(Map.of("name", "local"));
        final var defaults = new HashMap<>(Map.of("name", "default", "imagesdir", "original"));
        final var document = document(attributes, defaults);
        attributes.put("name", "changed");
        defaults.put("imagesdir", "changed");
        final var first = render(document);
        assertTrue(first.contains("<strong>local</strong>"), first);
        assertTrue(first.contains("src=\"original/a.png\""), first);
        assertEquals(first, render(document));
    }

    @Test
    void explicitUnsetDoesNotAcquireDefaultsWhenTheMergedEnvironmentIsReused() {
        final var attributes = AttributeEnvironment.copyOf(Map.of("name", "local", "imagesdir", "old"));
        attributes.remove("imagesdir");
        final var document = document(attributes, Map.of("imagesdir", "fallback"));
        attributes.put("imagesdir", "later");
        final var html = render(document);
        assertTrue(html.contains("src=\"a.png\""), html);
        assertFalse(html.contains("fallback/a.png"), html);
        assertEquals(html, render(document));
    }

    @Test
    void counterEffectsRemainWriterOwnedRatherThanCachedWithGrammarValues() {
        final var document = document(Map.of("name", "local"), Map.of("imagesdir", "original"));
        final var first = render(document);
        assertTrue(first.contains("1 <strong>local</strong>"), first);
        assertEquals(first, render(document));
    }

    @Test
    void concurrentFreshWritersCanReuseOneProgramWithoutSharingSessionEffects() throws Exception {
        final var document = document(Map.of("name", "local"), Map.of("imagesdir", "original"));
        final var executor = Executors.newFixedThreadPool(4);
        try {
            final var tasks = new ArrayList<Future<String>>();
            for (int i = 0; i < 16; i++) {
                tasks.add(executor.submit(() -> render(document)));
            }
            final var expected = tasks.get(0).get();
            for (final var task : tasks) {
                assertEquals(expected, task.get());
            }
        } finally {
            executor.shutdownNow();
        }
    }

    private static Document document(final Map<String, String> attributes, final Map<String, String> defaults) {
        final var source = "{counter:n} **{name}** image:a.png[]";
        final var scanner = new TextScanner();
        final var program = new NormalSubstitutionProgram(source, attributes, defaults,
                SubstitutionParser.orderedBlockFamilies(null), scanner, new InlineLeafParser(scanner), false, Map.of());
        final var paragraph = new Paragraph(List.of(new Text(List.of(), source, Map.of())),
                NormalSubstitutionProgram.retain(Map.of(), program));
        return new Document(new Header("", List.of(), null, Map.of()), new Body(List.of(paragraph)));
    }

    private static String render(final Document document) {
        final var renderer = new AsciidoctorLikeHtmlRenderer(new AsciidoctorLikeHtmlRenderer.Configuration()
                .setAttributes(Map.of("noheader", "true")));
        renderer.visit(document);
        return renderer.result();
    }
}

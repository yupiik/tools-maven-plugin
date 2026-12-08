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
package io.yupiik.asciidoc.conformance.corpus;

import io.yupiik.asciidoc.conformance.reference.FixtureSet;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

class PinnedCorpusTest {
    @TestFactory
    Stream<DynamicTest> corpusProvenanceAndGenerationStatus() {
        return corpus().map(fixture -> dynamicTest(fixture.id() + " [" + fixture.metadata("status") + "]", fixture::verifyIntegrity));
    }

    @TestFactory
    Stream<DynamicTest> selfContainedInputsRetainSelectedContent() {
        final var requiredText = Map.of(
                "tools-cli", List.of("plain Java application", "yupiik-tools-cli-$version-fatjar.jar"),
                "tools-diagram", List.of("Red Box", "Blue Box", "#aa4444", "#ccccff"),
                "fusion-graalvm", List.of("reachability-metadata.json", "arthur-maven-plugin", "System.out.println"),
                "fusion-handlebars", List.of("{{name}}", "{{{name}}}", "Raw block"),
                "quarkus-concept-summary", List.of("concepts, how-tos, tutorials, and references", "different user need"));
        return corpus().filter(fixture -> !fixture.blocked()).map(fixture -> dynamicTest(fixture.id() + " [legacy content retention, NOT full parity]", () -> {
            final var rendered = fixture.candidate();
            for (final var text : requiredText.get(fixture.id())) {
                assertTrue(rendered.contains(text), fixture.id() + " lost: " + text + "\n" + rendered);
            }
        }));
    }

    @Test
    void incompleteGuidesAreNotCountedAsCompleteRenders() {
        final var fixtures = corpus().toList();
        assertEquals(9, fixtures.size());
        assertEquals(5, fixtures.stream().filter(it -> !it.blocked()).count());
        assertEquals(4, fixtures.stream().filter(FixtureSet.Fixture::blocked).count());
        assertEquals(2, fixtures.stream().filter(it -> !it.blocked() && it.metadata("kind").equals("complete-document")).count());
        assertFalse(fixtures.stream().filter(FixtureSet.Fixture::blocked).anyMatch(it -> it.metadata("missing").equals("none")));
    }

    private Stream<FixtureSet.Fixture> corpus() {
        return Stream.of("tools", "fusion", "quarkus").flatMap(name -> FixtureSet.load("corpus/" + name).stream());
    }
}

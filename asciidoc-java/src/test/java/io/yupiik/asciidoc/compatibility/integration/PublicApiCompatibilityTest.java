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
package io.yupiik.asciidoc.compatibility.integration;

import io.yupiik.asciidoc.parser.Parser;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.spi.ToolProvider;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PublicApiCompatibilityTest {
    // User-approved Parser hook removals only; the captured API baseline is not regenerated.
    private static final String OLD_CONDITIONAL_FACTORY = "io.yupiik.asciidoc.parser.Parser#protected " +
            "io.yupiik.asciidoc.parser.ConditionalParser newConditionalParser(" +
            "io.yupiik.asciidoc.parser.internal.TextScanner, io.yupiik.asciidoc.parser.internal.ParserSibling, " +
            "java.util.Map<java.lang.String, java.lang.String>, java.util.function.Consumer<java.lang.String>);";
    private static final Set<String> APPROVED_REMOVALS = Set.of(
            "io.yupiik.asciidoc.parser.Parser#protected io.yupiik.asciidoc.parser.Parser(io.yupiik.asciidoc.parser.Parser$Configuration, io.yupiik.asciidoc.parser.internal.TextScanner);",
            "io.yupiik.asciidoc.parser.Parser#protected io.yupiik.asciidoc.parser.ConditionalParser newConditionalParser(io.yupiik.asciidoc.parser.internal.TextScanner, io.yupiik.asciidoc.parser.internal.ParserSibling, java.util.Map<java.lang.String, java.lang.String>, java.util.function.Consumer<java.lang.String>);",
            "io.yupiik.asciidoc.parser.Parser#protected java.util.List<io.yupiik.asciidoc.model.Table$ColumnSpec> parseColumnSpecs(java.lang.String);",
            "io.yupiik.asciidoc.parser.Parser#protected java.util.List<io.yupiik.asciidoc.model.Element> doInclude(java.nio.file.Path, io.yupiik.asciidoc.model.Macro, io.yupiik.asciidoc.parser.resolver.ContentResolver, io.yupiik.asciidoc.parser.internal.IncludeState, java.util.Map<java.lang.String, java.lang.String>, boolean);",
            "io.yupiik.asciidoc.parser.Parser#protected java.util.List<io.yupiik.asciidoc.model.Element> doInclude(java.nio.file.Path, io.yupiik.asciidoc.model.Macro, io.yupiik.asciidoc.parser.resolver.ContentResolver, io.yupiik.asciidoc.parser.internal.IncludeState, java.util.Map<java.lang.String, java.lang.String>, boolean, io.yupiik.asciidoc.parser.internal.Reader);",
            "io.yupiik.asciidoc.parser.Parser#protected boolean isAnchor(io.yupiik.asciidoc.model.Text);",
            "io.yupiik.asciidoc.parser.Parser#protected io.yupiik.asciidoc.parser.internal.Reader subReader(io.yupiik.asciidoc.parser.internal.Reader, java.nio.file.Path, java.util.List<java.lang.String>);",
            "io.yupiik.asciidoc.parser.Parser#protected void reportSource(io.yupiik.asciidoc.parser.SourceListener, java.util.List<io.yupiik.asciidoc.model.Element>, java.util.List<io.yupiik.asciidoc.parser.SourceSpan>);",
            "io.yupiik.asciidoc.parser.Parser#protected io.yupiik.asciidoc.parser.SourceSpan sourceSpan(io.yupiik.asciidoc.parser.internal.Reader, int, int);");

    @Test
    void approvedRemovalsAreExactDeclarationsOnly() {
        assertEquals(9, APPROVED_REMOVALS.size());
        assertTrue(APPROVED_REMOVALS.contains(OLD_CONDITIONAL_FACTORY));
        assertFalse(APPROVED_REMOVALS.contains(OLD_CONDITIONAL_FACTORY.replace("internal.TextScanner", "scanner.TextScanner")));
        assertFalse(APPROVED_REMOVALS.contains(OLD_CONDITIONAL_FACTORY.replace("newConditionalParser(", "anotherFactory(")));
    }

    @Test
    void retainsBaselinePublicAndProtectedDeclarations() throws IOException, URISyntaxException {
        final var baseline = "/compatibility/integration/public-api.txt";
        final String text;
        try (final var stream = getClass().getResourceAsStream(baseline)) {
            assertNotNull(stream, baseline);
            text = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        final var classes = new ArrayList<String>();
        final var expected = new ArrayList<String>();
        String currentType = "";
        for (final var line : text.lines().toList()) {
            if (line.startsWith("# class ")) {
                currentType = line.substring("# class ".length());
                classes.add(currentType);
            } else if (!line.startsWith(" ") && line.endsWith("{")) {
                expected.add(currentType + "#" + line.trim());
            } else if (line.startsWith("  public ") || line.startsWith("  protected ")) {
                expected.add(currentType + "#" + line.trim());
            }
        }
        assertTrue(classes.size() > 25, "Baseline must cover models as well as parser/rendering APIs");
        assertTrue(expected.size() > 100, "An empty API inventory must not pass");

        final var arguments = new ArrayList<String>();
        arguments.add("-protected");
        arguments.add("-classpath");
        arguments.add(Path.of(Parser.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString());
        arguments.addAll(classes);
        final var output = new StringWriter();
        try (final var writer = new PrintWriter(output)) {
            final var javap = ToolProvider.findFirst("javap").orElseThrow(() -> new IllegalStateException("A JDK is required"));
            assertEquals(0, javap.run(writer, writer, arguments.toArray(String[]::new)), output.toString());
        }
        final var actual = new HashSet<String>();
        int typeIndex = -1;
        for (final var line : output.toString().lines().toList()) {
            if (!line.startsWith(" ") && line.endsWith("{")) {
                typeIndex++;
                actual.add(classes.get(typeIndex) + "#" + line.trim());
            } else if (line.startsWith("  public ") || line.startsWith("  protected ")) {
                actual.add(classes.get(typeIndex) + "#" + line.trim());
            }
        }
        assertEquals(classes.size(), typeIndex + 1, output.toString());
        final var removed = expected.stream().filter(line -> !actual.contains(line))
                .filter(line -> !APPROVED_REMOVALS.contains(line))
                .toList();
        assertTrue(removed.isEmpty(), () -> "Removed or changed baseline declarations: " + removed);
    }
}

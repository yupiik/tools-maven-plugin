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
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.resolver.RelativeContentResolver;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

class IncludeOriginCompatibilityTest {
    @Test
    void fullDocumentKeepsSuppliedVirtualPathForInitialBodyInclude() {
        final var file = Path.of("virtual", "docs", "root.adoc");
        final var parents = new ArrayList<Path>();
        final RelativeContentResolver resolver = (parent, reference, charset) -> {
            parents.add(parent);
            return Optional.of(new RelativeContentResolver.Resolved(
                    Path.of("virtual", "docs", "parts", "child.adoc"), List.of("Resolved child.")));
        };
        new Parser().parse(file, List.of("= Document", "", "include::parts/child.adoc[]"), new Parser.ParserContext(resolver));
        assertEquals(List.of(file), parents, "The top-level path is authoritative even without source tracking");
    }

    @Test
    void bodyReaderKeepsItsVirtualPathForInitialInclude() {
        final var file = Path.of("virtual", "docs", "root.adoc");
        final var parents = new ArrayList<Path>();
        final RelativeContentResolver resolver = (parent, reference, charset) -> {
            parents.add(parent);
            return Optional.of(new RelativeContentResolver.Resolved(
                    Path.of("virtual", "docs", "parts", "child.adoc"), List.of("Resolved child.")));
        };
        new Parser().parseBody(new Reader(List.of("include::parts/child.adoc[]"), file, null), resolver, new HashMap<>());
        assertEquals(List.of(file), parents);
    }
}

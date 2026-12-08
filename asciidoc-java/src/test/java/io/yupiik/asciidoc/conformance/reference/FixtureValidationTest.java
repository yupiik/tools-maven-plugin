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
package io.yupiik.asciidoc.conformance.reference;

import org.junit.jupiter.api.Test;

import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertThrows;

class FixtureValidationTest {
    @Test
    void changedSourceDigestCannotBeSilentlyBlessed() {
        final var fixture = copyReadyFixture();
        fixture.manifest().setProperty(fixture.id() + ".sha256", "0".repeat(64));
        assertThrows(AssertionError.class, fixture::verifyIntegrity);
    }

    @Test
    void unknownStatusIsNotAConformancePass() {
        final var fixture = copyReadyFixture();
        fixture.manifest().setProperty(fixture.id() + ".status", "unsupported-but-passing");
        assertThrows(AssertionError.class, fixture::verifyIntegrity);
    }

    @Test
    void provenanceIsRequired() {
        final var fixture = copyReadyFixture();
        fixture.manifest().remove(fixture.id() + ".origin");
        assertThrows(AssertionError.class, fixture::verifyIntegrity);
    }

    @Test
    void incompleteCorpusCannotBeRenderedOrReadAsAnOracle() {
        final var blocked = FixtureSet.load("corpus/quarkus").stream().filter(FixtureSet.Fixture::blocked).findFirst().orElseThrow();
        assertThrows(AssertionError.class, blocked::candidate);
        assertThrows(AssertionError.class, blocked::expected);
    }

    private static FixtureSet.Fixture copyReadyFixture() {
        final var original = FixtureSet.load("conformance/reference").get(0);
        final var metadata = new Properties();
        metadata.putAll(original.manifest());
        return new FixtureSet.Fixture(original.folder(), original.id(), metadata);
    }
}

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

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

class ReferenceFixtureTest {
    @TestFactory
    Stream<DynamicTest> recordedOracleIntegrity() {
        return FixtureSet.load("conformance/reference").stream()
                .map(fixture -> dynamicTest(fixture.id() + " [fixture integrity, NOT candidate parity]", fixture::verifyIntegrity));
    }

    @Test
    void referenceInventoryIsExplicit() {
        final var fixtures = FixtureSet.load("conformance/reference");
        assertEquals(16, fixtures.size());
        assertEquals(2, fixtures.stream().filter(it -> it.id().startsWith("pr264-")).count());
        assertEquals(4, fixtures.stream().filter(it -> it.id().startsWith("pr268-")).count());
        assertEquals(4, fixtures.stream().filter(it -> it.id().startsWith("pr280-")).count());
        assertTrue(fixtures.stream().noneMatch(FixtureSet.Fixture::blocked));
    }
}

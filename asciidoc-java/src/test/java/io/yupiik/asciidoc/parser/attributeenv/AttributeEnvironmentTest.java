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
package io.yupiik.asciidoc.parser.attributeenv;

import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class AttributeEnvironmentTest {
    @Test
    void absenceHasThreeStatesWithoutChangingMapContract() {
        final var attributes = AttributeEnvironment.copyOf(Map.of());
        assertFalse(AttributeEnvironment.isExplicitlyUnset(attributes, "imagesdir"));
        attributes.remove("imagesdir");
        assertTrue(AttributeEnvironment.isExplicitlyUnset(attributes, "imagesdir"));
        assertFalse(attributes.containsKey("imagesdir"));
        assertNull(attributes.get("imagesdir"));
        assertEquals(Map.of(), attributes);
        assertEquals(attributes, Map.of());
        assertEquals(Map.of().hashCode(), attributes.hashCode());
        assertTrue(attributes.keySet().isEmpty());
        assertTrue(attributes.values().isEmpty());
        final var snapshot = AttributeEnvironment.copyOf(attributes);
        attributes.put("imagesdir", "");
        assertFalse(AttributeEnvironment.isExplicitlyUnset(attributes, "imagesdir"));
        assertTrue(attributes.containsKey("imagesdir"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(snapshot, "imagesdir"));
    }

    @Test
    void commitsRemoveIntentionalKeysButNotUnrelatedKeys() {
        final var destination = AttributeEnvironment.copyOf(Map.of("old", "one", "unrelated", "keep"));
        final var batch = AttributeEnvironment.copyOf(Map.of("new", "two"));
        batch.remove("old");
        batch.remove("absent-global");
        final var ordinary = AttributeEnvironment.copyOf(Map.of("old", "stay"));
        ordinary.putAll(batch); // normal Map.putAll copies entries, not semantic removals
        assertEquals("stay", ordinary.get("old"));
        assertFalse(AttributeEnvironment.isExplicitlyUnset(ordinary, "old"));
        AttributeEnvironment.commit(destination, batch);
        assertEquals(Map.of("new", "two", "unrelated", "keep"), destination);
        assertTrue(AttributeEnvironment.isExplicitlyUnset(destination, "old"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(destination, "absent-global"));
        final var copy = AttributeEnvironment.copyOf(Map.of());
        AttributeEnvironment.commit(copy, destination);
        assertTrue(AttributeEnvironment.isExplicitlyUnset(copy, "old"));
    }

    @Test
    void projectedUnsetKeepsOptionEntriesAndIsIndependentOfLaterAssignments() {
        final var attributes = AttributeEnvironment.copyOf(Map.of());
        attributes.remove("sectids");
        final var projected = AttributeEnvironment.projectUnset(Map.of("id", "explicit"), attributes, "sectids");
        assertEquals(Map.of("id", "explicit"), projected);
        attributes.put("sectids", "");
        assertTrue(AttributeEnvironment.isExplicitlyUnset(projected, "sectids"));
        assertFalse(AttributeEnvironment.isExplicitlyUnset(attributes, "sectids"));
    }

    @Test
    void liveFacadeAndMapViewsKeepMutationIntent() {
        final var caller = new LinkedHashMap<>(Map.of("imagesdir", "one", "sectids", ""));
        final var attributes = AttributeEnvironment.track(caller);
        assertSame(attributes, AttributeEnvironment.track(attributes));
        attributes.keySet().remove("imagesdir");
        assertFalse(caller.containsKey("imagesdir"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(attributes, "imagesdir"));
        attributes.entrySet().iterator().next().setValue("set");
        assertEquals("set", caller.get("sectids"));
        attributes.clear();
        assertTrue(caller.isEmpty());
        assertTrue(AttributeEnvironment.isExplicitlyUnset(attributes, "sectids"));
        attributes.compute("imagesdir", (key, value) -> "two");
        assertEquals("two", caller.get("imagesdir"));
        assertFalse(AttributeEnvironment.isExplicitlyUnset(attributes, "imagesdir"));
        assertThrows(NullPointerException.class, () -> attributes.put("bad", null));
    }
}

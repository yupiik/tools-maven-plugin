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

import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.extension.AttributeSnapshot;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ImmutableAttributeValuesTest {
    @Test
    void snapshotsShareFrozenValuesUntilOneFacadeChanges() {
        final var root = AttributeEnvironment.copyOf(Map.of("a", "one"));
        final var child = AttributeEnvironment.copyOf(root);
        final var rootValues = root.immutableValues();
        assertSame(rootValues, root.immutableValues());
        assertSame(rootValues, child.immutableValues());
        assertSame(rootValues, AttributeSnapshot.of(root).values());
        child.put("a", "two");
        assertEquals(Map.of("a", "two"), child.immutableValues());
        assertSame(rootValues, root.immutableValues());
        root.put("b", "three");
        assertEquals(Map.of("a", "one", "b", "three"), root.immutableValues());
        assertEquals(Map.of("a", "one"), rootValues);
        assertEquals(Map.of("a", "two"), child.immutableValues());
    }

    @Test
    void iteratorAndDefaultMapMutationsInvalidateOnlyTheChangingSnapshot() {
        final var root = AttributeEnvironment.copyOf(Map.of("a", "one", "b", "two"));
        final var first = root.immutableValues();
        root.entrySet().iterator().next().setValue("changed");
        assertNotEquals(first, root.immutableValues());
        final var second = root.immutableValues();
        final var iterator = root.entrySet().iterator();
        iterator.next();
        iterator.remove();
        assertEquals(1, root.immutableValues().size());
        assertEquals(2, second.size());
        root.replaceAll((key, value) -> "replaced");
        assertTrue(root.immutableValues().containsValue("replaced"));
        root.compute("c", (key, value) -> "computed");
        final var beforeClear = root.immutableValues();
        root.clear();
        assertEquals(Map.of(), root.immutableValues());
        assertEquals(2, beforeClear.size());
        assertEquals(Map.of("a", "one", "b", "two"), first);
    }

    @Test
    void deltaChainsAndTheirFrozenEntrySetsAreIndependent() {
        final var seed = new LinkedHashMap<String, String>();
        for (int i = 0; i < 32; i++) {
            seed.put("key" + i, "value" + i);
        }
        var root = AttributeEnvironment.copyOf(seed);
        final var first = root.immutableValues();
        for (int i = 0; i < 24; i++) {
            final var parent = root;
            final var before = parent.immutableValues();
            root = AttributeEnvironment.copyOf(parent);
            root.put("key" + i, "new" + i);
            assertSame(before, parent.immutableValues());
            assertEquals("value" + i, before.get("key" + i));
            assertEquals("new" + i, root.immutableValues().get("key" + i));
        }
        assertEquals(seed, first);
        final var entries = root.immutableValues().entrySet();
        assertThrows(UnsupportedOperationException.class, () -> entries.iterator().next().setValue("bad"));
        assertThrows(UnsupportedOperationException.class, entries::clear);
    }

    @Test
    void unsetOnlyChangesRemainSeparateFromVisibleSnapshotSharing() {
        final var root = AttributeEnvironment.copyOf(Map.of("a", "one"));
        final var visible = root.immutableValues();
        root.remove("imagesdir");
        assertSame(visible, root.immutableValues());
        final var extension = AttributeSnapshot.of(root);
        final var options = ParsingOptions.withPhysicalLineBoundaries(root);
        root.put("imagesdir", "later");
        assertEquals(Map.of("a", "one"), extension.values());
        assertTrue(extension.isExplicitlyUnset("imagesdir"));
        assertTrue(ParsingOptions.isExplicitlyUnset(options, "imagesdir"));
        assertEquals(Map.of("a", "one"), options);
        assertEquals("later", root.get("imagesdir"));
    }

    @Test
    void callerOwnedTrackingNeverCachesAcrossExternalMutations() {
        final var caller = new HashMap<>(Map.of("a", "one"));
        final var tracked = AttributeEnvironment.track(caller);
        final var first = tracked.immutableValues();
        caller.put("a", "two");
        assertEquals(Map.of("a", "two"), tracked.immutableValues());
        assertEquals(Map.of("a", "one"), first);
        final var snapshot = AttributeSnapshot.of(tracked);
        caller.clear();
        assertEquals(Map.of("a", "two"), snapshot.values());
        assertTrue(tracked.immutableValues().isEmpty());
    }

    @Test
    void nullRestrictionsMatchImmutableMapConstruction() {
        final var caller = new HashMap<String, String>();
        caller.put("a", null);
        final var owned = AttributeEnvironment.copyOf(caller);
        assertThrows(NullPointerException.class, owned::immutableValues);
        owned.put("a", "valid");
        assertEquals(Map.of("a", "valid"), owned.immutableValues());
        assertThrows(NullPointerException.class, () -> owned.put("a", null));
        assertEquals(Map.of("a", "valid"), owned.immutableValues());
    }
}

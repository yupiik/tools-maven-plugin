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
package io.yupiik.asciidoc.parser.performanceattributetransfer;

import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

import static org.junit.jupiter.api.Assertions.*;

class AttributeTransferTest {
    @Test
    void ownedCommitsPreserveOrderIdentityUnsetsAndBothSidesCopiesAcrossBackingShapes() {
        for (final var size : List.of(4, 32)) {
            for (int sourceWrites = 0; sourceWrites <= 2; sourceWrites++) {
                for (int targetWrites = 0; targetWrites <= 2; targetWrites++) {
                    final var source = environment(size, sourceWrites);
                    final var target = environment(size, targetWrites);
                    final var replacement = new String(target.get("k0"));
                    source.put("k0", replacement);
                    source.remove("k1");
                    source.remove("missing");
                    source.put("added", "new");
                    target.put("unrelated", "keep");
                    target.remove("added");
                    final var sourceCopy = AttributeEnvironment.copyOf(source);
                    final var targetCopy = AttributeEnvironment.copyOf(target);
                    final var sourceBefore = new LinkedHashMap<>(source);
                    final var targetBefore = new LinkedHashMap<>(target);
                    final var immutableBefore = target.immutableValues();
                    final var expected = new LinkedHashMap<>(targetBefore);
                    expected.remove("k1");
                    expected.putAll(sourceBefore);

                    AttributeEnvironment.commit(target, source);

                    assertEquals(new ArrayList<>(expected.entrySet()), new ArrayList<>(target.entrySet()));
                    assertSame(replacement, target.get("k0"));
                    assertTrue(AttributeEnvironment.isExplicitlyUnset(target, "k1"));
                    assertTrue(AttributeEnvironment.isExplicitlyUnset(target, "missing"));
                    assertFalse(AttributeEnvironment.isExplicitlyUnset(target, "added"));
                    assertEquals(sourceBefore, source);
                    assertEquals(sourceBefore, sourceCopy);
                    assertEquals(targetBefore, targetCopy);
                    assertEquals(targetBefore, immutableBefore);
                    assertTrue(AttributeEnvironment.isExplicitlyUnset(targetCopy, "added"));
                    target.put("added", "target-only");
                    source.put("k0", "source-only");
                    assertEquals("new", sourceCopy.get("added"));
                    assertSame(replacement, sourceCopy.get("k0"));
                    assertFalse(targetCopy.containsKey("added"));
                }
            }
        }
    }

    @Test
    void sharedSiblingCommitKeepsLiveEntriesAndNonStructuralIteratorUpdates() {
        final var target = environment(32, 0);
        final var source = AttributeEnvironment.copyOf(target);
        final var iterator = target.entrySet().iterator();
        final var first = iterator.next();
        final var replacement = new String(source.get("k0"));
        source.put("k0", replacement);
        source.put("k1", "second");
        final var frozen = AttributeEnvironment.copyOf(target);

        AttributeEnvironment.commit(target, source);

        assertSame(replacement, first.getValue());
        final var second = iterator.next();
        assertEquals("k1", second.getKey());
        assertEquals("second", second.getValue());
        assertEquals("second", second.setValue("entry-write"));
        iterator.remove();
        assertTrue(AttributeEnvironment.isExplicitlyUnset(target, "k1"));
        assertEquals("second", source.get("k1"));
        assertEquals("v1", frozen.get("k1"));
        int remaining = 0;
        while (iterator.hasNext()) {
            iterator.next();
            remaining++;
        }
        assertEquals(30, remaining);
    }

    @Test
    void ownedCommitKeepsRemovalBeforeAssignmentAndPartialProgressOnInvalidEntries() {
        for (final var nullKey : List.of(false, true)) {
            final var entries = new LinkedHashMap<String, String>();
            entries.put("valid", "applied");
            entries.put(nullKey ? null : "invalid", nullKey ? "value" : null);
            final var source = AttributeEnvironment.copyOf(entries);
            source.remove("removed");
            final var target = AttributeEnvironment.copyOf(Map.of("removed", "old"));
            final var frozen = AttributeEnvironment.copyOf(target);

            assertThrows(NullPointerException.class, () -> AttributeEnvironment.commit(target, source));

            assertEquals(Map.of("valid", "applied"), target);
            assertTrue(AttributeEnvironment.isExplicitlyUnset(target, "removed"));
            assertEquals(Map.of("removed", "old"), frozen);
            assertEquals(entries, source);
        }
    }

    @Test
    void trackedSourceStillUsesEntriesRatherThanCallerForEachOrGet() {
        final var caller = new LinkedHashMap<String, String>() {
            @Override
            public String get(final Object key) {
                throw new AssertionError("caller get must not be used by entry traversal");
            }

            @Override
            public void forEach(final BiConsumer<? super String, ? super String> action) {
                throw new AssertionError("caller forEach must not replace entry traversal");
            }
        };
        caller.put("first", "one");
        caller.put("second", "two");
        final var target = AttributeEnvironment.copyOf(Map.of());

        AttributeEnvironment.commit(target, AttributeEnvironment.track(caller));

        assertEquals(List.of(Map.entry("first", "one"), Map.entry("second", "two")),
                new ArrayList<>(target.entrySet()));
    }

    @Test
    void trackedTargetStillPerformsIdenticalReferencePutsAndAccessOrderChanges() {
        final var writes = new ArrayList<String>();
        final var caller = new LinkedHashMap<String, String>(16, 0.75f, true) {
            @Override
            public String put(final String key, final String value) {
                writes.add(key);
                return super.put(key, value);
            }
        };
        final var value = new String("one");
        caller.put("first", value);
        caller.put("second", "two");
        writes.clear();

        AttributeEnvironment.commit(AttributeEnvironment.track(caller),
                AttributeEnvironment.copyOf(Map.of("first", value)));

        assertEquals(List.of("first"), writes);
        assertEquals(List.of("second", "first"), new ArrayList<>(caller.keySet()));
        final var unsupported = AttributeEnvironment.track(Map.of("first", value));
        assertThrows(UnsupportedOperationException.class, () -> AttributeEnvironment.commit(unsupported,
                AttributeEnvironment.copyOf(Map.of("first", value))));
        AttributeEnvironment.commit(unsupported, unsupported);
        assertEquals(Map.of("first", value), unsupported);
    }

    @Test
    void plainDestinationStillReceivesItsPutAllCallbackAndOrdinaryPutAllDoesNotCommitUnsets() {
        final var callbacks = new ArrayList<Map<? extends String, ? extends String>>();
        final var caller = new LinkedHashMap<String, String>() {
            @Override
            public void putAll(final Map<? extends String, ? extends String> batch) {
                callbacks.add(batch);
                super.putAll(batch);
            }
        };
        caller.put("removed", "old");
        final var source = AttributeEnvironment.copyOf(Map.of("assigned", "new"));
        source.remove("removed");

        AttributeEnvironment.commit(caller, source);

        assertEquals(1, callbacks.size());
        assertSame(source, callbacks.get(0));
        assertEquals(Map.of("assigned", "new"), caller);
        final var target = AttributeEnvironment.copyOf(Map.of("removed", "keep"));
        target.putAll(source);
        assertEquals(Map.of("removed", "keep", "assigned", "new"), target);
        assertFalse(AttributeEnvironment.isExplicitlyUnset(target, "removed"));
    }

    private static AttributeEnvironment environment(final int size, final int writes) {
        final var entries = new LinkedHashMap<String, String>();
        for (int i = 0; i < size; i++) {
            entries.put("k" + i, "v" + i);
        }
        final var environment = AttributeEnvironment.copyOf(entries);
        AttributeEnvironment.copyOf(environment);
        for (int i = 0; i < writes; i++) {
            environment.put("k" + i, "changed" + i);
        }
        return environment;
    }
}

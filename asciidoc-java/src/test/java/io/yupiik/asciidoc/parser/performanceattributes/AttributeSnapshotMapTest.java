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
package io.yupiik.asciidoc.parser.performanceattributes;

import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import org.junit.jupiter.api.Test;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

class AttributeSnapshotMapTest {
    @Test
    void seededBranchingSequencesMatchLinkedHashMapAndRemovalHistory() {
        for (int seed = 0; seed < 24; seed++) {
            final var random = new Random(seed);
            final var branches = new ArrayList<Branch>();
            branches.add(new Branch(AttributeEnvironment.copyOf(initial()), initial(), new HashSet<>()));
            for (int step = 0; step < 320; step++) {
                final var branch = branches.get(random.nextInt(branches.size()));
                // Copy before every mutation, including mutations through inherited default methods/views.
                final var snapshot = branch.copy();
                final var operation = step < 32 ? step : random.nextInt(32);
                final var key = "k" + random.nextInt(7);
                final var value = "v" + random.nextInt(4);
                final var before = new HashSet<>(branch.expected.keySet());
                assertEquals(apply(branch.expected, operation, key, value),
                        apply(branch.actual, operation, key, value), "seed=" + seed + ", step=" + step);
                before.removeAll(branch.expected.keySet());
                branch.unset.addAll(before);
                if (operation == 1) {
                    branch.unset.add(key); // Direct remove records intent even for an absent name.
                }
                branch.unset.removeAll(branch.expected.keySet());
                snapshot.verify();
                if (branches.size() < 8) {
                    branches.add(snapshot);
                } else {
                    final var index = random.nextInt(branches.size());
                    if (branches.get(index) != branch) {
                        branches.set(index, snapshot);
                    }
                }
                branches.forEach(Branch::verify);
            }
        }
    }

    @Test
    void everyMutationRouteDetachesInBothDirectionsAndKeepsCallerWritesLive() {
        for (int operation = 0; operation < 32; operation++) {
            final var source = AttributeEnvironment.copyOf(initial());
            source.remove("missing");
            final var copy = AttributeEnvironment.copyOf(source);
            final var before = new LinkedHashMap<>(source);
            final var expected = new LinkedHashMap<>(source);
            assertEquals(apply(expected, operation, "k0", "v0"), apply(copy, operation, "k0", "v0"));
            assertMap(expected, copy);
            assertMap(before, source);
            assertTrue(AttributeEnvironment.isExplicitlyUnset(copy, "missing"));
            apply(source, operation, "k1", "v1");
            assertMap(expected, copy);

            final var caller = initial();
            final var tracked = AttributeEnvironment.track(caller);
            final var independent = AttributeEnvironment.copyOf(tracked);
            final var callerExpected = initial();
            assertEquals(apply(callerExpected, operation, "k0", "v0"), apply(tracked, operation, "k0", "v0"));
            assertMap(callerExpected, caller);
            assertMap(caller, tracked);
            assertMap(initial(), independent);
            caller.put("external", "live");
            assertEquals("live", tracked.get("external"));
            assertFalse(independent.containsKey("external"));
            independent.put("private", "copy");
            assertFalse(caller.containsKey("private"));
        }
    }

    @Test
    void retainedViewsAndEntriesFollowTheirFacadeAcrossCopiesAndNonStructuralWrites() {
        final var source = AttributeEnvironment.copyOf(initial());
        final var entries = source.entrySet();
        final var keys = source.keySet();
        final var values = source.values();
        final var iterator = entries.iterator();
        assertThrows(IllegalStateException.class, iterator::remove);
        final var entry = iterator.next();
        final var copy = AttributeEnvironment.copyOf(source);
        source.replace(entry.getKey(), "replacement");
        assertEquals("replacement", entry.getValue());
        final var expectedEntry = Map.entry(entry.getKey(), "replacement");
        assertEquals(expectedEntry, entry);
        assertEquals(entry, expectedEntry);
        assertEquals(expectedEntry.hashCode(), entry.hashCode());
        assertEquals(expectedEntry.toString(), entry.toString());
        assertEquals("replacement", entry.setValue("changed"));
        iterator.remove();
        assertThrows(IllegalStateException.class, iterator::remove);
        while (iterator.hasNext()) {
            iterator.next().setValue("changed");
            iterator.remove();
        }
        assertTrue(entries.isEmpty());
        assertTrue(keys.isEmpty());
        assertTrue(values.isEmpty());
        assertMap(initial(), copy);
        source.put("later", "visible");
        assertTrue(keys.contains("later"));
        assertTrue(values.contains("visible"));
        assertTrue(entries.contains(Map.entry("later", "visible")));
    }

    @Test
    void iteratorsCreatedBeforeOrAfterCopyCanRemoveEveryEntryWithoutTouchingOtherVersions() {
        for (final var copyFirst : List.of(false, true)) {
            final var source = AttributeEnvironment.copyOf(initial());
            final var earlier = copyFirst ? AttributeEnvironment.copyOf(source) : null;
            final var iterator = source.entrySet().iterator();
            final var first = iterator.next();
            final var later = AttributeEnvironment.copyOf(source);
            first.setValue("different");
            iterator.remove();
            iterator.forEachRemaining(entry -> {
                entry.setValue("different");
                iterator.remove();
            });
            assertTrue(source.isEmpty());
            assertMap(initial(), later);
            if (earlier != null) {
                assertMap(initial(), earlier);
            }
            for (final var key : initial().keySet()) {
                assertTrue(AttributeEnvironment.isExplicitlyUnset(source, key));
            }
        }
    }

    @Test
    void callerExternalMutationsNeverLeakIntoCopiesOrDetachTrackedWrites() {
        final var caller = initial();
        final var tracked = AttributeEnvironment.track(caller);
        tracked.remove("missing");
        final var entry = tracked.entrySet().iterator().next();
        final var copy = AttributeEnvironment.copyOf(tracked);
        caller.put(entry.getKey(), "external");
        assertEquals("external", entry.getValue());
        assertEquals("external", entry.setValue("facade"));
        assertEquals("facade", caller.get(entry.getKey()));
        final var second = AttributeEnvironment.copyOf(tracked);
        caller.clear();
        caller.put("missing", "external-reset");
        assertFalse(AttributeEnvironment.isExplicitlyUnset(tracked, "missing"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(copy, "missing"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(second, "missing"));
        assertMap(initial(), copy);
        tracked.compute("new", (key, value) -> "live");
        tracked.merge("new", "!", String::concat);
        assertEquals("live!", caller.get("new"));
        tracked.clear();
        assertTrue(caller.isEmpty());
        assertMap(initial(), copy);
        assertEquals("facade", second.get(entry.getKey()));
        assertSame(tracked, AttributeEnvironment.track(tracked));
    }

    @Test
    void readingTrackedEntriesDoesNotTriggerCallerAccessOrderChanges() {
        final var caller = new LinkedHashMap<String, String>(16, 0.75f, true);
        caller.putAll(initial());
        final var tracked = AttributeEnvironment.track(caller);
        final var copy = AttributeEnvironment.copyOf(tracked);
        assertMap(initial(), tracked);
        final var observed = new LinkedHashMap<String, String>();
        tracked.forEach(observed::put);
        assertMap(initial(), observed);
        assertEquals(new ArrayList<>(initial().keySet()), new ArrayList<>(caller.keySet()));
        caller.get("k0");
        final var expectedOrder = List.of("k1", "k2", "k3", "k4", "k5", "k6", "k0");
        assertEquals(expectedOrder, new ArrayList<>(tracked.keySet()));
        assertMap(initial(), copy);
    }

    @Test
    void trackedUnsupportedOperationsKeepCallerSemanticsAndDoNotInventProvenance() {
        final var caller = Map.of("present", "value");
        final var tracked = AttributeEnvironment.track(caller);
        final var copy = AttributeEnvironment.copyOf(tracked);
        assertThrows(UnsupportedOperationException.class, () -> tracked.remove("absent"));
        assertThrows(UnsupportedOperationException.class, () -> tracked.remove("present"));
        assertThrows(UnsupportedOperationException.class, () -> tracked.put("new", "value"));
        assertThrows(UnsupportedOperationException.class, tracked::clear);
        assertFalse(AttributeEnvironment.isExplicitlyUnset(tracked, "absent"));
        assertFalse(AttributeEnvironment.isExplicitlyUnset(tracked, "present"));
        assertMap(caller, tracked);
        copy.put("new", "independent");
        assertFalse(caller.containsKey("new"));
    }

    @Test
    void invalidWritesCannotChangeAnyVersion() {
        final var source = AttributeEnvironment.copyOf(initial());
        final var copy = AttributeEnvironment.copyOf(source);
        final var entry = source.entrySet().iterator().next();
        assertThrows(NullPointerException.class, () -> source.put(null, "x"));
        assertThrows(NullPointerException.class, () -> source.put("x", null));
        assertThrows(NullPointerException.class, () -> entry.setValue(null));
        assertThrows(NullPointerException.class, () -> source.replaceAll((key, value) -> null));
        assertThrows(NullPointerException.class, () -> source.merge("x", null, String::concat));
        assertMap(initial(), source);
        assertMap(initial(), copy);
    }

    @Test
    void independentCopiesCanMutateConcurrentlyWithoutSharingMutableState() throws Exception {
        final var source = AttributeEnvironment.copyOf(initial());
        source.remove("missing");
        final var copies = new ArrayList<AttributeEnvironment>();
        for (int i = 0; i < 16; i++) {
            copies.add(AttributeEnvironment.copyOf(source));
        }
        final var start = new CountDownLatch(1);
        final var executor = Executors.newFixedThreadPool(4);
        try {
            final var tasks = new ArrayList<Callable<Void>>();
            for (int i = 0; i < copies.size(); i++) {
                final var index = i;
                tasks.add(() -> {
                    start.await();
                    final var copy = copies.get(index);
                    for (int round = 0; round < 32; round++) {
                        final var frozen = AttributeEnvironment.copyOf(copy);
                        final var expected = new LinkedHashMap<>(frozen);
                        copy.put("thread", Integer.toString(index));
                        copy.replaceAll((key, value) -> value + "!");
                        copy.keySet().remove("k" + round % 7);
                        assertMap(expected, frozen);
                    }
                    assertTrue(AttributeEnvironment.isExplicitlyUnset(copy, "missing"));
                    return null;
                });
            }
            final var futures = tasks.stream().map(executor::submit).toList();
            start.countDown();
            for (final var future : futures) {
                future.get();
            }
        } finally {
            executor.shutdownNow();
        }
        assertMap(initial(), source);
        assertTrue(AttributeEnvironment.isExplicitlyUnset(source, "missing"));
    }

    private static LinkedHashMap<String, String> initial() {
        final var map = new LinkedHashMap<String, String>();
        for (int i = 0; i < 7; i++) {
            map.put("k" + i, "v" + i % 4);
        }
        return map;
    }

    private static Object apply(final Map<String, String> map, final int operation,
                                final String key, final String value) {
        switch (operation) {
            case 0: return map.put(key, value);
            case 1: return map.remove(key);
            case 2: return map.putIfAbsent(key, value);
            case 3: return map.remove(key, value);
            case 4: return map.replace(key, value);
            case 5: return map.replace(key, "v0", value);
            case 6: map.replaceAll((k, v) -> v + "r"); break;
            case 7: return map.compute(key, (k, v) -> v == null ? value : null);
            case 8: return map.computeIfAbsent(key, k -> value);
            case 9: return map.computeIfPresent(key, (k, v) -> value);
            case 10: return map.merge(key, value, String::concat);
            case 11: {
                final var iterator = map.entrySet().iterator();
                if (iterator.hasNext()) {
                    iterator.next();
                    iterator.remove();
                }
                break;
            }
            case 12: {
                final var iterator = map.entrySet().iterator();
                return iterator.hasNext() ? iterator.next().setValue(value) : null;
            }
            case 13: return map.keySet().remove(key);
            case 14: return map.values().remove(value);
            case 15: return map.entrySet().remove(Map.entry(key, value));
            case 16: return map.keySet().removeIf(k -> k.equals(key));
            case 17: return map.values().removeIf(v -> v.equals(value));
            case 18: return map.entrySet().removeIf(e -> e.getKey().equals(key));
            case 19: map.clear(); break;
            case 20: map.putAll(Map.of(key, value)); break;
            case 21: return map.entrySet().retainAll(Set.of(Map.entry(key, value)));
            case 22: return map.values().retainAll(Set.of(value));
            case 23: return map.keySet().retainAll(Set.of(key));
            case 24: return map.computeIfPresent(key, (k, v) -> null);
            case 25: return map.merge(key, value, (a, b) -> null);
            case 26: {
                final var iterator = map.keySet().iterator();
                while (iterator.hasNext()) {
                    iterator.next();
                    iterator.remove();
                }
                break;
            }
            case 27: {
                final var iterator = map.values().iterator();
                while (iterator.hasNext()) {
                    iterator.next();
                    iterator.remove();
                }
                break;
            }
            case 28: map.entrySet().clear(); break;
            case 29: map.values().clear(); break;
            case 30: map.keySet().clear(); break;
            case 31: return map.entrySet().removeAll(Set.of(new AbstractMap.SimpleEntry<>(key, value)));
            default: throw new IllegalArgumentException(Integer.toString(operation));
        }
        return null;
    }

    private static void assertMap(final Map<String, String> expected, final Map<String, String> actual) {
        assertEquals(expected, actual);
        assertEquals(actual, expected);
        assertEquals(expected.hashCode(), actual.hashCode());
        assertEquals(new ArrayList<>(expected.keySet()), new ArrayList<>(actual.keySet()));
        assertEquals(new ArrayList<>(expected.values()), new ArrayList<>(actual.values()));
        assertEquals(new ArrayList<>(expected.entrySet()), new ArrayList<>(actual.entrySet()));
        assertEquals(expected.entrySet(), actual.entrySet());
    }

    private record Branch(AttributeEnvironment actual, LinkedHashMap<String, String> expected, Set<String> unset) {
        private Branch copy() {
            return new Branch(AttributeEnvironment.copyOf(actual), new LinkedHashMap<>(expected), new HashSet<>(unset));
        }

        private void verify() {
            assertMap(expected, actual);
            for (int i = 0; i < 7; i++) {
                final var key = "k" + i;
                assertEquals(unset.contains(key), AttributeEnvironment.isExplicitlyUnset(actual, key), key);
            }
        }
    }
}

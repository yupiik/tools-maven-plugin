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
package io.yupiik.asciidoc.parser.performanceattributedelta;

import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class AttributeDeltaMapTest {
    @Test
    void longForkedHistoriesPreserveOrderValuesAndUnsetDecisions() {
        final var random = new Random(19831);
        final var branches = new ArrayList<Branch>();
        branches.add(new Branch(AttributeEnvironment.copyOf(initial()), initial(), new HashSet<>()));
        for (int step = 0; step < 2400; step++) {
            final var branch = branches.get(random.nextInt(branches.size()));
            final var frozen = branch.copy();
            final var key = "k" + random.nextInt(96);
            if (random.nextInt(4) == 0) {
                assertEquals(branch.expected.remove(key), branch.actual.remove(key));
                branch.unset.add(key);
            } else {
                final var value = "value" + step;
                assertEquals(branch.expected.put(key, value), branch.actual.put(key, value));
                branch.unset.remove(key);
            }
            branch.verify();
            frozen.verify();
            if (branches.size() < 12) {
                branches.add(frozen);
            } else {
                final var index = random.nextInt(branches.size());
                if (branches.get(index) != branch) {
                    branches.set(index, frozen);
                }
            }
            branches.forEach(Branch::verify);
        }
    }

    @Test
    void repeatedSameKeyWritesRemovalsAndReinsertionsCrossMaterializationBoundaries() {
        final var actual = AttributeEnvironment.copyOf(initial());
        final var expected = initial();
        final var snapshots = new ArrayList<Branch>();
        for (int i = 0; i < 160; i++) {
            snapshots.add(new Branch(AttributeEnvironment.copyOf(actual), new LinkedHashMap<>(expected), Set.of()));
            actual.put("k0", "changed" + i);
            expected.put("k0", "changed" + i);
            actual.remove("k1");
            expected.remove("k1");
            assertTrue(AttributeEnvironment.isExplicitlyUnset(actual, "k1"));
            actual.put("k1", "again" + i);
            expected.put("k1", "again" + i);
            assertMap(expected, actual);
        }
        snapshots.forEach(Branch::verify);
    }

    @Test
    void defaultsAndViewsOnDeltaBackingsStayMutableAndIsolated() {
        for (int operation = 0; operation < 26; operation++) {
            final var root = AttributeEnvironment.copyOf(initial());
            final var actual = AttributeEnvironment.copyOf(root);
            actual.put("k0", "delta");
            final var expected = initial();
            expected.put("k0", "delta");
            final var frozen = AttributeEnvironment.copyOf(actual);
            final var before = new LinkedHashMap<>(expected);
            assertEquals(apply(expected, operation), apply(actual, operation), "operation=" + operation);
            assertMap(expected, actual);
            assertMap(before, frozen);
            assertMap(initial(), root);
            for (final var key : before.keySet()) {
                assertEquals(!expected.containsKey(key), AttributeEnvironment.isExplicitlyUnset(actual, key));
            }
        }
    }

    @Test
    void retainedEntriesAndIteratorsCanWriteAndRemoveAcrossDeltaTransitions() {
        final var actual = AttributeEnvironment.copyOf(initial());
        final var root = AttributeEnvironment.copyOf(actual);
        actual.put("k0", "delta");
        final var expected = new LinkedHashMap<>(actual);
        final var view = actual.entrySet();
        final var iterator = view.iterator();
        assertThrows(IllegalStateException.class, iterator::remove);
        final var entry = iterator.next();
        final var sibling = AttributeEnvironment.copyOf(actual);
        actual.put(entry.getKey(), "replacement");
        assertEquals("replacement", entry.getValue());
        assertEquals("replacement", entry.setValue("entry"));
        iterator.remove();
        assertThrows(IllegalStateException.class, iterator::remove);
        while (iterator.hasNext()) {
            iterator.next().setValue("entry");
            iterator.remove();
        }
        assertTrue(view.isEmpty());
        initial().keySet().forEach(key -> assertTrue(AttributeEnvironment.isExplicitlyUnset(actual, key)));
        assertMap(expected, sibling);
        assertMap(initial(), root);
        actual.put("later", "value");
        assertEquals(Set.of(Map.entry("later", "value")), view);
    }

    @Test
    void deltaUnsetsProjectAndCommitWithoutLeakingToSiblings() {
        final var source = AttributeEnvironment.copyOf(initial());
        final var sibling = AttributeEnvironment.copyOf(source);
        source.remove("k0");
        source.remove("absent");
        final var projected = AttributeEnvironment.projectUnset(source, source, "absent");
        source.put("k0", "reset");
        source.put("absent", "reset");
        assertTrue(AttributeEnvironment.isExplicitlyUnset(projected, "k0"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(projected, "absent"));
        final var destination = AttributeEnvironment.copyOf(initial());
        destination.put("unrelated", "keep");
        AttributeEnvironment.commit(destination, projected);
        assertTrue(AttributeEnvironment.isExplicitlyUnset(destination, "k0"));
        assertTrue(AttributeEnvironment.isExplicitlyUnset(destination, "absent"));
        assertEquals("keep", destination.get("unrelated"));
        assertMap(initial(), sibling);
        assertFalse(AttributeEnvironment.isExplicitlyUnset(source, "k0"));
    }

    @Test
    void nullWritesAreRejectedBeforeChangingDeltaOrItsSnapshots() {
        final var actual = AttributeEnvironment.copyOf(initial());
        final var root = AttributeEnvironment.copyOf(actual);
        actual.put("k0", "delta");
        final var frozen = AttributeEnvironment.copyOf(actual);
        final var expected = new LinkedHashMap<>(actual);
        assertThrows(NullPointerException.class, () -> actual.put(null, "x"));
        assertThrows(NullPointerException.class, () -> actual.put("x", null));
        assertThrows(NullPointerException.class, () -> actual.entrySet().iterator().next().setValue(null));
        assertThrows(NullPointerException.class, () -> actual.replaceAll((key, value) -> null));
        assertMap(expected, actual);
        assertMap(expected, frozen);
        assertMap(initial(), root);
    }

    @Test
    void forEachObservesCallbackWritesToLaterEntriesWithoutChangingSiblings() {
        for (final var delta : List.of(false, true)) {
            final var actual = AttributeEnvironment.copyOf(initial());
            final var root = AttributeEnvironment.copyOf(actual);
            if (delta) {
                actual.put("k0", "delta");
            }
            final var sibling = AttributeEnvironment.copyOf(actual);
            final var expected = new LinkedHashMap<>(actual);
            final var observed = new LinkedHashMap<String, String>();
            actual.forEach((key, value) -> {
                observed.put(key, value);
                if (key.equals("k0")) {
                    actual.put("k1", "from-callback");
                }
            });
            expected.put("k1", "from-callback");
            assertMap(expected, observed);
            assertMap(expected, actual);
            assertEquals("v1", sibling.get("k1"));
            assertMap(initial(), root);
        }
    }

    private static Object apply(final Map<String, String> map, final int operation) {
        switch (operation) {
            case 0: return map.putIfAbsent("new", "value");
            case 1: return map.remove("k1", "v1");
            case 2: return map.replace("k1", "replacement");
            case 3: return map.replace("k1", "v1", "replacement");
            case 4: map.replaceAll((k, v) -> v + "!"); break;
            case 5: return map.compute("k1", (k, v) -> null);
            case 6: return map.computeIfAbsent("new", k -> "value");
            case 7: return map.computeIfPresent("k1", (k, v) -> "replacement");
            case 8: return map.merge("k1", "!", String::concat);
            case 9: return map.merge("k1", "!", (a, b) -> null);
            case 10: return map.keySet().remove("k1");
            case 11: return map.values().remove("v1");
            case 12: return map.entrySet().remove(Map.entry("k1", "v1"));
            case 13: return map.keySet().removeIf(k -> k.endsWith("1"));
            case 14: return map.values().removeIf(v -> v.endsWith("1"));
            case 15: return map.entrySet().removeIf(e -> e.getKey().endsWith("1"));
            case 16: map.clear(); break;
            case 17: map.putAll(Map.of("new", "value", "k1", "replacement")); break;
            case 18: return map.entrySet().retainAll(Set.of(Map.entry("k1", "v1")));
            case 19: return map.values().retainAll(Set.of("v1"));
            case 20: return map.keySet().retainAll(Set.of("k1"));
            case 21: map.entrySet().clear(); break;
            case 22: map.values().clear(); break;
            case 23: map.keySet().clear(); break;
            case 24: {
                final var iterator = map.values().iterator();
                while (iterator.hasNext()) {
                    iterator.next();
                    iterator.remove();
                }
                break;
            }
            case 25: {
                final var iterator = map.keySet().iterator();
                while (iterator.hasNext()) {
                    iterator.next();
                    iterator.remove();
                }
                break;
            }
            default: throw new IllegalArgumentException(Integer.toString(operation));
        }
        return null;
    }

    private static LinkedHashMap<String, String> initial() {
        final var result = new LinkedHashMap<String, String>();
        for (int i = 0; i < 64; i++) {
            result.put("k" + i, "v" + i);
        }
        return result;
    }

    private static void assertMap(final Map<String, String> expected, final Map<String, String> actual) {
        assertEquals(expected, actual);
        assertEquals(actual, expected);
        assertEquals(expected.hashCode(), actual.hashCode());
        assertEquals(new ArrayList<>(expected.entrySet()), new ArrayList<>(actual.entrySet()));
        assertEquals(new ArrayList<>(expected.keySet()), new ArrayList<>(actual.keySet()));
        assertEquals(new ArrayList<>(expected.values()), new ArrayList<>(actual.values()));
        final var visited = new LinkedHashMap<String, String>();
        actual.forEach(visited::put);
        assertEquals(new ArrayList<>(expected.entrySet()), new ArrayList<>(visited.entrySet()));
    }

    private record Branch(AttributeEnvironment actual, LinkedHashMap<String, String> expected, Set<String> unset) {
        private Branch copy() {
            return new Branch(AttributeEnvironment.copyOf(actual), new LinkedHashMap<>(expected), new HashSet<>(unset));
        }

        private void verify() {
            assertMap(expected, actual);
            for (int i = 0; i < 96; i++) {
                final var key = "k" + i;
                assertEquals(unset.contains(key), AttributeEnvironment.isExplicitlyUnset(actual, key), key);
            }
        }
    }
}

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
package io.yupiik.asciidoc.parser.attribute;

import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.extension.AttributeSnapshot;

import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.HashSet;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/**
 * Parser attribute map. Explicit removals are provenance, not entries: ordinary lookup,
 * conditionals, iteration, equality and hash codes retain the Map contract.
 * Copies must use {@link #copyOf(Map)} rather than a generic Map copy constructor.
 * This is internal parser state, not a general-purpose concurrent map.
 */
public final class AttributeEnvironment extends AbstractMap<String, String> {
    private Map<String, String> values;
    private final boolean owned;
    // Shared owned backings are read-only forever; each facade detaches before writing.
    private boolean shared;
    private Set<String> unset;
    private ValuesSnapshot snapshot;

    // Copies of one backing share its snapshots, not mutable facade state.
    private static final class ValuesSnapshot {
        private Map<String, String> values;
        private ExtensionSnapshot raw;
        private ExtensionSnapshot effective;
    }

    private AttributeEnvironment(final Map<String, String> values, final Set<String> unset,
                                 final boolean owned, final boolean shared) {
        this.values = values;
        this.unset = unset;
        this.owned = owned;
        this.shared = shared;
    }

    /** Independent mutable copy, including an immutable snapshot of removal provenance. */
    public static AttributeEnvironment copyOf(final Map<String, String> source) {
        if (source instanceof AttributeEnvironment environment && environment.owned) {
            environment.shared = true;
            if (environment.snapshot == null) {
                environment.snapshot = new ValuesSnapshot();
            }
            final var copy = new AttributeEnvironment(environment.values, environment.unset, true, true);
            copy.snapshot = environment.snapshot;
            return copy;
        }
        // Caller-owned maps can change outside the facade, so copies must never share them.
        final var values = source instanceof AttributeEnvironment environment ? environment.values : source;
        return new AttributeEnvironment(new LinkedHashMap<>(values), unsets(source), true, false);
    }

    /** Live facade: assignments and removals still mutate a caller-owned map. */
    public static AttributeEnvironment track(final Map<String, String> source) {
        return source instanceof AttributeEnvironment environment ? environment :
                new AttributeEnvironment(source, Set.of(), false, false);
    }

    /** Immutable entries only; use {@link #copyOf(Map)} to retain explicit-removal provenance. */
    public Map<String, String> immutableValues() {
        if (!owned) {
            // External writes to tracked caller maps cannot invalidate a private cache.
            return Map.copyOf(values);
        }
        if (snapshot == null) {
            snapshot = new ValuesSnapshot();
        }
        if (snapshot.values == null) {
            snapshot.values = Map.copyOf(values);
        }
        return snapshot.values;
    }

    /** Capture recognition-time state without merging immutable defaults or materializing values until read. */
    public static Supplier<AttributeSnapshot> extensionSnapshot(final Map<String, String> source,
                                                               final Map<String, String> defaults) {
        if (ParsingOptions.physicalLineBoundaries(source)) {
            return ParsingOptions.physicalLineAttributeSnapshot(source, defaults);
        }
        if (!(source instanceof AttributeEnvironment environment) || !environment.owned) {
            // External mutations cannot be tracked. Capture a private copy for retained inputs.
            return new ExtensionSnapshot(copyOf(source), defaults);
        }
        if (environment.snapshot == null) {
            environment.snapshot = new ValuesSnapshot();
        }
        final var snapshots = environment.snapshot;
        final boolean raw = defaults.isEmpty();
        final var cached = raw ? snapshots.raw : snapshots.effective;
        if (cached != null && (raw || cached.defaults == defaults)) {
            return cached;
        }
        final var created = new ExtensionSnapshot(copyOf(environment), defaults);
        if (raw) {
            snapshots.raw = created;
        } else {
            snapshots.effective = created;
        }
        return created;
    }

    private static final class ExtensionSnapshot implements Supplier<AttributeSnapshot> {
        private AttributeEnvironment source;
        private final Map<String, String> defaults;
        private volatile AttributeSnapshot value;

        private ExtensionSnapshot(final AttributeEnvironment source, final Map<String, String> defaults) {
            this.source = source;
            this.defaults = defaults;
        }

        @Override
        public AttributeSnapshot get() {
            var result = value;
            if (result == null) {
                synchronized (this) {
                    result = value;
                    if (result == null) {
                        if (defaults.isEmpty()) {
                            result = AttributeSnapshot.of(source);
                        } else {
                            final var effective = copyOf(defaults);
                            commit(effective, source);
                            result = AttributeSnapshot.of(effective);
                        }
                        source = null;
                        value = result;
                    }
                }
            }
            return result;
        }
    }

    /** Compare entries and removal provenance; copies of unchanged owned state are constant time. */
    public static boolean sameState(final Map<String, String> first, final Map<String, String> second) {
        return unsets(first).equals(unsets(second)) && first.equals(second);
    }

    /** Snapshot one attribute's unset decision alongside AST options without adding an option entry. */
    public static Map<String, String> projectUnset(final Map<String, String> options,
                                                  final Map<String, String> attributes, final String name) {
        if (!isExplicitlyUnset(attributes, name)) {
            return options;
        }
        final var projected = copyOf(options);
        final var updated = new HashSet<>(projected.unset);
        updated.add(name);
        projected.unset = Set.copyOf(updated);
        projected.invalidateExtensionSnapshots();
        return projected;
    }

    /** Absence alone is not an explicit unset; this query never consults global defaults. */
    public static boolean isExplicitlyUnset(final Map<String, String> source, final String name) {
        return source instanceof ParsingOptions ? ParsingOptions.isExplicitlyUnset(source, name) :
                !source.containsKey(name) && unsets(source).contains(name);
    }

    private static Set<String> unsets(final Map<String, String> source) {
        return source instanceof AttributeEnvironment environment ? environment.unset : Set.of();
    }

    /**
     * Commit assignments AND intentional removals, without deleting unrelated destination entries.
     * A plain destination receives normal Map mutations but cannot itself retain provenance.
     */
    public static void commit(final Map<String, String> destination, final Map<String, String> batch) {
        if (destination == batch) {
            return;
        }
        for (final var name : unsets(batch)) {
            if (!batch.containsKey(name)) {
                destination.remove(name);
            }
        }
        if (destination instanceof AttributeEnvironment target && target.owned &&
                batch instanceof AttributeEnvironment source && source.owned) {
            // Owned traversal needs no live entry wrappers; keep put's validation and copy isolation.
            source.forEach(target::put);
        } else {
            // Caller maps retain their putAll/entry traversal and mutation side effects.
            destination.putAll(batch);
        }
    }

    @Override
    public String get(final Object key) {
        return values.get(key);
    }

    @Override
    public boolean containsKey(final Object key) {
        return values.containsKey(key);
    }

    @Override
    public int size() {
        return values.size();
    }

    private void writable() {
        if (shared || values instanceof Delta) {
            values = materialize(values);
            shared = false;
        }
    }

    private static LinkedHashMap<String, String> materialize(final Map<String, String> source) {
        final var copy = new LinkedHashMap<String, String>(Math.max(16, (int) (source.size() / 0.75f) + 1));
        source.forEach(copy::put);
        return copy;
    }

    // Only owned maps may be retained by immutable deltas. Small maps cost less to copy;
    // cap ancestry so repeated copy/write cycles cannot create unbounded lookup walks.
    private boolean deltaWrite(final String key, final String value) {
        if (owned && (shared || values instanceof Delta) && values.size() >= 16 &&
                (!(values instanceof Delta delta) || delta.depth < 2)) {
            values = new Delta(values, key, value);
            shared = false;
            return true;
        }
        return false;
    }

    private void recordUnset(final String name) {
        if (!unset.contains(name)) {
            final var updated = new HashSet<>(unset);
            updated.add(name);
            unset = Set.copyOf(updated);
            invalidateExtensionSnapshots();
        }
    }

    private void invalidateExtensionSnapshots() {
        if (snapshot != null) {
            // A provenance-only change leaves the entries-only snapshot valid.
            final var entries = snapshot.values;
            snapshot = new ValuesSnapshot();
            snapshot.values = entries;
        }
    }

    @Override
    public String put(final String key, final String value) {
        Objects.requireNonNull(key, "attribute name");
        Objects.requireNonNull(value, "attribute value");
        if (owned && snapshot != null) {
            final var current = values.get(key);
            // An equal but distinct String still replaces the caller-visible stored value.
            if (value == current) {
                return current;
            }
        }
        snapshot = null;
        final String previous;
        if (deltaWrite(key, value)) {
            previous = ((Delta) values).base.get(key);
        } else {
            writable();
            previous = values.put(key, value);
        }
        if (unset.contains(key)) {
            final var updated = new HashSet<>(unset);
            updated.remove(key);
            unset = Set.copyOf(updated);
        }
        return previous;
    }

    @Override
    public String remove(final Object key) {
        // An absent removal changes provenance only, never the shared backing.
        final String previous;
        if (!owned) {
            // Preserve caller-map mutation behavior, including unsupported/absent removals.
            previous = values.remove(key);
        } else if (values.containsKey(key)) {
            snapshot = null;
            if (key instanceof String name && deltaWrite(name, null)) {
                previous = ((Delta) values).base.get(key);
            } else {
                writable();
                previous = values.remove(key);
            }
        } else {
            previous = null;
        }
        if (key instanceof String name) {
            recordUnset(name);
        }
        return previous;
    }

    @Override
    public void forEach(final BiConsumer<? super String, ? super String> action) {
        Objects.requireNonNull(action);
        // Keep caller-entry iteration semantics even for maps overriding forEach/get.
        if (owned) {
            // Like live facade entries, observe non-structural writes made by the callback,
            // even if they detach this facade from the backing being traversed.
            values.forEach((key, value) -> action.accept(key, values.get(key)));
        } else {
            super.forEach(action);
        }
    }

    @Override
    public boolean equals(final Object other) {
        return other == this || (owned ?
                other instanceof AttributeEnvironment environment && values == environment.values || values.equals(other) :
                super.equals(other));
    }

    @Override
    public int hashCode() {
        return owned ? values.hashCode() : super.hashCode();
    }

    @Override
    public Set<Entry<String, String>> entrySet() {
        return new AbstractSet<>() {
            @Override
            public int size() {
                return values.size();
            }

            @Override
            public Iterator<Entry<String, String>> iterator() {
                final var iterated = values;
                final var delegate = iterated.entrySet().iterator();
                return new Iterator<>() {
                    private String current;
                    private boolean removable;

                    @Override
                    public boolean hasNext() {
                        return delegate.hasNext();
                    }

                    @Override
                    public Entry<String, String> next() {
                        final var entry = delegate.next();
                        final var key = entry.getKey();
                        // Reading an entry must not invoke caller-map get side effects (access order).
                        final var callerEntry = owned ? null : entry;
                        current = key;
                        removable = true;
                        return new Entry<>() {
                            @Override
                            public String getKey() {
                                return key;
                            }

                            @Override
                            public String getValue() {
                                return callerEntry == null ? AttributeEnvironment.this.get(key) : callerEntry.getValue();
                            }

                            @Override
                            public String setValue(final String value) {
                                return AttributeEnvironment.this.put(getKey(), value);
                            }

                            @Override
                            public boolean equals(final Object other) {
                                return other instanceof Entry<?, ?> that &&
                                        Objects.equals(getKey(), that.getKey()) &&
                                        Objects.equals(getValue(), that.getValue());
                            }

                            @Override
                            public int hashCode() {
                                return Objects.hashCode(getKey()) ^ Objects.hashCode(getValue());
                            }

                            @Override
                            public String toString() {
                                return getKey() + "=" + getValue();
                            }
                        };
                    }

                    @Override
                    public void remove() {
                        if (!removable) {
                            throw new IllegalStateException();
                        }
                        if (values == iterated && !shared && !(iterated instanceof Delta)) {
                            snapshot = null;
                            delegate.remove();
                            recordUnset(current);
                        } else {
                            AttributeEnvironment.this.remove(current);
                        }
                        removable = false;
                    }
                };
            }
        };
    }

    /** Immutable single assignment/removal over a permanently read-only owned backing. */
    private static final class Delta extends AbstractMap<String, String> {
        private final Map<String, String> base;
        private final String key;
        // Null is a tombstone, never an exposed map entry.
        private final String value;
        private final boolean present;
        private final int size;
        private final int depth;

        private Delta(final Map<String, String> base, final String key, final String value) {
            this.base = base;
            this.key = key;
            this.value = value;
            this.present = base.containsKey(key);
            this.size = base.size() + (present ? (value == null ? -1 : 0) : (value == null ? 0 : 1));
            this.depth = base instanceof Delta delta ? delta.depth + 1 : 1;
        }

        @Override
        public String get(final Object name) {
            return key.equals(name) ? value : base.get(name);
        }

        @Override
        public boolean containsKey(final Object name) {
            return key.equals(name) ? value != null : base.containsKey(name);
        }

        @Override
        public int size() {
            return size;
        }

        @Override
        public void forEach(final BiConsumer<? super String, ? super String> action) {
            Objects.requireNonNull(action);
            base.forEach((name, original) -> {
                if (!key.equals(name)) {
                    action.accept(name, original);
                } else if (value != null) {
                    action.accept(name, value);
                }
            });
            if (!present && value != null) {
                action.accept(key, value);
            }
        }

        @Override
        public Set<Entry<String, String>> entrySet() {
            return new AbstractSet<>() {
                @Override
                public int size() {
                    return size;
                }

                @Override
                public Iterator<Entry<String, String>> iterator() {
                    final var delegate = base.entrySet().iterator();
                    return new Iterator<>() {
                        private Entry<String, String> next;
                        private boolean appended = present || value == null;

                        @Override
                        public boolean hasNext() {
                            while (next == null && delegate.hasNext()) {
                                final var entry = delegate.next();
                                if (!key.equals(entry.getKey())) {
                                    next = entry;
                                } else if (value != null) {
                                    next = new SimpleImmutableEntry<>(key, value);
                                }
                            }
                            if (next == null && !appended) {
                                next = new SimpleImmutableEntry<>(key, value);
                                appended = true;
                            }
                            return next != null;
                        }

                        @Override
                        public Entry<String, String> next() {
                            if (!hasNext()) {
                                throw new NoSuchElementException();
                            }
                            final var result = next;
                            next = null;
                            return result;
                        }
                    };
                }
            };
        }
    }
}

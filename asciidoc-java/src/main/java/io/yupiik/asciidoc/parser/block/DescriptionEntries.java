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
package io.yupiik.asciidoc.parser.block;

import io.yupiik.asciidoc.model.Element;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Internal description-list provenance, without changing the public model's Map API.
 * The visible map retains first-key order and last-value lookup, including ordinary Map
 * equality and hash codes. Consequently DescriptionList record equality deliberately compares
 * this collapsed view, not the lossless sequence. Generic map copies lose the provenance.
 * Entry snapshots are immutable but retain the original Element identities for source callbacks.
 */
public final class DescriptionEntries extends AbstractMap<Element, Element> {
    private final List<Entry<Element, Element>> entries;
    private final Map<Element, Element> lookup;
    private final List<Boolean> groupedWithPrevious;

    private DescriptionEntries(final List<Entry<Element, Element>> entries, final List<Boolean> groupedWithPrevious) {
        this.entries = snapshot(entries);
        this.groupedWithPrevious = List.copyOf(groupedWithPrevious);
        final var map = new LinkedHashMap<Element, Element>();
        this.entries.forEach(entry -> map.put(entry.getKey(), entry.getValue()));
        lookup = Collections.unmodifiableMap(map);
    }

    public static Map<Element, Element> copyOf(final List<Entry<Element, Element>> entries) {
        return new DescriptionEntries(entries, Collections.nCopies(entries.size(), false));
    }

    /** Parsed lexical adjacency only; the visible map and lossless entries stay unchanged. */
    public static Map<Element, Element> copyOf(final List<Entry<Element, Element>> entries, final List<Boolean> groupedWithPrevious) {
        if (entries.size() != groupedWithPrevious.size() || !entries.isEmpty() && groupedWithPrevious.get(0)) {
            throw new IllegalArgumentException("Invalid description grouping");
        }
        return new DescriptionEntries(entries, groupedWithPrevious);
    }

    /** Lossless parsed entries, or an immutable entry snapshot for an ordinary/manual map. */
    public static List<Entry<Element, Element>> entries(final Map<Element, Element> children) {
        return children instanceof DescriptionEntries source ? source.entries : snapshot(children.entrySet().stream().toList());
    }

    /** Ordinary maps always yield singleton groups; generic copies deliberately lose grouping. */
    public static List<Group> groups(final Map<Element, Element> children) {
        final var entries = entries(children);
        final var result = new ArrayList<Group>();
        final var terms = new ArrayList<Element>();
        for (int i = 0; i < entries.size(); i++) {
            final var entry = entries.get(i);
            terms.add(entry.getKey());
            if (i + 1 == entries.size() || !(children instanceof DescriptionEntries source) || !source.groupedWithPrevious.get(i + 1)) {
                result.add(new Group(terms, entry.getValue()));
                terms.clear();
            }
        }
        return List.copyOf(result);
    }

    /** Every term retains its original identity, including equal duplicate terms. */
    public record Group(List<Element> terms, Element description) {
        public Group {
            terms = List.copyOf(terms);
        }
    }

    private static List<Entry<Element, Element>> snapshot(final List<Entry<Element, Element>> entries) {
        return entries.stream().<Entry<Element, Element>>map(SimpleImmutableEntry::new).toList();
    }

    @Override
    public Element get(final Object key) {
        return lookup.get(key);
    }

    @Override
    public boolean containsKey(final Object key) {
        return lookup.containsKey(key);
    }

    @Override
    public Set<Entry<Element, Element>> entrySet() {
        return lookup.entrySet();
    }
}

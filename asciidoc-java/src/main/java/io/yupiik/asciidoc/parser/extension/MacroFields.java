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
package io.yupiik.asciidoc.parser.extension;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Immutable consumed-field metadata, independent of authored options and native field channels. */
public final class MacroFields {
    /** RAW preserves prior substitutions, PARSED uses the selected lexical family, UNUSED retains but does not render origins. */
    public enum Mode { RAW, PARSED, UNUSED }

    /** Physical ranges are relative to the accepted match, ordered, non-overlapping and whole-origin bounded. */
    public record Spec(String key, int from, int to, Mode mode, String reason, boolean unescapeBracket) {
        public Spec(final String key, final int from, final int to, final Mode mode, final String reason) {
            this(key, from, to, mode, reason, false);
        }

        public Spec {
            if (key == null || key.isBlank() || mode == null || reason == null || reason.isBlank()) {
                throw new IllegalArgumentException("A field needs a key, mode and explicit contract reason");
            }
        }
    }

    /** A lexical label before lowering, or its originating program/event tape after lowering. */
    public record Field(String key, Mode mode, String reason, Element label,
                        NormalSubstitutionProgram program, List<NormalSubstitutionProgram.Event> events) {
        public Field {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(mode, "mode");
            Objects.requireNonNull(reason, "reason");
            events = events == null ? null : List.copyOf(events);
        }
    }

    private final List<Field> fields;

    private MacroFields(final List<Field> fields) {
        this.fields = List.copyOf(fields);
        final var keys = new HashSet<String>();
        for (final var field : this.fields) {
            if (!keys.add(field.key())) {
                throw new IllegalArgumentException("Duplicate field key");
            }
        }
    }

    public List<Field> fields() {
        return fields;
    }

    public static MacroFields from(final Map<String, String> options) {
        return options instanceof ParsingOptions parsing ? parsing.macroFields() : null;
    }

    /** Attach a replacement field set without dropping any other private provenance channel. */
    public static Map<String, String> attach(final Map<String, String> options, final List<Field> fields) {
        return ParsingOptions.retainMacroFields(options, new MacroFields(fields));
    }

    /** Exact source-order leaves; no rescan and no restoration before the enclosing slot cursor. */
    public static List<Element> raw(final InlineSource source) {
        final var nodes = new ArrayList<Element>();
        int copied = 0;
        for (final var range : source.opaqueRanges()) {
            if (copied < range.start()) {
                nodes.add(new Text(List.of(), source.text().substring(copied, range.start()), Map.of()));
            }
            nodes.add(new Text(List.of(), source.text().substring(range.start(), range.end()),
                    Map.of(InlineSource.OPAQUE_SIGNS, Integer.toString(range.signs()))));
            copied = range.end();
        }
        if (copied < source.text().length()) {
            nodes.add(new Text(List.of(), source.text().substring(copied), Map.of()));
        }
        return List.copyOf(nodes);
    }
}

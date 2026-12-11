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

import io.yupiik.asciidoc.parser.Parser.SyntaxProfile;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import java.util.function.Supplier;

/**
 * Immutable bounded lexical input. No reader, resolver, recursion or writable attribute
 * API.
 */
public final class InlineInput {
    private final TextView text;
    private final InlineSource origins;
    private final int from;
    private final int to;
    private final Supplier<AttributeSnapshot> attributes;
    private final InlineStage stage;
    private final SyntaxProfile profile;

    InlineInput(
            final String text, final InlineSource origins, final int from, final int to,
            final Supplier<AttributeSnapshot> attributes,
            final InlineStage stage,
            final boolean broad) {
        this.text = new TextView(text, from, to);
        this.origins = origins;
        this.from = from;
        this.to = to;
        this.attributes = attributes;
        this.stage = stage;
        this.profile = broad ? SyntaxProfile.BROAD : SyntaxProfile.ASCIIDOCTOR;
    }

    /** Explicitly materialize typed lexical source. MACROS may inspect whole protected fields
     * from outside; QUOTES remains bounded at the next opaque interval. No source capabilities
     * or mutable environment are exposed. A match may never split a protected interval. */
    public InlineSource source() {
        return origins == null ? InlineSource.literal(text.toString()) : origins.slice(from, to);
    }

    public TextView text() {
        return text;
    }

    public int length() {
        return text.length();
    }

    public char charAt(final int offset) {
        return text.charAt(offset);
    }

    public AttributeSnapshot attributes() {
        return attributes.get();
    }

    public InlineStage stage() {
        return stage;
    }

    public SyntaxProfile syntaxProfile() {
        return profile;
    }

    /** Immutable index view; only explicit substring/toString calls materialize text. */
    public static final class TextView implements CharSequence {
        private final String source;
        private final int from;
        private final int to;

        private TextView(final String source, final int from, final int to) {
            java.util.Objects.checkFromToIndex(from, to, source.length());
            this.source = source;
            this.from = from;
            this.to = to;
        }

        @Override
        public int length() {
            return to - from;
        }

        @Override
        public char charAt(final int index) {
            java.util.Objects.checkIndex(index, length());
            return source.charAt(from + index);
        }

        public boolean startsWith(final String prefix) {
            return prefix.length() <= length() && source.startsWith(prefix, from);
        }

        public int indexOf(final String value, final int offset) {
            final int found = source.indexOf(value, from + Math.max(0, offset));
            return found < 0 || found + value.length() > to ? -1 : found - from;
        }

        public String substring(final int start, final int end) {
            java.util.Objects.checkFromToIndex(start, end, length());
            return source.substring(from + start, from + end);
        }

        @Override
        public TextView subSequence(final int start, final int end) {
            java.util.Objects.checkFromToIndex(start, end, length());
            return new TextView(source, from + start, from + end);
        }

        @Override
        public String toString() {
            return source.substring(from, to);
        }
    }
}

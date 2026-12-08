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
package io.yupiik.regex.compiler;

import java.util.List;
import java.util.Set;

/**
 * The syntax tree of a compiled pattern.
 * <p>
 * It is a plain tree, no shared or cyclic structure, so the generator can walk it once and
 * emit one method per node. Keep it free of anything from {@code java.util.regex}: the
 * grammar is written from the documented semantics of the pattern language.
 */
public interface Ast {
    /**
     * An empty sequence, the neutral element of the concatenation.
     */
    Sequence EMPTY = new Sequence(List.of());

    /**
     * @return the minimum number of characters this node consumes.
     */
    int minLength();

    /**
     * @return the maximum number of characters this node consumes, {@link Integer#MAX_VALUE}
     * if unbounded.
     */
    int maxLength();

    /**
     * @return {@code true} if this node can match an empty string.
     */
    default boolean nullable() {
        return minLength() == 0;
    }

    /**
     * @return {@code true} if this node reads the input while matching, {@code false} for
     * the pure assertions such as the anchors and the lookarounds.
     */
    boolean consuming();

    /**
     * A concatenation.
     *
     * @param nodes the concatenated nodes.
     */
    record Sequence(List<Ast> nodes) implements Ast {
        @Override
        public int minLength() {
            var length = 0;
            for (final var node : nodes) {
                final var child = node.minLength();
                if (child > Integer.MAX_VALUE - length) {
                    return Integer.MAX_VALUE;
                }
                length += child;
            }
            return length;
        }

        @Override
        public int maxLength() {
            var length = 0;
            for (final var node : nodes) {
                final var child = node.maxLength();
                if (child > Integer.MAX_VALUE - length) {
                    return Integer.MAX_VALUE;
                }
                length += child;
            }
            return length;
        }

        @Override
        public boolean consuming() {
            return nodes.stream().anyMatch(Ast::consuming);
        }
    }

    /**
     * A choice between alternatives, tried left to right.
     *
     * @param alternatives the alternatives.
     */
    record Alternation(List<Ast> alternatives) implements Ast {
        @Override
        public int minLength() {
            return alternatives.stream().mapToInt(Ast::minLength).min().orElse(0);
        }

        @Override
        public int maxLength() {
            return alternatives.stream().mapToInt(Ast::maxLength).max().orElse(0);
        }

        @Override
        public boolean consuming() {
            return alternatives.stream().anyMatch(Ast::consuming);
        }
    }

    /**
     * A literal code point.
     *
     * @param codePoint the code point to match.
     * @param unicodeCase {@code true} if the comparison must ignore case over Unicode.
     * @param ignoreCase {@code true} if the comparison must ignore case.
     */
    record Literal(int codePoint, boolean ignoreCase, boolean unicodeCase) implements Ast {
        @Override
        public int minLength() {
            return Character.charCount(codePoint);
        }

        @Override
        public int maxLength() {
            return minLength();
        }

        @Override
        public boolean consuming() {
            return true;
        }
    }

    /**
     * A character class, possibly negated and possibly the intersection of several sets.
     *
     * @param elements the union of the elements of the class.
     * @param negated  {@code true} if the class is the complement of its elements.
     * @param ignoreCase {@code true} if the comparison must ignore case.
     * @param unicodeCase {@code true} if the comparison must ignore case over Unicode.
     * @param unicodeCharacterClass {@code true} if the predefined classes are Unicode aware.
     */
    record CharClass(
            List<ClassElement> elements,
            boolean negated,
            boolean ignoreCase,
            boolean unicodeCase,
            boolean unicodeCharacterClass)
            implements Ast {
        @Override
        public int minLength() {
            return 1;
        }

        @Override
        public int maxLength() {
            return 2;
        }

        @Override
        public boolean consuming() {
            return true;
        }
    }

    /**
     * One element of a character class.
     */
    sealed interface ClassElement {
        /** A nested class unioned with the enclosing class's other elements. */
        record Nested(CharClass charClass) implements ClassElement {}

        /** All operands must match; each operand is a union with its own negation and flags. */
        record Intersection(List<CharClass> operands) implements ClassElement {}

        /**
         * @param codePoint a single code point.
         */
        record Single(int codePoint) implements ClassElement {}

        /**
         * @param start the first code point, inclusive.
         * @param end   the last code point, inclusive.
         */
        record Range(int start, int end) implements ClassElement {}

        /**
         * A predefined class such as {@code \d}, {@code \w} or {@code \s}.
         *
         * @param name the name of the class, one of {@code d, D, w, W, s, S, h, H, v, V, R}.
         * @param unicode {@code true} if {@code \\w} and {@code \\d} must be Unicode aware.
         */
        record Predefined(String name, boolean unicode) implements ClassElement {}

        /**
         * A {@code \p{...}} property.
         *
         * @param name the property name.
         * @param negated {@code true} for {@code \P{...}}.
         */
        record Property(String name, boolean negated) implements ClassElement {}
    }

    /**
     * The {@code .} construct.
     *
     * @param dotAll  {@code true} if the line terminators are also matched.
     * @param unixLines {@code true} if only {@code \n} is a line terminator.
     */
    record Dot(boolean dotAll, boolean unixLines) implements Ast {
        @Override
        public int minLength() {
            return 1;
        }

        @Override
        public int maxLength() {
            return 2;
        }

        @Override
        public boolean consuming() {
            return true;
        }
    }

    /**
     * The {@code \R} construct: any line break, {@code \r\n} counting as one.
     */
    record LineBreak() implements Ast {
        @Override
        public int minLength() {
            return 1;
        }

        @Override
        public int maxLength() {
            return 2;
        }

        @Override
        public boolean consuming() {
            return true;
        }
    }

    /**
     * The {@code \X} construct: one extended grapheme cluster.
     */
    record Grapheme() implements Ast {
        @Override
        public int minLength() {
            return 1;
        }

        @Override
        public int maxLength() {
            return Integer.MAX_VALUE;
        }

        @Override
        public boolean consuming() {
            return true;
        }
    }

    /**
     * A zero width assertion on the position.
     *
     * @param kind the anchor.
     * @param flags the effective flags at the anchor's position.
     */
    record Anchor(AnchorKind kind, int flags) implements Ast {
        public Anchor(final AnchorKind kind) {
            this(kind, 0);
        }

        @Override
        public int minLength() {
            return 0;
        }

        @Override
        public int maxLength() {
            return 0;
        }

        @Override
        public boolean consuming() {
            return false;
        }
    }

    /**
     * The anchors of the pattern language.
     */
    enum AnchorKind {
        /** {@code ^}, the beginning of the input or of a line with MULTILINE. */
        CARET,
        /** {@code $}, the end of the input or of a line with MULTILINE. */
        DOLLAR,
        /** {@code \A}, the beginning of the input. */
        BEGIN_INPUT,
        /** {@code \z}, the end of the input. */
        END_INPUT,
        /** {@code \Z}, the end of the input, before a final line terminator. */
        END_INPUT_OR_LINE,
        /** {@code \G}, the end of the previous match. */
        END_OF_PREVIOUS_MATCH,
        /** {@code \b}, a word boundary. */
        WORD_BOUNDARY,
        /** {@code \B}, a non word boundary. */
        NON_WORD_BOUNDARY,
        /** {@code \b{g}}, an extended grapheme cluster boundary. */
        GRAPHEME_BOUNDARY
    }

    /**
     * A capturing, non capturing or named group.
     *
     * @param kind  the kind of the group.
     * @param index the capturing index, {@code -1} if the group does not capture.
     * @param name  the name of a named group, {@code null} otherwise.
     * @param node  the content of the group.
     */
    record Group(GroupKind kind, int index, String name, Ast node) implements Ast {
        @Override
        public int minLength() {
            return node.minLength();
        }

        @Override
        public int maxLength() {
            return node.maxLength();
        }

        @Override
        public boolean consuming() {
            return node.consuming();
        }

        /**
         * @return {@code true} if this group stores its offsets.
         */
        public boolean capturing() {
            return index >= 0;
        }
    }

    /**
     * The kinds of group.
     */
    enum GroupKind {
        /** {@code (...)} and {@code (?<name>...)}. */
        CAPTURING,
        /** {@code (?:...)}. */
        NON_CAPTURING,
        /** {@code (?>...)}. */
        ATOMIC
    }

    /**
     * A lookahead or a lookbehind assertion.
     *
     * @param kind  the direction of the assertion.
     * @param negative {@code true} for the negative variants.
     * @param node  the asserted node.
     * @param codePointOffsets whether lookbehind candidates advance by code point.
     */
    record Lookaround(LookaroundKind kind, boolean negative, Ast node, boolean codePointOffsets) implements Ast {
        public Lookaround(final LookaroundKind kind, final boolean negative, final Ast node) {
            this(kind, negative, node, false);
        }

        @Override
        public int minLength() {
            return 0;
        }

        @Override
        public int maxLength() {
            return 0;
        }

        @Override
        public boolean consuming() {
            return false;
        }
    }

    /**
     * The kinds of lookaround.
     */
    enum LookaroundKind {
        /** {@code (?=...)} and {@code (?!...)}. */
        AHEAD,
        /** {@code (?<=...)} and {@code (?<!...)}. */
        BEHIND
    }

    /**
     * A repetition.
     *
     * @param node    the repeated node.
     * @param min     the minimum number of repetitions.
     * @param max     the maximum number of repetitions, {@link Integer#MAX_VALUE} if unbounded.
     * @param kind    the greediness.
     * @param openEnded whether the upper bound was omitted in the pattern.
     */
    record Quantifier(Ast node, int min, int max, QuantifierKind kind, boolean openEnded) implements Ast {
        public Quantifier(final Ast node, final int min, final int max, final QuantifierKind kind) {
            this(node, min, max, kind, max == Integer.MAX_VALUE);
        }

        @Override
        public int minLength() {
            final var child = node.minLength();
            return (int) Math.min(Integer.MAX_VALUE, (long) child * min);
        }

        @Override
        public int maxLength() {
            final var child = node.maxLength();
            return (int) Math.min(Integer.MAX_VALUE, (long) child * max);
        }

        @Override
        public boolean consuming() {
            return node.consuming();
        }
    }

    /**
     * The greediness of a repetition.
     */
    enum QuantifierKind {
        /** {@code *}, {@code +}, {@code ?} and {@code {n,m}}. */
        GREEDY,
        /** The same with a trailing {@code ?}. */
        RELUCTANT,
        /** The same with a trailing {@code +}. */
        POSSESSIVE
    }

    /**
     * A back reference to a capturing group, including forward numeric references.
     * An index greater than the final group count is legal syntax but can never match.
     *
     * @param index the index of the group, {@code -1} if the reference is by name.
     * @param name  the name of the group, {@code null} if the reference is by index.
     * @param ignoreCase {@code true} if the comparison must ignore case.
     * @param unicodeCase {@code true} if the comparison must ignore case over Unicode.
     */
    record BackReference(int index, String name, boolean ignoreCase, boolean unicodeCase) implements Ast {
        @Override
        public int minLength() {
            return 0;
        }

        @Override
        public int maxLength() {
            return Integer.MAX_VALUE;
        }

        @Override
        public boolean consuming() {
            return true;
        }
    }

    /**
     * @param node a node.
     * @return the set of first characters the node can start with, empty if unknown.
     */
    static Set<Integer> firstChars(final Ast node) {
        return FirstChars.of(node);
    }
}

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

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Derives the set of code points a node can start with.
 * <p>
 * The generator uses it to emit the literal prefilter of {@code Matcher.scan} and to turn an
 * alternation into a {@code switch} when the alternatives are disjoint. An empty set means
 * "unknown", never "nothing".
 */
final class FirstChars {
    private FirstChars() {
        // no instantiation
    }

    /**
     * @param node a node.
     * @return the code points the node can start with, empty if unknown.
     */
    static Set<Integer> of(final Ast node) {
        if (node instanceof Ast.Literal literal) {
            return literal.ignoreCase() ? Set.of() : Set.of(literal.codePoint());
        }
        if (node instanceof Ast.Dot || node instanceof Ast.BackReference || node instanceof Ast.Grapheme) {
            return Set.of();
        }
        if (node instanceof Ast.CharClass charClass) {
            return ofClass(charClass);
        }
        if (node instanceof Ast.Sequence sequence) {
            final var first = new LinkedHashSet<Integer>();
            for (final var child : sequence.nodes()) {
                final var childFirst = of(child);
                if (childFirst.isEmpty() && child.consuming()) {
                    return Set.of();
                }
                first.addAll(childFirst);
                if (child.minLength() > 0) {
                    break;
                }
            }
            return first;
        }
        if (node instanceof Ast.Alternation alternation) {
            final var all = new LinkedHashSet<Integer>();
            for (final var alternative : alternation.alternatives()) {
                final var first = of(alternative);
                if (first.isEmpty()) {
                    return Set.of();
                }
                all.addAll(first);
            }
            return all;
        }
        if (node instanceof Ast.Group group) {
            return of(group.node());
        }
        if (node instanceof Ast.Quantifier quantifier) {
            return quantifier.min() == 0 ? Set.of() : of(quantifier.node());
        }
        return Set.of();
    }

    private static Set<Integer> ofClass(final Ast.CharClass charClass) {
        if (charClass.negated() || charClass.ignoreCase()) {
            return Set.of();
        }
        final var codePoints = new HashSet<Integer>();
        for (final var element : charClass.elements()) {
            if (element instanceof Ast.ClassElement.Single single) {
                codePoints.add(single.codePoint());
            } else if (element instanceof Ast.ClassElement.Range range) {
                for (var codePoint = range.start(); codePoint <= range.end(); codePoint++) {
                    codePoints.add(codePoint);
                }
            } else {
                // a predefined class or a property is too broad to be a useful prefilter
                return Set.of();
            }
        }
        return codePoints;
    }
}

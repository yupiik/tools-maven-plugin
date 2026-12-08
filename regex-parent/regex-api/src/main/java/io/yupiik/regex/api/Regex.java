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
package io.yupiik.regex.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * A compiled regular expression.
 * <p>
 * An instance is immutable and thread safe, {@link Matcher} is not.
 * Instances are produced by the code generated from a {@link GeneratedPattern}:
 * there is no factory in this API, patterns which are only known at runtime are
 * not supported by design.
 * <p>
 * The API mirrors {@code java.util.regex.Pattern} methods which operate on a pattern
 * instance, including the Java 21 ones, so call sites can be migrated mechanically.
 */
public abstract class Regex {
    private final String pattern;
    private final Set<RegexFlags> flags;
    private final int groupCount;
    private final Map<String, Integer> namedGroups;
    private final int splitLiteral;

    /**
     * Constructor for generated implementations.
     *
     * @param pattern     the source pattern, kept for diagnostics and interop.
     * @param flags       the flags of the pattern, see {@link RegexFlags}.
     * @param groupCount  the number of capturing groups, whole match excluded.
     * @param namedGroups an immutable map of the named capturing groups, name to index.
     */
    protected Regex(
            final String pattern,
            final Set<RegexFlags> flags,
            final int groupCount,
            final Map<String, Integer> namedGroups) {
        this.pattern = Objects.requireNonNull(pattern, "pattern");
        this.flags = Set.copyOf(flags);
        this.splitLiteral = this.flags.isEmpty() ? splitLiteral(pattern) : -1;
        if (groupCount < 0) {
            throw new IllegalArgumentException("Negative group count: " + groupCount);
        }
        this.groupCount = groupCount;
        this.namedGroups = namedGroups == null ? Map.of() : Map.copyOf(namedGroups);
    }

    /**
     * @return the source pattern of this regex.
     */
    public final String pattern() {
        return pattern;
    }

    /**
     * @return an immutable set of the declared flags of this regex, see {@link RegexFlags}.
     */
    public final Set<RegexFlags> flags() {
        return flags;
    }

    /**
     * @return the number of capturing groups, the whole match excluded.
     */
    public final int groupCount() {
        return groupCount;
    }

    /**
     * @return an immutable map of the named capturing groups, name to index.
     */
    public final Map<String, Integer> namedGroups() {
        return namedGroups;
    }

    /**
     * @param input the input to match.
     * @return a stateful matcher for this input, not thread safe.
     */
    public abstract Matcher matcher(CharSequence input);

    /**
     * Matches the whole input.
     * <p>
     * Generated implementations specialize this operation, avoiding matcher allocation.
     * Complex patterns can still require temporary capture or backtracking state.
     *
     * @param input the input to match.
     * @return {@code true} if the whole input matches.
     */
    public boolean matches(final CharSequence input) {
        return matcher(input).matches();
    }

    /**
     * @param input the input to split.
     * @return the elements, trailing empty elements removed.
     */
    public String[] split(final CharSequence input) {
        return split(input, 0);
    }

    /**
     * @param input the input to split.
     * @param limit a positive limit bounds the number of elements, zero removes the
     *              trailing empty elements, a negative limit keeps them.
     * @return the elements.
     */
    public String[] split(final CharSequence input, final int limit) {
        return split(input, limit, false);
    }

    /**
     * Splits the input and keeps the delimiters, as Java 21's
     * {@code Pattern.splitWithDelimiters}.
     *
     * @param input the input to split.
     * @param limit a positive limit bounds the number of sub sequences, zero removes the
     *              trailing empty elements, a negative limit keeps them.
     * @return the sub sequences and their delimiters, alternating.
     */
    public String[] splitWithDelimiters(final CharSequence input, final int limit) {
        return split(input, limit, true);
    }

    /**
     * @param input the input to split, lazily.
     * @return the elements as a stream, trailing empty elements removed.
     */
    public Stream<String> splitAsStream(final CharSequence input) {
        Objects.requireNonNull(input, "input");
        return StreamSupport.stream(
                new Spliterators.AbstractSpliterator<String>(Long.MAX_VALUE, Spliterator.ORDERED) {
                    private Matcher matcher;
                    private int index;
                    private int emptyCount;
                    private String next;
                    private boolean exhausted;

                    @Override
                    public boolean tryAdvance(final Consumer<? super String> action) {
                        Objects.requireNonNull(action, "action");
                        if (matcher == null) {
                            matcher = matcher(input);
                        }
                        if (next == null && !exhausted) {
                            while (matcher.find()) {
                                if (matcher.start() == 0 && matcher.end() == 0) {
                                    continue;
                                }
                                next = input.subSequence(index, matcher.start()).toString();
                                index = matcher.end();
                                if (!next.isEmpty()) {
                                    break;
                                }
                                emptyCount++;
                                next = null;
                            }
                            if (next == null) {
                                exhausted = true;
                                next = input.subSequence(index, input.length()).toString();
                                if (next.isEmpty() && index > 0) {
                                    emptyCount = 0;
                                    next = null;
                                }
                            }
                        }
                        if (emptyCount > 0) {
                            emptyCount--;
                            action.accept("");
                            return true;
                        }
                        if (next != null) {
                            final var element = next;
                            next = null;
                            action.accept(element);
                            return true;
                        }
                        return false;
                    }
                },
                false);
    }

    /**
     * @return a predicate which finds this pattern in a string.
     */
    public Predicate<String> asPredicate() {
        return input -> matcher(input).find();
    }

    /**
     * @return a predicate which matches the whole string.
     */
    public Predicate<String> asMatchPredicate() {
        return this::matches;
    }

    @Override
    public String toString() {
        return pattern;
    }

    private String[] split(final CharSequence input, final int limit, final boolean withDelimiters) {
        Objects.requireNonNull(input, "input");
        if (limit == 1) {
            return new String[] {input.toString()};
        }
        if (!withDelimiters && splitLiteral >= 0 && input instanceof String string) {
            return splitLiteral(string, limit);
        }
        final var matcher = matcher(input);
        // A zero width match at the beginning never yields a leading empty element.
        if (!matcher.find() || (matcher.start() == 0 && matcher.end() == 0 && !matcher.find())) {
            return new String[] {input.toString()};
        }
        final var result = new ArrayList<String>();
        var index = 0;
        var matches = 0;
        do {
            result.add(input.subSequence(index, matcher.start()).toString());
            if (withDelimiters) {
                result.add(matcher.group());
            }
            index = matcher.end();
            matches++;
        } while ((limit <= 0 || matches < limit - 1) && matcher.find());
        result.add(input.subSequence(index, input.length()).toString());
        if (limit == 0) {
            // remove the trailing empty elements
            for (var i = result.size() - 1; i >= 0 && result.get(i).isEmpty(); i--) {
                result.remove(i);
            }
        }
        return toArray(result);
    }

    private String[] toArray(final List<String> elements) {
        return elements.toArray(String[]::new);
    }

    private static int splitLiteral(final String pattern) {
        final var metacharacters = ".\\[]{}()*+-?^$|";
        final char literal;
        if (pattern.length() == 1 && !metacharacters.contains(pattern)) {
            literal = pattern.charAt(0);
        } else if (pattern.length() == 2
                && pattern.charAt(0) == '\\'
                && metacharacters.contains(pattern.substring(1))) {
            literal = pattern.charAt(1);
        } else {
            return -1;
        }
        return Character.isSurrogate(literal) ? -1 : literal;
    }

    private String[] splitLiteral(final String input, final int limit) {
        final var first = input.indexOf(splitLiteral);
        if (first < 0) {
            return new String[] {input};
        }
        var end = input.length();
        if (limit == 0) {
            while (end > 0 && input.charAt(end - 1) == splitLiteral) {
                end--;
            }
            if (end == 0) {
                return new String[0];
            }
        }
        var count = 0;
        for (var position = first;
                position >= 0 && position < end && (limit <= 0 || count < limit - 1);
                position = input.indexOf(splitLiteral, position + 1)) {
            count++;
        }
        final var result = new String[count + 1];
        var start = 0;
        for (var i = 0; i < count; i++) {
            final var position = input.indexOf(splitLiteral, start);
            result[i] = input.substring(start, position);
            start = position + 1;
        }
        result[count] = input.substring(start, end);
        return result;
    }
}

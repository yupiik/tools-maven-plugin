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

import java.util.Arrays;
import java.util.ConcurrentModificationException;
import java.util.Map;
import java.util.Objects;
import java.util.Spliterator;
import java.util.Spliterators;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * Stateful matcher of a {@link Regex} on one input.
 * <p>
 * A matcher is not thread safe, one instance drives one matching session.
 * The region, the bounds and the last match state are kept here so generated
 * implementations only provide the two primitives below; everything else, including
 * {@code split}, {@code replaceAll}, {@code appendReplacement} and {@code results()},
 * is implemented once in {@link Regex} and in this class.
 */
public abstract class Matcher implements MatchResult {
    private final Regex parent;
    private final int[] groups;
    private CharSequence text;
    private int from;
    private int to;
    private boolean transparentBounds;
    private boolean anchoringBounds = true;
    private int first = -1;
    private int last;
    private int previousEnd = -1;
    private int appendPos;
    private boolean hitEnd;
    private boolean requireEnd;
    private int modCount;
    private boolean searchExhausted;

    /**
     * Constructor for generated implementations.
     *
     * @param parent the owning regex.
     * @param text   the input to match.
     */
    protected Matcher(final Regex parent, final CharSequence text) {
        this.parent = Objects.requireNonNull(parent, "parent");
        this.text = Objects.requireNonNull(text, "text");
        this.to = text.length();
        this.groups = new int[2 * (parent.groupCount() + 1)];
        Arrays.fill(groups, -1);
    }

    // ------------------------------------------------------------------ primitives

    /**
     * Tries to match the pattern at the given position, writing the captured offsets in
     * {@link #groups()}.
     * <p>
     * A failing attempt must leave the groups in a state where only the offsets written
     * before the failure can be observed; {@link #find()} and {@link #matches()} only read
     * them after a success.
     *
     * @param position the position to start the match at.
     * @return {@code true} if the pattern matches at this position.
     */
    protected abstract boolean matchAt(int position);

    /**
     * Tries to match the pattern at the given position and to consume the whole region.
     * <p>
     * The default implementation delegates to {@link #matchAt(int)} and lets the caller
     * check the end of the match; generated implementations override it with an entry
     * point which anchors the end, so an alternative which does not reach the end can
     * still be retried.
     *
     * @param position the position to start the match at.
     * @return {@code true} if the pattern matches the whole region from this position.
     */
    protected boolean anchoredMatchAt(final int position) {
        return matchAt(position);
    }

    /**
     * Finds the next candidate position for a match.
     * <p>
     * The default implementation returns {@code from}, which makes {@link #find()} try
     * every position. Generated implementations override it with a literal prefilter so
     * a long input is skipped without entering the matching code.
     *
     * @param from the first position to consider, inclusive.
     * @param to   the last position to consider, inclusive.
     * @return a candidate position in {@code [from, to]}, or a negative value if there is none.
     */
    protected int scan(final int from, final int to) {
        return from;
    }

    /**
     * Generated-code opt-in for a complete, captureless single-character pattern.
     * The nonempty set must contain only fixed, non-surrogate BMP characters, with
     * no flags, assertions or other matching effects. Returning {@code null} keeps
     * replacements on the ordinary matching path.
     *
     * @return the immutable eligible character set, or {@code null}.
     */
    protected String directReplacementCharacters() {
        return null;
    }

    /**
     * @return the input of this matcher.
     */
    protected final CharSequence input() {
        return text;
    }

    /**
     * @return the captured offsets, {@code 2 * (groupCount + 1)} entries, unmatched groups
     * being {@code -1}; the whole match occupies index {@code 0} and {@code 1}.
     */
    protected final int[] groups() {
        return groups;
    }

    /**
     * @return the previous successful match end, or the region start before any success.
     */
    protected final int previousMatchEnd() {
        return previousEnd < 0 ? from : previousEnd;
    }

    /**
     * The region is exposed to generated code through the public
     * {@link #regionStart()} and {@link #regionEnd()} accessors.
     *
     * @return {@code true} if the lookaround constructs can read outside the region.
     */
    protected final boolean transparentBounds() {
        return transparentBounds;
    }

    /**
     * @return {@code true} if the anchors match the region boundaries.
     */
    protected final boolean anchoringBounds() {
        return anchoringBounds;
    }

    /**
     * Marks the end of the input as reached, see {@link #hitEnd()}.
     */
    protected final void markHitEnd() {
        hitEnd = true;
    }

    /**
     * Marks the result as depending on the end of the input, see {@link #requireEnd()}.
     */
    protected final void markRequireEnd() {
        requireEnd = true;
    }

    // ------------------------------------------------------------------ state

    public Matcher reset() {
        from = 0;
        to = text.length();
        first = -1;
        last = 0;
        previousEnd = -1;
        appendPos = 0;
        searchExhausted = false;
        Arrays.fill(groups, -1);
        modCount++;
        return this;
    }

    public Matcher reset(final CharSequence input) {
        text = Objects.requireNonNull(input, "input");
        return reset();
    }

    public Matcher region(final int start, final int end) {
        if (start < 0 || start > text.length()) {
            throw new IndexOutOfBoundsException("start");
        }
        if (end < 0 || end > text.length()) {
            throw new IndexOutOfBoundsException("end");
        }
        if (start > end) {
            throw new IndexOutOfBoundsException("start > end");
        }
        reset();
        from = start;
        to = end;
        return this;
    }

    public Matcher useTransparentBounds(final boolean value) {
        transparentBounds = value;
        return this;
    }

    public Matcher useAnchoringBounds(final boolean value) {
        anchoringBounds = value;
        return this;
    }

    // ------------------------------------------------------------------ matching

    public boolean matches() {
        first = -1;
        searchExhausted = false;
        modCount++;
        hitEnd = false;
        requireEnd = false;
        Arrays.fill(groups, -1);
        if (anchoredMatchAt(from)) {
            if (groups[1] == to) {
                first = from;
                last = to;
                previousEnd = last;
                return true;
            }
            // a partial match reaching the end consumed the whole region: anchored hitEnd case
            if (groups[1] >= to) {
                hitEnd = true;
            }
        }
        first = -1;
        return false;
    }

    public boolean lookingAt() {
        first = -1;
        searchExhausted = false;
        modCount++;
        hitEnd = false;
        requireEnd = false;
        Arrays.fill(groups, -1);
        if (matchAt(from)) {
            first = from;
            last = groups[1];
            previousEnd = last;
            return true;
        }
        first = -1;
        return false;
    }

    public boolean find() {
        if (searchExhausted) {
            return false;
        }
        final var next = last == first ? last + 1 : last;
        return search(Math.max(next, from));
    }

    public boolean find(final int start) {
        if (start < 0 || start > text.length()) {
            throw new IndexOutOfBoundsException("Illegal start index");
        }
        reset();
        return search(start);
    }

    /** Whether generated analysis proves that a search can only start at the region beginning. */
    protected boolean searchAtStartOnly() {
        return false;
    }

    /** Advances a failed search candidate; Unicode-aware generated scanners override this. */
    protected int nextSearchPosition(final int position) {
        return position + 1;
    }

    /** Whether generated assertions can commit captures from a failed search candidate. */
    protected boolean retainsSearchCaptures() {
        return false;
    }

    /** Minimum number of character atoms studied for an unanchored search. */
    protected int minimumSearchLength() {
        return 0;
    }

    private boolean search(final int start) {
        modCount++;
        first = -1;
        if (start > to) {
            // Keep the search exhausted even though the failed operation invalidates first.
            searchExhausted = true;
            return false;
        }
        hitEnd = false;
        requireEnd = false;
        // Clear once per search, not per candidate: successful assertion captures
        // from failed candidates remain available to subsequent backreferences.
        Arrays.fill(groups, -1);
        if (searchAtStartOnly()) {
            if (start == from && matchAt(from)) {
                first = from;
                last = groups[1];
                previousEnd = last;
                return true;
            }
            return false;
        }
        var position = start;
        while (position <= to - minimumSearchLength()) {
            final var candidate = scan(position, to);
            if (candidate < 0 || candidate > to) {
                hitEnd = true;
                return false;
            }
            if (!retainsSearchCaptures()) {
                Arrays.fill(groups, -1);
            }
            if (matchAt(candidate)) {
                first = candidate;
                last = groups[1];
                previousEnd = last;
                return true;
            }
            if (candidate >= to) {
                // nothing left to try, and the failing attempt reached the end of the input
                hitEnd = true;
            }
            position = nextSearchPosition(candidate);
        }
        hitEnd = true;
        first = -1;
        return false;
    }

    public boolean hitEnd() {
        return hitEnd;
    }

    public boolean requireEnd() {
        return requireEnd;
    }

    @Override
    public boolean hasMatch() {
        return first >= 0;
    }

    public int regionStart() {
        return from;
    }

    public int regionEnd() {
        return to;
    }

    public boolean hasTransparentBounds() {
        return transparentBounds;
    }

    public boolean hasAnchoringBounds() {
        return anchoringBounds;
    }

    public Regex pattern() {
        return parent;
    }

    // ------------------------------------------------------------------ groups

    @Override
    public int groupCount() {
        return parent.groupCount();
    }

    @Override
    public Map<String, Integer> namedGroups() {
        return parent.namedGroups();
    }

    @Override
    public int start() {
        return start(0);
    }

    @Override
    public int start(final int group) {
        checkGroup(group);
        return groups[2 * group];
    }

    @Override
    public int start(final String name) {
        return start(groupIndex(name));
    }

    @Override
    public int end() {
        return end(0);
    }

    @Override
    public int end(final int group) {
        checkGroup(group);
        return groups[2 * group + 1];
    }

    @Override
    public int end(final String name) {
        return end(groupIndex(name));
    }

    @Override
    public String group() {
        return group(0);
    }

    @Override
    public String group(final int group) {
        final var start = start(group);
        if (start < 0) {
            return null;
        }
        return text.subSequence(start, end(group)).toString();
    }

    @Override
    public String group(final String name) {
        return group(groupIndex(name));
    }

    private int groupIndex(final String name) {
        Objects.requireNonNull(name, "name");
        checkMatch();
        final var index = parent.namedGroups().get(name);
        if (index == null) {
            throw new IllegalArgumentException("No group with name <" + name + ">");
        }
        return index;
    }

    private void checkGroup(final int group) {
        checkMatch();
        if (group < 0 || group > parent.groupCount()) {
            throw new IndexOutOfBoundsException("No group " + group);
        }
    }

    private void checkMatch() {
        if (first < 0) {
            throw new IllegalStateException("No match available");
        }
    }

    // ------------------------------------------------------------------ replacement

    public Matcher appendReplacement(final StringBuilder buffer, final String replacement) {
        checkMatch();
        Objects.requireNonNull(buffer, "buffer");
        return appendReplacement(buffer, replacement, replacement != null && isLiteralReplacement(replacement));
    }

    private Matcher appendReplacement(final StringBuilder buffer, final String replacement, final boolean literal) {
        final var length = buffer.length();
        try {
            buffer.append(text, appendPos, groups[0]);
            if (literal) {
                buffer.append(replacement);
            } else {
                appendExpanded(buffer, replacement);
            }
        } catch (final IllegalArgumentException invalidReplacement) {
            // Like the JDK, roll back syntax/name errors, but not null/index errors.
            buffer.setLength(length);
            throw invalidReplacement;
        }
        appendPos = groups[1];
        modCount++;
        return this;
    }

    public StringBuilder appendTail(final StringBuilder buffer) {
        Objects.requireNonNull(buffer, "buffer");
        buffer.append(text, Math.min(appendPos, text.length()), text.length());
        return buffer;
    }

    public String replaceAll(final String replacement) {
        reset();
        if (text instanceof String input) {
            final var characters = directReplacementCharacters();
            if (characters != null) {
                final var position = directReplacementStart(input, characters);
                if (position < 0) {
                    finishDirectReplacement();
                    return input;
                }
                if (replacement != null && isLiteralReplacement(replacement)) {
                    return replaceAllDirect(input, replacement, characters, position);
                }
            }
        }
        if (!find()) {
            return text.toString();
        }
        Objects.requireNonNull(replacement, "replacement");
        if (isLiteralReplacement(replacement)) {
            return replaceAllLiteral(replacement);
        }
        final var result = new StringBuilder();
        do {
            appendReplacement(result, replacement, false);
        } while (find());
        return appendTail(result).toString();
    }

    private int directReplacementStart(final String input, final String characters) {
        // Only the initial presence check uses suffix indexOf calls. Repeating two
        // such calls per match would be quadratic when one character is absent.
        var position = -1;
        if (characters.length() <= 2) {
            position = input.indexOf(characters.charAt(0));
            if (characters.length() == 2) {
                final var second = input.indexOf(characters.charAt(1));
                if (position < 0 || second >= 0 && second < position) {
                    position = second;
                }
            }
        } else {
            for (var cursor = 0; cursor < to; cursor++) {
                if (characters.indexOf(input.charAt(cursor)) < 0) {
                    continue;
                }
                position = cursor;
                break;
            }
        }
        return position;
    }

    private String replaceAllDirect(
            final String input, final String replacement, final String characters, final int position) {
        StringBuilder result = null;
        for (var cursor = position; cursor < to; cursor++) {
            final var current = input.charAt(cursor);
            if (characters.indexOf(current) < 0) {
                continue;
            }
            first = cursor;
            last = cursor + 1;
            previousEnd = last;
            groups[0] = cursor;
            groups[1] = last;
            modCount++; // successful search
            if (result == null && (replacement.length() != 1 || replacement.charAt(0) != current)) {
                result = new StringBuilder(literalReplacementCapacity(replacement, true));
                result.append(input, 0, cursor);
            } else if (result != null) {
                result.append(input, appendPos, cursor);
            }
            if (result != null) {
                result.append(replacement);
            }
            appendPos = last;
            modCount++; // literal appendReplacement, including unchanged matches
        }
        finishDirectReplacement();
        return result == null ? input : appendTail(result).toString();
    }

    private void finishDirectReplacement() {
        // A complete, nonempty single-character pattern has no assertions,
        // captures or zero-width success: its final search always reaches the
        // input end, fails and leaves the preceding successful end unchanged.
        first = -1;
        hitEnd = true;
        requireEnd = false;
        Arrays.fill(groups, -1);
        modCount++;
    }

    private String replaceAllLiteral(final String replacement) {
        while (unchangedLiteral(replacement)) {
            // Preserve appendReplacement's state even when there is nothing to copy.
            appendPos = groups[1];
            modCount++;
            if (!find()) {
                return text.toString();
            }
        }
        // Copy an unchanged prefix only once. Keep literal copying out of the
        // expansion/rollback path. Later matches may remove the remaining suffix,
        // so only preallocate its first bounded portion.
        final var result = new StringBuilder(literalReplacementCapacity(replacement, true));
        appendPos = 0;
        do {
            result.append(text, appendPos, groups[0]).append(replacement);
            appendPos = groups[1];
            modCount++;
        } while (find());
        return appendTail(result).toString();
    }

    public String replaceAll(final Function<MatchResult, String> replacer) {
        Objects.requireNonNull(replacer, "replacer");
        reset();
        if (!find()) {
            return text.toString();
        }
        final var result = new StringBuilder();
        do {
            appendReplacement(result, replacement(replacer));
        } while (find());
        return appendTail(result).toString();
    }

    public String replaceFirst(final String replacement) {
        Objects.requireNonNull(replacement, "replacement");
        reset();
        if (!find()) {
            return text.toString();
        }
        if (isLiteralReplacement(replacement)) {
            if (unchangedLiteral(replacement)) {
                appendPos = groups[1];
                modCount++;
                return text.toString();
            }
            final var result = new StringBuilder(literalReplacementCapacity(replacement, false));
            result.append(text, 0, groups[0]).append(replacement);
            appendPos = groups[1];
            modCount++;
            return appendTail(result).toString();
        }
        final var result = new StringBuilder();
        appendReplacement(result, replacement, false);
        return appendTail(result).toString();
    }

    private int literalReplacementCapacity(final String replacement, final boolean all) {
        final var suffix = text.length() - groups[1];
        // The prefix and first replacement are known output. Unlike replaceFirst,
        // replaceAll cannot assume that the as-yet-unmatched suffix survives.
        return (int) Math.min(
                Integer.MAX_VALUE, (long) groups[0] + replacement.length() + (all ? Math.min(suffix, 4096) : suffix));
    }

    private boolean unchangedLiteral(final String replacement) {
        return text instanceof String input
                && groups[1] - groups[0] == replacement.length()
                && input.regionMatches(groups[0], replacement, 0, replacement.length());
    }

    public String replaceFirst(final Function<MatchResult, String> replacer) {
        Objects.requireNonNull(replacer, "replacer");
        reset();
        if (!find()) {
            return text.toString();
        }
        final var result = new StringBuilder();
        appendReplacement(result, replacement(replacer));
        return appendTail(result).toString();
    }

    private String replacement(final Function<MatchResult, String> replacer) {
        final var expected = modCount;
        final var value = replacer.apply(this);
        if (expected != modCount) {
            throw new ConcurrentModificationException();
        }
        return value;
    }

    /**
     * Appends a literal replacement without expanding group references.
     *
     * @param buffer the target buffer.
     * @param value  the replacement, {@code null} appends nothing.
     * @return this matcher.
     */
    protected final Matcher appendReplacementLiteral(final StringBuilder buffer, final String value) {
        if (first < 0) {
            throw new IllegalStateException("No match available");
        }
        buffer.append(text, appendPos, groups[0]);
        if (value != null) {
            buffer.append(value);
        }
        appendPos = groups[1];
        modCount++;
        return this;
    }

    private void appendExpanded(final StringBuilder buffer, final String replacement) {
        var cursor = 0;
        final var length = replacement.length();
        while (cursor < length) {
            final var current = replacement.charAt(cursor);
            if (current == '\\') {
                cursor++;
                if (cursor == length) {
                    throw new IllegalArgumentException("character to be escaped is missing");
                }
                buffer.append(replacement.charAt(cursor++));
            } else if (current == '$') {
                cursor++;
                if (cursor < length && replacement.charAt(cursor) == '{') {
                    final var close = replacement.indexOf('}', cursor);
                    if (close < 0) {
                        throw new IllegalArgumentException("named capturing group is missing trailing '}'");
                    }
                    final var name = replacement.substring(cursor + 1, close);
                    if (name.isEmpty() || !isLetter(name.charAt(0))) {
                        throw new IllegalArgumentException("Invalid named capturing group");
                    }
                    for (var i = 1; i < name.length(); i++) {
                        if (!isLetter(name.charAt(i)) && !isDigit(name.charAt(i))) {
                            throw new IllegalArgumentException("Invalid named capturing group");
                        }
                    }
                    appendGroup(buffer, groupIndex(name));
                    cursor = close + 1;
                } else {
                    if (cursor == length || !isDigit(replacement.charAt(cursor))) {
                        throw new IllegalArgumentException("Illegal group reference");
                    }
                    var group = replacement.charAt(cursor++) - '0';
                    while (cursor < length && isDigit(replacement.charAt(cursor))) {
                        final var candidate = (long) group * 10 + (replacement.charAt(cursor) - '0');
                        if (candidate > groupCount()) {
                            break;
                        }
                        group = (int) candidate;
                        cursor++;
                    }
                    appendGroup(buffer, group);
                }
            } else {
                buffer.append(current);
                cursor++;
            }
        }
    }

    private static boolean isDigit(final char value) {
        return value >= '0' && value <= '9';
    }

    private static boolean isLetter(final char value) {
        return value >= 'a' && value <= 'z' || value >= 'A' && value <= 'Z';
    }

    private static boolean isLiteralReplacement(final String replacement) {
        return !replacement.contains("$") && !replacement.contains("\\");
    }

    private void appendGroup(final StringBuilder buffer, final int group) {
        final var begin = start(group);
        if (begin >= 0) {
            buffer.append(text, begin, end(group));
        }
    }

    // ------------------------------------------------------------------ streams and snapshots

    public Stream<MatchResult> results() {
        final var spliterator =
                new Spliterators.AbstractSpliterator<MatchResult>(
                        Long.MAX_VALUE, Spliterator.ORDERED | Spliterator.NONNULL) {
                    private int expected = -1;
                    private boolean exhausted;

                    @Override
                    public boolean tryAdvance(final Consumer<? super MatchResult> action) {
                        Objects.requireNonNull(action, "action");
                        if (expected != -1 && expected != modCount) {
                            throw new ConcurrentModificationException();
                        }
                        if (exhausted) {
                            return false;
                        }
                        if (!find()) {
                            expected = modCount;
                            exhausted = true;
                            return false;
                        }
                        expected = modCount;
                        action.accept(toMatchResult());
                        return true;
                    }
                };
        return StreamSupport.stream(spliterator, false);
    }

    public MatchResult toMatchResult() {
        return new Snapshot(text.toString(), groups.clone(), parent.groupCount(), parent.namedGroups(), first >= 0);
    }

    @Override
    public String toString() {
        return "matcher(" + parent.pattern() + ")";
    }

    /**
     * Immutable copy of the state of a matcher, as {@code Matcher.toMatchResult} returns.
     */
    private static final class Snapshot implements MatchResult {
        private final String text;
        private final int[] groups;
        private final int groupCount;
        private final Map<String, Integer> namedGroups;
        private final boolean matched;

        private Snapshot(
                final String text,
                final int[] groups,
                final int groupCount,
                final Map<String, Integer> namedGroups,
                final boolean matched) {
            this.text = text;
            this.groups = groups;
            this.groupCount = groupCount;
            this.namedGroups = namedGroups;
            this.matched = matched;
        }

        @Override
        public int start() {
            return start(0);
        }

        @Override
        public int start(final int group) {
            checkGroup(group);
            return groups[2 * group];
        }

        @Override
        public int start(final String name) {
            return start(require(name));
        }

        @Override
        public int end() {
            return end(0);
        }

        @Override
        public int end(final int group) {
            checkGroup(group);
            return groups[2 * group + 1];
        }

        @Override
        public int end(final String name) {
            return end(require(name));
        }

        @Override
        public String group() {
            return group(0);
        }

        @Override
        public String group(final int group) {
            final var begin = start(group);
            return begin < 0 ? null : text.substring(begin, end(group));
        }

        @Override
        public String group(final String name) {
            return group(require(name));
        }

        @Override
        public int groupCount() {
            return groupCount;
        }

        @Override
        public Map<String, Integer> namedGroups() {
            return namedGroups;
        }

        @Override
        public boolean hasMatch() {
            return matched;
        }

        private int require(final String name) {
            Objects.requireNonNull(name, "name");
            final var index = namedGroups.get(name);
            if (index == null) {
                throw new IllegalArgumentException("No group with name <" + name + ">");
            }
            return index;
        }

        private void checkGroup(final int group) {
            if (!matched) {
                throw new IllegalStateException("No match available");
            }
            if (group < 0 || group > groupCount) {
                throw new IndexOutOfBoundsException("No group " + group);
            }
        }

        @Override
        public String toString() {
            return text;
        }
    }
}

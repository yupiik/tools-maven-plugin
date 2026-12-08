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

import java.util.Map;

/**
 * The result of a match operation.
 * <p>
 * The methods mirror {@code java.util.regex.MatchResult}, including the ones which only
 * exist from Java 21 on, so a code base can migrate without changing call sites.
 * Offsets are indexes in the matched {@link CharSequence}, not in the region: a
 * {@code region} shifts the search window, not the reported positions.
 * <p>
 * An implementation is only valid until the next match operation of the {@link Matcher}
 * it comes from, unless it is an explicit snapshot.
 */
public interface MatchResult {
    /**
     * @return the start offset of the whole match, or {@code -1} if it did not match.
     */
    int start();

    /**
     * @param group the index of the capturing group, {@code 0} being the whole match.
     * @return the start offset of the group, or {@code -1} if it did not participate.
     */
    int start(int group);

    /**
     * @param name the name of the capturing group.
     * @return the start offset of the group.
     * @throws IllegalArgumentException if there is no group with this name.
     */
    int start(String name);

    /**
     * @return the end offset of the whole match, exclusive.
     */
    int end();

    /**
     * @param group the index of the capturing group, {@code 0} being the whole match.
     * @return the end offset of the group, exclusive, or {@code -1} if it did not participate.
     */
    int end(int group);

    /**
     * @param name the name of the capturing group.
     * @return the end offset of the group, exclusive.
     * @throws IllegalArgumentException if there is no group with this name.
     */
    int end(String name);

    /**
     * @return the matched sub sequence of the whole match.
     */
    String group();

    /**
     * @param group the index of the capturing group, {@code 0} being the whole match.
     * @return the matched sub sequence, or {@code null} if the group did not participate.
     */
    String group(int group);

    /**
     * @param name the name of the capturing group.
     * @return the matched sub sequence, or {@code null} if the group did not participate.
     * @throws IllegalArgumentException if there is no group with this name.
     */
    String group(String name);

    /**
     * @return the number of capturing groups of the pattern, the whole match excluded.
     */
    int groupCount();

    /**
     * @return an immutable map of the named capturing groups, name to index.
     */
    Map<String, Integer> namedGroups();

    /**
     * @return {@code true} if a match was attempted and one was found.
     */
    boolean hasMatch();
}

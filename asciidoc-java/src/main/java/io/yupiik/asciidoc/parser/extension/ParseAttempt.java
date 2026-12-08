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
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

/** A declined probe or a positive consumed extent with construction delayed until acceptance. */
public final class ParseAttempt<C> {
    private final int consumed;
    private final Function<C, List<Element>> build;

    private ParseAttempt(final int consumed, final Function<C, List<Element>> build) {
        this.consumed = consumed;
        this.build = build;
    }

    public static <C> ParseAttempt<C> decline() {
        return new ParseAttempt<>(0, null);
    }

    public static <C> ParseAttempt<C> match(
            final int consumed, final Function<C, List<Element>> build) {
        if (consumed <= 0) {
            throw new IllegalArgumentException("An accepted parser must make positive progress");
        }
        return new ParseAttempt<>(consumed, Objects.requireNonNull(build, "build"));
    }

    public boolean matched() {
        return build != null;
    }

    public int consumed() {
        return consumed;
    }

    List<Element> build(final C commit) {
        return List.copyOf(Objects.requireNonNull(build.apply(commit), "extension output"));
    }
}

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

import io.yupiik.regex.api.Regex;

import java.util.Objects;

/** A fixed production expression and the operation performed by its caller. */
public record ProductionWorkload(String name, Regex regex, Operation operation,
                                 String[] inputs, String replacement, int limit) {
    public ProductionWorkload {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(regex, "regex");
        Objects.requireNonNull(operation, "operation");
        inputs = inputs.clone();
        if (inputs.length != 8) {
            throw new IllegalArgumentException("Expected eight seeds: " + name);
        }
        for (final var input : inputs) {
            Objects.requireNonNull(input, "input");
        }
    }

    public enum Operation {
        MATCHES, MATCH_CAPTURES, FIND_CAPTURES, REGION_LOOKING_AT, REGION_MATCHES,
        TRANSPARENT_FIND, NATIVE_PREFIX_FIND, ESCAPED_LOOKING_AT, FIND_FROM,
        REPLACE_ALL, REPLACE_FIRST, FUNCTIONAL_REPLACE, SPLIT, STRING_SPLIT
    }
}

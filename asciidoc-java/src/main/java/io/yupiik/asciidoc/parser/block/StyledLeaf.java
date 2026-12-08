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

import java.util.Map;

/** The raw content models selected by block styles, before inline or compound parsing. */
public enum StyledLeaf {
    NONE, SOURCE, LISTING, LITERAL;

    public static StyledLeaf of(final Map<String, String> options) {
        if (options == null) {
            return NONE;
        }
        // OptionsParser's established source representation uses the language slot instead of the style slot
        // when a language is supplied. Do not change that public options contract to dispatch the content model.
        return switch (options.getOrDefault("", "")) {
            case "source" -> SOURCE;
            case "listing" -> LISTING;
            case "literal" -> LITERAL;
            case "" -> options.containsKey("language") ? SOURCE : NONE;
            default -> NONE;
        };
    }

    public boolean accepts(final BlockClassifier.Kind kind) {
        return this != NONE && (kind == BlockClassifier.Kind.PARAGRAPH || kind == BlockClassifier.Kind.OPEN ||
                kind == BlockClassifier.Kind.CODE || kind == BlockClassifier.Kind.LITERAL);
    }
}

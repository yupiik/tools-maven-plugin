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
package io.yupiik.asciidoc.parser.substitution;

/** Intrinsic replacement text shared by ordinary inline parsing and selective pass attribute projection. */
public final class InlineIntrinsicAttributes {
    private InlineIntrinsicAttributes() {
        // no state
    }

    /** Values are replacement text, not source to parse again as quote or passthrough delimiters. */
    public static String value(final String name) {
        return switch (name) {
            case "plus" -> "&#43;";
            case "nbsp" -> "&#160;";
            case "empty" -> "";
            default -> null;
        };
    }
}

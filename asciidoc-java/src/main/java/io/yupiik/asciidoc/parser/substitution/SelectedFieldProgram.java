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

import io.yupiik.asciidoc.parser.internal.TextScanner;
import java.util.Map;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;

/** A lexical field selected by its producer, then bound once at its real block ingress. */
public record SelectedFieldProgram(String source, int preliminaryAttributePhases, NormalSubstitutionProgram program) {
    public SelectedFieldProgram(final String source, final int preliminaryAttributePhases) {
        this(source, preliminaryAttributePhases, null);
    }

    public SelectedFieldProgram bind(final Map<String, String> attributes, final Map<String, String> defaults,
                                     final TextScanner scanner, final InlineLeafParser grammar) {
        if (program != null) {
            return this;
        }
        return new SelectedFieldProgram(source, preliminaryAttributePhases,
                NormalSubstitutionProgram.selectedField(source, preliminaryAttributePhases, attributes, defaults, scanner, grammar));
    }
}

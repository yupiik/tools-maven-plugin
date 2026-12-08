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

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

import static java.util.Arrays.stream;

/** An ordered inline-only substitution program. No block parsing or implicit normal substitutions. */
public record InlineSubstitutionPlan(List<Family> families) {
    public InlineSubstitutionPlan {
        families = List.copyOf(families);
    }

    public enum Family {
        SPECIAL_CHARACTERS("specialcharacters"), QUOTES("quotes"), ATTRIBUTES("attributes"),
        REPLACEMENTS("replacements"), MACROS("macros"), POST_REPLACEMENTS("post_replacements");

        private final String name;

        Family(final String name) {
            this.name = name;
        }
    }

    public enum PassthroughPolicy { LITERAL, EXTRACT }

    @FunctionalInterface
    public interface OriginExecution {
        /** Grammar stages must retain opaque ranges and report their new output offsets. */
        InlineSource apply(Family family, InlineSource source);
    }

    /**
     * Extract only original ranges, before any family executes. Grammar callbacks see the complete
     * text (quotes may span opaque ranges); other callbacks see only unprotected chunks.
     * No generated source is searched for passthrough delimiters.
     */
    public String executeWithOrigins(final String source, final OriginExecution execution) {
        var result = families.contains(Family.MACROS) ?
                InlineSource.extract(source, new TextScanner()) : InlineSource.literal(source);
        for (final var family : families) {
            if (family == Family.QUOTES || family == Family.MACROS) {
                result = execution.apply(family, result);
            } else {
                result = result.mapOutside(text -> {
                    final var output = execution.apply(family, InlineSource.literal(text));
                    if (!output.opaqueRanges().isEmpty()) {
                        throw new IllegalArgumentException("A substitution cannot introduce opaque origins");
                    }
                    return output.text();
                });
            }
        }
        return result.restore();
    }

    /**
     * Scope-aware adapter. The attributes callback owns the entire invocation, including opaque
     * ranges: cancellation must be reduced once, not independently on each unprotected chunk.
     * Extraction uses the caller's scanner so lexical extension dispatch remains intact.
     */
    public String executeWithOrigins(final String source, final TextScanner scanner,
                                     final OriginExecution execution,
                                     final Function<InlineSource, InlineSource> attributes) {
        var result = families.contains(Family.MACROS) ? InlineSource.extract(source, scanner) : InlineSource.literal(source);
        for (final var family : families) {
            if (family == Family.ATTRIBUTES) {
                result = attributes.apply(result);
            } else if (family == Family.QUOTES || family == Family.MACROS) {
                result = execution.apply(family, result);
            } else {
                result = result.mapOutside(text -> {
                    final var output = execution.apply(family, InlineSource.literal(text));
                    if (!output.opaqueRanges().isEmpty()) {
                        throw new IllegalArgumentException("A substitution cannot introduce opaque origins");
                    }
                    return output.text();
                });
            }
        }
        return result.restore();
    }

    public static InlineSubstitutionPlan resolve(final String source, final Consumer<String> warning) {
        final var normalized = SubstitutionParser.resolvePass(source == null ? "" : source, warning).get("pass-subs");
        return new InlineSubstitutionPlan(normalized == null ? List.of() :
                stream(normalized.split(","))
                        .map(name -> stream(Family.values()).filter(it -> it.name.equals(name)).findFirst().orElseThrow())
                        .toList());
    }

    public static String specialCharacters(final String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}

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
package io.yupiik.asciidoc.parser.inline;

import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.substitution.InlineIntrinsicAttributes;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Source-position attribute values, not substituted source. Counters remain renderer-owned. */
public final class PassAttributeContext {
    private static final String VALUE = "pass-attribute-value:";
    private static final String ABSENT = "pass-attribute-absent:";
    private static final String GRAMMAR = "pass-grammar:";
    private static final List<String> GRAMMAR_ATTRIBUTES = List.of("imagesdir",
            "unstyled-hash-format", "blank-target-macros", "inline-macro-raw-content");

    private PassAttributeContext() {
        // no state
    }

    public static Map<String, String> project(final String source, final Map<String, String> options,
                                              final Map<String, String> attributes, final Map<String, String> defaults,
                                              final TextScanner scanner) {
        final var projected = new HashMap<>(options);
        final var families = options.getOrDefault("pass-subs", "");
        if (families.contains("quotes") || families.contains("macros")) {
            for (final var name : GRAMMAR_ATTRIBUTES) {
                final var value = attributes.getOrDefault(name, defaults.get(name));
                if (value != null) {
                    projected.put(GRAMMAR + name, value);
                } else {
                    projected.put(ABSENT + GRAMMAR + name, "");
                }
            }
        }
        if (!families.contains("attributes")) {
            return Map.copyOf(projected);
        }
        // Policy belongs to the source-position environment, even without a reference to it.
        final var missingPolicy = attributes.containsKey("attribute-missing") ? attributes.get("attribute-missing") :
                AttributeEnvironment.isExplicitlyUnset(attributes, "attribute-missing") ? null : defaults.get("attribute-missing");
        if (missingPolicy != null) {
            projected.put(VALUE + "attribute-missing", missingPolicy);
        } else if (AttributeEnvironment.isExplicitlyUnset(attributes, "attribute-missing")) {
            projected.put(ABSENT + "attribute-missing", "");
        }
        int next = 0;
        TextScanner.AttributeReference reference;
        while ((reference = scanner.nextAttributeReference(source, next)) != null) {
            next = reference.end();
            final var name = source.substring(reference.start() + 1, reference.end() - 1);
            if (name.startsWith("counter:") || name.startsWith("counter2:") || !scanner.isAttributeReferenceName(name)) {
                continue;
            }
            final var value = attributes.get(name);
            final var intrinsic = InlineIntrinsicAttributes.value(name);
            final var fallback = intrinsic != null && AttributeEnvironment.isExplicitlyUnset(attributes, name) ? null : defaults.get(name);
            final var resolved = value != null ? InlineSubstitutionPlan.specialCharacters(value) : fallback != null ? fallback : intrinsic;
            if (resolved == null) {
                projected.put(ABSENT + name, "");
            } else {
                projected.put(VALUE + name, resolved);
            }
        }
        return Map.copyOf(projected);
    }

    public static Map<String, String> grammarAttributes(final Map<String, String> options, final Map<String, String> fallback) {
        final var attributes = new HashMap<>(fallback);
        for (final var name : GRAMMAR_ATTRIBUTES) {
            if (options.containsKey(ABSENT + GRAMMAR + name)) {
                attributes.remove(name);
            } else if (options.containsKey(GRAMMAR + name)) {
                attributes.put(name, options.get(GRAMMAR + name));
            }
        }
        return attributes;
    }

    public static String resolve(final String name, final Map<String, String> options, final Function<String, String> fallback) {
        if (options.containsKey(ABSENT + name)) {
            return null;
        }
        return options.containsKey(VALUE + name) ? options.get(VALUE + name) : fallback.apply(name);
    }
}

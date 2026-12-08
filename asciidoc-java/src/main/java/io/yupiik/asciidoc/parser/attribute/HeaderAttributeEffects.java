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
package io.yupiik.asciidoc.parser.attribute;

import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineIntrinsicAttributes;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.SelectiveAttributes;

import io.yupiik.regex.api.GeneratedPattern;
import io.yupiik.regex.api.Regex;
import java.math.BigInteger;
import java.util.Map;
import java.util.function.Consumer;

/** Header assignment effects. The environment, including ordinary counter seeds, belongs to the caller. */
public final class HeaderAttributeEffects {
    private static final Regex INTEGER = HeaderAttributeEffects_PatternsImpl.INSTANCE.integer();

    // Package accessibility is required by the generated top-level implementation.
    interface Patterns {
        @GeneratedPattern("[+-]?[0-9]+")
        Regex integer();
    }
    private final TextScanner scanner;
    private final Map<String, String> defaults;
    private final Consumer<String> warning;

    public HeaderAttributeEffects(final TextScanner scanner, final Map<String, String> defaults,
                                  final Consumer<String> warning) {
        this.scanner = scanner;
        this.defaults = defaults;
        this.warning = warning;
    }
    /** Normalize one continued physical header line without evaluating its references. */
    public String continueValue(final String value, final String next) {
        return value.substring(0, value.length() - 1).strip() + (next == null ? "" : ' ' + next.strip());
    }


    /** Complete all resolver effects before the shared transaction kernel reduces missing lines. */
    public String evaluate(final String value, final Map<String, String> attributes) {
        // Literal assignments have no effects or missing-reference reduction. Custom scanners
        // still own reference recognition, even when the default delimiter is absent.
        if (scanner.getClass() == TextScanner.class && value.indexOf('{') < 0) {
            return value;
        }
        final var policy = lookup("attribute-missing", attributes);
        return SelectiveAttributes.apply(InlineSource.literal(value), scanner, name -> {
            if (name.startsWith("counter:") || name.startsWith("counter2:")) {
                final boolean silent = name.startsWith("counter2:");
                final var target = name.substring(silent ? 9 : 8);
                final int colon = target.indexOf(':');
                final var counter = (colon > 0 ? target.substring(0, colon) : target).strip();
                final var seed = colon > 0 ? target.substring(colon + 1).strip() : "1";
                final var current = lookup(counter, attributes);
                final var next = current == null || current.isEmpty() ? seed : successor(current);
                attributes.put(counter, next);
                return silent ? "" : next;
            }
            final var resolved = lookup(name, attributes);
            if (resolved != null) {
                return resolved;
            }
            if ("warn".equals(policy)) {
                warning.accept("skipping reference to missing attribute: " + name);
            }
            return "drop".equals(policy) ? "" : null;
        }, "drop-line".equals(policy)).text();
    }

    private String lookup(final String name, final Map<String, String> attributes) {
        if (attributes.containsKey(name)) {
            return attributes.get(name);
        }
        if (AttributeEnvironment.isExplicitlyUnset(attributes, name)) {
            return null;
        }
        final var configured = defaults.get(name);
        if (configured != null) {
            return configured;
        }
        return switch (name) {
            case "sp" -> " ";
            default -> InlineIntrinsicAttributes.value(name);
        };
    }

    private String successor(final String value) {
        if (INTEGER.matcher(value).matches()) {
            return new BigInteger(value).add(BigInteger.ONE).toString();
        }
        // Ruby String#succ carries through alphanumeric runs, including punctuation-separated runs of the same kind.
        final var next = new StringBuilder(value);
        int insertion = -1;
        char carry = 0;
        boolean digit = false;
        boolean separated = false;
        for (int i = next.length() - 1; i >= 0; i--) {
            final char c = next.charAt(i);
            final boolean isDigit = c >= '0' && c <= '9';
            final boolean lower = c >= 'a' && c <= 'z';
            final boolean upper = c >= 'A' && c <= 'Z';
            if (!isDigit && !lower && !upper) {
                separated = insertion >= 0;
                continue;
            }
            if (separated && digit != isDigit) {
                break;
            }
            insertion = i;
            digit = isDigit;
            separated = false;
            if (c != '9' && c != 'z' && c != 'Z') {
                next.setCharAt(i, (char) (c + 1));
                return next.toString();
            }
            next.setCharAt(i, isDigit ? '0' : lower ? 'a' : 'A');
            carry = isDigit ? '1' : lower ? 'a' : 'A';
        }
        if (insertion >= 0) {
            return next.insert(insertion, carry).toString();
        }
        final int last = value.offsetByCodePoints(value.length(), -1);
        return value.substring(0, last) + new String(Character.toChars(value.codePointAt(last) + 1));
    }
}

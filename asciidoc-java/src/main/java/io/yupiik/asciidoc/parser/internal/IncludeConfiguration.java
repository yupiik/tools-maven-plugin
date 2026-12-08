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
package io.yupiik.asciidoc.parser.internal;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Constructor-only include policy of the parser:
 * {@code include-extensions}, {@code include-extension-maxdepth} and {@code include-extension-<extension>-maxdepth}.
 * Document attributes cannot change this policy. An empty extension list means all extensions;
 * a blank depth is absent, the default maximum depth is 64, a depth below one is unlimited,
 * and an invalid constructor depth fails with its key.
 */
public class IncludeConfiguration {
    private static final String MAX_DEPTH_PREFIX = "include-extension-";
    private static final String MAX_DEPTH_SUFFIX = "-maxdepth";

    private final boolean allExtensions;
    private final List<String> extensions;
    private final Map<String, Integer> maxDepths;
    private final int maxDepth;

    /**
     * @param attributes the attributes of the parser; a max depth that is not a number fails.
     */
    public IncludeConfiguration(final Map<String, String> attributes) {
        // include-extensions lists the extensions an include line is read for (`adoc,txt` or `.adoc,.txt`, `.` for a file
        // without extension); every include line is read when it is not set, holds no extension or holds `*`
        // no list and no map is allocated when no include attribute is set, since a renderer creates a parser for each
        // nested renderer
        this.extensions = extensions(attributes.get("include-extensions"));
        this.allExtensions = extensions.isEmpty();

        // include-extension-java-maxdepth for `App.java`; a blank value is no attribute
        Map<String, Integer> depths = Map.of();
        for (final var attribute : attributes.entrySet()) {
            final var key = attribute.getKey();
            if (key.length() > MAX_DEPTH_PREFIX.length() + MAX_DEPTH_SUFFIX.length() &&
                    key.startsWith(MAX_DEPTH_PREFIX) && key.endsWith(MAX_DEPTH_SUFFIX)) {
                final var value = depth(key, attribute.getValue());
                if (value != null) {
                    if (depths.isEmpty()) {
                        depths = new HashMap<>();
                    }
                    depths.put(key.substring(MAX_DEPTH_PREFIX.length(), key.length() - MAX_DEPTH_SUFFIX.length()), value);
                }
            }
        }
        this.maxDepths = depths;
        final var common = depth("include-extension-maxdepth", attributes.get("include-extension-maxdepth"));
        this.maxDepth = common == null ? 64 : common;
    }

    private static List<String> extensions(final String list) {
        final var parsed = list == null || list.isBlank() ? List.<String>of() : new ArrayList<String>();
        boolean wildcard = false;
        if (list != null && !list.isBlank()) {
            for (final var item : list.split(",")) {
                final var value = item.strip();
                if ("*".equals(value)) {
                    wildcard = true;
                } else if (!value.isEmpty()) {
                    parsed.add(value.startsWith(".") ? value.substring(1) : value);
                }
            }
        }
        return wildcard ? List.of() : parsed;
    }

    /** Compatibility overload; document attributes never alter the constructor policy. */
    public boolean isIncludeExtension(final String target, final Map<String, String> documentAttributes) {
        return isIncludeExtension(target);
    }

    /**
     * @param target the target of an include line.
     * @return whether the include line is read, else it stays text.
     */
    public boolean isIncludeExtension(final String target) {
        if (allExtensions) {
            return true;
        }
        final var extension = extension(target);
        if (extensions.size() == 1) {
            return extensions.get(0).equals(extension);
        }
        for (final var value : extensions) {
            if (value.equals(extension)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The state of the file an include line brings: one level deeper than the file of the line, and its own include
     * lines are read up to the constructor max depth of its own extension, else of include-extension-maxdepth,
     * with a limit of 64 by default. A constructor value under 1 explicitly disables the limit.
     *
     * @param parent the state of the file that holds the include line.
     * @param target the target of the include line.
     * @return the state of the included file.
     */
    public IncludeState next(final IncludeState parent, final String target) {
        final var limit = maxDepths.getOrDefault(extension(target), maxDepth);
        final int depth = Math.incrementExact(parent.depth());
        return new IncludeState(depth, limit < 1 || depth < limit);
    }

    /**
     * Compatibility overload; document attributes never alter the constructor policy.
     * The target itself is still included at the limit, but its own directives stay literal.
     */
    public IncludeState next(final IncludeState parent, final String target, final Map<String, String> documentAttributes) {
        return next(parent, target);
    }

    private static Integer depth(final String key, final String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(value.strip());
        } catch (final NumberFormatException invalid) {
            final var error = new NumberFormatException("Invalid " + key + ": '" + value + "'");
            error.initCause(invalid);
            throw error;
        }
    }

    /**
     * @param target the target of an include.
     * @return the extension of the target, without its dot: {@code java} for {@code src/App.java}, empty for {@code LICENSE}.
     */
    protected String extension(final String target) {
        final int dot = target.lastIndexOf('.');
        return dot < 0 || dot < target.lastIndexOf('/') ? "" : target.substring(dot + 1);
    }
}

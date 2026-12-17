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
 * The include policy of the parser, read from the attributes given to its constructor:
 * {@code include-extensions}, {@code include-extension-maxdepth} and {@code include-extension-<extension>-maxdepth}.
 * A document can override them in its header, see {@link #overriding(Map)}; the policy is then resolved once for the document,
 * not at each include line.
 * An empty extension list means all extensions; a blank depth is absent, the default maximum depth is 64,
 * a depth below one is unlimited, and an invalid depth fails with its key.
 */
public class IncludeConfiguration {
    private static final String EXTENSIONS = "include-extensions";
    private static final String MAX_DEPTH = "include-extension-maxdepth";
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
        this(extensions(attributes.get(EXTENSIONS)), maxDepths(attributes, Map.of()), commonDepth(attributes, 64));
    }

    private IncludeConfiguration(final List<String> extensions, final Map<String, Integer> maxDepths, final int maxDepth) {
        this.extensions = extensions;
        this.allExtensions = extensions.isEmpty();
        this.maxDepths = maxDepths;
        this.maxDepth = maxDepth;
    }

    /**
     * Resolves the policy of a document: the include attributes of its header come before the ones of the constructor,
     * as {@code callout-mismatch} does. This is computed once for a document, from its header attributes, and an attribute
     * set later in the body does not change it.
     * <ul>
     *     <li>{@code include-extensions}: the one of the document, so it can list other extensions, or all of them with {@code *}.</li>
     *     <li>depth: the one of the extension of the document, else the one of the extension of the constructor, else
     *     {@code include-extension-maxdepth} of the document, else the one of the constructor.</li>
     * </ul>
     *
     * @param documentAttributes the attributes of the header of the document.
     * @return this when the document sets no include attribute (the check does not allocate), else the policy of the document.
     */
    public IncludeConfiguration overriding(final Map<String, String> documentAttributes) {
        if (documentAttributes.isEmpty()) {
            return this;
        }
        boolean overridden = false;
        for (final var key : documentAttributes.keySet()) {
            if (key.startsWith(MAX_DEPTH_PREFIX) || key.equals(EXTENSIONS)) { // include-extension-* or include-extensions
                overridden = true;
                break;
            }
        }
        if (!overridden) {
            return this;
        }
        final var list = documentAttributes.get(EXTENSIONS);
        return new IncludeConfiguration(
                list == null ? extensions : extensions(list),
                maxDepths(documentAttributes, maxDepths),
                commonDepth(documentAttributes, maxDepth));
    }

    // include-extension-java-maxdepth for `App.java`; a blank value is no attribute
    private static Map<String, Integer> maxDepths(final Map<String, String> attributes, final Map<String, Integer> defaults) {
        Map<String, Integer> depths = defaults;
        for (final var attribute : attributes.entrySet()) {
            final var key = attribute.getKey();
            if (key.length() > MAX_DEPTH_PREFIX.length() + MAX_DEPTH_SUFFIX.length() &&
                    key.startsWith(MAX_DEPTH_PREFIX) && key.endsWith(MAX_DEPTH_SUFFIX)) {
                final var value = depth(key, attribute.getValue());
                if (value != null) {
                    if (depths == defaults) {
                        depths = new HashMap<>(defaults);
                    }
                    depths.put(key.substring(MAX_DEPTH_PREFIX.length(), key.length() - MAX_DEPTH_SUFFIX.length()), value);
                }
            }
        }
        return depths;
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
     * lines are read up to the max depth of its own extension, else of include-extension-maxdepth,
     * with a limit of 64 by default. A value under 1 explicitly disables the limit.
     * The state keeps the policy of the document, if any.
     *
     * @param parent the state of the file that holds the include line.
     * @param target the target of the include line.
     * @return the state of the included file.
     */
    public IncludeState next(final IncludeState parent, final String target) {
        final var specific = maxDepths.isEmpty() ? null : maxDepths.get(extension(target));
        final int limit = specific == null ? maxDepth : specific;
        final int depth = Math.incrementExact(parent.depth());
        return new IncludeState(depth, limit < 1 || depth < limit, parent.configuration());
    }

    private static int commonDepth(final Map<String, String> attributes, final int defaultValue) {
        final var common = depth(MAX_DEPTH, attributes.get(MAX_DEPTH));
        return common == null ? defaultValue : common;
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

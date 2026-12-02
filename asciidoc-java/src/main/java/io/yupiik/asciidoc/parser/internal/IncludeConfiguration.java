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
 * The include attributes of the parser, read from the attributes given to its constructor:
 * {@code include-extensions}, {@code include-extension-maxdepth} and {@code include-extension-<extension>-maxdepth}.
 * They are also read from the document at each include, which comes before the constructor, see
 * {@link #isIncludeExtension(String, Map)} and {@link #next(IncludeState, String, Map)}.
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
        // include-extensions lists the extensions an include line is read for, see extensions(); no list and no map is
        // allocated when no include attribute is set, since a renderer creates a parser for each nested renderer
        final var parsed = extensions(attributes.get("include-extensions"));
        this.allExtensions = parsed == null;
        this.extensions = parsed == null ? List.of() : parsed;

        // include-extension-java-maxdepth for `App.java`; a blank value is no attribute
        Map<String, Integer> depths = Map.of();
        for (final var attribute : attributes.entrySet()) {
            final var key = attribute.getKey();
            if (key.length() > MAX_DEPTH_PREFIX.length() + MAX_DEPTH_SUFFIX.length() &&
                    key.startsWith(MAX_DEPTH_PREFIX) && key.endsWith(MAX_DEPTH_SUFFIX) &&
                    attribute.getValue() != null && !attribute.getValue().isBlank()) {
                if (depths.isEmpty()) {
                    depths = new HashMap<>();
                }
                depths.put(
                        key.substring(MAX_DEPTH_PREFIX.length(), key.length() - MAX_DEPTH_SUFFIX.length()),
                        Integer.parseInt(attribute.getValue().strip()));
            }
        }
        this.maxDepths = depths;
        final var common = attributes.get("include-extension-maxdepth");
        this.maxDepth = common == null || common.isBlank() ? -1 : Integer.parseInt(common.strip());
    }

    /**
     * @param list the value of {@code include-extensions}: {@code adoc,txt} or {@code .adoc,.txt}, {@code .} for a file
     *             without extension.
     * @return the extensions an include line is read for, or {@code null} for every one of them: when the list is not set,
     * is empty or holds no extension, or holds {@code *}.
     */
    private static List<String> extensions(final String list) {
        if (list == null || list.isBlank()) {
            return null;
        }
        final var parsed = new ArrayList<String>();
        for (final var item : list.split(",")) {
            final var value = item.strip();
            if ("*".equals(value)) {
                return null;
            } else if (!value.isEmpty()) {
                parsed.add(value.startsWith(".") ? value.substring(1) : value);
            }
        }
        return parsed.isEmpty() ? null : parsed;
    }

    /**
     * Same as {@link #isIncludeExtension(String)} with the attributes of the document: {@code include-extensions} set there
     * comes before the one of the constructor, so a document can list other extensions, or all of them with {@code *}.
     *
     * @param target             the target of an include line.
     * @param documentAttributes the attributes of the document when the include line is read.
     * @return whether the include line is read, else it stays text.
     */
    public boolean isIncludeExtension(final String target, final Map<String, String> documentAttributes) {
        final var list = documentAttributes.isEmpty() ? null : documentAttributes.get("include-extensions");
        if (list == null) {
            return isIncludeExtension(target);
        }
        final var fromDocument = extensions(list);
        return fromDocument == null || fromDocument.contains(extension(target));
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
     * lines are read up to the max depth of its own extension, else of include-extension-maxdepth, with no limit
     * (a value under 1, as {@code -1}) by default.
     *
     * @param parent the state of the file that holds the include line.
     * @param target the target of the include line.
     * @return the state of the included file.
     */
    public IncludeState next(final IncludeState parent, final String target) {
        return next(parent, target, Map.of());
    }

    /**
     * Same as {@link #next(IncludeState, String)} with the max depth attributes of the document, which come before the ones
     * of the constructor, as {@code callout-mismatch} does: the attribute of the extension of the document, else the one of
     * the extension of the constructor, else {@code include-extension-maxdepth} of the document, else the one of the
     * constructor. The document attributes are the ones set where the include line is, so an attribute set in an included
     * file applies after its include line, as any attribute.
     *
     * @param parent             the state of the file that holds the include line.
     * @param target             the target of the include line.
     * @param documentAttributes the attributes of the document when the include line is read.
     * @return the state of the included file.
     */
    public IncludeState next(final IncludeState parent, final String target, final Map<String, String> documentAttributes) {
        final int depth = parent.depth() + 1;
        final var extension = extension(target);
        Integer limit = documentAttributes.isEmpty() ? null : documentMaxDepth(documentAttributes, MAX_DEPTH_PREFIX + extension + MAX_DEPTH_SUFFIX);
        if (limit == null && !maxDepths.isEmpty()) {
            limit = maxDepths.get(extension);
        }
        if (limit == null && !documentAttributes.isEmpty()) {
            limit = documentMaxDepth(documentAttributes, MAX_DEPTH_PREFIX + "maxdepth");
        }
        final int effective = limit == null ? maxDepth : limit;
        return new IncludeState(depth, effective < 1 || depth < effective);
    }

    // a blank value is no attribute, as in the constructor
    private static Integer documentMaxDepth(final Map<String, String> documentAttributes, final String name) {
        final var value = documentAttributes.get(name);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(value.strip());
        } catch (final NumberFormatException nfe) {
            throw new NumberFormatException("Invalid value of the attribute '" + name + "': '" + value + "', a number is expected");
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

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
package io.yupiik.asciidoc.parser.engine;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.parser.extension.MacroFields;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.extension.AttributeSnapshot;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.SelectedFieldProgram;

import java.util.AbstractMap;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Immutable parser-owned options snapshot: BODY, selected FIELD invocations and source layout
 * are not authored attributes. Entries, equality and hash codes obey the ordinary Map contract.
 * Generic Map copies deliberately lose private provenance; use project/merge when retaining it.
 * Explicit attribute removals, when supplied, are privately snapshotted as well.
 */
public final class ParsingOptions extends AbstractMap<String, String> {
    public enum Layout { QUOTE, VERSE }

    /** Presentation added by the cell producer, never inferred from source-native quote styles. */
    public enum CellStyle { EMPHASIS, STRONG, MONOSPACE }

    public static CellStyle cellStyle(final Map<String, String> options) {
        return options instanceof ParsingOptions retained && retained.extras != null ? retained.extras.cellStyle : null;
    }

    /** Only the producer that actually adds a whole-cell style calls this boundary. */
    public static Map<String, String> retainCellStyle(final Map<String, String> options, final CellStyle style) {
        return new ParsingOptions(options, from(options), fields(options), layout(options), unsets(options),
                inlineField(options), anchorSyntax(options), anchorField(options), lexical(options),
                MacroFields.from(options), optionList(options), sectionNumbering(options), descriptionPrincipals(options),
                physicalLineBoundaries(options), style);
    }

    /** Lexical anchor syntax retained only by its parser producer. */
    public enum AnchorSyntax { BIBLIOGRAPHY, SHORTHAND_REFERENCE }

    private final Map<String, String> entries;
    private final NormalSubstitutionProgram body;
    private final boolean physicalLineBoundaries;
    private final InlineLeafParser lexical;
    private final Extras extras;

    /** Parser-owned principal identity and inline boundary, before nested blocks are appended. */
    public record DescriptionPrincipal(Element element, int inlineChildren) {
    }

    public static List<DescriptionPrincipal> descriptionPrincipals(final Map<String, String> options) {
        return options instanceof ParsingOptions retained && retained.extras != null ? retained.extras.descriptionPrincipals : List.of();
    }

    public static Map<String, String> retainDescriptionPrincipals(final Map<String, String> options,
                                                                 final List<DescriptionPrincipal> principals) {
        return new ParsingOptions(options, from(options), fields(options), layout(options), unsets(options),
                inlineField(options), anchorSyntax(options), anchorField(options), lexical(options),
                MacroFields.from(options), optionList(options), sectionNumbering(options), principals);
    }

    /** Source-position section numbering, not authored model options. */
    public record SectionNumbering(boolean enabled, int levels) {
    }

    public static SectionNumbering sectionNumbering(final Map<String, String> options) {
        return options instanceof ParsingOptions retained && retained.extras != null ? retained.extras.sectionNumbering : null;
    }

    public static Map<String, String> retainSectionNumbering(final Map<String, String> options,
                                                            final SectionNumbering numbering) {
        return new ParsingOptions(options, from(options), fields(options), layout(options), unsets(options),
                inlineField(options), anchorSyntax(options), anchorField(options), lexical(options),
                MacroFields.from(options), optionList(options), numbering);
    }

    /** Complete consumed option list. Channels are lexical selections, not string associations. */
    public record OptionList(InlineSource source, Map<String, OptionChannel> channels,
                             NormalSubstitutionProgram program, List<NormalSubstitutionProgram.Event> events) {
        public OptionList {
            channels = Collections.unmodifiableMap(new LinkedHashMap<>(channels));
            events = events == null ? null : List.copyOf(events);
        }
    }

    public record OptionChannel(InlineSource source, List<Integer> ordinals, Element label,
                                List<NormalSubstitutionProgram.Event> events, boolean positional) {
        public OptionChannel(final InlineSource source, final List<Integer> ordinals, final Element label,
                             final List<NormalSubstitutionProgram.Event> events) {
            this(source, ordinals, label, events, false);
        }
        public OptionChannel {
            ordinals = List.copyOf(ordinals);
            events = events == null ? null : List.copyOf(events);
        }
    }

    public static OptionList optionList(final Map<String, String> options) {
        return options instanceof ParsingOptions retained && retained.extras != null ? retained.extras.optionList : null;
    }

    public static Map<String, String> retainOptionList(final Map<String, String> options, final OptionList list) {
        return new ParsingOptions(options, from(options), fields(options), layout(options), unsets(options),
                inlineField(options), anchorSyntax(options), anchorField(options), lexical(options), MacroFields.from(options), list);
    }

    /** The native match owns every consumed origin, including edges outside its visible reftext. */
    public record AnchorField(InlineSource source, int reftextStart, int reftextEnd,
                              NormalSubstitutionProgram program, List<NormalSubstitutionProgram.Event> events,
                              List<NormalSubstitutionProgram.Event> reftext, boolean nativeReftext) {
        public AnchorField(final InlineSource source, final int reftextStart, final int reftextEnd,
                           final NormalSubstitutionProgram program, final List<NormalSubstitutionProgram.Event> events,
                           final List<NormalSubstitutionProgram.Event> reftext) {
            this(source, reftextStart, reftextEnd, program, events, reftext, true);
        }

        public AnchorField {
            if (reftextStart < 0 || reftextEnd < reftextStart || reftextEnd > source.text().length()) {
                throw new IllegalArgumentException("Invalid native anchor reftext field");
            }
            events = events == null ? null : List.copyOf(events);
            reftext = reftext == null ? null : List.copyOf(reftext);
        }
    }

    /** A producer-selected inline field, lowered with the enclosing opaque-slot cursor. */
    public static final class InlineField {
        private final String key;
        private final Element label;
        private final NormalSubstitutionProgram program;
        private final List<NormalSubstitutionProgram.Event> events;

        private InlineField(final String key, final Element label, final NormalSubstitutionProgram program,
                            final List<NormalSubstitutionProgram.Event> events) {
            this.key = key;
            this.label = label;
            this.program = program;
            this.events = events == null ? null : List.copyOf(events);
        }

        public Element label() {
            return label;
        }

        public String key() {
            return key;
        }

        public NormalSubstitutionProgram program() {
            return program;
        }

        public List<NormalSubstitutionProgram.Event> events() {
            return events;
        }
    }

    /** Rare typed provenance; absent entirely on BODY/lexical-only snapshots. */
    private static final class Extras {
        private final Map<String, SelectedFieldProgram> fields;
        private final Layout layout;
        private final AttributeEnvironment unsets;
        private final InlineField inlineField;
        private final AnchorSyntax anchorSyntax;
        private final AnchorField anchorField;
        private final MacroFields macroFields;
        private final OptionList optionList;
        private final SectionNumbering sectionNumbering;
        private final List<DescriptionPrincipal> descriptionPrincipals;
        private final CellStyle cellStyle;

        private Extras(final Map<String, SelectedFieldProgram> fields, final Layout layout,
                       final AttributeEnvironment unsets, final InlineField inlineField,
                       final AnchorSyntax anchorSyntax, final AnchorField anchorField,
                       final MacroFields macroFields, final OptionList optionList,
                       final SectionNumbering sectionNumbering, final List<DescriptionPrincipal> descriptionPrincipals,
                       final CellStyle cellStyle) {
            this.cellStyle = cellStyle;
            this.fields = Map.copyOf(fields);
            this.layout = layout;
            this.unsets = unsets;
            this.inlineField = inlineField;
            this.anchorSyntax = anchorSyntax;
            this.anchorField = anchorField;
            this.macroFields = macroFields;
            this.optionList = optionList;
            this.sectionNumbering = sectionNumbering;
            this.descriptionPrincipals = List.copyOf(descriptionPrincipals);
        }
    }

    private ParsingOptions(final Map<String, String> entries, final NormalSubstitutionProgram body,
                           final Map<String, SelectedFieldProgram> fields, final Layout layout,
                           final AttributeEnvironment unsets) {
        this(entries, body, fields, layout, unsets, inlineField(entries));
    }

    private ParsingOptions(final Map<String, String> entries, final NormalSubstitutionProgram body,
                           final Map<String, SelectedFieldProgram> fields, final Layout layout,
                           final AttributeEnvironment unsets, final InlineField inlineField) {
        this(entries, body, fields, layout, unsets, inlineField, anchorSyntax(entries));
    }

    private ParsingOptions(final Map<String, String> entries, final NormalSubstitutionProgram body,
                           final Map<String, SelectedFieldProgram> fields, final Layout layout,
                           final AttributeEnvironment unsets, final InlineField inlineField, final AnchorSyntax anchorSyntax) {
        this(entries, body, fields, layout, unsets, inlineField, anchorSyntax, anchorField(entries));
    }

    private ParsingOptions(final Map<String, String> entries, final NormalSubstitutionProgram body,
                           final Map<String, SelectedFieldProgram> fields, final Layout layout,
                           final AttributeEnvironment unsets, final InlineField inlineField, final AnchorSyntax anchorSyntax,
                           final AnchorField anchorField) {
        this(entries, body, fields, layout, unsets, inlineField, anchorSyntax, anchorField, lexical(entries));
    }

    private ParsingOptions(final Map<String, String> entries, final NormalSubstitutionProgram body,
                           final Map<String, SelectedFieldProgram> fields, final Layout layout,
                           final AttributeEnvironment unsets, final InlineField inlineField, final AnchorSyntax anchorSyntax,
                           final AnchorField anchorField, final InlineLeafParser lexical) {
        this(entries, body, fields, layout, unsets, inlineField, anchorSyntax, anchorField, lexical, MacroFields.from(entries));
    }

    private ParsingOptions(final Map<String, String> entries, final NormalSubstitutionProgram body,
                           final Map<String, SelectedFieldProgram> fields, final Layout layout,
                           final AttributeEnvironment unsets, final InlineField inlineField, final AnchorSyntax anchorSyntax,
                           final AnchorField anchorField, final InlineLeafParser lexical, final MacroFields macroFields) {
        this(entries, body, fields, layout, unsets, inlineField, anchorSyntax, anchorField, lexical, macroFields, optionList(entries));
    }

    private ParsingOptions(final Map<String, String> entries, final NormalSubstitutionProgram body,
                           final Map<String, SelectedFieldProgram> fields, final Layout layout,
                           final AttributeEnvironment unsets, final InlineField inlineField, final AnchorSyntax anchorSyntax,
                           final AnchorField anchorField, final InlineLeafParser lexical, final MacroFields macroFields,
                           final OptionList optionList) {
        this(entries, body, fields, layout, unsets, inlineField, anchorSyntax, anchorField, lexical, macroFields,
                optionList, sectionNumbering(entries));
    }

    private ParsingOptions(final Map<String, String> entries, final NormalSubstitutionProgram body,
                           final Map<String, SelectedFieldProgram> fields, final Layout layout,
                           final AttributeEnvironment unsets, final InlineField inlineField, final AnchorSyntax anchorSyntax,
                           final AnchorField anchorField, final InlineLeafParser lexical, final MacroFields macroFields,
                           final OptionList optionList, final SectionNumbering sectionNumbering) {
        this(entries, body, fields, layout, unsets, inlineField, anchorSyntax, anchorField, lexical, macroFields,
                optionList, sectionNumbering, descriptionPrincipals(entries));
    }

    private ParsingOptions(final Map<String, String> entries, final NormalSubstitutionProgram body,
                           final Map<String, SelectedFieldProgram> fields, final Layout layout,
                           final AttributeEnvironment unsets, final InlineField inlineField, final AnchorSyntax anchorSyntax,
                           final AnchorField anchorField, final InlineLeafParser lexical, final MacroFields macroFields,
                           final OptionList optionList, final SectionNumbering sectionNumbering,
                           final List<DescriptionPrincipal> descriptionPrincipals) {
        this(entries, body, fields, layout, unsets, inlineField, anchorSyntax, anchorField, lexical, macroFields,
                optionList, sectionNumbering, descriptionPrincipals, false);
    }

    private ParsingOptions(final Map<String, String> entries, final NormalSubstitutionProgram body,
                           final Map<String, SelectedFieldProgram> fields, final Layout layout,
                           final AttributeEnvironment unsets, final InlineField inlineField, final AnchorSyntax anchorSyntax,
                           final AnchorField anchorField, final InlineLeafParser lexical, final MacroFields macroFields,
                           final OptionList optionList, final SectionNumbering sectionNumbering,
                           final List<DescriptionPrincipal> descriptionPrincipals, final boolean physicalLineBoundaries) {
        this(entries, body, fields, layout, unsets, inlineField, anchorSyntax, anchorField, lexical, macroFields,
                optionList, sectionNumbering, descriptionPrincipals, physicalLineBoundaries, cellStyle(entries));
    }

    private ParsingOptions(final Map<String, String> entries, final NormalSubstitutionProgram body,
                           final Map<String, SelectedFieldProgram> fields, final Layout layout,
                           final AttributeEnvironment unsets, final InlineField inlineField, final AnchorSyntax anchorSyntax,
                           final AnchorField anchorField, final InlineLeafParser lexical, final MacroFields macroFields,
                           final OptionList optionList, final SectionNumbering sectionNumbering,
                           final List<DescriptionPrincipal> descriptionPrincipals, final boolean physicalLineBoundaries,
                           final CellStyle cellStyle) {
        this.physicalLineBoundaries = physicalLineBoundaries;
        // A physical-line wrapper keeps an exact attribute snapshot, not projected unset metadata.
        this.entries = physicalLineBoundaries ? unsets.immutableValues() :
                entries instanceof ParsingOptions retained ? retained.entries :
                entries instanceof AttributeEnvironment environment ? environment.immutableValues() : Map.copyOf(entries);
        this.body = body;
        this.lexical = lexical;
        if (fields.isEmpty() && layout == null && unsets == null && inlineField == null &&
                anchorSyntax == null && anchorField == null && macroFields == null && optionList == null &&
                sectionNumbering == null && descriptionPrincipals.isEmpty() && cellStyle == null) {
            this.extras = null;
        } else {
            final var previous = entries instanceof ParsingOptions retained ? retained.extras : null;
            // BODY and lexical rebinding need not duplicate immutable rare provenance.
            this.extras = previous != null && previous.fields == fields && previous.layout == layout &&
                    previous.unsets == unsets && previous.inlineField == inlineField &&
                    previous.anchorSyntax == anchorSyntax && previous.anchorField == anchorField &&
                    previous.macroFields == macroFields && previous.optionList == optionList &&
                    previous.sectionNumbering == sectionNumbering && previous.descriptionPrincipals == descriptionPrincipals && previous.cellStyle == cellStyle ?
                    previous : new Extras(fields, layout, unsets, inlineField, anchorSyntax, anchorField,
                            macroFields, optionList, sectionNumbering, descriptionPrincipals, cellStyle);
        }
    }

    public MacroFields macroFields() {
        return extras == null ? null : extras.macroFields;
    }

    /** Invocation-local BODY layout: ordinary physical lines bound bare URLs.
     * Not an authored attribute, and deliberately not projected onto consumed FIELD options. */
    public static Map<String, String> withPhysicalLineBoundaries(final Map<String, String> attributes) {
        if (physicalLineBoundaries(attributes)) {
            return attributes;
        }
        return new ParsingOptions(attributes, from(attributes), fields(attributes), layout(attributes),
                AttributeEnvironment.copyOf(attributes), inlineField(attributes), anchorSyntax(attributes),
                anchorField(attributes), lexical(attributes), MacroFields.from(attributes), optionList(attributes),
                sectionNumbering(attributes), descriptionPrincipals(attributes), true);
    }

    public static boolean physicalLineBoundaries(final Map<String, String> attributes) {
        return attributes instanceof ParsingOptions retained && retained.physicalLineBoundaries;
    }

    /** Reuse the exact environment captured by {@link #withPhysicalLineBoundaries(Map)}. */
    public static Supplier<AttributeSnapshot> physicalLineAttributeSnapshot(final Map<String, String> attributes,
                                                                             final Map<String, String> defaults) {
        if (!(attributes instanceof ParsingOptions retained) || !retained.physicalLineBoundaries) {
            throw new IllegalArgumentException("Expected physical-line attributes");
        }
        return AttributeEnvironment.extensionSnapshot(retained.extras.unsets, defaults);
    }

    /** Retain registered fields without replacing native field, anchor, BODY or lexical provenance. */
    public static Map<String, String> retainMacroFields(final Map<String, String> options, final MacroFields fields) {
        return new ParsingOptions(options, from(options), fields(options), layout(options), unsets(options),
                inlineField(options), anchorSyntax(options), anchorField(options), lexical(options), fields);
    }

    public static InlineLeafParser lexical(final Map<String, String> options) {
        return options instanceof ParsingOptions retained ? retained.lexical : null;
    }

    public static InlineLeafParser lexical(final Map<String, String> options, final InlineLeafParser fallback) {
        final var binding = lexical(options);
        return binding == null ? fallback : binding;
    }

    public static Map<String, String> bindLexical(final Map<String, String> options, final InlineLeafParser lexical) {
        if (options instanceof ParsingOptions retained && retained.lexical == lexical && !retained.physicalLineBoundaries) {
            return options;
        }
        return new ParsingOptions(options, from(options), fields(options), layout(options), unsets(options),
                inlineField(options), anchorSyntax(options), anchorField(options), lexical);
    }

    public static AnchorSyntax anchorSyntax(final Map<String, String> options) {
        return options instanceof ParsingOptions retained && retained.extras != null ? retained.extras.anchorSyntax : null;
    }

    public static AnchorField anchorField(final Map<String, String> options) {
        return options instanceof ParsingOptions retained && retained.extras != null ? retained.extras.anchorField : null;
    }

    public static Map<String, String> retainAnchorField(final Map<String, String> options, final AnchorField field) {
        return new ParsingOptions(options, from(options), fields(options), layout(options), unsets(options),
                inlineField(options), anchorSyntax(options), field);
    }

    /** Source syntax, not an authored option or an inference from an empty Text. */
    public static Map<String, String> retainAnchorSyntax(final Map<String, String> options, final AnchorSyntax syntax) {
        return new ParsingOptions(options, from(options), fields(options), layout(options), unsets(options), inlineField(options), syntax);
    }

    public static InlineField inlineField(final Map<String, String> options) {
        return options instanceof ParsingOptions retained && retained.extras != null ? retained.extras.inlineField : null;
    }

    public static Map<String, String> retainInlineField(final Map<String, String> options, final String key, final Element label) {
        return new ParsingOptions(options, from(options), fields(options), layout(options), unsets(options),
                new InlineField(key, label, null, null));
    }

    public static Map<String, String> lowerInlineField(final Map<String, String> options,
                                                     final NormalSubstitutionProgram program,
                                                     final List<NormalSubstitutionProgram.Event> events) {
        return new ParsingOptions(options, from(options), fields(options), layout(options), unsets(options),
                new InlineField(inlineField(options).key(), null, program, events));
    }

    public static Map<String, String> retain(final Map<String, String> options, final NormalSubstitutionProgram body) {
        return new ParsingOptions(options, body, fields(options), layout(options), unsets(options));
    }

    public static Map<String, String> retainField(final Map<String, String> options, final String key,
                                                 final SelectedFieldProgram field) {
        final var fields = new HashMap<>(fields(options));
        fields.put(key, field);
        return new ParsingOptions(options, from(options), fields, layout(options), unsets(options));
    }

    /** Called only by the native parsed quote/verse owner, never inferred from visible options. */
    public static Map<String, String> retainLayout(final Map<String, String> options, final Layout layout) {
        // Option parsing and block construction can retain the same native layout twice.
        // Reuse only immutable snapshots, and still reset invocation-local BODY boundaries.
        if (options instanceof ParsingOptions retained && layout(retained) == layout && !retained.physicalLineBoundaries) {
            return options;
        }
        return new ParsingOptions(options, from(options), fields(options), layout, unsets(options));
    }

    public static NormalSubstitutionProgram from(final Map<String, String> options) {
        return options instanceof ParsingOptions retained ? retained.body : null;
    }

    public static SelectedFieldProgram fieldFrom(final Map<String, String> options, final String key) {
        return fields(options).get(key);
    }

    public static Layout layout(final Map<String, String> options) {
        return options instanceof ParsingOptions retained && retained.extras != null ? retained.extras.layout : null;
    }

    public static boolean isExplicitlyUnset(final Map<String, String> options, final String name) {
        final var snapshot = options instanceof ParsingOptions retained ? retained.extras == null ? null : retained.extras.unsets : options;
        return !options.containsKey(name) && snapshot != null && AttributeEnvironment.isExplicitlyUnset(snapshot, name);
    }

    private static Map<String, SelectedFieldProgram> fields(final Map<String, String> options) {
        return options instanceof ParsingOptions retained && retained.extras != null ? retained.extras.fields : Map.of();
    }

    private static AttributeEnvironment unsets(final Map<String, String> options) {
        if (options instanceof ParsingOptions retained) {
            return retained.extras == null ? null : retained.extras.unsets;
        }
        return options instanceof AttributeEnvironment ? AttributeEnvironment.copyOf(options) : null;
    }

    public static Map<String, String> project(final Map<String, String> entries, final Map<String, String> origin) {
        return project(entries, origin, entries.keySet());
    }

    /** Selected fields follow source precedence, including equal visible values, not value equality. */
    public static Map<String, String> project(final Map<String, String> entries, final Map<String, String> origin,
                                              final Set<String> selected) {
        // Plain projections retain caller ownership; tracked removals are metadata even on empty maps.
        if (metadataFree(entries) && metadataFree(origin)) {
            return entries;
        }
        final var existingFields = fields(entries);
        final var incomingFields = fields(origin);
        Map<String, SelectedFieldProgram> fields = existingFields;
        if (!existingFields.isEmpty() || !incomingFields.isEmpty()) {
            for (final var key : selected) {
                final var field = entries.containsKey(key) ? incomingFields.get(key) : null;
                if (fields.get(key) != field) {
                    if (fields == existingFields) {
                        fields = new HashMap<>(existingFields);
                    }
                    if (field == null) {
                        fields.remove(key);
                    } else {
                        fields.put(key, field);
                    }
                }
            }
        }
        final var cellStyle = cellStyle(origin) == null ? cellStyle(entries) : cellStyle(origin);
        final var body = from(origin) == null ? from(entries) : from(origin);
        final var layout = layout(origin) == null ? layout(entries) : layout(origin);
        final var unsets = mergeUnsets(entries, origin);
        var inlineField = inlineField(entries);
        if (inlineField != null && (!entries.containsKey(inlineField.key()) || selected.contains(inlineField.key()))) {
            inlineField = null;
        }
        final var selectedInlineField = inlineField(origin);
        if (selectedInlineField != null && selected.contains(selectedInlineField.key()) && entries.containsKey(selectedInlineField.key())) {
            inlineField = selectedInlineField;
        }
        final var anchorSyntax = anchorSyntax(origin) == null ? anchorSyntax(entries) : anchorSyntax(origin);
        final var anchorField = projectAnchorField(entries, origin, selected);
        final var numbering = sectionNumbering(origin) == null ? sectionNumbering(entries) : sectionNumbering(origin);
        final var principals = descriptionPrincipals(origin).isEmpty() ? descriptionPrincipals(entries) : descriptionPrincipals(origin);
        final var lexical = lexical(origin) == null ? lexical(entries) : lexical(origin);
        final var macroFields = MacroFields.from(origin) == null ? MacroFields.from(entries) : MacroFields.from(origin);
        final var optionList = projectOptionList(entries, origin, selected);
        // Only parser-owned snapshots can be reused. Projection resets invocation-local BODY boundaries.
        if (entries instanceof ParsingOptions retained && !retained.physicalLineBoundaries &&
                retained.body == body && fields(retained) == fields && layout(retained) == layout &&
                unsets(retained) == unsets && inlineField(retained) == inlineField && anchorSyntax(retained) == anchorSyntax &&
                anchorField(retained) == anchorField && retained.lexical == lexical && MacroFields.from(retained) == macroFields &&
                optionList(retained) == optionList && sectionNumbering(retained) == numbering && descriptionPrincipals(retained) == principals && cellStyle(retained) == cellStyle) {
            return entries;
        }
        return cellStyle == null && principals.isEmpty() && numbering == null && body == null && fields.isEmpty() && layout == null && unsets == null && inlineField == null && inlineField(entries) == null && anchorSyntax == null && anchorField == null && lexical(origin) == null && lexical(entries) == null && MacroFields.from(origin) == null && MacroFields.from(entries) == null && optionList(origin) == null && optionList(entries) == null ? entries :
                new ParsingOptions(entries, body, fields, layout, unsets, inlineField, anchorSyntax, anchorField,
                        lexical, macroFields, optionList, numbering, principals, false, cellStyle);
    }

    private static OptionList projectOptionList(final Map<String, String> entries, final Map<String, String> origin,
                                                 final Set<String> selected) {
        final var incoming = optionList(origin);
        final var existing = optionList(entries);
        final var list = incoming == null ? existing : incoming;
        if (list == null) {
            return null;
        }
        Map<String, OptionChannel> channels = null;
        for (final var key : list.channels().keySet()) {
            if (!key.isEmpty() && (!entries.containsKey(key) ||
                    selected.contains(key) && (incoming == null || !incoming.channels().containsKey(key)))) {
                if (channels == null) {
                    channels = new LinkedHashMap<>(list.channels());
                }
                channels.remove(key);
            }
        }
        return channels == null ? list : new OptionList(list.source(), channels, list.program(), list.events());
    }

    private static AnchorField projectAnchorField(final Map<String, String> entries, final Map<String, String> origin,
                                                  final Set<String> selected) {
        final var existing = anchorField(entries);
        final var incoming = anchorField(origin);
        final var field = incoming == null ? existing : incoming;
        if (field == null) {
            return null;
        }
        final boolean nativeReftext = entries.containsKey("reftext") && (selected.contains("reftext") ?
                incoming != null && incoming.nativeReftext() : existing != null && existing.nativeReftext());
        return nativeReftext == field.nativeReftext() ? field : new AnchorField(field.source(), field.reftextStart(),
                field.reftextEnd(), field.program(), field.events(), field.reftext(), nativeReftext);
    }

    public static Map<String, String> merge(final Map<String, String> first, final Map<String, String> next) {
        if (first == null) {
            return next == null ? Map.of() : next;
        }
        if (next == null) {
            return first;
        }
        final Map<String, String> entries;
        // A surviving BODY or lexical owner makes the result an immutable snapshot. Its
        // already-frozen visible entries need no mutable merge buffer when the other side
        // is empty. Continue projecting both sides: empty maps can still carry provenance.
        if (next.isEmpty() && first instanceof ParsingOptions retained &&
                (retained.body != null || retained.lexical != null)) {
            entries = retained.entries;
        } else if (first.isEmpty() && next instanceof ParsingOptions retained &&
                (retained.body != null || retained.lexical != null)) {
            entries = retained.entries;
        } else {
            entries = new HashMap<>(next);
            entries.putAll(first);
        }
        // The first projection would be a no-op on this fresh plain map. Keep the copy:
        // non-null merges must not alias either caller's mutable entries, even when empty.
        if (metadataFree(next)) {
            return project(entries, first, first.keySet());
        }
        // BODY, lexical, layout and snapshot provenance do not select visible keys.
        // Only these four channels inspect the selection during the first projection.
        if (fields(next).isEmpty() && inlineField(next) == null && anchorField(next) == null && optionList(next) == null) {
            return project(project(entries, next, Set.of()), first, first.keySet());
        }
        final var selected = new HashSet<>(next.keySet());
        selected.removeAll(first.keySet());
        return project(project(entries, next, selected), first, first.keySet());
    }

    private static boolean metadataFree(final Map<String, String> options) {
        if (options instanceof ParsingOptions retained) {
            return retained.body == null && retained.lexical == null && retained.extras == null &&
                    !retained.physicalLineBoundaries;
        }
        return !(options instanceof AttributeEnvironment);
    }

    private static AttributeEnvironment mergeUnsets(final Map<String, String> entries, final Map<String, String> origin) {
        final var first = unsets(entries);
        final var next = unsets(origin);
        // These are private snapshots, never exposed or mutated after publication.
        if (first == null) {
            return next;
        }
        if (next == null || first == next) {
            return first;
        }
        final var snapshot = AttributeEnvironment.copyOf(first);
        AttributeEnvironment.commit(snapshot, next);
        return snapshot;
    }

    @Override
    public Set<Entry<String, String>> entrySet() {
        return entries.entrySet();
    }

    @Override
    public int size() {
        return entries.size();
    }

    @Override
    public boolean isEmpty() {
        return entries.isEmpty();
    }

    @Override
    public String get(final Object key) {
        return entries.get(key);
    }

    @Override
    public boolean containsKey(final Object key) {
        return entries.containsKey(key);
    }
}

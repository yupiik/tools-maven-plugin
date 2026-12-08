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

import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.asciidoc.parser.substitution.SelectedFieldProgram;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import static java.util.Optional.empty;
import static java.util.Optional.of;

/** Attribute-list grammar. Builders and positional slots belong to a single invocation. */
public final class OptionsParser {
    private static final List<String> MAILTO_TEXT_KEYS = List.of("", "subject", "body");
    private final TextScanner scanner;

    public OptionsParser(final TextScanner scanner) {
        this.scanner = scanner;
    }

    private static final List<String> STYLE_KEYS = List.of("");
    private static final List<String> LANGUAGE_KEYS = List.of("language");
    private static final List<String> ATTRIBUTION_KEYS = List.of("attribution", "citetitle"); // asciidoctor's posattrs of quote and verse
    private static final String SHORTHAND_MARKERS = "#.%"; // asciidoctor's id, role and option shorthands of a block style

    public Map<String, String> parseBlockAttributes(final String stripped) {
        if (stripped.startsWith("[[") && stripped.endsWith("]]")) { // as asciidoctor, [[id]] and [[id, reftext]] are block anchors
            final var anchor = stripped.substring("[[".length(), stripped.length() - "]]".length());
            final int comma = anchor.indexOf(',');
            final var id = comma < 0 ? anchor : anchor.substring(0, comma);
            if (scanner.isAnchorId(id)) {
                final var reftext = comma < 0 ? "" : anchor.substring(comma + 1).strip();
                return reftext.isEmpty() ? Map.of("id", id) : Map.of("id", id, "reftext", reftext);
            }
        }
        // An omitted block style still leaves the second positional slot available for a
        // listing's source language. Named opts= is not a positional language declaration.
        if (stripped.startsWith("[,")) {
            return doParseOptions(stripped.substring(2, stripped.length() - 1), LANGUAGE_KEYS, true);
        }
        return parseStyleShorthands(stripped.substring(1, stripped.length() - 1));
    }

    // as asciidoctor, the style of a block attribute line carries the #id, .role and %option shorthands, as in
    // [NOTE#note.important%collapsible], when it holds no blank (parse_style_attribute). They are read here, before
    // mapIf reads the style; a value which is a shorthand alone, [#id], [.role] or [%option], is read by doParseOptions
    private Map<String, String> parseStyleShorthands(final String options) {
        final int end = firstIndexOf(options, ",=\"");
        if (end >= 0 && options.charAt(end) != ',') { // a '=' or a '"' means the first attribute is not a style
            return parseOptions(options);
        }
        final var first = (end < 0 ? options : options.substring(0, end)).strip();
        final int marker = firstIndexOf(first, SHORTHAND_MARKERS);
        if (marker <= 0 || scanner.holdsBlank(first)) { // no style before the shorthand: doParseOptions reads it, in order with the other values
            return parseOptions(options);
        }
        final var shorthands = new HashMap<String, String>();
        final var style = readShorthands(shorthands, first, marker);
        final var rebuilt = end < 0 ? style : style + options.substring(end); // the rest starts with its ',', so the values keep their index
        final var parsed = parseOptions(rebuilt);
        final var result = new HashMap<>(parsed);
        shorthands.forEach((key, value) -> { // as asciidoctor, the roles of the style come after a named role
            if ("role".equals(key)) {
                addRole(result, value);
            } else {
                result.put(key, value);
            }
        });
        return NormalSubstitutionProgram.project(result, parsed);
    }

    // reads asciidoctor's shorthands of a style, style#id.role%option, into the map and returns the style, empty when
    // the value starts with a shorthand. A value starting with '#' is one id up to a '%', its dots kept: minisite-core
    // writes [#io.yupiik.test.MyObject], where asciidoctor would read the id io and the roles yupiik, test and MyObject
    private String readShorthands(final Map<String, String> map, final String value, final int firstMarker) {
        boolean bareId = firstMarker == 0 && value.charAt(0) == '#'; // the id keeps its dots up to a '%'
        int i = firstMarker;
        while (i < value.length()) {
            final char marker = value.charAt(i);
            int next = i + 1;
            while (next < value.length() && !(bareId ? value.charAt(next) == '%' : isShorthandMarker(value.charAt(next)))) {
                next++;
            }
            bareId = false;
            final var name = value.substring(i + 1, next);
            if (!name.isEmpty()) {
                switch (marker) {
                    case '#' -> map.put("id", name);
                    case '.' -> addRole(map, name);
                    default -> map.put(name + "-option", "");
                }
            }
            i = next;
        }
        return value.substring(0, firstMarker);
    }

    private boolean isShorthandMarker(final char c) {
        return SHORTHAND_MARKERS.contains(String.valueOf(c));
    }

    private int firstIndexOf(final String value, final String characters) {
        for (int i = 0; i < value.length(); i++) {
            for (int j = 0; j < characters.length(); j++) {
                if (characters.charAt(j) == value.charAt(i)) {
                    return i;
                }
            }
        }
        return -1;
    }

    public Map<String, String> inlineRoleOptions(final String options) {
        final var parsed = parseStyleShorthands(options);
        if (parsed.containsKey("") && !parsed.containsKey("role")) {
            final var result = new HashMap<>(parsed);
            addRole(result, result.remove(""));
            return result;
        }
        return parsed;
    }

    public Map<String, String> parseOptions(final String options) {
        // quote/verse blocks: second positional arg is citetitle (not opts)
        if (options.startsWith("quote,")) {
            return parseQuoteLikeOptions(options, "quote,", "quoteblock");
        }
        if (options.startsWith("verse,")) {
            return ParsingOptions.retainLayout(
                    parseQuoteLikeOptions(options, "verse,", "verseblock"), ParsingOptions.Layout.VERSE);
        }
        return mapIf("source", null, LANGUAGE_KEYS, options)
                .map(source -> source.containsKey("language") ? source : merge(Map.of("", "source"), source))
                .or(() -> mapIf("example", null, STYLE_KEYS, options).map(example -> merge(Map.of("", "example"), example)))
                .or(() -> mapIf("verse", "verseblock", STYLE_KEYS, options)
                        .map(verse -> ParsingOptions.retainLayout(verse, ParsingOptions.Layout.VERSE)))
                .or(() -> mapIf("quote", "quoteblock", ATTRIBUTION_KEYS, options))
                .orElseGet(() -> doParseOptions(options, STYLE_KEYS, true));
    }

    private Map<String, String> parseQuoteLikeOptions(final String options, final String prefix, final String type) {
        final var parsed = doParseOptions(options.substring(prefix.length()), ATTRIBUTION_KEYS, true);
        final var result = new HashMap<>(parsed);
        result.putIfAbsent("role", type);
        return NormalSubstitutionProgram.project(result, parsed);
    }

    private Optional<Map<String, String>> mapIf(final String matcher, final String role,
                                                final List<String> positionalKeys, final String options) {
        if (options.equals(matcher)) {
            return of(role == null ? Map.of() : Map.of("role", role));
        }
        if (options.startsWith(matcher + ",")) {
            return of(merge(
                    role == null ? Map.of() : Map.of("role", role),
                    doParseOptions(options.substring(matcher.length() + ",".length()), positionalKeys, true)));
        }

        return empty();
    }

    // one attribute ends: a positional value takes its slot, empty for a quoted "" (the empty subject of
    // mailto:a@b.c[Text,"",Body]; on a block line it holds its slot and sets nothing) and none for an unquoted empty
    // value; a name gets its value, empty for name= or name="" (asciidoctor's AttributeList, and alt="" marks a
    // decorative image) and none for an unquoted None, which asciidoctor drops while it keeps a quoted "None".
    // Returns the slot of the first named attribute, firstNamed when one was seen before or this attribute is positional
    private int flushAttribute(final Map<String, String> map, final List<String> positional,
                               final Field key, final Field value, final boolean inKey, final boolean quoted,
                               final int firstNamed, final List<ParsingOptions.OptionChannel> positionalOrigins,
                               final Map<String, SelectedFieldProgram> fields, final Map<String, ParsingOptions.OptionChannel> channels) {
        if (positionalOrigins != null) {
            positionalOrigins.add(inKey ? key.channel(true) : null);
        }
        if (inKey) {
            positional.add(key.isEmpty() && !quoted ? null : key.toString());
        } else {
            final var named = dropLegacyPassthroughMarkers(value.toString());
            if (quoted || !"None".equals(named)) {
                map.put(key.toString(), named);
                if (channels != null) {
                    channels.put(key.toString(), value.channel(false));
                }
                if (fields != null && "title".contentEquals(key)) {
                    fields.put("title", new SelectedFieldProgram(named, 1));
                }
            }
            positional.add(null);
        }
        key.setLength(0);
        value.setLength(0);
        return !inKey && firstNamed < 0 ? positional.size() - 1 : firstNamed;
    }

    private String dropLegacyPassthroughMarkers(final String v) {
        return hasLegacyPassthroughMarkers(v) ?
                v.substring(2, v.length() - 2) :
                v;
    }

    private boolean hasLegacyPassthroughMarkers(final String value) {
        return value.length() > 3 && value.startsWith("$$") && value.endsWith("$$");
    }

    public Map<String, String> doParseOptions(final String options, final List<String> positionalKeys, final boolean block) {
        return doParseOptions(options, positionalKeys, block, null).options();
    }

    private MacroOptions doParseOptions(final String options, final List<String> positionalKeys, final boolean block,
                                        final InlineSource origins) {
        final var map = new HashMap<String, String>();
        final var channels = origins == null ? null : new LinkedHashMap<String, ParsingOptions.OptionChannel>();
        final var fields = block ? new HashMap<String, SelectedFieldProgram>() : null;
        final var key = new Field(options, origins);
        final var value = new Field(options, origins);
        final var positionalOrigins = origins == null ? null : new ArrayList<ParsingOptions.OptionChannel>();
        InlineSource label = null;
        final var positional = new ArrayList<String>(); // one slot per attribute, null for a named or an empty one
        char quote = 0; // the '"' or '\'' which opened the current name or value
        int quoteStart = -1;
        int firstNamed = -1; // the slot of the first named attribute: a bare value after it sets nothing, as asciidoctor ignores it
        boolean afterClosingQuote = false;
        boolean inKey = true;
        for (int i = 0; i < options.length(); i++) {
            final char c = options.charAt(i);
            final var current = inKey ? key : value;
            if (afterClosingQuote && c != ',' && !scanner.isBlank(c)) { // as asciidoctor's parse_attribute, other text after a closing quote is the next attribute
                afterClosingQuote = false;
            }
            if (quote != 0) {
                if (c == quote) {
                    quote = 0;
                    afterClosingQuote = true;
                    firstNamed = flushAttribute(map, positional, key, value, inKey, true, firstNamed, positionalOrigins, fields, channels);
                    inKey = true;
                } else if (c == '\\' && i + 1 < options.length() && options.charAt(i + 1) == quote) { // as asciidoctor, \" is a quote inside the value
                    current.append(i + 1, i + 2);
                    i++;
                } else {
                    current.append(i, i + 1);
                }
                if (quote != 0 && i >= options.length() - 1) { // never closed: as asciidoctor, the quote stays text and the list goes on
                    quote = 0;
                    current.setLength(0);
                    current.append(quoteStart, quoteStart + 1);
                    i = quoteStart;
                }
            } else if (afterClosingQuote) { // as asciidoctor's skip_delimiter, the blanks and the ',' after a closing quote end the attribute
                afterClosingQuote = c != ',';
            } else if ((c == '"' || (c == '\'' && (!inKey || block))) && current.isEmpty() && i + 1 < options.length()) {
                // Block positional attributions accept either quote; unknown inline macro labels retain apostrophes.
                // A quote must delimit a whole field, and an unclosed quote remains literal text.
                quote = c;
                quoteStart = i;
            } else if (c == '=' && inKey && scanner.isAttributeName(key) &&
                    (origins == null || key.channel(true).ordinals().isEmpty())) { // as asciidoctor, only a name is followed by '='
                inKey = false;
            } else if (c == ',') {
                firstNamed = flushAttribute(map, positional, key, value, inKey, false, firstNamed, positionalOrigins, fields, channels);
                inKey = true;
            } else if (!block && (c == '[' || c == '+')) { // a nested macro or a passthrough is read whole, with the ',' and '=' it holds
                final int nestedEnd = scanner.macroOrPassthroughEnd(options, i);
                if (nestedEnd > 0) {
                    current.append(i, nestedEnd + 1);
                    i = nestedEnd;
                } else {
                    current.append(i, i + 1);
                }
            } else if (scanner.isBlank(c)) { // as asciidoctor, blanks around a name or a value are not part of it
                final int next = scanner.skipBlanks(options, i + 1);
                if (!current.isEmpty() && next < options.length() && options.charAt(next) != ','
                        && (options.charAt(next) != '=' || !(inKey && scanner.isAttributeName(current)))) { // "see a = b" keeps its blanks: a '=' after a non-name is text
                    current.append(i, next);
                }
                i = next - 1;
            } else {
                current.append(i, i + 1);
            }
        }
        if (!key.isEmpty() || !inKey) {
            firstNamed = flushAttribute(map, positional, key, value, inKey, false, firstNamed, positionalOrigins, fields, channels);
        }
        int lastValued = -1; // a quoted "" holds its slot for the values after it, mailto:a@b.c[Text,"",Body], and sets nothing as the last one or on a block line, [""] being no style
        for (int i = positional.size() - 1; i >= 0 && lastValued < 0; i--) {
            final var slot = positional.get(i);
            if (slot != null && !slot.isEmpty()) {
                lastValued = i;
            }
        }
        boolean positionalBeforeNamed = false; // [source,java,title=x,linenums]: the bare values after the keys stay options, as before
        for (int i = 0; i < firstNamed && !positionalBeforeNamed; i++) {
            final var slot = positional.get(i);
            positionalBeforeNamed = slot != null && !slot.isEmpty();
        }
        for (int i = 0; i < positional.size(); i++) {
            var pos = positional.get(i);
            if (pos == null || (pos.isEmpty() && (block || i > lastValued))) {
                continue;
            }
            final var unwrapped = dropLegacyPassthroughMarkers(pos);
            if (unwrapped.isEmpty() && !pos.isEmpty()) { // $$$$, an empty legacy passthrough, sets nothing
                continue;
            }
            pos = unwrapped;
            if (block && !pos.isEmpty() && isShorthandMarker(pos.charAt(0)) && !scanner.holdsBlank(pos)) { // a shorthand holds no blank, as asciidoctor's parse_style_attribute
                readShorthands(map, pos, 0);
                continue;
            }
            if (i < positionalKeys.size()) {
                if (positionalOrigins != null && !map.containsKey(positionalKeys.get(i))) {
                    final var channel = positionalOrigins.get(i);
                    channels.put(positionalKeys.get(i), channel);
                    if ("".equals(positionalKeys.get(i))) {
                        label = channel.source();
                    }
                }
                map.putIfAbsent(positionalKeys.get(i), pos);
            } else if (block && !pos.isEmpty() && (firstNamed < 0 || i < firstNamed || positionalBeforeNamed)) { // the values after the keys are options, [source,java,linenums]; bare values after a named attribute set nothing, so [cols="1,1", noheader] keeps its header (asciidoctor ignores them)
                final var existing = map.get("opts");
                map.put("opts", existing == null ? pos : existing + "," + pos);
            }
        }
        final var optionsAttr = map.remove("options");
        if (optionsAttr != null) {
            int start = 0;
            while (start <= optionsAttr.length()) {
                final int comma = optionsAttr.indexOf(',', start);
                final int end = comma < 0 ? optionsAttr.length() : comma;
                final var opt = optionsAttr.substring(start, end).strip();
                start = end + 1;
                if (!opt.isEmpty()) {
                    map.put(opt + "-option", "");
                }
            }
        }
        final var retained = fields != null && fields.containsKey("title") ?
                NormalSubstitutionProgram.retainField(map, "title", fields.get("title")) : map;
        return new MacroOptions(channels == null ? retained : ParsingOptions.retainOptionList(retained,
                new ParsingOptions.OptionList(origins, channels, null, null)), label);
    }

    /** Values and their lexical label origin are produced together by the attribute-list grammar. */
    public record MacroOptions(Map<String, String> options, InlineSource label) { }

    private static final class Field implements CharSequence {
        private final String input;
        private final InlineSource origins;
        private final StringBuilder value = new StringBuilder();
        private final List<Integer> offsets;

        private Field(final String input, final InlineSource origins) {
            this.input = input;
            this.origins = origins;
            this.offsets = origins == null ? null : new ArrayList<>();
        }

        private void append(final int from, final int to) {
            value.append(input, from, to);
            if (offsets != null) {
                for (int i = from; i < to; i++) {
                    offsets.add(i);
                }
            }
        }

        private void setLength(final int length) {
            value.setLength(length);
            if (offsets != null) {
                offsets.subList(length, offsets.size()).clear();
            }
        }

        private ParsingOptions.OptionChannel channel(final boolean positional) {
            final boolean legacy = value.length() > 3 && value.toString().startsWith("$$") && value.toString().endsWith("$$");
            final var selection = origins.selection(legacy ? offsets.subList(2, offsets.size() - 2) : offsets);
            return new ParsingOptions.OptionChannel(selection.source(), selection.ordinals(), null, null, positional);
        }

        @Override
        public int length() {
            return value.length();
        }

        @Override
        public char charAt(final int index) {
            return value.charAt(index);
        }

        @Override
        public CharSequence subSequence(final int start, final int end) {
            return value.subSequence(start, end);
        }

        @Override
        public String toString() {
            return value.toString();
        }
    }

    // as asciidoctor, the roles of a '.name' shorthand are added to the role attribute, they do not replace it
    private void addRole(final Map<String, String> map, final String roles) {
        map.merge("role", roles, (existing, added) -> existing.isBlank() ? added : existing + ' ' + added);
    }

    private Map<String, String> merge(final Map<String, String> options, final Map<String, String> next) {
        if (options == null || options.isEmpty()) {
            return next == null ? Map.of() : next;
        }
        if (next == null || next.isEmpty()) {
            return options;
        }
        return NormalSubstitutionProgram.merge(options, next);
    }

    public Map<String, String> parseMacroOptions(final String prefix, final String text, final boolean linkText) {
        if (text.isEmpty()) {
            return Map.of();
        }
        if (!linkText) {
            return parseOptions(text);
        }
        if (prefix.startsWith("mailto:")) {
            return scanner.containsOutsideMacrosAndPassthroughs(text, ",") ?
                    doParseOptions(text, MAILTO_TEXT_KEYS, false) :
                    Map.of("", dropLegacyPassthroughMarkers(text));
        }
        return scanner.containsOutsideMacrosAndPassthroughs(text, "=") ?
                doParseOptions(text, STYLE_KEYS, false) :
                Map.of("", dropLegacyPassthroughMarkers(text));
    }

    public MacroOptions parseMacroFields(final String prefix, final InlineSource source, final boolean linkText) {
        final var text = source.text();
        if (!linkText) {
            return new MacroOptions(parseMacroOptions(prefix, text, false), null);
        }
        if (text.isEmpty()) {
            return new MacroOptions(ParsingOptions.retainOptionList(Map.of(),
                    new ParsingOptions.OptionList(source, Map.of(), null, null)), null);
        }
        final boolean mailto = prefix.startsWith("mailto:");
        if (scanner.containsOutsideMacrosAndPassthroughs(text, mailto ? "," : "=")) {
            return doParseOptions(text, mailto ? MAILTO_TEXT_KEYS : STYLE_KEYS, false, source);
        }
        final var label = dropLegacyPassthroughMarkers(text);
        final var offsets = new ArrayList<Integer>();
        final int trim = hasLegacyPassthroughMarkers(text) ? 2 : 0;
        for (int i = trim; i < text.length() - trim; i++) {
            offsets.add(i);
        }
        final var selected = source.selection(offsets);
        return new MacroOptions(ParsingOptions.retainOptionList(Map.of("", label),
                new ParsingOptions.OptionList(source, Map.of("", new ParsingOptions.OptionChannel(
                        selected.source(), selected.ordinals(), null, null, true)), null, null)), selected.source());
    }

}

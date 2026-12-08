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

import io.yupiik.asciidoc.parser.extension.MacroFields;

import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.parser.inline.InlineParser;
import io.yupiik.asciidoc.model.Anchor;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.inline.PassAttributeContext;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.regex.api.GeneratedPattern;
import io.yupiik.regex.api.Regex;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import io.yupiik.asciidoc.parser.inline.InlineLeafParser;

/**
 * Retained lexical invocation, independent of the public, ordinary AST. No renderer state is
 * retained here. Each execution creates its own event tape and prepares consumed fields at their
 * actual macro stage, before restoring outside pass slots. Format edges are events, not generated HTML or balanced trees:
 * dropping a line may legitimately retain only a closing edge.
 */
public final class NormalSubstitutionProgram {
    private static final List<Family> NORMAL_FAMILIES = SubstitutionParser.orderedBlockFamilies(null);
    private static final List<Family> NORMAL_FAMILIES_WITHOUT_MACROS = SubstitutionParser.orderedBlockFamilies("-macros");
    public sealed interface Event permits Source, Slot, Edge, LinkEdge, Leaf, Cancel, CharacterReference, LineAnchor { }
    /** End of an owning source line, carried through cancellation and inserted newlines. */
    public record LineAnchor(int line) implements Event { }
    public record Source(String value) implements Event { }
    /** Authored reference spelling, carried separately from specialcharacters-generated entities. */
    public record CharacterReference(String value, String codeValue) implements Event { }
    private static final Regex CHARACTER_REFERENCE = NormalSubstitutionProgram_PatternsImpl.INSTANCE.characterReference();

    // Package accessibility is required by the generated top-level implementation.
    interface Patterns {
        @GeneratedPattern("&(?:[A-Za-z][A-Za-z0-9]*|#[0-9]+|#x[0-9A-Fa-f]+);")
        Regex characterReference();
    }
    public record Slot(String source, Macro macro, int ordinal) implements Event {
        public Slot(final String source, final Macro macro) {
            this(source, macro, -1);
        }
    }
    public record Edge(List<Text.Style> styles, Map<String, String> options, boolean code, boolean start) implements Event {
        public Edge {
            styles = List.copyOf(styles);
            options = Map.copyOf(options);
        }
    }
    public record Leaf(Element element) implements Event { }
    public record LinkEdge(Link link, boolean start) implements Event { }
    private record Cancel() implements Event { }

    @FunctionalInterface
    public interface Replacements {
        String apply(String source, boolean start, boolean end);
    }

    /** One real writer invocation; stage effects belong to its renderer session, not this program. */
    public abstract static class Session {
        protected boolean lineAnchors() {
            return false;
        }

        /** Raw backends still execute encoding for replacement eligibility, without emitting it. */
        protected boolean rawCodeCharacters() {
            return false;
        }

        /** The owning writer can retain ordinary physical-line BODY layout without changing FIELD grammar. */
        protected boolean physicalLineBoundaries() {
            return false;
        }

        /** A code writer can retain authored references instead of confusing them with generated escaping. */
        protected boolean preserveCodeReferences() {
            return false;
        }

        protected abstract String attribute(String name);

        protected abstract String replace(String value, boolean start, boolean end);

        protected abstract void macros(List<Event> events);
    }

    private final String source;
    private final Map<String, String> attributes;
    private final Map<String, String> defaults;
    private volatile AttributeEnvironment lexicalAttributes;
    private final List<Family> families;
    private final TextScanner scanner;
    private final InlineLeafParser grammar;
    private final boolean hardbreaks;
    private final boolean sourceRequiresStageExecution;
    private final boolean normalFamilies;
    private final boolean mayRestoreMacros;
    private final boolean mayConsumeAnchorEdge;
    private final Map<String, String> blockOptions;
    private final boolean verbatim;
    private int preliminaryAttributePhases;
    private boolean originalOptions;

    public boolean originalOptions() {
        return originalOptions;
    }

    public static NormalSubstitutionProgram selectedField(final String source, final int preliminaryAttributePhases,
                                                          final Map<String, String> attributes, final Map<String, String> defaults,
                                                          final TextScanner scanner, final InlineLeafParser grammar) {
        final var program = new NormalSubstitutionProgram(source, attributes, defaults, NORMAL_FAMILIES,
                scanner, grammar, false, Map.of());
        program.preliminaryAttributePhases = preliminaryAttributePhases;
        return program;
    }

    public NormalSubstitutionProgram(final String source, final Map<String, String> attributes,
                                     final Map<String, String> defaults, final List<Family> families,
                                     final TextScanner scanner, final InlineLeafParser grammar, final boolean hardbreaks,
                                     final Map<String, String> blockOptions) {
        this(source, attributes, defaults, families, scanner, grammar, hardbreaks, blockOptions, false);
    }

    private NormalSubstitutionProgram(final String source, final Map<String, String> attributes,
                                      final Map<String, String> defaults, final List<Family> families,
                                      final TextScanner scanner, final InlineLeafParser grammar, final boolean hardbreaks,
                                      final Map<String, String> blockOptions, final boolean verbatim) {
        this.source = source;
        this.attributes = AttributeEnvironment.copyOf(attributes);
        this.defaults = Map.copyOf(defaults);
        this.families = List.copyOf(families);
        this.scanner = scanner;
        this.grammar = grammar;
        this.hardbreaks = hardbreaks;
        // Only immutable source facts: scanner-dependent classification stays invocation-local.
        this.sourceRequiresStageExecution = source != null && (source.contains(" +\n") || source.contains("  \n") ||
                source.contains("{counter:") || source.contains("{counter2:") ||
                this.families.contains(Family.MACROS) && grammar != null && !grammar.broad() &&
                        containsDoubleDollarPair(source));
        this.normalFamilies = this.families.equals(NORMAL_FAMILIES) || this.families.equals(NORMAL_FAMILIES_WITHOUT_MACROS);
        // Necessary lexical predicates only; never retain scanner/grammar probe results.
        this.mayRestoreMacros = this.families.contains(Family.MACROS) && source != null &&
                (source.contains("+") || source.contains("pass:"));
        this.mayConsumeAnchorEdge = source != null && source.contains("[[[") &&
                this.families.contains(Family.QUOTES) && this.families.contains(Family.MACROS);
        this.blockOptions = project(Map.copyOf(blockOptions), blockOptions);
        this.verbatim = verbatim;
    }

    private static boolean containsDoubleDollarPair(final String source) {
        final int first = source.indexOf("$$");
        return first >= 0 && source.indexOf("$$", first + 2) >= 0;
    }

    /** Attach a lossless leaf invocation before any early text substitutions. */
    public static Map<String, String> retainVerbatim(final String source, final Map<String, String> options,
                                                    final Map<String, String> attributes, final Map<String, String> defaults,
                                                    final TextScanner scanner, final InlineLeafParser grammar) {
        // The generic renderer restores character references; native verbatim does not.
        // Retain the default invocation only where an ampersand makes that distinction observable.
        if (!options.containsKey("subs") && !source.contains("&")) {
            return options;
        }
        final var families = options.containsKey("subs") ? SubstitutionParser.orderedVerbatimFamilies(options.get("subs")) :
                List.of(Family.SPECIAL_CHARACTERS);
        return families == null ? options : retain(options, new NormalSubstitutionProgram(source, attributes, defaults,
                families, scanner, grammar, false, options, true));
    }

    public boolean verbatim() {
        return verbatim;
    }

    public boolean defaultInlineSubstitutions() {
        return !verbatim && !blockOptions.containsKey("subs") && normalFamilies;
    }

    public boolean preservesAttributeReplacementText() {
        return verbatim || SubstitutionParser.supportedInlineBlock(blockOptions.get("subs"));
    }

    public String source() {
        return source;
    }

    public List<Family> families() {
        return families;
    }

    /** Existing AST traversal remains authoritative when no coordinated invocation is needed. */
    public boolean requiresExecution(final boolean dropLine) {
        return grammar.hasExtensions() || requiresStageExecution(dropLine);
    }

    /** Stage effects requiring coordinated execution independently of registered recognizers.
     * A declining recognizer changes execution, not the owning BODY's presentation contract. */
    public boolean requiresStageExecution(final boolean dropLine) {
        return verbatim || "+attributes".equals(blockOptions.get("subs")) || "attributes+".equals(blockOptions.get("subs")) ||
                hardbreaks || sourceRequiresStageExecution() || dropLine ||
                restoresMacros() || consumesAnchorEdge() || crossesLinkQuoteEdge() ||
                !normalFamilies;
    }

    private boolean sourceRequiresStageExecution() {
        // Preserve the public constructor's deferred null failure and the caller's short-circuit order.
        if (source == null) {
            throw new NullPointerException("source");
        }
        return sourceRequiresStageExecution;
    }

    private boolean restoresMacros() {
        // A real original pass with MACROS can mutate the owning session even without
        // counters. Complete ordinary macros at their stage before restoring that slot;
        // AST order is output order, not the order of those two substitution invocations.
        return mayRestoreMacros && extract().stream()
                .filter(Slot.class::isInstance)
                .map(Slot.class::cast)
                .anyMatch(slot -> InlineSubstitutionPlan.resolve(slot.macro().options().get("pass-subs"), message -> { })
                        .families().contains(Family.MACROS));
    }

    private record ReferenceEdge(int offset, Edge edge) { }

    /** SPECIAL_CHARACTERS has encoded the delimiters. Dispatch only this native macro spelling;
     * never decode source entities or send already substituted prose through normal parsing. */
    public void completeEncodedReferences(final List<Event> events, final Function<Edge, String> edgeText,
                                          final Function<Anchor, Element> reference, final InlineLeafParser nativeGrammar) {
        final var output = new ArrayList<Event>();
        String text = "";
        StringBuilder joined = null;
        final var edges = new ArrayList<ReferenceEdge>();
        for (final var event : events) {
            if (event instanceof Source source) {
                if (joined != null) {
                    joined.append(source.value());
                } else if (text.isEmpty()) {
                    text = String.valueOf(source.value());
                } else if (source.value() == null || !source.value().isEmpty()) {
                    joined = new StringBuilder(text).append(source.value());
                }
            } else if (event instanceof Edge edge) {
                edges.add(new ReferenceEdge(joined == null ? text.length() : joined.length(), edge));
            } else {
                retainedCrossReferences(joined == null ? text : joined.toString(), edges, output, edgeText, reference, nativeGrammar);
                text = "";
                joined = null;
                edges.clear();
                output.add(event);
            }
        }
        retainedCrossReferences(joined == null ? text : joined.toString(), edges, output, edgeText, reference, nativeGrammar);
        events.clear();
        events.addAll(output);
    }

    private void retainedCrossReferences(final String text, final List<ReferenceEdge> edges,
                                         final List<Event> output, final Function<Edge, String> edgeText,
                                         final Function<Anchor, Element> reference, final InlineLeafParser nativeGrammar) {
        int copied = 0;
        int edgeCursor = 0;
        int next = 0;
        int open;
        while ((open = text.indexOf("&lt;&lt;", next)) >= 0) {
            final int close = text.indexOf("&gt;&gt;", open + 8);
            if (close < 0) {
                break;
            }
            next = close + 8;
            if (scanner.isEscaped(text, open)) {
                while (edgeCursor < edges.size() && edges.get(edgeCursor).offset() < open) {
                    final var edge = edges.get(edgeCursor++);
                    output.add(new Source(text.substring(copied, edge.offset())));
                    output.add(edge.edge());
                    copied = edge.offset();
                }
                output.add(new Source(text.substring(copied, open - 1)));
                copied = open;
                continue;
            }
            // Delegate target/label and direct-URL exclusions to the native leaf grammar.
            final var parsed = nativeGrammar.parse(InlineSource.literal("<<" + text.substring(open + 8, close) + ">>"), Family.MACROS, attributes);
            if (parsed.size() != 1 || !(parsed.get(0) instanceof Anchor anchor)) {
                continue;
            }
            final var field = new StringBuilder();
            final int comma = text.indexOf(',', open + 8);
            final boolean explicit = comma >= 0 && comma < close;
            int position = explicit ? comma + 1 : close;
            for (int i = edgeCursor; i < edges.size() && edges.get(i).offset() <= close; i++) {
                final var edge = edges.get(i);
                if (edge.offset() >= position && edge.offset() <= close) {
                    field.append(text, position, edge.offset()).append(edgeText.apply(edge.edge()));
                    position = edge.offset();
                }
            }
            field.append(text, position, close);
            while (edgeCursor < edges.size() && edges.get(edgeCursor).offset() <= open) {
                final var edge = edges.get(edgeCursor++);
                output.add(new Source(text.substring(copied, edge.offset())));
                output.add(edge.edge());
                copied = edge.offset();
            }
            output.add(new Source(text.substring(copied, open)));
            output.add(new Leaf(reference.apply(explicit ? new Anchor(anchor.value(), field.toString()) : anchor)));
            while (edgeCursor < edges.size() && edges.get(edgeCursor).offset() < next) {
                edgeCursor++;
            }
            copied = next;
        }
        while (edgeCursor < edges.size()) {
            final var edge = edges.get(edgeCursor++);
            output.add(new Source(text.substring(copied, edge.offset())));
            output.add(edge.edge());
            copied = edge.offset();
        }
        output.add(new Source(text.substring(copied)));
    }

    private boolean crossesLinkQuoteEdge() {
        if (!source.contains("}[") || !families.contains(Family.ATTRIBUTES) ||
                !families.contains(Family.MACROS) || !families.contains(Family.QUOTES)) {
            return false;
        }
        // Probe lexical stages only. Unknown attributes stay source, without ordinary
        // production callbacks, renderer effects or counter evaluation.
        final Function<String, String> resolver = name -> attribute(name, InlineIntrinsicAttributes::value);
        var events = extract();
        for (final var family : families) {
            events = switch (family) {
                case QUOTES, MACROS -> grammar(events, family, resolver, false);
                case ATTRIBUTES -> attributes(events, resolver, false, false, null);
                default -> events;
            };
        }
        final var boundaries = new ArrayList<Event>();
        for (final var event : events) {
            if (event instanceof Edge edge) {
                if (edge.start()) {
                    boundaries.add(event);
                } else if (!boundaries.isEmpty()) {
                    if (!(boundaries.remove(boundaries.size() - 1) instanceof Edge)) {
                        return true;
                    }
                }
            } else if (event instanceof LinkEdge edge) {
                if (edge.start()) {
                    boundaries.add(event);
                } else if (!boundaries.isEmpty()) {
                    if (!(boundaries.remove(boundaries.size() - 1) instanceof LinkEdge)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private boolean consumesAnchorEdge() {
        if (!mayConsumeAnchorEdge) {
            return false;
        }
        // A balanced public model cannot express a native field swallowing only one quote edge.
        // Probe lexical grammar only: no attributes, replacements, source callbacks or session effects.
        final var quoted = grammar(map(extract(), InlineSubstitutionPlan::specialCharacters), Family.QUOTES, null, false);
        return grammar(quoted, Family.MACROS, null, false).stream()
                .filter(Leaf.class::isInstance).map(Leaf.class::cast)
                .filter(leaf -> leaf.element() instanceof Text)
                .map(leaf -> ParsingOptions.anchorField(((Text) leaf.element()).options()))
                .anyMatch(field -> field != null && field.events().stream().anyMatch(Edge.class::isInstance));
    }

    public Map<String, String> passOptions(final Macro macro) {
        final var projected = PassAttributeContext.project(macro.label(), macro.options(),
                attributes, defaults, scanner);
        if (!AttributeEnvironment.isExplicitlyUnset(attributes, "imagesdir")) {
            return ParsingOptions.bindLexical(projected, grammar);
        }
        // Retained restoration must use the same source-position image grammar as
        // the ordinary pass producer, without changing generic attribute fallback.
        final var grammarAttributes = AttributeEnvironment.copyOf(attributes);
        grammarAttributes.put("imagesdir", "");
        return ParsingOptions.bindLexical(
                PassAttributeContext.project("", projected, grammarAttributes, defaults, scanner), grammar);
    }

    public Map<String, String> blockOptions() {
        return blockOptions;
    }

    public String attribute(final String name, final Function<String, String> fallback) {
        if (attributes.containsKey(name)) {
            return attributes.get(name);
        }
        if (AttributeEnvironment.isExplicitlyUnset(attributes, name)) {
            return null;
        }
        final var value = defaults.get(name);
        return value != null ? value : fallback.apply(name);
    }

    /** Values supplied by the renderer are already the output of this attributes invocation. */
    public List<Event> execute(final Function<String, String> resolver, final boolean dropLine) {
        return execute(resolver, dropLine, (value, start, end) -> InlineReplacements.applyPassthrough(value));
    }

    public List<Event> execute(final Function<String, String> resolver, final boolean dropLine, final Replacements replacements) {
        return execute(new Session() {
            @Override
            protected String attribute(final String name) {
                return resolver.apply(name);
            }

            @Override
            protected String replace(final String value, final boolean start, final boolean end) {
                return replacements.apply(value, start, end);
            }

            @Override
            protected void macros(final List<Event> events) {
                // Tape-only callers consume macro leaves themselves.
            }
        }, dropLine);
    }

    public List<Event> execute(final Session session, final boolean dropLine) {
        final Function<String, String> resolver = session::attribute;
        final Replacements replacements = session::replace;
        final boolean rawCode = session.rawCodeCharacters();
        final boolean preserveReferences = rawCode || defaultInlineSubstitutions() && session.preserveCodeReferences();
        if (preliminaryAttributePhases > 0) {
            var input = source;
            for (int i = 0; i < preliminaryAttributePhases; i++) {
                input = SelectiveAttributes.apply(InlineSource.literal(input), scanner, resolver, dropLine).text();
            }
            return new NormalSubstitutionProgram(input, attributes, defaults, families, scanner, grammar,
                    hardbreaks, blockOptions, verbatim).execute(session, dropLine);
        }
        var events = families.contains(Family.MACROS) ? extract() : List.<Event>of(new Source(source));
        if (rawCode) {
            events = references(events, false);
        }
        if (session.lineAnchors()) {
            events = anchorLines(events);
        }
        for (final var family : families) {
            events = switch (family) {
                case SPECIAL_CHARACTERS -> rawCode ? rawSpecialCharacters(events) :
                        map(preserveReferences ? references(events, true) : events, InlineSubstitutionPlan::specialCharacters);
                case QUOTES, MACROS -> grammar(events, family, resolver, dropLine, null, session.physicalLineBoundaries());
                case ATTRIBUTES -> attributes(events, resolver, dropLine, false, null, preserveReferences);
                case REPLACEMENTS -> rawCode ? rawReplacements(events, replacements) : replacements(events, replacements);
                case POST_REPLACEMENTS -> post(events);
            };
            if (family == Family.MACROS) {
                session.macros(events);
            }
        }
        // All authored/injected references are opaque. Only Source can contain generated encoding.
        if (rawCode) {
            final var raw = new ArrayList<Event>(events.size());
            for (final var event : events) {
                if (event instanceof CharacterReference reference) {
                    raw.add(new Source(reference.codeValue()));
                } else if (event instanceof Source text) {
                    raw.add(new Source(text.value().replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")));
                } else {
                    raw.add(event);
                }
            }
            return List.copyOf(raw);
        }
        return List.copyOf(events);
    }

    private List<Event> anchorLines(final List<Event> events) {
        final var output = new ArrayList<Event>();
        int line = 0;
        for (final var event : events) {
            if (event instanceof Source text) {
                int start = 0;
                int end;
                while ((end = text.value().indexOf('\n', start)) >= 0) {
                    output.add(new Source(text.value().substring(start, end)));
                    output.add(new LineAnchor(line++));
                    output.add(new Source("\n"));
                    start = end + 1;
                }
                output.add(new Source(text.value().substring(start)));
            } else {
                output.add(event);
                if (event instanceof Slot slot) {
                    for (int i = 0; i < slot.source().length(); i++) {
                        if (slot.source().charAt(i) == '\n') {
                            line++;
                        }
                    }
                }
            }
        }
        output.add(new LineAnchor(line));
        return output;
    }

    private List<Event> rawReplacements(final List<Event> events, final Replacements operation) {
        final var input = new ArrayList<Event>(events);
        // An authored &amp; followed by e.g. "lt;" is one replacement candidate,
        // even though the reference protector correctly owns only the &amp; spelling.
        for (int i = 0; i + 1 < input.size(); i++) {
            if (input.get(i) instanceof CharacterReference reference && reference.value().endsWith("&amp;") &&
                    input.get(i + 1) instanceof Source text) {
                final var candidate = CHARACTER_REFERENCE.matcher('&' + text.value());
                if (candidate.find() && candidate.start() == 0) {
                    final int length = candidate.end() - 1;
                    input.set(i, new CharacterReference(reference.value() + text.value().substring(0, length),
                            reference.codeValue() + text.value().substring(0, length)));
                    input.set(i + 1, new Source(text.value().substring(length)));
                }
            }
        }
        // Encoded-arrow rules can straddle the protected reference boundary. Move
        // only their adjacent operator/escape bytes, never unrelated source origins.
        for (int i = 0; i < input.size(); i++) {
            if (!(input.get(i) instanceof CharacterReference reference)) {
                continue;
            }
            if ("&gt;".equals(reference.value()) && i > 0 && input.get(i - 1) instanceof Source text &&
                    (text.value().endsWith("-") || text.value().endsWith("="))) {
                int start = text.value().length() - 1;
                if (start > 0 && text.value().charAt(start - 1) == '\\') {
                    start--;
                }
                final var operator = text.value().substring(start);
                input.set(i - 1, new Source(text.value().substring(0, start)));
                input.set(i, new CharacterReference(operator + reference.value(), operator + reference.codeValue()));
            } else if ("&lt;".equals(reference.value()) && i + 1 < input.size() && input.get(i + 1) instanceof Source text &&
                    (text.value().startsWith("-") || text.value().startsWith("="))) {
                final var operator = text.value().substring(0, 1);
                String escape = "";
                if (i > 0 && input.get(i - 1) instanceof Source before && before.value().endsWith("\\")) {
                    escape = "\\";
                    input.set(i - 1, new Source(before.value().substring(0, before.value().length() - 1)));
                }
                input.set(i + 1, new Source(text.value().substring(1)));
                input.set(i, new CharacterReference(escape + reference.value() + operator, escape + reference.codeValue() + operator));
            }
        }
        final var output = replacements(input, operation);
        for (int i = 0; i < output.size(); i++) {
            if (output.get(i) instanceof CharacterReference reference) {
                final var value = operation.apply(reference.value(), i == 0, i == output.size() - 1);
                output.set(i, new CharacterReference(value, value));
            }
        }
        return output;
    }

    private List<Event> rawSpecialCharacters(final List<Event> events) {
        final var output = map(events, InlineSubstitutionPlan::specialCharacters);
        for (int i = 0; i < output.size(); i++) {
            if (output.get(i) instanceof CharacterReference reference) {
                output.set(i, new CharacterReference(InlineSubstitutionPlan.specialCharacters(reference.value()), reference.codeValue()));
            }
        }
        return output;
    }

    /**
     * Produce ordinary model leaves at the declared grammar boundaries. Escaping and physical-line
     * replacement remain owned by the ordinary model writer; unresolved attributes are typed leaves,
     * never new source fed back through quotes. This is not a renderer execution or a counter session.
     */
    public List<Event> produce() {
        return produce(null);
    }

    /** The ordinary source invocation is scoped to production, never stored in this retained program. */
    public List<Event> produce(final InlineParser.Production production) {
        final Function<String, String> resolver = name -> attribute(name, InlineIntrinsicAttributes::value);
        var events = families.contains(Family.MACROS) ?
                extract(0, source.length(), 0, production == null ? message -> { } : production::warning) :
                List.<Event>of(new Source(source));
        for (final var family : families) {
            events = switch (family) {
                case QUOTES, MACROS -> grammar(events, family, resolver, false, production);
                case ATTRIBUTES -> attributes(events, resolver, false, true, production);
                default -> events;
            };
        }
        return List.copyOf(events);
    }

    private List<Event> replacements(final List<Event> events, final Replacements replacements) {
        final var input = coalesce(events);
        final var output = new ArrayList<Event>(input.size());
        for (int i = 0; i < input.size(); i++) {
            final var event = input.get(i);
            output.add(event instanceof Source text ? new Source(replacements.apply(text.value(), i == 0, i == input.size() - 1)) : event);
        }
        return output;
    }

    // Extract the original pass grammar only once. Replacement-generated pluses/pass macros never
    // acquire an original slot, and hidden LF never participates in the enclosing invocation.
    private List<Event> extract() {
        return extract(0, source.length(), 0);
    }

    private List<Event> extract(final int from, final int to, final int firstOrdinal) {
        return extract(from, to, firstOrdinal, message -> { });
    }

    private List<Event> extract(final int from, final int to, final int firstOrdinal, final Consumer<String> warning) {
        final var events = new ArrayList<Event>();
        final var pluses = scanner.passthroughMatcher(source);
        int copied = from;
        int ordinal = firstOrdinal;
        int keyboardEnd = -1;
        for (int i = from; i < to; i++) {
            int end = -1;
            Macro macro = null;
            if (source.startsWith("kbd:[", i) && (i == 0 || !scanner.isMacroNameChar(source.charAt(i - 1)))) {
                keyboardEnd = scanner.nextUnescaped(source, ']', i + 5);
            }
            if (source.charAt(i) == '+') {
                // A keyboard delimiter is local to its label. In particular the
                // final '+' in Ctrl++ cannot open a pass ending in the next kbd.
                final var span = pluses.at(i, keyboardEnd > i ? Math.min(to, keyboardEnd) : to);
                if (span != null) {
                    end = span.end();
                    final var value = source.substring(i + span.signs(), end - span.signs());
                    macro = new Macro("pass", value, span.signs() == 3 ? Map.of() : Map.of("pass-subs", "specialcharacters"), true);
                }
            } else if (!grammar.broad() && source.startsWith("$$", i)) {
                // Native dollars are an original pass, before quotes (even intended
                // backticks) and across physical LF. Only the opener is escapable;
                // an escaped closer remains part of the authored payload boundary.
                final int close = source.indexOf("$$", i + 2);
                if (close > i + 2 && close + 2 <= to) {
                    end = close + 2;
                    if (scanner.isEscaped(source, i)) {
                        events.add(new Source(source.substring(copied, i - 1)));
                        events.add(new Source(source.substring(i, end)));
                        copied = end;
                        i = end - 1;
                    } else {
                        macro = new Macro("pass", source.substring(i + 2, close),
                                Map.of("pass-subs", "specialcharacters"), true);
                    }
                }
            } else if ((source.startsWith("stem:[", i) || source.startsWith("latexmath:[", i) || source.startsWith("asciimath:[", i)) &&
                    !scanner.isEscaped(source, i) && (!grammar.broad() || startsMacroName(i))) {
                // Native math is an original-source extraction, not a quoted label.
                // In particular neither QUOTES nor ATTRIBUTES owns its payload.
                final int bracket = source.indexOf('[', i);
                final int close = scanner.nextUnescaped(source, ']', bracket + 1);
                if (close >= 0 && close < to) {
                    end = close + 1;
                    macro = new Macro(source.substring(i, bracket - 1), source.substring(bracket + 1, close), Map.of(), true);
                }
            } else if (source.startsWith("pass:", i) && !scanner.isEscaped(source, i) &&
                    (i == 0 || !scanner.isMacroNameChar(source.charAt(i - 1)))) {
                final int bracket = source.indexOf('[', i + 5);
                if (bracket >= 0 && bracket < to && !scanner.holdsWhitespace(source.substring(i + 5, bracket))) {
                    final int close = scanner.nextUnescaped(source, ']', bracket + 1);
                    if (close >= 0 && close < to) {
                        end = close + 1;
                        macro = new Macro("pass", source.substring(bracket + 1, close).replace("\\]", "]"),
                                SubstitutionParser.resolvePass(source.substring(i + 5, bracket), warning), true);
                    }
                }
            }
            if (macro != null) {
                events.add(new Source(source.substring(copied, i)));
                events.add(new Slot(source.substring(i, end), macro, ordinal++));
                copied = end;
                i = end - 1;
            }
        }
        events.add(new Source(source.substring(copied, to)));
        return events;
    }

    private boolean startsMacroName(final int start) {
        // BROAD's generic macro scanner excludes leading hyphens from the name,
        // but keeps internal ones (e.g. "-stem" versus "custom-stem").
        int previous = start - 1;
        while (previous >= 0 && source.charAt(previous) == '-') {
            previous--;
        }
        return previous < 0 || !scanner.isMacroNameChar(source.charAt(previous));
    }

    private List<Event> grammar(final List<Event> events, final Family family,
                                final Function<String, String> resolver, final boolean dropLine) {
        return grammar(events, family, resolver, dropLine, null);
    }

    private List<Event> grammar(final List<Event> events, final Family family,
                                final Function<String, String> resolver, final boolean dropLine, final InlineParser.Production production) {
        return grammar(events, family, resolver, dropLine, production, false);
    }

    private List<Event> grammar(final List<Event> events, final Family family,
                                final Function<String, String> resolver, final boolean dropLine,
                                final InlineParser.Production production, final boolean physicalLines) {
        final var output = new ArrayList<Event>();
        final var run = new ArrayList<Event>();
        final var input = family == Family.MACROS && production != null && source.contains("{") ?
                preserveLinkLabelReferences(events, production) : events;
        for (final var event : input) {
            if (event instanceof Source || event instanceof Slot || event instanceof CharacterReference || event instanceof LineAnchor || family == Family.MACROS && event instanceof Edge) {
                run.add(event);
            } else {
                grammarRun(run, family, output, resolver, dropLine, production, physicalLines);
                run.clear();
                output.add(event);
            }
        }
        grammarRun(run, family, output, resolver, dropLine, production, physicalLines);
        return output;
    }

    private List<Event> preserveLinkLabelReferences(final List<Event> events, final InlineParser.Production production) {
        if (events.stream().noneMatch(it -> it instanceof Leaf leaf && leaf.element() instanceof Attribute)) {
            return events;
        }
        // Inspect the same staged characters and quote/opaque boundaries that MACROS will see.
        // Only references inside a link label become literal; prose keeps its lazy Attribute.
        final var projected = projectRun(events);
        final var labels = production.linkLabels(projected.source(), grammarAttributes());
        if (labels.isEmpty()) {
            return events;
        }
        final var preserved = new IdentityHashMap<Event, Source>();
        for (int i = 0; i < projected.slots().size(); i++) {
            final var slot = projected.slots().get(i);
            if (slot instanceof Leaf leaf && leaf.element() instanceof Attribute attribute &&
                    labels.get(projected.source().opaqueRanges().get(i).start())) {
                preserved.put(slot, new Source('{' + attribute.attribute() + '}'));
            }
        }
        return events.stream().map(it -> preserved.containsKey(it) ? preserved.get(it) : it).toList();
    }

    private void grammarRun(final List<Event> run, final Family family, final List<Event> output,
                            final Function<String, String> resolver, final boolean dropLine,
                            final InlineParser.Production production, final boolean physicalLines) {
        if (run.isEmpty()) {
            return;
        }
        final var projected = projectRun(run);
        final var slots = projected.slots();
        final var grammarAttributes = grammarAttributes();
        final var cursor = new int[1];
        final var source = projected.source();
        final var invocationAttributes = physicalLines ? ParsingOptions.withPhysicalLineBoundaries(grammarAttributes) : grammarAttributes;
        final var elements = production == null ? grammar.parse(source, family, invocationAttributes) : production.parse(source, family, invocationAttributes);
        for (final var element : elements) {
            lower(element, slots, cursor, output, family == Family.QUOTES ? resolver : null, dropLine);
        }
        if (cursor[0] != slots.size()) {
            throw new IllegalStateException("Inline grammar lost an opaque source slot");
        }
    }

    private AttributeEnvironment grammarAttributes() {
        if (defaults.isEmpty()) {
            return AttributeEnvironment.copyOf(attributes);
        }
        var snapshot = lexicalAttributes;
        if (snapshot == null) {
            final var effective = AttributeEnvironment.copyOf(attributes);
            defaults.forEach((key, value) -> {
                if (!effective.containsKey(key) && !AttributeEnvironment.isExplicitlyUnset(effective, key)) {
                    effective.put(key, value);
                }
            });
            // Both inputs are construction-time snapshots. Freeze their combined backing once,
            // but give every grammar invocation an independent facade for local mutations.
            snapshot = AttributeEnvironment.copyOf(effective);
            lexicalAttributes = snapshot;
        }
        return AttributeEnvironment.copyOf(snapshot);
    }

    private record LexicalRun(InlineSource source, List<Event> slots) { }

    /** The same typed projection is used by enclosing grammar and bounded option-list invocations. */
    private LexicalRun projectRun(final List<Event> run) {
        if (run.size() == 1 && run.get(0) instanceof Source text && text.value() != null) {
            return new LexicalRun(InlineSource.literal(text.value()), List.of());
        }
        final var input = new StringBuilder();
        final var ranges = new ArrayList<InlineSource.OpaqueRange>();
        final var slots = new ArrayList<Event>();
        for (final var event : run) {
            if (event instanceof Source text) {
                input.append(text.value());
            } else if (event instanceof Slot slot) {
                final int start = input.length();
                input.append(slot.source());
                ranges.add(new InlineSource.OpaqueRange(start, input.length(), 0));
                slots.add(slot);
            } else if (event instanceof CharacterReference reference) {
                final int start = input.length();
                input.append(reference.value());
                ranges.add(new InlineSource.OpaqueRange(start, input.length(), 0));
                slots.add(reference);
            } else if (event instanceof Leaf leaf && leaf.element() instanceof Attribute attribute) {
                final int start = input.length();
                input.append('{').append(attribute.attribute()).append('}');
                ranges.add(new InlineSource.OpaqueRange(start, input.length(), 0));
                slots.add(event);
            } else if (event instanceof Edge || event instanceof LineAnchor || event instanceof Leaf || event instanceof LinkEdge) {
                ranges.add(new InlineSource.OpaqueRange(input.length(), input.length(), 0));
                slots.add(event);
            }
        }
        return new LexicalRun(new InlineSource(input.toString(), ranges), List.copyOf(slots));
    }

    /** Select a producer-declared physical interval without renumbering original pass identities. */
    private List<Event> extractRange(final int from, final int to) {
        final int ordinal = (int) extract(0, from, 0).stream().filter(Slot.class::isInstance).count();
        return extract(from, to, ordinal);
    }

    /** Original option bytes reach QUOTES before the attribute-list grammar consumes delimiters.
     * Already phased sources instead arrive through the enclosing grammar's typed ranges. */
    public Map<String, String> produceOptions(final int from, final int to,
                                               final Function<InlineSource, Map<String, String>> parser) {
        return produceOptions(from, to, parser, UnaryOperator.identity());
    }

    public Map<String, String> produceOptions(final int from, final int to,
                                               final Function<InlineSource, Map<String, String>> parser,
                                               final UnaryOperator<String> labelText) {
        final var resolver = (Function<String, String>) name -> attribute(name, InlineIntrinsicAttributes::value);
        final var quoted = grammar(extractRange(from, to), Family.QUOTES, resolver, false);
        final var projected = projectRun(quoted);
        final var cursor = new int[1];
        final var options = lowerOptionList(parser.apply(projected.source()), projected.slots(), cursor, null, false);
        if (cursor[0] != projected.slots().size()) {
            throw new IllegalStateException("Inline grammar lost an opaque option-list invocation");
        }
        originalOptions = true;
        final var list = ParsingOptions.optionList(options);
        final var label = list == null ? null : list.channels().get("");
        if (label == null) {
            return options;
        }
        // The ordinary link writer consumes these events directly, not the public AST label.
        final var channels = new LinkedHashMap<>(list.channels());
        channels.put("", new ParsingOptions.OptionChannel(label.source(), label.ordinals(), null,
                map(label.events(), labelText), label.positional()));
        return ParsingOptions.retainOptionList(options, new ParsingOptions.OptionList(list.source(), channels, this, list.events()));
    }

    private void lower(final Element element, final List<Event> slots, final int[] cursor, final List<Event> output,
                       final Function<String, String> optionResolver, final boolean dropLine) {
        if (element instanceof Text text) {
            if (text.options().containsKey(InlineSource.OPAQUE_SIGNS)) {
                output.add(slots.get(cursor[0]++));
            } else if (ParsingOptions.anchorSyntax(text.options()) == ParsingOptions.AnchorSyntax.BIBLIOGRAPHY || text.options().containsKey("anchor")) {
                // A parsed anchor is a semantic leaf, not an empty source run.
                final var field = ParsingOptions.anchorField(text.options());
                output.add(new Leaf(field == null ? text : new Text(text.style(), text.value(),
                        ParsingOptions.retainAnchorField(text.options(), lowerAnchorField(field, slots, cursor)))));
            } else {
                final var options = quoteOptions(text.options(), optionResolver, dropLine);
                final boolean styled = !text.style().isEmpty();
                if (styled) {
                    output.add(new Edge(text.style(), options, false, true));
                }
                output.add(new Source(text.value()));
                if (styled) {
                    output.add(new Edge(text.style(), options, false, false));
                }
            }
        } else if (element instanceof Paragraph paragraph) {
            final var styles = Text.Style.VALUES.stream().filter(it -> paragraph.options().containsKey(it.name())).toList();
            final var options = new HashMap<>(quoteOptions(paragraph.options(), optionResolver, dropLine));
            styles.forEach(style -> options.remove(style.name()));
            final boolean code = options.remove(InlineSource.QUOTED_CODE) != null;
            output.add(new Edge(styles, options, code, true));
            paragraph.children().forEach(child -> lower(child, slots, cursor, output, optionResolver, dropLine));
            output.add(new Edge(styles, options, code, false));
        } else if (element instanceof Code code && code.inline()) {
            final var options = quoteOptions(code.options(), optionResolver, dropLine);
            output.add(new Edge(List.of(), options, true, true));
            output.add(new Source(code.value()));
            output.add(new Edge(List.of(), options, true, false));
        } else if (element instanceof Link link && ParsingOptions.optionList(link.options()) != null) {
            final var options = lowerOptionList(link.options(), slots, cursor, optionResolver, dropLine);
            final var lowered = new Link(link.url(), link.label(), options);
            output.add(new LinkEdge(lowered, true));
            final var label = ParsingOptions.optionList(options).channels().get("");
            if (label == null || label.source().text().isEmpty()) {
                lower(link.label(), List.of(), new int[1], output, optionResolver, dropLine);
            } else {
                output.addAll(label.events());
            }
            output.add(new LinkEdge(lowered, false));
        } else if (element instanceof Macro macro && ParsingOptions.optionList(macro.options()) != null) {
            var options = lowerOptionList(macro.options(), slots, cursor, optionResolver, dropLine);
            final var label = ParsingOptions.optionList(options).channels().get("");
            if (ParsingOptions.inlineField(options) != null && label != null) {
                options = ParsingOptions.lowerInlineField(options, this, label.events());
            }
            output.add(new Leaf(new Macro(macro.name(), macro.label(), options, macro.inline())));
        } else if (element instanceof Link link) {
            output.add(new LinkEdge(link, true));
            lower(link.label(), slots, cursor, output, optionResolver, dropLine);
            output.add(new LinkEdge(link, false));
        } else if (element instanceof Macro macro && MacroFields.from(macro.options()) != null) {
            final var lowered = new ArrayList<MacroFields.Field>();
            for (final var field : MacroFields.from(macro.options()).fields()) {
                final var events = new ArrayList<Event>();
                lower(field.label(), slots, cursor, events, optionResolver, dropLine);
                lowered.add(new MacroFields.Field(
                        field.key(), field.mode(), field.reason(), null, this, events));
            }
            output.add(new Leaf(new Macro(macro.name(), macro.label(),
                    MacroFields.attach(macro.options(), lowered), macro.inline())));
        } else if (element instanceof Macro macro && ParsingOptions.inlineField(macro.options()) != null) {
            final var field = ParsingOptions.inlineField(macro.options());
            final var events = new ArrayList<Event>();
            // The producer projected the exact bracket field. Consume the same cursor as
            // the enclosing run: identical pass spellings still denote distinct slots.
            lower(field.label(), slots, cursor, events, optionResolver, dropLine);
            output.add(new Leaf(new Macro(macro.name(), macro.label(),
                    ParsingOptions.lowerInlineField(macro.options(), this, events), macro.inline())));
        } else {
            output.add(new Leaf(element));
        }
    }

    private Map<String, String> lowerOptionList(final Map<String, String> options, final List<Event> slots,
                                               final int[] cursor, final Function<String, String> resolver,
                                               final boolean dropLine) {
        final var list = ParsingOptions.optionList(options);
        final var owned = new ArrayList<Event>();
        final var complete = new ArrayList<Event>();
        int copied = 0;
        for (final var range : list.source().opaqueRanges()) {
            complete.add(new Source(list.source().text().substring(copied, range.start())));
            final var event = slots.get(cursor[0]++);
            if (!(event instanceof Edge && range.start() == range.end()) &&
                    !(event instanceof CharacterReference reference && reference.value().equals(list.source().text().substring(range.start(), range.end()))) &&
                    !(event instanceof Slot slot && slot.source().equals(list.source().text().substring(range.start(), range.end())))) {
                throw new IllegalStateException("Inline grammar changed an opaque option range");
            }
            owned.add(event);
            complete.add(event);
            copied = range.end();
        }
        complete.add(new Source(list.source().text().substring(copied)));
        final var channels = new LinkedHashMap<String, ParsingOptions.OptionChannel>();
        list.channels().forEach((key, channel) -> {
            final var selected = channel.ordinals().stream().map(owned::get).toList();
            final var events = new ArrayList<Event>();
            final var local = new int[1];
            if (channel.label() instanceof Paragraph paragraph && paragraph.options().isEmpty()) {
                paragraph.children().forEach(child -> lower(child, selected, local, events, resolver, dropLine));
            } else {
                lower(channel.label(), selected, local, events, resolver, dropLine);
            }
            if (local[0] != selected.size()) {
                throw new IllegalStateException("Inline grammar lost an opaque option channel");
            }
            channels.put(key, new ParsingOptions.OptionChannel(channel.source(), channel.ordinals(), null, events, channel.positional()));
        });
        return ParsingOptions.retainOptionList(options, new ParsingOptions.OptionList(list.source(), channels, this, complete));
    }

    /** Query encoding consumes the post-QUOTES lexical value, before MACROS or pass restoration.
     * It must not evaluate the selected field in either renderer's counter session. */
    public static Link queryLink(final Link link) {
        final var list = ParsingOptions.optionList(link.options());
        if (list == null || list.events() == null || !link.url().startsWith("mailto:")) {
            return link;
        }
        final var options = new HashMap<>(link.options());
        for (final var key : List.of("subject", "body")) {
            final var channel = list.channels().get(key);
            if (channel == null) {
                continue;
            }
            if (!channel.positional()) {
                options.remove(key);
                continue;
            }
            options.put(key, lexicalOptionValue(link.options(), key));
        }
        return new Link(link.url(), link.label(), options);
    }

    /** A native raw consumer sees the earlier phase's lexical value, not just its visible text.
     * Complete ownership remains on the list even when the consumer ignores the value. */
    public static String lexicalOptionValue(final Map<String, String> options, final String key) {
        final var list = ParsingOptions.optionList(options);
        final var channel = list == null ? null : list.channels().get(key);
        if (channel == null || list.events() == null || channel.source().opaqueRanges().isEmpty()) {
            return options.get(key);
        }
        final var owned = list.events().stream().filter(event -> event instanceof Slot || event instanceof Edge).toList();
        final var value = new StringBuilder();
        int copied = 0;
        for (int i = 0; i < channel.source().opaqueRanges().size(); i++) {
            final var range = channel.source().opaqueRanges().get(i);
            value.append(channel.source().text(), copied, range.start());
            final var event = owned.get(channel.ordinals().get(i));
            if (event instanceof Slot slot) {
                // Ruby encodes its original placeholder before the restoration invocation.
                value.append('\u0096').append(slot.ordinal()).append('\u0097');
            } else if (event instanceof Edge edge) {
                quoteSyntax(edge, value);
            }
            copied = range.end();
        }
        value.append(channel.source().text(), copied, channel.source().text().length());
        return value.toString();
    }

    /** Serialize only the earlier quote syntax owned by an encoded native query, never a document. */
    private static void quoteSyntax(final Edge edge, final StringBuilder value) {
        final var tags = new ArrayList<String>();
        if (edge.code()) {
            tags.add("code");
        }
        for (final var style : edge.styles()) {
            tags.add(switch (style) {
                case BOLD -> "strong";
                case ITALIC, EMPHASIS -> "em";
                case MARK -> edge.options().containsKey("role") ? "span" : "mark";
                case SUB -> "sub";
                case SUP -> "sup";
                case STRIKETHROUGH -> "span";
            });
        }
        if (!edge.start()) {
            for (int i = tags.size() - 1; i >= 0; i--) {
                value.append("</").append(tags.get(i)).append('>');
            }
            return;
        }
        for (int i = 0; i < tags.size(); i++) {
            value.append('<').append(tags.get(i));
            if (i == 0) {
                final var role = edge.options().get("role");
                if (role != null) {
                    value.append(" class=\"").append(role).append('"');
                }
                final var id = edge.options().get("id");
                if (id != null) {
                    value.append(" id=\"").append(id).append('"');
                }
            }
            value.append('>');
        }
    }

    private ParsingOptions.AnchorField lowerAnchorField(final ParsingOptions.AnchorField field,
                                                       final List<Event> slots, final int[] cursor) {
        final var events = new ArrayList<Event>();
        final var reftext = new ArrayList<Event>();
        int copied = 0;
        for (final var range : field.source().opaqueRanges()) {
            anchorSource(field, copied, range.start(), events, reftext);
            final var event = slots.get(cursor[0]++);
            if (!(event instanceof Edge && range.start() == range.end()) &&
                    !(event instanceof Slot slot && slot.source().equals(field.source().text().substring(range.start(), range.end())))) {
                throw new IllegalStateException("Inline grammar changed an opaque anchor field");
            }
            events.add(event);
            if (range.start() >= field.reftextStart() && range.end() <= field.reftextEnd()) {
                reftext.add(event);
            }
            copied = range.end();
        }
        anchorSource(field, copied, field.source().text().length(), events, reftext);
        return new ParsingOptions.AnchorField(field.source(), field.reftextStart(), field.reftextEnd(), this, events, reftext, field.nativeReftext());
    }

    private void anchorSource(final ParsingOptions.AnchorField field, final int from, final int to,
                              final List<Event> events, final List<Event> reftext) {
        events.add(new Source(field.source().text().substring(from, to)));
        final int start = Math.max(from, field.reftextStart());
        final int end = Math.min(to, field.reftextEnd());
        if (start < end) {
            reftext.add(new Source(field.source().text().substring(start, end)));
        }
    }

    private Map<String, String> quoteOptions(final Map<String, String> options,
                                            final Function<String, String> resolver, final boolean dropLine) {
        if (resolver == null) {
            return options;
        }
        boolean references = false;
        for (final var value : options.values()) {
            if (value.contains("{")) {
                references = true;
                break;
            }
        }
        if (!references) {
            return options;
        }
        final var result = new HashMap<String, String>();
        options.forEach((key, value) -> result.put(key,
                SelectiveAttributes.apply(InlineSource.literal(value), scanner, resolver, dropLine).text()));
        return Map.copyOf(result);
    }

    private List<Event> map(final List<Event> events, final UnaryOperator<String> operation) {
        final var output = new ArrayList<Event>();
        for (final var event : events) {
            output.add(event instanceof Source text ? new Source(operation.apply(text.value())) : event);
        }
        return output;
    }

    private List<Event> attributes(final List<Event> events, final Function<String, String> resolver, final boolean dropLine,
                                   final boolean producing, final InlineParser.Production production) {
        return attributes(events, resolver, dropLine, producing, production, false);
    }

    private List<Event> attributes(final List<Event> events, final Function<String, String> resolver, final boolean dropLine,
                                   final boolean producing, final InlineParser.Production production, final boolean preserveReferences) {
        final var expanded = new ArrayList<Event>();
        IdentityHashMap<Link, Link> links = null;
        for (final var event : events) {
            if (event instanceof LinkEdge edge) {
                if (edge.start()) {
                    final var link = edge.link();
                    final var url = field(link.url(), resolver, dropLine, expanded);
                    final var options = attributeOptionChannels(link.options(), List.of("subject", "body", "role", "id", "title", "window"), resolver, dropLine, expanded, producing, production, preserveReferences);
                    if (links == null) {
                        links = new IdentityHashMap<>();
                    }
                    links.put(link, new Link(url, link.label(), options));
                }
                expanded.add(new LinkEdge(links == null ? edge.link() : links.getOrDefault(edge.link(), edge.link()), edge.start()));
                continue;
            }
            if (event instanceof Leaf leaf && leaf.element() instanceof Macro macro) {
                final var inlineField = ParsingOptions.inlineField(macro.options());
                if ("xref".equals(macro.name()) && inlineField != null) {
                    // A cross-reference label stays in the enclosing substitution invocation.
                    // Unlike a note definition, MACROS does not freeze it against later ATTRIBUTES.
                    final var label = field(macro.label(), resolver, dropLine, expanded);
                    final var options = attributeOptionChannels(macro.options(), List.of("role", "window"), resolver, dropLine, expanded, producing, production, preserveReferences);
                    final var fieldEvents = attributes(inlineField.events(), name -> {
                        final var value = resolver.apply(name);
                        if (value == null && dropLine) {
                            expanded.add(new Cancel());
                        }
                        return value;
                    }, dropLine, producing, production, preserveReferences);
                    var lowered = ParsingOptions.lowerInlineField(options, this, fieldEvents);
                    final var list = ParsingOptions.optionList(lowered);
                    if (list != null && list.channels().containsKey(inlineField.key())) {
                        final var channels = new LinkedHashMap<>(list.channels());
                        final var channel = channels.get(inlineField.key());
                        channels.put(inlineField.key(), new ParsingOptions.OptionChannel(
                                channel.source(), channel.ordinals(), null, fieldEvents, channel.positional()));
                        lowered = ParsingOptions.retainOptionList(lowered, new ParsingOptions.OptionList(
                                list.source(), channels, this, list.events()));
                    }
                    expanded.add(new Leaf(new Macro(macro.name(), label, lowered, macro.inline())));
                    continue;
                }
                if (inlineField != null || MacroFields.from(macro.options()) != null) {
                    // This entire native field was consumed at MACROS, including its target.
                    // Keep the physical macro identity used by the session's prepared definition.
                    expanded.add(event);
                    continue;
                }
                final var label = field(macro.label(), resolver, dropLine, expanded);
                final var options = new HashMap<String, String>();
                macro.options().forEach((key, value) -> options.put(key, field(value, resolver, dropLine, expanded)));
                expanded.add(new Leaf(new Macro(macro.name(), label, ParsingOptions.project(options, macro.options()), macro.inline())));
                continue;
            }
            if (!(event instanceof Source text)) {
                expanded.add(event);
                continue;
            }
            int copied = 0;
            int next = 0;
            TextScanner.AttributeReference reference;
            while ((reference = scanner.nextAttributeReference(text.value(), next)) != null) {
                next = reference.end();
                final int start = text.value().lastIndexOf('{', reference.end() - 1);
                final var name = text.value().substring(start + 1, reference.end() - 1);
                final boolean escapedStart = scanner.isEscaped(text.value(), start);
                final boolean escapedEnd = name.endsWith("\\");
                final var plain = escapedEnd ? name.substring(0, name.length() - 1) : name;
                if (!scanner.isAttributeReferenceName(plain) && !plain.startsWith("counter:") && !plain.startsWith("counter2:")) {
                    continue;
                }
                expanded.add(new Source(text.value().substring(copied, escapedStart ? start - 1 : start)));
                if (escapedStart || escapedEnd) {
                    expanded.add(new Source('{' + plain + '}'));
                } else {
                    final var value = resolver.apply(name);
                    if (value == null && producing && !deferredImageTarget(text.value(), start)) {
                        final var source = InlineSource.literal('{' + name + '}');
                        final var elements = production == null ? grammar.parse(source, Family.ATTRIBUTES, attributes) : production.parse(source, Family.ATTRIBUTES, attributes);
                        elements.forEach(element -> expanded.add(new Leaf(element)));
                    } else {
                        if (value != null && preserveReferences) {
                            expanded.addAll(references(List.of(new Source(value)), false));
                        } else {
                            expanded.add(value != null ? new Source(value) : dropLine ? new Cancel() : new Source('{' + name + '}'));
                        }
                    }
                }
                copied = reference.end();
            }
            expanded.add(new Source(text.value().substring(copied)));
        }
        return reduce(expanded);
    }

    private boolean deferredImageTarget(final String text, final int reference) {
        // Ordinary production must not turn a late-bound native target into an
        // Attribute leaf: that would split the source run before MACROS sees it.
        // Only the target is deferred, not the image's ordered option channels or
        // unrelated references. Retained execution still uses its normal resolver.
        final int macros = families.indexOf(Family.MACROS);
        if (macros < 0 || families.indexOf(Family.ATTRIBUTES) > macros) {
            return false;
        }
        final int image = text.lastIndexOf("image:", reference);
        if (image < 0 || scanner.isEscaped(text, image) ||
                image > 0 && scanner.isMacroNameChar(text.charAt(image - 1))) {
            return false;
        }
        int target = image + "image:".length();
        if (target < text.length() && text.charAt(target) == ':') {
            target++;
        }
        final int bracket = text.indexOf('[', target);
        return reference >= target && reference < bracket && scanner.isBlankTarget(text, target, bracket);
    }

    private List<Event> references(final List<Event> events, final boolean specialCharacters) {
        final var output = new ArrayList<Event>();
        for (final var event : events) {
            if (!(event instanceof Source source)) {
                output.add(event);
                continue;
            }
            final var matcher = CHARACTER_REFERENCE.matcher(source.value());
            int copied = 0;
            while (matcher.find()) {
                output.add(new Source(source.value().substring(copied, matcher.start())));
                final var value = matcher.group();
                output.add(new CharacterReference(specialCharacters ? InlineSubstitutionPlan.specialCharacters(value) : value, value));
                copied = matcher.end();
            }
            output.add(new Source(source.value().substring(copied)));
        }
        return output;
    }

    private Map<String, String> attributeOptionChannels(final Map<String, String> options,
                                                       final List<String> consumed, final Function<String, String> resolver, final boolean dropLine,
                                                       final List<Event> enclosing, final boolean producing,
                                                       final InlineParser.Production production, final boolean preserveReferences) {
        final var list = ParsingOptions.optionList(options);
        final var entries = new HashMap<String, String>();
        options.forEach((key, value) -> entries.put(key, key.isEmpty() || list != null ?
                value : field(value, resolver, dropLine, enclosing)));
        var retained = ParsingOptions.project(entries, options);
        if (list != null) {
            final var channels = new LinkedHashMap<>(list.channels());
            // Named values are substituted before the label, as in the native option consumer.
            for (final var key : consumed) {
                final var channel = channels.get(key);
                if (channel != null && channel.events() != null) {
                    final var events = attributes(channel.events(), name -> {
                        final var value = resolver.apply(name);
                        if (value == null && dropLine) {
                            enclosing.add(new Cancel());
                        }
                        return value;
                    }, dropLine, producing, production, preserveReferences);
                    channels.put(key, new ParsingOptions.OptionChannel(channel.source(), channel.ordinals(), null, events, channel.positional()));
                }
            }
            retained = ParsingOptions.retainOptionList(retained, new ParsingOptions.OptionList(list.source(), channels, this, list.events()));
        }
        return retained;
    }

    private String field(final String source, final Function<String, String> resolver, final boolean dropLine,
                         final List<Event> enclosing) {
        return SelectiveAttributes.apply(InlineSource.literal(source), scanner, name -> {
            final var value = resolver.apply(name);
            if (value == null && dropLine) {
                enclosing.add(new Cancel());
            }
            return value;
        }, false).text();
    }

    private List<Event> reduce(final List<Event> events) {
        final var output = new ArrayList<Event>();
        final var line = new ArrayList<Event>();
        boolean cancelled = false;
        boolean retained = false;
        for (final var event : events) {
            if (event instanceof Cancel) {
                cancelled = true;
            } else if (event instanceof Source text) {
                int start = 0;
                int end;
                while ((end = text.value().indexOf('\n', start)) >= 0) {
                    line.add(new Source(text.value().substring(start, end)));
                    if (!cancelled) {
                        appendLine(output, line, retained);
                        retained = true;
                    }
                    line.clear();
                    cancelled = false;
                    start = end + 1;
                }
                line.add(new Source(text.value().substring(start)));
            } else {
                line.add(event);
            }
        }
        if (!cancelled) {
            appendLine(output, line, retained);
        }
        return coalesce(output);
    }

    private void appendLine(final List<Event> output, final List<Event> line, final boolean separator) {
        if (separator) {
            output.add(new Source("\n"));
        }
        output.addAll(line);
    }

    private List<Event> coalesce(final List<Event> events) {
        final var output = new ArrayList<Event>();
        final var text = new StringBuilder();
        for (final var event : events) {
            if (event instanceof Source source) {
                text.append(source.value());
            } else {
                if (!text.isEmpty()) {
                    output.add(new Source(text.toString()));
                    text.setLength(0);
                }
                output.add(event);
            }
        }
        if (!text.isEmpty()) {
            output.add(new Source(text.toString()));
        }
        return output;
    }

    private List<Event> post(final List<Event> events) {
        final var output = new ArrayList<Event>();
        for (final var event : coalesce(events)) {
            if (!(event instanceof Source text)) {
                output.add(event);
                continue;
            }
            int copied = 0;
            for (int i = 0; i < text.value().length(); i++) {
                if (text.value().charAt(i) == '\n') {
                    final boolean plus = i >= 2 && text.value().charAt(i - 2) == ' ' && text.value().charAt(i - 1) == '+';
                    final boolean spaces = i >= 3 && text.value().charAt(i - 1) == ' ' && text.value().charAt(i - 2) == ' ' && text.value().charAt(i - 3) != ' ';
                    if (plus || spaces || hardbreaks) {
                        output.add(new Source(text.value().substring(copied, plus || spaces ? i - 2 : i)));
                        output.add(new Leaf(new io.yupiik.asciidoc.model.LineBreak()));
                        copied = i + 1;
                    }
                }
            }
            output.add(new Source(text.value().substring(copied)));
        }
        return output;
    }

    /** Options have exactly their old entries/equality; typed invocations are not user attributes. */
    public static Map<String, String> retain(final Map<String, String> options, final NormalSubstitutionProgram program) {
        return ParsingOptions.retain(options, program);
    }

    public static Map<String, String> retainField(final Map<String, String> options, final String key, final SelectedFieldProgram field) {
        return ParsingOptions.retainField(options, key, field);
    }

    public static SelectedFieldProgram fieldFrom(final Map<String, String> options, final String key) {
        return ParsingOptions.fieldFrom(options, key);
    }

    public static NormalSubstitutionProgram from(final Map<String, String> options) {
        return ParsingOptions.from(options);
    }

    public static Map<String, String> project(final Map<String, String> entries, final Map<String, String> origin) {
        return ParsingOptions.project(entries, origin);
    }

    /** Selected keys must come from merge precedence, not equality of visible values. */
    public static Map<String, String> project(final Map<String, String> entries, final Map<String, String> origin,
                                               final Set<String> selected) {
        return ParsingOptions.project(entries, origin, selected);
    }

    public static Map<String, String> merge(final Map<String, String> first, final Map<String, String> next) {
        return ParsingOptions.merge(first, next);
    }
}

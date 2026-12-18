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

import io.yupiik.asciidoc.parser.engine.ParsingOptions;
import io.yupiik.asciidoc.model.Anchor;
import io.yupiik.asciidoc.model.Attribute;
import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.Link;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.attribute.AttributeEnvironment;
import io.yupiik.asciidoc.parser.block.BlockProjection;
import io.yupiik.asciidoc.parser.block.OptionsParser;
import io.yupiik.asciidoc.parser.engine.ParsingContext;
import io.yupiik.asciidoc.parser.engine.SourceSupport;
import io.yupiik.asciidoc.parser.internal.IncludeConfiguration;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import io.yupiik.asciidoc.parser.internal.ParserSibling;
import io.yupiik.asciidoc.parser.internal.Reader;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import io.yupiik.asciidoc.parser.internal.TextScanner.InlinePassthrough;
import io.yupiik.asciidoc.parser.preprocessor.ConditionalParser;
import io.yupiik.asciidoc.parser.preprocessor.IncludeParser;
import io.yupiik.asciidoc.parser.resolver.ContentResolver;
import io.yupiik.asciidoc.parser.substitution.InlineIntrinsicAttributes;
import io.yupiik.asciidoc.parser.substitution.InlineReplacements;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.Family;
import io.yupiik.asciidoc.parser.substitution.InlineSubstitutionPlan.PassthroughPolicy;
import io.yupiik.asciidoc.parser.substitution.SubstitutionParser;
import io.yupiik.asciidoc.parser.substitution.NormalSubstitutionProgram;
import io.yupiik.regex.api.GeneratedPattern;
import io.yupiik.regex.api.Matcher;
import io.yupiik.regex.api.Regex;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import io.yupiik.asciidoc.parser.extension.Precedence;
import io.yupiik.asciidoc.parser.extension.ParserRegistry;

import static io.yupiik.asciidoc.model.Element.ElementType.LINK;
import static io.yupiik.asciidoc.model.Text.Style.MARK;
import static io.yupiik.asciidoc.model.Text.Style.STRIKETHROUGH;
import static io.yupiik.asciidoc.model.Text.Style.SUB;
import static io.yupiik.asciidoc.model.Text.Style.SUP;
import static io.yupiik.asciidoc.model.Text.Style.BOLD;
import static io.yupiik.asciidoc.model.Text.Style.ITALIC;
import static io.yupiik.asciidoc.parser.inline.InlineModel.isStyledSpan;
import static io.yupiik.asciidoc.parser.inline.InlineModel.merge;
import static io.yupiik.asciidoc.parser.inline.InlineModel.removeEmptyKey;
import static io.yupiik.asciidoc.parser.inline.InlineModel.withStyle;
import static io.yupiik.asciidoc.parser.inline.InlineModel.withStyleOption;
import static java.util.Map.entry;
import static java.util.Optional.of;
import static java.util.stream.Collectors.toMap;

/** Inline grammar with isolated invocation state and capability-scoped source collaboration. */
public final class InlineParser {
    private static final List<Family> NORMAL_ORDER = SubstitutionParser.orderedBlockFamilies(null);
    private static final List<Family> MINUS_MACROS_ORDER = SubstitutionParser.orderedBlockFamilies("-macros");
    private static final Set<Family> NORMAL_FAMILIES = SubstitutionParser.normalBlockFamilies(null);
    private static final Set<Family> MINUS_MACROS_FAMILIES = SubstitutionParser.normalBlockFamilies("-macros");
    private static final Selection NORMAL_SELECTION = new Selection(true, NORMAL_FAMILIES);
    private static final Selection MINUS_MACROS_SELECTION = new Selection(true, MINUS_MACROS_FAMILIES);

    private final ParserRegistry registry;
    private final InlineLeafParser lexicalOwner;
    private final Map<String, String> emptyLexicalOptions;

    public InlineLeafParser lexicalOwner() {
        return lexicalOwner;
    }

    private final TextScanner scanner;
    private final ParserSibling sibling;
    private final OptionsParser optionParser;
    private final IncludeConfiguration includes;
    private final Map<String, String> globalAttributes;
    private final Consumer<String> warning;
    private final boolean retainedBroadMacros;
    private static final String[] LINK_SCHEMES = {"http://", "https://", "ftp://", "ftps://", "irc://", "file://"};
    private static final Regex EMAIL_PATTERN = InlineParser_PatternsImpl.INSTANCE.email();
    private static final String MAILTO = "mailto:";
    private static final Map<String, String> NOWRAP = Map.of("nowrap", "true");
    private static final String BLANK_TARGET_MACROS = "image,icon,menu,xref";
    // Native inline producers have registered names, not a generic word before ':'.
    // Like Ruby's inline macro grammar, a match can begin inside a word (hyperlink:,
    // doublefootnote:). Match the target as well, rather than searching name suffixes.
    private static final Regex NATIVE_MACRO_PREFIX = InlineParser_PatternsImpl.INSTANCE.nativeMacroPrefix();

    // Package accessibility is required by the generated top-level implementation.
    interface Patterns {
        @GeneratedPattern("[\\w.+-]+@[\\w.-]+\\.[a-zA-Z]{2,}")
        Regex email();

        @GeneratedPattern(
            "(?:footnote:[\\p{L}\\p{N}_-]*|footnoteref:|(?:kbd|btn|indexterm2?):|" +
                    "(?:pass|stem|latexmath|asciimath):(?:[a-z]+(?:,[a-z-]+)*)?|" +
                    "(?:link|mailto):(?:[^:\\s\\[][^\\s\\[]*)?|" +
                    "(?:image|icon):[^:\\s\\[](?:[^\\n\\[]*[^\\s\\[])?|" +
                    "menu:[\\p{L}\\p{N}_&](?:[^\\n\\[]*[^\\s\\[])?|" +
                    "xref:[\\p{L}\\p{N}_#/.:{][^\\[]*|" +
                    "(?:https?|ftps?|irc|file)://[^\\s\\[]*|" +
                    "(?<![\\p{L}\\p{N}_-])(?:include|ifdef|ifndef|ifeval|endif|image|audio|video|toc)::[^\\s\\[]*)\\[\\z")
        Regex nativeMacroPrefix();
    }

    private final IncludeParser includeParser;
    private final ConditionalParser conditionals;

    public InlineParser(final TextScanner scanner, final ParserSibling sibling, final OptionsParser optionParser,
                        final IncludeConfiguration includes, final Map<String, String> globalAttributes, final Consumer<String> warning) {
        this(scanner, sibling, optionParser, includes, globalAttributes, warning, null, null);
    }

    public InlineParser(final TextScanner scanner, final ParserSibling sibling, final OptionsParser optionParser,
                        final IncludeConfiguration includes, final Map<String, String> globalAttributes, final Consumer<String> warning, final IncludeParser includeParser, final ConditionalParser conditionals) {
        this(scanner, sibling, optionParser, includes, globalAttributes, warning, includeParser, conditionals, true);
    }

    public InlineParser(final TextScanner scanner, final ParserSibling sibling, final OptionsParser optionParser,
                        final IncludeConfiguration includes, final Map<String, String> globalAttributes, final Consumer<String> warning,
                        final IncludeParser includeParser, final ConditionalParser conditionals, final boolean retainedBroadMacros) {
        this(
                scanner,
                sibling,
                optionParser,
                includes,
                globalAttributes,
                warning,
                includeParser,
                conditionals,
                retainedBroadMacros,
                new ParserRegistry.Builder().snapshot());
    }

    public InlineParser(
            final TextScanner scanner,
            final ParserSibling sibling,
            final OptionsParser optionParser,
            final IncludeConfiguration includes,
            final Map<String, String> globalAttributes,
            final Consumer<String> warning,
            final IncludeParser includeParser,
            final ConditionalParser conditionals,
            final boolean retainedBroadMacros,
            final ParserRegistry registry) {
        this(
                scanner,
                sibling,
                optionParser,
                includes,
                globalAttributes,
                warning,
                includeParser,
                conditionals,
                retainedBroadMacros,
                registry,
                new InlineLeafParser(scanner, registry, retainedBroadMacros));
    }

    public InlineParser(
            final TextScanner scanner,
            final ParserSibling sibling,
            final OptionsParser optionParser,
            final IncludeConfiguration includes,
            final Map<String, String> globalAttributes,
            final Consumer<String> warning,
            final IncludeParser includeParser,
            final ConditionalParser conditionals,
            final boolean retainedBroadMacros,
            final ParserRegistry registry,
            final InlineLeafParser lexicalOwner) {
        this.lexicalOwner = lexicalOwner;
        this.emptyLexicalOptions = ParsingOptions.bindLexical(Map.of(), lexicalOwner);
        this.registry = registry;
        this.retainedBroadMacros = retainedBroadMacros;
        this.conditionals = conditionals == null ? new ConditionalParser(scanner, sibling, globalAttributes, warning) : conditionals;
        this.includeParser = includeParser == null ? new IncludeParser(scanner, sibling, optionParser, includes,
                this.conditionals, globalAttributes, warning, true, null) : includeParser;
        this.scanner = scanner;
        this.sibling = sibling;
        this.optionParser = optionParser;
        this.includes = includes;
        this.globalAttributes = globalAttributes;
        this.warning = warning;
    }

    private Map<String, String> bindLexical(final Map<String, String> options) {
        // Empty typed maps can still own provenance; only entries-only maps share the owner snapshot.
        return options.isEmpty() && !(options instanceof ParsingOptions) && !(options instanceof AttributeEnvironment) ?
                emptyLexicalOptions : ParsingOptions.bindLexical(options, lexicalOwner);
    }

    /** Lexical family production retained by ordinary paragraphs; no facade or source scope is captured. */
    public List<Element> parseRetainedFamily(final InlineSource source, final Family family, final Map<String, String> attributes) {
        if (family != Family.QUOTES && family != Family.MACROS) {
            throw new IllegalArgumentException("Not an inline grammar family: " + family);
        }
        // The same native inert alphabet as ordinary production needs neither a Session
        // nor its origin BitSet. Even empty opaque edges must stay on the full path.
        if (!registry.hasInline() && scanner.getClass() == TextScanner.class &&
                sibling.getClass() == ParserSibling.class && source.opaqueRanges().isEmpty() &&
                !source.text().isEmpty() && isInertAsciiText(source.text())) {
            return Collections.singletonList(new Text(List.of(), source.text(), Map.of()));
        }
        return new Session(new ParsingContext(null, null, null, null, attributes, false, retainedBroadMacros, source.text(), null, null, null, false), new Selection(false, Set.of(family)),
                PassthroughPolicy.LITERAL, source, retainedBroadMacros).parse();
    }

    public List<Element> parse(final ParsingContext context) {
        return parseNormal(context);
    }

    public List<Element> parseNormal(final ParsingContext context) {
        return parseNormal(context, NORMAL_FAMILIES);
    }

    /** Internal normal-block entry point; only normal and normal minus macros are supported. */
    public List<Element> parseNormal(final ParsingContext context, final Set<Family> families) {
        return InlineReplacementStage.finish(parseNormalStaged(context, families), false);
    }

    /** Produce the public model without moving attributes ahead of physical quotes. */
    public List<Element> produceNormal(final ParsingContext context, final List<Family> families) {
        // An implicit index term can consume a quote edge in its raw field. Coordinate its
        // ordinary model production too, without forcing retained execution in either writer.
        final boolean indexTerm = families.contains(Family.MACROS) && context.line().contains("((");
        // A shorthand label must pass through QUOTES before MACROS, even in running text.
        final boolean referenceLabel = families.contains(Family.MACROS) && hasReferenceLabel(context.line());
        if (!hasKnownReference(context) && !referenceLabel && !indexTerm && !hasNativeDollarPair(context, families) &&
                !(families.contains(Family.MACROS) && hasNativeFields(context.line()))) {
            if (families.equals(NORMAL_ORDER)) {
                return parseNormalStaged(context, NORMAL_FAMILIES);
            }
            if (families.equals(MINUS_MACROS_ORDER)) {
                return parseNormalStaged(context, MINUS_MACROS_FAMILIES);
            }
        }
        final var program = new NormalSubstitutionProgram(context.line(), context.attributes(), globalAttributes,
                families, scanner, lexicalOwner, false, Map.of());
        return model(program.produce(new Production(context, families)), new int[1], context);
    }

    /** Scoped ordinary-model production on this owner, never retained by deferred options. */
    public final class Production {
        private final ParsingContext context;
        private final List<Family> families;

        private Production(final ParsingContext context, final List<Family> families) {
            this.context = context;
            this.families = List.copyOf(families);
        }

        /** Original-pass diagnostics belong to this ordinary parse, not retained execution. */
        public void warning(final String message) {
            warning.accept(message);
        }

        /** Preserve ordinary ATTRIBUTES callbacks and QUOTES-disabled late-value families. */
        public List<Element> parse(final InlineSource source, final Family family, final Map<String, String> attributes) {
            return new Session(
                    family == Family.ATTRIBUTES ? context.withLine(context.document(), context.reader(), source.text(), context.resolver(), context.includes(),
                            attributes, context.complex()) : context.lexicalValue(source.text(), attributes),
                    new Selection(family == Family.ATTRIBUTES, family == Family.ATTRIBUTES ? Set.copyOf(families) : Set.of(family)), PassthroughPolicy.LITERAL,
                    source, context.broad(), family == Family.MACROS, false,
                    family == Family.QUOTES && families.indexOf(Family.SPECIAL_CHARACTERS) >= 0 &&
                            families.indexOf(Family.SPECIAL_CHARACTERS) < families.indexOf(Family.QUOTES)).parse();
        }

        /** Probe native bracket bounds without invoking inline extensions or producing model nodes. */
        public BitSet linkLabels(final InlineSource source, final Map<String, String> attributes) {
            final var line = source.text();
            final var labels = new BitSet();
            if (!line.contains("[") || !(line.contains("link:") || line.contains(MAILTO) ||
                    Arrays.stream(LINK_SCHEMES).anyMatch(line::contains))) {
                return labels;
            }
            final var session = new Session(context.lexicalValue(line, attributes),
                    new Selection(false, Set.of(Family.MACROS)), PassthroughPolicy.LITERAL, source);
            int start = 0;
            for (int open = line.indexOf('['); open >= 0; open = line.indexOf('[', open + 1)) {
                if (session.protectedIndices.get(open) || scanner.isEscaped(line, open)) {
                    continue;
                }
                final int from = session.macroStart(line, start, open, attributes);
                if (from < 0 || scanner.isEscaped(line, from)) {
                    continue;
                }
                final var prefix = line.substring(from, open);
                if (!prefix.startsWith("link:") && !session.isDirectLink(prefix)) {
                    continue;
                }
                final int close = session.macroClose(line, open);
                if (close < 0) {
                    break;
                }
                if (close + 1 == line.length() || !session.isInlineOptionContentMarker(line.charAt(close + 1))) {
                    final int labelStart = open + 1;
                    open = session.linkTextEnd(line, open, close, attributes);
                    labels.set(labelStart, open);
                    start = open + 1;
                }
            }
            return labels;
        }
    }

    private boolean hasReferenceLabel(final String line) {
        int from = line.indexOf("<<");
        while (from >= 0) {
            final int end = line.indexOf(">>", from + 2);
            if (end < 0) {
                return false;
            }
            if (from + 2 < end && line.charAt(from + 2) != ',') {
                for (int i = from + 3; i < end; i++) {
                    if (line.charAt(i) == ',') {
                        return true;
                    }
                }
            }
            from = line.indexOf("<<", end + 2);
        }
        return false;
    }

    private boolean hasKnownReference(final ParsingContext context) {
        int next = 0;
        TextScanner.AttributeReference reference;
        while ((reference = scanner.nextAttributeReference(context.line(), next)) != null) {
            next = reference.end();
            final int start = context.line().lastIndexOf('{', next - 1);
            final var name = context.line().substring(start + 1, next - 1);
            if (!scanner.isEscaped(context.line(), start) && !name.endsWith("\\") &&
                    (context.attributes().containsKey(name) || !AttributeEnvironment.isExplicitlyUnset(context.attributes(), name) && globalAttributes.containsKey(name))) {
                return true;
            }
        }
        return false;
    }

    private List<Element> model(final List<NormalSubstitutionProgram.Event> events, final int[] cursor,
                                final ParsingContext context) {
        return model(events, cursor, context, null);
    }

    private List<Element> model(final List<NormalSubstitutionProgram.Event> events, final int[] cursor,
                                final ParsingContext context, final NormalSubstitutionProgram.Event opening) {
        final var elements = new ArrayList<Element>();
        while (cursor[0] < events.size()) {
            final var event = events.get(cursor[0]++);
            if (event instanceof NormalSubstitutionProgram.Source text) {
                elements.add(new Text(List.of(), text.value(), Map.of()));
            } else if (event instanceof NormalSubstitutionProgram.Slot slot) {
                final var macro = slot.macro();
                elements.add(new Macro(macro.name(), macro.label(), bindLexical(new Session(context,
                        NORMAL_SELECTION, PassthroughPolicy.LITERAL)
                        .passOptions(macro.label(), macro.options())), macro.inline()));
            } else if (event instanceof NormalSubstitutionProgram.Edge edge) {
                if (!edge.start()) {
                    if (opening instanceof NormalSubstitutionProgram.Edge) {
                        break;
                    }
                    if (opening != null) {
                        cursor[0]--;
                        break;
                    }
                    continue;
                }
                final var children = model(events, cursor, context, edge);
                // A pass child owns its substitutions; flattening it loses raw vs specialcharacters protection.
                if (edge.code() && children.stream().allMatch(child -> child instanceof Text text && text.style().isEmpty() && text.options().isEmpty() ||
                        child instanceof Attribute)) {
                    final var value = new StringBuilder();
                    children.forEach(child -> value.append(child instanceof Text text ? InlineReplacements.apply(text.value(), false, false) :
                            '{' + ((Attribute) child).attribute() + '}'));
                    elements.add(new Code(value.toString(), bindLexical(edge.options()), true, List.of()));
                } else if (edge.code()) {
                    final var options = new HashMap<>(edge.options());
                    options.put(InlineSource.QUOTED_CODE, "true");
                    elements.add(new Paragraph(children, options));
                } else if (children.size() == 1 && children.get(0) instanceof Text text) {
                    final var styles = new ArrayList<>(edge.styles());
                    styles.addAll(text.style());
                    elements.add(new Text(styles, text.value(), ParsingOptions.merge(text.options(), edge.options())));
                } else {
                    final var options = new HashMap<>(edge.options());
                    edge.styles().forEach(style -> options.put(style.name(), ""));
                    elements.add(new Paragraph(children, options));
                }
            } else if (event instanceof NormalSubstitutionProgram.LinkEdge edge) {
                if (!edge.start()) {
                    if (opening instanceof NormalSubstitutionProgram.LinkEdge) {
                        break;
                    }
                    if (opening != null) {
                        cursor[0]--;
                        break;
                    }
                    continue;
                }
                final var children = model(events, cursor, context, edge);
                final var link = edge.link();
                final Element label;
                if (children.size() == 1 && children.get(0) instanceof Text text && link.label() instanceof Text original) {
                    label = new Text(text.style(), text.value(), link.options().containsKey("") ?
                            ParsingOptions.merge(original.options(), link.options()) : original.options());
                } else {
                    label = children.size() == 1 ? children.get(0) : new Paragraph(children, NOWRAP);
                }
                elements.add(new Link(link.url(), label, link.options()));
            } else if (event instanceof NormalSubstitutionProgram.Leaf leaf) {
                if (leaf.element() instanceof Macro macro && ParsingOptions.inlineField(macro.options()) != null) {
                    final var field = ParsingOptions.inlineField(macro.options());
                    final var children = InlineReplacementStage.finish(model(field.events(), new int[1], context), false);
                    elements.add(new Macro(macro.name(), macro.label(), ParsingOptions.retainInlineField(macro.options(), field.key(),
                            children.size() == 1 ? children.get(0) : new Paragraph(children, NOWRAP)), macro.inline()));
                } else {
                    if (leaf.element() instanceof Macro macro && ("image".equals(macro.name()) || "icon".equals(macro.name())) &&
                            ParsingOptions.optionList(macro.options()) != null) {
                        final var list = ParsingOptions.optionList(macro.options());
                        final var channels = new LinkedHashMap<String, ParsingOptions.OptionChannel>();
                        list.channels().forEach((key, channel) -> {
                            final var children = InlineReplacementStage.finish(model(channel.events(), new int[1], context), false);
                            channels.put(key, new ParsingOptions.OptionChannel(channel.source(), channel.ordinals(),
                                    new Paragraph(children, NOWRAP), null, channel.positional()));
                        });
                        elements.add(new Macro(macro.name(), macro.label(), ParsingOptions.retainOptionList(macro.options(),
                                new ParsingOptions.OptionList(list.source(), channels, list.program(), list.events())), macro.inline()));
                    } else {
                        elements.add(leaf.element());
                    }
                }
            }
        }
        return elements;
    }

    /** Recognize grammar once, leaving normal replacements to the owning physical-line stage. */
    public List<Element> parseNormalStaged(final ParsingContext context, final Set<Family> families) {
        final var selection = families == NORMAL_FAMILIES ? NORMAL_SELECTION :
                families == MINUS_MACROS_FAMILIES ? MINUS_MACROS_SELECTION : new Selection(true, families);
        requireNormalSelection(selection);
        if (families.contains(Family.MACROS) && (hasNativeDollarPair(context, NORMAL_ORDER) || hasNativeFields(context.line()))) {
            return produceNormal(context, NORMAL_ORDER);
        }
        // This alphabet cannot trigger grammar, attribute expansion, escapes or autolinks.
        // Keep custom scanners/siblings and registrations on the observable session path.
        if (!registry.hasInline() && scanner.getClass() == TextScanner.class &&
                sibling.getClass() == ParserSibling.class && context.line() != null &&
                !context.line().isEmpty() && isInertAsciiText(context.line())) {
            return Collections.singletonList(new Text(List.of(), context.line(), Map.of()));
        }
        return new Session(selection.families().contains(Family.MACROS) ? context : unprotectAttributes(context),
                selection, PassthroughPolicy.LITERAL).parse();
    }

    private boolean hasNativeFields(final String line) {
        if (!(line.contains("kbd:") || line.contains("btn:") || line.contains("menu:") || line.contains("image:") ||
                line.contains("icon:") || line.contains("stem:[") || line.contains("latexmath:[") || line.contains("asciimath:["))) {
            return false;
        }
        // Plain fields need no ordered projection. Keep the original scanner and
        // extension invocation trace when there is no field syntax to coordinate.
        if (line.contains("pass:")) {
            return true;
        }
        for (int i = 0; i < line.length(); i++) {
            if (switch (line.charAt(i)) {
                case '*', '_', '~', '^', '#', '`', '+', '\'', '"', '{', '$' -> true;
                default -> false;
            }) {
                return true;
            }
        }
        return false;
    }

    private boolean hasNativeDollarPair(final ParsingContext context, final List<Family> families) {
        if (lexicalOwner.broad() || !families.contains(Family.MACROS)) {
            return false;
        }
        final int open = context.line().indexOf("$$");
        return open >= 0 && context.line().indexOf("$$", open + 2) >= 0;
    }

    /**
     * A late value is lexical inline content, not another document or early-attribute stage.
     * No block reader, preprocessor, or inherited source-origin ranges apply to these new bytes.
     */
    public List<Element> parseNormalValue(final ParsingContext context, final Selection selection) {
        requireNormalSelection(selection);
        if (selection.families().contains(Family.MACROS)) {
            throw new IllegalArgumentException("Default late values use the owning parser's historical callback");
        }
        return InlineReplacementStage.finish(new Session(context.lexicalValue(context.line(), context.attributes()), selection, PassthroughPolicy.LITERAL).parse(), false);
    }

    private void requireNormalSelection(final Selection selection) {
        if (!selection.normal() || (!selection.families().equals(NORMAL_FAMILIES) &&
                !selection.families().equals(MINUS_MACROS_FAMILIES))) {
            throw new IllegalArgumentException("Not a supported normal grammar selection: " + selection);
        }
    }
    private ParsingContext unprotectAttributes(final ParsingContext context) {
        if (!context.line().contains("{")) {
            return context;
        }
        // Early paragraph attributes deliberately skipped original macro passthroughs.
        // Complete that same attribute stage only in those ranges, before grammar;
        // do not run ordinary text through another expansion or bypass Matcher hooks.
        final var ranges = InlineProtection.attributeProtection(context.line(), scanner);
        if (ranges == null || ranges.isEmpty()) {
            return context;
        }
        final var out = new StringBuilder(context.line().length());
        int copied = 0;
        for (int start = ranges.nextSetBit(0); start >= 0; start = ranges.nextSetBit(copied)) {
            final int end = ranges.nextClearBit(start);
            out.append(context.line(), copied, start).append(sibling.substituteInlineAttributes(
                    context.line().substring(start, end), context.attributes()::get));
            copied = end;
        }
        final var line = out.append(context.line(), copied, context.line().length()).toString();
        return context.withLine(context.document(), context.reader(), line, context.resolver(), context.includes(),
                context.attributes(), context.complex());
    }

    /** Parse one lexical family only, with no source expansion or block callbacks. */
    public List<Element> parseFamily(final ParsingContext context, final Family family, final PassthroughPolicy passthroughs) {
        if (context.sourceCapable()) {
            throw new IllegalArgumentException("Family grammar requires a lexical scope");
        }
        if (family != Family.QUOTES && family != Family.MACROS) {
            throw new IllegalArgumentException("Not an inline grammar family: " + family);
        }
        return new Session(context, new Selection(false, Set.of(family)), passthroughs).parse();
    }

    public List<Element> parseFamily(final ParsingContext context, final Family family, final InlineSource origins) {
        if (context.sourceCapable()) {
            throw new IllegalArgumentException("Family grammar requires a lexical scope");
        }
        if (family != Family.QUOTES && family != Family.MACROS) {
            throw new IllegalArgumentException("Not an inline grammar family: " + family);
        }
        if (!context.line().equals(origins.text())) {
            throw new IllegalArgumentException("Origin text must match the inline context");
        }
        return new Session(context, new Selection(false, Set.of(family)), PassthroughPolicy.LITERAL, origins).parse();
    }

    // Removing macros must not turn normal escapes, replacements or attributes into a leaf stage.
    public record Selection(boolean normal, Set<Family> families) {
        public Selection {
            families = Set.copyOf(families);
        }
    }

    // Only the native dispatch default is skipped; text production still sees the full range.
    private static int nextInlineCandidate(final String line, final int from) {
        for (int offset = from; offset < line.length(); offset++) {
            switch (line.charAt(offset)) {
                case '(', '\\', '{', '*', '_', '~', '^', '$', '!', '[', '+', '"', '\'', '#', '`', '<', ':' -> {
                    return offset;
                }
                default -> {
                    // No native token or scanner hook at this position.
                }
            }
        }
        return line.length();
    }

    // Strict subset of nextInlineCandidate's default, with no flushText URL/email/anchor producer.
    // This proves only child classification; codeSpanText still owns the raw Code value.
    private static boolean isInertAsciiText(final String content) {
        for (int offset = 0; offset < content.length(); offset++) {
            final char character = content.charAt(offset);
            if (character >= 'a' && character <= 'z' || character >= 'A' && character <= 'Z' ||
                    character >= '0' && character <= '9' || character == ' ' || character == '\t' ||
                    character == '.' || character == '/' || character == '-') {
                if (character == 'w' && content.startsWith("www.", offset)) {
                    return false;
                }
            } else {
                return false;
            }
        }
        return true;
    }

    private final class Session {
        private final ParsingContext context;
        private final Selection selection;
        private final PassthroughPolicy passthroughs;
        private final BitSet protectedIndices;
        private final InlineSource origins;
        private final boolean genericMacros;
        private final boolean ordinaryProjection;
// One cursor per invocation, shared only by its private token roles. Recursive
// labels/code create their own Session; no token result allocation is needed.
private final List<Element> elements = new ArrayList<>();
private int position;
private int start;
private int opaqueIndex;
private boolean inMacro;
private final boolean inlineExtensions = registry.hasInline();
private final boolean quotes;
private final boolean macros;
private final boolean attributes;
private int reservedHeadEnd;
        private int nextVisibleIndexTermEnd = -2;
        private int nextHiddenIndexTermEnd = -2;
        private int singleCodeQuoteAbsentFrom = Integer.MAX_VALUE;
        private int doubleCodeQuoteAbsentFrom = Integer.MAX_VALUE;
        private TextScanner.PassthroughMatcher escapedPassthroughMatcher;
        private Matcher nativeMacroMatcher;
        private final boolean codeContent;
        private final boolean specialCharacterBoundaries;

        private Session(final ParsingContext context, final Selection selection, final PassthroughPolicy passthroughs) {
            this(context, selection, passthroughs, null);
        }

        private Session(final ParsingContext context, final Selection selection, final PassthroughPolicy passthroughs,
                        final InlineSource origins) {
            this(context, selection, passthroughs, origins, context.broad());
        }

        private Session(final ParsingContext context, final Selection selection, final PassthroughPolicy passthroughs,
                        final InlineSource origins, final boolean genericMacros) {
            this(context, selection, passthroughs, origins, genericMacros, false);
        }

        private Session(final ParsingContext context, final Selection selection, final PassthroughPolicy passthroughs,
                        final InlineSource origins, final boolean genericMacros, final boolean ordinaryProjection) {
            this(context, selection, passthroughs, origins, genericMacros, ordinaryProjection, false);
        }

        private Session(final ParsingContext context, final Selection selection, final PassthroughPolicy passthroughs,
                        final InlineSource origins, final boolean genericMacros, final boolean ordinaryProjection,
                        final boolean codeContent) {
            this(context, selection, passthroughs, origins, genericMacros, ordinaryProjection, codeContent,
                    selection.normal() && origins == null && selection.families().contains(Family.SPECIAL_CHARACTERS));
        }

        private Session(final ParsingContext context, final Selection selection, final PassthroughPolicy passthroughs,
                        final InlineSource origins, final boolean genericMacros, final boolean ordinaryProjection,
                        final boolean codeContent, final boolean specialCharacterBoundaries) {
            this.specialCharacterBoundaries = specialCharacterBoundaries;
            this.codeContent = codeContent;
            this.ordinaryProjection = ordinaryProjection;
            this.genericMacros = genericMacros;
            this.origins = origins;
            this.context = context;
            this.selection = selection;
            this.quotes = selection.families().contains(Family.QUOTES);
            this.macros = selection.families().contains(Family.MACROS);
            this.attributes = selection.families().contains(Family.ATTRIBUTES);
            this.passthroughs = passthroughs;
            this.protectedIndices = origins != null || passthroughs == PassthroughPolicy.EXTRACT ? new BitSet() :
                    selection.normal() && selection.families().contains(Family.MACROS) ?
                            InlineProtection.attributeProtection(context.line(), scanner) : null;
            if (origins != null) {
                origins.opaqueRanges().forEach(range -> protectedIndices.set(range.start(), range.end()));
            }
            if (passthroughs == PassthroughPolicy.EXTRACT) {
                final var matcher = scanner.passthroughMatcher(context.line());
                for (int i = 0; i < context.line().length(); i++) {
                    if (context.line().charAt(i) != '+') {
                        continue;
                    }
                    final var span = matcher.at(i, context.line().length());
                    if (span != null) {
                        protectedIndices.set(i, span.end());
                        i = span.end() - 1;
                    }
                }
            }
        }

        private int quoteIndexOf(final String line, final String marker, final int from) {
            int next = line.indexOf(marker, from);
            while (next >= 0 && protectedIndices != null && protectedIndices.get(next)) {
                next = line.indexOf(marker, protectedIndices.nextClearBit(next));
            }
            return next;
        }

        private int constrainedEnd(final String line, final int open, final char marker) {
            if (open > 0 && quoteBoundaryCharacter(line, open - 1) != line.charAt(open - 1)) {
                return -1;
            }
            // Custom scanners retain their existing three-argument quote policy, including opaque input.
            int end = scanner.getClass() != TextScanner.class || protectedIndices == null || protectedIndices.isEmpty() ?
                    scanner.constrainedEnd(line, open, marker) :
                    scanner.constrainedEnd(line, open, marker, offset -> quoteWordCharacter(line, offset));
            if (open + 1 >= line.length() || Character.isWhitespace(line.charAt(open + 1))) {
                return -1;
            }
            for (; end >= 0;
                 end = quoteIndexOf(line, String.valueOf(marker), end + 1)) {
                if ((protectedIndices == null || !protectedIndices.get(end)) &&
                        !Character.isWhitespace(line.charAt(end - 1)) &&
                        (end + 1 == line.length() || !quoteWordCharacter(line, end + 1))) {
                    return end;
                }
            }
            return -1;
        }

        private boolean quoteWordCharacter(final String line, final int offset) {
            return (protectedIndices == null || !protectedIndices.get(offset)) && scanner.isWordCharacter(line.charAt(offset));
        }

        private char quoteBoundaryCharacter(final String line, final int offset) {
            final char character = line.charAt(offset);
            // Ordinary model production keeps authored bytes, but QUOTES follows SPECIAL_CHARACTERS.
            // Each encoded character ends in ';', which cannot open a constrained quote.
            // Retained/selected grammar already consumes its actual stage text instead.
            return specialCharacterBoundaries && (character == '<' || character == '>' || character == '&') ? ';' : character;
        }

        private int scriptEnd(final String line, final int open, final char marker) {
            final int end = unconstrainedEnd(line, open, marker);
            if (end < 0) {
                return -1;
            }
            for (int i = open + 1; i < end; i++) {
                if (Character.isWhitespace(line.charAt(i))) {
                    return -1;
                }
            }
            return end;
        }

        private int unconstrainedEnd(final String line, final int open, final char marker) {
            if (protectedIndices == null) {
                return scanner.unconstrainedEnd(line, open, marker);
            }
            return unconstrainedEnd(line, open, String.valueOf(marker), open + 1);
        }

        private int unconstrainedEnd(final String line, final int open, final String marker, final int from) {
            int end = scanner.unconstrainedEnd(line, open, marker, from);
            if (end < 0 || protectedIndices == null || !protectedIndices.get(end)) {
                return end;
            }
            for (end = quoteIndexOf(line, marker, end + 1); end >= 0; end = quoteIndexOf(line, marker, end + 1)) {
                if (!Character.isWhitespace(line.charAt(end - 1))) {
                    return end;
                }
            }
            return -1;
        }

        private boolean selects(final Family requested) {
            return switch (requested) {
                case QUOTES -> quotes;
                case MACROS -> macros;
                case ATTRIBUTES -> attributes;
                default -> selection.families().contains(requested);
            };
        }

// A token returns true only for the old loop-continue cases, where AFTER must
// not run. Otherwise the cursor/start/output checks retain native precedence.
private List<Element> parse() {
            final var line = context.line();
            final var currentAttributes = context.attributes();
            for (position = 0; position < line.length(); position++) {
                // Extensions observe ordinary positions too; origin maps can contain empty edges.
                if (!inlineExtensions && origins == null && !inMacro) {
                    position = nextInlineCandidate(line, position);
                    if (position == line.length()) {
                        break;
                    }
                }
                if (origins != null) {
                    while (opaqueIndex < origins.opaqueRanges().size() && origins.opaqueRanges().get(opaqueIndex).end() <= position &&
                            origins.opaqueRanges().get(opaqueIndex).start() < position) {
                        opaqueIndex++;
                    }
                    while (opaqueIndex < origins.opaqueRanges().size() && origins.opaqueRanges().get(opaqueIndex).start() == position &&
                            origins.opaqueRanges().get(opaqueIndex).end() == position) {
                        if (start < position) {
                            flushText(elements, line.substring(start, position), start);
                        }
                        elements.add(new Text(List.of(), "", Map.of(InlineSource.OPAQUE_SIGNS, "0")));
                        start = position;
                        opaqueIndex++;
                    }
                    if (opaqueIndex < origins.opaqueRanges().size()) {
                        final var range = origins.opaqueRanges().get(opaqueIndex);
                        if (range.start() == position) {
                            if (start < position) {
                                flushText(elements, line.substring(start, position), start);
                            }
                            elements.add(new Text(List.of(), line.substring(position, range.end()),
                                    Map.of(InlineSource.OPAQUE_SIGNS, Integer.toString(range.signs()))));
                            start = range.end();
                            position = start - 1;
                            continue;
                        }
                    }
                }
                var before = inMacro || !inlineExtensions ? null : extension(position, Precedence.BEFORE_BUILTINS);
                if (before == null && !inMacro && inlineExtensions && genericMacros && macros) {
                    final int bracket = line.indexOf('[', position);
                    if (bracket >= 0 && !nativeMacroAt(position, bracket) &&
                            macroStart(line, position, bracket, currentAttributes) == position) {
                        before = extension(position, Precedence.AFTER_BUILTINS);
                    }
                }
                if (before != null) {
                    if (start < position) {
                        flushText(elements, line.substring(start, position), start);
                    }
                    elements.addAll(before.elements());
                    position += before.consumed() - 1;
                    start = position + 1;
                    continue;
                }
                final int builtinOffset = position;
                final int builtinStart = start;
                final int builtinElements = elements.size();
                final char c = line.charAt(position);
                if (inMacro && c != '[') {
                    continue;
                }

                final boolean quoteToken = c == '*' || c == '_' || c == '~' || c == '^' || c == '#' || c == '`' || c == '\'' || c == '"';
                final boolean disabledBuiltin = (quoteToken && !quotes) ||
                        (!macros && (c == ':' || c == '<' || c == '$' || c == '!' ||
                                (c == '+' && passthroughs == PassthroughPolicy.LITERAL))) ||
                        (!selection.normal() && (c == '{' || c == '$' || c == '!')) ||
                        (c == '{' && !attributes);
                // A disabled native family has no match to take precedence over AFTER.
                final boolean skipAfter = !disabledBuiltin && switch (c) {
                    case '(' -> indexTerm();
                    case '\\' -> escape();
                    case '{' -> attributeReference();
                    case '*', '_' -> emphasis(c);
                    case '~' -> subscript();
                    case '^' -> superscript();
                    case '$' -> math();
                    case '!' -> markdownImage();
                    case '[' -> bracket();
                    case '+' -> passthrough();
                    case '"', '\'' -> smartQuote(c);
                    case '#' -> mark();
                    case '`' -> code();
                    case '<' -> reference();
                    case ':' -> {
                        inMacro = position > 0 && scanner.isMacroNameChar(line.charAt(position - 1)) && scanner.isMacroTarget(line, position + 1);
                        yield false;
                    }
                    default -> false;
                };
                if (skipAfter) {
                    continue;
                }
                if (inlineExtensions && position == builtinOffset
                        && start == builtinStart
                        && elements.size() == builtinElements
                        && !inMacro) {
                    final var after = extension(position, Precedence.AFTER_BUILTINS);
                    if (after != null) {
                        if (start < position) {
                            flushText(elements, line.substring(start, position), start);
                        }
                        elements.addAll(after.elements());
                        position += after.consumed() - 1;
                        start = position + 1;
                    }
                }
            }
            if (start < line.length()) {
                flushText(elements, line.substring(start), start);
            }
            if (origins != null) {
                for (final var range : origins.opaqueRanges()) {
                    if (range.start() == line.length() && range.end() == line.length()) {
                        elements.add(new Text(List.of(), "", Map.of(InlineSource.OPAQUE_SIGNS, "0")));
                    }
                }
            }
            final var result = concatenateTexts(elements);
            for (int index = 0; index < result.size(); index++) {
                if (result.get(index) instanceof Macro macro) {
                    result.set(index, new Macro(macro.name(), macro.label(),
                            bindLexical(macro.options()), macro.inline()));
                }
            }
            // The merged list is invocation-owned and never escapes except through this view.
            return switch (result.size()) {
                case 0 -> List.of();
                case 1 -> Collections.singletonList(result.get(0));
                default -> Collections.unmodifiableList(result);
            };
        }

        private boolean indexTerm() {
            final var line = context.line();
            final var currentAttributes = context.attributes();
            if (!macros || !line.startsWith("((", position) || edgeWithin(position, position + 2)) {
                return false;
            }
            final boolean hidden = line.startsWith("(((", position) && !edgeWithin(position, position + 3);
            final int contentStart = position + (hidden ? 3 : 2);
            final var closing = hidden ? ")))" : "))";
            final int end = indexTermEnd(line, contentStart, hidden);
            if (end <= contentStart) {
                return false;
            }
            final boolean escaped = scanner.isEscaped(line, position);
            if (start < position) {
                flushText(elements, line.substring(start, escaped ? position - 1 : position), start);
            }
            if (escaped && hidden) {
                // Ruby's escape protects the first parenthesis, not the inner visible term.
                flushText(elements, "(", position);
                start = position + 1;
                return false;
            }
            if (escaped) {
                flushText(elements, line.substring(position, end + closing.length()), position);
            } else if (origins != null && origins.opaqueRanges().stream().anyMatch(
                    range -> range.start() >= contentStart && range.start() <= end)) {
                // Implicit index terms have a raw visible field, not an attribute list.
                // Keep formatting edges/pass identities consumed by that field in order;
                // projecting only its String would silently discard the owning code edge.
                final var raw = line.substring(contentStart, end);
                final var children = new Session(context.lexicalValue(raw, currentAttributes),
                        new Selection(false, Set.of()), PassthroughPolicy.LITERAL,
                        origins.slice(contentStart, end)).parse();
                elements.add(new Paragraph(hidden ? children.stream().filter(child ->
                        child instanceof Text t && t.options().containsKey(InlineSource.OPAQUE_SIGNS)).toList() : children, Map.of()));
            } else {
                final var name = hidden ? "indexterm" : "indexterm2";
                elements.add(new Macro(name, "", optionParser.parseMacroOptions(
                        name + ":", line.substring(contentStart, end), false), true));
            }
            position = end + closing.length() - 1;
            start = position + 1;
            return false;
        }

        private boolean escape() {
            final var line = context.line();
            final int replacementEnd = selection.normal() ? InlineReplacements.escapedEnd(line, position) : -1;
            if (replacementEnd > position) {
                position = replacementEnd - 1;
                return false;
            }
            final char next = position + 1 < line.length() ? line.charAt(position + 1) : 0;
            if (next == '+' && macros) {
                if (escapedPassthroughMatcher == null) {
                    // Same offsets and scanner hooks, but allow a probe at the escaped opener.
                    escapedPassthroughMatcher = scanner.passthroughMatcher(line.replace("\\+", " +"));
                }
                final var span = escapedPassthroughMatcher.at(position + 1, line.length());
                if (span != null) {
                    flushText(elements, line.substring(start, position), start);
                    flushText(elements, line.substring(position + 1, span.end()), position + 1);
                    position = span.end() - 1;
                    start = span.end();
                    return false;
                }
            }
            final boolean quoteEscape = quotes && escapedQuote(line, position + 1, next);
            final boolean attributeEscape = selection.normal() && next == '{';
            // Macro escapes are recognized at their macro boundary, not by stripping arbitrary backslashes.
            if (!quoteEscape && !attributeEscape) {
                return true;
            }
            if (start != position) {
                flushText(elements, line.substring(start, position), start);
            }
            position++;
            start = position;
            return false;
        }

        private boolean attributeReference() {
            final var line = context.line();
            final int end = line.indexOf('}', position + 1);
            if (end > 0) {
                final var attributeName = line.substring(position + 1, end);
                if (!attributeName.contains("{") && attributeName.endsWith("\\")) {
                    flushText(elements, line.substring(start, position), start);
                    elements.add(new Text(List.of(), '{' + attributeName.substring(0, attributeName.length() - 1) + '}', Map.of()));
                    position = end;
                    start = end + 1;
                    return false;
                }
                // nested braces ({{name}}, {{{name}}}) are not a single attribute reference: an attribute name
                // never holds a '{', so keep this '{' as literal text and let the inner reference be tokenized
                // on next pass - as asciidoctor which resolves one brace at a time
                if (attributeName.indexOf('{') < 0) {
                    if (start != position) {
                        flushText(elements, line.substring(start, position), start);
                    }
                    // Explicit document/global values have already passed through early attributes.
                    // Intrinsics are replacement text: a generated plus must never open a new span.
                    final var intrinsic = InlineIntrinsicAttributes.value(attributeName);
                    elements.add(intrinsic == null ?
                            lazyAttribute(context, attributeName, Set.of(attributeName), selection) :
                            new Macro("pass", intrinsic, Map.of(), true));
                    position = end;
                    start = end + 1;
                }
            }
            return false;
        }

        private boolean emphasis(final char c) {
            final var enclosingDocument = context.document();
            final var line = context.line();
            final var resolver = context.resolver();
            final var includeState = context.includes();
            final var currentAttributes = context.attributes();
            final var style = c == '*' ? BOLD : ITALIC;
            if (line.length() > position + 1 && line.charAt(position + 1) == c &&
                    quoteIndexOf(line, c == '*' ? "**" : "__", position + 2) >= 0) {
                final int end = quoteIndexOf(line, c == '*' ? "**" : "__", position + 2);
                if (end > 0) {
                    final var options = flushTextBeforeMark(elements, line, start, position);
                    addTextElements(enclosingDocument, line, position + 1, end, elements, style, options, resolver, includeState, currentAttributes);
                    position = end + 1;
                    start = end + 2;
                }
            } else {
                int end = constrainedEnd(line, position, c);
                // A constrained quote has a nonempty payload. If the double pair did
                // not match, *** can still quote the middle star, as in Ruby's second pass.
                if (end == position + 1) {
                    end = quoteIndexOf(line, String.valueOf(c), position + 2);
                    while (end >= 0 && (Character.isWhitespace(line.charAt(end - 1)) ||
                            end + 1 < line.length() && scanner.isWordCharacter(line.charAt(end + 1)))) {
                        end = quoteIndexOf(line, String.valueOf(c), end + 1);
                    }
                }
                if (end > 0) {
                    final var options = flushTextBeforeMark(elements, line, start, position);
                    addTextElements(enclosingDocument, line, position, end, elements, style, options, resolver, includeState, currentAttributes);
                    position = end;
                    start = end + 1;
                }
            }
            return false;
        }

        private boolean subscript() {
            final var enclosingDocument = context.document();
            final var line = context.line();
            final var resolver = context.resolver();
            final var includeState = context.includes();
            final var currentAttributes = context.attributes();
            if (!context.broad() && ((position + 1 < line.length() && line.charAt(position + 1) == '~') || (position > 0 && line.charAt(position - 1) == '~'))) {
                return false;
            }
            if (context.broad() && line.length() > position + 1 && line.charAt(position + 1) == '~') { // ~~strikethrough~~ (Markdown)
                final int end = unconstrainedEnd(line, position, "~~", position + 2);
                if (end > 0) {
                    final var options = flushTextBeforeMark(elements, line, start, position);
                    addTextElements(enclosingDocument, line, position + 1, end, elements, STRIKETHROUGH, options, resolver, includeState, currentAttributes);
                    position = end + 1;
                    start = end + 2;
                }
            } else {
                final int end = scriptEnd(line, position, '~');
                if (end > 0) {
                    final var options = flushTextBeforeMark(elements, line, start, position);
                    addTextElements(enclosingDocument, line, position, end, elements, SUB, options, resolver, includeState, currentAttributes);
                    position = end;
                    start = end + 1;
                }
            }
            return false;
        }

        private boolean superscript() {
            final var enclosingDocument = context.document();
            final var line = context.line();
            final var resolver = context.resolver();
            final var includeState = context.includes();
            final var currentAttributes = context.attributes();
            final int end = scriptEnd(line, position, '^');
            if (end > 0) {
                final var options = flushTextBeforeMark(elements, line, start, position);
                addTextElements(enclosingDocument, line, position, end, elements, SUP, options, resolver, includeState, currentAttributes);
                position = end;
                start = end + 1;
            }
            return false;
        }

        private boolean math() {
            final var line = context.line();
            if (!context.broad() || codeContent) {
                return false;
            }
            if (line.length() > position + 1 && line.charAt(position + 1) == '$') {
                final int end = line.indexOf("$$", position + 2);
                if (end > 0) {
                    if (start != position) {
                        flushText(elements, line.substring(start, position), start);
                    }
                    elements.add(new Macro("stem", line.substring(position + 2, end), Map.of(), true));
                    position = end + 1;
                    start = end + 2;
                }
            } else {
                final int end = line.indexOf('$', position + 1);
                if (end > 0) {
                    if (start != position) {
                        flushText(elements, line.substring(start, position), start);
                    }
                    elements.add(new Macro("stem", line.substring(position + 1, end), Map.of(), true));
                    position = end;
                    start = end + 1;
                }
            }
            return false;
        }

        private boolean markdownImage() {
            final var line = context.line();
            if (context.broad() && line.length() > position + 1 && line.charAt(position + 1) == '[') { // ![alt](url) Markdown image
                final int closeBracket = line.indexOf("](", position + 2);
                if (closeBracket > 0) {
                    final int closeParen = line.indexOf(')', closeBracket + 2);
                    if (closeParen > 0) {
                        final var alt = line.substring(position + 2, closeBracket);
                        final var url = line.substring(closeBracket + 2, closeParen);
                        if (start != position) {
                            flushText(elements, line.substring(start, position), start);
                        }
                        elements.add(new Macro("image", url, Map.of("", alt), true));
                        position = closeParen;
                        start = closeParen + 1;
                    }
                }
            }
            return false;
        }

        private boolean bibliographyAnchor() {
            final var line = context.line();
            // Check for [[[ref]]] bibliography entry
            if (macros && line.length() > position + 5 && line.charAt(position + 1) == '[' && line.charAt(position + 2) == '[') {
                final int end = line.indexOf("]]]", position + 3);
                if (end > 0) {
                    if (start != position) {
                        flushText(elements, line.substring(start, position), start);
                    }
                    final var ref = line.substring(position + 3, end);
                    final int comma = ref.indexOf(',');
                    final var anchorOptions = comma < 0 ? Map.of("id", ref, "bibliography", "") :
                            Map.of("id", ref.substring(0, comma).strip(), "bibliography", "", "reftext", ref.substring(comma + 1).strip());
                    var retained = ParsingOptions.retainAnchorSyntax(anchorOptions, ParsingOptions.AnchorSyntax.BIBLIOGRAPHY);
                    if (origins != null) {
                        // The scanner has already emitted origins at position. The native match owns
                        // all remaining whole origins before its exclusive end, not just reftext.
                        final var consumed = new ArrayList<InlineSource.OpaqueRange>();
                        while (opaqueIndex < origins.opaqueRanges().size() &&
                                origins.opaqueRanges().get(opaqueIndex).start() < end + 3) {
                            final var range = origins.opaqueRanges().get(opaqueIndex++);
                            if (range.start() < position || range.end() > end + 3) {
                                throw new IllegalArgumentException("Cannot split an opaque anchor field");
                            }
                            consumed.add(new InlineSource.OpaqueRange(range.start() - position, range.end() - position, range.signs()));
                        }
                        int from = comma < 0 ? end : position + 3 + comma + 1;
                        while (from < end && Character.isWhitespace(line.charAt(from))) {
                            from++;
                        }
                        int to = end;
                        while (to > from && Character.isWhitespace(line.charAt(to - 1))) {
                            to--;
                        }
                        retained = ParsingOptions.retainAnchorField(retained, new ParsingOptions.AnchorField(
                                new InlineSource(line.substring(position, end + 3), consumed), from - position, to - position, null, null, null));
                    }
                    elements.add(new Text(List.of(), "", retained));
                    position = end + 2;
                    start = position + 1;
                    return true;
                }
            }
            return false;
        }

        private boolean inlineAnchor() {
            final var line = context.line();
            // Check for an [[id]] or [[id, reftext]] inline anchor followed by text, as asciidoctor does;
            // at the very end of the line it stays the id of the enclosing text, as it was
            if (macros && line.length() > position + 4 && line.charAt(position + 1) == '[' && line.charAt(position + 2) != '[') {
                final int end = line.indexOf("]]", position + 2);
                if (end > 0 && (codeContent || !line.substring(end + "]]".length()).isBlank())) {
                    final var anchor = line.substring(position + 2, end);
                    final int comma = anchor.indexOf(',');
                    final var id = comma < 0 ? anchor : anchor.substring(0, comma);
                    if (scanner.isAnchorId(id)) {
                        if (start != position) {
                            flushText(elements, line.substring(start, position), start);
                        }
                        elements.add(new Text(List.of(), "", Map.of("id", id, "anchor", "")));
                        position = end + 1;
                        start = position + 1;
                        return true;
                    }
                }
            }
            return false;
        }

        private boolean markdownLink() {
            final var line = context.line();
            final var currentAttributes = context.attributes();
            final var supportComplexStructures = context.complex();
            // Check for Markdown link [text](url) first (not preceded by a letter or colon which would indicate a macro, and not nested inside another [])
            if (macros && context.broad() && (position == 0 || !Character.isLetter(line.charAt(position - 1)) && line.charAt(position - 1) != ':') &&
                    line.lastIndexOf('[', position - 1) <= line.lastIndexOf(']', position - 1)) {
                int mdLinkParen = line.indexOf("](", position + 1);
                if (origins != null) {
                    // A slot's closing bracket is not a Markdown label delimiter. Keep looking
                    // for a source delimiter so a real label can still contain that slot.
                    while (mdLinkParen >= 0 && (protectedIndices.get(mdLinkParen) ||
                            protectedIndices.get(mdLinkParen + 1) || edgeWithin(mdLinkParen, mdLinkParen + 2))) {
                        mdLinkParen = line.indexOf("](", mdLinkParen + 1);
                    }
                }
                if (mdLinkParen > 0) {
                    final int closeParen = line.indexOf(')', mdLinkParen + 2);
                    if (closeParen > 0) {
                        final int protectedTarget = origins == null ? -1 : protectedIndices.nextSetBit(mdLinkParen + 2);
                        if ((protectedTarget >= 0 && protectedTarget <= closeParen) || edgeWithin(mdLinkParen, closeParen + 1)) {
                            return false; // a raw URL cannot own opaque slots or formatting edges
                        }
                        final var label = line.substring(position + 1, mdLinkParen);
                        final var url = line.substring(mdLinkParen + 2, closeParen);
                        if (start != position) {
                            flushText(elements, line.substring(start, position), start);
                        }
                        final var linkLabel = unwrap(parseLabel(label, NOWRAP, currentAttributes, supportComplexStructures,
                                origins == null ? null : origins.slice(position + 1, mdLinkParen)));
                        elements.add(new Link(url, linkLabel, Map.of("nowrap", "true")));
                        position = closeParen;
                        start = closeParen + 1;
                        return true;
                    }
                }
            }
            return false;
        }

        private boolean bracket() {
            final var reader = context.reader();
            final var line = context.line();
            final var currentAttributes = context.attributes();
            final var supportComplexStructures = context.complex();
            inMacro = false; // we'll parse it so all good, no more need to escape anything
            if (bibliographyAnchor() || inlineAnchor() || markdownLink()) {
                return false;
            }
            int end = macroClose(line, position);

            if (end > 0 && (end == (line.length() - 1) || !isInlineOptionContentMarker(line.charAt(end + 1)))) { // check it is maybe a link
                final int backward = macros ? macroStart(line, start, position, currentAttributes) : -1;
                var offset = 0;
                if (backward >= 0) { // start by assuming it a link then fallback on a macro
                    var optionsPrefix = line.substring(backward, position);
                    // Complete source directives were consumed by preprocessing. Retained
                    // spellings are prose, so their normal quote/attribute stages still apply.
                    if (optionsPrefix.startsWith("ifdef::") || optionsPrefix.startsWith("ifndef::") ||
                            optionsPrefix.startsWith("ifeval::") || optionsPrefix.startsWith("endif::")) {
                        if (backward == 1 && start == 0 && scanner.isEscaped(line, backward) &&
                                !conditionals.unescapeDirective(line).equals(line)) {
                            start = backward;
                        }
                        return true;
                    }
                    final boolean escaped = scanner.isEscaped(line, backward);
                    if (selection.normal() && context.sourceCapable() && optionsPrefix.startsWith("include:")) {
                        // not an inline macro but a directive, as in asciidoctor: only a whole line is one,
                        // anywhere else it stays text with its backslash, which only goes for an escaped whole line
                        final int lineStart = escaped ? 1 : 0;
                        final var include = backward == lineStart ? includeParser.includeDirective(line.substring(lineStart), context.includes(), context.attributes()) : null;
                        if (include == null || (!escaped && !context.includes().configuration(includes).isIncludeExtension(include.label()))) {
                            // text, with the backslash the escaping case skipped put back
                            flushText(elements, line.substring(escaped && start == backward ? backward - 1 : start, end + 1), escaped && start == backward ? backward - 1 : start);
                        } else {
                            if (escaped) {
                                flushText(elements, line.substring(1).stripTrailing(), 1);
                            } else {
                        elements.addAll(includeParser.include(context, include));
                            }
                            end = line.length() - 1; // the directive runs to the end of the line, its options can hold a ']'
                        }
                        position = end;
                        start = end + 1;
                        return true;
                    }

                    // Ruby's link substitution keeps this backslash inside monospace;
                    // it is not permission to execute other explicitly escaped macros.
                    final boolean literalEscape = escaped && (selection.normal() || origins != null && !optionsPrefix.startsWith("link:")) &&
                            (!codeContent || !optionsPrefix.startsWith("link:"));
                    if (start < backward) {
                        flushText(elements, line.substring(start, literalEscape ? backward - 1 : backward), start);
                    }

                    if (literalEscape) { // the ordinary parser handles source-level macro escapes
                        flushText(elements, line.substring(backward, end + 1), backward);
                        position = end;
                        start = end + 1;
                        return true;
                    }

                    if (optionsPrefix.startsWith("__") && line.substring(end).startsWith("]__")) {
                        optionsPrefix = optionsPrefix.substring(2);
                        offset = 2;
                    }
                    final boolean directLink = isDirectLink(optionsPrefix);
                    // the macros whose text follows asciidoctor's link text rules: link:, xref:, a bare link and mailto:
                    final boolean linkText = directLink || optionsPrefix.startsWith("link:") || optionsPrefix.startsWith("xref:");
                    final boolean nativeOptions = optionsPrefix.startsWith("image:") || optionsPrefix.startsWith("icon:");
                    if (linkText) { // a nested macro, link:url[image:a.png[alt]], keeps its brackets
                        end = linkTextEnd(line, position, end, currentAttributes);
                    }
                    // read after the escaped check, which needs no options, and after the __ strip, so the prefix is the real one
                    if (optionsPrefix.startsWith("footnote:") || optionsPrefix.startsWith("footnoteref:")) {
                        // Ruby expands links before recognizing footnotes. A link's closing
                        // bracket therefore cannot close the containing note. Ordinary
                        // bracketed prose is not a recursively balanced footnote label.
                        end = linkTextEnd(line, position, end, currentAttributes);
                    }
                    final var content = line.substring(position + 1, end);
                    final var fieldOrigins = linkText && !(selection.normal() && quotes && origins == null) ?
                            optionParser.parseMacroFields(optionsPrefix, origins == null ?
                                    InlineSource.literal(content.strip()) : macroContentOrigins(position + 1, end), true) : null;
                    final Map<String, String> options;
                    if (linkText && selection.normal() && quotes && origins == null) {
                        final var prefix = optionsPrefix;
                        final var program = new NormalSubstitutionProgram(line, currentAttributes, globalAttributes,
                                List.of(Family.values()), scanner, lexicalOwner, false, Map.of());
                        int from = position + 1;
                        int to = end;
                        while (from < to && Character.isWhitespace(line.charAt(from))) {
                            from++;
                        }
                        while (to > from && Character.isWhitespace(line.charAt(to - 1))) {
                            to--;
                        }
                        options = program.produceOptions(from, to, source -> bindOptionChannels(linkWindowOptions(
                                optionParser.parseMacroFields(prefix, source, true).options()), currentAttributes, supportComplexStructures),
                                prefix.startsWith("xref:") ? UnaryOperator.identity() : sibling::unescapeAttributeReferences);
                    } else if (nativeOptions && (origins != null || hasNativeFields(line) ||
                            content.contains("title=") || content.contains("link="))) {
                        final var prefix = optionsPrefix;
                        if (selection.normal() && quotes && origins == null) {
                            final var program = new NormalSubstitutionProgram(line, currentAttributes, globalAttributes,
                                    List.of(Family.values()), scanner, lexicalOwner, false, Map.of());
                            options = program.produceOptions(position + 1, end, source -> bindOptionChannels(
                                    NativeMacroOptions.retain(InlineMacroContent.options(prefix, source.text(), currentAttributes,
                                            globalAttributes, optionParser), source, scanner), currentAttributes, supportComplexStructures));
                        } else {
                            final var source = origins == null ? InlineSource.literal(content) : origins.slice(position + 1, end);
                            options = bindOptionChannels(NativeMacroOptions.retain(InlineMacroContent.options(prefix, content,
                                    currentAttributes, globalAttributes, optionParser), source, scanner), currentAttributes, supportComplexStructures);
                        }
                    } else {
                        options = linkText ? bindOptionChannels(linkWindowOptions(fieldOrigins.options()),
                                currentAttributes, supportComplexStructures) :
                                InlineMacroContent.options(optionsPrefix, content, currentAttributes, globalAttributes, optionParser);
                    }

                    final int macroMarker = optionsPrefix.indexOf(":");
                    if (macroMarker > 0 && !directLink) {
                        final boolean inlined = optionsPrefix.length() <= macroMarker + 1 || optionsPrefix.charAt(macroMarker + 1) != ':';
                        final var type = optionsPrefix.substring(0, macroMarker);
                        // Passes belong to original-source extraction, not macro recognition.
                        // A preceding attributes invocation cannot manufacture a new pass slot.
                        if ("pass".equals(type) && !selection.normal() && passthroughs == PassthroughPolicy.LITERAL) {
                            flushText(elements, line.substring(backward, end + 1), backward);
                            position = end;
                            start = end + 1;
                            return true;
                        }
                        // Index terms have only an inline form. A double-colon spelling is
                        // ordinary source, not a block extension that silently drops its text.
                        if (!inlined && ("indexterm".equals(type) || "indexterm2".equals(type))) {
                            flushText(elements, line.substring(backward, end + 1), backward);
                            position = end;
                            start = end + 1;
                            return true;
                        }
                        // as asciidoctor, these macros keep the brackets as written, the renderer reads them
                        final var rawContent = "stem".equals(type) || "latexmath".equals(type) || "pass".equals(type) ||
                                "asciimath".equals(type) || "kbd".equals(type);
                        // as for a link, an escaped reference in the target keeps its braces and loses its
                        // backslash; a stem or kbd macro keeps what is written, so it is not touched
                        final var label = rawContent ?
                                ("pass".equals(type) ? content.replace("\\]", "]") : content) :
                                sibling.unescapeAttributeReferences(optionsPrefix.substring(macroMarker + (inlined ? 1 : 2)));

                        var macro = new Macro(type, label,
                                "pass".equals(type) ?
                                        passOptions(label,
                                                SubstitutionParser.resolvePass(optionsPrefix.substring(macroMarker + (inlined ? 1 : 2)), warning)) :
                                        (rawContent ? Map.of() : "image".equals(type) ? imageOptions(options) : options),
                                inlined);
                        if (!linkText && !nativeOptions && !Set.of("stem", "latexmath", "asciimath", "pass", "footnote", "footnoteref").contains(type)) {
                            // These native labels (and BROAD's opaque extension labels) consume the
                            // complete bracket window, not a guessed association with an option value.
                            final var source = origins == null ? InlineSource.literal(content) : origins.slice(position + 1, end);
                            if ("kbd".equals(type) || "btn".equals(type) || "menu".equals(type) || !source.opaqueRanges().isEmpty()) {
                                macro = new Macro(type, label, ParsingOptions.retainInlineField(macro.options(), "",
                                        parseLabel(source.text(), NOWRAP, currentAttributes, supportComplexStructures, source)), inlined);
                            }
                        }
                        if ((origins != null || ordinaryProjection || ParsingOptions.optionList(options) != null) && options.containsKey("") && ("footnote".equals(type) || "footnoteref".equals(type) || "xref".equals(type))) {
                            var fieldSource = "xref".equals(type) && ParsingOptions.optionList(options) != null ? optionLabelSource(options) :
                                    origins == null ? InlineSource.literal(content.strip()) : macroContentOrigins(position + 1, end);
                            if ("footnoteref".equals(type) && options.containsKey("opts")) {
                                final int comma = fieldSource.text().indexOf(',');
                                int from = comma + 1;
                                while (from < fieldSource.text().length() && Character.isWhitespace(fieldSource.text().charAt(from))) {
                                    from++;
                                }
                                fieldSource = fieldSource.slice(from, fieldSource.text().length());
                            }
                            fieldSource = fieldSource.mapOutside(value -> value.replace("\\]", "]"));
                            var fieldLabel = "xref".equals(type) ? parseOptionLabel(fieldSource.text(), Map.of(), options, currentAttributes,
                                    supportComplexStructures, true) : parseLabel(fieldSource.text(), Map.of(), currentAttributes,
                                    supportComplexStructures, fieldSource);
                            if (ordinaryProjection && origins == null) {
                                fieldLabel = new Paragraph(InlineReplacementStage.finish(fieldLabel.children(), false), fieldLabel.options());
                            }
                            macro = new Macro(type, label,
                                    ParsingOptions.retainInlineField(macro.options(), options.containsKey("opts") ? "opts" : "", fieldLabel), inlined);
                            final var list = ParsingOptions.optionList(options);
                            if ("xref".equals(type) && list != null && list.program() != null && list.channels().containsKey("")) {
                                macro = new Macro(type, label, ParsingOptions.lowerInlineField(macro.options(),
                                        list.program(), list.channels().get("").events()), inlined);
                            }
                        }
                        switch (macro.name()) {
                            case "include" -> elements.add(!selection.normal() || !context.sourceCapable() ?
                                    new Text(List.of(), line.substring(backward, end + 1), Map.of()) : macro);
                            case "ifdef", "ifndef", "ifeval" -> elements.add(!selection.normal() || !context.sourceCapable() ? new Text(List.of(), line.substring(backward, end + 1), Map.of()) : conditionals.project(conditionals.read(macro, line.substring(position + 1, end), context.reader(), context.attributes()), context));
                            default -> {
                                if (!"link".equals(macro.name())) { // only a link parses its text here, the other macros keep it in their options
                                    elements.add(macro);
                                } else {
                                    final var text = options.get("");
                                    final var linkOptions = merge(options, NOWRAP); // the macro's options are these options
                                    var linkLabel = unwrap(parseOptionLabel(text == null || text.isEmpty() ? label : text,
                                            linkOptions, options, currentAttributes, supportComplexStructures, false));
                                    if (linkLabel.type() == LINK) {
                                        final var l = (Link) linkLabel;
                                        linkLabel = l.label();
                                    }
                                    elements.add(new Link(sibling.unescapeAttributeReferences(macro.label()), linkLabel, linkOptions));
                                }
                            }
                        }
                    } else {
                        // as asciidoctor, a link without a text, or with an empty one, shows its target, a mailto: one its address
                        final var text = options.get("");
                        final var label = text == null || text.isEmpty() ?
                                (optionsPrefix.startsWith(MAILTO) ? optionsPrefix.substring(MAILTO.length()) : optionsPrefix) :
                                text;
                        var linkLabel = unwrap(parseOptionLabel(label, merge(options, NOWRAP), options, currentAttributes, supportComplexStructures, false));
                        if (linkLabel.type() == LINK) {
                            final var l = (Link) linkLabel;
                            linkLabel = l.label();
                        }
                        elements.add(new Link(
                                sibling.unescapeAttributeReferences(optionsPrefix),
                                linkLabel,
                                removeEmptyKey(options)));
                    }
                    position = end + offset;
                    start = position + 1;
                    return true;
                }

                // Quote markers own their role prefix and delimiter search, including protected ranges.
            }
            return false;
        }

        private boolean passthrough() {
            final var line = context.line();
            if (!selection.normal() && passthroughs == PassthroughPolicy.LITERAL) {
                return false; // extraction precedes the plan, not an earlier attribute's inserted value
            }
            final var span = scanner.passthroughAt(line, position, line.length());
            if (span != null) {
                if (position == 0 && scanner.runLength(line, position, '+') == line.length()) {
                    // Keep complete delimiter-like lines for the block owner (including unclosed runs).
                    position = line.length() - 1;
                    return false;
                }
                if (start != position) {
                    flushText(elements, line.substring(start, position), start);
                }
                if (passthroughs == PassthroughPolicy.EXTRACT) {
                    elements.add(new Text(List.of(), line.substring(position, span.end()), Map.of()));
                } else {
                    elements.add(new Macro("pass", line.substring(position + span.signs(), span.end() - span.signs()),
                        span.signs() == 3 ? Map.of() : Map.of("pass-subs", "specialcharacters"), true));
                }
                position = span.end() - 1;
                start = span.end();
            }
            return false;
        }

        private boolean smartQuote(final char c) {
            final var enclosingDocument = context.document();
            final var line = context.line();
            final var resolver = context.resolver();
            final var includeState = context.includes();
            final var currentAttributes = context.attributes();
            if (position + 1 < line.length() && line.charAt(position + 1) == '`') {
                final int end = smartQuoteEnd(line, position, c);
                if (end >= 0) {
                    if (start < position) {
                        flushText(elements, line.substring(start, position), start);
                    }
                    elements.add(new Text(List.of(), c == '"' ? "\u201c" : "\u2018", Map.of()));
                    final boolean literalTicks = line.charAt(position + 2) == '`' && !line.startsWith("``", position + 2) &&
                            end > position + 3 && line.charAt(end - 1) == '`';
                    if (literalTicks) {
                        // Single code ticks still border the original quote signs, which prohibit a code pair.
                        elements.add(new Text(List.of(), "`", Map.of()));
                    }
                    final int from = position + (literalTicks ? 3 : 2);
                    final int to = end - (literalTicks ? 1 : 0);
                    elements.addAll(parseLine(enclosingDocument, null, line.substring(from, to), resolver,
                            includeState, currentAttributes, false, from, to));
                    if (literalTicks) {
                        elements.add(new Text(List.of(), "`", Map.of()));
                    }
                    elements.add(new Text(List.of(), c == '"' ? "\u201d" : "\u2019", Map.of()));
                    position = end + 1;
                    start = position + 1;
                    return false;
                }
            }
            return false;
        }

        private boolean mark() {
            final var enclosingDocument = context.document();
            final var line = context.line();
            final var resolver = context.resolver();
            final var includeState = context.includes();
            final var currentAttributes = context.attributes();
            if (!selection.normal() && position > 0 && line.charAt(position - 1) == '&') {
                return false; // an entity reference is not a quoted span
            }
            var endString = line.startsWith("##", position) ? "##" : "#";
            int end = endString.length() == 1 ? constrainedEnd(line, position, '#') :
                    quoteIndexOf(line, endString, position + endString.length());
            // An unmatched double opener can still be a non-empty constrained
            // hash span (notably the retained title leaf in "## Section ###").
            if (end < 0 && endString.length() == 2 && constrainedEnd(line, position, '#') >= 0) {
                int single = quoteIndexOf(line, "#", position + 2);
                while (single >= 0 && (Character.isWhitespace(line.charAt(single - 1)) ||
                        single + 1 < line.length() && scanner.isWordCharacter(line.charAt(single + 1)))) {
                    single = quoteIndexOf(line, "#", single + 1);
                }
                if (single >= 0) {
                    endString = "#";
                    end = single;
                }
            }
            if (end > 0) {
                final var options = flushTextBeforeMark(elements, line, start, position);
                final var style = options == null && "unquoted".equals(attribute("unstyled-hash-format", "mark")) ? null : MARK;
                addTextElements(enclosingDocument, line, position + endString.length() - 1, end, elements, style, options, resolver, includeState, currentAttributes);
                start = end + endString.length();
                position = start - 1;
            }
            return false;
        }

        private boolean code() {
            final var line = context.line();
            if (position + 1 < line.length() && line.charAt(position + 1) == '\'') {
                final int end = codeEnd(line, position, null);
                if (end < 0 || end != quoteIndexOf(line, "`", position + 1)) {
                    return false; // an unmatched right apostrophe must not consume a later code pair
                }
            }
            final var unconstrained = line.startsWith("``", position);
            final var delimiter = unconstrained ? "``" : "`";
            final int contentStart = position + delimiter.length();
            final var apostrophes = unconstrained ? "''" : "'";
            // A failed search proves the immutable suffix has no closer of this width.
            // Later code spans need not scan that same suffix again.
            final int quoteEnd = contentStart >= (unconstrained ? doubleCodeQuoteAbsentFrom : singleCodeQuoteAbsentFrom) ?
                    -1 : line.indexOf(apostrophes, contentStart);
            if (quoteEnd < 0) {
                if (unconstrained) {
                    doubleCodeQuoteAbsentFrom = Math.min(doubleCodeQuoteAbsentFrom, contentStart);
                } else {
                    singleCodeQuoteAbsentFrom = Math.min(singleCodeQuoteAbsentFrom, contentStart);
                }
            }
            final int nextTick = line.indexOf('`', contentStart);
            if (quoteEnd > contentStart && !Character.isWhitespace(line.charAt(contentStart)) &&
                    !Character.isWhitespace(line.charAt(quoteEnd - 1)) &&
                    (quoteEnd + apostrophes.length() == line.length() || !scanner.isWordCharacter(line.charAt(quoteEnd + apostrophes.length()))) &&
                    (nextTick < 0 || (!unconstrained && quoteEnd < nextTick && line.startsWith("``", nextTick)))) {
                // An old quote opener must not pair with the backtick of the next quote family.
                position += delimiter.length() - 1;
                return false;
            }
            final var opening = unconstrained || !macros ? null : scanner.openingPassthrough(line, position);
            final int end = unconstrained ? quoteIndexOf(line, delimiter, contentStart) : codeEnd(line, position, opening);
            if (end > 0) {
                final var codeOptions = flushTextBeforeMark(elements, line, start, position);
                final var options = codeOptions == null ? Map.<String, String>of() : optionParser.inlineRoleOptions(codeOptions);
                final var content = line.substring(contentStart, end);
                final var link = selection.normal() && macros && !unconstrained && !content.startsWith(MAILTO) && isDirectLink(content) ? // this looks like a bad practise but can happen
                        unwrap(parseLabel(content, Map.of(), Map.of(), false)) :
                        null;
                if (link instanceof Link l) {
                    elements.add(l.options().getOrDefault("role", "").contains("inline-code") ?
                            l :
                            new Link(l.url(), l.label(),
                                    // inject role inline-code
                                    Stream.concat(
                                                    l.options().entrySet().stream().filter(it -> !"role".equals(it.getKey())),
                                                    Stream.of(entry("role", (l.options().getOrDefault("role", "") + " inline-code").stripLeading())))
                                            .collect(toMap(Map.Entry::getKey, Map.Entry::getValue))));
                } else {
                    final var codeSource = origins == null ? null : origins.slice(contentStart, end);
                    if (codeSource != null && !codeSource.opaqueRanges().isEmpty()) {
                        // A raw Code value cannot retain child origins across later attribute stages.
                        elements.add(quotedCode(codeSource, options));
                    } else {
                        final var children = !inlineExtensions && origins == null && scanner.getClass() == TextScanner.class &&
                    sibling.getClass() == ParserSibling.class && isInertAsciiText(content) ?
                                List.<Element>of() : parseCode(content, contentStart, end);
                        if (requiresQuotedCode(children)) {
                            final var spanOptions = new HashMap<>(options);
                            spanOptions.put(InlineSource.QUOTED_CODE, "true");
                            elements.add(new Paragraph(children, spanOptions));
                        } else {
                            elements.add(new Code(!selection.normal() ? content :
                                    macros ? codeSpanText(line, contentStart, end, opening, content).replace("\\<<", "<<") :
                                            codeSpanText(line, contentStart, end, opening, content),
                                    bindLexical(options), true, List.of()));
                        }
                    }
                }
                position = end + delimiter.length() - 1;
                start = position + 1;
            }
            return false;
        }

        private boolean reference() {
            final var line = context.line();
            if (line.length() > position + 4 /*<<x>>*/ && line.charAt(position + 1) == '<') {
                final int end = line.indexOf(">>", position + 1);
                if (end > 0) {
                    if (position > start && scanner.isEscaped(line, position)) {
                        // Skip the opener, but leave the label to normal inline parsing.
                        flushText(elements, line.substring(start, position - 1), start);
                        start = position;
                        position++;
                        return false;
                    }
                    if (origins != null && opaqueIndex < origins.opaqueRanges().size() &&
                            origins.opaqueRanges().get(opaqueIndex).start() < end + 2) {
                        final int comma = line.indexOf(',', position + 2);
                        final boolean explicit = comma > position + 2 && comma < end;
                        int after = opaqueIndex;
                        while (after < origins.opaqueRanges().size() && origins.opaqueRanges().get(after).start() < end + 2) {
                            final var range = origins.opaqueRanges().get(after++);
                            if (!explicit || range.start() <= comma || range.end() > end) {
                                // The target and delimiters must be source, not projected events.
                                return false;
                            }
                        }
                        if (start < position) {
                            flushText(elements, line.substring(start, position), start);
                        }
                        // Keep the label's whole typed events, even zero-width edges at its boundaries.
                        int labelStart = comma + 1;
                        int labelEnd = end;
                        final int firstOrigin = origins.opaqueRanges().get(opaqueIndex).start();
                        final int lastOrigin = origins.opaqueRanges().get(after - 1).end();
                        while (labelStart < firstOrigin && Character.isWhitespace(line.charAt(labelStart))) {
                            labelStart++;
                        }
                        while (labelEnd > lastOrigin && Character.isWhitespace(line.charAt(labelEnd - 1))) {
                            labelEnd--;
                        }
                        final var label = origins.slice(labelStart, labelEnd);
                        final var options = ParsingOptions.retainAnchorSyntax(Map.of("", label.text().strip()),
                                ParsingOptions.AnchorSyntax.SHORTHAND_REFERENCE);
                        elements.add(new Macro("xref", sibling.unescapeAttributeReferences(line.substring(position + 2, comma)),
                                ParsingOptions.retainInlineField(options, "", parseLabel(label.text(), Map.of(), context.attributes(),
                                        context.complex(), label)), true));
                        opaqueIndex = after;
                        position = end + 1;
                        start = end + 2;
                        return true;
                    }
                    final var name = line.substring(position + 2, end);
                    if (isDirectLink(name)) { // Ruby links the URL inside one angle pair; the outer pair is literal text.
                        return false;
                    }
                    if (start != position) {
                        flushText(elements, line.substring(start, position), start);
                    }
                    final var target = sibling.unescapeAttributeReferences(name);
                    final int sep = target.indexOf(',');
                    if (sep > 0) {
                        elements.add(new Anchor(target.substring(0, sep), target.substring(sep + 1)));
                    } else {
                        elements.add(new Anchor(target, "" /* renderer should resolve the section and use its title */));
                    }
                    position = end;
                    start = end + ">>".length();
                }
            }
            return false;
        }

        private boolean nativeMacroAt(final int offset, final int bracket) {
            if (nativeMacroMatcher == null) {
                nativeMacroMatcher = NATIVE_MACRO_PREFIX.matcher(context.line());
            }
            return nativeMacroMatcher.region(offset, bracket + 1).useTransparentBounds(true).lookingAt();
        }

        private ParserRegistry.InlineResult extension(
                final int offset, final Precedence precedence) {
            if (offset < reservedHeadEnd || !inlineExtensions
                    || protectedIndices != null && protectedIndices.get(offset)
                    || scanner.isEscaped(context.line(), offset)) {
                return null;
            }
            int end = context.line().length();
            if (protectedIndices != null) {
                final int next = protectedIndices.nextSetBit(offset);
                if (next >= 0) {
                    end = next;
                }
            }
            for (final var family : List.of(Family.QUOTES, Family.MACROS)) {
                if (selects(family)) {
                    if (precedence == Precedence.AFTER_BUILTINS && family == Family.MACROS) {
                        final int bracket = context.line().indexOf('[', offset);
                        if (bracket >= 0
                                && context.line().indexOf(']', bracket) >= 0
                                && nativeMacroAt(offset, bracket)) {
                            continue;
                        }
                        if (findNextLink(context.line(), offset) == offset) {
                            continue;
                        }
                        final var email =
                                EMAIL_PATTERN
                                        .matcher(context.line())
                                        .region(offset, context.line().length());
                        if (email.lookingAt()) {
                            continue;
                        }
                    }
                    final var result =
                            registry.inline(InlineParser.this, context, context.line(), origins, offset,
                                    family == Family.MACROS && origins != null ? context.line().length() : end,
                                    family, precedence);
                    if (result != null) {
                        return result;
                    }
                }
            }
            if (precedence == Precedence.BEFORE_BUILTINS && macros) {
                final var line = context.line();
                final int bracket = line.indexOf('[', offset);
                if (bracket >= 0 && scanner.macroOrPassthroughEnd(line, bracket) > bracket &&
                        nativeMacroAt(offset, bracket)) {
                    reservedHeadEnd = bracket + 1;
                } else if (findNextLink(line, offset) == offset) {
                    int endOfLink = offset;
                    while (endOfLink < line.length() && !Character.isWhitespace(line.charAt(endOfLink))) {
                        endOfLink++;
                    }
                    reservedHeadEnd = endOfLink;
                }
            }
            return null;
        }

        private List<Element> concatenateTexts(final List<Element> elements) {
            // Session owns this list; compact it only after scanning and extension callbacks finish.
            int write = 0;
            for (int read = 0; read < elements.size();) {
                final var element = elements.get(read++);
                if (element instanceof Text plain && plain.style().isEmpty() && plain.options().isEmpty()) {
                    Text first = "".equals(plain.value()) ? null : plain;
                    StringBuilder text = null;
                    while (read < elements.size() && elements.get(read) instanceof Text next &&
                            next.style().isEmpty() && next.options().isEmpty()) {
                        read++;
                        if (!"".equals(next.value())) {
                            if (first == null) {
                                first = next;
                            } else {
                                if (text == null) {
                                    text = new StringBuilder(String.valueOf(first.value()));
                                }
                                text.append(next.value());
                            }
                        }
                    }
                    if (first != null) {
                        elements.set(write++, coalescedText(first, text));
                    }
                } else {
                    elements.set(write++, element);
                }
            }
            if (write < elements.size()) {
                elements.subList(write, elements.size()).clear();
            }
            return elements;
        }

        private Text coalescedText(final Text first, final StringBuilder text) {
            // Only reuse the canonical immutable containers used by native plain leaves.
            // Extension-owned empty containers (including typed options) were detached here before.
            return text == null && first.value() != null && first.style() == List.<Text.Style>of() && first.options() == Map.<String, String>of() ?
                    first : new Text(List.of(), text == null ? String.valueOf(first.value()) : text.toString(), Map.of());
        }

        private boolean escapedQuote(final String line, final int open, final char marker) {
            return switch (marker) {
                case '*', '_', '#' -> line.startsWith(String.valueOf(marker).repeat(2), open) ?
                        quoteIndexOf(line, String.valueOf(marker).repeat(2), open + 2) >= 0 : constrainedEnd(line, open, marker) >= 0;
                case '~', '^' -> scriptEnd(line, open, marker) >= 0;
                case '`' -> line.startsWith("``", open) ? quoteIndexOf(line, "``", open + 2) >= 0 : codeEnd(line, open, null) >= 0;
                case '"' -> smartQuoteEnd(line, open, marker) >= 0;
                case '\'' -> smartQuoteEnd(line, open, marker) >= 0;
                default -> false;
            };
        }

        private int smartQuoteEnd(final String line, final int open, final char quote) {
            if (open + 1 >= line.length() || line.charAt(open + 1) != '`') {
                return -1;
            }
            if (open > 0 && (scanner.isWordCharacter(line.charAt(open - 1)) || ";:}".contains(String.valueOf(quoteBoundaryCharacter(line, open - 1))) ||
                    quote == '\'' && line.charAt(open - 1) == '`')) {
                return -1;
            }
            if (open + 2 >= line.length() || Character.isWhitespace(line.charAt(open + 2))) {
                return -1;
            }
            final var closer = "`" + quote;
            for (int end = quoteIndexOf(line, closer, open + 3); end >= 0; end = quoteIndexOf(line, closer, end + 1)) {
                if (!Character.isWhitespace(line.charAt(end - 1)) &&
                        (end + 2 == line.length() || !scanner.isWordCharacter(line.charAt(end + 2)))) {
                    return end;
                }
            }
            return -1;
        }

        private int codeEnd(final String line, final int open, final InlinePassthrough opening) {
            if (open > 0 && isQuoteDelimiter(line.charAt(open - 1))) {
                return -1;
            }
            int end = constrainedEnd(line, open, '`');
            while (end >= 0) {
                if ((opening == null || end >= opening.end()) &&
                        (end + 1 == line.length() || !isQuoteDelimiter(line.charAt(end + 1)))) {
                    return end;
                }
                end = quoteIndexOf(line, "`", end + 1);
                while (end >= 0 && (Character.isWhitespace(line.charAt(end - 1)) ||
                        end + 1 < line.length() && scanner.isWordCharacter(line.charAt(end + 1)))) {
                    end = quoteIndexOf(line, "`", end + 1);
                }
            }
            return -1;
        }

        private static boolean isQuoteDelimiter(final char character) {
            return character == '"' || character == '\'' || character == '`';
        }

        private List<Element> parseCode(final String content, final int from, final int to) {
            return new Session(context.lexicalValue(content, context.attributes()), selection, passthroughs,
                    origins == null ? null : origins.slice(from, to), genericMacros, ordinaryProjection, true, specialCharacterBoundaries).parse();
        }

        private boolean requiresQuotedCode(final List<Element> children) {
            for (int i = 0; i < children.size(); i++) {
                final var child = children.get(i);
                if (child instanceof Text t && (!t.style().isEmpty() || t.options().containsKey("anchor")) ||
                        child instanceof Paragraph || child instanceof Code || child instanceof Link || child instanceof Anchor ||
                        child instanceof Macro) {
                    return true;
                }
            }
            return false;
        }

        private InlineSource macroContentOrigins(int from, int to) {
            final var line = context.line();
            while (from < to && Character.isWhitespace(line.charAt(from))) {
                from++;
            }
            while (to > from && Character.isWhitespace(line.charAt(to - 1))) {
                to--;
            }
            return origins.slice(from, to);
        }

        private Paragraph parseLabel(final String label, final Map<String, String> options,
                                     final Map<String, String> attributes, final boolean complex) {
            return parseLabel(label, options, attributes, complex, null);
        }

        private Paragraph parseLabel(final String label, final Map<String, String> options,
                                     final Map<String, String> attributes, final boolean complex,
                                     final InlineSource labelOrigins) {
            if (context.sourceCapable() && quotes) {
                return context.source().paragraph(ParsingContext.blocks(context.document(), new Reader(List.of(label)), l -> true,
                        context.resolver(), context.includes(), attributes, complex, false, false, false, false, context.broad(),
                        false, context.source(),
                                        context.source().sourceProjector()), options);
            }
            // A lexical label is another inline session, never a miniature block document.
            final var children = new Session(context.lexicalValue(label, attributes), selection, passthroughs, labelOrigins).parse();
            // Retained lexical labels have no ordinary field-option projection. The producer's
            // public model keeps that existing visible Map contract without re-entering blocks.
            return new Paragraph(children, children.size() == 1 && !ordinaryProjection ? Map.of() : options);
        }

        private Element unwrap(final Element element) {
            return BlockProjection.unwrapElementIfPossible(element);
        }

        private boolean isAnchor(final Text text) {
            return text.options().get("anchor") != null || text.options().get("bibliography") != null;
        }

        private int indexTermEnd(final String line, final int from, final boolean hidden) {
            int end = hidden ? nextHiddenIndexTermEnd : nextVisibleIndexTermEnd;
            // A missing closer stays missing for this forward-only session, even with many openers.
            if (end == -2 || end >= 0 && end < from) {
                final var closing = hidden ? ")))" : "))";
                end = quoteIndexOf(line, closing, from);
                // Removing a formatting edge cannot manufacture a multi-character delimiter.
                while (end >= 0 && edgeWithin(end, end + closing.length())) {
                    end = quoteIndexOf(line, closing, end + 1);
                }
                if (hidden) {
                    nextHiddenIndexTermEnd = end;
                } else {
                    nextVisibleIndexTermEnd = end;
                }
            }
            return end;
        }

        private boolean edgeWithin(final int from, final int to) {
            return origins != null && origins.opaqueRanges().stream().anyMatch(range ->
                    range.start() == range.end() && range.start() > from && range.start() < to);
        }

        private Paragraph quotedCode(final InlineSource source, final Map<String, String> options) {
            final var children = new Session(context.lexicalValue(source.text(), context.attributes()), selection, passthroughs, source, context.broad(), false, true, specialCharacterBoundaries).parse();
            final var spanOptions = new HashMap<>(options);
            spanOptions.put(InlineSource.QUOTED_CODE, "true");
            return new Paragraph(children, spanOptions);
        }

        private List<Element> parseLine(final Path document, final Reader reader, final String line,
                                         final ContentResolver resolver, final IncludeState includes,
                                         final Map<String, String> attributes, final boolean complex, final int from, final int to) {
            return new Session(context.withLine(document, reader, line, resolver, includes, attributes, complex), selection, passthroughs,
                    origins == null ? null : origins.slice(from, to), context.broad(), false, codeContent, specialCharacterBoundaries).parse();
        }

        private String attribute(final String name, final String fallback) {
            return context.attributes().getOrDefault(name, globalAttributes.getOrDefault(name, fallback));
        }

        private Map<String, String> imageOptions(final Map<String, String> options) {
            // A missing projection deliberately leaves renderer-owned configuration in control.
            // An empty projection is different: it is an explicitly empty effective directory.
            if (options.containsKey("imagesdir")) {
                return options;
            }
            final var directory = AttributeEnvironment.isExplicitlyUnset(context.attributes(), "imagesdir") ?
                    "" : attribute("imagesdir", null);
            if (directory == null) {
                return options;
            }
            final var projected = new HashMap<>(options);
            projected.put("imagesdir", sibling.earlyAttributeReplacement(directory, context.attributes()));
            return ParsingOptions.project(projected, options);
        }

        private Map<String, String> passOptions(final String label, final Map<String, String> options) {
            final var projected = PassAttributeContext.project(label, options, context.attributes(), globalAttributes, scanner);
            if (!AttributeEnvironment.isExplicitlyUnset(context.attributes(), "imagesdir")) {
                return projected;
            }
            // A selective pass reparses macros later. Preserve the same empty image projection
            // rather than allowing parser globals or the renderer's header to resurrect it.
            final var attributes = AttributeEnvironment.copyOf(context.attributes());
            attributes.put("imagesdir", "");
            // Only refresh grammar values. An empty source keeps ordinary attribute-reference
            // projections intact, including their existing global fallback policy.
            return PassAttributeContext.project("", projected, attributes, globalAttributes, scanner);
        }

        private String flushTextBeforeMark(final List<Element> elements, final String line, final int start, final int mark) {
            if (mark > 0 && line.charAt(mark - 1) == ']') {
                final char marker = line.charAt(mark);
                final boolean constrained = marker != '^' && marker != '~' &&
                        (mark + 1 == line.length() || line.charAt(mark + 1) != marker);
                // Quote attributes are nonempty [^]]+ text, not a balanced bracket list.
                // Their opener, not the quote after ']', must have the constrained boundary.
                // A backslash before ']' is ordinary attribute text, regardless of parity.
                final int from = Math.max(start, line.lastIndexOf(']', mark - 2) + 1);
                for (int optionsStart = line.indexOf('[', from); optionsStart >= 0 && optionsStart < mark - 2;
                     optionsStart = line.indexOf('[', optionsStart + 1)) {
                    if (constrained && optionsStart > 0) {
                        final char previous = quoteBoundaryCharacter(line, optionsStart - 1);
                        if (scanner.isWordCharacter(previous) || previous == ';' || previous == ':' || previous == '}' ||
                                marker == '#' && previous == '&' ||
                                marker == '`' && (previous == '"' || previous == '\'' || previous == '`')) {
                            continue;
                        }
                        if (previous == '\\') {
                            // Escaping a constrained attribute opener leaves the prefix literal,
                            // but still permits the following quoted span without attributes.
                            flushText(elements, line.substring(start, optionsStart - 1), start);
                            flushText(elements, line.substring(optionsStart, mark), optionsStart);
                            return null;
                        }
                    }
                    if (start < optionsStart) {
                        flushText(elements, line.substring(start, optionsStart), start);
                    }
                    return line.substring(optionsStart + 1, mark - 1);
                }
            }
            if (start < mark) {
                flushText(elements, line.substring(start, mark), start);
            }
            return null;
        }

        private String codeSpanText(final String line, final int from, final int to, final InlinePassthrough opening,
                                    final String content) {
            if (!macros) {
                return InlineReplacements.apply(sibling.unescapeAttributeReferences(content), false, false);
            }
            final var passthroughs = scanner.passthroughs(line, from, to, opening);
            if (passthroughs.isEmpty()) {
                return InlineReplacements.apply(sibling.unescapeAttributeReferences(content), false, false);
            }
            final var out = new StringBuilder(to - from);
            int copied = from;
            for (final var passthrough : passthroughs) {
                out.append(InlineReplacements.apply(sibling.unescapeAttributeReferences(line.substring(copied, passthrough.start())), false, false))
                        .append(line, passthrough.start() + passthrough.signs(), passthrough.end() - passthrough.signs());
                copied = passthrough.end();
            }
            return out.append(InlineReplacements.apply(sibling.unescapeAttributeReferences(line.substring(copied, to)), false, false)).toString();
        }

        private boolean isInlineOptionContentMarker(final char c) {
            return c == '#';
        }

        private void addTextElements(final Path enclosingDocument, final String line, final int i, final int end,
                                     final List<Element> collector, final Text.Style style, final String options,
                                     final ContentResolver resolver, final IncludeState includeState, final Map<String, String> currentAttributes) {
            final var content = line.substring(i + 1, end);
            final var sub = parseLine(enclosingDocument, null, content, resolver, includeState, currentAttributes, true, i + 1, end);
            // An unquoted span is still an inline boundary: do not feed it to physical-line text folding.
            final var opts = options != null ? optionParser.inlineRoleOptions(options) : style == null ? NOWRAP : Map.<String, String>of();
            if (sub.size() == 1 && sub.get(0) instanceof Text t && (isAnchor(t) || t.options().isEmpty())) {
                collector.add(ParsingOptions.anchorSyntax(t.options()) == ParsingOptions.AnchorSyntax.BIBLIOGRAPHY ?
                        new Text(withStyle(style, t.style()), t.value(), ParsingOptions.merge(t.options(), opts)) :
                        isAnchor(t) ? t : newText(withStyle(style, t.style()), t.value(), opts));
            } else if (sub.size() == 1 && sub.get(0) instanceof Macro && !opts.isEmpty()) {
                // A role-prefixed hash span owns its attributes; they are not arguments of the nested macro.
                // MARK identifies an inline span in the model (a role makes the renderer use span, not mark).
                collector.add(new Paragraph(sub, withStyleOption(style == null ? MARK : style, opts)));
            } else if (style == null && sub.size() == 1 && !opts.isEmpty() && !(sub.get(0) instanceof Text) && !(sub.get(0) instanceof Paragraph p && isStyledSpan(p))) { // quick way to fusion parseLine options and provided options
                collector.add(unwrap(new Paragraph(sub, opts)));
            } else if (isPlainTextOnly(sub)) {
                final var styles = style == null ? List.<Text.Style>of() : List.of(style);
                for (final var it : sub) {
                    final var t = (Text) it;
                    collector.add(isAnchor(t) ? t : newText(styles, t.value(), opts));
                }
            } else if (style == null && opts.isEmpty()) {
                collector.addAll(sub);
            } else { // as asciidoctor, the style also applies to the links, code, styled texts... of the run
                collector.add(new Paragraph(sub, style == null ? opts : withStyleOption(style, opts)));
            }
        }

        private boolean isPlainTextOnly(final List<Element> elements) {
            for (final var element : elements) {
                if (!(element instanceof Text t) || ParsingOptions.anchorSyntax(t.options()) == ParsingOptions.AnchorSyntax.BIBLIOGRAPHY ||
                        (!isAnchor(t) && (!t.style().isEmpty() || !t.options().isEmpty()))) {
                    return false;
                }
            }
            return true;
        }

        private Paragraph parseOptionLabel(final String label, final Map<String, String> labelOptions,
                                           final Map<String, String> options, final Map<String, String> attributes,
                                           final boolean complex, final boolean unescapeModeledLabel) {
            final var list = ParsingOptions.optionList(options);
            final var channel = list == null ? null : list.channels().get("");
            if (channel != null && channel.events() != null) {
                final var modeled = model(channel.events(), new int[1], context);
                if (!unescapeModeledLabel) {
                    return new Paragraph(Collections.unmodifiableList(modeled), labelOptions);
                }
                final var children = new ArrayList<Element>(modeled.size());
                for (final var element : modeled) {
                    children.add(element instanceof Text text ?
                            new Text(text.style(), sibling.unescapeAttributeReferences(text.value()), text.options()) : element);
                }
                return new Paragraph(Collections.unmodifiableList(children), labelOptions);
            }
            return parseLabel(label, labelOptions, attributes, complex, optionLabelSource(options));
        }

        private InlineSource optionLabelSource(final Map<String, String> options) {
            final var list = ParsingOptions.optionList(options);
            final var label = list == null ? null : list.channels().get("");
            return label == null ? null : label.source();
        }

        private Map<String, String> bindOptionChannels(final Map<String, String> options,
                                                        final Map<String, String> attributes, final boolean complex) {
            final var list = ParsingOptions.optionList(options);
            if (list == null) {
                return options;
            }
            final var channels = new LinkedHashMap<String, ParsingOptions.OptionChannel>();
            list.channels().forEach((key, channel) -> {
                final var source = channel.source().mapOutside(value -> value.replace("\\]", "]"));
                var label = new Paragraph(new Session(context.lexicalValue(source.text(), attributes),
                        new Selection(false, Set.of(Family.MACROS)), PassthroughPolicy.LITERAL, source).parse(), Map.of());
                if (key.isEmpty() && label.children().size() == 1 && label.children().get(0) instanceof Link link) {
                    label = new Paragraph(List.of(link.label()), Map.of());
                }
                channels.put(key, new ParsingOptions.OptionChannel(source, channel.ordinals(), label, null, channel.positional()));
            });
            return ParsingOptions.retainOptionList(options, new ParsingOptions.OptionList(list.source(), channels, null, null));
        }

        private Map<String, String> linkWindowOptions(final Map<String, String> options) {
            final var label = options.get("");
            if (label == null || !label.endsWith("^")) {
                return options;
            }
            final var result = new HashMap<>(options);
            result.put("", label.substring(0, label.length() - 1));
            result.putIfAbsent("window", "_blank");
            var retained = ParsingOptions.project(result, options);
            final var list = ParsingOptions.optionList(retained);
            if (list != null && list.channels().containsKey("")) {
                final var channel = list.channels().get("");
                final var offsets = new ArrayList<Integer>();
                for (int i = 0; i < channel.source().text().length() - 1; i++) {
                    offsets.add(i);
                }
                final var selected = channel.source().selection(offsets);
                final var channels = new LinkedHashMap<>(list.channels());
                channels.put("", new ParsingOptions.OptionChannel(selected.source(),
                        selected.ordinals().stream().map(channel.ordinals()::get).toList(), null, null, channel.positional()));
                retained = ParsingOptions.retainOptionList(retained,
                        new ParsingOptions.OptionList(list.source(), channels, null, null));
            }
            return retained;
        }

        private int macroClose(final String line, final int open) {
            int close = scanner.nextUnescaped(line, ']', open + 1);
            // A pass payload can contain a literal closing bracket. Only the
            // surrounding source can close this macro's bracket window.
            while (close >= 0 && origins != null && protectedIndices.get(close)) {
                close = scanner.nextUnescaped(line, ']', protectedIndices.nextClearBit(close));
            }
            return close;
        }

        private int linkTextEnd(final String line, final int open, final int firstClose, final Map<String, String> currentAttributes) {
            boolean mayHoldNested = false; // a macro or a passthrough starts at a '[' or a '+' only, see macroOrPassthroughEnd
            for (int i = open + 1; i < firstClose && !mayHoldNested; i++) {
                final char c = line.charAt(i);
                mayHoldNested = c == '[' || c == '+';
            }
            if (!mayHoldNested) {
                return firstClose;
            }
            int end = firstClose;
            final int colon = line.indexOf(':', open + 1); // a nested macro needs a colon before its '['
            for (int i = open + 1; i < end; i++) {
                int nestedEnd = scanner.macroOrPassthroughEnd(line, i);
                final int nestedStart = line.charAt(i) == '[' && colon >= 0 && colon < i ?
                        macroStart(line, open + 1, i, currentAttributes, true) : -1;
                if (nestedEnd < 0 || line.charAt(i) == '[' && nestedStart < 0) {
                    continue;
                }
                if (nestedStart >= 0 && (line.startsWith("footnote:", nestedStart) || line.startsWith("footnoteref:", nestedStart))) {
                    // The native note owns its nested original pass brackets as a whole;
                    // its first ']' cannot close either this note or its enclosing xref.
                    nestedEnd = linkTextEnd(line, i, nestedEnd, currentAttributes);
                }
                if (nestedEnd >= end) { // the macro or passthrough holds the ']' taken as the end, so the text goes on to the next one
                    if (line.charAt(i) == '+') { // a passthrough closed after another macro or link, https://x.io[C++] and https://y.io[C++], would swallow it: the text ends here
                        for (int bracket = line.indexOf('[', end + 1); bracket >= 0 && bracket < nestedEnd; bracket = line.indexOf('[', bracket + 1)) {
                            if (macroStart(line, end + 1, bracket, currentAttributes, true) >= 0) {
                                return end;
                            }
                        }
                    }
                    final int next = scanner.nextUnescaped(line, ']', nestedEnd + 1);
                    if (next < 0) { // the macro or passthrough has the only ']': the text ends there
                        return end;
                    }
                    end = next;
                }
                i = nestedEnd;
            }
            return end;
        }

        private boolean isDirectLink(final String link) {
            return hasLinkScheme(link) || link.startsWith(MAILTO);
        }

        private boolean hasLinkScheme(final String link) {
            for (final var scheme : LINK_SCHEMES) {
                if (link.startsWith(scheme)) {
                    return true;
                }
            }
            return false;
        }

        private int macroStart(final String line, final int start, final int bracket, final Map<String, String> currentAttributes) {
            return macroStart(line, start, bracket, currentAttributes, false);
        }

        private int macroStart(final String line, final int start, final int bracket,
                               final Map<String, String> currentAttributes, final boolean boundaryOnly) {
            if (!genericMacros) {
                if (nativeMacroMatcher == null) {
                    nativeMacroMatcher = NATIVE_MACRO_PREFIX.matcher(line);
                }
                nativeMacroMatcher.region(start, bracket + 1).useTransparentBounds(true);
                while (nativeMacroMatcher.find()) {
                    final int from = nativeMacroMatcher.start();
                    final int protectedFrom = protectedIndices == null ? -1 : protectedIndices.nextSetBit(from);
                    // A nested original pass still owns its closing bracket. Looking for that
                    // boundary must not execute it, or split its typed opaque source range.
                    // The ordinary normal invocation must, however, select its original pass
                    // producer; attribute protection is not a ban on that native builtin.
                    if (boundaryOnly || protectedFrom < 0 || protectedFrom > bracket ||
                            selection.normal() && origins == null && line.startsWith("pass:", from)) {
                        return from;
                    }
                }
                return -1;
            }
            int runStart = bracket;
            while (runStart > start && !Character.isWhitespace(line.charAt(runStart - 1)) && line.charAt(runStart - 1) != '[') {
                runStart--;
            }
            for (int colon = line.indexOf(':', runStart); colon >= 0 && colon < bracket; colon = line.indexOf(':', colon + 1)) {
                int name = colon;
                while (name > runStart && scanner.isMacroNameChar(line.charAt(name - 1))) {
                    name--;
                }
                while (name < colon && line.charAt(name) == '-') { // a name starts with a word character
                    name++;
                }
                if (name < colon) {
                    return name;
                }
            }
            final int firstColon = line.indexOf(':', start);
            if (firstColon < 0 || firstColon >= runStart) { // a target holding blanks needs a colon before the run
                return -1;
            }
            final var macros = currentAttributes.getOrDefault("blank-target-macros",
                    globalAttributes.getOrDefault("blank-target-macros", BLANK_TARGET_MACROS));
            int macroOffset = 0;
            while (macroOffset <= macros.length()) {
                final int comma = macros.indexOf(',', macroOffset);
                final int macroEnd = comma < 0 ? macros.length() : comma;
                final var name = macros.substring(macroOffset, macroEnd);
                macroOffset = macroEnd + 1;
                final var macro = name.strip();
                if (macro.isEmpty()) {
                    continue;
                }
                for (int from = line.indexOf(macro, start); from >= 0 && from < runStart; from = line.indexOf(macro, from + 1)) {
                    final int colon = from + macro.length();
                    if (colon < runStart && line.charAt(colon) == ':' && scanner.isBlankTarget(line, colon + 1, bracket)) {
                        return from;
                    }
                }
            }
            return -1;
        }

        private Element newText(final List<Text.Style> styles, final String value, final Map<String, String> options) {
            return macros ? InlineModel.newText(styles, value, options) : new Text(styles, value, options);
        }

        private void flushText(final List<Element> elements, final String content, final int sourceOffset) {
            // Quote recognition may split a lexical run into several leaves. The owning stage,
            // not a newly created leaf, determines replacement string anchors and LF survival.
            if (content.isEmpty()) {
                return;
            }
            if (!macros) {
                elements.add(newText(List.of(), content, Map.of()));
                return;
            }
            int start = 0;
            while (start < content.length()) {
                final int nextLink = findNextLink(content, start);
                final var emailMatcher = content.indexOf('@', start) < 0 ? null : EMAIL_PATTERN.matcher(content); // no regex without an @
                int nextEmail = -1;
                if (emailMatcher != null) {
                    for (boolean found = emailMatcher.find(start); found; found = emailMatcher.find()) {
                        final int candidate = emailMatcher.start();
                        // mailto needs brackets; its address is not an independent bare email.
                        if ((candidate < MAILTO.length() || !content.startsWith(MAILTO, candidate - MAILTO.length())) &&
                                emailBoundary(elements, content, candidate, emailMatcher.end(), sourceOffset)) {
                            nextEmail = candidate;
                            break;
                        }
                    }
                }
                final int next;
                if (nextLink >= 0 && (nextEmail < 0 || nextLink <= nextEmail)) {
                    next = nextLink;
                } else if (nextEmail >= 0 && (nextLink < 0 || nextEmail < nextLink)) {
                    next = nextEmail;
                } else {
                    next = -1;
                }
                if (next < 0) {
                    elements.add(newText(List.of(), start == 0 ? content : content.substring(start), Map.of()));
                    break;
                }

                final int end;
                boolean angled = false; // `<https://yupiik.io>`: both brackets go
                int angleWidth = 1;
                if (next == nextEmail) {
                    end = emailMatcher.end();
                } else {
                    final int nextSpace = content.indexOf(' ', next);
                    final int nextTab = content.indexOf('\t', next);
                    int nextBlank;
                    if (nextSpace < 0) {
                        nextBlank = nextTab;
                    } else if (nextTab < 0) {
                        nextBlank = nextSpace;
                    } else {
                        nextBlank = Math.min(nextSpace, nextTab);
                    }
                    if (ParsingOptions.physicalLineBoundaries(context.attributes())) {
                        final int newline = content.indexOf('\n', next);
                        if (newline >= 0 && (nextBlank < 0 || newline < nextBlank)) {
                            nextBlank = newline;
                        }
                    }
                    // as asciidoctor, a url after a `<` ends at the first `>` before a blank, whatever follows the `>`,
                    // and both brackets go; without the `<`, a `>` is part of the url, and the brackets around an email stay text
                    // MACROS in a retained invocation consumes SPECIAL_CHARACTERS output.
                    // Match that stage's delimiters, never decode an arbitrary URL or source run.
                    final boolean encodedAngle = next >= start + 4 && content.startsWith("&lt;", next - 4);
                    final int closing = encodedAngle ? content.indexOf("&gt;", next) :
                            next > start && content.charAt(next - 1) == '<' ? content.indexOf('>', next) : -1;
                    if (closing > next && (nextBlank < 0 || closing < nextBlank)) {
                        end = closing;
                        angled = true;
                        angleWidth = encodedAngle ? 4 : 1;
                    } else {
                        end = endOfBareLink(content, next, nextBlank > next ? nextBlank : content.length());
                    }
                }

                final int textEnd = angled ? next - angleWidth :
                        next == nextLink && next > start && content.charAt(next - 1) == '\\' ? next - 1 : next;
                if (start != textEnd) {
                    elements.add(newText(List.of(), content.substring(start, textEnd), Map.of()));
                }

                final var link = content.substring(next, end);
                elements.add(new Link(next == nextEmail ? "mailto:" + link : link,
                        new Text(List.of(), link, Map.of("nowrap", "true")), Map.of()));
                start = angled ? end + angleWidth : end; // after the angle delimiter
                if (start >= content.length()) {
                    break;
                }
            }
        }

        /** Quote edges stand for generated tags, not an email's lexical left boundary.
         * Offsets refer to this invocation's source, never a search for a leaf's contents. */
        private boolean emailBoundary(final List<Element> elements, final String content,
                                      final int from, final int to, final int sourceOffset) {
            final int offset = sourceOffset + from;
            if (origins != null && origins.opaqueRanges().stream().anyMatch(range ->
                    range.start() == offset && range.end() == offset)) {
                return false;
            }
            if (from == 0 && !elements.isEmpty()) {
                final var previous = elements.get(elements.size() - 1);
                if (previous instanceof Link || previous instanceof Code || previous instanceof Paragraph ||
                        previous instanceof Text text && !text.style().isEmpty()) {
                    return false;
                }
            }
            if (offset == 0 && codeContent) {
                return false;
            }
            if (offset > 0) {
                final char previous = context.line().charAt(offset - 1);
                if (scanner.isWordCharacter(previous) || ".:/%+\\-&".contains(String.valueOf(previous)) ||
                        context.line().startsWith("&amp;", offset - 5)) {
                    return false;
                }
            }
            return to == content.length() || !scanner.isWordCharacter(content.charAt(to));
        }

        private int endOfBareLink(final String content, final int from, final int end) {
            int last = end;
            while (last > from && isLinkPunctuation(content.charAt(last - 1))) {
                last--;
            }
            if (last > from && (content.charAt(last - 1) == ';' || content.charAt(last - 1) == ':')) {
                last--;
                while (last > from && content.charAt(last - 1) == ')') { // `(https://yupiik.io);`
                    last--;
                }
            }
            return isBareScheme(content, from, last) ? end : last; // keep bare schemes as they are
        }

        private boolean isLinkPunctuation(final char c) {
            return c == ',' || c == '.' || c == '?' || c == '!' || c == ')';
        }

        private boolean isBareScheme(final String content, final int from, final int to) { // the text is a scheme and nothing else
            for (final var scheme : LINK_SCHEMES) {
                if (scheme.length() == to - from && content.startsWith(scheme, from)) {
                    return true;
                }
            }
            return false;
        }

        private int findNextLink(final String line, final int from) {
            if (line.indexOf("://", from) < 0) {
                return -1;
            }
            int best = -1;
            for (final var scheme : LINK_SCHEMES) {
                final int index = line.indexOf(scheme, from);
                if (index >= 0 && (best < 0 || index < best)) {
                    best = index;
                }
            }
            return !selection.normal() && macros ? eligibleBareLink(line, best) : best;
        }

        private int eligibleBareLink(final String line, final int candidate) {
            int next = candidate;
            while (next >= 0) {
                if (next == 0 || (line.charAt(next - 1) != ':' && line.charAt(next - 1) != '\\' &&
                        !Character.isLetterOrDigit(line.charAt(next - 1)))) {
                    return next;
                }
                int following = -1;
                for (final var scheme : LINK_SCHEMES) {
                    final int index = line.indexOf(scheme, next + 1);
                    if (index >= 0 && (following < 0 || index < following)) {
                        following = index;
                    }
                }
                next = following;
            }
            return -1;
        }

    }

    private Attribute lazyAttribute(final ParsingContext context, final String name, final Set<String> evaluating, final Selection selection) {
        final var remaining = new HashSet<>(selection.families());
        remaining.remove(Family.QUOTES);
        // Nested deferred references keep their established once-only Attribute callbacks.
        final var tail = new Selection(true, remaining);
        final var environment = AttributeEnvironment.copyOf(context.attributes());
        // Capture capabilities and the frozen environment, never the live physical reader/cursor.
        final var deferred = context.sourceCapable() ? context.withLine(context.document(), null, "", context.resolver(), context.includes(),
                environment, context.complex()) : context.lexicalValue("", environment);
        return new Attribute(name, value -> keepLiteralReferences(InlineReplacementStage.finish(new Session(
                deferred.sourceCapable() ? deferred.withLine(deferred.document(), new Reader(List.of(value)), value, deferred.resolver(), deferred.includes(),
                        AttributeEnvironment.copyOf(environment), deferred.complex()) : deferred.lexicalValue(value, AttributeEnvironment.copyOf(environment)),
                tail, PassthroughPolicy.LITERAL, null, deferred.broad(), true).parse(), false), evaluating));
    }

    private List<Element> keepLiteralReferences(final List<Element> elements, final Set<String> evaluating) {
        return elements.stream()
                .map(it -> {
                    if (it instanceof Attribute a) {
                        if (evaluating.contains(a.attribute())) {
                            return new Text(List.of(), '{' + a.attribute() + '}', Map.of());
                        }
                        final var chain = new HashSet<>(evaluating);
                        chain.add(a.attribute());
                        return new Attribute(a.attribute(), value -> keepLiteralReferences(a.evaluator().apply(value), chain));
                    }
                    if (it instanceof Paragraph p) { // the shape a one-line value takes
                        return new Paragraph(keepLiteralReferences(p.children(), evaluating), p.options());
                    }
                    return it;
                })
                .toList();
    }
}

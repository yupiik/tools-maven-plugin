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
package io.yupiik.regex.compiler;

import static java.util.stream.Collectors.joining;

import io.yupiik.regex.api.GeneratedPattern;
import io.yupiik.regex.api.RegexFlags;
import io.yupiik.regex.internal.MatchSupport;
import io.yupiik.regex.internal.UnicodeProperties;
import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntPredicate;
import javax.annotation.processing.AbstractProcessor;
import javax.annotation.processing.RoundEnvironment;
import javax.annotation.processing.SupportedAnnotationTypes;
import javax.annotation.processing.SupportedOptions;
import javax.lang.model.SourceVersion;
import javax.lang.model.element.Element;
import javax.lang.model.element.ElementKind;
import javax.lang.model.element.ExecutableElement;
import javax.lang.model.element.Modifier;
import javax.lang.model.element.TypeElement;
import javax.lang.model.type.TypeKind;
import javax.lang.model.type.TypeMirror;
import javax.tools.Diagnostic;

/**
 * Compiles the {@link GeneratedPattern} members of an interface into a specialized
 * {@code Regex} implementation.
 * <p>
 * One {@code <Enclosing>Impl} class is generated per annotated type; the members are
 * validated first, so an invalid declaration or an unsupported construct fails the build
 * instead of producing code which would not compile.
 * <p>
 * Supported options:
 * <ul>
 *     <li>{@code -Aregex.implSuffix=Impl}, the suffix of the generated class, which must
 *     implement the annotated type.</li>
 *     <li>{@code -Aregex.report=false}, to silence the per member summary.</li>
 * </ul>
 */
@SupportedAnnotationTypes("io.yupiik.regex.api.GeneratedPattern")
@SupportedOptions({RegexProcessor.IMPL_SUFFIX, RegexProcessor.REPORT})
public class RegexProcessor extends AbstractProcessor {
    /** The name of the option which changes the suffix of the generated class. */
    public static final String IMPL_SUFFIX = "regex.implSuffix";
    /** The name of the option which enables the report of the generated code. */
    public static final String REPORT = "regex.report";

    private static final String REGEX_TYPE = "io.yupiik.regex.api.Regex";

    @Override
    public SourceVersion getSupportedSourceVersion() {
        return SourceVersion.latestSupported();
    }

    @Override
    public boolean process(final Set<? extends TypeElement> annotations, final RoundEnvironment round) {
        if (round.processingOver()) {
            return false;
        }
        final var suffix = processingEnv.getOptions().getOrDefault(IMPL_SUFFIX, "Impl");
        final var report = !"false".equalsIgnoreCase(processingEnv.getOptions().getOrDefault(REPORT, "true"));
        final var byType = new LinkedHashMap<TypeElement, List<ExecutableElement>>();
        for (final var annotation : annotations) {
            for (final var element : round.getElementsAnnotatedWith(annotation)) {
                if (element.getKind() != ElementKind.METHOD) {
                    error("@GeneratedPattern is only supported on methods", element);
                    continue;
                }
                final var method = (ExecutableElement) element;
                final var enclosing = (TypeElement) method.getEnclosingElement();
                if (enclosing.getKind() != ElementKind.INTERFACE) {
                    error("@GeneratedPattern methods must be declared in an interface", method);
                    continue;
                }
                byType.computeIfAbsent(enclosing, key -> new ArrayList<>()).add(method);
            }
        }
        for (final var entry : byType.entrySet()) {
            generate(entry.getKey(), entry.getValue(), suffix, report);
        }
        return true;
    }

    private void generate(
            final TypeElement type, final List<ExecutableElement> methods, final String suffix, final boolean report) {
        if (type.getQualifiedName().length() == 0 || !type.getTypeParameters().isEmpty()) {
            error("@GeneratedPattern requires a non-generic top-level or member interface", type);
            return;
        }
        for (Element enclosing = type; enclosing instanceof TypeElement; enclosing = enclosing.getEnclosingElement()) {
            if (enclosing.getModifiers().contains(Modifier.PRIVATE)) {
                error("@GeneratedPattern requires an interface and enclosing types accessible from its package", type);
                return;
            }
        }
        final var elements = processingEnv.getElementUtils();
        final var packageName = elements.getPackageOf(type).getQualifiedName().toString();
        final var relativeName =
                type.getQualifiedName().toString().substring(packageName.isEmpty() ? 0 : packageName.length() + 1);
        final var name = relativeName.replace('.', '_') + suffix;
        if (!SourceVersion.isIdentifier(name) || SourceVersion.isKeyword(name)) {
            error("Invalid generated implementation name; check -Aregex.implSuffix", type);
            return;
        }
        final var compiledPatterns = new LinkedHashMap<PatternKey, CompiledPattern>();
        final var members = new ArrayList<Member>();
        for (final var method : methods) {
            final var member = Member.of(method, this, compiledPatterns);
            if (member != null) {
                members.add(member);
            }
        }
        if (members.isEmpty() || members.size() != methods.size()) {
            return;
        }
        final var source = new Merger(type, members, name, packageName).render(report);
        try {
            final var file = processingEnv
                    .getFiler()
                    .createSourceFile(packageName.isEmpty() ? name : packageName + "." + name, type);
            try (final var writer = new PrintWriter(file.openWriter())) {
                writer.print(source);
            }
        } catch (final IOException e) {
            error("Can't write the generated implementation: " + e.getMessage(), type);
        }
    }

    private void error(final String message, final Element element) {
        processingEnv.getMessager().printMessage(Diagnostic.Kind.ERROR, message, element);
    }

    /**
     * Renders the implementation class of one annotated interface.
     */
    private static final class Merger {
        private final TypeElement type;
        private final List<Member> members;
        private final String name;
        private final String packageName;

        private Merger(
                final TypeElement type, final List<Member> members, final String name, final String packageName) {
            this.type = type;
            this.members = members;
            this.name = name;
            this.packageName = packageName;
        }

        String render(final boolean report) {
            final var out = new StringBuilder(16384);
            if (!packageName.isEmpty()) {
                out.append("package ").append(packageName).append(";\n\n");
            }
            out.append("import io.yupiik.regex.api.Matcher;\n")
                    .append("import io.yupiik.regex.api.Regex;\n")
                    .append("import io.yupiik.regex.internal.CaseFolding;\n")
                    .append("import io.yupiik.regex.internal.CharClass;\n")
                    .append("import io.yupiik.regex.internal.MatchSupport;\n")
                    .append("import io.yupiik.regex.internal.Strings;\n")
                    .append("import io.yupiik.regex.internal.UnicodeProperties;\n")
                    .append("import java.util.Map;\n\n");
            out.append("/**\n")
                    .append(" * Implementation of {@link ")
                    .append(type.getQualifiedName())
                    .append("} generated from its {@code @GeneratedPattern} members.\n")
                    .append(" * <p>\n")
                    .append(" * Do not edit: the class is regenerated at each compilation.\n")
                    .append(" */\n")
                    .append("public final class ")
                    .append(name)
                    .append(" implements ")
                    .append(type.getQualifiedName())
                    .append(" {\n")
                    .append("    public static final ")
                    .append(name)
                    .append(" INSTANCE = new ")
                    .append(name)
                    .append("();\n\n")
                    .append("    private ")
                    .append(name)
                    .append("() {\n")
                    .append("        // no instantiation\n")
                    .append("    }\n");
            final var implementations = new LinkedHashMap<PatternKey, Member>();
            for (final var member : members) {
                final var implementation = implementations.computeIfAbsent(
                        new PatternKey(member.pattern(), member.flags()), key -> member);
                out.append('\n');
                if (report) {
                    out.append("    // ")
                            .append(member.result().body().length())
                            .append(" characters of generated matching code\n");
                }
                if (!member.comments().isEmpty()) {
                    out.append("    /**\n     * ")
                            .append(javadoc(member.comments()).replace("\n", "\n     * "))
                            .append("\n     */\n");
                }
                out.append("    @Override\n");
                if (member.booleanMember()) {
                    out.append("    public boolean ")
                            .append(member.name())
                            .append("(final ")
                            .append(member.parameterType)
                            .append(" candidate) {\n")
                            .append("        final var length = candidate.length();\n")
                            .append(guard(member, "        "))
                            .append("        return ")
                            .append(implementation.implementation())
                            .append(".REGEX.matches(candidate);\n")
                            .append("    }\n");
                } else {
                    out.append("    public ")
                            .append(REGEX_TYPE)
                            .append(" ")
                            .append(member.name())
                            .append("() {\n")
                            .append("        return ")
                            .append(implementation.implementation())
                            .append(".REGEX;\n")
                            .append("    }\n");
                }
            }
            for (final var member : implementations.values()) {
                out.append('\n').append(implementation(member));
            }
            return out.append("}\n").toString();
        }

        private String guard(final Member member, final String indent) {
            final var out = new StringBuilder(128);
            final var min = member.result().minLength();
            final var max = member.result().maxLength();
            final var conditions = new ArrayList<String>();
            if (min > 0) {
                conditions.add("length < " + min);
            }
            if (max != Integer.MAX_VALUE) {
                conditions.add("length > " + max);
            }
            if (!conditions.isEmpty()) {
                out.append(indent)
                        .append("if (")
                        .append(String.join(" || ", conditions))
                        .append(") {\n")
                        .append(indent)
                        .append("    return false;\n")
                        .append(indent)
                        .append("}\n");
            }
            return out.toString();
        }

        private String implementation(final Member member) {
            final var out = new StringBuilder(16384);
            final var implementation = member.implementation();
            final var result = member.result();
            out.append("    /**\n")
                    .append("     * The pattern {@code ")
                    .append(javadoc(member.pattern()))
                    .append("}.\n")
                    .append("     */\n")
                    .append("    private static final class ")
                    .append(implementation)
                    .append(" extends Regex {\n");
            if (!member.namedGroups().isEmpty()) {
                out.append("        private static final Map<String, Integer> NAMED_GROUPS = Map.ofEntries(");
                var first = true;
                for (final var entry : new java.util.TreeMap<>(member.namedGroups()).entrySet()) {
                    if (!first) {
                        out.append(", ");
                    }
                    first = false;
                    out.append("Map.entry(\"")
                            .append(entry.getKey())
                            .append("\", ")
                            .append(entry.getValue())
                            .append(')');
                }
                out.append(");\n");
            }
            out.append("        static final ")
                    .append(implementation)
                    .append(" REGEX = new ")
                    .append(implementation)
                    .append("();\n\n")
                    .append("        private ")
                    .append(implementation)
                    .append("() {\n")
                    .append("            super(")
                    .append(Codegen.stringLiteral(member.pattern()))
                    .append(", ")
                    .append(Arrays.stream(RegexFlags.values())
                            .filter(flag -> (member.flags() & flag.mask()) != 0)
                            .map(flag -> "io.yupiik.regex.api.RegexFlags." + flag.name())
                            .collect(joining(", ", "java.util.Set.of(", ")")))
                    .append(", ")
                    .append(member.groupCount())
                    .append(", ")
                    .append(member.namedGroups().isEmpty() ? "Map.of()" : "NAMED_GROUPS")
                    .append(");\n")
                    .append("        }\n\n")
                    .append("        @Override\n")
                    .append("        public Matcher matcher(final CharSequence input) {\n")
                    .append("            return new State(input);\n")
                    .append("        }\n\n")
                    .append("        @Override\n")
                    .append("        public boolean matches(final CharSequence input) {\n")
                    .append("            final var length = input.length();\n")
                    .append(guard(member, "            "))
                    .append("            return match(input, 0, length);\n")
                    .append("        }\n\n")
                    .append(
                            "        private static boolean match(final CharSequence in, final int from, final int to) {\n");
            if (result.needsCaptures() || result.workSize() > 2 * (member.groupCount() + 1)) {
                // the back references read the captured offsets, so the fast path must record them
                out.append("            final var work = new int[")
                        .append(result.workSize())
                        .append("];\n")
                        .append("            java.util.Arrays.fill(work, -1);\n")
                        .append(
                                result.previousEndSlot() < 0
                                        ? ""
                                        : "            work[" + result.previousEndSlot() + "] = from;\n")
                        .append("            return m$")
                        .append(result.matchesEntry())
                        .append("(in, from, 0, to, true, false, work, 0, null) >= 0;\n");
            } else {
                out.append("            return m$")
                        .append(result.matchesEntry())
                        .append("(in, from, 0, to, true, false, null, 0, null) >= 0;\n");
            }
            out.append("        }\n\n")
                    .append("        private static final class State extends Matcher {\n")
                    .append("            private final int[] state = new int[2];\n")
                    .append(
                            result.workSize() == 2 * (member.groupCount() + 1)
                                    ? ""
                                    : "            private final int[] work = new int[" + result.workSize() + "];\n")
                    .append("            private State(final CharSequence input) {\n")
                    .append("                super(REGEX, input);\n")
                    .append("            }\n\n")
                    .append("            @Override\n")
                    .append("            protected boolean matchAt(final int position) {\n")
                    .append(prepareWork(member))
                    .append(
                            result.previousEndSlot() < 0
                                    ? ""
                                    : "                work[" + result.previousEndSlot() + "] = previousMatchEnd();\n")
                    .append("                state[0] = 0;\n                state[1] = 0;\n")
                    .append("                final var reached = m$")
                    .append(result.entry())
                    .append("(input(), position, regionStart(), regionEnd(), hasAnchoringBounds(),\n")
                    .append("                        hasTransparentBounds(), work, 0, state);\n")
                    .append("                if (state[0] != 0) { markHitEnd(); }\n")
                    .append("                if (state[1] != 0) { markRequireEnd(); }\n")
                    .append(copyGroups(member))
                    .append("                if (reached < 0) {\n")
                    .append("                    return false;\n")
                    .append("                }\n")
                    .append("                groups()[0] = position;\n")
                    .append("                groups()[1] = reached;\n")
                    .append("                return true;\n")
                    .append("            }\n\n")
                    .append("            @Override\n")
                    .append("            protected boolean anchoredMatchAt(final int position) {\n")
                    .append(prepareWork(member))
                    .append(
                            result.previousEndSlot() < 0
                                    ? ""
                                    : "                work[" + result.previousEndSlot() + "] = previousMatchEnd();\n")
                    .append("                state[0] = 0;\n                state[1] = 0;\n")
                    .append("                final var reached = m$")
                    .append(result.anchoredEntry())
                    .append("(input(), position, regionStart(), regionEnd(), hasAnchoringBounds(),\n")
                    .append("                        hasTransparentBounds(), work, 0, state);\n")
                    .append("                if (state[0] != 0) { markHitEnd(); }\n")
                    .append("                if (state[1] != 0) { markRequireEnd(); }\n")
                    .append(copyGroups(member))
                    .append("                if (reached < 0) {\n")
                    .append("                    return false;\n")
                    .append("                }\n")
                    .append("                groups()[0] = position;\n")
                    .append("                groups()[1] = reached;\n")
                    .append("                return true;\n")
                    .append("            }\n");
            final var directCharacters = directReplacementCharacters(member);
            if (directCharacters != null) {
                out.append("\n            @Override\n")
                        .append("            protected String directReplacementCharacters() {\n")
                        .append("                return ")
                        .append(Codegen.stringLiteral(directCharacters))
                        .append(";\n            }\n");
            }
            // Reject-only scanners must not skip failed attempts whose assertion
            // captures can affect a later candidate (including backreferences).
            final var safeSearch = !result.assertionCaptures();
            if (!safeSearch) {
                out.append("\n            @Override\n")
                        .append("            protected boolean retainsSearchCaptures() { return true; }\n");
                if (!result.searchAtStartOnly() && result.searchMinLength() > 0) {
                    out.append("\n            @Override\n")
                            .append("            protected int minimumSearchLength() { return ")
                            .append(result.searchMinLength()).append("; }\n");
                }
            }
            final var searchSkip = safeSearch ? searchSkip(member.ast) : "";
            if (!searchSkip.isEmpty()) {
                out.append(
                                "\n            @Override\n            protected int nextSearchPosition(final int position) {\n")
                        .append("                final var text = input();\n")
                        .append("                final var limit = regionEnd();\n")
                        .append("                var cursor = position;\n")
                        .append("                while (cursor < limit) {\n")
                        .append("                    final var cp = text.charAt(cursor);\n")
                        .append("                    if (!(")
                        .append(searchSkip)
                        .append(")) { break; }\n")
                        .append("                    cursor++;\n                }\n")
                        .append("                return cursor > position ? cursor : position + 1;\n            }\n");
            } else if (result.codePointSearch()) {
                out.append(
                        "\n            @Override\n            protected int nextSearchPosition(final int position) {\n                return position < regionEnd() ? position + Character.charCount(MatchSupport.codePointAt(input(), position, regionEnd())) : position + 1;\n            }\n");
            }
            if (result.searchAtStartOnly()) {
                out.append(
                        "\n            @Override\n            protected boolean searchAtStartOnly() {\n                return true;\n            }\n");
            }
            if (safeSearch && !result.literalPrefix().isEmpty()) {
                out.append('\n')
                        .append("            @Override\n")
                        .append("            protected int scan(final int from, final int to) {\n");
                if (result.literalPrefix().length() > 1) {
                    out.append("                if (to - from < ")
                            .append(result.literalPrefix().length())
                            .append(") { return -1; }\n")
                            .append("                final var text = input();\n")
                            .append("                var candidate = from;\n")
                            .append("                if (text.charAt(from) != ")
                            .append((int) result.literalPrefix().charAt(0))
                            .append(") {\n")
                            .append("                    candidate = Strings.indexOf(text, from + 1, to, ")
                            .append(Codegen.stringLiteral(result.literalPrefix().substring(0, 1)))
                            .append(");\n")
                            .append("                    if (candidate < 0) { return -1; }\n")
                            .append("                }\n")
                            .append("                return Strings.indexOf(text, candidate, to, ");
                } else {
                    out.append("                return Strings.indexOf(input(), from, to, ");
                }
                out.append(Codegen.stringLiteral(result.literalPrefix()))
                        .append(");\n")
                        .append("            }\n");
            }
            final var requiredOffset = requiredOffsetLiteral(member.ast);
            final var fixedProbe = requiredOffset.isEmpty() ? fixedOffsetProbe(member.ast) : null;
            if (safeSearch && result.literalPrefix().isEmpty() && fixedProbe != null) {
                out.append("\n            @Override\n")
                        .append("            protected int scan(final int from, final int to) {\n")
                        .append("                if (to - from <= ")
                        .append(fixedProbe.offset())
                        .append(") { return to; }\n")
                        .append("                if (input().charAt(from + ")
                        .append(fixedProbe.offset())
                        .append(") == ")
                        .append((int) fixedProbe.literal().charAt(0))
                        .append(") { return from; }\n")
                        .append("                final var found = Strings.indexOf(input(), from + ")
                        .append(fixedProbe.offset())
                        .append(", to, ")
                        .append(Codegen.stringLiteral(fixedProbe.literal()))
                        .append(");\n")
                        .append("                return found < 0 ? to : found - ")
                        .append(fixedProbe.offset())
                        .append(";\n            }\n");
            }
            if (safeSearch && result.literalPrefix().isEmpty() && !requiredOffset.isEmpty()) {
                out.append("\n            @Override\n")
                        .append("            protected int scan(final int from, final int to) {\n")
                        .append("                if (from >= to) { return to; }\n")
                        .append("                final var text = input();\n")
                        .append("                final var found = Strings.indexOf(text, from + 1, to, ")
                        .append(Codegen.stringLiteral(requiredOffset))
                        .append(");\n")
                        .append("                if (found < 0) { return to; }\n")
                        .append("                final var preceding = found - 1;\n")
                        .append(
                                "                return preceding > from && Character.isLowSurrogate(text.charAt(preceding))\n")
                        .append("                        && Character.isHighSurrogate(text.charAt(preceding - 1))\n")
                        .append("                        ? preceding - 1 : preceding;\n")
                        .append("            }\n");
            }
            if (safeSearch && result.literalPrefix().isEmpty() && requiredOffset.isEmpty() && fixedProbe == null) {
                final var leading = leadingAscii(member.ast);
                if (leading != null && !leading.nullable() && (leading.low() != -1L || leading.high() != -1L)) {
                    out.append("\n            @Override\n")
                            .append("            protected int scan(final int from, final int to) {\n")
                            .append("                final var text = input();\n")
                            .append("                var cursor = from;\n")
                            .append("                while (cursor < to) {\n")
                            .append("                    final var cp = text.charAt(cursor);\n")
                            .append("                    if (cp >= 128 || (((cp < 64 ? ")
                            .append(leading.low())
                            .append("L : ")
                            .append(leading.high())
                            .append("L) >>> cp) & 1L) != 0) { return cursor; }\n")
                            .append("                    cursor++;\n")
                            .append("                }\n")
                            .append("                return to;\n")
                            .append("            }\n");
                }
            }
            out.append("        }\n").append(result.body()).append("    }\n");
            return out.toString();
        }

        private String prepareWork(final Member member) {
            if (member.result().workSize() == 2 * (member.groupCount() + 1)) {
                return "                final var work = groups();\n";
            }
            return "                System.arraycopy(groups(), 0, work, 0, groups().length);\n"
                    + "                java.util.Arrays.fill(work, groups().length, work.length, 0);\n";
        }

        private static String directReplacementCharacters(final Member member) {
            // Do not unwrap groups, sequences or quantifiers. Inline flag syntax
            // is excluded too, even when the parser can simplify it away.
            if (member.flags() != 0
                    || member.groupCount() != 0
                    || member.pattern().contains("(?")) {
                return null;
            }
            final var characters = new StringBuilder(16);
            if (member.ast instanceof Ast.Literal literal && !literal.ignoreCase() && !literal.unicodeCase()) {
                return addDirectRange(characters, literal.codePoint(), literal.codePoint())
                        ? characters.toString()
                        : null;
            }
            if (!(member.ast instanceof Ast.CharClass cc)
                    || cc.negated()
                    || cc.ignoreCase()
                    || cc.unicodeCase()
                    || cc.unicodeCharacterClass()
                    || cc.elements().size() > 16) {
                return null;
            }
            for (final var element : cc.elements()) {
                if (element instanceof Ast.ClassElement.Single single) {
                    if (!addDirectRange(characters, single.codePoint(), single.codePoint())) {
                        return null;
                    }
                } else if (element instanceof Ast.ClassElement.Range range) {
                    if (!addDirectRange(characters, range.start(), range.end())) {
                        return null;
                    }
                } else {
                    return null;
                }
            }
            return characters.isEmpty() ? null : characters.toString();
        }

        private static boolean addDirectRange(final StringBuilder characters, final int start, final int end) {
            if (start < 0
                    || end > Character.MAX_VALUE
                    || end < start
                    || end - start >= 16
                    || start <= Character.MAX_SURROGATE && end >= Character.MIN_SURROGATE) {
                return false;
            }
            for (var cp = start; cp <= end; cp++) {
                final var value = String.valueOf((char) cp);
                if (!characters.toString().contains(value)) {
                    if (characters.length() == 16) {
                        return false;
                    }
                    characters.append((char) cp);
                }
            }
            return true;
        }

        private String copyGroups(final Member member) {
            return member.result().workSize() == 2 * (member.groupCount() + 1)
                    ? ""
                    : "                System.arraycopy(work, 0, groups(), 0, groups().length);\n";
        }

        private record FixedOffsetProbe(int offset, String literal) {}

        // One reject-only probe: the first literal after a proved fixed UTF-16 prefix.
        // These are analysis/code-size budgets, not claims about selectivity or speed.
        private static FixedOffsetProbe fixedOffsetProbe(final Ast ast) {
            final var nodes = new ArrayList<Ast>();
            offsetNodes(ast, nodes);
            final var budget = new int[] {256};
            var offset = 0;
            for (var index = 0; index < nodes.size(); index++) {
                if (offset > 0 && nodes.get(index) instanceof Ast.Literal) {
                    final var literal = new StringBuilder();
                    for (var next = index; next < nodes.size() && literal.length() < 256; next++) {
                        if (!(nodes.get(next) instanceof Ast.Literal value)) {
                            break;
                        }
                        if (fixedUtf16Width(value, budget) != 1) {
                            return null;
                        }
                        literal.append((char) value.codePoint());
                    }
                    return new FixedOffsetProbe(offset, literal.toString());
                }
                final var width = fixedUtf16Width(nodes.get(index), budget);
                if (width <= 0 || width > 1024 - offset) {
                    return null;
                }
                offset += width;
            }
            return null;
        }

        // Deliberately do not use Ast.minLength/maxLength: class and dot widths
        // are code-point dependent. Unknown classes, assertions and nullable nodes stop proof.
        private static int fixedUtf16Width(final Ast ast, final int[] budget) {
            if (--budget[0] < 0) {
                return -1;
            }
            if (ast instanceof Ast.Literal literal) {
                return !literal.ignoreCase()
                                && !literal.unicodeCase()
                                && bmpRange(literal.codePoint(), literal.codePoint())
                        ? 1
                        : -1;
            }
            if (ast instanceof Ast.CharClass cc) {
                if (cc.negated()
                        || cc.ignoreCase()
                        || cc.unicodeCase()
                        || cc.unicodeCharacterClass()
                        || cc.elements().isEmpty()) {
                    return -1;
                }
                for (final var element : cc.elements()) {
                    if (--budget[0] < 0) {
                        return -1;
                    }
                    if (element instanceof Ast.ClassElement.Single single) {
                        if (!bmpRange(single.codePoint(), single.codePoint())) {
                            return -1;
                        }
                    } else if (element instanceof Ast.ClassElement.Range range) {
                        if (!bmpRange(range.start(), range.end())) {
                            return -1;
                        }
                    } else {
                        return -1;
                    }
                }
                return 1;
            }
            if (ast instanceof Ast.Group group && group.kind() != Ast.GroupKind.ATOMIC) {
                return fixedUtf16Width(group.node(), budget);
            }
            if (ast instanceof Ast.Sequence sequence) {
                var width = 0;
                for (final var child : sequence.nodes()) {
                    final var next = fixedUtf16Width(child, budget);
                    if (next <= 0 || next > 1024 - width) {
                        return -1;
                    }
                    width += next;
                }
                return width == 0 ? -1 : width;
            }
            if (ast instanceof Ast.Quantifier repeat && repeat.min() > 0 && repeat.min() == repeat.max()) {
                final var width = fixedUtf16Width(repeat.node(), budget);
                return width > 0 && repeat.min() <= 1024 / width ? width * repeat.min() : -1;
            }
            return -1;
        }

        private static boolean bmpRange(final int start, final int end) {
            return start >= 0
                    && end >= start
                    && end <= Character.MAX_VALUE
                    && (end < Character.MIN_SURROGATE || start > Character.MAX_SURROGATE);
        }

        // Only discard candidates whose first consuming atom cannot be followed by
        // the required literal. No assertions or variable-length prefixes are crossed.
        // Group boundaries are harmless here: matchAt still records every capture.
        private static String requiredOffsetLiteral(final Ast ast) {
            final var nodes = new ArrayList<Ast>();
            offsetNodes(ast, nodes);
            if (nodes.size() < 2
                    || !(nodes.get(0) instanceof Ast.Dot
                            || nodes.get(0) instanceof Ast.CharClass cc && !cc.ignoreCase())) {
                return "";
            }
            final var literal = new StringBuilder();
            for (var index = 1; index < nodes.size(); index++) {
                if (!(nodes.get(index) instanceof Ast.Literal value)) {
                    break;
                }
                if (value.ignoreCase()
                        || !Character.isBmpCodePoint(value.codePoint())
                        || Character.isSurrogate((char) value.codePoint())) {
                    return "";
                }
                literal.append((char) value.codePoint());
            }
            return literal.toString();
        }

        private static void offsetNodes(final Ast ast, final List<Ast> nodes) {
            if (ast instanceof Ast.Sequence sequence) {
                for (final var child : sequence.nodes()) {
                    offsetNodes(child, nodes);
                }
            } else if (ast instanceof Ast.Group group && group.kind() != Ast.GroupKind.ATOMIC) {
                offsetNodes(group.node(), nodes);
            } else {
                nodes.add(ast);
            }
        }

        // A necessary FIRST set, not a second matcher. Non-ASCII positions (including
        // every surrogate) and the region end are always left to matchAt, preserving
        // code-point stepping, split-pair bounds and the matcher's end-state reporting.
        // Unknown/side-effecting leading constructs disable the filter. In particular,
        // do not cross lookaheads, end/word assertions, or capturing lookbehinds.
        private static LeadingAscii leadingAscii(final Ast ast) {
            if (ast instanceof Ast.Literal literal) {
                return literal.ignoreCase() ? null : ascii(cp -> cp == literal.codePoint());
            }
            if (ast instanceof Ast.CharClass cc) {
                final var predicate = asciiClass(cc);
                return predicate == null ? null : ascii(predicate);
            }
            if (ast instanceof Ast.Group group) {
                return leadingAscii(group.node());
            }
            if (ast instanceof Ast.Quantifier repeat) {
                final var child = leadingAscii(repeat.node());
                return child == null
                        ? null
                        : new LeadingAscii(child.low(), child.high(), repeat.min() == 0 || child.nullable());
            }
            if (ast instanceof Ast.Sequence sequence) {
                var leading = new LeadingAscii(0, 0, true);
                for (final var child : sequence.nodes()) {
                    final var next = leadingAscii(child);
                    if (next == null) {
                        return null;
                    }
                    leading =
                            new LeadingAscii(leading.low() | next.low(), leading.high() | next.high(), next.nullable());
                    if (!next.nullable()) {
                        break;
                    }
                }
                return leading;
            }
            if (ast instanceof Ast.Alternation alternation) {
                var leading = new LeadingAscii(0, 0, false);
                for (final var alternative : alternation.alternatives()) {
                    final var next = leadingAscii(alternative);
                    if (next == null) {
                        return null;
                    }
                    leading = new LeadingAscii(
                            leading.low() | next.low(),
                            leading.high() | next.high(),
                            leading.nullable() || next.nullable());
                }
                return leading;
            }
            if (ast instanceof Ast.Anchor anchor
                            && (anchor.kind() == Ast.AnchorKind.BEGIN_INPUT || anchor.kind() == Ast.AnchorKind.CARET)
                    || ast instanceof Ast.Lookaround lookaround
                            && lookaround.kind() == Ast.LookaroundKind.BEHIND
                            && (lookaround.node() instanceof Ast.Literal
                                    || lookaround.node() instanceof Ast.CharClass)) {
                // A single consuming lookbehind atom cannot read past the assertion
                // position, and neither it nor a start anchor can retain captures.
                return new LeadingAscii(0, 0, true);
            }
            return null;
        }

        private static LeadingAscii ascii(final IntPredicate predicate) {
            long low = 0;
            long high = 0;
            try {
                for (var cp = 0; cp < 128; cp++) {
                    if (predicate.test(cp)) {
                        if (cp < 64) {
                            low |= 1L << cp;
                        } else {
                            high |= 1L << cp;
                        }
                    }
                }
            } catch (final UnsupportedOperationException unavailableProperty) {
                // A Java 17 processor can emit Java 21-only property calls without
                // evaluating them itself. Such properties must retain the runtime path.
                return null;
            }
            return new LeadingAscii(low, high, false);
        }

        private static IntPredicate asciiClass(final Ast.CharClass cc) {
            if (cc.ignoreCase()) {
                return null;
            }
            IntPredicate union = cp -> false;
            for (final var element : cc.elements()) {
                final IntPredicate part;
                if (element instanceof Ast.ClassElement.Single single) {
                    part = cp -> cp == single.codePoint();
                } else if (element instanceof Ast.ClassElement.Range range) {
                    part = cp -> cp >= range.start() && cp <= range.end();
                } else if (element instanceof Ast.ClassElement.Property property) {
                    final var propertyTest = UnicodeProperties.of(property.name(), cc.unicodeCharacterClass());
                    part = property.negated() ? propertyTest.negate() : propertyTest;
                } else if (element instanceof Ast.ClassElement.Predefined predefined) {
                    // The Unicode and ASCII definitions agree on all ASCII inputs.
                    part = switch (predefined.name()) {
                        case "d" -> cp -> cp >= '0' && cp <= '9';
                        case "D" -> cp -> cp < '0' || cp > '9';
                        case "w" -> MatchSupport::isAsciiWord;
                        case "W" -> cp -> !MatchSupport.isAsciiWord(cp);
                        case "s" -> MatchSupport::isAsciiSpace;
                        case "S" -> cp -> !MatchSupport.isAsciiSpace(cp);
                        case "h" -> cp -> cp == '\t' || cp == ' ';
                        case "H" -> cp -> cp != '\t' && cp != ' ';
                        case "v", "R" -> MatchSupport::isVerticalSpace;
                        case "V" -> cp -> !MatchSupport.isVerticalSpace(cp);
                        default -> null;
                    };
                } else if (element instanceof Ast.ClassElement.Nested nested) {
                    part = asciiClass(nested.charClass());
                } else if (element instanceof Ast.ClassElement.Intersection intersection) {
                    IntPredicate operands = cp -> true;
                    for (final var operand : intersection.operands()) {
                        final var predicate = asciiClass(operand);
                        if (predicate == null) {
                            return null;
                        }
                        operands = operands.and(predicate);
                    }
                    part = operands;
                } else {
                    return null;
                }
                if (part == null) {
                    return null;
                }
                union = union.or(part);
            }
            return cc.negated() ? union.negate() : union;
        }

        private record LeadingAscii(long low, long high, boolean nullable) {}

        private static String searchSkip(final Ast ast) {
            // If a nonempty ASCII run is followed by a literal outside its class,
            // only the end of that run can satisfy the continuation. After failure,
            // retrying inside the same run cannot discover another match.
            if (!(ast instanceof Ast.Sequence sequence)
                    || sequence.nodes().size() < 2
                    || !(sequence.nodes().get(0) instanceof Ast.Quantifier repeat)
                    || repeat.min() < 1
                    || repeat.max() != Integer.MAX_VALUE
                    || repeat.kind() != Ast.QuantifierKind.GREEDY
                    || !(repeat.node() instanceof Ast.CharClass cc)
                    || cc.negated()
                    || cc.ignoreCase()
                    || !(sequence.nodes().get(1) instanceof Ast.Literal literal)
                    || literal.ignoreCase()) {
                return "";
            }
            final var tests = new ArrayList<String>();
            for (final var element : cc.elements()) {
                if (element instanceof Ast.ClassElement.Single single && single.codePoint() < 128) {
                    if (literal.codePoint() == single.codePoint()) {
                        return "";
                    }
                    tests.add("cp == " + single.codePoint());
                } else if (element instanceof Ast.ClassElement.Range range && range.end() < 128) {
                    if (literal.codePoint() >= range.start() && literal.codePoint() <= range.end()) {
                        return "";
                    }
                    tests.add("(cp >= " + range.start() + " && cp <= " + range.end() + ")");
                } else if (element instanceof Ast.ClassElement.Predefined predefined && !predefined.unicode()) {
                    final var delimiter = literal.codePoint();
                    switch (predefined.name()) {
                        case "w" -> {
                            if (delimiter >= 'a' && delimiter <= 'z'
                                    || delimiter >= 'A' && delimiter <= 'Z'
                                    || delimiter >= '0' && delimiter <= '9'
                                    || delimiter == '_') {
                                return "";
                            }
                            tests.add("MatchSupport.isAsciiWord(cp)");
                        }
                        case "d" -> {
                            if (delimiter >= '0' && delimiter <= '9') {
                                return "";
                            }
                            tests.add("(cp >= '0' && cp <= '9')");
                        }
                        default -> {
                            return "";
                        }
                    }
                } else {
                    return "";
                }
            }
            return String.join(" || ", tests);
        }

        private static String javadoc(final String value) {
            return value.replace("&", "&amp;")
                    .replace("<", "&lt;")
                    .replace("*/", "*&#47;")
                    .replace("\\", "&#92;");
        }
    }

    private record PatternKey(String pattern, int flags) {}

    private record CompiledPattern(Parser.ParseResult parsed, Codegen.Result result) {}

    /**
     * One annotated method.
     */
    static final class Member {
        private final String name;
        private final String pattern;
        private final int flags;
        private final String comments;
        private final boolean booleanMember;
        private String parameterType;
        private final Codegen.Result result;
        private final int groupCount;
        private final Map<String, Integer> namedGroups;
        private final Ast ast;

        private Member(
                final String name,
                final String pattern,
                final int flags,
                final String comments,
                final boolean booleanMember,
                final Codegen.Result result,
                final int groupCount,
                final Map<String, Integer> namedGroups,
                final Ast ast) {
            this.name = name;
            this.pattern = pattern;
            this.flags = flags;
            this.comments = comments;
            this.booleanMember = booleanMember;
            this.result = result;
            this.groupCount = groupCount;
            this.namedGroups = namedGroups;
            this.ast = ast;
        }

        String name() {
            return name;
        }

        String pattern() {
            return pattern;
        }

        int flags() {
            return flags;
        }

        String comments() {
            return comments;
        }

        boolean booleanMember() {
            return booleanMember;
        }

        Codegen.Result result() {
            return result;
        }

        int groupCount() {
            return groupCount;
        }

        Map<String, Integer> namedGroups() {
            return namedGroups;
        }

        String implementation() {
            return name
                    + (booleanMember
                            ? ("java.lang.String".equals(parameterType) ? "$StringTestRegex" : "$CharsTestRegex")
                            : "$Regex");
        }

        static Member of(
                final ExecutableElement method,
                final RegexProcessor processor,
                final Map<PatternKey, CompiledPattern> compiledPatterns) {
            final var annotation = method.getAnnotation(GeneratedPattern.class);
            if (annotation == null) {
                processor.error("Missing @GeneratedPattern", method);
                return null;
            }
            if (!method.getModifiers().contains(Modifier.ABSTRACT)) {
                processor.error("@GeneratedPattern methods must be abstract", method);
                return null;
            }
            final var returnType = method.getReturnType();
            final var booleanMember = returnType.getKind() == TypeKind.BOOLEAN;
            if (!booleanMember && !isRegex(returnType)) {
                processor.error("@GeneratedPattern methods must return " + REGEX_TYPE + " or boolean", method);
                return null;
            }
            if ((!booleanMember && !method.getParameters().isEmpty())
                    || (booleanMember
                            && (method.getParameters().size() != 1
                                    || !(method.getParameters()
                                                    .get(0)
                                                    .asType()
                                                    .toString()
                                                    .equals("java.lang.CharSequence")
                                            || method.getParameters()
                                                    .get(0)
                                                    .asType()
                                                    .toString()
                                                    .equals("java.lang.String"))))) {
                processor.error(
                        "@GeneratedPattern requires Regex method() or boolean method(CharSequence|String)", method);
                return null;
            }
            if (!method.getTypeParameters().isEmpty()) {
                processor.error("@GeneratedPattern methods must not be generic", method);
                return null;
            }
            final var pattern = annotation.value();
            final var flags =
                    Arrays.stream(annotation.flags()).mapToInt(RegexFlags::mask).reduce(0, (a, b) -> a | b);
            try {
                final var key = new PatternKey(pattern, flags);
                var compiled = compiledPatterns.get(key);
                if (compiled == null) {
                    final var parsed = Parser.parse(pattern, flags);
                    final var result =
                            Codegen.of(pattern, flags, parsed.ast(), parsed.groupCount(), parsed.namedGroups());
                    compiled = new CompiledPattern(parsed, result);
                    compiledPatterns.put(key, compiled);
                }
                final var parsed = compiled.parsed();
                final var member = new Member(
                        method.getSimpleName().toString(),
                        pattern,
                        flags,
                        annotation.comments(),
                        booleanMember,
                        compiled.result(),
                        parsed.groupCount(),
                        parsed.namedGroups(),
                        parsed.ast());
                member.parameterType =
                        booleanMember ? method.getParameters().get(0).asType().toString() : "";
                return member;
            } catch (final Parser.PatternSyntaxException e) {
                processor.error("Invalid pattern: " + e.detailedMessage(), method);
                return null;
            } catch (final IllegalArgumentException e) {
                processor.error("Invalid pattern: " + e.getMessage(), method);
                return null;
            } catch (final UnsupportedOperationException e) {
                processor.error("Unsupported pattern: " + e.getMessage(), method);
                return null;
            }
        }

        private static boolean isRegex(final TypeMirror type) {
            return type.toString().equals(REGEX_TYPE);
        }
    }
}

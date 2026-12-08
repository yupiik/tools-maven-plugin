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
package io.yupiik.asciidoc.conformance.structure;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Offline serialized-tree contract, NOT an HTML5 tree builder or a CSS/visual equivalence test.
 * Explicit balanced HTML in a deliberately bounded schema is accepted; repairs are never guessed.
 * Discarded text is newline-containing indentation in block-only structural containers, plus
 * fragment-edge whitespace adjoining block elements (never whitespace inside text-bearing elements).
 * Attribute values (including class order/style), mixed text, inline gaps and code are exact after
 * character-reference decoding. Unsupported syntax fails closed, even when both inputs are identical.
 */
public final class HtmlStructure {
    private static final Set<String> VOID = Set.of("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr");
    private static final Set<String> BLOCK = Set.of("address", "article", "aside", "blockquote", "caption", "col", "colgroup", "dd", "details", "div", "dl", "dt", "fieldset", "figcaption", "figure", "footer", "form", "h1", "h2", "h3", "h4", "h5", "h6", "header", "hr", "li", "main", "nav", "ol", "p", "pre", "section", "summary", "table", "tbody", "td", "tfoot", "th", "thead", "tr", "ul");
    private static final Set<String> INLINE = Set.of("a", "abbr", "b", "bdi", "bdo", "br", "button", "cite", "code", "del", "dfn", "em", "i", "img", "input", "ins", "kbd", "label", "mark", "q", "s", "samp", "small", "span", "strong", "sub", "sup", "time", "u", "var", "wbr");
    private static final Set<String> CONTAINERS = Set.of("#fragment", "article", "aside", "blockquote", "colgroup", "dd", "details", "div", "dl", "fieldset", "figure", "footer", "form", "header", "li", "main", "nav", "ol", "section", "table", "tbody", "td", "tfoot", "th", "thead", "tr", "ul");
    private static final Set<String> PRESERVE = Set.of("pre", "code", "kbd", "samp");
    private static final Map<String, Set<String>> CHILDREN = Map.of(
            "table", Set.of("caption", "colgroup", "thead", "tbody", "tfoot", "tr"),
            "colgroup", Set.of("col"), "thead", Set.of("tr"), "tbody", Set.of("tr"), "tfoot", Set.of("tr"),
            "tr", Set.of("td", "th"), "ul", Set.of("li"), "ol", Set.of("li"), "dl", Set.of("dt", "dd"));
    // Bounded, case-sensitive vocabulary checked against https://html.spec.whatwg.org/entities.json.
    // These are character identities, not typography substitutions or a browser entity parser.
    private static final Map<String, String> ENTITIES = Map.ofEntries(
            Map.entry("amp", "&"), Map.entry("lt", "<"), Map.entry("gt", ">"), Map.entry("quot", "\""),
            Map.entry("apos", "'"), Map.entry("nbsp", "\u00a0"), Map.entry("aacute", "\u00e1"),
            Map.entry("copy", "\u00a9"), Map.entry("reg", "\u00ae"), Map.entry("trade", "\u2122"),
            Map.entry("hellip", "\u2026"), Map.entry("ndash", "\u2013"), Map.entry("mdash", "\u2014"),
            Map.entry("lsquo", "\u2018"), Map.entry("rsquo", "\u2019"),
            Map.entry("ldquo", "\u201c"), Map.entry("rdquo", "\u201d"), Map.entry("thinsp", "\u2009"),
            Map.entry("larr", "\u2190"), Map.entry("rarr", "\u2192"),
            Map.entry("lArr", "\u21d0"), Map.entry("rArr", "\u21d2"));

    private HtmlStructure() {
        // no instances
    }

    public enum Status { MATCH, DIFFERENT, UNSUPPORTED }

    public record Comparison(Status status, String detail) {
    }

    public static Comparison compare(final String expected, final String actual) {
        final Element left;
        final Element right;
        try {
            left = new Tokenizer(expected).parse();
        } catch (final IllegalArgumentException e) {
            return new Comparison(Status.UNSUPPORTED, "expected: " + e.getMessage());
        }
        try {
            right = new Tokenizer(actual).parse();
        } catch (final IllegalArgumentException e) {
            return new Comparison(Status.UNSUPPORTED, "actual: " + e.getMessage());
        }
        final var difference = difference(left, right, "/fragment");
        return difference == null ? new Comparison(Status.MATCH, "serialized-tree contract matched; NOT browser/CSS parity") :
                new Comparison(Status.DIFFERENT, difference);
    }

    private static String difference(final Node expected, final Node actual, final String path) {
        if (expected instanceof Text left && actual instanceof Text right) {
            return left.value.equals(right.value) ? null : path + ": text expected " + visible(left.value) + " but was " + visible(right.value);
        }
        if (expected instanceof Element left && actual instanceof Element right) {
            if (!left.name.equals(right.name)) {
                return path + ": element expected <" + left.name + "> but was <" + right.name + ">";
            }
            if (!left.attributes.equals(right.attributes)) {
                return path + ": attributes expected " + visible(left.attributes.toString()) + " but were " + visible(right.attributes.toString());
            }
            if (left.children.size() != right.children.size()) {
                return path + ": child count expected " + left.children.size() + " but was " + right.children.size();
            }
            for (int i = 0; i < left.children.size(); i++) {
                final var child = left.children.get(i);
                final var result = difference(child, right.children.get(i), path + '/' + (child instanceof Element e ? e.name : "text-or-comment") + '[' + (i + 1) + ']');
                if (result != null) {
                    return result;
                }
            }
            return null;
        }
        return expected.equals(actual) ? null : path + ": expected " + visible(expected.toString()) + " but was " + visible(actual.toString());
    }

    private static String visible(final String text) {
        final var escaped = text.replace("\\", "\\\\").replace("\r", "\\r").replace("\n", "\\n").replace("\t", "\\t");
        return escaped.length() > 240 ? escaped.substring(0, 240) + "..." : escaped;
    }

    private sealed interface Node permits Element, Text, Comment {
    }

    private record Element(String name, Map<String, String> attributes, List<Node> children) implements Node {
    }

    private record Text(String value, boolean sourceWhitespace) implements Node {
    }

    private record Comment(String value) implements Node {
    }

    private static boolean whitespace(final String value) {
        return value.chars().allMatch(c -> whitespace((char) c));
    }

    private static boolean whitespace(final char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\f';
    }

    private static List<Node> indentation(final Element element, final boolean preserve) {
        if (preserve || !CONTAINERS.contains(element.name) || element.children.stream().noneMatch(Element.class::isInstance)) {
            return element.children;
        }
        // Mixed content or inline children make every text node significant, even whitespace-only ones.
        if (element.children.stream().anyMatch(node -> node instanceof Text t && !t.sourceWhitespace ||
                node instanceof Element e && !BLOCK.contains(e.name) || node instanceof Comment)) {
            return element.children;
        }
        final var result = new ArrayList<Node>();
        for (int i = 0; i < element.children.size(); i++) {
            final var node = element.children.get(i);
            final var fragmentEdge = element.name.equals("#fragment") && (i == 0 || i == element.children.size() - 1);
            if (!(node instanceof Text t && t.sourceWhitespace &&
                    (fragmentEdge || t.value.contains("\n") || t.value.contains("\r")))) {
                result.add(node);
            }
        }
        return result;
    }

    private static final class Tokenizer {
        private final String html;
        private int cursor;

        private Tokenizer(final String html) {
            this.html = html;
        }

        private Element parse() {
            if (html.indexOf('\0') != -1) {
                throw error("NUL is outside the contract");
            }
            return element("#fragment", Map.of(), false, new ArrayList<>());
        }

        private Element element(final String name, final Map<String, String> attributes, final boolean inheritedPreserve,
                                final List<String> ancestors) {
            if (ancestors.size() > 256) {
                throw error("nesting exceeds 256");
            }
            final var children = new ArrayList<Node>();
            final var preserve = inheritedPreserve || PRESERVE.contains(name) || attributes.containsKey("style") || attributes.containsKey("xml:space");
            boolean closed = "#fragment".equals(name);
            while (cursor < html.length()) {
                if (html.startsWith("</", cursor)) {
                    cursor += 2;
                    final var end = name();
                    space();
                    expect('>');
                    if (!end.equals(name)) {
                        throw error("closing </" + end + "> does not match <" + name + ">");
                    }
                    closed = true;
                    break;
                }
                if (html.startsWith("<!--", cursor)) {
                    final var end = html.indexOf("-->", cursor + 4);
                    if (end < 0 || html.substring(cursor + 4, end).contains("--")) {
                        throw error("invalid/unclosed comment");
                    }
                    children.add(new Comment(html.substring(cursor + 4, end)));
                    cursor = end + 3;
                } else if (html.charAt(cursor) == '<') {
                    cursor++;
                    final var tag = name();
                    if (!BLOCK.contains(tag) && !INLINE.contains(tag) && !VOID.contains(tag)) {
                        throw error("unsupported element <" + tag + ">");
                    }
                    validateChild(name, tag, ancestors);
                    final var attrs = new TreeMap<String, String>();
                    boolean selfClosing = false;
                    while (true) {
                        final var before = cursor;
                        space();
                        if (take('>')) {
                            break;
                        }
                        if (take('/')) {
                            expect('>');
                            selfClosing = true;
                            break;
                        }
                        if (before == cursor) {
                            throw error("attribute separator required");
                        }
                        final var key = name();
                        final var afterKey = cursor;
                        space();
                        final String value;
                        if (take('=')) {
                            value = attribute();
                        } else {
                            cursor = afterKey;
                            value = "";
                        }
                        if (attrs.putIfAbsent(key, value) != null) {
                            throw error("duplicate attribute " + key);
                        }
                    }
                    if (selfClosing && !VOID.contains(tag)) {
                        throw error("self-closing non-void <" + tag + "> needs HTML5 repair");
                    }
                    if (VOID.contains(tag)) {
                        children.add(new Element(tag, attrs, List.of()));
                    } else {
                        final var lineage = new ArrayList<>(ancestors);
                        lineage.add(name);
                        children.add(element(tag, attrs, preserve, lineage));
                    }
                } else {
                    final var start = cursor;
                    while (cursor < html.length() && html.charAt(cursor) != '<') {
                        cursor++;
                    }
                    final var raw = html.substring(start, cursor);
                    final var text = decode(raw);
                    if (CHILDREN.containsKey(name) && !whitespace(text)) {
                        throw error("text under <" + name + "> needs HTML5 repair");
                    }
                    children.add(new Text(text, whitespace(raw)));
                }
            }
            if (!closed || "#fragment".equals(name) && cursor != html.length()) {
                throw error("unclosed element or unexpected closing tag: " + name);
            }
            final var result = new Element(name, Map.copyOf(attributes), children);
            return new Element(name, result.attributes, indentation(result, preserve));
        }

        private void validateChild(final String parent, final String child, final List<String> ancestors) {
            if (CHILDREN.containsKey(parent) && !CHILDREN.get(parent).contains(child) ||
                    (child.equals("li") && !Set.of("ul", "ol").contains(parent)) ||
                    (Set.of("td", "th").contains(child) && !parent.equals("tr")) ||
                    (child.equals("tr") && !Set.of("table", "thead", "tbody", "tfoot").contains(parent)) ||
                    (Set.of("colgroup", "thead", "tbody", "tfoot", "caption").contains(child) && !parent.equals("table")) ||
                    (child.equals("col") && !parent.equals("colgroup")) ||
                    (Set.of("dt", "dd").contains(child) && !parent.equals("dl")) ||
                    (BLOCK.contains(child) && (parent.equals("p") || ancestors.contains("p"))) ||
                    (child.equals("a") && (parent.equals("a") || ancestors.contains("a")))) {
                throw error("<" + child + "> under <" + parent + "> needs HTML5 repair");
            }
        }

        private String attribute() {
            space();
            if (cursor >= html.length()) {
                throw error("missing attribute value");
            }
            final char quote = html.charAt(cursor);
            final int start;
            if (quote == '\'' || quote == '"') {
                start = ++cursor;
                while (cursor < html.length() && html.charAt(cursor) != quote) {
                    cursor++;
                }
                if (cursor == html.length()) {
                    throw error("unclosed attribute");
                }
                final var result = decode(html.substring(start, cursor));
                cursor++;
                return result;
            }
            start = cursor;
            while (cursor < html.length() && !whitespace(html.charAt(cursor)) && html.charAt(cursor) != '>') {
                final char c = html.charAt(cursor);
                if (c == '"' || c == '\'' || c == '<' || c == '=' || c == '`') {
                    throw error("invalid unquoted attribute");
                }
                cursor++;
            }
            if (start == cursor) {
                throw error("missing attribute value");
            }
            return decode(html.substring(start, cursor));
        }

        private String decode(final String value) {
            final var result = new StringBuilder();
            for (int i = 0; i < value.length(); i++) {
                final char c = value.charAt(i);
                if (c != '&') {
                    result.append(c);
                    continue;
                }
                // Bare ampersands are literal only when they cannot start a reference.
                if (i + 1 == value.length() || !Character.isLetterOrDigit(value.charAt(i + 1)) && value.charAt(i + 1) != '#') {
                    result.append(c);
                    continue;
                }
                final var end = value.indexOf(';', i + 1);
                if (end < 0) {
                    throw error("unterminated/ambiguous character reference");
                }
                final var ref = value.substring(i + 1, end);
                if (ref.startsWith("#")) {
                    try {
                        final var hex = ref.startsWith("#x") || ref.startsWith("#X");
                        final var digits = ref.substring(hex ? 2 : 1);
                        if (digits.isEmpty() || !digits.chars().allMatch(d -> d >= '0' && d <= '9' || hex && (d >= 'a' && d <= 'f' || d >= 'A' && d <= 'F'))) {
                            throw error("invalid numeric character reference");
                        }
                        final int cp = Integer.parseInt(digits, hex ? 16 : 10);
                        if (!Character.isValidCodePoint(cp) || cp == 0 || cp >= 0xd800 && cp <= 0xdfff || cp >= 0x80 && cp <= 0x9f || cp == 13) {
                            throw error("character reference requires HTML5 replacement");
                        }
                        result.appendCodePoint(cp);
                    } catch (final NumberFormatException e) {
                        throw error("invalid numeric character reference");
                    }
                } else {
                    final var decoded = ENTITIES.get(ref);
                    if (decoded == null) {
                        throw error("unsupported named character reference &" + ref + ';');
                    }
                    result.append(decoded);
                }
                i = end;
            }
            return result.toString();
        }

        private String name() {
            final var start = cursor;
            while (cursor < html.length()) {
                final char c = html.charAt(cursor);
                if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || cursor > start && (c >= '0' && c <= '9' || c == '-' || c == ':' || c == '_'))) {
                    break;
                }
                cursor++;
            }
            if (cursor == start) {
                throw error("expected ASCII name (declarations/raw text/foreign markup are outside the contract)");
            }
            return html.substring(start, cursor).toLowerCase(Locale.ROOT);
        }

        private void space() {
            while (cursor < html.length() && whitespace(html.charAt(cursor))) {
                cursor++;
            }
        }

        private boolean take(final char c) {
            if (cursor < html.length() && html.charAt(cursor) == c) {
                cursor++;
                return true;
            }
            return false;
        }

        private void expect(final char c) {
            if (!take(c)) {
                throw error("expected '" + c + "'");
            }
        }

        private IllegalArgumentException error(final String message) {
            return new IllegalArgumentException(message + " at offset " + cursor);
        }
    }
}

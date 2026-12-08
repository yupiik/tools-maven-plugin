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
package io.yupiik.asciidoc.parser.performancephysicalruns;

import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.inline.InlineReplacementStage;
import io.yupiik.asciidoc.parser.substitution.InlineReplacements;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PhysicalRunsTest {
    // Captured against the unchanged pre-repair stage. Length-framed full AST payloads,
    // including ordered children, styles, options and empty nodes; no external baseline.
    private static final String EXPECTED = "7c4e0135bfa3124047d55068b2dfe54ba068f09c876a35159eeda22f9f11ca0e";
    private static final List<String> PARTS = List.of("", "x", " +", "  ", "   ", "\n", "x\n", " +\n", "x  \n",
            "x   \n", "(C)", "...", " -- ", "x--y", "\\...", "a'b", "\r\n", "\t +", " +\n +\n", "\u200b");
    private static final int[] ORIGINS = {0, 7, Integer.MAX_VALUE, -1, -2, Integer.MIN_VALUE};

    @Test
    void generatedListsMatchFrozenStage() throws Exception {
        assertEquals(EXPECTED, corpusHash());
    }

    @Test
    @Tag("physical-run-reuse")
    void noChangePhysicalRunRetainsStringWithoutRetainingMarkerOptions() {
        final var value = new String("first\nsecond\nlast");
        final var input = tracked(value, 3);
        final var result = InlineReplacementStage.finish(List.of(input), false);
        assertEquals(List.of(text(value)), result);
        assertSame(value, ((Text) result.get(0)).value());
        assertNotSame(input, result.get(0));
        result.add(new LineBreak());
        result.clear();
    }

    @Test
    void splitsRespectRunLocalSpaceCountAndTerminalRemoval() {
        assertEquals(List.of(text("a"), new LineBreak(), text("  \nb"), new LineBreak(), text("c"), new LineBreak()),
                InlineReplacementStage.finishParagraph(List.of(tracked("a +\n  \nb  \nc +", 0)), false));
        assertEquals(List.of(new LineBreak(), new LineBreak()),
                InlineReplacementStage.finishParagraph(List.of(tracked(" +\n +", 0)), false));
        assertEquals(List.of(text("a   \nb")),
                InlineReplacementStage.finish(List.of(tracked("a   \nb", 0)), false));
    }

    @Test
    void generatedAndArbitraryNegativeOriginsNeverBecomePhysicalBreaks() {
        for (final int origin : new int[]{-1, -2, Integer.MIN_VALUE}) {
            assertEquals(List.of(text("a +\nb  \nc")),
                    InlineReplacementStage.finish(List.of(tracked("a +\nb  \nc", origin)), true));
            assertEquals(List.of(text("a +\nb"), new LineBreak()),
                    InlineReplacementStage.finishParagraph(List.of(tracked("a +\nb +", origin)), true));
        }
    }

    @Test
    void identityMutabilityAndOpaqueBarriersRemainObservable() {
        final var plain = text("same");
        final var styled = new Text(List.of(Text.Style.BOLD), "same\n +", Map.of("role", "blue"));
        final var opaque = new Text(List.of(), "... +\n", Map.of(InlineSource.OPAQUE_SIGNS, ""));
        final var macro = new Macro("image", "x... +\n", Map.of("alt", "a"), true);
        final var elements = List.<Element>of(plain, styled, opaque, macro);
        final var result = InlineReplacementStage.finish(elements, true);
        assertEquals(elements, result);
        for (int i = 0; i < elements.size(); i++) {
            assertSame(elements.get(i), result.get(i));
        }
        result.remove(0);
        assertEquals(4, elements.size());
        final var empty = InlineReplacementStage.finish(List.of(), false);
        empty.add(plain);
        assertEquals(List.of(plain), empty);
    }

    @Test
    void stagedEqualityImmutableOriginsAndNullContractsRemainUnchanged() {
        final var origins = new ArrayList<>(Arrays.asList(-2, Integer.MIN_VALUE, 0, -1));
        final var staged = new InlineReplacements.Staged("a\n +", origins);
        origins.set(0, 100);
        assertEquals(List.of(-2, Integer.MIN_VALUE, 0, -1), staged.origins());
        assertEquals(new InlineReplacements.Staged("a\n +", List.of(-2, Integer.MIN_VALUE, 0, -1)), staged);
        assertEquals(new InlineReplacements.Staged("a\n +", List.of(-2, Integer.MIN_VALUE, 0, -1)).hashCode(), staged.hashCode());
        assertThrows(UnsupportedOperationException.class, () -> staged.origins().set(0, 5));
        assertThrows(NullPointerException.class, () -> InlineReplacementStage.finish(null, false));
        assertEquals(Arrays.asList((Element) null), InlineReplacementStage.finish(Arrays.asList((Element) null), false));
        assertEquals(List.of(text("null")), InlineReplacementStage.finish(List.of(text(null)), false));
        assertThrows(IllegalArgumentException.class, () -> new InlineReplacements.Staged("x", List.of()));
        assertThrows(NullPointerException.class, () -> new InlineReplacements.Staged(null, List.of()));
        assertThrows(NullPointerException.class, () -> new InlineReplacements.Staged("", null));
    }

    public static void main(final String[] args) throws Exception {
        System.out.println(corpusHash());
    }

    private static String corpusHash() throws Exception {
        final var digest = MessageDigest.getInstance("SHA-256");
        // Exhaustive LF adjacency/terminal combinations, including generated LF and every origin class.
        for (final var left : PARTS) {
            for (final var right : PARTS) {
                for (final int origin : ORIGINS) {
                    check(digest, List.of(text(left), InlineReplacementStage.boundary(origin), text(right)));
                    check(digest, List.of(tracked(left + '\n' + right, origin)));
                }
            }
        }
        final var random = new Random(0x706879736963616cL);
        for (int iteration = 0; iteration < 12000; iteration++) {
            final var input = new ArrayList<Element>();
            for (int j = random.nextInt(14); j > 0; j--) {
                final var value = PARTS.get(random.nextInt(PARTS.size()));
                final int origin = ORIGINS[random.nextInt(ORIGINS.length)];
                input.add(switch (random.nextInt(9)) {
                    case 0 -> InlineReplacementStage.boundary(origin);
                    case 1 -> tracked(value, origin);
                    case 2 -> new Text(List.of(Text.Style.ITALIC, Text.Style.BOLD), value, Map.of("role", "blue"));
                    case 3 -> new Text(List.of(), value, Map.of(InlineSource.OPAQUE_SIGNS, ""));
                    case 4 -> new Macro("image", value, Map.of("alt", "..."), random.nextBoolean());
                    case 5 -> new Paragraph(List.of(text(value), InlineReplacementStage.boundary(origin), text(" +")), Map.of("BOLD", ""));
                    case 6 -> new Paragraph(List.of(text(value), InlineReplacementStage.boundary(origin)), Map.of(InlineSource.QUOTED_CODE, ""));
                    case 7 -> new Paragraph(List.of(text(value)), Map.of("role", "block"));
                    default -> text(value);
                });
            }
            check(digest, input);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static void check(final MessageDigest digest, final List<Element> input) {
        for (final boolean hardbreaks : List.of(false, true)) {
            for (final boolean terminal : List.of(false, true)) {
                final var result = terminal ? InlineReplacementStage.finishParagraph(input, hardbreaks) :
                        InlineReplacementStage.finish(input, hardbreaks);
                frame(digest, hardbreaks + ":" + terminal);
                ast(digest, result);
            }
        }
    }

    private static void ast(final MessageDigest digest, final List<Element> elements) {
        frame(digest, Integer.toString(elements.size()));
        for (final var element : elements) {
            frame(digest, element.type().name());
            if (element instanceof Text text) {
                frame(digest, text.style().toString());
                frame(digest, text.value());
                frame(digest, new TreeMap<>(text.options()).toString());
            } else if (element instanceof Paragraph paragraph) {
                frame(digest, new TreeMap<>(paragraph.options()).toString());
                ast(digest, paragraph.children());
            } else if (element instanceof Macro macro) {
                frame(digest, macro.name());
                frame(digest, macro.label());
                frame(digest, new TreeMap<>(macro.options()).toString());
                frame(digest, Boolean.toString(macro.inline()));
            } else if (!(element instanceof LineBreak)) {
                throw new IllegalStateException("Unhandled corpus element: " + element);
            }
        }
    }

    private static void frame(final MessageDigest digest, final String value) {
        final var bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update((byte) (bytes.length >>> 24));
        digest.update((byte) (bytes.length >>> 16));
        digest.update((byte) (bytes.length >>> 8));
        digest.update((byte) bytes.length);
        digest.update(bytes);
    }

    private static Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }

    private static Text tracked(final String value, final int origin) {
        return new Text(List.of(), value, InlineReplacementStage.boundary(origin).options());
    }
}

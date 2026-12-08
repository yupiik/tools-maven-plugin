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
package io.yupiik.asciidoc.parser.performanceorigins;

import io.yupiik.asciidoc.model.Code;
import io.yupiik.asciidoc.model.Element;
import io.yupiik.asciidoc.model.LineBreak;
import io.yupiik.asciidoc.model.Macro;
import io.yupiik.asciidoc.model.Paragraph;
import io.yupiik.asciidoc.model.Text;
import io.yupiik.asciidoc.parser.inline.InlineReplacementStage;
import io.yupiik.asciidoc.parser.substitution.InlineReplacements;
import io.yupiik.asciidoc.parser.substitution.InlineSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class SparseReplacementOriginsTest {
    private static final List<String> PARTS = List.of("", "plain", " ", "  ", " +", "\n", "\u0000", "(C)", "(R)", "(TM)",
            "--", " -- ", "a--b", "...", "`'", "can't", "->", "=>", "<-", "<=", "\\", "\\(C)", "\\--\n",
            "\\...", "\\->", "é--字", "𝒜--β", "&amp;copy;", "'", "x\ny", "x  \n", "x +\n");

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3})
    void generatedStringsAndEveryOriginAgainstFrozenOriginal(final int edges) {
        final boolean start = (edges & 1) != 0;
        final boolean end = (edges & 2) != 0;
        assertEquals(FrozenInlineReplacements.apply((String) null, start, end), InlineReplacements.apply((String) null, start, end));
        final var random = new Random(0x5a175eL);
        final var values = new ArrayList<>(PARTS);
        for (int sample = 0; sample < 800; sample++) {
            final var source = new StringBuilder();
            for (int p = random.nextInt(16); p > 0; p--) {
                source.append(PARTS.get(random.nextInt(PARTS.size())));
            }
            values.add(source.toString());
        }
        for (final var value : values) {
            final var origins = new ArrayList<Integer>();
            for (int i = 0; i < value.length(); i++) {
                // Exercise physical IDs as well as arbitrary public-API caller identities,
                // including non-LF characters, repeated IDs and negative values other than -1.
                origins.add(switch (random.nextInt(5)) {
                    case 0 -> i + 1000;
                    case 1 -> -7;
                    case 2 -> 0;
                    default -> -1;
                });
            }
            final var old = FrozenInlineReplacements.apply(new FrozenInlineReplacements.Staged(value, origins), start, end);
            final var actual = InlineReplacements.apply(new InlineReplacements.Staged(value, origins), start, end);
            assertEquals(old.text(), actual.text(), () -> "text: " + value + ", edges=" + edges);
            assertEquals(old.origins(), actual.origins(), () -> "origins: " + value + ", edges=" + edges);
            assertEquals(FrozenInlineReplacements.apply(value, start, end), InlineReplacements.apply(value, start, end));
            assertEquals(FrozenInlineReplacements.apply(value), InlineReplacements.apply(value));
            assertEquals(FrozenInlineReplacements.applyPassthrough(value), InlineReplacements.applyPassthrough(value));
            assertEquals(FrozenInlineReplacements.applyEncoded(value, start, end, s -> "[" + s + "]"),
                    InlineReplacements.applyEncoded(value, start, end, s -> "[" + s + "]"));
            assertEquals(FrozenInlineReplacements.characterReferences(value), InlineReplacements.characterReferences(value));
            for (int i = 0; i < value.length(); i++) {
                if (value.charAt(i) == '\\') {
                    assertEquals(FrozenInlineReplacements.escapedEnd(value, i), InlineReplacements.escapedEnd(value, i));
                }
            }
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2, 3})
    void generatedElementRunsAgainstFrozenOriginal(final int mode) {
        final var random = new Random(0x98f1aL);
        for (int sample = 0; sample < 600; sample++) {
            final var elements = new ArrayList<Element>();
            for (int i = random.nextInt(15); i > 0; i--) {
                final var value = PARTS.get(random.nextInt(PARTS.size()));
                elements.add(switch (random.nextInt(10)) {
                    case 0 -> InlineReplacementStage.boundary(random.nextInt(300));
                    case 1 -> InlineReplacementStage.boundary(-9);
                    case 2 -> new Text(List.of(Text.Style.BOLD), value, Map.of("role", "custom"));
                    case 3 -> new Text(List.of(), value, Map.of(InlineSource.OPAQUE_SIGNS, "true"));
                    case 4 -> new Paragraph(List.of(text(value), InlineReplacementStage.boundary(i), text("x +")), Map.of("BOLD", ""));
                    case 5 -> new Paragraph(List.of(text(value)), Map.of());
                    case 6 -> new Code(value, Map.of(), random.nextBoolean(), List.of());
                    case 7 -> new Macro("test", value, Map.of(), random.nextBoolean());
                    default -> text(value);
                });
            }
            final var before = List.copyOf(elements);
            final boolean hardbreaks = (mode & 1) != 0;
            if ((mode & 2) != 0) {
                assertEquals(FrozenInlineReplacementStage.finishParagraph(elements, hardbreaks),
                        InlineReplacementStage.finishParagraph(elements, hardbreaks), "sample=" + sample);
            } else {
                assertEquals(FrozenInlineReplacementStage.finish(elements, hardbreaks),
                        InlineReplacementStage.finish(elements, hardbreaks), "sample=" + sample);
            }
            assertEquals(before, elements);
        }
    }

    @Test
    void recordListContractAndMutationIsolation() {
        final var supplied = new ArrayList<>(List.of(-1, 9999, -5, -1, 0));
        final var staged = new InlineReplacements.Staged("a\nb\nc", supplied);
        final var expected = new InlineReplacements.Staged("a\nb\nc", List.of(-1, 9999, -5, -1, 0));
        supplied.set(1, 3);
        supplied.clear();
        assertEquals(expected, staged);
        assertEquals(expected.hashCode(), staged.hashCode());
        assertEquals(List.of(-1, 9999, -5, -1, 0), staged.origins());
        assertEquals(List.of(9999, -5, -1), staged.origins().subList(1, 4));
        assertArrayEquals(new Integer[]{-1, 9999, -5, -1, 0}, staged.origins().toArray(Integer[]::new));
        assertTrue(staged.toString().contains("origins=[-1, 9999, -5, -1, 0]"));
        assertThrows(UnsupportedOperationException.class, () -> staged.origins().set(0, 1));
        assertThrows(UnsupportedOperationException.class, () -> staged.origins().add(1));
        assertThrows(UnsupportedOperationException.class, () -> staged.origins().remove(0));
        assertThrows(UnsupportedOperationException.class, () -> staged.origins().subList(1, 3).clear());
        assertThrows(IndexOutOfBoundsException.class, () -> staged.origins().get(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> staged.origins().get(5));
        assertThrows(IllegalArgumentException.class, () -> new InlineReplacements.Staged("x", List.of()));
        assertThrows(NullPointerException.class, () -> new InlineReplacements.Staged("x", Arrays.asList((Integer) null)));
        assertThrows(NullPointerException.class, () -> new InlineReplacements.Staged("", null));
        assertEquals(List.of(), new InlineReplacements.Staged("", List.of()).origins());
    }

    @Test
    void replacementCopiesDoNotRetainMutableCallerList() {
        final var supplied = new ArrayList<>(Collections.nCopies(6, -1));
        supplied.set(5, 800);
        final var staged = new InlineReplacements.Staged("(C) +\n", supplied);
        final var result = InlineReplacements.apply(staged, true, true);
        supplied.set(5, 100);
        assertEquals("© +\n", result.text());
        assertEquals(List.of(-1, -1, -1, 800), result.origins());
        assertEquals(800, staged.origins().get(5));
        assertThrows(UnsupportedOperationException.class, () -> result.origins().set(3, 0));
    }

    @Test
    void unchangedLeavesAndStagedInputKeepIdentity() {
        for (final var value : List.of("ordinary prose", "x--", "--x", "'a", "")) {
            final var staged = new InlineReplacements.Staged(value, Collections.nCopies(value.length(), -1));
            assertSame(staged, InlineReplacements.apply(staged, false, false));
            assertSame(value, InlineReplacements.apply(value, false, false));
        }
        final var plain = text("ordinary prose");
        final var styled = new Text(List.of(Text.Style.ITALIC), "ordinary prose", Map.of("role", "r"));
        assertSame(plain, InlineReplacementStage.finish(List.of(plain), false).get(0));
        assertSame(styled, InlineReplacementStage.finish(List.of(styled), false).get(0));
        assertEquals(List.of(), InlineReplacementStage.finish(List.of(text("")), false));
    }

    @Test
    void onlySurvivingPhysicalLfCreatesHardbreak() {
        assertEquals(List.of(text("x\ny")), InlineReplacementStage.finish(List.of(text("x\ny")), true));
        assertEquals(List.of(text("x"), new LineBreak(), text("y")), InlineReplacementStage.finish(
                List.of(text("x"), InlineReplacementStage.boundary(101), text("y")), true));
        assertEquals(List.of(text("x\u2009\u2014\u2009y")), InlineReplacementStage.finish(
                List.of(text("x --"), InlineReplacementStage.boundary(101), text("y")), true));
        assertEquals(List.of(text("x--"), new LineBreak(), text("y")), InlineReplacementStage.finish(
                List.of(text("x\\--"), InlineReplacementStage.boundary(101), text("y")), true));
        assertEquals(List.of(text("x +\ny")), InlineReplacementStage.finish(List.of(text("x +\ny")), false));
        assertEquals(List.of(text("x"), new LineBreak(), text("y")), InlineReplacementStage.finish(
                List.of(text("x +"), InlineReplacementStage.boundary(101), text("y")), false));
        assertEquals(List.of(text("x"), new LineBreak()), InlineReplacementStage.finishParagraph(List.of(text("x +")), false));
        assertEquals(List.of(text("x +")), InlineReplacementStage.finish(List.of(text("x +")), false));
    }

    @Test
    void stylesOptionsOpaqueTextAndNegativeBoundaryStayDistinct() {
        final var styled = new Text(List.of(Text.Style.BOLD), "(C) +\n", Map.of("role", "r"));
        assertEquals(List.of(new Text(styled.style(), "© +\n", styled.options())), InlineReplacementStage.finish(List.of(styled), true));
        final var opaque = new Text(List.of(), "(C) +\n", Map.of(InlineSource.OPAQUE_SIGNS, "true"));
        assertSame(opaque, InlineReplacementStage.finishParagraph(List.of(opaque), true).get(0));
        assertEquals(List.of(text("x +\ny")), InlineReplacementStage.finish(
                List.of(text("x +"), InlineReplacementStage.boundary(-8), text("y")), true));
        assertEquals(List.of(text("x  \ny")), InlineReplacementStage.finish(
                List.of(text("x  "), InlineReplacementStage.boundary(-1), text("y")), true));
    }

    private static Text text(final String value) {
        return new Text(List.of(), value, Map.of());
    }
}

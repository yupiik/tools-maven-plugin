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

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.yupiik.regex.api.Regex;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class EmojiParityTest {
    @Test
    void generatedEmojiPropertiesAndIntersections() throws Exception {
        final var patterns = new ArrayList<String>();
        for (final var property : List.of(
                "Emoji",
                "Emoji_Presentation",
                "Emoji_Modifier",
                "Emoji_Modifier_Base",
                "Emoji_Component",
                "Extended_Pictographic")) {
            patterns.add("\\p{Is" + property + "}+");
            patterns.add("\\P{Is" + property + "}+");
        }
        patterns.add("[\\p{IsEmoji}&&\\P{IsExtended_Pictographic}]+");
        final var source = new StringBuilder("""
                package emoji;
                import io.yupiik.regex.api.GeneratedPattern;
                import io.yupiik.regex.api.Regex;
                public interface Patterns {
                    @GeneratedPattern("abc") Regex ordinary();
                """);
        for (int i = 0; i < patterns.size(); i++) {
            source.append("@GeneratedPattern(\"")
                    .append(patterns.get(i).replace("\\", "\\\\"))
                    .append("\") Regex p")
                    .append(i)
                    .append("();\n");
        }
        source.append("}\n");
        try (final var result = Compiler.compile(Map.of("emoji.Patterns", source.toString()))) {
            assertTrue(result.success(), result.errors());
            final var instance = result.classLoader()
                    .loadClass("emoji.PatternsImpl")
                    .getField("INSTANCE")
                    .get(null);
            final var ordinary =
                    (Regex) instance.getClass().getMethod("ordinary").invoke(instance);
            assertTrue(ordinary.matches("abc"));
            for (int i = 0; i < patterns.size(); i++) {
                final var generated =
                        (Regex) instance.getClass().getMethod("p" + i).invoke(instance);
                if (Runtime.version().feature() < 21) {
                    final var error = assertThrows(UnsupportedOperationException.class, () -> generated.matches("1"));
                    assertTrue(error.getMessage().contains("Java 21"));
                    continue;
                }
                final var oracle = Pattern.compile(patterns.get(i));
                for (final var input : List.of(
                        "",
                        "abc",
                        "1",
                        "12",
                        "#",
                        "\ud83d\ude00",
                        "\ud83d\udc69",
                        "\ud83c\udffd",
                        "\u200d",
                        "\ufe0f",
                        "\ud83d\udc69\u200d\ud83d\udc67",
                        "a\ud83d\ude00b1\ud83c\udffd")) {
                    final var context = patterns.get(i) + " / " + input;
                    assertEquals(oracle.matcher(input).matches(), generated.matches(input), context);
                    final var expected = oracle.matcher(input);
                    final var actual = generated.matcher(input);
                    while (true) {
                        final var found = expected.find();
                        assertEquals(found, actual.find(), context);
                        if (!found) {
                            break;
                        }
                        assertEquals(expected.start(), actual.start(), context);
                        assertEquals(expected.end(), actual.end(), context);
                        assertEquals(expected.group(), actual.group(), context);
                    }
                }
            }
        }
    }
}

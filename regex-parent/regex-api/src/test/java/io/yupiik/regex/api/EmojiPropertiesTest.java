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
package io.yupiik.regex.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.yupiik.regex.internal.EmojiProperties;
import io.yupiik.regex.internal.UnicodeProperties;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.jar.JarFile;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;

class EmojiPropertiesTest {
    private static final List<String> PROPERTIES = List.of(
            "Emoji",
            "Emoji_Presentation",
            "Emoji_Modifier",
            "Emoji_Modifier_Base",
            "Emoji_Component",
            "Extended_Pictographic");

    @Test
    @EnabledForJreRange(min = JRE.JAVA_21)
    void propertiesFollowTheHostJdk() {
        for (final var property : PROPERTIES) {
            final var oracle = Pattern.compile("\\p{Is" + property + "}").matcher("");
            final var predicate = UnicodeProperties.of("Is" + property);
            final var unicode = UnicodeProperties.of("Is" + property, true);
            final var lowerCase = UnicodeProperties.of("Is" + property.toLowerCase(Locale.ROOT));
            for (int cp = 0; cp <= Character.MAX_CODE_POINT; cp++) {
                // Every BMP and emoji-area code point, with supplementary samples elsewhere.
                if (cp > 0xffff && (cp < 0x1f000 || cp > 0x1ffff) && cp % 127 != 0) {
                    continue;
                }
                final var expected =
                        oracle.reset(new String(Character.toChars(cp))).matches();
                assertEquals(expected, predicate.test(cp), property + " U+" + Integer.toHexString(cp));
                assertEquals(expected, unicode.test(cp), property);
                assertEquals(expected, lowerCase.test(cp), property);
            }
        }
        assertTrue(UnicodeProperties.of("IsEmoji").test('1'));
        assertFalse(UnicodeProperties.of("IsExtended_Pictographic").test('1'));
        assertTrue(UnicodeProperties.of("IsExtended_Pictographic").test(0x1f469));
        assertTrue(UnicodeProperties.of("IsEmoji_Modifier").test(0x1f3fd));
        assertTrue(UnicodeProperties.of("IsEmoji_Component").test(0x200d));
    }

    @Test
    @EnabledForJreRange(max = JRE.JAVA_20)
    void basePredicatesFailClearlyOnlyWhenEvaluated() {
        for (final var property : PROPERTIES) {
            final var predicate = UnicodeProperties.of("Is" + property);
            final var error = assertThrows(UnsupportedOperationException.class, () -> predicate.test('1'));
            assertTrue(error.getMessage().contains("Java 21"));
        }
        assertTrue(UnicodeProperties.of("IsAlphabetic").test('A'));
    }

    @Test
    void packagedRuntimeSelectsTheRightImplementation() throws Exception {
        final var jarPath = Path.of(EmojiProperties.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation()
                .toURI());
        assertTrue(jarPath.toString().endsWith(".jar"), "Tests must use the MRJAR, not loose classes");
        final var entry = "io/yupiik/regex/internal/EmojiProperties.class";
        try (final var jar = new JarFile(jarPath.toFile())) {
            assertEquals("true", jar.getManifest().getMainAttributes().getValue("Multi-Release"));
            try (final var base = jar.getInputStream(jar.getJarEntry(entry));
                    final var versioned = jar.getInputStream(jar.getJarEntry("META-INF/versions/21/" + entry))) {
                assertEquals(61, base.readNBytes(8)[7]);
                assertEquals(65, versioned.readNBytes(8)[7]);
            }
            assertFalse(jar.stream().anyMatch(file -> file.getName().endsWith(".txt")), "No bundled Unicode tables");
        }
        final var resource =
                EmojiProperties.class.getResource("EmojiProperties.class").toExternalForm();
        assertEquals(Runtime.version().feature() >= 21, resource.contains("META-INF/versions/21/"), resource);
    }
}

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
package io.yupiik.asciidoc.parser.githubinclude;

import io.yupiik.asciidoc.parser.internal.IncludeConfiguration;
import io.yupiik.asciidoc.parser.internal.IncludeState;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IncludePolicyTest {
    private static final IncludeState ROOT = new IncludeState(0, true);
    private static final String COMMON = "include-extension-maxdepth";
    private static final String SPECIFIC = "include-extension-java-maxdepth";

    @Test
    void depthPolicyUsesOnlyConstructorSpecificThenCommonThenDefault() {
        final var policy = new IncludeConfiguration(Map.of(SPECIFIC, "2", COMMON, "4"));
        final var document = new HashMap<>(Map.of(SPECIFIC, "-1", COMMON, "invalid"));
        assertEquals(new IncludeState(2, false), policy.next(new IncludeState(1, true), "sample.java", document));
        assertEquals(new IncludeState(3, true), policy.next(new IncludeState(2, true), "sample.adoc", document));
        assertEquals(new IncludeState(4, false), policy.next(new IncludeState(3, true), "sample.adoc", document));
        document.clear();
        assertEquals(new IncludeState(2, false), policy.next(new IncludeState(1, true), "sample.java", document));
        final var defaults = new IncludeConfiguration(Map.of());
        assertEquals(new IncludeState(63, true), defaults.next(new IncludeState(62, true), "a.adoc"));
        assertEquals(new IncludeState(64, false), defaults.next(new IncludeState(63, true), "a.adoc"));
    }

    @Test
    void blankConstructorDepthFallsBackButZeroAndNegativeAreUnlimited() {
        for (final var blank : List.of("", " ", "\t")) {
            assertEquals(new IncludeState(1, false), new IncludeConfiguration(Map.of(SPECIFIC, blank, COMMON, "1")).next(ROOT, "a.java"));
            assertEquals(new IncludeState(64, false), new IncludeConfiguration(Map.of(COMMON, blank))
                    .next(new IncludeState(63, true), "a.java"));
        }
        for (final var unlimited : List.of("0", "-1", "-2147483648")) {
            for (final var key : List.of(COMMON, SPECIFIC)) {
                assertEquals(new IncludeState(101, true), new IncludeConfiguration(Map.of(key, unlimited))
                        .next(new IncludeState(100, true), "a.java"));
            }
        }
        assertEquals(new IncludeState(1, false), new IncludeConfiguration(Map.of(SPECIFIC, " 1 ")).next(ROOT, "a.java"));
    }

    @Test
    void invalidConstructorDepthNamesTheAttributeButDocumentValuesAreIgnored() {
        for (final var value : List.of("one", "1.5", "2147483648", "-2147483649")) {
            for (final var key : List.of(COMMON, SPECIFIC)) {
                final var error = assertThrows(NumberFormatException.class, () -> new IncludeConfiguration(Map.of(key, value)));
                assertTrue(error.getMessage().contains(key));
                assertEquals(new IncludeState(1, true), new IncludeConfiguration(Map.of()).next(ROOT, "a.java", Map.of(key, value)));
            }
        }
    }

    @Test
    void extensionPolicyIgnoresEveryDocumentOverride() {
        final var attributes = new HashMap<>(Map.of("include-extensions", ".adoc"));
        final var policy = new IncludeConfiguration(attributes);
        attributes.put("include-extensions", "java");
        final var document = new HashMap<String, String>();
        for (final var override : List.of("java", "", " ", ", ,", "*", "adoc,*,java")) {
            document.put("include-extensions", override);
            assertFalse(policy.isIncludeExtension("src/Example.java", document));
            assertFalse(policy.isIncludeExtension("README", document));
            assertTrue(policy.isIncludeExtension("src/Example.adoc", document));
        }
        document.clear();
        assertFalse(policy.isIncludeExtension("src/Example.java", document));
        for (final var all : List.of("", " ", ", ,", "*", "adoc,*,java")) {
            final var unrestricted = new IncludeConfiguration(Map.of("include-extensions", all));
            assertTrue(unrestricted.isIncludeExtension("src/Example.java"));
            assertTrue(unrestricted.isIncludeExtension("README"));
        }
    }

    @Test
    void extensionExtractionKeepsDirectoryDotsCaseAndExtensionlessTargetsDistinct() {
        final var policy = new IncludeConfiguration(Map.of("include-extensions", "."));
        assertTrue(policy.isIncludeExtension("dir.java/LICENSE"));
        assertFalse(policy.isIncludeExtension("dir.java/a.adoc"));
        final var adoc = new IncludeConfiguration(Map.of("include-extensions", ".adoc"));
        assertTrue(adoc.isIncludeExtension("dir.java/a.adoc"));
        assertFalse(adoc.isIncludeExtension("dir.java/a.ADOC"));
    }

    @Test
    void constructorStateIsSnapshotAndDepthCannotWrap() {
        final var attributes = new HashMap<>(Map.of(COMMON, "1", SPECIFIC, "2"));
        final var policy = new IncludeConfiguration(attributes);
        attributes.put(COMMON, "-1");
        attributes.put(SPECIFIC, "-1");
        assertEquals(new IncludeState(1, false), policy.next(ROOT, "a.adoc"));
        assertEquals(new IncludeState(2, false), policy.next(new IncludeState(1, true), "a.java"));
        assertThrows(ArithmeticException.class, () -> policy.next(new IncludeState(Integer.MAX_VALUE, true), "a.java"));
    }
}

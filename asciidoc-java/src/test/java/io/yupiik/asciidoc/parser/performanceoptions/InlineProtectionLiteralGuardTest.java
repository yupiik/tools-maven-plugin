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
package io.yupiik.asciidoc.parser.performanceoptions;

import io.yupiik.asciidoc.parser.inline.InlineProtection;
import io.yupiik.asciidoc.parser.internal.TextScanner;
import org.junit.jupiter.api.Test;

import java.util.BitSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class InlineProtectionLiteralGuardTest {
    @Test
    void nativeTextWithoutPassIntroducersHasNoProtectedRange() {
        final var scanner = new TextScanner();
        for (final var source : List.of("", "plain text", "`{name}`", "link:x[{name}]", "*bold* {name}", "\\{name}")) {
            assertNull(InlineProtection.attributeProtection(source, scanner), source);
        }
    }

    @Test
    void bothNativePassIntroducersStillProtectAttributeReferences() {
        final var scanner = new TextScanner();
        for (final var source : List.of("+{name}+", "++{name}++", "+++{name}+++", "pass:[{name}]", "`+{name}+`")) {
            final var protectedIndices = InlineProtection.attributeProtection(source, scanner);
            final int reference = source.indexOf('{');
            assertEquals(source.substring(reference, reference + 6), "{name}");
            assertEquals(6, protectedIndices.get(reference, reference + 6).cardinality(), source);
        }
    }

    @Test
    void customScannerCanProtectTextWithoutNativeIntroducers() {
        final var calls = new AtomicInteger();
        final var expected = new BitSet();
        expected.set(0, 6);
        final var scanner = new TextScanner() {
            @Override
            public BitSet codeSpanPassthroughs(final String line) {
                calls.incrementAndGet();
                return expected;
            }
        };
        assertEquals(expected, InlineProtection.attributeProtection("{name}", scanner));
        assertEquals(1, calls.get());
    }
}

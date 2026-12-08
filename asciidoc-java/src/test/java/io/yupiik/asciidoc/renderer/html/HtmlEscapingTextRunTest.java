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
package io.yupiik.asciidoc.renderer.html;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HtmlEscapingTextRunTest {
    @Test
    void longPlainRunAfterAnEscapedCharacterKeepsEveryCharacter() {
        final var plain = "plain text 0123456789 []{}();:' ".repeat(2048);
        assertEquals("&lt;" + plain, new HtmlEscaping().apply("<" + plain));
    }

    @Test
    void unicodeAndControlCodeUnitsAfterAnEscapeStayIntact() {
        final var plain = "\0\t\r\n\u4E2D\u6587\uD83D\uDE00\uD800\uDC00";
        assertEquals("&lt;" + plain, new HtmlEscaping().apply("<" + plain));
    }

    @Test
    void existingReferencesAndRequiredEscapesRemainDistinct() {
        assertEquals("&lt;&gt;&amp;&#65;&#x041; &amp; text &quot;quoted&quot;",
                new HtmlEscaping().apply("<>&amp;&#65;&#x041; & text \"quoted\""));
    }
}

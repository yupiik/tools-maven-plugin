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

class HtmlEscapingRunPreservationTest {
    @Test
    void authoredReferencesAndFollowingPlainRunsRemainVerbatim() {
        final var value = "head &amp; middle &#123; then &#x1F600; and &copy; tail";
        assertEquals(value, new HtmlEscaping().apply(value));
    }

    @Test
    void referencesAndRawCharactersCanAlternateWithoutDroppingRuns() {
        assertEquals("before &amp; &lt;tag attr=&quot;value&quot;&gt; &amp; tail &copy; after",
                new HtmlEscaping().apply("before &amp; <tag attr=\"value\"> & tail &copy; after"));
    }

    @Test
    void adjacentRawAmpersandsAndMalformedReferencesStillEscape() {
        assertEquals("&amp;&amp;&amp;broken &amp;#x12; &amp;#1; &amp;copy",
                new HtmlEscaping().apply("&&&broken &#x12; &#1; &copy"));
    }

    @Test
    void longPlainPrefixAndSuffixSurviveMultipleReplacements() {
        final var prefix = "prefix ".repeat(100);
        final var suffix = " suffix".repeat(100);
        assertEquals(prefix + "&lt;&amp;&gt;&quot; &amp; &#123;" + suffix,
                new HtmlEscaping().apply(prefix + "<&>\" &amp; &#123;" + suffix));
    }
}

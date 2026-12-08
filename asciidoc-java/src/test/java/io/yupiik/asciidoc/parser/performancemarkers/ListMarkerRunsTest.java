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
package io.yupiik.asciidoc.parser.performancemarkers;

import io.yupiik.asciidoc.parser.block.ListMarkers;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ListMarkerRunsTest {
    @Test
    void descriptionUsesTheRightmostRunAndRetainsItsSuffix() {
        assertEquals(new ListMarkers.Description("term::: value;", ";;", " answer"),
                ListMarkers.description("term::: value;;; answer"));
        assertEquals(new ListMarkers.Description("term:: value:", "::::", " tail"),
                ListMarkers.description("term:: value::::: tail"));
        assertEquals(new ListMarkers.Description("", ";;", " answer"), ListMarkers.description(";; answer"));
        assertNull(ListMarkers.description(":: term;; answer"));
        assertNull(ListMarkers.description("ordinary: text; without a delimiter"));
        assertNull(ListMarkers.description("ordinary text".repeat(200)));
    }

    @Test
    void orderedPrefixesKeepDigitRomanAndSingleLetterContracts() {
        assertEquals(new ListMarkers.Match("123", "."), ListMarkers.ordered("123. item"));
        assertEquals(new ListMarkers.Match("iVx", ")"), ListMarkers.ordered("iVx) item"));
        assertEquals(new ListMarkers.Match("z", "."), ListMarkers.ordered("z. item"));
        assertEquals(new ListMarkers.Match("", "..."), ListMarkers.ordered("... item"));
        assertNull(ListMarkers.ordered("ordinary. text"));
        assertNull(ListMarkers.ordered("ixm. text"));
        assertNull(ListMarkers.ordered("12a. text"));
        assertNull(ListMarkers.ordered("word".repeat(200)));
    }
}

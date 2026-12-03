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
package io.yupiik.tools.minisite.handlebars;

import io.yupiik.fusion.framework.handlebars.helper.SafeString;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class HandlebarsTest {
    @Test
    void caseHelpersPreserveNullAndRawOutput() {
        final var handlebars = new Handlebars(Map.of());
        assertEquals("||<b>hello</b>|<B>HELLO</B>", handlebars.render(
                "{{lowercase missing}}|{{uppercase missing}}|{{lowercase html}}|{{uppercase html}}",
                Map.of("html", "<b>Hello</b>")));
    }

    @Test
    void legacyArgumentAdapterSupportsCustomHelpersAndPartials() {
        final var handlebars = new Handlebars(Map.of("part", "{{legacy value}}"), Map.of(
                "legacy", ctx -> {
                    final var value = Handlebars.single(ctx);
                    return new SafeString(value == null ? "" : value.toString());
                }));
        assertEquals("|<b>Hello</b>|[one, two]", handlebars.render(
                "{{legacy missing}}|{{> part}}|{{legacy first second}}",
                Map.of("value", "<b>Hello</b>", "first", "one", "second", "two")));
    }
}

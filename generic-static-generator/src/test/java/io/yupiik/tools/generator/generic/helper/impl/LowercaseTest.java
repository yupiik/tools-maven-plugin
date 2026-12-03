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
package io.yupiik.tools.generator.generic.helper.impl;

import io.yupiik.fusion.framework.handlebars.helper.HelperContext;
import io.yupiik.fusion.framework.handlebars.helper.SafeString;
import io.yupiik.tools.generator.generic.helper.Helper;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static java.util.Collections.singletonList;
import static org.junit.jupiter.api.Assertions.assertEquals;

class LowercaseTest {
    @Test
    void eval() {
        assertEquals("lower", eval(new Lowercase(), "LOWER"));
    }

    @Test
    void missing() {
        assertEquals("", eval(new Lowercase(), null));
        assertEquals(new SafeString(""), new Lowercase().apply(new HelperContext(List.of(), Map.of())));
    }

    private static String eval(final Helper helper, final Object arg) {
        final var result = helper.apply(new HelperContext(singletonList(arg), Map.of()));
        return result instanceof SafeString s ? s.value() : String.valueOf(result);
    }
}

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
package io.yupiik.tools.generator.generic.helper;

import io.yupiik.fusion.framework.handlebars.helper.HelperContext;

import java.util.List;
import java.util.function.Function;

/**
 * A handlebars helper compatible with the fusion-handlebars runtime contract.
 * The legacy single-argument contract is preserved: {@link #single(HelperContext)} returns the
 * single argument when the template passes one (or zero), or the whole {@link List} when it
 * passes several - mirroring the fusion-handlebars 1.1.0 inline helper behavior.
 */
public interface Helper extends Function<HelperContext, Object> {
    String name();

    /**
     * Single-argument view of the helper context: the value itself when the template passed
     * at most one argument ({@code null} when none), or the whole list of arguments otherwise.
     *
     * @param ctx the helper context.
     * @return the legacy argument representation.
     */
    static Object single(final HelperContext ctx) {
        final var args = ctx.args();
        return args.size() <= 1 ? (args.isEmpty() ? null : args.get(0)) : args;
    }
}

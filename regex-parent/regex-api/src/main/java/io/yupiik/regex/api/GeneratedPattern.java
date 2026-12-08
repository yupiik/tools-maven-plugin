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

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares a regular expression which is compiled at build time into a specialized
 * {@link Regex} implementation.
 * <p>
 * The annotation is {@link java.lang.annotation.RetentionPolicy#SOURCE} retained: it is
 * read by {@code regex-compiler-processor} and leaves no trace in the bytecode, so no
 * dependency is needed at runtime beyond {@code regex-api}.
 * <p>
 * A pattern which cannot be compiled, or which uses a construct the generator does not
 * support, fails the build. Dynamic patterns are not supported by design: there is no
 * runtime factory in this API.
 * <p>
 * The declaring interface must be non-generic and accessible from its package,
 * including all its enclosing types. Nested interfaces are supported: for example,
 * {@code Outer.Inner} generates {@code Outer_InnerImpl} in the same package.
 * <p>
 * Methods with identical pattern text and flags in the same interface may share
 * their generated implementation and immutable {@link Regex} instance. Different
 * accessor methods do not imply distinct regex identities; each call to
 * {@link Regex#matcher(CharSequence)} still creates independent matcher state.
 * <p>
 * Example:
 * <pre>{@code
 * public interface Patterns {
 *     Patterns INSTANCE = PatternsImpl.INSTANCE;
 *
 *     @GeneratedPattern("(?<year>\\d{4})-(?<month>\\d{2})")
 *     Regex isoDate();
 * }
 * }</pre>
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.SOURCE)
public @interface GeneratedPattern {
    /**
     * @return the regular expression using the {@code java.util.regex.Pattern} syntax.
     */
    String value();

    /**
     * @return the flags of the pattern; an empty array selects the default behavior.
     */
    RegexFlags[] flags() default {};

    /**
     * @return an optional comment, emitted as the javadoc of the generated implementation.
     */
    String comments() default "";
}

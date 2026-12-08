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
package io.yupiik.regex.internal;

import java.util.function.IntPredicate;

/** Java 21 multi-release implementation using the host JDK's Unicode emoji data. */
public final class EmojiProperties {
    private EmojiProperties() {
        // no instantiation
    }

    /**
     * @param name normalized Unicode binary property name.
     * @return the corresponding Java 21 Character predicate.
     */
    public static IntPredicate of(final String name) {
        return switch (name) {
            case "EMOJI" -> Character::isEmoji;
            case "EMOJI_PRESENTATION" -> Character::isEmojiPresentation;
            case "EMOJI_MODIFIER" -> Character::isEmojiModifier;
            case "EMOJI_MODIFIER_BASE" -> Character::isEmojiModifierBase;
            case "EMOJI_COMPONENT" -> Character::isEmojiComponent;
            case "EXTENDED_PICTOGRAPHIC" -> Character::isExtendedPictographic;
            default -> throw new IllegalArgumentException("Unknown emoji property <" + name + ">");
        };
    }
}

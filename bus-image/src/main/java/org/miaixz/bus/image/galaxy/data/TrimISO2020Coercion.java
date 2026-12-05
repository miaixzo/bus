/*
 ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~
 ~                                                                           ~
 ~ Copyright (c) 2015-2026 miaixz.org and other contributors.                ~
 ~                                                                           ~
 ~ Licensed under the Apache License, Version 2.0 (the "License");           ~
 ~ you may not use this file except in compliance with the License.          ~
 ~ You may obtain a copy of the License at                                   ~
 ~                                                                           ~
 ~      https://www.apache.org/licenses/LICENSE-2.0                          ~
 ~                                                                           ~
 ~ Unless required by applicable law or agreed to in writing, software       ~
 ~ distributed under the License is distributed on an "AS IS" BASIS,         ~
 ~ WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.  ~
 ~ See the License for the specific language governing permissions and       ~
 ~ limitations under the License.                                            ~
 ~                                                                           ~
 ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~ ~
*/
package org.miaixz.bus.image.galaxy.data;

import org.miaixz.bus.image.Tag;
import org.miaixz.bus.logger.Logger;

/**
 * Removes unnecessary ISO 2022 character-set declarations and delegates to an optional next coercion.
 *
 * @author Kimi Liu
 */
public class TrimISO2020Coercion implements AttributesCoercion {

    /**
     * The next value.
     */
    private final AttributesCoercion next;

    /**
     * Creates a new instance.
     *
     * @param next the next.
     */
    public TrimISO2020Coercion(AttributesCoercion next) {
        this.next = next;
    }

    /**
     * Executes the remap uid operation.
     *
     * @param uid the uid.
     * @return the operation result.
     */
    @Override
    public String remapUID(String uid) {
        return next != null ? next.remapUID(uid) : uid;
    }

    /**
     * Executes the coerce operation.
     *
     * @param attrs    the attrs.
     * @param modified the modified.
     * @throws Exception if the operation cannot be completed.
     */
    @Override
    public void coerce(Attributes attrs, Attributes modified) throws Exception {
        Logger.info(false, "Image", "ISO 2022 Character Set trimmed by coercion {}", this);
        String[] codes = attrs.getStrings(Tag.SpecificCharacterSet);
        if (SpecificCharacterSet.trimISO2022(codes)) {
            Object originalValue = attrs.setString(Tag.SpecificCharacterSet, VR.CS, codes);
            if (modified != null)
                modified.setValue(Tag.SpecificCharacterSet, VR.CS, originalValue);
        }
        if (next != null)
            next.coerce(attrs, modified);
    }

}

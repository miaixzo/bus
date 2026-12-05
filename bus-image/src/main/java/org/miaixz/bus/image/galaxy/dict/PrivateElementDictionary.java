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
package org.miaixz.bus.image.galaxy.dict;

import org.miaixz.bus.image.galaxy.data.ElementDictionary;
import org.miaixz.bus.image.galaxy.data.VR;

/**
 * Resource-backed implementation shared by all built-in private creator dictionaries.
 * <p>
 * Instances retain immutable lookup data and do not reflectively access generated tag classes.
 *
 * @author Kimi Liu
 */
final class PrivateElementDictionary extends ElementDictionary {

    /**
     * Immutable forward and reverse lookup tables for this creator.
     */
    private final PrivateDictionaryData data;

    /**
     * Creates a private dictionary without a reflective tag class.
     *
     * @param creator exact private creator identifier
     * @param data    validated immutable lookup data
     */
    PrivateElementDictionary(String creator, PrivateDictionaryData data) {
        super(creator, null);
        this.data = data;
    }

    /**
     * Resolves the representation after applying the dictionary's private-tag rule.
     *
     * @param tag encoded DICOM tag
     * @return the stored VR, or {@link VR#UN} when unknown
     */
    @Override
    public VR vrOf(int tag) {
        return data.vrOf(tag);
    }

    /**
     * Resolves the keyword after applying the dictionary's private-tag rule.
     *
     * @param tag encoded DICOM tag
     * @return the stored keyword, or an empty string when unknown
     */
    @Override
    public String keywordOf(int tag) {
        return data.keywordOf(tag);
    }

    /**
     * Resolves a keyword or alias without reflection.
     *
     * @param keyword case-sensitive keyword or alias, possibly null
     * @return the original unbound private tag, or -1 when unknown
     */
    @Override
    public int tagForKeyword(String keyword) {
        return data.tagForKeyword(keyword);
    }

}

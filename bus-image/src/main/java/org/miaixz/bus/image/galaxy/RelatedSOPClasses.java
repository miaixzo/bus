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
package org.miaixz.bus.image.galaxy;

import java.util.HashMap;
import java.util.Properties;

import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.image.UID;
import org.miaixz.bus.image.metric.pdu.CommonExtended;

/**
 * Loads related SOP Class mappings used to construct common extended negotiation items.
 *
 * @author Kimi Liu
 */
public class RelatedSOPClasses {

    /**
     * The common ext negs value.
     */
    private final HashMap<String, CommonExtended> commonExtNegs = new HashMap<>();

    /**
     * Constructs a new {@code RelatedSOPClasses} instance.
     */
    public RelatedSOPClasses() {
        // No initialization required.
    }

    /**
     * Executes the init operation.
     *
     * @param props the props.
     */
    public void init(Properties props) {
        for (String cuid : props.stringPropertyNames()) {
            commonExtNegs.put(
                    cuid,
                    new CommonExtended(cuid, UID.Storage.uid,
                            StringKit.splitToArray(props.getProperty(cuid), Symbol.COMMA)));
        }
    }

    /**
     * Gets the common extended.
     *
     * @param cuid the cuid.
     * @return the common extended.
     */
    public CommonExtended getCommonExtended(String cuid) {
        CommonExtended commonExtNeg = commonExtNegs.get(cuid);
        return commonExtNeg != null ? commonExtNeg : new CommonExtended(cuid, UID.Storage.uid);
    }

}

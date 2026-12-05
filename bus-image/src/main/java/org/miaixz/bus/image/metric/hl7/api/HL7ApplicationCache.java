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
package org.miaixz.bus.image.metric.hl7.api;

import org.miaixz.bus.core.lang.exception.InternalException;
import org.miaixz.bus.image.metric.api.ConfigurationCache;
import org.miaixz.bus.image.metric.hl7.net.HL7Application;

/**
 * Caches configured HL7 applications by application/facility identity.
 *
 * @author Kimi Liu
 */
public class HL7ApplicationCache extends ConfigurationCache<HL7Configuration, HL7Application>
        implements IHL7ApplicationCache {

    /**
     * Creates a new instance.
     *
     * @param conf the conf.
     */
    public HL7ApplicationCache(HL7Configuration conf) {
        super(conf);
    }

    /**
     * Executes the find operation.
     *
     * @param conf the conf.
     * @param key  the key.
     * @return the operation result.
     * @throws InternalException if the operation cannot be completed.
     */
    @Override
    protected HL7Application find(HL7Configuration conf, String key) throws InternalException {
        return conf.findHL7Application(key);
    }

    /**
     * Finds the hl7 application.
     *
     * @param hl7AppFacility the hl7 app facility.
     * @return the operation result.
     * @throws InternalException if the operation cannot be completed.
     */
    public HL7Application findHL7Application(String hl7AppFacility) throws InternalException {
        HL7Application hl7App = get(hl7AppFacility);
        if (hl7App == null)
            throw new InternalException("Unknown HL7 Application: " + hl7AppFacility);
        return hl7App;
    }

}

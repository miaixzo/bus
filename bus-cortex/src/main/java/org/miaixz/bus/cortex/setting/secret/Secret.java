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
package org.miaixz.bus.cortex.setting.secret;

import java.io.Serial;

import jakarta.persistence.Lob;

import lombok.Getter;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

import org.miaixz.bus.core.basic.entity.Tenant;
import org.miaixz.bus.core.lang.annotation.Ignore;

/**
 * Stores the fields shared by revisions of a tenant or platform credential bundle.
 *
 * @author Kimi Liu
 */
@Getter
@Setter
@SuperBuilder
public class Secret extends Tenant {

    @Serial
    private static final long serialVersionUID = 2558903900001L;

    /**
     * Stable identity shared by the revisions of one credential bundle.
     */
    private String group_id;

    /**
     * Protection-key version for the complete authenticated payload; distinct from a signing material kid.
     */
    @Ignore
    private String key_id;

    /**
     * Display name of this complete credential bundle.
     */
    private String name;

    /**
     * Credential bundle category assigned by the owning application.
     */
    private Integer type;

    /**
     * Optional irreversible lookup digest.
     */
    @Ignore
    private String digest;

    /**
     * Bundle schema and authenticated-envelope binding version.
     */
    private Integer format;

    /**
     * Monotonically increasing immutable snapshot version within group_id.
     */
    private Long version;

    /**
     * Optional credential identifier, such as a client ID or external account.
     */
    private String identifier;

    /**
     * Stored private credential payload.
     */
    @Ignore
    @Lob
    private String payload;

    /**
     * Structured public material, immutable material identities and explicit acceptance lifetimes.
     */
    @Ignore
    @Lob
    private String material;

    /**
     * Allowlisted non-material extension metadata; private values and nested Secret references are excluded.
     */
    @Lob
    private String extension;

    /**
     * Human-readable explanation containing no credential material.
     */
    private String description;

    /**
     * Whole-bundle use limit in Unix milliseconds; zero leaves individual material lifetimes authoritative.
     */
    private long expired;

    /**
     * Most recent successful use, without granting authority or selecting the current bundle version.
     */
    private Long accessed;

    /**
     * Creates an empty credential bundle revision.
     */
    public Secret() {
        // No initialization required.
    }

}

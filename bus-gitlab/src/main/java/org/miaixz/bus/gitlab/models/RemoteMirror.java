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
package org.miaixz.bus.gitlab.models;

import java.io.Serial;
import java.io.Serializable;
import java.util.Date;

import org.miaixz.bus.gitlab.support.JacksonJson;

/**
 * The remote mirror class.
 *
 * @author Kimi Liu
 */
public class RemoteMirror implements Serializable {

    @Serial
    private static final long serialVersionUID = 2551180000001L;

    /**
     * The id value.
     */
    private Long id;

    /**
     * The enabled value.
     */
    private Boolean enabled;

    /**
     * The last error value.
     */
    private String lastError;

    /**
     * The last successful update at value.
     */
    private Date lastSuccessfulUpdateAt;

    /**
     * The last update at value.
     */
    private Date lastUpdateAt;

    /**
     * The last update started at value.
     */
    private Date lastUpdateStartedAt;

    /**
     * The only protected branches value.
     */
    private Boolean onlyProtectedBranches;

    /**
     * The keep divergent refs value.
     */
    private Boolean keepDivergentRefs;

    /**
     * The update status value.
     */
    private String updateStatus;

    /**
     * The url value.
     */
    private String url;

    /**
     * Constructs a new {@code RemoteMirror} instance.
     */
    public RemoteMirror() {
        // No initialization required.
    }

    /**
     * Returns the string.
     *
     * @return the result
     */

    @Override
    public String toString() {
        return JacksonJson.toJsonString(this);
    }

    /**
     * Returns the enabled.
     *
     * @return the result
     */

    public Boolean getEnabled() {
        return enabled;
    }

    /**
     * Returns the id.
     *
     * @return the result
     */

    public Long getId() {
        return id;
    }

    /**
     * Returns the keep divergent refs.
     *
     * @return the result
     */

    public Boolean getKeepDivergentRefs() {
        return keepDivergentRefs;
    }

    /**
     * Returns the last error.
     *
     * @return the result
     */

    public String getLastError() {
        return lastError;
    }

    /**
     * Returns the last successful update at.
     *
     * @return the result
     */

    public Date getLastSuccessfulUpdateAt() {
        return lastSuccessfulUpdateAt;
    }

    /**
     * Returns the last update at.
     *
     * @return the result
     */

    public Date getLastUpdateAt() {
        return lastUpdateAt;
    }

    /**
     * Returns the last update started at.
     *
     * @return the result
     */

    public Date getLastUpdateStartedAt() {
        return lastUpdateStartedAt;
    }

    /**
     * Returns the only protected branches.
     *
     * @return the result
     */

    public Boolean getOnlyProtectedBranches() {
        return onlyProtectedBranches;
    }

    /**
     * Returns the update status.
     *
     * @return the result
     */

    public String getUpdateStatus() {
        return updateStatus;
    }

    /**
     * Returns the url.
     *
     * @return the result
     */

    public String getUrl() {
        return url;
    }

    /**
     * Sets the enabled.
     *
     * @param enabled the enabled value
     */

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }

    /**
     * Sets the id.
     *
     * @param id the id value
     */

    public void setId(Long id) {
        this.id = id;
    }

    /**
     * Sets the keep divergent refs.
     *
     * @param keepDivergentRefs the keep divergent refs value
     */

    public void setKeepDivergentRefs(Boolean keepDivergentRefs) {
        this.keepDivergentRefs = keepDivergentRefs;
    }

    /**
     * Sets the last error.
     *
     * @param lastError the last error value
     */

    public void setLastError(String lastError) {
        this.lastError = lastError;
    }

    /**
     * Sets the last successful update at.
     *
     * @param lastSuccessfulUpdateAt the last successful update at value
     */

    public void setLastSuccessfulUpdateAt(Date lastSuccessfulUpdateAt) {
        this.lastSuccessfulUpdateAt = lastSuccessfulUpdateAt;
    }

    /**
     * Sets the last update at.
     *
     * @param lastUpdateAt the last update at value
     */

    public void setLastUpdateAt(Date lastUpdateAt) {
        this.lastUpdateAt = lastUpdateAt;
    }

    /**
     * Sets the last update started at.
     *
     * @param lastUpdateStartedAt the last update started at value
     */

    public void setLastUpdateStartedAt(Date lastUpdateStartedAt) {
        this.lastUpdateStartedAt = lastUpdateStartedAt;
    }

    /**
     * Sets the only protected branches.
     *
     * @param onlyProtectedBranches the only protected branches value
     */

    public void setOnlyProtectedBranches(Boolean onlyProtectedBranches) {
        this.onlyProtectedBranches = onlyProtectedBranches;
    }

    /**
     * Sets the update status.
     *
     * @param updateStatus the update status value
     */

    public void setUpdateStatus(String updateStatus) {
        this.updateStatus = updateStatus;
    }

    /**
     * Sets the url.
     *
     * @param url the url value
     */

    public void setUrl(String url) {
        this.url = url;
    }

}

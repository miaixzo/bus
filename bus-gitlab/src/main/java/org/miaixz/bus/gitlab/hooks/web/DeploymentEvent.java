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
package org.miaixz.bus.gitlab.hooks.web;

import java.io.Serial;

import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.gitlab.support.JacksonJson;

/**
 * The deployment event class.
 *
 * @author Kimi Liu
 */
public class DeploymentEvent extends AbstractEvent {

    @Serial
    private static final long serialVersionUID = 2550090103521L;

    /**
     * The x gitlab event value.
     */

    public static final String X_GITLAB_EVENT = "Deployment Hook";

    /**
     * The object kind value.
     */
    public static final String OBJECT_KIND = "deployment";

    /**
     * The status value.
     */
    private String status;

    /**
     * The status changed at value.
     */
    private String statusChangedAt;

    /**
     * The deployable id value.
     */
    private Long deployableId;

    /**
     * The deployment id value.
     */
    private Long deploymentId;

    /**
     * The deployable url value.
     */
    private String deployableUrl;

    /**
     * The environment value.
     */
    private String environment;

    /**
     * The project value.
     */
    private EventProject project;

    /**
     * The short sha value.
     */
    private String shortSha;

    /**
     * The user value.
     */
    private EventUser user;

    /**
     * The user url value.
     */
    private String userUrl;

    /**
     * The commit url value.
     */
    private String commitUrl;

    /**
     * The commit title value.
     */
    private String commitTitle;

    /**
     * Constructs a new {@code DeploymentEvent} instance.
     */
    public DeploymentEvent() {
        // No initialization required.
    }

    /**
     * Returns the object kind.
     *
     * @return the result
     */

    @Override
    public String getObjectKind() {
        return (OBJECT_KIND);
    }

    /**
     * Returns the string.
     *
     * @return the result
     */

    @Override
    public String toString() {
        return (JacksonJson.toJsonString(this));
    }

    /**
     * Returns the commit title.
     *
     * @return the result
     */

    public String getCommitTitle() {
        return commitTitle;
    }

    /**
     * Returns the commit url.
     *
     * @return the result
     */

    public String getCommitUrl() {
        return commitUrl;
    }

    /**
     * Returns the deployable id.
     *
     * @return the result
     */

    public Long getDeployableId() {
        return deployableId;
    }

    /**
     * Returns the deployable url.
     *
     * @return the result
     */

    public String getDeployableUrl() {
        return deployableUrl;
    }

    /**
     * Returns the deployment id.
     *
     * @return the result
     */

    public Long getDeploymentId() {
        return deploymentId;
    }

    /**
     * Returns the environment.
     *
     * @return the result
     */

    public String getEnvironment() {
        return environment;
    }

    /**
     * Returns the project.
     *
     * @return the result
     */

    public EventProject getProject() {
        return project;
    }

    /**
     * Returns the short sha.
     *
     * @return the result
     */

    public String getShortSha() {
        return shortSha;
    }

    /**
     * Returns the status.
     *
     * @return the result
     */

    public String getStatus() {
        return status;
    }

    /**
     * Returns the status changed at.
     *
     * @return the result
     */

    public String getStatusChangedAt() {
        return statusChangedAt;
    }

    /**
     * Returns the user.
     *
     * @return the result
     */

    public EventUser getUser() {
        return user;
    }

    /**
     * Returns the user url.
     *
     * @return the result
     */

    public String getUserUrl() {
        return userUrl;
    }

    /**
     * Sets the commit title.
     *
     * @param commitTitle the commit title value
     */

    public void setCommitTitle(String commitTitle) {
        this.commitTitle = commitTitle;
    }

    /**
     * Sets the commit url.
     *
     * @param commitUrl the commit url value
     */

    public void setCommitUrl(String commitUrl) {
        this.commitUrl = commitUrl;
    }

    /**
     * Sets the deployable id.
     *
     * @param deployableId the deployable id value
     */

    public void setDeployableId(Long deployableId) {
        this.deployableId = deployableId;
    }

    /**
     * Sets the deployable url.
     *
     * @param deployableUrl the deployable url value
     */

    public void setDeployableUrl(String deployableUrl) {
        this.deployableUrl = deployableUrl;
    }

    /**
     * Sets the deployment id.
     *
     * @param deploymentId the deployment id value
     */

    public void setDeploymentId(Long deploymentId) {
        this.deploymentId = deploymentId;
    }

    /**
     * Sets the environment.
     *
     * @param environment the environment value
     */

    public void setEnvironment(String environment) {
        this.environment = environment;
    }

    /**
     * Sets the object kind.
     *
     * @param objectKind the object kind value
     */

    public void setObjectKind(String objectKind) {
        if (!OBJECT_KIND.equals(objectKind))
            throw new RuntimeException(
                    "Invalid object_kind (" + objectKind + "), must be '" + OBJECT_KIND + Symbol.SINGLE_QUOTE);
    }

    /**
     * Sets the project.
     *
     * @param project the project value
     */

    public void setProject(EventProject project) {
        this.project = project;
    }

    /**
     * Sets the short sha.
     *
     * @param shortSha the short sha value
     */

    public void setShortSha(String shortSha) {
        this.shortSha = shortSha;
    }

    /**
     * Sets the status.
     *
     * @param status the status value
     */

    public void setStatus(String status) {
        this.status = status;
    }

    /**
     * Sets the status changed at.
     *
     * @param statusChangedAt the status changed at value
     */

    public void setStatusChangedAt(String statusChangedAt) {
        this.statusChangedAt = statusChangedAt;
    }

    /**
     * Sets the user.
     *
     * @param user the user value
     */

    public void setUser(EventUser user) {
        this.user = user;
    }

    /**
     * Sets the user url.
     *
     * @param userUrl the user url value
     */

    public void setUserUrl(String userUrl) {
        this.userUrl = userUrl;
    }

}

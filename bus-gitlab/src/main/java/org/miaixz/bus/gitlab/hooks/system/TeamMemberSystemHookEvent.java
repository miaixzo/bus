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
package org.miaixz.bus.gitlab.hooks.system;

import java.io.Serial;
import java.util.Date;

import org.miaixz.bus.gitlab.models.Visibility;
import org.miaixz.bus.gitlab.support.JacksonJson;

/**
 * The team member system hook event class.
 *
 * @author Kimi Liu
 */
public class TeamMemberSystemHookEvent extends AbstractSystemHookEvent {

    @Serial
    private static final long serialVersionUID = 2550069280001L;

    /**
     * The new team member event value.
     */

    public static final String NEW_TEAM_MEMBER_EVENT = "user_add_to_team";

    /**
     * The team member removed event value.
     */
    public static final String TEAM_MEMBER_REMOVED_EVENT = "user_remove_from_team";

    /**
     * The created at value.
     */
    private Date createdAt;

    /**
     * The updated at value.
     */
    private Date updatedAt;

    /**
     * The event name value.
     */
    private String eventName;

    /**
     * The access level value.
     */
    private String accessLevel;

    /**
     * The project name value.
     */
    private String projectName;

    /**
     * The project path value.
     */
    private String projectPath;

    /**
     * The project id value.
     */
    private Long projectId;

    /**
     * The project path with namespace value.
     */
    private String projectPathWithNamespace;

    /**
     * The user email value.
     */
    private String userEmail;

    /**
     * The user name value.
     */
    private String userName;

    /**
     * The user username value.
     */
    private String userUsername;

    /**
     * The user id value.
     */
    private Long userId;

    /**
     * The project visibility value.
     */
    private Visibility projectVisibility;

    /**
     * Constructs a new {@code TeamMemberSystemHookEvent} instance.
     */
    public TeamMemberSystemHookEvent() {
        // No initialization required.
    }

    /**
     * Returns the event name.
     *
     * @return the result
     */

    @Override
    public String getEventName() {
        return this.eventName;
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
     * Returns the access level.
     *
     * @return the result
     */

    public String getAccessLevel() {
        return accessLevel;
    }

    /**
     * Returns the created at.
     *
     * @return the result
     */

    public Date getCreatedAt() {
        return createdAt;
    }

    /**
     * Returns the project id.
     *
     * @return the result
     */

    public Long getProjectId() {
        return projectId;
    }

    /**
     * Returns the project name.
     *
     * @return the result
     */

    public String getProjectName() {
        return projectName;
    }

    /**
     * Returns the project path.
     *
     * @return the result
     */

    public String getProjectPath() {
        return projectPath;
    }

    /**
     * Returns the project path with namespace.
     *
     * @return the result
     */

    public String getProjectPathWithNamespace() {
        return projectPathWithNamespace;
    }

    /**
     * Returns the project visibility.
     *
     * @return the result
     */

    public Visibility getProjectVisibility() {
        return projectVisibility;
    }

    /**
     * Returns the updated at.
     *
     * @return the result
     */

    public Date getUpdatedAt() {
        return updatedAt;
    }

    /**
     * Returns the user email.
     *
     * @return the result
     */

    public String getUserEmail() {
        return userEmail;
    }

    /**
     * Returns the user id.
     *
     * @return the result
     */

    public Long getUserId() {
        return userId;
    }

    /**
     * Returns the user name.
     *
     * @return the result
     */

    public String getUserName() {
        return userName;
    }

    /**
     * Returns the user username.
     *
     * @return the result
     */

    public String getUserUsername() {
        return userUsername;
    }

    /**
     * Sets the access level.
     *
     * @param accessLevel the access level value
     */

    public void setAccessLevel(String accessLevel) {
        this.accessLevel = accessLevel;
    }

    /**
     * Sets the created at.
     *
     * @param createdAt the created at value
     */

    public void setCreatedAt(Date createdAt) {
        this.createdAt = createdAt;
    }

    /**
     * Sets the event name.
     *
     * @param eventName the event name value
     */

    public void setEventName(String eventName) {
        this.eventName = eventName;
    }

    /**
     * Sets the project id.
     *
     * @param projectId the project id value
     */

    public void setProjectId(Long projectId) {
        this.projectId = projectId;
    }

    /**
     * Sets the project name.
     *
     * @param projectName the project name value
     */

    public void setProjectName(String projectName) {
        this.projectName = projectName;
    }

    /**
     * Sets the project path.
     *
     * @param projectPath the project path value
     */

    public void setProjectPath(String projectPath) {
        this.projectPath = projectPath;
    }

    /**
     * Sets the project path with namespace.
     *
     * @param projectPathWithNamespace the project path with namespace value
     */

    public void setProjectPathWithNamespace(String projectPathWithNamespace) {
        this.projectPathWithNamespace = projectPathWithNamespace;
    }

    /**
     * Sets the project visibility.
     *
     * @param projectVisibility the project visibility value
     */

    public void setProjectVisibility(Visibility projectVisibility) {
        this.projectVisibility = projectVisibility;
    }

    /**
     * Sets the updated at.
     *
     * @param updatedAt the updated at value
     */

    public void setUpdatedAt(Date updatedAt) {
        this.updatedAt = updatedAt;
    }

    /**
     * Sets the user email.
     *
     * @param userEmail the user email value
     */

    public void setUserEmail(String userEmail) {
        this.userEmail = userEmail;
    }

    /**
     * Sets the user id.
     *
     * @param userId the user id value
     */

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    /**
     * Sets the user name.
     *
     * @param userName the user name value
     */

    public void setUserName(String userName) {
        this.userName = userName;
    }

    /**
     * Sets the user username.
     *
     * @param userUsername the user username value
     */

    public void setUserUsername(String userUsername) {
        this.userUsername = userUsername;
    }

}

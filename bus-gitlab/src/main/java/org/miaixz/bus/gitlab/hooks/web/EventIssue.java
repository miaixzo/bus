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

import java.util.Date;
import java.util.List;

import org.miaixz.bus.gitlab.support.JacksonJson;

/**
 * The event issue class.
 *
 * @author Kimi Liu
 */
public class EventIssue {

    /**
     * The assignee id value.
     */
    private Long assigneeId;

    /**
     * The author id value.
     */
    private Long authorId;

    /**
     * The branch name value.
     */
    private String branchName;

    /**
     * The created at value.
     */
    private Date createdAt;

    /**
     * The description value.
     */
    private String description;

    /**
     * The id value.
     */
    private Long id;

    /**
     * The iid value.
     */
    private Long iid;

    /**
     * The milestone id value.
     */
    private String milestoneId;

    /**
     * The position value.
     */
    private Integer position;

    /**
     * The project id value.
     */
    private Long projectId;

    /**
     * The state value.
     */
    private String state;

    /**
     * The title value.
     */
    private String title;

    /**
     * The updated at value.
     */
    private Date updatedAt;

    /**
     * The url value.
     */
    private String url;

    /**
     * The action value.
     */
    private String action;

    /**
     * The assignee ids value.
     */
    private List<Long> assigneeIds;

    /**
     * The updated by id value.
     */
    private Long updatedById;

    /**
     * The last edited at value.
     */
    private Date lastEditedAt;

    /**
     * The last edited by id value.
     */
    private Long lastEditedById;

    /**
     * The relative position value.
     */
    private Long relativePosition;

    /**
     * The state id value.
     */
    private Long stateId;

    /**
     * The confidential value.
     */
    private Boolean confidential;

    /**
     * The discussion locked value.
     */
    private Boolean discussionLocked;

    /**
     * The due date value.
     */
    private Date dueDate;

    /**
     * The moved to id value.
     */
    private Long movedToId;

    /**
     * The duplicated to id value.
     */
    private Long duplicatedToId;

    /**
     * The time estimate value.
     */
    private Long timeEstimate;

    /**
     * The total time spent value.
     */
    private Long totalTimeSpent;

    /**
     * The time change value.
     */
    private Long timeChange;

    /**
     * The human time estimate value.
     */
    private String humanTimeEstimate;

    /**
     * The human total time spent value.
     */
    private String humanTotalTimeSpent;

    /**
     * The human time change value.
     */
    private String humanTimeChange;

    /**
     * The weight value.
     */
    private Long weight;

    /**
     * The health status value.
     */
    private String healthStatus;

    /**
     * The type field.
     */
    private String type;

    /**
     * The severity value.
     */
    private String severity;

    /**
     * The labels value.
     */
    private List<EventLabel> labels;

    /**
     * Constructs a new {@code EventIssue} instance.
     */
    public EventIssue() {
        // No initialization required.
    }

    /**
     * Returns the action.
     *
     * @return the result
     */

    public String getAction() {
        return action;
    }

    /**
     * Returns the assignee id.
     *
     * @return the result
     */

    public Long getAssigneeId() {
        return this.assigneeId;
    }

    /**
     * Returns the assignee ids.
     *
     * @return the result
     */

    public List<Long> getAssigneeIds() {
        return assigneeIds;
    }

    /**
     * Returns the author id.
     *
     * @return the result
     */

    public Long getAuthorId() {
        return this.authorId;
    }

    /**
     * Returns the branch name.
     *
     * @return the result
     */

    public String getBranchName() {
        return this.branchName;
    }

    /**
     * Returns the confidential.
     *
     * @return the result
     */

    public Boolean getConfidential() {
        return confidential;
    }

    /**
     * Returns the created at.
     *
     * @return the result
     */

    public Date getCreatedAt() {
        return this.createdAt;
    }

    /**
     * Returns the description.
     *
     * @return the result
     */

    public String getDescription() {
        return this.description;
    }

    /**
     * Returns the discussion locked.
     *
     * @return the result
     */

    public Boolean getDiscussionLocked() {
        return discussionLocked;
    }

    /**
     * Returns the due date.
     *
     * @return the result
     */

    public Date getDueDate() {
        return dueDate;
    }

    /**
     * Returns the duplicated to id.
     *
     * @return the result
     */

    public Long getDuplicatedToId() {
        return duplicatedToId;
    }

    /**
     * Returns the health status.
     *
     * @return the result
     */

    public String getHealthStatus() {
        return healthStatus;
    }

    /**
     * Returns the human time change.
     *
     * @return the result
     */

    public String getHumanTimeChange() {
        return humanTimeChange;
    }

    /**
     * Returns the human time estimate.
     *
     * @return the result
     */

    public String getHumanTimeEstimate() {
        return humanTimeEstimate;
    }

    /**
     * Returns the human total time spent.
     *
     * @return the result
     */

    public String getHumanTotalTimeSpent() {
        return humanTotalTimeSpent;
    }

    /**
     * Returns the id.
     *
     * @return the result
     */

    public Long getId() {
        return this.id;
    }

    /**
     * Returns the iid.
     *
     * @return the result
     */

    public Long getIid() {
        return this.iid;
    }

    /**
     * Returns the labels.
     *
     * @return the result
     */

    public List<EventLabel> getLabels() {
        return labels;
    }

    /**
     * Returns the last edited at.
     *
     * @return the result
     */

    public Date getLastEditedAt() {
        return lastEditedAt;
    }

    /**
     * Returns the last edited by id.
     *
     * @return the result
     */

    public Long getLastEditedById() {
        return lastEditedById;
    }

    /**
     * Returns the milestone id.
     *
     * @return the result
     */

    public String getMilestoneId() {
        return this.milestoneId;
    }

    /**
     * Returns the moved to id.
     *
     * @return the result
     */

    public Long getMovedToId() {
        return movedToId;
    }

    /**
     * Returns the position.
     *
     * @return the result
     */

    public Integer getPosition() {
        return this.position;
    }

    /**
     * Returns the project id.
     *
     * @return the result
     */

    public Long getProjectId() {
        return this.projectId;
    }

    /**
     * Returns the relative position.
     *
     * @return the result
     */

    public Long getRelativePosition() {
        return relativePosition;
    }

    /**
     * Returns the severity.
     *
     * @return the result
     */

    public String getSeverity() {
        return severity;
    }

    /**
     * Returns the state.
     *
     * @return the result
     */

    public String getState() {
        return this.state;
    }

    /**
     * Returns the state id.
     *
     * @return the result
     */

    public Long getStateId() {
        return stateId;
    }

    /**
     * Returns the time change.
     *
     * @return the result
     */

    public Long getTimeChange() {
        return timeChange;
    }

    /**
     * Returns the time estimate.
     *
     * @return the result
     */

    public Long getTimeEstimate() {
        return timeEstimate;
    }

    /**
     * Returns the title.
     *
     * @return the result
     */

    public String getTitle() {
        return this.title;
    }

    /**
     * Returns the total time spent.
     *
     * @return the result
     */

    public Long getTotalTimeSpent() {
        return totalTimeSpent;
    }

    /**
     * Returns the type.
     *
     * @return the result
     */

    public String getType() {
        return type;
    }

    /**
     * Returns the updated at.
     *
     * @return the result
     */

    public Date getUpdatedAt() {
        return this.updatedAt;
    }

    /**
     * Returns the updated by id.
     *
     * @return the result
     */

    public Long getUpdatedById() {
        return updatedById;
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
     * Returns the weight.
     *
     * @return the result
     */

    public Long getWeight() {
        return weight;
    }

    /**
     * Sets the action.
     *
     * @param action the action value
     */

    public void setAction(String action) {
        this.action = action;
    }

    /**
     * Sets the assignee id.
     *
     * @param assigneeId the assignee id value
     */

    public void setAssigneeId(Long assigneeId) {
        this.assigneeId = assigneeId;
    }

    /**
     * Sets the assignee ids.
     *
     * @param assigneeIds the assignee ids value
     */

    public void setAssigneeIds(List<Long> assigneeIds) {
        this.assigneeIds = assigneeIds;
    }

    /**
     * Sets the author id.
     *
     * @param authorId the author id value
     */

    public void setAuthorId(Long authorId) {
        this.authorId = authorId;
    }

    /**
     * Sets the branch name.
     *
     * @param branchName the branch name value
     */

    public void setBranchName(String branchName) {
        this.branchName = branchName;
    }

    /**
     * Sets the confidential.
     *
     * @param confidential the confidential value
     */

    public void setConfidential(Boolean confidential) {
        this.confidential = confidential;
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
     * Sets the description.
     *
     * @param description the description value
     */

    public void setDescription(String description) {
        this.description = description;
    }

    /**
     * Sets the discussion locked.
     *
     * @param discussionLocked the discussion locked value
     */

    public void setDiscussionLocked(Boolean discussionLocked) {
        this.discussionLocked = discussionLocked;
    }

    /**
     * Sets the due date.
     *
     * @param dueDate the due date value
     */

    public void setDueDate(Date dueDate) {
        this.dueDate = dueDate;
    }

    /**
     * Sets the duplicated to id.
     *
     * @param duplicatedToId the duplicated to id value
     */

    public void setDuplicatedToId(Long duplicatedToId) {
        this.duplicatedToId = duplicatedToId;
    }

    /**
     * Sets the health status.
     *
     * @param healthStatus the health status value
     */

    public void setHealthStatus(String healthStatus) {
        this.healthStatus = healthStatus;
    }

    /**
     * Sets the human time change.
     *
     * @param humanTimeChange the human time change value
     */

    public void setHumanTimeChange(String humanTimeChange) {
        this.humanTimeChange = humanTimeChange;
    }

    /**
     * Sets the human time estimate.
     *
     * @param humanTimeEstimate the human time estimate value
     */

    public void setHumanTimeEstimate(String humanTimeEstimate) {
        this.humanTimeEstimate = humanTimeEstimate;
    }

    /**
     * Sets the human total time spent.
     *
     * @param humanTotalTimeSpent the human total time spent value
     */

    public void setHumanTotalTimeSpent(String humanTotalTimeSpent) {
        this.humanTotalTimeSpent = humanTotalTimeSpent;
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
     * Sets the iid.
     *
     * @param iid the iid value
     */

    public void setIid(Long iid) {
        this.iid = iid;
    }

    /**
     * Sets the labels.
     *
     * @param labels the labels value
     */

    public void setLabels(List<EventLabel> labels) {
        this.labels = labels;
    }

    /**
     * Sets the last edited at.
     *
     * @param lastEditedAt the last edited at value
     */

    public void setLastEditedAt(Date lastEditedAt) {
        this.lastEditedAt = lastEditedAt;
    }

    /**
     * Sets the last edited by id.
     *
     * @param lastEditedById the last edited by id value
     */

    public void setLastEditedById(Long lastEditedById) {
        this.lastEditedById = lastEditedById;
    }

    /**
     * Sets the milestone id.
     *
     * @param milestoneId the milestone id value
     */

    public void setMilestoneId(String milestoneId) {
        this.milestoneId = milestoneId;
    }

    /**
     * Sets the moved to id.
     *
     * @param movedToId the moved to id value
     */

    public void setMovedToId(Long movedToId) {
        this.movedToId = movedToId;
    }

    /**
     * Sets the position.
     *
     * @param position the position value
     */

    public void setPosition(Integer position) {
        this.position = position;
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
     * Sets the relative position.
     *
     * @param relativePosition the relative position value
     */

    public void setRelativePosition(Long relativePosition) {
        this.relativePosition = relativePosition;
    }

    /**
     * Sets the severity.
     *
     * @param severity the severity value
     */

    public void setSeverity(String severity) {
        this.severity = severity;
    }

    /**
     * Sets the state.
     *
     * @param state the state value
     */

    public void setState(String state) {
        this.state = state;
    }

    /**
     * Sets the state id.
     *
     * @param stateId the state id value
     */

    public void setStateId(Long stateId) {
        this.stateId = stateId;
    }

    /**
     * Sets the time change.
     *
     * @param timeChange the time change value
     */

    public void setTimeChange(Long timeChange) {
        this.timeChange = timeChange;
    }

    /**
     * Sets the time estimate.
     *
     * @param timeEstimate the time estimate value
     */

    public void setTimeEstimate(Long timeEstimate) {
        this.timeEstimate = timeEstimate;
    }

    /**
     * Sets the title.
     *
     * @param title the title value
     */

    public void setTitle(String title) {
        this.title = title;
    }

    /**
     * Sets the total time spent.
     *
     * @param totalTimeSpent the total time spent value
     */

    public void setTotalTimeSpent(Long totalTimeSpent) {
        this.totalTimeSpent = totalTimeSpent;
    }

    /**
     * Sets the type.
     *
     * @param type the type value
     */

    public void setType(String type) {
        this.type = type;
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
     * Sets the updated by id.
     *
     * @param updatedById the updated by id value
     */

    public void setUpdatedById(Long updatedById) {
        this.updatedById = updatedById;
    }

    /**
     * Sets the url.
     *
     * @param url the url value
     */

    public void setUrl(String url) {
        this.url = url;
    }

    /**
     * Sets the weight.
     *
     * @param weight the weight value
     */

    public void setWeight(Long weight) {
        this.weight = weight;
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

}

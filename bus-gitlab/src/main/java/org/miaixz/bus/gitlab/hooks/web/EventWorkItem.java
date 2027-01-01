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
 * The event work item class.
 *
 * @author Kimi Liu
 */
public class EventWorkItem {

    /**
     * The author id value.
     */
    private Long authorId;

    /**
     * The closed at value.
     */
    private Date closedAt;

    /**
     * The confidential value.
     */
    private Boolean confidential;

    /**
     * The created at value.
     */
    private Date createdAt;

    /**
     * The description value.
     */
    private String description;

    /**
     * The due date value.
     */
    private Date dueDate;

    /**
     * The id value.
     */
    private Long id;

    /**
     * The iid value.
     */
    private Long iid;

    /**
     * The last edited at value.
     */
    private Date lastEditedAt;

    /**
     * The last edited by id value.
     */
    private Long lastEditedById;

    /**
     * The milestone id value.
     */
    private Long milestoneId;

    /**
     * The project id value.
     */
    private Long projectId;

    /**
     * The relative position value.
     */
    private Long relativePosition;

    /**
     * The state id value.
     */
    private Long stateId;

    /**
     * The time estimate value.
     */
    private Integer timeEstimate;

    /**
     * The title value.
     */
    private String title;

    /**
     * The updated at value.
     */
    private Date updatedAt;

    /**
     * The updated by id value.
     */
    private Long updatedById;

    /**
     * The weight value.
     */
    private Integer weight;

    /**
     * The health status value.
     */
    private String healthStatus;

    /**
     * The type field.
     */
    private String type;

    /**
     * The url value.
     */
    private String url;

    /**
     * The total time spent value.
     */
    private Integer totalTimeSpent;

    /**
     * The time change value.
     */
    private Integer timeChange;

    /**
     * The assignee ids value.
     */
    private List<Long> assigneeIds;

    /**
     * The assignee id value.
     */
    private Long assigneeId;

    /**
     * The labels value.
     */
    private List<EventLabel> labels;

    /**
     * The state value.
     */
    private String state;

    /**
     * The severity value.
     */
    private String severity;

    /**
     * The action value.
     */
    private String action;

    /**
     * Constructs a new {@code EventWorkItem} instance.
     */
    public EventWorkItem() {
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
        return assigneeId;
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
        return authorId;
    }

    /**
     * Returns the closed at.
     *
     * @return the result
     */

    public Date getClosedAt() {
        return closedAt;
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
        return createdAt;
    }

    /**
     * Returns the description.
     *
     * @return the result
     */

    public String getDescription() {
        return description;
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
     * Returns the health status.
     *
     * @return the result
     */

    public String getHealthStatus() {
        return healthStatus;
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
     * Returns the iid.
     *
     * @return the result
     */

    public Long getIid() {
        return iid;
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

    public Long getMilestoneId() {
        return milestoneId;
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
        return state;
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

    public Integer getTimeChange() {
        return timeChange;
    }

    /**
     * Returns the time estimate.
     *
     * @return the result
     */

    public Integer getTimeEstimate() {
        return timeEstimate;
    }

    /**
     * Returns the title.
     *
     * @return the result
     */

    public String getTitle() {
        return title;
    }

    /**
     * Returns the total time spent.
     *
     * @return the result
     */

    public Integer getTotalTimeSpent() {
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
        return updatedAt;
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

    public Integer getWeight() {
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
     * Sets the closed at.
     *
     * @param closedAt the closed at value
     */

    public void setClosedAt(Date closedAt) {
        this.closedAt = closedAt;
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
     * Sets the due date.
     *
     * @param dueDate the due date value
     */

    public void setDueDate(Date dueDate) {
        this.dueDate = dueDate;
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

    public void setMilestoneId(Long milestoneId) {
        this.milestoneId = milestoneId;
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

    public void setTimeChange(Integer timeChange) {
        this.timeChange = timeChange;
    }

    /**
     * Sets the time estimate.
     *
     * @param timeEstimate the time estimate value
     */

    public void setTimeEstimate(Integer timeEstimate) {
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

    public void setTotalTimeSpent(Integer totalTimeSpent) {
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

    public void setWeight(Integer weight) {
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

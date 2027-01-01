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

/**
 * The group hook class.
 *
 * @author Kimi Liu
 */
public class GroupHook implements Serializable {

    @Serial
    private static final long serialVersionUID = 2550619961205L;

    /**
     * The id value.
     */
    private Long id;

    /**
     * The url value.
     */
    private String url;

    /**
     * The name value.
     */
    private String name;

    /**
     * The description value.
     */
    private String description;

    /**
     * The group id value.
     */
    private Long groupId;

    /**
     * The push events value.
     */
    private Boolean pushEvents;

    /**
     * The push events branch filter value.
     */
    private String pushEventsBranchFilter;

    /**
     * The branch filter strategy value.
     */
    private String branchFilterStrategy;

    /**
     * The issues events value.
     */
    private Boolean issuesEvents;

    /**
     * The confidential issues events value.
     */
    private Boolean confidentialIssuesEvents;

    /**
     * The merge requests events value.
     */
    private Boolean mergeRequestsEvents;

    /**
     * The tag push events value.
     */
    private Boolean tagPushEvents;

    /**
     * The note events value.
     */
    private Boolean noteEvents;

    /**
     * The confidential note events value.
     */
    private Boolean confidentialNoteEvents;

    /**
     * The job events value.
     */
    private Boolean jobEvents;

    /**
     * The pipeline events value.
     */
    private Boolean pipelineEvents;

    /**
     * The wiki page events value.
     */
    private Boolean wikiPageEvents;

    /**
     * The deployment events value.
     */
    private Boolean deploymentEvents;

    /**
     * The feature flag events value.
     */
    private Boolean featureFlagEvents;

    /**
     * The releases events value.
     */
    private Boolean releasesEvents;

    /**
     * The subgroup events value.
     */
    private Boolean subgroupEvents;

    /**
     * The member events value.
     */
    private Boolean memberEvents;

    /**
     * The enable ssl verification value.
     */
    private Boolean enableSslVerification;

    /**
     * The alert status value.
     */
    private String alertStatus;

    /**
     * The disabled until value.
     */
    private Date disabledUntil;

    /**
     * The repository update events value.
     */
    private Boolean repositoryUpdateEvents;

    /**
     * The created at value.
     */
    private Date createdAt;

    /**
     * The resource access token events value.
     */
    private Boolean resourceAccessTokenEvents;

    /**
     * The custom webhook template value.
     */
    private String customWebhookTemplate;

    /**
     * Constructs a new {@code GroupHook} instance.
     */
    public GroupHook() {
        // No initialization required.
    }

    /**
     * Returns the alert status.
     *
     * @return the result
     */

    public String getAlertStatus() {
        return alertStatus;
    }

    /**
     * Returns the branch filter strategy.
     *
     * @return the result
     */

    public String getBranchFilterStrategy() {
        return branchFilterStrategy;
    }

    /**
     * Returns the confidential issues events.
     *
     * @return the result
     */

    public Boolean getConfidentialIssuesEvents() {
        return confidentialIssuesEvents;
    }

    /**
     * Returns the confidential note events.
     *
     * @return the result
     */

    public Boolean getConfidentialNoteEvents() {
        return confidentialNoteEvents;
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
     * Returns the custom webhook template.
     *
     * @return the result
     */

    public String getCustomWebhookTemplate() {
        return customWebhookTemplate;
    }

    /**
     * Returns the deployment events.
     *
     * @return the result
     */

    public Boolean getDeploymentEvents() {
        return deploymentEvents;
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
     * Returns the disabled until.
     *
     * @return the result
     */

    public Date getDisabledUntil() {
        return disabledUntil;
    }

    /**
     * Returns the enable ssl verification.
     *
     * @return the result
     */

    public Boolean getEnableSslVerification() {
        return enableSslVerification;
    }

    /**
     * Returns the feature flag events.
     *
     * @return the result
     */

    public Boolean getFeatureFlagEvents() {
        return featureFlagEvents;
    }

    /**
     * Returns the group id.
     *
     * @return the result
     */

    public Long getGroupId() {
        return groupId;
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
     * Returns the issues events.
     *
     * @return the result
     */

    public Boolean getIssuesEvents() {
        return issuesEvents;
    }

    /**
     * Returns the job events.
     *
     * @return the result
     */

    public Boolean getJobEvents() {
        return jobEvents;
    }

    /**
     * Returns the member events.
     *
     * @return the result
     */

    public Boolean getMemberEvents() {
        return memberEvents;
    }

    /**
     * Returns the merge requests events.
     *
     * @return the result
     */

    public Boolean getMergeRequestsEvents() {
        return mergeRequestsEvents;
    }

    /**
     * Returns the name.
     *
     * @return the result
     */

    public String getName() {
        return name;
    }

    /**
     * Returns the note events.
     *
     * @return the result
     */

    public Boolean getNoteEvents() {
        return noteEvents;
    }

    /**
     * Returns the pipeline events.
     *
     * @return the result
     */

    public Boolean getPipelineEvents() {
        return pipelineEvents;
    }

    /**
     * Returns the push events.
     *
     * @return the result
     */

    public Boolean getPushEvents() {
        return pushEvents;
    }

    /**
     * Returns the push events branch filter.
     *
     * @return the result
     */

    public String getPushEventsBranchFilter() {
        return pushEventsBranchFilter;
    }

    /**
     * Returns the releases events.
     *
     * @return the result
     */

    public Boolean getReleasesEvents() {
        return releasesEvents;
    }

    /**
     * Returns the repository update events.
     *
     * @return the result
     */

    public Boolean getRepositoryUpdateEvents() {
        return repositoryUpdateEvents;
    }

    /**
     * Returns the resource access token events.
     *
     * @return the result
     */

    public Boolean getResourceAccessTokenEvents() {
        return resourceAccessTokenEvents;
    }

    /**
     * Returns the subgroup events.
     *
     * @return the result
     */

    public Boolean getSubgroupEvents() {
        return subgroupEvents;
    }

    /**
     * Returns the tag push events.
     *
     * @return the result
     */

    public Boolean getTagPushEvents() {
        return tagPushEvents;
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
     * Returns the wiki page events.
     *
     * @return the result
     */

    public Boolean getWikiPageEvents() {
        return wikiPageEvents;
    }

    /**
     * Sets the alert status.
     *
     * @param alertStatus the alert status value
     */

    public void setAlertStatus(String alertStatus) {
        this.alertStatus = alertStatus;
    }

    /**
     * Sets the branch filter strategy.
     *
     * @param branchFilterStrategy the branch filter strategy value
     */

    public void setBranchFilterStrategy(String branchFilterStrategy) {
        this.branchFilterStrategy = branchFilterStrategy;
    }

    /**
     * Sets the confidential issues events.
     *
     * @param confidentialIssuesEvents the confidential issues events value
     */

    public void setConfidentialIssuesEvents(Boolean confidentialIssuesEvents) {
        this.confidentialIssuesEvents = confidentialIssuesEvents;
    }

    /**
     * Sets the confidential note events.
     *
     * @param confidentialNoteEvents the confidential note events value
     */

    public void setConfidentialNoteEvents(Boolean confidentialNoteEvents) {
        this.confidentialNoteEvents = confidentialNoteEvents;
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
     * Sets the custom webhook template.
     *
     * @param customWebhookTemplate the custom webhook template value
     */

    public void setCustomWebhookTemplate(String customWebhookTemplate) {
        this.customWebhookTemplate = customWebhookTemplate;
    }

    /**
     * Sets the deployment events.
     *
     * @param deploymentEvents the deployment events value
     */

    public void setDeploymentEvents(Boolean deploymentEvents) {
        this.deploymentEvents = deploymentEvents;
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
     * Sets the disabled until.
     *
     * @param disabledUntil the disabled until value
     */

    public void setDisabledUntil(Date disabledUntil) {
        this.disabledUntil = disabledUntil;
    }

    /**
     * Sets the enable ssl verification.
     *
     * @param enableSslVerification the enable ssl verification value
     */

    public void setEnableSslVerification(Boolean enableSslVerification) {
        this.enableSslVerification = enableSslVerification;
    }

    /**
     * Sets the feature flag events.
     *
     * @param featureFlagEvents the feature flag events value
     */

    public void setFeatureFlagEvents(Boolean featureFlagEvents) {
        this.featureFlagEvents = featureFlagEvents;
    }

    /**
     * Sets the group id.
     *
     * @param groupId the group id value
     */

    public void setGroupId(Long groupId) {
        this.groupId = groupId;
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
     * Sets the issues events.
     *
     * @param issuesEvents the issues events value
     */

    public void setIssuesEvents(Boolean issuesEvents) {
        this.issuesEvents = issuesEvents;
    }

    /**
     * Sets the job events.
     *
     * @param jobEvents the job events value
     */

    public void setJobEvents(Boolean jobEvents) {
        this.jobEvents = jobEvents;
    }

    /**
     * Sets the member events.
     *
     * @param memberEvents the member events value
     */

    public void setMemberEvents(Boolean memberEvents) {
        this.memberEvents = memberEvents;
    }

    /**
     * Sets the merge requests events.
     *
     * @param mergeRequestsEvents the merge requests events value
     */

    public void setMergeRequestsEvents(Boolean mergeRequestsEvents) {
        this.mergeRequestsEvents = mergeRequestsEvents;
    }

    /**
     * Sets the name.
     *
     * @param name the name value
     */

    public void setName(String name) {
        this.name = name;
    }

    /**
     * Sets the note events.
     *
     * @param noteEvents the note events value
     */

    public void setNoteEvents(Boolean noteEvents) {
        this.noteEvents = noteEvents;
    }

    /**
     * Sets the pipeline events.
     *
     * @param pipelineEvents the pipeline events value
     */

    public void setPipelineEvents(Boolean pipelineEvents) {
        this.pipelineEvents = pipelineEvents;
    }

    /**
     * Sets the push events.
     *
     * @param pushEvents the push events value
     */

    public void setPushEvents(Boolean pushEvents) {
        this.pushEvents = pushEvents;
    }

    /**
     * Sets the push events branch filter.
     *
     * @param pushEventsBranchFilter the push events branch filter value
     */

    public void setPushEventsBranchFilter(String pushEventsBranchFilter) {
        this.pushEventsBranchFilter = pushEventsBranchFilter;
    }

    /**
     * Sets the releases events.
     *
     * @param releasesEvents the releases events value
     */

    public void setReleasesEvents(Boolean releasesEvents) {
        this.releasesEvents = releasesEvents;
    }

    /**
     * Sets the repository update events.
     *
     * @param repositoryUpdateEvents the repository update events value
     */

    public void setRepositoryUpdateEvents(Boolean repositoryUpdateEvents) {
        this.repositoryUpdateEvents = repositoryUpdateEvents;
    }

    /**
     * Sets the resource access token events.
     *
     * @param resourceAccessTokenEvents the resource access token events value
     */

    public void setResourceAccessTokenEvents(Boolean resourceAccessTokenEvents) {
        this.resourceAccessTokenEvents = resourceAccessTokenEvents;
    }

    /**
     * Sets the subgroup events.
     *
     * @param subgroupEvents the subgroup events value
     */

    public void setSubgroupEvents(Boolean subgroupEvents) {
        this.subgroupEvents = subgroupEvents;
    }

    /**
     * Sets the tag push events.
     *
     * @param tagPushEvents the tag push events value
     */

    public void setTagPushEvents(Boolean tagPushEvents) {
        this.tagPushEvents = tagPushEvents;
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
     * Sets the wiki page events.
     *
     * @param wikiPageEvents the wiki page events value
     */

    public void setWikiPageEvents(Boolean wikiPageEvents) {
        this.wikiPageEvents = wikiPageEvents;
    }

}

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
import java.util.Date;
import java.util.List;

import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.gitlab.models.Build;
import org.miaixz.bus.gitlab.models.Job;
import org.miaixz.bus.gitlab.models.Variable;
import org.miaixz.bus.gitlab.support.JacksonJson;

/**
 * The pipeline event class.
 *
 * @author Kimi Liu
 */
public class PipelineEvent extends AbstractEvent {

    @Serial
    private static final long serialVersionUID = 2550109385001L;

    /**
     * The x gitlab event value.
     */

    public static final String X_GITLAB_EVENT = "Pipeline Hook";

    /**
     * The object kind value.
     */
    public static final String OBJECT_KIND = "pipeline";

    /**
     * The object attributes value.
     */
    private ObjectAttributes objectAttributes;

    /**
     * The merge request value.
     */
    private EventMergeRequest mergeRequest;

    /**
     * The user value.
     */
    private EventUser user;

    /**
     * The project value.
     */
    private EventProject project;

    /**
     * The commit value.
     */
    private EventCommit commit;

    /**
     * The jobs value.
     */
    private List<Job> jobs;

    /**
     * The builds value.
     */
    private List<Build> builds;

    /**
     * Constructs a new {@code PipelineEvent} instance.
     */
    public PipelineEvent() {
        // No initialization required.
    }

    /**
     * Returns the object kind.
     *
     * @return the result
     */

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
     * Returns the builds.
     *
     * @return the result
     */

    public List<Build> getBuilds() {
        return builds;
    }

    /**
     * Returns the commit.
     *
     * @return the result
     */

    public EventCommit getCommit() {
        return commit;
    }

    /**
     * Returns the jobs.
     *
     * @return the result
     */

    public List<Job> getJobs() {
        return jobs;
    }

    /**
     * Returns the merge request.
     *
     * @return the result
     */

    public EventMergeRequest getMergeRequest() {
        return mergeRequest;
    }

    /**
     * Returns the object attributes.
     *
     * @return the result
     */

    public ObjectAttributes getObjectAttributes() {
        return this.objectAttributes;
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
     * Returns the user.
     *
     * @return the result
     */

    public EventUser getUser() {
        return user;
    }

    /**
     * Sets the builds.
     *
     * @param builds the builds value
     */

    public void setBuilds(List<Build> builds) {
        this.builds = builds;
    }

    /**
     * Sets the commit.
     *
     * @param commit the commit value
     */

    public void setCommit(EventCommit commit) {
        this.commit = commit;
    }

    /**
     * Sets the jobs.
     *
     * @param jobs the jobs value
     */

    public void setJobs(List<Job> jobs) {
        this.jobs = jobs;
    }

    /**
     * Sets the merge request.
     *
     * @param mergeRequest the merge request value
     */

    public void setMergeRequest(EventMergeRequest mergeRequest) {
        this.mergeRequest = mergeRequest;
    }

    /**
     * Sets the object attributes.
     *
     * @param objectAttributes the object attributes value
     */

    public void setObjectAttributes(ObjectAttributes objectAttributes) {
        this.objectAttributes = objectAttributes;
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
     * Sets the user.
     *
     * @param user the user value
     */

    public void setUser(EventUser user) {
        this.user = user;
    }

    /**
     * The object attributes class.
     */
    public static class ObjectAttributes {

        /**
         * The id value.
         */
        private Long id;

        /**
         * The iid value.
         */
        private Long iid;

        /**
         * The name value.
         */
        private String name;

        /**
         * The ref value.
         */
        private String ref;

        /**
         * The tag value.
         */
        private Boolean tag;

        /**
         * The sha value.
         */
        private String sha;

        /**
         * The before sha value.
         */
        private String beforeSha;

        /**
         * The source value.
         */
        private String source;

        /**
         * The status value.
         */
        private String status;

        /**
         * The detailed status value.
         */
        private String detailedStatus;

        /**
         * The stages value.
         */
        private List<String> stages;

        /**
         * The created at value.
         */
        private Date createdAt;

        /**
         * The finished at value.
         */
        private Date finishedAt;

        /**
         * The duration value.
         */
        private Integer duration;

        /**
         * The queued duration value.
         */
        private Float queuedDuration;

        /**
         * The variables value.
         */
        private List<Variable> variables;

        /**
         * The url value.
         */
        private String url;

        /**
         * Constructs a new {@code ObjectAttributes} instance.
         */
        public ObjectAttributes() {
            // No initialization required.
        }

        /**
         * Returns the before sha.
         *
         * @return the result
         */

        public String getBeforeSha() {
            return beforeSha;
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
         * Returns the detailed status.
         *
         * @return the result
         */

        public String getDetailedStatus() {
            return detailedStatus;
        }

        /**
         * Returns the duration.
         *
         * @return the result
         */

        public Integer getDuration() {
            return duration;
        }

        /**
         * Returns the finished at.
         *
         * @return the result
         */

        public Date getFinishedAt() {
            return finishedAt;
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
         * Returns the name.
         *
         * @return the result
         */

        public String getName() {
            return name;
        }

        /**
         * Returns the queued duration.
         *
         * @return the result
         */

        public Float getQueuedDuration() {
            return queuedDuration;
        }

        /**
         * Returns the ref.
         *
         * @return the result
         */

        public String getRef() {
            return ref;
        }

        /**
         * Returns the sha.
         *
         * @return the result
         */

        public String getSha() {
            return sha;
        }

        /**
         * Returns the source.
         *
         * @return the result
         */

        public String getSource() {
            return source;
        }

        /**
         * Returns the stages.
         *
         * @return the result
         */

        public List<String> getStages() {
            return stages;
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
         * Returns the tag.
         *
         * @return the result
         */

        public Boolean getTag() {
            return tag;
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
         * Returns the variables.
         *
         * @return the result
         */

        public List<Variable> getVariables() {
            return variables;
        }

        /**
         * Sets the before sha.
         *
         * @param beforeSha the before sha value
         */

        public void setBeforeSha(String beforeSha) {
            this.beforeSha = beforeSha;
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
         * Sets the detailed status.
         *
         * @param detailedStatus the detailed status value
         */

        public void setDetailedStatus(String detailedStatus) {
            this.detailedStatus = detailedStatus;
        }

        /**
         * Sets the duration.
         *
         * @param duration the duration value
         */

        public void setDuration(Integer duration) {
            this.duration = duration;
        }

        /**
         * Sets the finished at.
         *
         * @param finishedAt the finished at value
         */

        public void setFinishedAt(Date finishedAt) {
            this.finishedAt = finishedAt;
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
         * Sets the name.
         *
         * @param name the name value
         */

        public void setName(String name) {
            this.name = name;
        }

        /**
         * Sets the queued duration.
         *
         * @param queuedDuration the queued duration value
         */

        public void setQueuedDuration(Float queuedDuration) {
            this.queuedDuration = queuedDuration;
        }

        /**
         * Sets the ref.
         *
         * @param ref the ref value
         */

        public void setRef(String ref) {
            this.ref = ref;
        }

        /**
         * Sets the sha.
         *
         * @param sha the sha value
         */

        public void setSha(String sha) {
            this.sha = sha;
        }

        /**
         * Sets the source.
         *
         * @param source the source value
         */

        public void setSource(String source) {
            this.source = source;
        }

        /**
         * Sets the stages.
         *
         * @param stages the stages value
         */

        public void setStages(List<String> stages) {
            this.stages = stages;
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
         * Sets the tag.
         *
         * @param tag the tag value
         */

        public void setTag(Boolean tag) {
            this.tag = tag;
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
         * Sets the variables.
         *
         * @param variables the variables value
         */

        public void setVariables(List<Variable> variables) {
            this.variables = variables;
        }

    }

}

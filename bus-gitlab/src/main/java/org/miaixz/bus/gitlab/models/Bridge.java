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
 * The bridge class.
 *
 * @author Kimi Liu
 */
public class Bridge implements Serializable {

    @Serial
    private static final long serialVersionUID = 2550232800001L;

    /**
     * The commit value.
     */
    private Commit commit;

    /**
     * The allow failure value.
     */
    private boolean allowFailure;

    /**
     * The created at value.
     */
    private Date createdAt;

    /**
     * The started at value.
     */
    private Date startedAt;

    /**
     * The finished at value.
     */
    private Date finishedAt;

    /**
     * The erased at value.
     */
    private Date erasedAt;

    /**
     * The duration value.
     */
    private Double duration;

    /**
     * The queued duration value.
     */
    private Double queuedDuration;

    /**
     * The id value.
     */
    private Long id;

    /**
     * The name value.
     */
    private String name;

    /**
     * The coverage value.
     */
    private String coverage;

    /**
     * The pipeline value.
     */
    private Pipeline pipeline;

    /**
     * The ref value.
     */
    private String ref;

    /**
     * The stage value.
     */
    private String stage;

    /**
     * The status value.
     */
    private String status;

    /**
     * The tag value.
     */
    private boolean tag;

    /**
     * The web url value.
     */
    private String webUrl;

    /**
     * The user value.
     */
    private User user;

    /**
     * The downstream pipeline value.
     */
    private DownstreamPipeline downstreamPipeline;

    /**
     * Constructs a new {@code Bridge} instance.
     */
    public Bridge() {
        // No initialization required.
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
     * Returns the commit.
     *
     * @return the result
     */

    public Commit getCommit() {
        return commit;
    }

    /**
     * Returns the coverage.
     *
     * @return the result
     */

    public String getCoverage() {
        return coverage;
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
     * Returns the downstream pipeline.
     *
     * @return the result
     */

    public DownstreamPipeline getDownstreamPipeline() {
        return downstreamPipeline;
    }

    /**
     * Returns the duration.
     *
     * @return the result
     */

    public Double getDuration() {
        return duration;
    }

    /**
     * Returns the erased at.
     *
     * @return the result
     */

    public Date getErasedAt() {
        return erasedAt;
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
     * Returns the name.
     *
     * @return the result
     */

    public String getName() {
        return name;
    }

    /**
     * Returns the pipeline.
     *
     * @return the result
     */

    public Pipeline getPipeline() {
        return pipeline;
    }

    /**
     * Returns the queued duration.
     *
     * @return the result
     */

    public Double getQueuedDuration() {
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
     * Returns the stage.
     *
     * @return the result
     */

    public String getStage() {
        return stage;
    }

    /**
     * Returns the started at.
     *
     * @return the result
     */

    public Date getStartedAt() {
        return startedAt;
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
     * Returns the user.
     *
     * @return the result
     */

    public User getUser() {
        return user;
    }

    /**
     * Returns the web url.
     *
     * @return the result
     */

    public String getWebUrl() {
        return webUrl;
    }

    /**
     * Returns whether the allow failure is enabled.
     *
     * @return the result
     */

    public boolean isAllowFailure() {
        return allowFailure;
    }

    /**
     * Returns whether the tag is enabled.
     *
     * @return the result
     */

    public boolean isTag() {
        return tag;
    }

    /**
     * Sets the allow failure.
     *
     * @param allowFailure the allow failure value
     */

    public void setAllowFailure(boolean allowFailure) {
        this.allowFailure = allowFailure;
    }

    /**
     * Sets the commit.
     *
     * @param commit the commit value
     */

    public void setCommit(Commit commit) {
        this.commit = commit;
    }

    /**
     * Sets the coverage.
     *
     * @param coverage the coverage value
     */

    public void setCoverage(String coverage) {
        this.coverage = coverage;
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
     * Sets the downstream pipeline.
     *
     * @param downstreamPipeline the downstream pipeline value
     */

    public void setDownstreamPipeline(DownstreamPipeline downstreamPipeline) {
        this.downstreamPipeline = downstreamPipeline;
    }

    /**
     * Sets the duration.
     *
     * @param duration the duration value
     */

    public void setDuration(Double duration) {
        this.duration = duration;
    }

    /**
     * Sets the erased at.
     *
     * @param erasedAt the erased at value
     */

    public void setErasedAt(Date erasedAt) {
        this.erasedAt = erasedAt;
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
     * Sets the name.
     *
     * @param name the name value
     */

    public void setName(String name) {
        this.name = name;
    }

    /**
     * Sets the pipeline.
     *
     * @param pipeline the pipeline value
     */

    public void setPipeline(Pipeline pipeline) {
        this.pipeline = pipeline;
    }

    /**
     * Sets the queued duration.
     *
     * @param queuedDuration the queued duration value
     */

    public void setQueuedDuration(Double queuedDuration) {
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
     * Sets the stage.
     *
     * @param stage the stage value
     */

    public void setStage(String stage) {
        this.stage = stage;
    }

    /**
     * Sets the started at.
     *
     * @param startedAt the started at value
     */

    public void setStartedAt(Date startedAt) {
        this.startedAt = startedAt;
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

    public void setTag(boolean tag) {
        this.tag = tag;
    }

    /**
     * Sets the user.
     *
     * @param user the user value
     */

    public void setUser(User user) {
        this.user = user;
    }

    /**
     * Sets the web url.
     *
     * @param webUrl the web url value
     */

    public void setWebUrl(String webUrl) {
        this.webUrl = webUrl;
    }

}

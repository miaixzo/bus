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
 * The registry repository tag class.
 *
 * @author Kimi Liu
 */
public class RegistryRepositoryTag implements Serializable {

    @Serial
    private static final long serialVersionUID = 2551155500001L;

    /**
     * The name value.
     */
    private String name;

    /**
     * The path value.
     */
    private String path;

    /**
     * The location value.
     */
    private String location;

    /**
     * The revision value.
     */
    private String revision;

    /**
     * The short revision value.
     */
    private String shortRevision;

    /**
     * The digest value.
     */
    private String digest;

    /**
     * The created at value.
     */
    private Date createdAt;

    /**
     * The total size value.
     */
    private Long totalSize;

    /**
     * Constructs a new {@code RegistryRepositoryTag} instance.
     */
    public RegistryRepositoryTag() {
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
     * Returns the created at.
     *
     * @return the result
     */

    public Date getCreatedAt() {
        return createdAt;
    }

    /**
     * Returns the digest.
     *
     * @return the result
     */

    public String getDigest() {
        return digest;
    }

    /**
     * Returns the location.
     *
     * @return the result
     */

    public String getLocation() {
        return location;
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
     * Returns the path.
     *
     * @return the result
     */

    public String getPath() {
        return path;
    }

    /**
     * Returns the revision.
     *
     * @return the result
     */

    public String getRevision() {
        return revision;
    }

    /**
     * Returns the short revision.
     *
     * @return the result
     */

    public String getShortRevision() {
        return shortRevision;
    }

    /**
     * Returns the total size.
     *
     * @return the result
     */

    public Long getTotalSize() {
        return totalSize;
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
     * Sets the digest.
     *
     * @param digest the digest value
     */

    public void setDigest(String digest) {
        this.digest = digest;
    }

    /**
     * Sets the location.
     *
     * @param location the location value
     */

    public void setLocation(String location) {
        this.location = location;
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
     * Sets the path.
     *
     * @param path the path value
     */

    public void setPath(String path) {
        this.path = path;
    }

    /**
     * Sets the revision.
     *
     * @param revision the revision value
     */

    public void setRevision(String revision) {
        this.revision = revision;
    }

    /**
     * Sets the short revision.
     *
     * @param shortRevision the short revision value
     */

    public void setShortRevision(String shortRevision) {
        this.shortRevision = shortRevision;
    }

    /**
     * Sets the total size.
     *
     * @param totalSize the total size value
     */

    public void setTotalSize(Long totalSize) {
        this.totalSize = totalSize;
    }

}

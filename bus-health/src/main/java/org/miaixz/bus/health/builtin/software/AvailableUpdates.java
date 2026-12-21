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
package org.miaixz.bus.health.builtin.software;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

import org.miaixz.bus.core.lang.annotation.Immutable;

/**
 * The updates to installed applications that the operating system's package manager knows are available, and when it
 * last checked its repositories for them.
 * <p>
 * This is a best-effort report. The list reflects only what the system already knows: Bus never refreshes a package
 * index or contacts a repository. An empty list can mean that the system is up to date, that it has not checked
 * recently, or that the package manager could not be read; {@link #getLastChecked()} helps tell these apart, and is
 * {@code 0} where nothing is known.
 *
 * @author Kimi Liu
 */
@Immutable
public class AvailableUpdates {

    /**
     * No updates, and no record of a check; returned on platforms that do not support listing updates.
     */
    public static final AvailableUpdates NONE = new AvailableUpdates(0L, null);

    /**
     * Last package index check, in epoch milliseconds.
     */
    private final long lastChecked;

    /**
     * Updates reported by the package manager.
     */
    private final List<SoftwareUpdate> updates;

    /**
     * Constructs an {@code AvailableUpdates} with the specified details.
     *
     * @param lastChecked When the package manager last checked its repositories, in milliseconds since the epoch, or
     *                    {@code 0} if unknown.
     * @param updates     The available updates (can be {@code null}, in which case an empty list is used).
     */
    public AvailableUpdates(long lastChecked, List<SoftwareUpdate> updates) {
        this.lastChecked = lastChecked;
        this.updates = updates != null ? Collections.unmodifiableList(new ArrayList<>(updates))
                : Collections.emptyList();
    }

    /**
     * Gets when the package manager last checked its repositories for updates. The updates are only as current as this
     * check.
     * <p>
     * Where the package manager does not record its last successful check, this is the time its package index last
     * changed, which may be earlier than the last check but is never later.
     *
     * @return The time of the last check in milliseconds since the epoch, or {@code 0} if unknown.
     */
    public long getLastChecked() {
        return lastChecked;
    }

    /**
     * Gets the available updates.
     *
     * @return An unmodifiable list of updates, empty if there are none or the platform does not support listing them.
     */
    public List<SoftwareUpdate> getUpdates() {
        return updates;
    }

    @Override
    public String toString() {
        return "AvailableUpdates{" + "lastChecked=" + lastChecked + ", updates=" + updates + '}';
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AvailableUpdates)) {
            return false;
        }
        AvailableUpdates that = (AvailableUpdates) o;
        return lastChecked == that.lastChecked && Objects.equals(updates, that.updates);
    }

    @Override
    public int hashCode() {
        return Objects.hash(lastChecked, updates);
    }

}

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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.miaixz.bus.core.lang.annotation.Immutable;
import org.miaixz.bus.health.Parsing;

/**
 * An update to an installed application that the operating system's package manager knows is available.
 * <p>
 * The name is the package name, as {@link ApplicationInfo#getName()} reports it for the installed application. A
 * package may be installed for more than one architecture; where the platform reports one, the {@code architecture} key
 * of {@link #getAdditionalInfo()} holds it, matching the same key in {@link ApplicationInfo#getAdditionalInfo()}.
 *
 * @author Kimi Liu
 */
@Immutable
public class SoftwareUpdate {

    /**
     * Whether an update fixes a security problem, as far as the package manager says.
     */
    public enum Classification {
        /**
         * The package manager marks the update as fixing a security problem.
         */
        SECURITY,
        /**
         * The package manager marks the update as not being a security update.
         */
        OTHER,
        /**
         * The package manager does not say whether the update is a security update.
         */
        UNKNOWN
    }

    private final String name;
    private final String installedVersion;
    private final String availableVersion;
    private final Classification classification;
    private final Map<String, String> additionalInfo;

    /**
     * Constructs a {@code SoftwareUpdate} with the specified details.
     *
     * @param name             The name of the package, or {@code null} if not reported.
     * @param installedVersion The version currently installed, or {@code null} if not reported.
     * @param availableVersion The version the update would install, or {@code null} if not reported.
     * @param classification   Whether the update is a security update.
     * @param additionalInfo   A map of additional information (can be {@code null}, in which case an empty map is
     *                         used).
     */
    public SoftwareUpdate(String name, String installedVersion, String availableVersion, Classification classification,
            Map<String, String> additionalInfo) {
        this.name = Parsing.getStringValueOrEmpty(name);
        this.installedVersion = Parsing.getStringValueOrEmpty(installedVersion);
        this.availableVersion = Parsing.getStringValueOrEmpty(availableVersion);
        this.classification = classification;
        this.additionalInfo = additionalInfo != null ? Collections.unmodifiableMap(new LinkedHashMap<>(additionalInfo))
                : Collections.emptyMap();
    }

    /**
     * Gets the name of the package to be updated, which matches {@link ApplicationInfo#getName()} for the installed
     * application.
     *
     * @return The package name, or an empty string if not available.
     */
    public String getName() {
        return name;
    }

    /**
     * Gets the version currently installed.
     *
     * @return The installed version, or an empty string if not available.
     */
    public String getInstalledVersion() {
        return installedVersion;
    }

    /**
     * Gets the version the update would install.
     *
     * @return The available version, or an empty string if not available.
     */
    public String getAvailableVersion() {
        return availableVersion;
    }

    /**
     * Gets whether the update fixes a security problem, as far as the package manager says.
     *
     * @return The classification of the update.
     */
    public Classification getClassification() {
        return classification;
    }

    /**
     * Gets additional details that are platform-specific, such as the {@code architecture} of the package and the
     * {@code repository} offering the update.
     *
     * @return An unmodifiable map containing optional key-value pairs of update details.
     */
    public Map<String, String> getAdditionalInfo() {
        return additionalInfo;
    }

    @Override
    public String toString() {
        return "SoftwareUpdate{" + "name=" + name + ", installedVersion=" + installedVersion + ", availableVersion="
                + availableVersion + ", classification=" + classification + ", additionalInfo=" + additionalInfo + '}';
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof SoftwareUpdate)) {
            return false;
        }
        SoftwareUpdate that = (SoftwareUpdate) o;
        return classification == that.classification && Objects.equals(name, that.name)
                && Objects.equals(installedVersion, that.installedVersion)
                && Objects.equals(availableVersion, that.availableVersion)
                && Objects.equals(additionalInfo, that.additionalInfo);
    }

    @Override
    public int hashCode() {
        return Objects.hash(name, installedVersion, availableVersion, classification, additionalInfo);
    }

}

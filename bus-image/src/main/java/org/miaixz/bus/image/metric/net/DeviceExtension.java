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
package org.miaixz.bus.image.metric.net;

import java.io.Serial;
import java.io.Serializable;

import org.miaixz.bus.image.Device;
import org.miaixz.bus.image.metric.Connection;

/**
 * Base for device-owned configuration extensions, connection-use checks and reconfiguration hooks.
 *
 * @author Kimi Liu
 */
public class DeviceExtension implements Serializable {

    @Serial
    private static final long serialVersionUID = 2556300500001L;

    /**
     * The device value.
     */
    protected Device device;

    /**
     * Constructs a new DeviceExtension instance.
     */
    public DeviceExtension() {
        // No initialization required.
    }

    /**
     * Gets the device.
     *
     * @return the device.
     */
    public Device getDevice() {
        return device;
    }

    /**
     * Sets the device.
     *
     * @param device the device.
     */
    public void setDevice(Device device) {
        if (device != null && this.device != null)
            throw new IllegalStateException("already owned by Device: " + device.getDeviceName());
        this.device = device;
    }

    /**
     * Executes the verify not used operation.
     *
     * @param conn the conn.
     */
    public void verifyNotUsed(Connection conn) {

    }

    /**
     * Creates an unattached extension for a device being reconfigured. Extensions with constructor dependencies can
     * override this method to supply those dependencies from the source instance.
     *
     * @return a new extension of the same type, without a device owner
     * @throws RuntimeException if the public no-argument constructor cannot be invoked
     */
    public DeviceExtension newExtension() {
        try {
            return getClass().getConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException("Failed to instantiate " + getClass().getName(), e);
        }
    }

    /**
     * Executes the reconfigure operation.
     *
     * @param from the from.
     */
    public void reconfigure(DeviceExtension from) {

    }

}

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
package org.miaixz.bus.health.windows.driver.wmi;

import java.util.List;

import com.sun.jna.platform.win32.COM.WbemcliUtil.WmiQuery;
import com.sun.jna.platform.win32.COM.WbemcliUtil.WmiResult;

import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.health.windows.WmiKit;
import org.miaixz.bus.health.windows.WmiQueryHandler;

/**
 * Queries hardware-monitor WMI data for sensor values.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class OhmSensor {

    /**
     * The WMI namespace for Open Hardware Monitor.
     */
    public static final String OHM_NAMESPACE = WmiKit.OHM_NAMESPACE;

    /**
     * The WMI class name for sensors.
     */
    public static final String SENSOR = "Sensor";

    /**
     * Keeps hardware-monitor sensor queries on the static API.
     */
    public OhmSensor() {
        // No initialization required.
    }

    /**
     * Queries the sensor value of a hardware identifier and sensor type.
     *
     * @param h          An instantiated {@link WmiQueryHandler}. User should have already initialized COM.
     * @param namespace  the WMI namespace to query, either {@link #OHM_NAMESPACE} or {@link LhmSensor#LHM_NAMESPACE}
     * @param identifier The identifier whose value to query.
     * @param sensorType The type of sensor to query.
     * @return The sensor value.
     */
    public static WmiResult<ValueProperty> querySensorValue(
            WmiQueryHandler h,
            String namespace,
            String identifier,
            String sensorType) {
        return querySensorValue(h, namespace, List.of(identifier), sensorType);
    }

    /**
     * Queries one sensor type across multiple hardware identifiers.
     *
     * @param h           The query handler, with COM initialized.
     * @param namespace   The hardware monitor WMI namespace.
     * @param identifiers The hardware identifiers.
     * @param sensorType  The sensor type to query.
     * @return The matching sensor readings.
     */
    public static WmiResult<ValueProperty> querySensorValue(
            WmiQueryHandler h,
            String namespace,
            List<String> identifiers,
            String sensorType) {
        WmiQuery<ValueProperty> ohmSensorQuery = new WmiQuery<>(namespace,
                buildSensorWmiClassNameWithWhere(identifiers, sensorType), ValueProperty.class);
        return h.queryWMI(ohmSensorQuery, false);
    }

    /**
     * Queries an Open Hardware Monitor sensor using its default namespace.
     *
     * @param h          an instantiated {@link WmiQueryHandler}; COM must already be initialized
     * @param identifier the hardware identifier whose value to query
     * @param sensorType the sensor type to query
     * @return the sensor value result
     */
    public static WmiResult<ValueProperty> querySensorValue(WmiQueryHandler h, String identifier, String sensorType) {
        return querySensorValue(h, OHM_NAMESPACE, identifier, sensorType);
    }

    /**
     * Builds the WMI class name with WHERE clause for sensor value queries.
     *
     * @param identifier The identifier whose value to query
     * @param sensorType The type of sensor to query
     * @return the WMI class name with WHERE clause
     */
    public static String buildSensorWmiClassNameWithWhere(String identifier, String sensorType) {
        return buildSensorWmiClassNameWithWhere(List.of(identifier), sensorType);
    }

    /**
     * Builds a filter for matching sensors of one type across several hardware parents.
     *
     * @param identifiers The hardware identifiers, with at least one entry.
     * @param sensorType  The sensor type.
     * @return The WMI class name and filter.
     */
    public static String buildSensorWmiClassNameWithWhere(List<String> identifiers, String sensorType) {
        StringBuilder sb = new StringBuilder(SENSOR).append(" WHERE ");
        boolean multiple = identifiers.size() > 1;
        if (multiple) {
            sb.append(Symbol.C_PARENTHESE_LEFT);
        }
        for (int i = 0; i < identifiers.size(); i++) {
            if (i > 0) {
                sb.append(" OR ");
            }
            sb.append("Parent = \"").append(identifiers.get(i)).append(Symbol.C_DOUBLE_QUOTES);
        }
        if (multiple) {
            sb.append(Symbol.C_PARENTHESE_RIGHT);
        }
        sb.append(" AND SensorType = \"").append(sensorType).append(Symbol.C_DOUBLE_QUOTES);
        return sb.toString();
    }

    /**
     * Sensor value property
     *
     * @author Kimi Liu
     */
    public enum ValueProperty {
        /**
         * The monitor's name for this sensor.
         */
        NAME,

        /**
         * Executes the value operation.
         */
        VALUE

    }

}

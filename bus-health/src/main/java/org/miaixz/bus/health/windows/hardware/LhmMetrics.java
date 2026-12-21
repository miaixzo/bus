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
package org.miaixz.bus.health.windows.hardware;

import static java.nio.charset.StandardCharsets.UTF_8;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.Immutable;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.health.Builder;
import org.miaixz.bus.health.Parsing;
import org.miaixz.bus.logger.Logger;

/**
 * Reads sensor values from the web server of a running LibreHardwareMonitor application.
 * <p>
 * LibreHardwareMonitor 0.9.5 and later no longer publish the {@code ROOT\LibreHardwareMonitor} WMI namespace; their
 * built-in web server replaces it. The server is off by default. A user turns it on in the application (Options, Remote
 * Web Server, Run) and gives Bus its address in {@link Builder#_WINDOWS_LHM_URL}.
 * <p>
 * The {@code /metrics} endpoint is read rather than {@code /data.json}. It is one line per sensor, it gives every value
 * in base units with an invariant decimal point, and its format is the same in every release that has it. The raw value
 * in {@code data.json} changed from a localized string with units in 0.9.6 to a number afterward.
 *
 * @author Kimi Liu
 */
@ThreadSafe
final class LhmMetrics {

    /**
     * The processor's temperature sensors, in degrees Celsius.
     */
    public static final String CPU_TEMPERATURE = "lhm_cpu_temperature_celsius";
    /**
     * The processor's voltage sensors, in volts.
     */
    public static final String CPU_VOLTAGE = "lhm_cpu_voltage_volts";
    /**
     * Fan sensors on the motherboard, in RPM. A Super I/O chip is a child of the motherboard, and the server names its
     * sensors after the parent's hardware type.
     */
    public static final String MOTHERBOARD_FAN = "lhm_motherboard_fan_rpm";
    /**
     * Voltage sensors on the motherboard, including the Super I/O chip's {@code Vcore}, in volts.
     */
    public static final String MOTHERBOARD_VOLTAGE = "lhm_motherboard_voltage_volts";

    /**
     * The metrics endpoint path.
     */
    private static final String ENDPOINT = "/metrics";

    /**
     * The HTTP connection timeout in milliseconds.
     */
    private static final int CONNECT_TIMEOUT_MS = 500;
    /**
     * The HTTP read timeout in milliseconds.
     */
    private static final int READ_TIMEOUT_MS = 500;
    /**
     * The total response body deadline in milliseconds.
     */
    private static final int BODY_DEADLINE_MS = 2000;
    /**
     * The maximum response body length in characters.
     */
    private static final int MAX_BODY_CHARS = 1 << 20;

    // lhm_cpu_temperature_celsius {"sensorName"="CPU Package", ..., "hardwareId"="/intelcpu/0", ...} 45.5
    // A timestamp in milliseconds follows the value in 0.9.5, which lists up to five samples per sensor, and in
    // later versions when the request asks for one.
    /**
     * A sensor sample and its optional timestamp.
     */
    private static final Pattern SAMPLE = Pattern.compile("^(lhm_\\w++)\\s*+\\{(.*)\\}\\s++(\\S++)(?:\\s++(\\d++))?$");
    /**
     * A key and quoted value in the sample labels.
     */
    private static final Pattern LABEL = Pattern.compile("\"(\\w++)\"=\"([^\"]*+)\"");

    /**
     * Private constructor for the LibreHardwareMonitor metrics reader.
     */
    private LhmMetrics() {
        // No initialization required.
    }

    /**
     * Fetches and parses the {@code /metrics} endpoint of a LibreHardwareMonitor web server.
     *
     * @param baseUrl the server's address, such as {@code http://127.0.0.1:8085}; a URL already ending in
     *                {@code /metrics} is used as given
     * @return the readings, empty if the server could not be reached, is not an {@code http} or {@code https} address,
     *         or returned none
     */
    public static List<Reading> query(String baseUrl) {
        return query(baseUrl, READ_TIMEOUT_MS, BODY_DEADLINE_MS);
    }

    /**
     * Fetches and parses the {@code /metrics} endpoint with the given read limits. Package-private so a test can allow
     * for a slow machine without changing how long a caller waits.
     *
     * @param baseUrl        the server's address, as for {@link #query(String)}
     * @param readTimeoutMs  how long a blocked read may wait for data
     * @param bodyDeadlineMs how long the whole body may take
     * @return the readings, as for {@link #query(String)}
     */
    static List<Reading> query(String baseUrl, int readTimeoutMs, int bodyDeadlineMs) {
        String url = metricsUrl(baseUrl);
        HttpURLConnection conn = null;
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme();
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) {
                Logger.debug(false, "Health", "Not an http or https address for LibreHardwareMonitor: {}", url);
                return Collections.emptyList();
            }
            // The server is local, or on a host the user named; a proxy configured for the JVM is not meant for it
            conn = (HttpURLConnection) uri.toURL().openConnection(Proxy.NO_PROXY);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(readTimeoutMs);
            conn.setUseCaches(false);
            conn.setInstanceFollowRedirects(false);
            int status = conn.getResponseCode();
            if (status != HttpURLConnection.HTTP_OK) {
                Logger.debug(false, "Health", "LibreHardwareMonitor at {} returned HTTP {}", url, status);
                return Collections.emptyList();
            }
            try (Reader reader = new InputStreamReader(conn.getInputStream(), UTF_8)) {
                String body = readBounded(
                        reader,
                        MAX_BODY_CHARS,
                        System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(bodyDeadlineMs));
                if (body == null) {
                    Logger.debug(
                            false,
                            "Health",
                            "LibreHardwareMonitor at {} sent more than {} characters or took too long",
                            url,
                            MAX_BODY_CHARS);
                    return Collections.emptyList();
                }
                return parse(Arrays.asList(body.split("\n", -1)));
            }
        } catch (IOException | IllegalArgumentException e) {
            Logger.debug(false, "Health", "Unable to read LibreHardwareMonitor at {}", url, e);
            return Collections.emptyList();
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    /**
     * Reads a response body, giving up once it exceeds a size or a deadline.
     *
     * @param reader        the body
     * @param maxChars      the largest body to accept
     * @param deadlineNanos the {@link System#nanoTime()} by which the body must be complete
     * @return the body, or {@code null} if it was too large or too slow
     * @throws IOException if reading fails
     */
    static String readBounded(Reader reader, int maxChars, long deadlineNanos) throws IOException {
        StringBuilder sb = new StringBuilder();
        char[] buf = new char[8192];
        int n;
        while ((n = reader.read(buf)) != -1) {
            sb.append(buf, 0, n);
            if (sb.length() > maxChars || System.nanoTime() - deadlineNanos > 0) {
                return null;
            }
        }
        return System.nanoTime() - deadlineNanos > 0 ? null : sb.toString();
    }

    /**
     * Builds the endpoint address from the configured one.
     *
     * @param baseUrl the configured address
     * @return the address of the {@code /metrics} endpoint
     */
    static String metricsUrl(String baseUrl) {
        String url = baseUrl.trim();
        if (url.endsWith(ENDPOINT)) {
            return url;
        }
        while (url.endsWith(Symbol.SLASH)) {
            url = url.substring(Normal._0, url.length() - Normal._1);
        }
        return url + ENDPOINT;
    }

    /**
     * Parses the {@code /metrics} response. Comment lines and samples whose value is not a number are skipped. Where a
     * sensor appears more than once, as in 0.9.5, which lists its recent history, only the sample with the latest
     * timestamp is kept.
     *
     * @param lines the response body, one sample per line
     * @return one reading per sensor, in the order each sensor first appears
     */
    public static List<Reading> parse(List<String> lines) {
        Map<String, Reading> readings = new LinkedHashMap<>();
        Map<String, Long> timestamps = new HashMap<>();
        for (String line : lines) {
            Matcher sample = SAMPLE.matcher(line.trim());
            // A comment line, or a sample whose value is not a number
            double value = sample.matches() ? Parsing.parseDoubleOrDefault(sample.group(Normal._3), Double.NaN)
                    : Double.NaN;
            if (Double.isNaN(value)) {
                continue;
            }
            String hardwareId = Normal.EMPTY;
            String sensorId = Normal.EMPTY;
            String sensorName = Normal.EMPTY;
            Matcher label = LABEL.matcher(sample.group(Normal._2));
            while (label.find()) {
                switch (label.group(Normal._1)) {
                    case "hardwareId":
                        hardwareId = label.group(Normal._2);
                        break;

                    case "sensorId":
                        sensorId = label.group(Normal._2);
                        break;

                    case "sensorName":
                        sensorName = label.group(Normal._2);
                        break;

                    default:
                        break;
                }
            }
            String key = sample.group(Normal._1) + Symbol.C_SPACE + hardwareId + Symbol.C_SPACE + sensorId
                    + Symbol.C_SPACE + sensorName;
            long timestamp = Parsing.parseLongOrDefault(sample.group(Normal._4), -1L);
            Long previous = timestamps.get(key);
            if (previous == null || timestamp > previous) {
                readings.put(key, new Reading(sample.group(Normal._1), hardwareId, sensorName, value));
                timestamps.put(key, timestamp);
            }
        }
        return Collections.unmodifiableList(new ArrayList<>(readings.values()));
    }

    /**
     * One sensor reading from the {@code /metrics} endpoint.
     */
    @Immutable
    public static final class Reading {

        /**
         * The reading's metric.
         */
        private final String metric;
        /**
         * The reading's hardwareId.
         */
        private final String hardwareId;
        /**
         * The reading's sensorName.
         */
        private final String sensorName;
        /**
         * The reading's value.
         */
        private final double value;

        /**
         * Creates a reading.
         *
         * @param metric     the metric name, which encodes the hardware type, the sensor type and the unit
         * @param hardwareId the hardware identifier, such as {@code /intelcpu/0}
         * @param sensorName the sensor name, such as {@code CPU Package}
         * @param value      the value, in the unit the metric name states
         */
        public Reading(String metric, String hardwareId, String sensorName, double value) {
            this.metric = metric;
            this.hardwareId = hardwareId;
            this.sensorName = sensorName;
            this.value = value;
        }

        /**
         * Gets the metric name.
         *
         * @return the metric name, such as {@link LhmMetrics#CPU_TEMPERATURE}
         */
        public String getMetric() {
            return metric;
        }

        /**
         * Gets the hardware identifier.
         *
         * @return the identifier of the hardware carrying the sensor, such as {@code /intelcpu/0}
         */
        public String getHardwareId() {
            return hardwareId;
        }

        /**
         * Gets the sensor name.
         *
         * @return the sensor name, such as {@code CPU Package}
         */
        public String getSensorName() {
            return sensorName;
        }

        /**
         * Gets the value.
         *
         * @return the value, in the unit the metric name states
         */
        public double getValue() {
            return value;
        }

        /**
         * Returns a string representation of this {@code Reading}.
         *
         * @return a string representation of this {@code Reading}
         */
        @Override
        public String toString() {
            return metric + '{' + hardwareId + Symbol.C_SPACE + sensorName + "}=" + value;
        }

    }

}

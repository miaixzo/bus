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
package org.miaixz.bus.health.windows;

import java.util.HashMap;
import java.util.Map;

import org.miaixz.bus.core.lang.annotation.NotThreadSafe;
import org.miaixz.bus.health.Formats;
import org.miaixz.bus.health.builtin.jna.ByRef;
import org.miaixz.bus.health.windows.PerfDataKit.PerfCounter;
import org.miaixz.bus.logger.Logger;

/**
 * Handles Performance Counter Queries This class is not thread safe. Each query handler instance should only be used in
 * a single thread, preferably in a try-with-resources block.
 *
 * @author Kimi Liu
 */
@NotThreadSafe
public class PerfCounterQueryHandler implements AutoCloseable {

    /**
     * Map of counter handles.
     */
    private final Map<PerfCounter, ByRef.CloseableHANDLEByReference> counterHandleMap = new HashMap<>();

    /**
     * The query handle.
     */
    private ByRef.CloseableHANDLEByReference queryHandle = null;

    /**
     * Creates a new PerfCounterQueryHandler instance.
     */
    public PerfCounterQueryHandler() {
        // No initialization required.
    }

    /**
     * Begin monitoring a Performance Data counter.
     *
     * @param counter A PerfCounter object.
     * @return True if the counter was successfully added to the query.
     */
    public boolean addCounterToQuery(PerfCounter counter) {
        // Open a new query or get the handle to an existing one
        if (this.queryHandle == null) {
            this.queryHandle = new ByRef.CloseableHANDLEByReference();
            if (!PerfDataKit.openQuery(this.queryHandle)) {
                Logger.warn(false, "Health", "Failed to open a query for PDH counter: {}", counter.getCounterPath());
                this.queryHandle.close();
                this.queryHandle = null;
                return false;
            }
        }
        // Get a new handle for the counter
        ByRef.CloseableHANDLEByReference p = new ByRef.CloseableHANDLEByReference();
        if (!PerfDataKit.addCounter(this.queryHandle, counter.getCounterPath(), p)) {
            Logger.warn(false, "Health", "Failed to add counter for PDH counter: {}", counter.getCounterPath());
            p.close();
            return false;
        }
        counterHandleMap.put(counter, p);
        return true;
    }

    /**
     * Stop monitoring a Performance Data counter.
     *
     * @param counter A PerfCounter object
     * @return True if the counter was successfully removed.
     */
    public boolean removeCounterFromQuery(PerfCounter counter) {
        boolean success = false;
        try (ByRef.CloseableHANDLEByReference href = counterHandleMap.remove(counter)) {
            // null if handle wasn't present
            if (href != null) {
                success = PerfDataKit.removeCounter(href);
            }
        }
        if (counterHandleMap.isEmpty() && this.queryHandle != null) {
            PerfDataKit.closeQuery(this.queryHandle);
            this.queryHandle.close();
            this.queryHandle = null;
        }
        return success;
    }

    /**
     * Stop monitoring all Performance Data counters and release their resources
     */
    public void removeAllCounters() {
        // Remove all counters from counterHandle map
        for (ByRef.CloseableHANDLEByReference href : counterHandleMap.values()) {
            PerfDataKit.removeCounter(href);
            href.close();
        }
        counterHandleMap.clear();
        // Remove query
        if (this.queryHandle != null) {
            PerfDataKit.closeQuery(this.queryHandle);
            this.queryHandle.close();
            this.queryHandle = null;
        }
    }

    /**
     * Update all counters on this query.
     *
     * @return The timestamp for the update of all the counters, in milliseconds since the epoch, or 0 if the update
     *         failed
     */
    public long updateQuery() {
        if (this.queryHandle == null) {
            Logger.warn(false, "Health", "Query does not exist to update.");
            return 0L;
        }
        return PerfDataKit.updateQueryTimestamp(queryHandle);
    }

    /**
     * Query the raw counter value of a Performance Data counter. Further mathematical manipulation/conversion is left
     * to the caller.
     *
     * @param counter The counter to query
     * @return The raw value of the counter
     */
    public long queryCounter(PerfCounter counter) {
        if (!counterHandleMap.containsKey(counter)) {
            if (Logger.isWarnEnabled()) {
                Logger.warn(false, "Health", "Counter {} does not exist to query.", counter.getCounterPath());
            }
            return 0;
        }
        long value = counter.isBaseCounter() ? PerfDataKit.querySecondCounter(counterHandleMap.get(counter))
                : PerfDataKit.queryCounter(counterHandleMap.get(counter));
        if (value < 0) {
            if (Logger.isWarnEnabled()) {
                Logger.warn(
                        false,
                        "Health",
                        "Error querying counter {}: {}",
                        counter.getCounterPath(),
                        Formats.formatError((int) value));
            }
            return 0L;
        }
        return value;
    }

    /**
     * Closes this resource.
     */
    @Override
    public void close() {
        removeAllCounters();
    }

    /**
     * Reads all instances for a collected wildcard counter.
     *
     * @param counter the wildcard counter
     * @return instance rows or {@code null} if collection failed
     */
    java.util.List<PerfDataKit.CounterSample> queryCounterArray(PerfCounter counter) {
        var handle = counterHandleMap.get(counter);
        return handle == null ? null : PerfDataKit.queryCounterArray(handle, counter.isBaseCounter());
    }

    /**
     * Reads a valid sample from a collected single-instance counter.
     *
     * @param counter the counter to read
     * @return the value, or {@code null} if it was unavailable or invalid
     */
    public Long queryValidCounter(PerfCounter counter) {
        var handle = counterHandleMap.get(counter);
        return handle == null ? null : PerfDataKit.queryValidCounter(handle, counter.isBaseCounter());
    }

}

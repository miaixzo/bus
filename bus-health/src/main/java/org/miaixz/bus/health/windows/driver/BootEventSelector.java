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
package org.miaixz.bus.health.windows.driver;

import org.miaixz.bus.core.lang.Normal;

/**
 * Selects a Windows boot timestamp from a single reverse-chronological pass over the system event log. Each scan uses
 * its own selector so that it can stop before reading records from an earlier boot.
 *
 * @author Kimi Liu
 */
public final class BootEventSelector {

    /**
     * The time of the newest Event Log startup seen during this scan, in epoch seconds.
     */
    private long logStart;

    /**
     * The selected boot timestamp, or zero while older records might give a better answer.
     */
    private long bootTime;

    /**
     * Starts a scan with no recorded boot or log startup.
     */
    public BootEventSelector() {
    }

    /**
     * Considers the next event. System startup (12) takes precedence unless two log startups (6005) occur first, as can
     * happen with Fast Startup. The upper bits of the instance ID contain event flags.
     *
     * @param instanceId The full instance ID from the event record.
     * @param timestamp  The time the event was generated, in seconds since the epoch.
     * @return Whether the scan has enough information to stop.
     */
    public boolean offer(int instanceId, long timestamp) {
        if (bootTime > 0L) {
            return true;
        }
        switch (instanceId & Normal._65535) {
            case Normal._12:
                bootTime = timestamp;
                return true;

            case 6005:
                if (logStart > 0L) {
                    bootTime = logStart;
                    return true;
                }
                logStart = timestamp;
                return false;

            default:
                return false;
        }
    }

    /**
     * Returns the best timestamp seen so far, falling back to a single log startup when the scan ends.
     *
     * @return Boot time in epoch seconds, or zero if no matching event was found.
     */
    public long getBootTime() {
        return bootTime > 0L ? bootTime : logStart;
    }

}

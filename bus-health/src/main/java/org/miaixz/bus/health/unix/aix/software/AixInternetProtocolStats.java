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
package org.miaixz.bus.health.unix.aix.software;

import java.util.List;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.health.Memoizer;
import org.miaixz.bus.health.builtin.software.InternetProtocolStats;
import org.miaixz.bus.health.builtin.software.common.AbstractInternetProtocolStats;
import org.miaixz.bus.health.unix.aix.driver.perfstat.PerfstatBuffer;
import org.miaixz.bus.health.unix.aix.driver.perfstat.PerfstatBuffer.IpRow;

/**
 * Internet Protocol Stats implementation
 *
 * @author Kimi Liu
 */
@ThreadSafe
public class AixInternetProtocolStats extends AbstractInternetProtocolStats {

    /**
     * The ipstats value.
     */
    private final SupplierX<List<IpRow>> ipstats = Memoizer
            .memoize(PerfstatBuffer::queryIpRows, Memoizer.defaultExpiration());

    /**
     * Constructs a new AixInternetProtocolStats instance.
     */
    public AixInternetProtocolStats() {
        // No initialization required.
    }

    /**
     * Returns the tc pv4 stats.
     *
     * @return the get tc pv4 stats result
     */
    @Override
    public InternetProtocolStats.TcpStats getTCPv4Stats() {
        for (IpRow stat : ipstats.get()) {
            if (stat.tcp() != null) {
                return stat.tcp();
            }
        }
        return new InternetProtocolStats.TcpStats(0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L, 0L);
    }

    /**
     * Returns the ud pv4 stats.
     *
     * @return the get ud pv4 stats result
     */
    @Override
    public InternetProtocolStats.UdpStats getUDPv4Stats() {
        for (IpRow stat : ipstats.get()) {
            if (stat.udp() != null) {
                return stat.udp();
            }
        }
        return new InternetProtocolStats.UdpStats(0L, 0L, 0L, 0L);
    }

}

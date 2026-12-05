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
package org.miaixz.bus.health.builtin.software.common;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.miaixz.bus.core.center.function.SupplierX;
import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.annotation.ThreadSafe;
import org.miaixz.bus.health.Memoizer;
import org.miaixz.bus.health.builtin.software.OSProcess;
import org.miaixz.bus.logger.Logger;

/**
 * A process is an instance of a computer program that is being executed. It contains the program code and its current
 * activity. Depending on the operating system (OS), a process may be made up of multiple threads of execution that
 * execute instructions concurrently.
 *
 * @author Kimi Liu
 */
@ThreadSafe
public abstract class AbstractOSProcess implements OSProcess {

    /**
     * Reads the procfs working-directory link without resolving its target filesystem.
     *
     * @param link the procfs link
     * @return the working directory, or an empty string if the link cannot be read
     */
    protected String readWorkingDirectoryLink(String link) {
        try {
            String cwd = Files.readSymbolicLink(Path.of(link)).toString();
            int end = cwd.length();
            while (end > Normal._1 && cwd.charAt(end - Normal._1) == Symbol.C_SLASH) {
                end--;
            }
            return cwd.substring(Normal._0, end);
        } catch (IOException e) {
            Logger.trace(
                    false,
                    "Health",
                    "Couldn't find cwd for pid {}: {}",
                    getProcessID(),
                    e.getClass().getSimpleName());
            return Normal.EMPTY;
        }
    }

    /**
     * The cumulativeCpuLoad value.
     */
    private final SupplierX<Double> cumulativeCpuLoad = Memoizer
            .memoize(this::queryCumulativeCpuLoad, Memoizer.defaultExpiration());

    /**
     * The processID value.
     */
    private final int processID;

    /**
     * Creates a new AbstractOSProcess instance.
     *
     * @param pid the pid
     */
    public AbstractOSProcess(int pid) {
        this.processID = pid;
    }

    /**
     * Returns the process id.
     *
     * @return the get process id result
     */
    @Override
    public int getProcessID() {
        return this.processID;
    }

    /**
     * Returns the process cpu load cumulative.
     *
     * @return the get process cpu load cumulative result
     */
    @Override
    public double getProcessCpuLoadCumulative() {
        return cumulativeCpuLoad.get();
    }

    /**
     * Queries the cumulative cpu load.
     *
     * @return the query cumulative cpu load result
     */
    private double queryCumulativeCpuLoad() {
        return getUpTime() > 0d ? (getKernelTime() + getUserTime()) / (double) getUpTime() : 0d;
    }

    /**
     * Returns the process cpu load between ticks.
     *
     * @param priorSnapshot the prior snapshot
     * @return the get process cpu load between ticks result
     */
    @Override
    public double getProcessCpuLoadBetweenTicks(OSProcess priorSnapshot) {
        if (priorSnapshot != null && this.processID == priorSnapshot.getProcessID()
                && getUpTime() > priorSnapshot.getUpTime()) {
            return (getUserTime() - priorSnapshot.getUserTime() + getKernelTime() - priorSnapshot.getKernelTime())
                    / (double) (getUpTime() - priorSnapshot.getUpTime());
        }
        return getProcessCpuLoadCumulative();
    }

    /**
     * Returns the to string result.
     *
     * @return the to string result
     */
    @Override
    public String toString() {
        String builder = "OSProcess@" + Integer.toHexString(hashCode()) + "[processID=" + this.processID + ", name="
                + getName() + Symbol.C_BRACKET_RIGHT;
        return builder;
    }

}

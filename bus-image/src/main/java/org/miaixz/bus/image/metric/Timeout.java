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
package org.miaixz.bus.image.metric;

import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import org.miaixz.bus.logger.Logger;

/**
 * Schedules an association timeout and supports cancelling the pending expiration task.
 *
 * @author Kimi Liu
 */
public class Timeout implements Runnable {

    /**
     * The as value.
     */
    private final Association as;

    /**
     * The expired msg value.
     */
    private final String expiredMsg;

    /**
     * The cancel msg value.
     */
    private final String cancelMsg;

    /**
     * The future value.
     */
    private final ScheduledFuture<?> future;

    /**
     * Creates a new instance.
     *
     * @param as         the as.
     * @param expiredMsg the expired msg.
     * @param cancelMsg  the cancel msg.
     * @param timeout    the timeout.
     */
    public Timeout(Association as, String expiredMsg, String cancelMsg, int timeout) {
        this.as = as;
        this.expiredMsg = expiredMsg;
        this.cancelMsg = cancelMsg;
        this.future = as.getDevice().schedule(this, timeout, TimeUnit.MILLISECONDS);
    }

    /**
     * Executes the start operation.
     *
     * @param as         the as.
     * @param startMsg   the start msg.
     * @param expiredMsg the expired msg.
     * @param cancelMsg  the cancel msg.
     * @param timeout    the timeout.
     * @return the operation result.
     */
    public static Timeout start(Association as, String startMsg, String expiredMsg, String cancelMsg, int timeout) {
        Logger.debug(true, "Image", startMsg, as, timeout);
        return new Timeout(as, expiredMsg, cancelMsg, timeout);
    }

    /**
     * Executes the stop operation.
     */
    public void stop() {
        Logger.debug(false, "Image", cancelMsg, as);
        future.cancel(false);
    }

    /**
     * Executes the run operation.
     */
    @Override
    public void run() {
        synchronized (as) {
            Logger.info(false, "Image", expiredMsg, as);
            as.abort();
        }
    }

}

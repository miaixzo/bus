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
package org.miaixz.bus.image.nimble.opencv.waveform;

import org.miaixz.bus.image.UID;

/**
 * Identifies the supported lossless and lossy T.261 waveform transfer-syntax UIDs.
 *
 * @author Kimi Liu
 */
public final class T261TransferSyntax {

    /**
     * Prevents construction of the waveform transfer syntax utility.
     */
    private T261TransferSyntax() {
        // No initialization required.
    }

    /**
     * Returns the UID used for lossless T.261 waveform compression.
     *
     * @return lossless waveform transfer syntax UID
     */
    public static String lossless() {
        return UID.T261Lossless.uid;
    }

    /**
     * Returns the UID used for lossy T.261 waveform compression.
     *
     * @return lossy waveform transfer syntax UID
     */
    public static String lossy() {
        return UID.T261Lossy.uid;
    }

    /**
     * Tests whether a transfer syntax is one of the supported T.261 waveform syntaxes.
     *
     * @param tsuid source or destination DICOM transfer syntax UID
     * @return true for a supported lossless or lossy waveform syntax
     */
    public static boolean isT261(String tsuid) {
        return UID.T261Lossless.uid.equals(tsuid) || UID.T261Lossy.uid.equals(tsuid);
    }

    /**
     * Tests whether a transfer syntax identifies lossy T.261 waveform coding.
     *
     * @param tsuid source or destination DICOM transfer syntax UID
     * @return true only for the lossy waveform transfer syntax
     */
    public static boolean isLossy(String tsuid) {
        return UID.T261Lossy.uid.equals(tsuid);
    }

}

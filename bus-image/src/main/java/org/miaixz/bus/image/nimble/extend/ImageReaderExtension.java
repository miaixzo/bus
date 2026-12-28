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
package org.miaixz.bus.image.nimble.extend;

import java.io.Serial;

import org.miaixz.bus.image.metric.net.DeviceExtension;
import org.miaixz.bus.image.nimble.codec.ImageReaderFactory;

/**
 * Device configuration extension carrying an image-reader factory and its reconfiguration behavior.
 *
 * @author Kimi Liu
 */
public class ImageReaderExtension extends DeviceExtension {

    @Serial
    private static final long serialVersionUID = 2556365566281L;

    /**
     * The factory value.
     */
    public volatile ImageReaderFactory factory;

    /**
     * Creates a new instance.
     *
     * @param factory the factory.
     */
    public ImageReaderExtension(ImageReaderFactory factory) {
        if (factory == null)
            throw new NullPointerException();
        this.factory = factory;
    }

    /**
     * Gets the image reader factory.
     *
     * @return the image reader factory.
     */
    public ImageReaderFactory getImageReaderFactory() {
        return factory;
    }

    /**
     * Creates a distinct device extension using the same codec factory as reconfiguration.
     *
     * @return a detached extension retaining the source factory
     */
    @Override
    public DeviceExtension newExtension() {
        return getClass() == ImageReaderExtension.class ? new ImageReaderExtension(factory) : super.newExtension();
    }

    /**
     * Executes the reconfigure operation.
     *
     * @param from the from.
     */
    @Override
    public void reconfigure(DeviceExtension from) {
        reconfigureImageReader((ImageReaderExtension) from);
    }

    /**
     * Executes the reconfigure image reader operation.
     *
     * @param from the from.
     */
    private void reconfigureImageReader(ImageReaderExtension from) {
        factory = from.factory;
    }

}

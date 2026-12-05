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
package org.miaixz.bus.image.metric.json.imageio;

import java.util.Map;

import jakarta.json.stream.JsonParser;

import org.miaixz.bus.image.Device;
import org.miaixz.bus.image.metric.json.ConfigurationDelegate;
import org.miaixz.bus.image.metric.json.JSONReader;
import org.miaixz.bus.image.metric.json.JSONWriter;
import org.miaixz.bus.image.metric.json.JsonConfigurationExtension;
import org.miaixz.bus.image.nimble.codec.ImageWriterFactory;
import org.miaixz.bus.image.nimble.extend.ImageWriterExtension;

/**
 * JSON configuration extension for device-specific image-writer factories and their parameters.
 *
 * @author Kimi Liu
 */
public class JsonImageWriterConfiguration extends JsonConfigurationExtension {

    /**
     * Constructs a new JsonImageWriterConfiguration instance.
     */
    public JsonImageWriterConfiguration() {
        // No initialization required.
    }

    /**
     * Stores the to.
     *
     * @param device the device.
     * @param writer the writer.
     */
    @Override
    protected void storeTo(Device device, JSONWriter writer) {
        ImageWriterExtension ext = device.getDeviceExtension(ImageWriterExtension.class);
        if (ext == null)
            return;

        writer.writeStartArray("dcmImageWriter");
        for (Map.Entry<String, ImageWriterFactory.ImageWriterParam> entry : ext.getImageWriterFactory().getEntries()) {
            writer.writeStartObject();
            String tsuid = entry.getKey();
            ImageWriterFactory.ImageWriterParam param = entry.getValue();
            writer.writeNotNullOrDef("dicomTransferSyntax", tsuid, null);
            writer.writeNotNullOrDef("dcmIIOFormatName", param.formatName, null);
            writer.writeNotNullOrDef("dcmJavaClassName", param.className, null);
            writer.writeNotNullOrDef("dcmPatchJPEGLS", param.patchJPEGLS, null);
            writer.writeNotEmpty("dcmImageWriteParam", param.imageWriteParams);

            writer.writeEnd();
        }

        writer.writeEnd();
    }

    /**
     * Loads the device extension.
     *
     * @param device the device.
     * @param reader the reader.
     * @param config the config.
     * @return true if the condition is met; otherwise false.
     */
    @Override
    public boolean loadDeviceExtension(Device device, JSONReader reader, ConfigurationDelegate config) {
        if (!reader.getString().equals("dcmImageWriter"))
            return false;

        ImageWriterFactory factory = new ImageWriterFactory();
        reader.next();
        reader.expect(JsonParser.Event.START_ARRAY);
        while (reader.next() == JsonParser.Event.START_OBJECT) {
            String tsuid = null;
            String formatName = null;
            String className = null;
            String patchJPEGLS = null;
            String[] imageWriteParam = {};
            while (reader.next() == JsonParser.Event.KEY_NAME) {
                switch (reader.getString()) {
                    case "dicomTransferSyntax":
                        tsuid = reader.stringValue();
                        break;

                    case "dcmIIOFormatName":
                        formatName = reader.stringValue();
                        break;

                    case "dcmJavaClassName":
                        className = reader.stringValue();
                        break;

                    case "dcmPatchJPEGLS":
                        patchJPEGLS = reader.stringValue();
                        break;

                    case "dcmImageWriteParam":
                        imageWriteParam = reader.stringArray();
                        break;

                    default:
                        reader.skipUnknownProperty();
                }
            }
            reader.expect(JsonParser.Event.END_OBJECT);
            factory.put(
                    tsuid,
                    new ImageWriterFactory.ImageWriterParam(formatName, className, patchJPEGLS, imageWriteParam));
        }
        device.addDeviceExtension(new ImageWriterExtension(factory));
        return true;
    }

}

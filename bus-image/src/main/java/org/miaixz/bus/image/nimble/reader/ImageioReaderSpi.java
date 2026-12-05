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
package org.miaixz.bus.image.nimble.reader;

import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;

import javax.imageio.ImageReader;
import javax.imageio.spi.IIORegistry;
import javax.imageio.spi.ImageReaderSpi;
import javax.imageio.stream.ImageInputStream;

import org.miaixz.bus.image.galaxy.data.Implementation;

/**
 * ImageIO service provider that registers and creates the Java ImageIO DICOM reader.
 *
 * @author Kimi Liu
 */
public class ImageioReaderSpi extends ImageReaderSpi {

    /**
     * The vendor name value.
     */
    private static final String vendorName = "org.miaixz.bus.image";

    /**
     * The version value.
     */
    private static final String version = Implementation.getVersionName();

    /**
     * The format names value.
     */
    private static final String[] formatNames = { "dicom", "DICOM" };

    /**
     * The suffixes value.
     */
    private static final String[] suffixes = { "dcm", "dic", "dicm", "dicom" };

    /**
     * The mime types value.
     */
    private static final String[] MIMETypes = { "application/dicom" };

    /**
     * The input types value.
     */
    private static final Class<?>[] inputTypes = { ImageInputStream.class, InputStream.class, ImageioMetaData.class };

    static {
        ImageioCodec.disableDiskCache();
    }

    /**
     * Creates a new instance.
     */
    public ImageioReaderSpi() {
        super(vendorName, version, formatNames, suffixes, MIMETypes, ImageioReader.class.getName(), inputTypes, null, // writerSpiNames
                false, // supportsStandardStreamMetadataFormat
                null, // nativeStreamMetadataFormatName
                null, // nativeStreamMetadataFormatClassName
                null, // extraStreamMetadataFormatNames
                null, // extraStreamMetadataFormatClassNames
                false, // supportsStandardImageMetadataFormat
                null, // nativeImageMetadataFormatName
                null, // nativeImageMetadataFormatClassName
                null, // extraImageMetadataFormatNames
                null); // extraImageMetadataFormatClassNames
    }

    /**
     * Executes the register service provider operation.
     *
     * @return true if the condition is met; otherwise false.
     */
    public static boolean registerServiceProvider() {
        try {
            IIORegistry.getDefaultInstance().registerServiceProvider(new ImageioReaderSpi());
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Executes the deregister service provider operation.
     *
     * @param serviceProvider the service provider.
     * @return true if the condition is met; otherwise false.
     */
    public static boolean deregisterServiceProvider(ImageioReaderSpi serviceProvider) {
        if (serviceProvider == null) {
            return false;
        }
        try {
            IIORegistry.getDefaultInstance().deregisterServiceProvider(serviceProvider);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Gets the description.
     *
     * @param locale the locale.
     * @return the description.
     */
    @Override
    public String getDescription(Locale locale) {
        return "DICOM Image Reader";
    }

    /**
     * Determines whether decode input.
     *
     * @param source the source.
     * @return true if the condition is met; otherwise false.
     * @throws IOException if the operation cannot be completed.
     */
    @Override
    public boolean canDecodeInput(Object source) throws IOException {
        ImageInputStream iis = (ImageInputStream) source;
        iis.mark();
        try {
            int tag = iis.read() | (iis.read() << 8) | (iis.read() << 16) | (iis.read() << 24);
            return ((tag >= 0x00080000 && tag <= 0x00080016) || (iis.skipBytes(124) == 124 && iis.read() == 'D'
                    && iis.read() == 'I' && iis.read() == 'C' && iis.read() == 'M'));
        } finally {
            iis.reset();
        }
    }

    /**
     * Creates the reader instance.
     *
     * @param extension the extension.
     * @return the operation result.
     * @throws IOException if the operation cannot be completed.
     */
    @Override
    public ImageReader createReaderInstance(Object extension) throws IOException {
        return new ImageioReader(this);
    }

}

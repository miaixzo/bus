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

import java.nio.file.spi.FileTypeDetector;

import javax.imageio.spi.ImageWriterSpi;

import org.miaixz.bus.image.galaxy.data.ElementDictionary;
import org.miaixz.bus.image.galaxy.io.GenozipFileDetector;
import org.miaixz.bus.image.galaxy.io.ImageFileDetector;
import org.miaixz.bus.image.nimble.opencv.NativeJ2kImageReaderSpi;
import org.miaixz.bus.image.nimble.opencv.NativeJ2kImageWriterSpi;
import org.miaixz.bus.image.nimble.opencv.NativeJLSImageReaderSpi;
import org.miaixz.bus.image.nimble.opencv.NativeJLSImageWriterSpi;
import org.miaixz.bus.image.nimble.opencv.NativeJPEGImageReaderSpi;
import org.miaixz.bus.image.nimble.opencv.NativeJPEGImageWriterSpi;
import org.miaixz.bus.image.nimble.opencv.NativeJXLImageReaderSpi;
import org.miaixz.bus.image.nimble.opencv.NativeJXLImageWriterSpi;
import org.miaixz.bus.image.nimble.reader.RLEImageioReaderSpi;

/**
 * Module: {@code bus.image}
 *
 * <p>
 * Provides medical and general-purpose image processing capabilities.
 *
 * <p>
 * Includes DICOM data models and dictionaries, HL7 and network services, image metadata, media codecs, geometry and
 * multiplanar reconstruction, pixel transformations, streaming, and OpenCV-based operations.
 *
 * @author Kimi Liu
 */
module bus.image {

    requires java.desktop;
    requires java.naming;
    requires java.net.http;
    requires java.xml;

    requires bus.core;
    requires bus.crypto;
    requires bus.errors;
    requires bus.health;
    requires bus.logger;
    requires bus.opencv;

    requires static jakarta.json;
    requires static lombok;

    exports org.miaixz.bus.image;
    exports org.miaixz.bus.image.builtin;
    exports org.miaixz.bus.image.builtin.hp;
    exports org.miaixz.bus.image.builtin.ldap;
    exports org.miaixz.bus.image.galaxy;
    exports org.miaixz.bus.image.galaxy.data;
    exports org.miaixz.bus.image.galaxy.dict;
    exports org.miaixz.bus.image.galaxy.io;
    exports org.miaixz.bus.image.galaxy.media;
    exports org.miaixz.bus.image.metric;
    exports org.miaixz.bus.image.metric.api;
    exports org.miaixz.bus.image.metric.hl7;
    exports org.miaixz.bus.image.metric.hl7.api;
    exports org.miaixz.bus.image.metric.hl7.ldap;
    exports org.miaixz.bus.image.metric.hl7.net;
    exports org.miaixz.bus.image.metric.json;
    exports org.miaixz.bus.image.metric.json.hl7;
    exports org.miaixz.bus.image.metric.json.imageio;
    exports org.miaixz.bus.image.metric.ldap;
    exports org.miaixz.bus.image.metric.net;
    exports org.miaixz.bus.image.metric.pdu;
    exports org.miaixz.bus.image.metric.service;
    exports org.miaixz.bus.image.nimble;
    exports org.miaixz.bus.image.nimble.codec;
    exports org.miaixz.bus.image.nimble.codec.jpeg;
    exports org.miaixz.bus.image.nimble.codec.mp4;
    exports org.miaixz.bus.image.nimble.codec.mpeg;
    exports org.miaixz.bus.image.nimble.extend;
    exports org.miaixz.bus.image.nimble.geometry;
    exports org.miaixz.bus.image.nimble.mpr;
    exports org.miaixz.bus.image.nimble.opencv;
    exports org.miaixz.bus.image.nimble.opencv.waveform;
    exports org.miaixz.bus.image.nimble.opencv.lut;
    exports org.miaixz.bus.image.nimble.opencv.lut.colormap;
    exports org.miaixz.bus.image.nimble.opencv.op;
    exports org.miaixz.bus.image.nimble.opencv.seg;
    exports org.miaixz.bus.image.nimble.opencv.tile;
    exports org.miaixz.bus.image.nimble.reader;
    exports org.miaixz.bus.image.nimble.stream;
    exports org.miaixz.bus.image.plugin;

    // Allow ResourceKit to resolve the dictionary resource within this module.
    opens org.miaixz.bus.image.galaxy.dict to bus.core;

    uses ElementDictionary;

    provides FileTypeDetector with GenozipFileDetector, ImageFileDetector;

    provides javax.imageio.spi.ImageReaderSpi with org.miaixz.bus.image.nimble.ImageReaderSpi, NativeJ2kImageReaderSpi,
            NativeJLSImageReaderSpi, NativeJPEGImageReaderSpi, NativeJXLImageReaderSpi, RLEImageioReaderSpi;

    provides ImageWriterSpi
            with NativeJ2kImageWriterSpi, NativeJLSImageWriterSpi, NativeJPEGImageWriterSpi, NativeJXLImageWriterSpi;

}

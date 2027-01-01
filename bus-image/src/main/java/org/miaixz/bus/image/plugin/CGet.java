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
package org.miaixz.bus.image.plugin;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.xyz.IoKit;
import org.miaixz.bus.image.*;
import org.miaixz.bus.image.galaxy.ImageParam;
import org.miaixz.bus.image.galaxy.ImageProgress;
import org.miaixz.bus.image.metric.Connection;
import org.miaixz.bus.image.metric.QueryOption;
import org.miaixz.bus.image.metric.pdu.PresentationContext;
import org.miaixz.bus.logger.Logger;

/**
 * The {@code CGet} class provides a simple way to perform a DICOM C-GET operation. It encapsulates the setup and
 * execution of a {@link GetSCU} instance.
 *
 * @author Kimi Liu
 */
public class CGet {

    /**
     * Odd presentation context identifiers range from one to 255 inclusive.
     */
    static final int MAX_PRESENTATION_CONTEXTS = 128;

    /**
     * Storage contexts available after reserving the retrieval information model.
     */
    static final int MAX_STORAGE_CONTEXTS = MAX_PRESENTATION_CONTEXTS - 1;

    /**
     * Transfer syntaxes offered separately for still images, in decreasing priority.
     */
    private static final List<UID> IMAGE_SYNTAXES = List.of(
            UID.JPEGLosslessSV1,
            UID.JPEG2000Lossless,
            UID.JPEGBaseline8Bit,
            UID.JPEG2000,
            UID.JPEGLSLossless,
            UID.JPEGLossless,
            UID.RLELossless,
            UID.JPEGExtended12Bit,
            UID.JPEGLSNearLossless,
            UID.HTJ2KLossless,
            UID.HTJ2KLosslessRPCL,
            UID.HTJ2K,
            UID.JPEGXLLossless,
            UID.JPEGXLJPEGRecompression,
            UID.JPEGXL);

    /**
     * Video transfer syntaxes ordered by preference, including fragmentable streams.
     */
    private static final List<UID> VIDEO_SYNTAXES = List.of(
            UID.MPEG4HP41,
            UID.MPEG2MPML,
            UID.MPEG4HP41BD,
            UID.MPEG2MPHL,
            UID.MPEG4HP422D,
            UID.HEVCMP51,
            UID.HEVCM10P51,
            UID.MPEG4HP423D,
            UID.MPEG4HP42STEREO,
            UID.MPEG4HP41F,
            UID.MPEG2MPMLF,
            UID.MPEG4HP41BDF,
            UID.MPEG2MPHLF,
            UID.MPEG4HP422DF,
            UID.MPEG4HP423DF,
            UID.MPEG4HP42STEREOF);

    /**
     * Constructs a new CGet instance.
     */
    public CGet() {
        // No initialization required.
    }

    /**
     * Performs a DICOM C-GET operation.
     *
     * @param callingNode the configuration of the calling DICOM node.
     * @param calledNode  the configuration of the called DICOM node.
     * @param progress    the progress handler for the operation.
     * @param outputDir   the directory to store the retrieved files.
     * @param keys        the matching and return keys. Keys without values are treated as return keys.
     * @return a {@link Status} instance containing the DICOM response, status, error message, and progress.
     */
    public static Status process(
            Node callingNode,
            Node calledNode,
            ImageProgress progress,
            File outputDir,
            ImageParam... keys) {
        return process(null, callingNode, calledNode, progress, outputDir, keys);
    }

    /**
     * Performs a DICOM C-GET operation with advanced options.
     *
     * @param args        optional advanced parameters (proxy, authentication, connection, and TLS).
     * @param callingNode the configuration of the calling DICOM node.
     * @param calledNode  the configuration of the called DICOM node.
     * @param progress    the progress handler for the operation.
     * @param outputDir   the directory to store the retrieved files.
     * @param keys        the matching and return keys. Keys without values are treated as return keys.
     * @return a {@link Status} instance containing the DICOM response, status, error message, and progress.
     */
    public static Status process(
            Args args,
            Node callingNode,
            Node calledNode,
            ImageProgress progress,
            File outputDir,
            ImageParam... keys) {
        return process(args, callingNode, calledNode, progress, outputDir, (URL) null, keys);
    }

    /**
     * Performs a DICOM C-GET operation with advanced options and a specific SOP class URL.
     *
     * @param args        optional advanced parameters (proxy, authentication, connection, and TLS).
     * @param callingNode the configuration of the calling DICOM node.
     * @param calledNode  the configuration of the called DICOM node.
     * @param progress    the progress handler for the operation.
     * @param outputDir   the directory to store the retrieved files.
     * @param sopClassURL the URL to a properties file defining supported SOP classes.
     * @param keys        the matching and return keys. Keys without values are treated as return keys.
     * @return a {@link Status} instance containing the DICOM response, status, error message, and progress.
     */
    public static Status process(
            Args args,
            Node callingNode,
            Node calledNode,
            ImageProgress progress,
            File outputDir,
            URL sopClassURL,
            ImageParam... keys) {
        return process(args, callingNode, calledNode, progress, outputDir, sopClassURL, List.of(), keys);
    }

    /**
     * Retrieves instances with separate transfer syntax offers for known storage classes. Other configured classes fill
     * the remaining presentation contexts in file order.
     *
     * @param args         optional association settings
     * @param callingNode  local DICOM node
     * @param calledNode   remote archive
     * @param progress     optional progress listener
     * @param outputDir    directory receiving retrieved instances
     * @param sopClassURL  optional storage configuration, or null for the bundled offer
     * @param sopClassUIDs known storage SOP class UIDs, or null when unknown
     * @param keys         matching and return keys
     * @return retrieval status and progress
     * @throws IllegalArgumentException if either node or the output directory is missing
     */
    public static Status process(
            Args args,
            Node callingNode,
            Node calledNode,
            ImageProgress progress,
            File outputDir,
            URL sopClassURL,
            Collection<String> sopClassUIDs,
            ImageParam... keys) {
        if (callingNode == null || calledNode == null || outputDir == null) {
            throw new IllegalArgumentException("callingNode, calledNode or outputDir cannot be null!");
        }
        GetSCU getSCU = null;
        Args options = args == null ? new Args() : args;

        try {
            getSCU = new GetSCU(progress);
            Connection remote = getSCU.getRemoteConnection();
            Connection conn = getSCU.getConnection();
            options.configureConnect(getSCU.getAAssociateRQ(), remote, calledNode);
            options.configureBind(getSCU.getApplicationEntity(), conn, callingNode);
            Centre service = new Centre(getSCU.getDevice());

            // configure
            options.configure(conn);
            options.configureTLS(conn, remote);

            getSCU.setPriority(options.getPriority());

            getSCU.setStorageDirectory(outputDir);

            getSCU.setInformationModel(
                    getInformationModel(options),
                    options.getTsuidOrder(),
                    options.getQueryOptions().contains(QueryOption.RELATIONAL));

            for (var offer : storageContexts(sopClassURL, sopClassUIDs)) {
                getSCU.addOfferedStorageSOPClass(offer.getAbstractSyntax(), offer.getTransferSyntaxes());
            }

            Status dcmState = getSCU.getState();
            for (ImageParam p : keys) {
                String[] values = p.getValues();
                getSCU.addKey(p.getTag(), values);
                if (values != null && values.length > 0) {
                    dcmState.addDicomMatchingKeys(p);
                }
            }

            service.start(true);
            try {
                long t1 = System.currentTimeMillis();
                getSCU.open();
                long t2 = System.currentTimeMillis();
                getSCU.retrieve();
                Builder.forceGettingAttributes(dcmState, getSCU);
                long t3 = System.currentTimeMillis();
                String timeMsg = MessageFormat.format(
                        "DICOM C-GET connected in {2}ms from {0} to {1}. Get files in {3}ms.",
                        getSCU.getAAssociateRQ().getCallingAET(),
                        getSCU.getAAssociateRQ().getCalledAET(),
                        t2 - t1,
                        t3 - t2);
                dcmState = Status.buildMessage(dcmState, timeMsg, null);
                dcmState.addProcessTime(t1, t2, t3);
                dcmState.setBytesSize(getSCU.getTotalSize());
                return dcmState;
            } catch (Exception e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                Logger.error(false, "Image", "getscu", e);
                Builder.forceGettingAttributes(getSCU.getState(), getSCU);
                return Status.buildMessage(getSCU.getState(), null, e);
            } finally {
                IoKit.close(getSCU);
                service.stop();
            }
        } catch (Exception e) {
            Logger.error(false, "Image", "getscu", e);
            return Status.buildMessage(
                    new Status(Status.UnableToProcess,
                            "DICOM Get failed" + Symbol.COLON + Symbol.SPACE + e.getMessage(), null),
                    null,
                    e);
        }
    }

    /**
     * Allocates one context per syntax for known storage classes, then fills unused slots with other configured
     * classes. Each round offers one more context per class so early classes cannot exhaust the association.
     *
     * @param url   optional custom properties file
     * @param known known storage class UIDs, optionally empty
     * @return storage presentation contexts with odd identifiers following the retrieval model
     * @throws IOException if the configured storage list cannot be opened
     */
    static List<PresentationContext> storageContexts(URL url, Collection<String> known) throws IOException {
        Map<String, List<String[]>> preferred = new LinkedHashMap<>();
        if (known != null) {
            for (String value : known) {
                if (value != null && !value.isBlank()) {
                    String uid = UID.toUID(value.trim());
                    preferred.computeIfAbsent(uid, CGet::preferredSyntaxes);
                }
            }
        }
        List<PresentationContext> result = new ArrayList<>();
        allocateContexts(preferred, result);
        if (result.size() < MAX_STORAGE_CONTEXTS) {
            Map<String, List<String[]>> fallback = new LinkedHashMap<>();
            try (var stream = url == null ? CGet.class.getResourceAsStream("sop-classes-tcs.properties")
                    : url.openStream()) {
                if (stream == null) {
                    throw new IOException("Missing storage presentation context configuration");
                }
                new Properties() {

                    /**
                     * Serialization identifier for the ordered configuration reader.
                     */
                    @java.io.Serial
                    private static final long serialVersionUID = 1L;

                    /**
                     * Records entries in source order while retaining Java property escape and continuation handling.
                     *
                     * @param key   storage class UID or Bus keyword
                     * @param value semicolon-separated contexts with comma-separated alternatives
                     * @return previous value for the same property
                     */
                    @Override
                    public synchronized Object put(Object key, Object value) {
                        try {
                            String uid = UID.toUID(key.toString().trim());
                            List<String[]> groups = new ArrayList<>();
                            for (String group : value.toString().split(";")) {
                                if (!group.isBlank()) {
                                    String[] syntaxes = UID.toUIDs(group.trim());
                                    if (syntaxes.length > 0) {
                                        groups.add(syntaxes);
                                    }
                                }
                            }
                            if (!preferred.containsKey(uid)) {
                                fallback.put(uid, groups);
                            }
                        } catch (IllegalArgumentException | IndexOutOfBoundsException invalid) {
                            Logger.warn(false, "Image", "Invalid storage presentation context for {}", key);
                        }
                        return super.put(key, value);
                    }

                }.load(stream);
            }
            allocateContexts(fallback, result);
        }
        return result;
    }

    /**
     * Orders the transfer syntaxes for a known class, prioritizing native samples for still images and video bitstreams
     * for the three video storage classes.
     *
     * @param uid numeric storage SOP class UID
     * @return ordered syntax groups, one per presentation context
     */
    private static List<String[]> preferredSyntaxes(String uid) {
        List<String[]> groups = new ArrayList<>();
        boolean video = UID.VideoEndoscopicImageStorage.uid.equals(uid)
                || UID.VideoMicroscopicImageStorage.uid.equals(uid)
                || UID.VideoPhotographicImageStorage.uid.equals(uid);
        if (video) {
            VIDEO_SYNTAXES.forEach(ts -> groups.add(new String[] { ts.uid }));
            groups.add(new String[] { UID.JPEGBaseline8Bit.uid });
        }
        groups.add(new String[] { UID.ExplicitVRLittleEndian.uid });
        groups.add(new String[] { UID.ImplicitVRLittleEndian.uid });
        if (!video) {
            IMAGE_SYNTAXES.forEach(ts -> groups.add(new String[] { ts.uid }));
            VIDEO_SYNTAXES.forEach(ts -> groups.add(new String[] { ts.uid }));
        }
        return groups;
    }

    /**
     * Appends storage contexts in rounds, reserving identifier one for the retrieval information model.
     *
     * @param groups ordered transfer syntax groups keyed by storage class UID
     * @param result contexts already reserved for higher-priority classes
     */
    private static void allocateContexts(Map<String, List<String[]>> groups, List<PresentationContext> result) {
        int depth = groups.values().stream().mapToInt(List::size).max().orElse(0);
        for (int index = 0; index < depth; index++) {
            for (var entry : groups.entrySet()) {
                if (result.size() == MAX_STORAGE_CONTEXTS) {
                    return;
                }
                if (index < entry.getValue().size()) {
                    result.add(
                            new PresentationContext(3 + 2 * result.size(), entry.getKey(),
                                    entry.getValue().get(index)));
                }
            }
        }
    }

    /**
     * Retrieves the information model from the given options.
     *
     * @param options the command-line arguments or options.
     * @return the {@link GetSCU.InformationModel}, defaulting to {@code StudyRoot}.
     */
    private static GetSCU.InformationModel getInformationModel(Args options) {
        Object model = options.getInformationModel();
        if (model instanceof GetSCU.InformationModel) {
            return (GetSCU.InformationModel) model;
        }
        return GetSCU.InformationModel.StudyRoot;
    }

}

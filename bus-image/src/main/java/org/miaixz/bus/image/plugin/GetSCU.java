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
import java.security.GeneralSecurityException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.InternalException;
import org.miaixz.bus.image.*;
import org.miaixz.bus.image.galaxy.CancelListener;
import org.miaixz.bus.image.galaxy.ImageProgress;
import org.miaixz.bus.image.galaxy.data.Attributes;
import org.miaixz.bus.image.galaxy.data.ElementDictionary;
import org.miaixz.bus.image.galaxy.data.VR;
import org.miaixz.bus.image.galaxy.io.ImageInputStream;
import org.miaixz.bus.image.galaxy.io.ImageOutputStream;
import org.miaixz.bus.image.metric.Association;
import org.miaixz.bus.image.metric.Connection;
import org.miaixz.bus.image.metric.DimseRSPHandler;
import org.miaixz.bus.image.metric.net.ApplicationEntity;
import org.miaixz.bus.image.metric.net.PDVInputStream;
import org.miaixz.bus.image.metric.pdu.AAssociateRQ;
import org.miaixz.bus.image.metric.pdu.ExtendedNegotiation;
import org.miaixz.bus.image.metric.pdu.PresentationContext;
import org.miaixz.bus.image.metric.pdu.RoleSelection;
import org.miaixz.bus.image.metric.service.BasicCStoreSCP;
import org.miaixz.bus.image.metric.service.ImageServiceException;
import org.miaixz.bus.image.metric.service.ImageServiceRegistry;
import org.miaixz.bus.logger.Logger;

/**
 * The {@code GetSCU} class implements a Service Class User (SCU) for the DICOM C-GET service. It handles the
 * negotiation and retrieval of DICOM objects from a Service Class Provider (SCP). The retrieved objects are stored
 * locally.
 *
 * @author Kimi Liu
 */
public class GetSCU implements AutoCloseable {

    /**
     * Default filter for attributes to be read from an input file.
     */
    private static final int[] DEF_IN_FILTER = { Tag.SOPInstanceUID, Tag.StudyInstanceUID, Tag.SeriesInstanceUID };

    /**
     * Temporary directory name for storing files during transfer.
     */
    private static final String TMP_DIR = "tmp";

    /**
     * The DICOM device associated with this SCU.
     */
    private final Device device = new Device("getscu");

    /**
     * The Application Entity used by this SCU.
     */
    private final ApplicationEntity ae;

    /**
     * The local network connection configuration.
     */
    private final Connection conn = new Connection();

    /**
     * The remote network connection configuration.
     */
    private final Connection remote = new Connection();

    /**
     * The A-ASSOCIATE-RQ message to be sent.
     */
    private final AAssociateRQ rq = new AAssociateRQ();

    /**
     * The query keys (matching attributes) for the C-GET request.
     */
    private final Attributes keys = new Attributes();

    /**
     * The overall status of the C-GET operation.
     */
    private final Status state;

    /**
     * Ensures that only one C-CANCEL request is sent.
     */
    private final AtomicBoolean cancelSent = new AtomicBoolean();

    /**
     * The cancel listener registered with the progress object.
     */
    private final CancelListener cancelListener = this::handleCancel;

    /**
     * The C-STORE SCP implementation to handle incoming storage requests.
     */
    private final BasicCStoreSCP storageSCP = new BasicCStoreSCP(Symbol.STAR) {

        /**
         * Stores one received DICOM instance.
         *
         * @param as   the association
         * @param pc   the presentation context
         * @param rq   the request command
         * @param data the data set
         * @param rsp  the response attributes
         * @throws IOException if an I/O error occurs
         */
        @Override
        protected void store(Association as, PresentationContext pc, Attributes rq, PDVInputStream data, Attributes rsp)
                throws IOException {
            if (storageDir == null) {
                return;
            }

            String iuid = rq.getString(Tag.AffectedSOPInstanceUID);
            String cuid = rq.getString(Tag.AffectedSOPClassUID);
            String tsuid = pc.getTransferSyntax();
            File file = new File(storageDir, TMP_DIR + File.separator + iuid);
            try {
                storeTo(as, as.createFileMetaInformation(iuid, cuid, tsuid), data, file);
                totalSize += file.length();
                File rename = new File(storageDir, iuid);
                renameTo(as, file, rename);
                ImageProgress p = state.getProgress();
                if (p != null) {
                    p.setProcessedFile(rename);
                }
            } catch (Exception e) {
                throw new ImageServiceException(Status.ProcessingFailure, e);
            }
            updateProgress(as, null);
        }

    };

    /**
     * The priority of the C-GET request.
     */
    private int priority;

    /**
     * The information model to be used for the query.
     */
    private InformationModel model;

    /**
     * The directory to store the retrieved DICOM files.
     */
    private File storageDir;

    /**
     * A filter for attributes to be included from an input file.
     */
    private int[] inFilter = DEF_IN_FILTER;

    /**
     * The active DICOM association.
     */
    private Association as;

    /**
     * The number of milliseconds after which to cancel the request.
     */
    private int cancelAfter;

    /**
     * The handler for DIMSE responses.
     */
    private DimseRSPHandler rspHandler;

    /**
     * The total size in bytes of all retrieved files.
     */
    private long totalSize = 0;

    /**
     * Constructs a new {@code GetSCU} instance with no progress handler.
     */
    public GetSCU() {
        this(null);
    }

    /**
     * Constructs a new {@code GetSCU} instance with the specified progress handler.
     *
     * @param progress The progress handler to be notified of status changes.
     */
    public GetSCU(ImageProgress progress) {
        ae = new ApplicationEntity("GETSCU");
        device.addConnection(conn);
        device.addApplicationEntity(ae);
        ae.addConnection(conn);
        device.setDimseRQHandler(createServiceRegistry());
        state = new Status(progress);
    }

    /**
     * Closes the DICOM association.
     *
     * @throws IOException          if an I/O error occurs.
     * @throws InterruptedException if the operation is interrupted.
     */
    @Override
    public void close() throws IOException, InterruptedException {
        ImageProgress progress = state.getProgress();
        if (progress != null) {
            progress.removeCancelListener(cancelListener);
        }
        if (as != null && as.isReadyForDataTransfer()) {
            as.waitForOutstandingRSP();
            as.release();
        }
    }

    /**
     * Aborts the active C-GET association immediately.
     */
    public void abortRetrieve() {
        if (as != null && as.isReadyForDataTransfer()) {
            Logger.info(false, "Image", "Aborting the C-GET association of {}", rq.getCalledAET());
            as.abort();
        }
    }

    /**
     * Adds a key-value pair to the query attributes.
     *
     * @param tag The attribute tag.
     * @param ss  The string values for the attribute.
     */
    public void addKey(int tag, String... ss) {
        VR vr = ElementDictionary.vrOf(tag, keys.getPrivateCreator(tag));
        keys.setString(tag, vr, ss);
    }

    /**
     * Adds the Query/Retrieve Level key to the query attributes.
     *
     * @param s The level string (e.g., "STUDY", "SERIES").
     */
    public void addLevel(String s) {
        keys.setString(Tag.QueryRetrieveLevel, VR.CS, s);
    }

    /**
     * Offers a storage SOP class for C-STORE sub-operations while a presentation context identifier is available.
     *
     * @param cuid   The SOP Class UID.
     * @param tsuids The transfer syntax UIDs to offer for this SOP class.
     */
    public void addOfferedStorageSOPClass(String cuid, String... tsuids) {
        if (rq.getNumberOfPresentationContexts() >= CGet.MAX_PRESENTATION_CONTEXTS) {
            Logger.warn(false, "Image", "No presentation context left for storage class {}", cuid);
            return;
        }
        if (!rq.containsPresentationContextFor(cuid)) {
            rq.addRoleSelection(new RoleSelection(cuid, false, true));
        }
        rq.addPresentationContext(new PresentationContext(2 * rq.getNumberOfPresentationContexts() + 1, cuid, tsuids));
    }

    /**
     * Sends a C-CANCEL request for the current C-GET operation.
     */
    public void cancelRetrieve() {
        if (rspHandler == null || as == null || !as.isReadyForDataTransfer()) {
            return;
        }
        if (cancelSent.compareAndSet(false, true)) {
            try {
                rspHandler.cancel(as);
            } catch (IOException e) {
                Logger.error(false, "Image", "Cancel C-GET", e);
            }
        }
    }

    /**
     * Gets the A-ASSOCIATE-RQ message.
     *
     * @return The A-ASSOCIATE-RQ.
     */
    public AAssociateRQ getAAssociateRQ() {
        return rq;
    }

    /**
     * Gets the Application Entity of this SCU.
     *
     * @return The Application Entity.
     */
    public ApplicationEntity getApplicationEntity() {
        return ae;
    }

    /**
     * Gets the current DICOM association.
     *
     * @return The association, or {@code null} if not connected.
     */
    public Association getAssociation() {
        return as;
    }

    /**
     * Gets the local connection configuration.
     *
     * @return The connection.
     */
    public Connection getConnection() {
        return conn;
    }

    /**
     * Gets the device associated with this SCU.
     *
     * @return The device.
     */
    public Device getDevice() {
        return device;
    }

    /**
     * Gets the query key attributes.
     *
     * @return The query keys.
     */
    public Attributes getKeys() {
        return keys;
    }

    /**
     * Gets the remote connection configuration.
     *
     * @return The remote connection.
     */
    public Connection getRemoteConnection() {
        return remote;
    }

    /**
     * Gets the current status of the C-GET operation.
     *
     * @return The status.
     */
    public Status getState() {
        return state;
    }

    /**
     * Gets the total size in bytes of all files retrieved so far.
     *
     * @return The total size.
     */
    public long getTotalSize() {
        return totalSize;
    }

    /**
     * Establishes a DICOM association with the remote AE.
     *
     * @throws IOException              if an I/O error occurs.
     * @throws InterruptedException     if the connection is interrupted.
     * @throws InternalException        if a configuration error occurs.
     * @throws GeneralSecurityException if a security error occurs.
     */
    public void open() throws IOException, InterruptedException, InternalException, GeneralSecurityException {
        as = ae.connect(conn, remote, rq);
    }

    /**
     * Performs a C-GET retrieve operation using query keys from a file.
     *
     * @param f The file containing the query keys.
     * @throws IOException          if an I/O error occurs.
     * @throws InterruptedException if the operation is interrupted.
     */
    public void retrieve(File f) throws IOException, InterruptedException {
        Attributes attrs = new Attributes();
        try (ImageInputStream dis = new ImageInputStream(f)) {
            attrs.addSelected(dis.readDataset(), inFilter);
        }
        attrs.addAll(keys);
        retrieve(attrs);
    }

    /**
     * Performs a C-GET retrieve operation using the currently configured keys.
     *
     * @throws IOException          if an I/O error occurs.
     * @throws InterruptedException if the operation is interrupted.
     */
    public void retrieve() throws IOException, InterruptedException {
        retrieve(keys);
    }

    /**
     * Performs a C-GET retrieve operation with a custom response handler.
     *
     * @param rspHandler The custom response handler.
     * @throws IOException          if an I/O error occurs.
     * @throws InterruptedException if the operation is interrupted.
     */
    public void retrieve(DimseRSPHandler rspHandler) throws IOException, InterruptedException {
        retrieve(keys, rspHandler);
    }

    /**
     * Sets a timeout in milliseconds after which the C-GET request will be cancelled.
     *
     * @param cancelAfter The timeout in milliseconds.
     */
    public void setCancelAfter(int cancelAfter) {
        this.cancelAfter = cancelAfter;
    }

    /**
     * Sets the information model for the C-GET operation.
     *
     * @param model      The information model to use.
     * @param tss        An array of transfer syntax UIDs to propose.
     * @param relational A flag indicating if relational queries are requested.
     */
    public void setInformationModel(InformationModel model, String[] tss, boolean relational) {
        this.model = model;
        rq.addPresentationContext(new PresentationContext(1, model.cuid, tss));
        if (relational) {
            rq.addExtendedNegotiation(new ExtendedNegotiation(model.cuid, new byte[] { 1 }));
        }
        if (model.level != null) {
            addLevel(model.level);
        }
    }

    /**
     * Sets a filter for attributes to be read from an input file.
     *
     * @param inFilter An array of attribute tags to include.
     */
    public void setInputFilter(int[] inFilter) {
        this.inFilter = inFilter;
    }

    /**
     * Sets the priority for the C-GET operation.
     *
     * @param priority The priority value (0=Medium, 1=High, 2=Low).
     */
    public void setPriority(int priority) {
        this.priority = priority;
    }

    /**
     * Sets the directory where retrieved DICOM files will be stored.
     *
     * @param storageDir The storage directory.
     */
    public void setStorageDirectory(File storageDir) {
        if (storageDir != null) {
            if (storageDir.mkdirs()) {
                Logger.info(true, "Image", "M-WRITE {}", storageDir);
            }
        }
        this.storageDir = storageDir;
    }

    /**
     * Stops the SCU by closing the association and shutting down the device's executors.
     */
    public void stop() {
        try {
            close();
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
        }
        Builder.shutdown((ExecutorService) device.getExecutor());
        Builder.shutdown(device.getScheduledExecutor());
    }

    /**
     * Stores the incoming DICOM data to a file.
     *
     * @param as   The association.
     * @param fmi  The File Meta Information.
     * @param data The input stream containing the DICOM data.
     * @param file The file to store the data in.
     * @throws IOException if an I/O error occurs.
     */
    public static void storeTo(Association as, Attributes fmi, PDVInputStream data, File file) throws IOException {
        Logger.debug(true, "Image", "{}: M-WRITE {}", as, file);
        file.getParentFile().mkdirs();
        try (ImageOutputStream out = new ImageOutputStream(file)) {
            out.writeFileMetaInformation(fmi);
            data.copyTo(out);
        }
    }

    /**
     * Creates the default DIMSE response handler.
     *
     * @return the DIMSE response handler.
     */
    private DimseRSPHandler createResponseHandler() {
        return new DimseRSPHandler(as.nextMessageID()) {

            /**
             * Handles a DIMSE response received from the peer.
             *
             * @param as   the association
             * @param cmd  the attributes
             * @param data the data set
             */
            @Override
            public void onDimseRSP(Association as, Attributes cmd, Attributes data) {
                super.onDimseRSP(as, cmd, data);
                updateProgress(as, cmd);
            }

        };
    }

    /**
     * Creates the DICOM service registry and adds the C-STORE SCP service.
     *
     * @return The configured service registry.
     */
    private ImageServiceRegistry createServiceRegistry() {
        ImageServiceRegistry serviceRegistry = new ImageServiceRegistry();
        serviceRegistry.addDicomService(storageSCP);
        return serviceRegistry;
    }

    /**
     * Cancels or aborts the retrieve operation according to the progress state.
     */
    private void handleCancel() {
        ImageProgress progress = state.getProgress();
        if (progress != null && progress.isAborted()) {
            abortRetrieve();
        } else {
            cancelRetrieve();
        }
    }

    /**
     * Renames a file.
     *
     * @param as   The association, used for logging.
     * @param from The source file.
     * @param dest The destination file.
     * @throws IOException if the rename operation fails.
     */
    private static void renameTo(Association as, File from, File dest) throws IOException {
        Logger.info(false, "Image", "{}: M-RENAME {} to {}", as, from, dest);
        Builder.prepareToWriteFile(dest);
        if (!from.renameTo(dest))
            throw new IOException("Failed to rename " + from + " to " + dest);
    }

    /**
     * Performs the C-GET retrieve operation with the given keys.
     *
     * @param keys The query keys.
     * @throws IOException          if an I/O error occurs.
     * @throws InterruptedException if the operation is interrupted.
     */
    private void retrieve(Attributes keys) throws IOException, InterruptedException {
        retrieve(keys, createResponseHandler());
        scheduleCancellationIfNeeded();
    }

    /**
     * Performs the C-GET operation.
     *
     * @param keys       The query keys.
     * @param rspHandler The response handler.
     * @throws IOException          if an I/O error occurs.
     * @throws InterruptedException if the operation is interrupted.
     */
    private void retrieve(Attributes keys, DimseRSPHandler rspHandler) throws IOException, InterruptedException {
        this.rspHandler = rspHandler;
        cancelSent.set(false);
        ImageProgress progress = state.getProgress();
        if (progress != null) {
            progress.addCancelListener(cancelListener);
            if (progress.isCancelled()) {
                return;
            }
        }
        as.cget(model.getCuid(), priority, keys, null, rspHandler);
    }

    /**
     * Schedules a timeout cancellation when configured.
     */
    private void scheduleCancellationIfNeeded() {
        if (cancelAfter > 0) {
            device.schedule(this::cancelRetrieve, cancelAfter, TimeUnit.MILLISECONDS);
        }
    }

    /**
     * Updates the progress handler with the latest command attributes and checks for cancellation.
     *
     * @param as  The association.
     * @param cmd The DIMSE command attributes.
     */
    private void updateProgress(Association as, Attributes cmd) {
        ImageProgress p = state.getProgress();
        if (p != null) {
            p.setAttributes(cmd);
            if (p.isCancel()) {
                handleCancel();
            }
        }
    }

    /**
     * Enumeration of the supported DICOM Information Models for C-GET.
     */
    public enum InformationModel {

        /**
         * Patient Root Query/Retrieve Information Model - GET.
         */
        PatientRoot(UID.PatientRootQueryRetrieveInformationModelGet.uid, "STUDY"),
        /**
         * Study Root Query/Retrieve Information Model - GET.
         */
        StudyRoot(UID.StudyRootQueryRetrieveInformationModelGet.uid, "STUDY"),
        /**
         * Patient/Study Only Query/Retrieve Information Model - GET.
         */
        PatientStudyOnly(UID.PatientStudyOnlyQueryRetrieveInformationModelGet.uid, "STUDY"),
        /**
         * Composite Instance Root Retrieve - GET.
         */
        CompositeInstanceRoot(UID.CompositeInstanceRootRetrieveGet.uid, "IMAGE"),
        /**
         * Composite Instance Retrieve Without Bulk Data - GET.
         */
        WithoutBulkData(UID.CompositeInstanceRetrieveWithoutBulkDataGet.uid, null),
        /**
         * Hanging Protocol Information Model - GET.
         */
        HangingProtocol(UID.HangingProtocolInformationModelGet.uid, null),
        /**
         * Color Palette Query/Retrieve Information Model - GET.
         */
        ColorPalette(UID.ColorPaletteQueryRetrieveInformationModelGet.uid, null);

        /**
         * The default query/retrieve level for the model.
         */
        final String level;

        /**
         * The SOP Class UID for the information model.
         */
        private final String cuid;

        /**
         * Constructs a new InformationModel.
         *
         * @param cuid  The SOP Class UID.
         * @param level The default query/retrieve level.
         */
        InformationModel(String cuid, String level) {
            this.cuid = cuid;
            this.level = level;
        }

        /**
         * Gets the SOP Class UID of the information model.
         *
         * @return The SOP Class UID.
         */
        public String getCuid() {
            return cuid;
        }

    }

}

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

import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

import org.miaixz.bus.core.lang.Normal;
import org.miaixz.bus.image.*;
import org.miaixz.bus.image.galaxy.ImageProgress;
import org.miaixz.bus.image.galaxy.ProgressStatus;
import org.miaixz.bus.image.galaxy.RelatedSOPClasses;
import org.miaixz.bus.image.galaxy.data.Attributes;
import org.miaixz.bus.image.metric.Association;
import org.miaixz.bus.image.metric.Connection;
import org.miaixz.bus.image.metric.DataWriter;
import org.miaixz.bus.image.metric.DimseRSPHandler;
import org.miaixz.bus.image.metric.net.ApplicationEntity;
import org.miaixz.bus.image.metric.pdu.AAssociateRQ;
import org.miaixz.bus.image.metric.pdu.PresentationContext;
import org.miaixz.bus.image.nimble.ImageOutputData;
import org.miaixz.bus.logger.Logger;

/**
 * The {@code StreamSCU} class provides a flexible Service Class User (SCU) for DICOM C-STORE operations, designed for
 * scenarios where multiple images are streamed over a persistent association. It manages the DICOM association
 * lifecycle, including dynamic negotiation of presentation contexts and automatic closure of idle connections.
 *
 * @author Kimi Liu
 */
public class StreamSCU {

    /**
     * The maximum number of wait loops.
     */
    private static final int MAX_WAIT_LOOPS = 3000;

    /**
     * The outstanding response timeout in milliseconds.
     */
    private static final long OUTSTANDING_RSP_TIMEOUT_MS = 10_000;

    /**
     * Manages SOP Class Relationship extended negotiation.
     */
    public final RelatedSOPClasses relSOPClasses = new RelatedSOPClasses();

    /**
     * A map to track the SOP Instance UIDs of objects currently being processed.
     */
    private final Map<String, Integer> instanceUidsCurrentlyProcessed = new ConcurrentHashMap<>();

    /**
     * The Application Entity for this SCU.
     */
    private final ApplicationEntity ae;

    /**
     * The remote connection configuration.
     */
    private final Connection remote;

    /**
     * The A-ASSOCIATE-RQ message.
     */
    private final AAssociateRQ rq = new AAssociateRQ();

    /**
     * The DICOM device for this SCU.
     */
    private final Device device;

    /**
     * The local network connection configuration.
     */
    private final Connection conn;

    /**
     * The overall status and progress of the C-STORE operation.
     */
    private final Status state;

    /**
     * Advanced configuration options.
     */
    private final Args options;

    /**
     * An atomic flag to control the association closure countdown.
     */
    private final AtomicBoolean countdown = new AtomicBoolean(false);

    /**
     * A scheduled executor for closing idle associations.
     */
    private final ScheduledThreadPoolExecutor closeAssociationExecutor = createCloseAssociationExecutor();

    /**
     * Creates an idle-close scheduler whose worker exits when no delayed close remains.
     *
     * @return the configured scheduler
     */
    private static ScheduledThreadPoolExecutor createCloseAssociationExecutor() {
        ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1,
                Builder.getThreadFactory("storescu-close"));
        executor.setRemoveOnCancelPolicy(true);
        executor.setKeepAliveTime(20, TimeUnit.SECONDS);
        executor.allowCoreThreadTimeOut(true);
        return executor;
    }

    /**
     * The task to be executed for closing an idle association.
     */
    private final TimerTask closeAssociationTask = new TimerTask() {

        /**
         * Runs this streaming service until the association is closed.
         */
        @Override
        public void run() {
            close(false);
        }

    };

    /**
     * A factory for creating DIMSE response handlers.
     */
    private final RSPHandlerFactory rspHandlerFactory = () -> new DimseRSPHandler(this.as.nextMessageID()) {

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
            onCStoreRSP(cmd);

            ImageProgress progress = state.getProgress();
            if (progress != null) {
                progress.setAttributes(cmd);
            }
        }

        /**
         * Records the C-STORE response status and updates transfer progress.
         *
         * @param cmd C-STORE response command containing the DIMSE status
         */
        private void onCStoreRSP(Attributes cmd) {
            int status = cmd.getInt(Tag.Status, -1);
            state.setStatus(status);
            ProgressStatus ps;

            switch (status) {
                case Status.Success:
                    ps = ProgressStatus.COMPLETED;
                    break;

                case Status.CoercionOfDataElements:
                case Status.ElementsDiscarded:
                case Status.DataSetDoesNotMatchSOPClassWarning:
                    ps = ProgressStatus.WARNING;
                    if (lastStatusCode != status && nbStatusLog < Normal._3) {
                        nbStatusLog++;
                        lastStatusCode = status;
                        Logger.warn(
                                false,
                                "Image",
                                "Received C-STORE-RSP with Status {}H",
                                Tag.shortToHexString(status));
                    }
                    break;

                default:
                    ps = ProgressStatus.FAILED;
                    if (lastStatusCode != status && nbStatusLog < Normal._3) {
                        nbStatusLog++;
                        lastStatusCode = status;
                        Logger.error(
                                false,
                                "Image",
                                "Received C-STORE-RSP with Status {}H",
                                Tag.shortToHexString(status));
                    }
            }
            Builder.notifyProgession(state.getProgress(), cmd, ps, numberOfSuboperations);
        }

    };

    /**
     * Additional attributes to be merged.
     */
    private Attributes attrs;

    /**
     * A flag to enable SOP Class Relationship extended negotiation.
     */
    private boolean relExtNeg;

    /**
     * The active DICOM association.
     */
    private Association as;

    /**
     * The last recorded status code from a C-STORE response.
     */
    private int lastStatusCode = Integer.MIN_VALUE;

    /**
     * A counter for the number of status logs to prevent flooding.
     */
    private int nbStatusLog = 0;

    /**
     * The total number of sub-operations expected.
     */
    private int numberOfSuboperations = 0;

    /**
     * The future result of the scheduled close task.
     */
    private ScheduledFuture<?> scheduledFuture;

    /**
     * Constructs a new {@code StreamSCU} with basic node configurations.
     *
     * @param callingNode The configuration of the calling DICOM node.
     * @param calledNode  The configuration of the called DICOM node.
     * @throws IOException if an I/O error occurs.
     */
    public StreamSCU(Node callingNode, Node calledNode) throws IOException {
        this(null, callingNode, calledNode, null);
    }

    /**
     * Constructs a new {@code StreamSCU} with advanced parameters.
     *
     * @param params      Advanced configuration parameters.
     * @param callingNode The configuration of the calling DICOM node.
     * @param calledNode  The configuration of the called DICOM node.
     * @throws IOException if an I/O error occurs.
     */
    public StreamSCU(Args params, Node callingNode, Node calledNode) throws IOException {
        this(params, callingNode, calledNode, null);
    }

    /**
     * Constructs a new {@code StreamSCU} with advanced parameters and a progress handler.
     *
     * @param params      Advanced configuration parameters.
     * @param callingNode The configuration of the calling DICOM node.
     * @param calledNode  The configuration of the called DICOM node.
     * @param progress    A progress handler to monitor the operation.
     * @throws IOException if an I/O error occurs.
     */
    public StreamSCU(Args params, Node callingNode, Node calledNode, ImageProgress progress) throws IOException {
        Objects.requireNonNull(callingNode);
        Objects.requireNonNull(calledNode);
        this.options = params == null ? new Args() : params;
        this.state = new Status(progress);
        this.device = new Device("storescu");
        this.conn = new Connection();
        device.addConnection(conn);
        this.ae = new ApplicationEntity(callingNode.getAet());
        device.addApplicationEntity(ae);
        ae.addConnection(conn);

        this.remote = new Connection();

        rq.addPresentationContext(new PresentationContext(1, UID.Verification.uid, UID.ImplicitVRLittleEndian.uid));

        options.configureConnect(rq, remote, calledNode);
        options.configureBind(ae, conn, callingNode);

        options.configure(conn);
        options.configureTLS(conn, remote);

        setAttributes(new Attributes());
    }

    /**
     * Selects the most appropriate transfer syntax from the ones offered by the SCP.
     *
     * @param as     The active association.
     * @param cuid   The SOP Class UID.
     * @param filets The preferred transfer syntax of the file.
     * @return The selected transfer syntax UID.
     */
    public static String selectTransferSyntax(Association as, String cuid, String filets) {
        Set<String> tss = as.getTransferSyntaxesFor(cuid);
        if (tss.contains(filets)) {
            return filets;
        }

        if (tss.contains(UID.ExplicitVRLittleEndian.uid)) {
            return UID.ExplicitVRLittleEndian.uid;
        }

        return UID.ImplicitVRLittleEndian.uid;
    }

    /**
     * Sends a C-STORE request over the active association.
     *
     * @param cuid       The SOP Class UID of the object.
     * @param iuid       The SOP Instance UID of the object.
     * @param priority   The priority of the request.
     * @param dataWriter The data writer for the object's dataset.
     * @param tsuid      The Transfer Syntax UID for the transfer.
     * @throws IOException          if an I/O error occurs.
     * @throws InterruptedException if the operation is interrupted.
     */
    public void cstore(String cuid, String iuid, int priority, DataWriter dataWriter, String tsuid)
            throws IOException, InterruptedException {
        if (as == null) {
            throw new IllegalStateException("Association is null!");
        }
        as.cstore(cuid, iuid, priority, dataWriter, tsuid, rspHandlerFactory.createDimseRSPHandler());
    }

    /**
     * Sends an object and returns the response belonging to this request only.
     *
     * @param cuid       the SOP Class UID
     * @param iuid       the SOP Instance UID
     * @param priority   the DIMSE priority
     * @param dataWriter the dataset writer
     * @param tsuid      the transfer syntax UID
     * @return a future completed with the C-STORE response, or exceptionally on association closure
     * @throws IOException          if the request cannot be sent
     * @throws InterruptedException if the operation is interrupted
     */
    public CompletableFuture<Attributes> cstoreAsync(
            String cuid,
            String iuid,
            int priority,
            DataWriter dataWriter,
            String tsuid) throws IOException, InterruptedException {
        if (as == null) {
            throw new IllegalStateException("Association is null!");
        }
        CompletableFuture<Attributes> response = new CompletableFuture<>();
        DimseRSPHandler delegate = rspHandlerFactory.createDimseRSPHandler();
        as.cstore(cuid, iuid, priority, dataWriter, tsuid, new DimseRSPHandler(delegate.getMessageID()) {

            /**
             * Updates the existing response handler and completes this request future with the destination command.
             *
             * @param association the association carrying this storage request
             * @param command     the destination C-STORE response command
             * @param data        the current text fragment or DICOM response dataset
             */
            @Override
            public void onDimseRSP(Association association, Attributes command, Attributes data) {
                super.onDimseRSP(association, command, data);
                delegate.onDimseRSP(association, command, data);
                response.complete(command);
            }

            /**
             * Notifies the existing response handler and fails an unfinished request when its association closes.
             *
             * @param association the association carrying this storage request
             */
            @Override
            public void onClose(Association association) {
                super.onClose(association);
                delegate.onClose(association);
                response.completeExceptionally(new IOException("Association closed before receiving the C-STORE-RSP"));
            }

        });
        return response;
    }

    /**
     * Gets the configuration of the calling node.
     *
     * @return The calling node.
     */
    public Node getCallingNode() {
        return new Node(ae.getAETitle(), conn.getHostname(), conn.getPort());
    }

    /**
     * Gets the configuration of the called node.
     *
     * @return The called node.
     */
    public Node getCalledNode() {
        return new Node(rq.getCalledAET(), remote.getHostname(), remote.getPort());
    }

    /**
     * Gets the local node information from the active association.
     *
     * @return The local node, or {@code null} if not associated.
     */
    public Node getLocalDicomNode() {
        return as == null ? null : Node.buildLocalDicomNode(as);
    }

    /**
     * Gets the remote node information from the active association.
     *
     * @return The remote node, or {@code null} if not associated.
     */
    public Node getRemoteDicomNode() {
        return as == null ? null : Node.buildRemoteDicomNode(as);
    }

    /**
     * Selects an appropriate transfer syntax for a given SOP Class.
     *
     * @param cuid  The SOP Class UID.
     * @param tsuid The preferred transfer syntax.
     * @return The selected transfer syntax.
     */
    public String selectTransferSyntax(String cuid, String tsuid) {
        return selectTransferSyntax(as, cuid, tsuid);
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
     * Gets the A-ASSOCIATE-RQ message.
     *
     * @return The A-ASSOCIATE-RQ.
     */
    public AAssociateRQ getAAssociateRQ() {
        return rq;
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
     * Gets the attributes to be merged.
     *
     * @return The attributes.
     */
    public Attributes getAttributes() {
        return attrs;
    }

    /**
     * Sets the attributes to be merged.
     *
     * @param attrs The attributes.
     */
    public void setAttributes(Attributes attrs) {
        this.attrs = attrs;
    }

    /**
     * Enables or disables SOP Class Relationship extended negotiation.
     *
     * @param enable {@code true} to enable.
     */
    public void enableSOPClassRelationshipExtNeg(boolean enable) {
        relExtNeg = enable;
    }

    /**
     * Gets the advanced configuration options.
     *
     * @return The arguments.
     */
    public Args getOptions() {
        return options;
    }

    /**
     * Checks if an association is currently established.
     *
     * @return {@code true} if associated.
     */
    public boolean hasAssociation() {
        return as != null;
    }

    /**
     * Checks if the current association is ready for data transfer.
     *
     * @return {@code true} if ready.
     */
    public boolean isReadyForDataTransfer() {
        return as != null && as.isReadyForDataTransfer();
    }

    /**
     * Gets the negotiated transfer syntaxes for a given SOP Class.
     *
     * @param cuid The SOP Class UID.
     * @return A set of transfer syntax UIDs.
     */
    public Set<String> getTransferSyntaxesFor(String cuid) {
        return as == null ? Collections.emptySet() : as.getTransferSyntaxesFor(cuid);
    }

    /**
     * Gets the number of sub-operations.
     *
     * @return The number of sub-operations.
     */
    public int getNumberOfSuboperations() {
        return numberOfSuboperations;
    }

    /**
     * Sets the number of sub-operations.
     *
     * @param numberOfSuboperations The number of sub-operations.
     */
    public void setNumberOfSuboperations(int numberOfSuboperations) {
        this.numberOfSuboperations = numberOfSuboperations;
    }

    /**
     * Gets the current status of the operation.
     *
     * @return The status.
     */
    public Status getState() {
        return state;
    }

    /**
     * Gets the response handler factory.
     *
     * @return The factory.
     */
    public RSPHandlerFactory getRspHandlerFactory() {
        return rspHandlerFactory;
    }

    /**
     * Establishes a DICOM association with the remote AE.
     *
     * @throws IOException if the connection fails.
     */
    public synchronized void open() throws IOException {
        countdown.set(false);
        try {
            Logger.info(
                    true,
                    "Image",
                    "DICOM stream association open started: presentationContextCount={}",
                    rq.getNumberOfPresentationContexts());
            as = ae.connect(remote, rq);
            Logger.info(
                    false,
                    "Image",
                    "DICOM stream association opened: associationReady={}, presentationContextCount={}",
                    as.isReadyForDataTransfer(),
                    rq.getNumberOfPresentationContexts());
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            as = null;
            Logger.warn(
                    false,
                    "Image",
                    e,
                    "DICOM stream association open failed: exception={}",
                    e.getClass().getSimpleName());
        }
        if (as == null) {
            throw new IOException("Cannot connect to the remote destination");
        }
    }

    /**
     * Closes the DICOM association.
     *
     * @param force If {@code true}, closes immediately. If {@code false}, only closes if the countdown is active.
     */
    public synchronized void close(boolean force) {
        if (force) {
            closeAssociation(true);
            return;
        }
        if (!countdown.compareAndSet(true, false)) {
            return;
        }
        if (!instanceUidsCurrentlyProcessed.isEmpty()) {
            Logger.debug(
                    false,
                    "Image",
                    "DICOM stream association idle close deferred: activeTransferCount={}",
                    instanceUidsCurrentlyProcessed.size());
            countdown.set(true);
            scheduledFuture = closeAssociationExecutor.schedule(closeAssociationTask, Normal._15, TimeUnit.SECONDS);
            return;
        }
        closeAssociation(false);
    }

    /**
     * Closes the current association.
     *
     * @param force whether the close is forced.
     */
    private void closeAssociation(boolean force) {
        cancelScheduledClose();
        if (as != null) {
            try {
                Logger.debug(
                        true,
                        "Image",
                        "DICOM stream association close started: force={}, associationReady={}",
                        force,
                        as.isReadyForDataTransfer());
                if (as.isReadyForDataTransfer()) {
                    drainOutstandingResponses(as);
                    as.release();
                }
                as.waitForSocketClose();
                Logger.info(false, "Image", "DICOM stream association closed: force={}", force);
            } catch (Exception e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                Logger.warn(
                        false,
                        "Image",
                        e,
                        "DICOM stream association close failed: force={}, exception={}",
                        force,
                        e.getClass().getSimpleName());
            }
            as = null;
        }
    }

    /**
     * Waits for outstanding DIMSE responses before releasing the association.
     *
     * @param association the association.
     */
    private void drainOutstandingResponses(Association association) {
        Thread waiter = new Thread(() -> {
            try {
                association.waitForOutstandingRSP();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "streamscu-drain-rsp");
        waiter.setDaemon(true);
        waiter.start();
        try {
            waiter.join(OUTSTANDING_RSP_TIMEOUT_MS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (waiter.isAlive()) {
            Logger.warn(
                    false,
                    "Image",
                    "Timeout after {} ms waiting for outstanding C-STORE responses before closing association",
                    OUTSTANDING_RSP_TIMEOUT_MS);
        }
    }

    /**
     * Adds a presentation context for a given SOP Class and Transfer Syntax to the association request.
     *
     * @param cuid  The SOP Class UID.
     * @param tsuid The Transfer Syntax UID.
     * @return {@code true} if the presentation context was added or already existed.
     */
    public boolean addData(String cuid, String tsuid) {
        countdown.set(false);
        if (cuid == null || tsuid == null) {
            return false;
        }

        if (rq.containsPresentationContextFor(cuid, tsuid)) {
            return true;
        }

        if (!rq.containsPresentationContextFor(cuid)) {
            if (relExtNeg) {
                rq.addCommonExtendedNegotiation(relSOPClasses.getCommonExtended(cuid));
            }
            if (!tsuid.equals(UID.ExplicitVRLittleEndian.uid)) {
                rq.addPresentationContext(
                        new PresentationContext(rq.getNumberOfPresentationContexts() * 2 + 1, cuid,
                                UID.ExplicitVRLittleEndian.uid));
            }
            if (!tsuid.equals(UID.ImplicitVRLittleEndian.uid)) {
                rq.addPresentationContext(
                        new PresentationContext(rq.getNumberOfPresentationContexts() * 2 + 1, cuid,
                                UID.ImplicitVRLittleEndian.uid));
            }
        }
        rq.addPresentationContext(new PresentationContext(rq.getNumberOfPresentationContexts() * 2 + 1, cuid, tsuid));
        return true;
    }

    /**
     * Starts a countdown to close the association after a period of inactivity.
     */
    public synchronized void triggerCloseExecutor() {
        cancelScheduledClose();
        countdown.set(true);
        scheduledFuture = closeAssociationExecutor.schedule(closeAssociationTask, Normal._20, TimeUnit.SECONDS);
    }

    /**
     * Cancels the scheduled close task.
     */
    private void cancelScheduledClose() {
        if (scheduledFuture != null) {
            scheduledFuture.cancel(false);
            scheduledFuture = null;
        }
    }

    /**
     * Prepares for a transfer by ensuring the association is open and the necessary presentation contexts are
     * negotiated.
     *
     * @param service  The central service managing the SCU.
     * @param iuid     The SOP Instance UID of the object to be transferred.
     * @param cuid     The SOP Class UID of the object.
     * @param dstTsuid The destination transfer syntax.
     * @throws IOException if an I/O error occurs.
     */
    public void prepareTransfer(Centre service, String iuid, String cuid, String dstTsuid) throws IOException {
        synchronized (this) {
            cancelScheduledClose();
            countdown.set(false);
            Logger.debug(
                    true,
                    "Image",
                    "DICOM stream transfer preparation started: sopClassUid={}, transferSyntaxUid={}, hasAssociation={}",
                    cuid,
                    dstTsuid,
                    hasAssociation());
            if (hasAssociation()) {
                checkNewSopClassUID(cuid, dstTsuid);
                addData(cuid, dstTsuid);
                if (ImageOutputData.isAdaptableSyntax(dstTsuid)) {
                    addData(cuid, UID.JPEGLosslessSV1.uid);
                }

                if (!isReadyForDataTransfer()) {
                    open();
                }
            } else {
                service.start(true);
                addData(cuid, dstTsuid);
                if (!dstTsuid.equals(UID.ExplicitVRLittleEndian.uid)) {
                    addData(cuid, UID.ExplicitVRLittleEndian.uid);
                }
                if (ImageOutputData.isAdaptableSyntax(dstTsuid)) {
                    addData(cuid, UID.JPEGLosslessSV1.uid);
                }
                open();
            }
            addIUIDProcessed(iuid);
            Logger.debug(
                    false,
                    "Image",
                    "DICOM stream transfer preparation finished: sopClassUid={}, transferSyntaxUid={}, associationReady={}",
                    cuid,
                    dstTsuid,
                    isReadyForDataTransfer());
        }
    }

    /**
     * Handles the dynamic addition of a new transfer syntax by waiting for current transfers to complete and then
     * closing the association so it can be re-negotiated.
     *
     * @param cuid     The SOP Class UID.
     * @param dstTsuid The new destination transfer syntax.
     */
    private void checkNewSopClassUID(String cuid, String dstTsuid) {
        Set<String> tss = getTransferSyntaxesFor(cuid);
        if (!tss.contains(dstTsuid)) {
            countdown.set(false);
            waitForPendingTransfers();
            close(true);
        }
    }

    /**
     * Waits for pending transfers to finish.
     */
    private void waitForPendingTransfers() {
        int loop = 0;
        while (!instanceUidsCurrentlyProcessed.isEmpty() && loop < MAX_WAIT_LOOPS) {
            try {
                TimeUnit.MILLISECONDS.sleep(Normal._20);
                loop++;
            } catch (InterruptedException e) {
                Logger.error(false, "Image", "prepareTransfer: InterruptedException {}", e.getClass().getSimpleName());
                Thread.currentThread().interrupt();
                break;
            }
        }

        if (loop >= MAX_WAIT_LOOPS) {
            Logger.warn(false, "Image", "prepareTransfer: StreamSCU timeout reached");
            instanceUidsCurrentlyProcessed.clear();
        }
    }

    /**
     * Removes a SOP Instance UID from the map of currently processed instances.
     *
     * @param iuid The UID to remove.
     */
    public void removeIUIDProcessed(String iuid) {
        instanceUidsCurrentlyProcessed.computeIfPresent(iuid, (k, v) -> v > 1 ? v - 1 : null);
    }

    /**
     * Adds a SOP Instance UID to the map of currently processed instances.
     *
     * @param iuid The UID to add.
     */
    private void addIUIDProcessed(String iuid) {
        instanceUidsCurrentlyProcessed.merge(iuid, 1, Integer::sum);
    }

    /**
     * A factory for creating DIMSE response handlers.
     *
     * @author Kimi Liu
     */
    @FunctionalInterface
    public interface RSPHandlerFactory {

        /**
         * Creates a new DIMSE response handler.
         *
         * @return A new {@link DimseRSPHandler}.
         */
        DimseRSPHandler createDimseRSPHandler();

    }

}

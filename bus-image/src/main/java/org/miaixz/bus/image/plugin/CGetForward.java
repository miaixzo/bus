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
import java.io.Serial;
import java.net.URL;
import java.security.GeneralSecurityException;
import java.text.MessageFormat;
import java.util.Map.Entry;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.miaixz.bus.core.lang.Symbol;
import org.miaixz.bus.core.lang.exception.InternalException;
import org.miaixz.bus.core.xyz.IoKit;
import org.miaixz.bus.core.xyz.ResourceKit;
import org.miaixz.bus.core.xyz.StringKit;
import org.miaixz.bus.image.*;
import org.miaixz.bus.image.galaxy.EditorContext;
import org.miaixz.bus.image.galaxy.ImageProgress;
import org.miaixz.bus.image.galaxy.ProgressStatus;
import org.miaixz.bus.image.galaxy.data.Attributes;
import org.miaixz.bus.image.galaxy.data.ElementDictionary;
import org.miaixz.bus.image.galaxy.data.VR;
import org.miaixz.bus.image.galaxy.io.ImageInputStream;
import org.miaixz.bus.image.metric.*;
import org.miaixz.bus.image.metric.net.ApplicationEntity;
import org.miaixz.bus.image.metric.net.InputStreamDataWriter;
import org.miaixz.bus.image.metric.net.PDVInputStream;
import org.miaixz.bus.image.metric.pdu.AAssociateRQ;
import org.miaixz.bus.image.metric.pdu.ExtendedNegotiation;
import org.miaixz.bus.image.metric.pdu.PresentationContext;
import org.miaixz.bus.image.metric.pdu.RoleSelection;
import org.miaixz.bus.image.metric.service.BasicCStoreSCP;
import org.miaixz.bus.image.metric.service.ImageServiceException;
import org.miaixz.bus.image.metric.service.ImageServiceRegistry;
import org.miaixz.bus.image.nimble.stream.BytesWithImageDescriptor;
import org.miaixz.bus.image.nimble.stream.ImageAdapter;
import org.miaixz.bus.image.nimble.stream.ImageAdapter.AdaptTransferSyntax;
import org.miaixz.bus.logger.Logger;

/**
 * This class provides functionality to perform a DICOM C-GET operation and forward the retrieved instances to another
 * DICOM node using C-STORE.
 *
 * @author Kimi Liu
 */
public class CGetForward implements AutoCloseable {

    /**
     * The maximum wait for a final destination's C-STORE response, in milliseconds.
     */
    static final long DESTINATION_RSP_TIMEOUT_MS = 60_000;

    /**
     * Carries the final destination's refusal status back to the C-GET source.
     *
     * @author Kimi Liu
     */
    static final class DestinationRefusedException extends ImageServiceException {

        @Serial
        private static final long serialVersionUID = 4290567021474434745L;

        /**
         * Creates a destination refusal retaining the receiver status.
         *
         * @param status  the DIMSE or HTTP status code being evaluated
         * @param message the failure description
         */
        DestinationRefusedException(int status, String message) {
            super(status, message);
        }

    }

    /**
     * Waits for the final destination to confirm storage and preserves warning status codes.
     *
     * @param response  the response for one forwarded object
     * @param timeoutMs the maximum wait in milliseconds
     * @return success or the destination's warning status
     * @throws IOException          if storage is refused, the wait expires, or the association closes
     * @throws InterruptedException if interrupted while waiting
     */
    static int destinationStatus(CompletableFuture<Attributes> response, long timeoutMs)
            throws IOException, InterruptedException {
        Attributes command;
        try {
            command = response.get(timeoutMs, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new IOException("No C-STORE response from the final destination in " + timeoutMs + " ms", e);
        } catch (ExecutionException e) {
            throw e.getCause() instanceof IOException io ? io
                    : new IOException("C-STORE to the final destination failed", e.getCause());
        }
        int status = command.getInt(Tag.Status, -1);
        if (status == Status.Success || (status & 0xF000) == 0xB000) {
            return status;
        }
        throw new DestinationRefusedException(status,
                "Final destination refused the object with status " + Tag.shortToHexString(status) + "H");
    }

    /**
     * The DICOM device for the C-GET operation.
     */
    private final Device device = new Device("getscu");

    /**
     * The Application Entity for the C-GET operation.
     */
    private final ApplicationEntity ae;

    /**
     * The local connection settings.
     */
    private final Connection conn = new Connection();

    /**
     * The remote connection settings for the C-GET source.
     */
    private final Connection remote = new Connection();

    /**
     * The A-ASSOCIATE-RQ message for the C-GET operation.
     */
    private final AAssociateRQ rq = new AAssociateRQ();

    /**
     * The query keys for the C-GET operation.
     */
    private final Attributes keys = new Attributes();

    /**
     * The StreamSCU instance for forwarding the images.
     */
    private final StreamSCU streamSCU;

    /**
     * The arguments for the forwarding operation.
     */
    private final Args args;

    /**
     * The service for the StreamSCU.
     */
    private final Centre streamSCUService;

    /**
     * The C-STORE SCP to handle incoming images.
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

            ImageProgress p = streamSCU.getState().getProgress();
            if (p != null) {
                if (p.isCancel()) {
                    IoKit.close(CGetForward.this);
                    return;
                }
            }

            try {
                String cuid = rq.getString(Tag.AffectedSOPClassUID);
                String iuid = rq.getString(Tag.AffectedSOPInstanceUID);
                String tsuid = pc.getTransferSyntax();

                if (streamSCU.hasAssociation()) {
                    // Handle dynamically new SOPClassUID
                    Set<String> tss = streamSCU.getTransferSyntaxesFor(cuid);
                    if (!tss.contains(tsuid)) {
                        streamSCU.close(true);
                    }

                    // Add Presentation Context for the association
                    streamSCU.addData(cuid, tsuid);

                    if (!streamSCU.isReadyForDataTransfer()) {
                        // If connection has been closed just reopen
                        streamSCU.open();
                    }
                } else {
                    streamSCUService.start(true);
                    // Add Presentation Context for the association
                    streamSCU.addData(cuid, tsuid);
                    streamSCU.open();
                }

                ImageInputStream in = null;
                try {
                    if (!streamSCU.isReadyForDataTransfer()) {
                        throw new IllegalStateException("Association not ready for transfer.");
                    }
                    DataWriter dataWriter;
                    AdaptTransferSyntax syntax = new AdaptTransferSyntax(tsuid,
                            streamSCU.selectTransferSyntax(cuid, tsuid));
                    if ((args == null || !args.hasEditors()) && syntax.getRequested().equals(tsuid)) {
                        dataWriter = new InputStreamDataWriter(data);
                    } else {
                        EditorContext context = new EditorContext(syntax.getOriginal(), Node.buildRemoteDicomNode(as),
                                streamSCU.getRemoteDicomNode());
                        in = new ImageInputStream(data, tsuid);
                        in.setIncludeBulkData(ImageInputStream.IncludeBulkData.URI);
                        Attributes attributes = in.readDataset();
                        if (args != null && args.hasEditors()) {
                            args.getEditors().forEach(e -> e.apply(attributes, context));
                            iuid = attributes.getString(Tag.SOPInstanceUID);
                            cuid = attributes.getString(Tag.SOPClassUID);
                        }

                        if (context.getAbort() == EditorContext.Abort.FILE_EXCEPTION) {
                            data.skipAll();
                            throw new IllegalStateException(context.getAbortMessage());
                        } else if (context.getAbort() == EditorContext.Abort.CONNECTION_EXCEPTION) {
                            as.abort();
                            throw new AbortException("DICOM associtation abort. " + context.getAbortMessage());
                        }

                        BytesWithImageDescriptor desc = ImageAdapter.imageTranscode(attributes, syntax, context);
                        dataWriter = ImageAdapter.buildDataWriter(attributes, syntax, context.getEditable(), desc);
                    }

                    CompletableFuture<Attributes> response = streamSCU
                            .cstoreAsync(cuid, iuid, priority, dataWriter, syntax.getSuitable());
                    rsp.setInt(Tag.Status, VR.US, destinationStatus(response, DESTINATION_RSP_TIMEOUT_MS));
                } catch (DestinationRefusedException e) {
                    throw e;
                } catch (AbortException e) {
                    Builder.notifyProgession(
                            streamSCU.getState(),
                            rq.getString(Tag.AffectedSOPInstanceUID),
                            rq.getString(Tag.AffectedSOPClassUID),
                            Status.ProcessingFailure,
                            ProgressStatus.FAILED,
                            streamSCU.getNumberOfSuboperations());
                    throw e;
                } catch (Exception e) {
                    if (e instanceof InterruptedException) {
                        Thread.currentThread().interrupt();
                    }
                    Logger.error(false, "Image", "Error when forwarding to the final destination", e);
                    Builder.notifyProgession(
                            streamSCU.getState(),
                            rq.getString(Tag.AffectedSOPInstanceUID),
                            rq.getString(Tag.AffectedSOPClassUID),
                            Status.ProcessingFailure,
                            ProgressStatus.FAILED,
                            streamSCU.getNumberOfSuboperations());
                    throw new ImageServiceException(Status.ProcessingFailure, e);
                } finally {
                    IoKit.close(in);
                }

            } catch (DestinationRefusedException e) {
                throw e;
            } catch (Exception e) {
                throw new ImageServiceException(Status.ProcessingFailure, e);
            }
        }

        /**
         * Custom exception to indicate an association abort.
         *
         * @author Kimi Liu
         */
        class AbortException extends IllegalStateException {

            @Serial
            private static final long serialVersionUID = 2556505312989L;

            /**
             * Constructs a new AbortException.
             *
             * @param s the detail message.
             */
            public AbortException(String s) {
                super(s);
            }

        }

    };

    /**
     * The priority of the C-GET operation.
     */
    private int priority;

    /**
     * The information model for the C-GET operation.
     */
    private InformationModel model;

    /**
     * The association for the C-GET operation.
     */
    private Association as;

    /**
     * Constructs a new {@code CGetForward} instance.
     *
     * @param args            the optional advanced parameters (proxy, authentication, connection and TLS) for the final
     *                        destination.
     * @param callingNode     the calling DICOM node configuration.
     * @param destinationNode the final DICOM node configuration.
     * @param progress        the progress handler.
     * @throws IOException if an I/O error occurs.
     */
    public CGetForward(Args args, Node callingNode, Node destinationNode, ImageProgress progress) throws IOException {
        this.args = args;
        this.ae = new ApplicationEntity("GETSCU");
        this.device.addConnection(conn);
        this.device.addApplicationEntity(ae);
        this.ae.addConnection(conn);
        this.device.setDimseRQHandler(createServiceRegistry());
        this.streamSCU = new StreamSCU(args, callingNode, destinationNode, progress);
        this.streamSCUService = new Centre(streamSCU.getDevice());
    }

    /**
     * Processes a C-GET request for a study and forwards it.
     *
     * @param callingNode     the calling DICOM node configuration.
     * @param calledNode      the called DICOM node configuration.
     * @param destinationNode the final destination DICOM node configuration.
     * @param progress        the progress handler.
     * @param studyUID        the study instance UID to retrieve.
     * @return a {@link Status} object with the operation status.
     */
    public static Status processStudy(
            Node callingNode,
            Node calledNode,
            Node destinationNode,
            ImageProgress progress,
            String studyUID) {
        return process(null, null, callingNode, calledNode, destinationNode, progress, "STUDY", studyUID);
    }

    /**
     * Processes a C-GET request for a study with advanced parameters and forwards it.
     *
     * @param args            the C-GET optional advanced parameters (proxy, authentication, connection and TLS).
     * @param forwardParams   the C-Store optional advanced parameters (proxy, authentication, connection and TLS).
     * @param callingNode     the calling DICOM node configuration.
     * @param calledNode      the called DICOM node configuration.
     * @param destinationNode the final destination DICOM node configuration.
     * @param progress        the progress handler.
     * @param studyUID        the study instance UID to retrieve.
     * @return a {@link Status} object with the operation status.
     */
    public static Status processStudy(
            Args args,
            Args forwardParams,
            Node callingNode,
            Node calledNode,
            Node destinationNode,
            ImageProgress progress,
            String studyUID) {
        return process(args, forwardParams, callingNode, calledNode, destinationNode, progress, "STUDY", studyUID);
    }

    /**
     * Processes a C-GET request for a series with advanced parameters and forwards it.
     *
     * @param getParams       the C-GET optional advanced parameters (proxy, authentication, connection and TLS).
     * @param forwardParams   the C-Store optional advanced parameters (proxy, authentication, connection and TLS).
     * @param callingNode     the calling DICOM node configuration.
     * @param calledNode      the called DICOM node configuration.
     * @param destinationNode the final destination DICOM node configuration.
     * @param progress        the progress handler.
     * @param seriesUID       the series instance UID to retrieve.
     * @return a {@link Status} object with the operation status.
     */
    public static Status processSeries(
            Args getParams,
            Args forwardParams,
            Node callingNode,
            Node calledNode,
            Node destinationNode,
            ImageProgress progress,
            String seriesUID) {
        return process(
                getParams,
                forwardParams,
                callingNode,
                calledNode,
                destinationNode,
                progress,
                "SERIES",
                seriesUID);
    }

    /**
     * The main processing method for C-GET and forward.
     *
     * @param args               the C-GET optional advanced parameters.
     * @param forwardParams      the C-Store optional advanced parameters.
     * @param callingNode        the calling DICOM node configuration.
     * @param calledNode         the called DICOM node configuration.
     * @param destinationNode    the final destination DICOM node configuration.
     * @param progress           the progress handler.
     * @param queryRetrieveLevel the query retrieve level (e.g., "STUDY", "SERIES").
     * @param queryUID           the UID for the query.
     * @return a {@link Status} object with the operation status.
     */
    private static Status process(
            Args args,
            Args forwardParams,
            Node callingNode,
            Node calledNode,
            Node destinationNode,
            ImageProgress progress,
            String queryRetrieveLevel,
            String queryUID) {
        if (callingNode == null || calledNode == null || destinationNode == null) {
            throw new IllegalArgumentException("callingNode, calledNode or destinationNode cannot be null!");
        }
        Args options = args == null ? new Args() : args;

        try {
            CGetForward forward = new CGetForward(forwardParams, callingNode, destinationNode, progress);
            Connection remote = forward.getRemoteConnection();
            Connection conn = forward.getConnection();
            options.configureConnect(forward.getAAssociateRQ(), remote, calledNode);
            options.configureBind(forward.getApplicationEntity(), conn, callingNode);
            Centre service = new Centre(forward.getDevice());

            // configure
            options.configure(conn);
            options.configureTLS(conn, remote);

            forward.setPriority(options.getPriority());

            forward.setInformationModel(
                    getInformationModel(options),
                    options.getTsuidOrder(),
                    options.getQueryOptions().contains(QueryOption.RELATIONAL));

            configureRelatedSOPClass(forward, null);

            if ("SERIES".equals(queryRetrieveLevel)) {
                forward.addKey(Tag.QueryRetrieveLevel, "SERIES");
                forward.addKey(Tag.SeriesInstanceUID, queryUID);
            } else if ("STUDY".equals(queryRetrieveLevel)) {
                forward.addKey(Tag.QueryRetrieveLevel, "STUDY");
                forward.addKey(Tag.StudyInstanceUID, queryUID);
            } else {
                throw new IllegalArgumentException(queryRetrieveLevel + " is not supported as query retrieve level!");
            }

            service.start(true);
            try {
                Status dcmState = forward.getState();
                long t1 = System.currentTimeMillis();
                forward.open();
                long t2 = System.currentTimeMillis();
                forward.retrieve();
                Builder.forceGettingAttributes(dcmState, forward);
                long t3 = System.currentTimeMillis();
                String timeMsg = MessageFormat.format(
                        "DICOM C-GET connected in {2}ms from {0} to {1}. Get files in {3}ms.",
                        forward.getAAssociateRQ().getCallingAET(),
                        forward.getAAssociateRQ().getCalledAET(),
                        t2 - t1,
                        t3 - t2);
                Status result = Status.buildMessage(dcmState, timeMsg, null);
                result.addProcessTime(t1, t2, t3);
                return result;
            } catch (Exception e) {
                if (e instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                Logger.error(false, "Image", "getscu", e);
                Builder.forceGettingAttributes(forward.getState(), forward);
                return Status.buildMessage(forward.getState(), null, e);
            } finally {
                IoKit.close(forward);
                service.stop();
                forward.getStreamSCUService().stop();
            }
        } catch (Exception e) {
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            Logger.error(false, "Image", "getscu", e);
            return new Status(Status.UnableToProcess, "DICOM Get failed" + Symbol.COLON + Symbol.SPACE + e.getMessage(),
                    null);
        }
    }

    /**
     * Configures the related SOP classes for the C-GET operation.
     *
     * @param getSCU the {@code CGetForward} instance.
     * @param url    the URL to the properties file for SOP classes.
     */
    private static void configureRelatedSOPClass(CGetForward getSCU, URL url) {
        Properties p = new Properties();
        try {
            if (url != null) {
                p.load(url.openStream());
            } else {
                url = ResourceKit.getResourceUrl("sop-classes-tcs.properties", CGet.class);
                p.load(url.openStream());
            }
        } catch (IOException e) {
            Logger.error(false, "Image", "Cannot read sop-classes", e);
        }

        for (Entry<Object, Object> entry : p.entrySet()) {
            configureStorageSOPClass(getSCU, (String) entry.getKey(), (String) entry.getValue());
        }
    }

    /**
     * Configures a storage SOP class with its transfer syntaxes.
     *
     * @param getSCU the {@code CGetForward} instance.
     * @param cuid   the SOP Class UID.
     * @param tsuids the transfer syntax UIDs.
     */
    private static void configureStorageSOPClass(CGetForward getSCU, String cuid, String tsuids) {
        String[] ts = StringKit.splitToArray(tsuids, Symbol.SEMICOLON);
        for (int i = 0; i < ts.length; i++) {
            ts[i] = UID.toUID(ts[i]);
        }
        getSCU.addOfferedStorageSOPClass(UID.toUID(cuid), ts);
    }

    /**
     * Gets the information model from the given options.
     *
     * @param options the arguments.
     * @return the information model.
     */
    private static InformationModel getInformationModel(Args options) {
        Object model = options.getInformationModel();
        if (model instanceof InformationModel informationModel) {
            return informationModel;
        }
        return InformationModel.StudyRoot;
    }

    /**
     * Gets the Application Entity.
     *
     * @return the Application Entity.
     */
    public ApplicationEntity getApplicationEntity() {
        return ae;
    }

    /**
     * Gets the remote connection settings.
     *
     * @return the remote connection.
     */
    public Connection getRemoteConnection() {
        return remote;
    }

    /**
     * Gets the A-ASSOCIATE-RQ message.
     *
     * @return the A-ASSOCIATE-RQ.
     */
    public AAssociateRQ getAAssociateRQ() {
        return rq;
    }

    /**
     * Gets the current association.
     *
     * @return the association.
     */
    public Association getAssociation() {
        return as;
    }

    /**
     * Gets the DICOM device.
     *
     * @return the device.
     */
    public Device getDevice() {
        return device;
    }

    /**
     * Gets the query keys.
     *
     * @return the query keys.
     */
    public Attributes getKeys() {
        return keys;
    }

    /**
     * Creates the DICOM service registry.
     *
     * @return the service registry.
     */
    private ImageServiceRegistry createServiceRegistry() {
        ImageServiceRegistry serviceRegistry = new ImageServiceRegistry();
        serviceRegistry.addDicomService(storageSCP);
        return serviceRegistry;
    }

    /**
     * Sets the priority for the C-GET operation.
     *
     * @param priority the priority.
     */
    public void setPriority(int priority) {
        this.priority = priority;
    }

    /**
     * Sets the information model for the C-GET operation.
     *
     * @param model      the information model.
     * @param tss        the transfer syntaxes.
     * @param relational whether to use relational queries.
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
     * Adds the query retrieve level to the keys.
     *
     * @param s the query retrieve level.
     */
    public void addLevel(String s) {
        keys.setString(Tag.QueryRetrieveLevel, VR.CS, s);
    }

    /**
     * Adds a key to the query.
     *
     * @param tag the tag of the key.
     * @param ss  the values of the key.
     */
    public void addKey(int tag, String... ss) {
        VR vr = ElementDictionary.vrOf(tag, keys.getPrivateCreator(tag));
        keys.setString(tag, vr, ss);
    }

    /**
     * Adds an offered storage SOP class.
     *
     * @param cuid   the SOP Class UID.
     * @param tsuids the transfer syntax UIDs.
     */
    public void addOfferedStorageSOPClass(String cuid, String... tsuids) {
        if (!rq.containsPresentationContextFor(cuid)) {
            rq.addRoleSelection(new RoleSelection(cuid, false, true));
        }
        rq.addPresentationContext(new PresentationContext(2 * rq.getNumberOfPresentationContexts() + 1, cuid, tsuids));
    }

    /**
     * Opens the association.
     *
     * @throws IOException              if an I/O error occurs.
     * @throws InterruptedException     if the thread is interrupted.
     * @throws InternalException        if an internal error occurs.
     * @throws GeneralSecurityException if a security error occurs.
     */
    public void open() throws IOException, InterruptedException, InternalException, GeneralSecurityException {
        as = ae.connect(conn, remote, rq);
    }

    /**
     * Executes the close operation.
     *
     * @throws IOException          if the operation cannot be completed.
     * @throws InterruptedException if the operation cannot be completed.
     */
    @Override
    public void close() throws IOException, InterruptedException {
        if (as != null && as.isReadyForDataTransfer()) {
            as.waitForOutstandingRSP();
            as.release();
        }
        streamSCU.close(true);
    }

    /**
     * Performs the C-GET retrieve operation.
     *
     * @throws IOException          if an I/O error occurs.
     * @throws InterruptedException if the thread is interrupted.
     */
    public void retrieve() throws IOException, InterruptedException {
        retrieve(keys);
    }

    /**
     * Performs the C-GET retrieve operation with the given keys.
     *
     * @param keys the query keys.
     * @throws IOException          if an I/O error occurs.
     * @throws InterruptedException if the thread is interrupted.
     */
    private void retrieve(Attributes keys) throws IOException, InterruptedException {
        DimseRSPHandler rspHandler = new DimseRSPHandler(as.nextMessageID()) {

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
                int status = cmd.getInt(Tag.Status, -1);
                if (!Status.isPending(status)) {
                    streamSCU.getState().setStatus(status);
                }
                ImageProgress p = streamSCU.getState().getProgress();
                if (p != null) {
                    // Set only the initial state
                    if (streamSCU.getNumberOfSuboperations() == 0) {
                        streamSCU.setNumberOfSuboperations(Builder.getTotalOfSuboperations(cmd));
                    }
                    if (p.isCancel()) {
                        try {
                            this.cancel(as);
                        } catch (IOException e) {
                            Logger.error(false, "Image", "Cancel C-GET", e);
                        }
                    }
                }
            }

        };

        retrieve(keys, rspHandler);
    }

    /**
     * Performs the C-GET retrieve operation with a response handler.
     *
     * @param keys       the query keys.
     * @param rspHandler the response handler.
     * @throws IOException          if an I/O error occurs.
     * @throws InterruptedException if the thread is interrupted.
     */
    private void retrieve(Attributes keys, DimseRSPHandler rspHandler) throws IOException, InterruptedException {
        as.cget(model.cuid, priority, keys, null, rspHandler);
        as.waitForOutstandingRSP();
    }

    /**
     * Gets the local connection.
     *
     * @return the connection.
     */
    public Connection getConnection() {
        return conn;
    }

    /**
     * Gets the service for the StreamSCU.
     *
     * @return the service.
     */
    public Centre getStreamSCUService() {
        return streamSCUService;
    }

    /**
     * Gets the StreamSCU instance.
     *
     * @return the StreamSCU instance.
     */
    public StreamSCU getStreamSCU() {
        return streamSCU;
    }

    /**
     * Gets the current status of the operation.
     *
     * @return the status.
     */
    public Status getState() {
        return streamSCU.getState();
    }

    /**
     * Enumeration of the DICOM Information Models for C-GET.
     *
     * @author Kimi Liu
     */
    public enum InformationModel {

        /**
         * Patient Root Query/Retrieve Information Model - GET.
         */
        PatientRoot(UID.PatientRootQueryRetrieveInformationModelGet.uid, "STUDY"),
        /**
         * Study Root Query/Retrieve InformationModel - GET.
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
         * The SOP Class UID for the information model.
         */
        final String cuid;

        /**
         * The default query retrieve level for the information model.
         */
        final String level;

        /**
         * Constructs a new InformationModel.
         *
         * @param cuid  the SOP Class UID.
         * @param level the query retrieve level.
         */
        InformationModel(String cuid, String level) {
            this.cuid = cuid;
            this.level = level;
        }

    }

}

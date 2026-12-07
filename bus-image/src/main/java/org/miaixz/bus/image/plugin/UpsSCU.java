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
import java.security.GeneralSecurityException;
import java.util.Date;

import org.miaixz.bus.core.lang.exception.InternalException;
import org.miaixz.bus.image.*;
import org.miaixz.bus.image.galaxy.data.Attributes;
import org.miaixz.bus.image.galaxy.data.VR;
import org.miaixz.bus.image.metric.Association;
import org.miaixz.bus.image.metric.Commands;
import org.miaixz.bus.image.metric.Connection;
import org.miaixz.bus.image.metric.DimseRSPHandler;
import org.miaixz.bus.image.metric.net.ApplicationEntity;
import org.miaixz.bus.image.metric.net.PDVInputStream;
import org.miaixz.bus.image.metric.pdu.AAssociateRQ;
import org.miaixz.bus.image.metric.pdu.PresentationContext;
import org.miaixz.bus.image.metric.service.AbstractImageService;
import org.miaixz.bus.image.metric.service.ImageService;
import org.miaixz.bus.image.metric.service.ImageServiceException;
import org.miaixz.bus.logger.Logger;

/**
 * The {@code UpsSCU} class implements a Service Class User (SCU) for the Unified Procedure Step (UPS) SOP Classes. It
 * provides functionality to find, create, update, and manage Unified Procedure Steps on a remote SCP.
 *
 * @author Kimi Liu
 */
public class UpsSCU {

    /**
     * A service to handle incoming N-EVENT-REPORT requests from a UPS SCP.
     */
    private static final ImageService upsscuNEventRqHandler = new AbstractImageService(
            UID.UnifiedProcedureStepPush.uid) {

        /**
         * Handles a DIMSE request received from the peer.
         *
         * @param as    the association
         * @param pc    the presentation context
         * @param dimse the DIMSE command
         * @param cmd   the attributes
         * @param data  the data set
         * @throws IOException if an I/O error occurs
         */
        @Override
        public void onDimseRQ(Association as, PresentationContext pc, Dimse dimse, Attributes cmd, PDVInputStream data)
                throws IOException {
            if (dimse != Dimse.N_EVENT_REPORT_RQ)
                throw new ImageServiceException(Status.UnrecognizedOperation);

            int eventTypeID = cmd.getInt(Tag.EventTypeID, 0);
            if (eventTypeID == 0 || eventTypeID > 5)
                throw new ImageServiceException(Status.NoSuchEventType).setEventTypeID(eventTypeID);

            try {
                as.writeDimseRSP(pc, Commands.mkNEventReportRSP(cmd, status));
            } catch (InternalException e) {
                Logger.warn(
                        false,
                        "Image",
                        e,
                        "N-EVENT-REPORT response failed: requestor={}, state={}, exception={}",
                        as.isRequestor(),
                        as.getState(),
                        e.getClass().getSimpleName());
            }
        }

        /**
         * Handles a DIMSE request received from the peer.
         *
         * @param as    the association
         * @param pc    the presentation context
         * @param dimse the DIMSE command
         * @param cmd   the attributes
         * @param data  the data set
         */
        @Override
        protected void onDimseRQ(Association as, PresentationContext pc, Dimse dimse, Attributes cmd, Attributes data) {
            throw new UnsupportedOperationException();
        }

    };

    /**
     * The default status to be returned in N-EVENT-REPORT responses.
     */
    private static int status;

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
     * A factory for creating DIMSE response handlers.
     */
    private final RSPHandlerFactory rspHandlerFactory = new RSPHandlerFactory() {

        /**
         * Creates the DIMSE response handler for a C-FIND request.
         *
         * @return the response handler
         */
        @Override
        public DimseRSPHandler createDimseRSPHandlerForCFind() {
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
                    // C-FIND response handling logic goes here.
                }

            };
        }

        /**
         * Creates the DIMSE response handler for an N-CREATE request.
         *
         * @return the response handler
         */
        @Override
        public DimseRSPHandler createDimseRSPHandlerForNCreate() {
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
                }

            };
        }

        /**
         * Creates the DIMSE response handler for an N-SET request.
         *
         * @return the response handler
         */
        @Override
        public DimseRSPHandler createDimseRSPHandlerForNSet() {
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
                }

            };
        }

        /**
         * Creates the DIMSE response handler for an N-GET request.
         *
         * @return the response handler
         */
        @Override
        public DimseRSPHandler createDimseRSPHandlerForNGet() {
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
                }

            };
        }

        /**
         * Creates the DIMSE response handler for an N-ACTION request.
         *
         * @return the response handler
         */
        @Override
        public DimseRSPHandler createDimseRSPHandlerForNAction() {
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
                }

            };
        }

    };

    /**
     * The active DICOM association.
     */
    private Association as;

    /**
     * The path to an XML file containing UPS data.
     */
    private String xmlFile;

    /**
     * An array of query key strings.
     */
    private String[] keys;

    /**
     * An array of attribute tags to retrieve with N-GET.
     */
    private int[] tags;

    /**
     * The SOP Instance UID of the target UPS instance.
     */
    private String upsiuid;

    /**
     * The UPS operation to be performed.
     */
    private Operation operation;

    /**
     * Attributes for a "Request Cancel" N-ACTION.
     */
    private Attributes requestCancel;

    /**
     * Attributes for a "Change State" N-ACTION.
     */
    private Attributes changeState;

    /**
     * Attributes for a "Subscription" N-ACTION.
     */
    private Attributes subscriptionAction;

    /**
     * Constructs a new {@code UpsSCU} with the given Application Entity.
     *
     * @param ae The Application Entity for this SCU.
     */
    public UpsSCU(ApplicationEntity ae) {
        this.remote = new Connection();
        this.ae = ae;
    }

    /**
     * Converts an array of tag names (keywords) into an array of integer tags.
     *
     * @param tagsAsStr An array of tag keywords.
     * @return An array of integer tags.
     */
    private static int[] toTags(String[] tagsAsStr) {
        int[] tags = new int[tagsAsStr.length];
        for (int i = 0; i < tagsAsStr.length; i++)
            tags[i] = Tag.forName(tagsAsStr[i]);
        return tags;
    }

    /**
     * Creates an attributes object for changing the state of a UPS.
     *
     * @param uid  The Transaction UID.
     * @param code The new state code (e.g., "IN PROGRESS").
     * @return The attributes for the N-ACTION request.
     */
    private static Attributes state(String uid, String code) {
        Attributes attrs = new Attributes();
        attrs.setString(Tag.TransactionUID, VR.UI, uid);
        attrs.setString(Tag.ProcedureStepState, VR.CS, code);
        return attrs;
    }

    /**
     * Adds a presentation context for the Verification SOP Class.
     */
    public void addVerificationPresentationContext() {
        rq.addPresentationContext(new PresentationContext(1, UID.Verification.uid, UID.ImplicitVRLittleEndian.uid));
    }

    /**
     * Sets the SOP Instance UID of the target UPS instance.
     *
     * @param upsiuid The UPS SOP Instance UID.
     */
    public void setUPSIUID(String upsiuid) {
        this.upsiuid = upsiuid;
    }

    /**
     * Sets the query keys for a C-FIND operation.
     *
     * @param keys An array of key strings in "tag=value" format.
     */
    public void setKeys(String[] keys) {
        this.keys = keys;
    }

    /**
     * Sets the type of UPS operation to perform and configures the necessary presentation context.
     *
     * @param operation The operation to perform.
     * @param tss       The transfer syntaxes to propose.
     */
    public void setType(Operation operation, String[] tss) {
        this.operation = operation;
        rq.addPresentationContext(new PresentationContext(3, operation.negotiatingSOPClassUID, tss));
    }

    /**
     * Sets the path to an XML file containing the UPS dataset.
     *
     * @param xmlFile The path to the XML file.
     */
    public void setXmlFile(String xmlFile) {
        this.xmlFile = xmlFile;
    }

    /**
     * Sets the tags of attributes to be retrieved with an N-GET request.
     *
     * @param tags An array of integer tags.
     */
    public void setTags(int[] tags) {
        this.tags = tags;
    }

    /**
     * Sets the attributes for a "Change State" N-ACTION request.
     *
     * @param changeState The attributes for the action.
     */
    public void setChangeState(Attributes changeState) {
        this.changeState = changeState;
    }

    /**
     * Sets the attributes for a "Request Cancel" N-ACTION request.
     *
     * @param requestCancel The attributes for the action.
     */
    public void setRequestCancel(Attributes requestCancel) {
        this.requestCancel = requestCancel;
    }

    /**
     * Sets the attributes for a "Subscription" N-ACTION request.
     *
     * @param subscriptionAction The attributes for the action.
     */
    public void setSubscriptionAction(Attributes subscriptionAction) {
        this.subscriptionAction = subscriptionAction;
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
        as = ae.connect(remote, rq);
    }

    /**
     * Closes the DICOM association.
     *
     * @throws IOException          if an I/O error occurs.
     * @throws InterruptedException if the operation is interrupted.
     */
    public void close() throws IOException, InterruptedException {
        if (as != null) {
            as.waitForOutstandingRSP();
            as.release();
            as.waitForSocketClose();
        }
    }

    /**
     * Performs an N-GET operation to retrieve a UPS instance.
     *
     * @throws IOException          if an I/O error occurs.
     * @throws InterruptedException if the operation is interrupted.
     */
    private void getUps() throws IOException, InterruptedException {
        as.nget(
                operation.getNegotiatingSOPClassUID(),
                UID.UnifiedProcedureStepPush.uid, // N-GET is on Push SOP Class
                upsiuid,
                tags,
                rspHandlerFactory.createDimseRSPHandlerForNGet());
    }

    /**
     * Ensures that the Scheduled Procedure Step Start Date Time attribute is present in a UPS dataset.
     *
     * @param ups The UPS dataset.
     * @return The supplemented dataset.
     */
    private Attributes ensureSPSStartDateTime(Attributes ups) {
        if (!ups.containsValue(Tag.ScheduledProcedureStepStartDateTime))
            ups.setString(Tag.ScheduledProcedureStepStartDateTime, VR.DT, Format.formatDT(null, new Date()));
        return ups;
    }

    /**
     * Performs an N-ACTION operation on a UPS instance.
     *
     * @param data         The action information dataset.
     * @param actionTypeId The Action Type ID.
     * @throws IOException          if an I/O error occurs.
     * @throws InterruptedException if the operation is interrupted.
     */
    private void actionOnUps(Attributes data, int actionTypeId) throws IOException, InterruptedException {
        as.naction(
                operation.negotiatingSOPClassUID,
                UID.UnifiedProcedureStepPush.uid, // N-ACTION is on Push SOP Class
                upsiuid,
                actionTypeId,
                data,
                null,
                rspHandlerFactory.createDimseRSPHandlerForNAction());
    }

    /**
     * An enumeration of the various UPS operations supported by this SCU.
     *
     * @author Kimi Liu
     */
    enum Operation {

        /**
         * Constant for the create value.
         */
        create(UID.UnifiedProcedureStepPush.uid, false),
        /**
         * Constant for the update value.
         */
        update(UID.UnifiedProcedureStepPull.uid, true),
        /**
         * Constant for the get value.
         */
        get(UID.UnifiedProcedureStepPush.uid, true),
        /**
         * Constant for the change state value.
         */
        changeState(UID.UnifiedProcedureStepPull.uid, true),
        /**
         * The request cancel value.
         */
        requestCancel(UID.UnifiedProcedureStepPush.uid, true),
        /**
         * Constant for the subscription action value.
         */
        subscriptionAction(UID.UnifiedProcedureStepWatch.uid, false),
        /**
         * Constant for the receive value.
         */
        receive(UID.UnifiedProcedureStepEvent.uid, false);

        /**
         * The check upsiuid value.
         */
        private final boolean checkUPSIUID;

        /**
         * The negotiating sop class uid value.
         */
        private String negotiatingSOPClassUID;

        /**
         * The action type id value.
         */
        private int actionTypeID;

        /**
         * Creates a new instance.
         *
         * @param negotiatingSOPClassUID the negotiating sop class uid.
         * @param checkUPSIUID           the check upsiuid.
         */
        Operation(String negotiatingSOPClassUID, boolean checkUPSIUID) {
            this.negotiatingSOPClassUID = negotiatingSOPClassUID;
            this.checkUPSIUID = checkUPSIUID;
        }

        /**
         * Gets the negotiating sop class uid.
         *
         * @return the negotiating sop class uid.
         */
        String getNegotiatingSOPClassUID() {
            return negotiatingSOPClassUID;
        }

        /**
         * Sets the negotiating sop class uid.
         *
         * @param val the val.
         * @return the operation result.
         */
        Operation setNegotiatingSOPClassUID(String val) {
            this.negotiatingSOPClassUID = val;
            return this;
        }

        /**
         * Gets the action type id.
         *
         * @return the action type id.
         */
        int getActionTypeID() {
            return actionTypeID;
        }

        /**
         * Sets the action type id.
         *
         * @param val the val.
         * @return the operation result.
         */
        Operation setActionTypeID(int val) {
            this.actionTypeID = val;
            return this;
        }

    }

    /**
     * A factory for creating DIMSE response handlers for various DICOM operations.
     *
     * @author Kimi Liu
     */
    public interface RSPHandlerFactory {

        /**
         * Creates the dimse rsp handler for c find.
         *
         * @return the operation result.
         */
        DimseRSPHandler createDimseRSPHandlerForCFind();

        /**
         * Creates the dimse rsp handler for n create.
         *
         * @return the operation result.
         */
        DimseRSPHandler createDimseRSPHandlerForNCreate();

        /**
         * Creates the dimse rsp handler for n set.
         *
         * @return the operation result.
         */
        DimseRSPHandler createDimseRSPHandlerForNSet();

        /**
         * Creates the dimse rsp handler for n get.
         *
         * @return the operation result.
         */
        DimseRSPHandler createDimseRSPHandlerForNGet();

        /**
         * Creates the dimse rsp handler for n action.
         *
         * @return the operation result.
         */
        DimseRSPHandler createDimseRSPHandlerForNAction();

    }

}

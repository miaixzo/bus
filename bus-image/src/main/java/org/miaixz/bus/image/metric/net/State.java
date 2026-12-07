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
package org.miaixz.bus.image.metric.net;

import java.io.IOException;

import org.miaixz.bus.image.metric.Association;
import org.miaixz.bus.image.metric.pdu.AAbort;
import org.miaixz.bus.image.metric.pdu.AAssociateAC;
import org.miaixz.bus.image.metric.pdu.AAssociateRJ;
import org.miaixz.bus.image.metric.pdu.AAssociateRQ;

/**
 * DICOM association state-machine states and their handling of negotiation, data transfer, release and abort events.
 *
 * @author Kimi Liu
 */
public enum State {

    /**
     * The sta1 value.
     */
    Sta1("Sta1 - Idle") {

        /**
         * Writes the given abort message to the peer.
         *
         * @param as the association
         * @param aa the abort message
         */
        @Override
        public void write(Association as, AAbort aa) {
            // NO OP
        }

        /**
         * Closes the socket of the given association.
         *
         * @param as the association
         */
        @Override
        public void closeSocket(Association as) {
            // NO OP
        }

        /**
         * Closes the socket of the given association after a short delay.
         *
         * @param as the association
         */
        @Override
        public void closeSocketDelayed(Association as) {
            // NO OP
        }

    },
    /**
     * The sta2 value.
     */
    Sta2("Sta2 - Transport connection open") {

        /**
         * Handles an A-ASSOCIATE-RQ PDU received from the peer.
         *
         * @param as the association
         * @param rq the request command
         * @throws IOException if an I/O error occurs
         */
        @Override
        public void onAAssociateRQ(Association as, AAssociateRQ rq) throws IOException {
            as.handle(rq);
        }

        /**
         * Writes the given abort message to the peer.
         *
         * @param as the association
         * @param aa the abort message
         */
        @Override
        public void write(Association as, AAbort aa) {
            as.doCloseSocket();
        }

    },
    /**
     * The sta3 value.
     */
    Sta3("Sta3 - Awaiting local A-ASSOCIATE response primitive"),
    /**
     * The sta4 value.
     */
    Sta4("Sta4 - Awaiting transport connection opening to complete"),
    /**
     * The sta5 value.
     */
    Sta5("Sta5 - Awaiting A-ASSOCIATE-AC or A-ASSOCIATE-RJ PDU") {

        /**
         * Handles an A-ASSOCIATE-AC PDU received from the peer.
         *
         * @param as the association
         * @param ac the association response
         */
        @Override
        public void onAAssociateAC(Association as, AAssociateAC ac) {
            as.handle(ac);
        }

        /**
         * Handles an A-ASSOCIATE-RJ PDU received from the peer.
         *
         * @param as the association
         * @param rj the association rejection
         */
        @Override
        public void onAAssociateRJ(Association as, AAssociateRJ rj) {
            as.handle(rj);
        }

    },
    /**
     * The sta6 value.
     */
    Sta6("Sta6 - Association established and ready for data transfer") {

        /**
         * Handles an A-RELEASE-RQ PDU received from the peer.
         *
         * @param as the association
         */
        @Override
        public void onAReleaseRQ(Association as) {
            as.handleAReleaseRQ();
        }

        /**
         * Handles a P-DATA-TF PDU received from the peer.
         *
         * @param as the association
         * @throws IOException if an I/O error occurs
         */
        @Override
        public void onPDataTF(Association as) throws IOException {
            as.handlePDataTF();
        }

        /**
         * Writes an A-RELEASE-RQ PDU to the peer.
         *
         * @param as the association
         * @throws IOException if an I/O error occurs
         */
        @Override
        public void writeAReleaseRQ(Association as) throws IOException {
            as.writeAReleaseRQ();
        }

        /**
         * Writes a P-DATA-TF PDU to the peer.
         *
         * @param as the association
         * @throws IOException if an I/O error occurs
         */
        @Override
        public void writePDataTF(Association as) throws IOException {
            as.doWritePDataTF();
        }

    },
    /**
     * The sta7 value.
     */
    Sta7("Sta7 - Awaiting A-RELEASE-RP PDU") {

        /**
         * Handles an A-RELEASE-RP PDU received from the peer.
         *
         * @param as the association
         */
        @Override
        public void onAReleaseRP(Association as) {
            as.handleAReleaseRP();
        }

        /**
         * Handles an A-RELEASE-RQ PDU received from the peer.
         *
         * @param as the association
         */
        @Override
        public void onAReleaseRQ(Association as) {
            as.handleAReleaseRQCollision();
        }

        /**
         * Handles a P-DATA-TF PDU received from the peer.
         *
         * @param as the association
         * @throws IOException if an I/O error occurs
         */
        @Override
        public void onPDataTF(Association as) throws IOException {
            as.handlePDataTF();
        }

    },
    /**
     * The sta8 value.
     */
    Sta8("Sta8 - Awaiting local A-RELEASE response primitive") {

        /**
         * Writes a P-DATA-TF PDU to the peer.
         *
         * @param as the association
         * @throws IOException if an I/O error occurs
         */
        @Override
        public void writePDataTF(Association as) throws IOException {
            as.doWritePDataTF();
        }

    },
    /**
     * The sta9 value.
     */
    Sta9("Sta9 - Release collision requestor side; awaiting A-RELEASE response"),
    /**
     * The sta10 value.
     */
    Sta10("Sta10 - Release collision acceptor side; awaiting A-RELEASE-RP PDU") {

        /**
         * Handles an A-RELEASE-RP PDU received from the peer.
         *
         * @param as the association
         */
        @Override
        public void onAReleaseRP(Association as) {
            as.handleAReleaseRPCollision();
        }

    },
    /**
     * The sta11 value.
     */
    Sta11("Sta11 - Release collision requestor side; awaiting A-RELEASE-RP PDU") {

        /**
         * Handles an A-RELEASE-RP PDU received from the peer.
         *
         * @param as the association
         */
        @Override
        public void onAReleaseRP(Association as) {
            as.handleAReleaseRP();
        }

    },
    /**
     * The sta12 value.
     */
    Sta12("Sta12 - Release collision acceptor side; awaiting A-RELEASE response primitive"),
    /**
     * The sta13 value.
     */
    Sta13("Sta13 - Awaiting Transport Connection Close Indication") {

        /**
         * Handles an A-RELEASE-RP PDU received from the peer.
         *
         * @param as the association
         */
        @Override
        public void onAReleaseRP(Association as) {
            // NO OP
        }

        /**
         * Handles an A-RELEASE-RQ PDU received from the peer.
         *
         * @param as the association
         */
        @Override
        public void onAReleaseRQ(Association as) {
            // NO OP
        }

        /**
         * Handles a P-DATA-TF PDU received from the peer.
         *
         * @param as the association
         */
        @Override
        public void onPDataTF(Association as) {
            // NO OP
        }

        /**
         * Writes the given abort message to the peer.
         *
         * @param as the association
         * @param aa the abort message
         */
        @Override
        public void write(Association as, AAbort aa) {
            // NO OP
        }

        /**
         * Closes the socket of the given association after a short delay.
         *
         * @param as the association
         */
        @Override
        public void closeSocketDelayed(Association as) {
            // NO OP
        }

    };

    /**
     * The name value.
     */
    private final String name;

    /**
     * Creates a new instance.
     *
     * @param name the name.
     */
    State(String name) {
        this.name = name;
    }

    /**
     * Returns the string representation.
     *
     * @return the string representation.
     */
    @Override
    public String toString() {
        return name;
    }

    /**
     * Executes the on a associate rq operation.
     *
     * @param as the as.
     * @param rq the rq.
     * @throws IOException if the operation cannot be completed.
     */
    public void onAAssociateRQ(Association as, AAssociateRQ rq) throws IOException {
        as.unexpectedPDU("A-ASSOCIATE-RQ");
    }

    /**
     * Executes the on a associate ac operation.
     *
     * @param as the as.
     * @param ac the ac.
     * @throws IOException if the operation cannot be completed.
     */
    public void onAAssociateAC(Association as, AAssociateAC ac) throws IOException {
        as.unexpectedPDU("A-ASSOCIATE-AC");
    }

    /**
     * Executes the on a associate rj operation.
     *
     * @param as the as.
     * @param rj the rj.
     * @throws IOException if the operation cannot be completed.
     */
    public void onAAssociateRJ(Association as, AAssociateRJ rj) throws IOException {
        as.unexpectedPDU("A-ASSOCIATE-RJ");
    }

    /**
     * Executes the on p data tf operation.
     *
     * @param as the as.
     * @throws IOException if the operation cannot be completed.
     */
    public void onPDataTF(Association as) throws IOException {
        as.unexpectedPDU("P-DATA-TF");
    }

    /**
     * Executes the on a release rq operation.
     *
     * @param as the as.
     * @throws IOException if the operation cannot be completed.
     */
    public void onAReleaseRQ(Association as) throws IOException {
        as.unexpectedPDU("A-RELEASE-RQ");
    }

    /**
     * Executes the on a release rp operation.
     *
     * @param as the as.
     * @throws IOException if the operation cannot be completed.
     */
    public void onAReleaseRP(Association as) throws IOException {
        as.unexpectedPDU("A-RELEASE-RP");
    }

    /**
     * Writes the a release rq.
     *
     * @param as the as.
     * @throws IOException if the operation cannot be completed.
     */
    public void writeAReleaseRQ(Association as) throws IOException {
        throw new IOException(toString());
    }

    /**
     * Executes the write operation.
     *
     * @param as the as.
     * @param aa the aa.
     */
    public void write(Association as, AAbort aa) {
        as.write(aa);
    }

    /**
     * Writes the p data tf.
     *
     * @param as the as.
     * @throws IOException if the operation cannot be completed.
     */
    public void writePDataTF(Association as) throws IOException {
        throw new IOException(toString());
    }

    /**
     * Closes the socket.
     *
     * @param as the as.
     */
    public void closeSocket(Association as) {
        as.doCloseSocket();
    }

    /**
     * Closes the socket delayed.
     *
     * @param as the as.
     */
    public void closeSocketDelayed(Association as) {
        as.doCloseSocketDelayed();
    }

}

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
package org.miaixz.bus.health.windows.jna;

import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.Structure;
import com.sun.jna.Structure.FieldOrder;
import com.sun.jna.ptr.IntByReference;
import com.sun.jna.ptr.PointerByReference;
import com.sun.jna.win32.W32APIOptions;

import org.miaixz.bus.core.lang.Normal;

/**
 * Adds Windows routing table calls to the {@link com.sun.jna.platform.win32.IPHlpAPI} mapping.
 *
 * @author Kimi Liu
 */
public interface IPHlpAPI extends com.sun.jna.platform.win32.IPHlpAPI {

    /**
     * The leading fields of {@code IP_ADAPTER_ADDRESSES_LH}, through {@code OperStatus}. The structure is read in place
     * from the buffer {@link #GetAdaptersAddresses} fills, so the fields after these need not be mapped.
     */
    @FieldOrder({ "Length", "IfIndex", "Next", "AdapterName", "FirstUnicastAddress", "FirstAnycastAddress",
            "FirstMulticastAddress", "FirstDnsServerAddress", "DnsSuffix", "Description", "FriendlyName",
            "PhysicalAddress", "PhysicalAddressLength", "Flags", "Mtu", "IfType", "OperStatus" })
    class IP_ADAPTER_ADDRESSES extends Structure {

        /**
         * The native {@code Length} field.
         */
        public int Length;
        /**
         * The native {@code IfIndex} field.
         */
        public int IfIndex;
        /**
         * The native {@code Next} field.
         */
        public Pointer Next;
        /**
         * The native {@code AdapterName} field.
         */
        public Pointer AdapterName;
        /**
         * The native {@code FirstUnicastAddress} field.
         */
        public Pointer FirstUnicastAddress;
        /**
         * The native {@code FirstAnycastAddress} field.
         */
        public Pointer FirstAnycastAddress;
        /**
         * The native {@code FirstMulticastAddress} field.
         */
        public Pointer FirstMulticastAddress;
        /**
         * The native {@code FirstDnsServerAddress} field.
         */
        public Pointer FirstDnsServerAddress;
        /**
         * The native {@code DnsSuffix} field.
         */
        public Pointer DnsSuffix;
        /**
         * The native {@code Description} field.
         */
        public Pointer Description;
        /**
         * The native {@code FriendlyName} field.
         */
        public Pointer FriendlyName;
        /**
         * The native {@code PhysicalAddress} field.
         */
        public byte[] PhysicalAddress = new byte[Normal._8];
        /**
         * The native {@code PhysicalAddressLength} field.
         */
        public int PhysicalAddressLength;
        /**
         * The native {@code Flags} field.
         */
        public int Flags;
        /**
         * The native {@code Mtu} field.
         */
        public int Mtu;
        /**
         * The native {@code IfType} field.
         */
        public int IfType;
        /**
         * The native {@code OperStatus} field.
         */
        public int OperStatus;

        /**
         * Reads a native entry from the adapter buffer.
         *
         * @param p the native entry address
         */
        public IP_ADAPTER_ADDRESSES(Pointer p) {
            super(p);
            read();
        }

    }

    /**
     * One DNS server address of an adapter, in a linked list.
     */
    @FieldOrder({ "Length", "Reserved", "Next", "lpSockaddr", "iSockaddrLength" })
    class IP_ADAPTER_DNS_SERVER_ADDRESS extends Structure {

        /**
         * The native {@code Length} field.
         */
        public int Length;
        /**
         * The native {@code Reserved} field.
         */
        public int Reserved;
        /**
         * The native {@code Next} field.
         */
        public Pointer Next;
        /**
         * The native {@code lpSockaddr} field.
         */
        public Pointer lpSockaddr;
        /**
         * The native {@code iSockaddrLength} field.
         */
        public int iSockaddrLength;

        /**
         * Reads a native entry from the adapter buffer.
         *
         * @param p the native entry address
         */
        public IP_ADAPTER_DNS_SERVER_ADDRESS(Pointer p) {
            super(p);
            read();
        }

    }

    /**
     * Retrieves the addresses associated with the adapters on the local computer.
     *
     * @param Family           {@link #AF_INET}, {@link #AF_INET6}, or {@link #AF_UNSPEC} for both
     * @param Flags            the {@code GAA_FLAG_*} flags
     * @param Reserved         must be null
     * @param AdapterAddresses the buffer to fill with a linked list of {@link IP_ADAPTER_ADDRESSES}
     * @param SizePointer      the buffer size, updated to the size required on {@code ERROR_BUFFER_OVERFLOW}
     * @return {@code ERROR_SUCCESS} on success
     * @see <a href=
     *      "https://learn.microsoft.com/en-us/windows/win32/api/iphlpapi/nf-iphlpapi-getadaptersaddresses">GetAdaptersAddresses</a>
     */
    int GetAdaptersAddresses(
            int Family,
            int Flags,
            Pointer Reserved,
            Pointer AdapterAddresses,
            IntByReference SizePointer);

    /**
     * Native binding for Windows IP configuration and routing table calls.
     */
    IPHlpAPI INSTANCE = Native.load("IPHlpAPI", IPHlpAPI.class, W32APIOptions.DEFAULT_OPTIONS);

    /**
     * Retrieves the IP route entries on the local computer.
     *
     * @param family The address family.
     * @param table  Receives the allocated routing table pointer.
     * @return {@code NO_ERROR} on success.
     */
    int GetIpForwardTable2(short family, PointerByReference table);

    /**
     * Frees a routing table allocated by {@link #GetIpForwardTable2}.
     *
     * @param memory The table pointer to free.
     */
    void FreeMibTable(Pointer memory);

    /**
     * A union of {@code SOCKADDR_IN}, {@code SOCKADDR_IN6}, and {@code ADDRESS_FAMILY}.
     */
    @FieldOrder({ "si_family", "port", "ipv4AddrOrFlowInfo", "ipv6Addr", "scopeId" })
    class SOCKADDR_INET extends Structure {

        /**
         * Address family.
         */
        public short si_family;

        /**
         * Port value.
         */
        public short port;

        /**
         * IPv4 address or IPv6 flow info.
         */
        public int ipv4AddrOrFlowInfo;

        /**
         * IPv6 address bytes.
         */
        public byte[] ipv6Addr = new byte[Normal._16];

        /**
         * IPv6 scope ID.
         */
        public int scopeId;

        /**
         * Creates a new socket address structure.
         */
        public SOCKADDR_INET() {
            // No initialization required.
        }

    }

    /**
     * An address paired with a prefix length.
     */
    @FieldOrder({ "Prefix", "PrefixLength" })
    class IP_ADDRESS_PREFIX extends Structure {

        /**
         * Prefix address.
         */
        public SOCKADDR_INET Prefix = new SOCKADDR_INET();

        /**
         * Prefix length.
         */
        public byte PrefixLength;

        /**
         * Creates a new address prefix structure.
         */
        public IP_ADDRESS_PREFIX() {
            // No initialization required.
        }

    }

    /**
     * A single IP forwarding table row.
     */
    @FieldOrder({ "InterfaceLuid", "InterfaceIndex", "DestinationPrefix", "NextHop", "SitePrefixLength",
            "ValidLifetime", "PreferredLifetime", "Metric", "Protocol", "Loopback", "AutoconfigureAddress", "Publish",
            "Immortal", "Age", "Origin" })
    class MIB_IPFORWARD_ROW2 extends Structure {

        /**
         * Interface LUID.
         */
        public long InterfaceLuid;

        /**
         * Interface index.
         */
        public int InterfaceIndex;

        /**
         * Destination prefix.
         */
        public IP_ADDRESS_PREFIX DestinationPrefix = new IP_ADDRESS_PREFIX();

        /**
         * Next hop.
         */
        public SOCKADDR_INET NextHop = new SOCKADDR_INET();

        /**
         * Site prefix length.
         */
        public byte SitePrefixLength;

        /**
         * Valid lifetime.
         */
        public int ValidLifetime;

        /**
         * Preferred lifetime.
         */
        public int PreferredLifetime;

        /**
         * Route metric.
         */
        public int Metric;

        /**
         * Route protocol.
         */
        public int Protocol;

        /**
         * Loopback flag.
         */
        public byte Loopback;

        /**
         * Autoconfigure address flag.
         */
        public byte AutoconfigureAddress;

        /**
         * Publish flag.
         */
        public byte Publish;

        /**
         * Immortal flag.
         */
        public byte Immortal;

        /**
         * Route age.
         */
        public int Age;

        /**
         * Route origin.
         */
        public int Origin;

        /**
         * Creates a new forwarding row.
         */
        public MIB_IPFORWARD_ROW2() {
            super();
        }

        /**
         * Creates a new forwarding row from native memory.
         *
         * @param p The native pointer.
         */
        public MIB_IPFORWARD_ROW2(Pointer p) {
            super(p);
        }

    }

}

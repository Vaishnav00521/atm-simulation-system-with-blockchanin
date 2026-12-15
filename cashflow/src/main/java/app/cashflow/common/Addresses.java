package app.cashflow.common;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.HexFormat;

/** What a per-address limit counts. */
public final class Addresses {

    private Addresses() {}

    /**
     * One IPv6 subscriber holds a whole /64 and could use a new address for every request,
     * so for IPv6 the network is counted, not the address.
     */
    public static String network(String address) {
        if (address == null || address.indexOf(':') < 0) {
            return address;
        }
        try {
            byte[] bytes = InetAddress.getByName(address).getAddress(); // a literal: nothing is looked up
            return bytes.length == 16 ? HexFormat.of().formatHex(bytes, 0, 8) + "/64" : address;
        } catch (UnknownHostException e) {
            return address;
        }
    }
}

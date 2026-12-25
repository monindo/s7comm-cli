package com.monindo.protocol.s7comm.cli.config;

import com.monindo.protocol.s7comm.server.IpNetwork;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.regex.Pattern;

/** IP addresses and blocks of addresses as numbers. A name is refused, so nothing here asks a name server. */
public final class Networks {

    private static final Pattern V4 = Pattern.compile("(?:(?:25[0-5]|2[0-4][0-9]|1?[0-9]?[0-9])(?:\\.(?!$)|$)){4}");
    private static final Pattern V6 = Pattern.compile("(?=[^:]*:[^:]*:)[0-9A-Fa-f:.]{2,45}");

    private Networks() {
    }

    /**
     * Reads an address.
     *
     * @throws IllegalArgumentException if the text is not an IP address
     */
    public static InetAddress address(String text) {
        if (V4.matcher(text).matches() || V6.matcher(text).matches()) {
            try {
                return InetAddress.getByName(text);
            } catch (UnknownHostException e) {
                throw new IllegalArgumentException("not an IP address: " + text, e);
            }
        }
        throw new IllegalArgumentException("not an IP address: " + text);
    }

    /**
     * Reads an address, or a block such as {@code 192.0.2.0/24}.
     *
     * @throws IllegalArgumentException if the text is none of them
     */
    public static IpNetwork network(String text) {
        int slash = text.indexOf('/');
        InetAddress a = address(slash < 0 ? text : text.substring(0, slash));
        if (slash < 0) {
            return new IpNetwork(a, a.getAddress().length * 8);
        }
        String prefix = text.substring(slash + 1);
        if (!prefix.matches("[0-9]{1,3}")) {
            throw new IllegalArgumentException("not a block of addresses: " + text);
        }
        return new IpNetwork(a, Integer.parseInt(prefix));
    }

    /**
     * Reads a list of blocks.
     *
     * @throws IllegalArgumentException if one is wrong, or if there are too many
     */
    public static List<IpNetwork> networks(List<String> texts) {
        if (texts.size() > Limits.NETWORKS) {
            throw new IllegalArgumentException("more than " + Limits.NETWORKS + " addresses");
        }
        return texts.stream().map(Networks::network).toList();
    }

    /**
     * Reads {@code ADDRESS:PORT}, with an IPv6 address in brackets.
     *
     * @throws IllegalArgumentException if the text has another form
     */
    public static InetSocketAddress socket(String text) {
        int colon = text.lastIndexOf(':');
        String port = text.substring(colon + 1);
        if (colon < 1 || !port.matches("[0-9]{1,5}") || Integer.parseInt(port) > 0xFFFF) {
            throw new IllegalArgumentException("not ADDRESS:PORT: " + text);
        }
        String host = text.substring(0, colon);
        return new InetSocketAddress(address(host.startsWith("[") && host.endsWith("]")
                ? host.substring(1, host.length() - 1) : host), Integer.parseInt(port));
    }
}

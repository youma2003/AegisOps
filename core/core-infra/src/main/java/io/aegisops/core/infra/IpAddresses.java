package io.aegisops.core.infra;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.regex.Pattern;

/**
 * IPv4 / IPv6 literal check. Never does a DNS lookup: anything that is not an IP literal is rejected
 * before {@link InetAddress} is called. Shared because telemetry (attacker IPs) and shield (blocklist) both need it.
 */
public final class IpAddresses {

    private static final Pattern IPV4 =
            Pattern.compile("((25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)\\.){3}(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)");
    /** Hex groups, colons and an optional embedded IPv4 tail. No zone id ({@code %eth0}). */
    private static final Pattern IPV6_CHARS = Pattern.compile("[0-9a-fA-F:.]{2,45}");

    private IpAddresses() {
    }

    public static boolean isValid(String ip) {
        if (ip == null) {
            return false;
        }
        if (IPV4.matcher(ip).matches()) {
            return true;
        }
        if (!ip.contains(":") || !IPV6_CHARS.matcher(ip).matches()) {
            return false;
        }
        try {
            // A string with ':' is parsed as an IPv6 literal, no name resolution.
            InetAddress.getByName(ip);
            return true;
        } catch (UnknownHostException e) {
            return false;
        }
    }
}

package com.globalunderscore.gupay.platform.net;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Locale;

/**
 * SSRF protection for URLs GU Pay calls on behalf of tenants (application webhooks) and for redirect URLs.
 * Registration: https, no credentials, no IP literal, host under an approved domain.
 * Delivery: every resolved address must be public (no loopback, private, link-local, CGNAT, ULA, multicast).
 */
public final class OutboundUrlPolicy {

    private final List<String> allowedHostSuffixes;
    private final boolean allowInsecureLocalhost;
    private final boolean allowPrivateAddresses;

    /**
     * @param allowedHostSuffixes e.g. {@code globalunderscore.com} accepts that host and every sub-domain
     * @param allowInsecureLocalhost development only: accept {@code http://localhost}
     * @param allowPrivateAddresses development only: accept loopback / private addresses at delivery
     */
    public OutboundUrlPolicy(List<String> allowedHostSuffixes, boolean allowInsecureLocalhost, boolean allowPrivateAddresses) {
        this.allowedHostSuffixes = allowedHostSuffixes.stream().map(s -> s.toLowerCase(Locale.ROOT).replaceFirst("^\\.", "")).toList();
        this.allowInsecureLocalhost = allowInsecureLocalhost;
        this.allowPrivateAddresses = allowPrivateAddresses;
    }

    /** @return null when acceptable, otherwise the reason */
    public String rejectRegistration(String url) {
        URI uri;
        try {
            uri = new URI(url);
        } catch (URISyntaxException | NullPointerException e) {
            return "not a valid URL";
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (host.isEmpty()) {
            return "the URL has no host";
        }
        if (uri.getRawUserInfo() != null) {
            return "credentials in the URL are not allowed";
        }
        if (uri.getRawFragment() != null) {
            return "a fragment is not allowed";
        }
        boolean localhost = host.equals("localhost");
        if (localhost && allowInsecureLocalhost && (scheme.equals("http") || scheme.equals("https"))) {
            return null;
        }
        if (!scheme.equals("https")) {
            return "only https is allowed";
        }
        if (isIpLiteral(host)) {
            return "an IP address is not allowed, use a host name";
        }
        boolean approved = allowedHostSuffixes.stream().anyMatch(s -> host.equals(s) || host.endsWith("." + s));
        if (!approved) {
            return "the host is not under an approved domain";
        }
        return null;
    }

    /** @return null when every address is acceptable, otherwise the reason */
    public String rejectResolved(List<InetAddress> addresses) {
        if (addresses.isEmpty()) {
            return "the host did not resolve";
        }
        if (allowPrivateAddresses) {
            return null;
        }
        for (InetAddress address : addresses) {
            if (!isPublic(address)) {
                return "the host resolves to a non-public address";
            }
        }
        return null;
    }

    /** Origin ({@code scheme://host[:port]}) of a URL, lower case, or null when it has none. */
    public static String originOf(String url) {
        try {
            URI uri = new URI(url);
            if (uri.getScheme() == null || uri.getHost() == null) {
                return null;
            }
            String origin = uri.getScheme().toLowerCase(Locale.ROOT) + "://" + uri.getHost().toLowerCase(Locale.ROOT);
            return uri.getPort() == -1 ? origin : origin + ":" + uri.getPort();
        } catch (URISyntaxException e) {
            return null;
        }
    }

    static boolean isPublic(InetAddress a) {
        if (a.isAnyLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress()
                || a.isMulticastAddress()) {
            return false;
        }
        byte[] b = a.getAddress();
        if (a instanceof Inet4Address) {
            int first = b[0] & 0xFF;
            int second = b[1] & 0xFF;
            if (first == 0 || first >= 240) {
                return false;                                   // "this network", reserved, broadcast
            }
            if (first == 100 && second >= 64 && second <= 127) {
                return false;                                   // 100.64.0.0/10 carrier-grade NAT
            }
            if (first == 192 && second == 0 && (b[2] & 0xFF) == 0) {
                return false;                                   // 192.0.0.0/24 IETF
            }
            if (first == 198 && (second == 18 || second == 19)) {
                return false;                                   // benchmarking
            }
            return true;
        }
        if (a instanceof Inet6Address) {
            if ((b[0] & 0xFE) == 0xFC) {
                return false;                                   // fc00::/7 unique local
            }
            boolean mapped = true;
            for (int i = 0; i < 10; i++) {
                mapped &= b[i] == 0;
            }
            if (mapped && (b[10] & 0xFF) == 0xFF && (b[11] & 0xFF) == 0xFF) {
                try {
                    return isPublic(InetAddress.getByAddress(new byte[]{b[12], b[13], b[14], b[15]}));
                } catch (java.net.UnknownHostException e) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    private static boolean isIpLiteral(String host) {
        return host.matches("[0-9.]+") || host.contains(":") || host.startsWith("[");
    }
}

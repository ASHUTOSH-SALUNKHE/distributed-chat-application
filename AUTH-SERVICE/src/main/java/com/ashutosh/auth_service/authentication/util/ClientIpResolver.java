package com.ashutosh.auth_service.authentication.util;

import jakarta.servlet.http.HttpServletRequest;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.regex.Pattern;

/**
 * Resolves and validates client IP addresses without performing DNS lookups.
 */
public final class ClientIpResolver {

    private static final Pattern IPV4_PATTERN = Pattern.compile(
            "^((25[0-5]|2[0-4]\\d|[01]?\\d\\d?)\\.){3}(25[0-5]|2[0-4]\\d|[01]?\\d\\d?)$"
    );

    private static final Pattern IPV6_CHARS_PATTERN = Pattern.compile(
            "^[0-9a-fA-F:]{2,39}$"
    );

    private ClientIpResolver() {
    }

    public static String resolve(HttpServletRequest request, boolean behindCloudflare) {
        if (behindCloudflare) {
            String cfIp = sanitizeIp(request.getHeader("CF-Connecting-IP"));
            if (cfIp != null) {
                return cfIp;
            }

            String xff = request.getHeader("X-Forwarded-For");
            if (xff != null && !xff.isBlank()) {
                String firstHop = xff.split(",")[0].trim();
                String sanitized = sanitizeIp(firstHop);
                if (sanitized != null) {
                    return sanitized;
                }
            }
        }

        String remoteAddr = sanitizeIp(request.getRemoteAddr());
        return remoteAddr != null ? remoteAddr : "unknown";
    }

    public static String sanitizeIp(String candidate) {
        if (candidate == null) {
            return null;
        }
        String trimmed = candidate.trim();
        if (trimmed.isEmpty() || trimmed.length() > 45) {
            return null;
        }

        // Strip optional IPv6 zone index (e.g. %eth0)
        int zoneIdx = trimmed.indexOf('%');
        String addressPart = zoneIdx > 0 ? trimmed.substring(0, zoneIdx) : trimmed;

        boolean looksLikeIp = IPV4_PATTERN.matcher(addressPart).matches()
                || (addressPart.indexOf(':') >= 0 && IPV6_CHARS_PATTERN.matcher(addressPart).matches());

        if (!looksLikeIp) {
            return null;
        }

        try {
            return InetAddress.getByName(addressPart).getHostAddress();
        } catch (UnknownHostException e) {
            return null;
        }
    }
}

package com.schoolhub.app;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/** Central allowlist for pages that may run inside the authenticated WebView. */
final class PortalUrlPolicy {
    private static final String PORTAL_HOST = "iu.cmcu.edu.vn";

    private PortalUrlPolicy() {}

    static boolean isPortalUrl(String value) {
        URI uri = parseHttps(value);
        return uri != null && PORTAL_HOST.equals(normalizeHost(uri));
    }

    static boolean isAuthenticatedPortalUrl(String value) {
        URI uri = parseHttps(value);
        if (uri == null || !PORTAL_HOST.equals(normalizeHost(uri))) return false;

        String path = uri.getPath() == null ? "" : uri.getPath().toLowerCase(Locale.ROOT);
        return path.startsWith("/congthongtin/") && !path.endsWith("/login.aspx");
    }

    static boolean isTrustedInternalUrl(String value) {
        URI uri = parseHttps(value);
        if (uri == null) return false;

        String host = normalizeHost(uri);
        return PORTAL_HOST.equals(host)
                || "login.microsoft.com".equals(host)
                || "login.microsoftonline.com".equals(host)
                || host.endsWith(".login.microsoftonline.com");
    }

    private static URI parseHttps(String value) {
        if (value == null) return null;
        try {
            URI uri = new URI(value);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null ? uri : null;
        } catch (URISyntaxException ignored) {
            return null;
        }
    }

    private static String normalizeHost(URI uri) {
        return uri.getHost().toLowerCase(Locale.ROOT);
    }
}

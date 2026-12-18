package id.rajarasa.pembeli;

import java.net.URL;
import java.util.Locale;

/**
 * Allowlist origin untuk bridge HTTP dan URL eksternal.
 * Bridge hanya boleh menghubungi server bot dan API menu Raja Rasa;
 * URL lain ditolak sebelum koneksi dibuat, supaya celah XSS di WebView
 * tidak bisa memakai bridge sebagai proxy ke alamat sembarang.
 */
final class BatasanUrl {
    private static final String[] HOST_HTTP = {
            "whatsapp-bot-xqzh.go.altare.global",
            "rajarasa-nota.vercel.app",
            "api.github.com",
    };

    private BatasanUrl() {}

    private static URL parseHttps(String url) {
        if (url == null) return null;
        try {
            URL u = new URL(url.trim());
            if (!"https".equalsIgnoreCase(u.getProtocol())) return null;
            if (u.getUserInfo() != null) return null;
            int port = u.getPort();
            if (port != -1 && port != 443) return null;
            if (u.getHost() == null || u.getHost().isEmpty()) return null;
            return u;
        } catch (Exception e) {
            return null;
        }
    }

    /** True hanya untuk https ke host bot / API menu (path apa pun). */
    static boolean httpDiizinkan(String url) {
        URL u = parseHttps(url);
        if (u == null) return false;
        String host = u.getHost().toLowerCase(Locale.US);
        for (String h : HOST_HTTP) if (h.equals(host)) return true;
        return false;
    }

    /** True hanya untuk origin server (tanpa path/query) yang diizinkan. */
    static boolean serverDiizinkan(String server) {
        if (!httpDiizinkan(server)) return false;
        URL u = parseHttps(server);
        String path = u.getPath();
        return (path == null || path.isEmpty() || "/".equals(path))
                && u.getQuery() == null && u.getRef() == null;
    }

    static String pesanTolakHttp() {
        return "URL ditolak: bridge hanya boleh ke "
                + "https://whatsapp-bot-xqzh.go.altare.global dan "
                + "https://rajarasa-nota.vercel.app, dan "
                + "https://api.github.com";
    }

    /**
     * URL yang boleh dibuka aplikasi eksternal: GitHub Releases, WhatsApp (wa.me,
     * whatsapp.com + subdomain) dan Google Maps (maps.google.com,
     * google.com/maps, www.google.com/maps), https saja.
     */
    static boolean openUrlDiizinkan(String url) {
        URL u = parseHttps(url);
        if (u == null) return false;
        String host = u.getHost().toLowerCase(Locale.US);
        if ("wa.me".equals(host) || "whatsapp.com".equals(host)
                || host.endsWith(".whatsapp.com")) return true;
        if ("maps.google.com".equals(host)) return true;
        // Download APK update dari GitHub Releases.
        if ("github.com".equals(host)) {
            String path = u.getPath() == null ? "" : u.getPath();
            return path.contains("/releases/download/") || path.contains("/releases/tag/");
        }
        if ("google.com".equals(host) || "www.google.com".equals(host)) {
            String path = u.getPath() == null ? "" : u.getPath();
            return path.equals("/maps") || path.startsWith("/maps/");
        }
        return false;
    }
}

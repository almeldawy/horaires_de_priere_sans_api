package io.github.almeldawy.prieres;

import android.content.Context;
import android.net.Uri;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Le site est rangé DANS l'application (dossier assets/site, copié par GitHub à chaque compilation).
 * Il est servi à l'adresse https://appassets.androidplatform.net/ : l'application n'a besoin
 * ni d'internet ni du site en ligne. Les polices sont aussi rangées dans l'application (assets/fonts).
 */
final class LocalSite {

    static final String HOST = "appassets.androidplatform.net";
    static final String START_URL = "https://" + HOST + "/index.html";

    private LocalSite() {}

    static boolean isLocal(Uri u) {
        return u != null && "https".equals(u.getScheme()) && HOST.equals(u.getHost());
    }

    static WebResourceResponse intercept(Context c, WebResourceRequest request) {
        if (!"GET".equalsIgnoreCase(request.getMethod())) return null;
        Uri u = request.getUrl();
        String host = u.getHost();
        if (host == null) return null;
        try {
            if (HOST.equals(host)) {
                String path = u.getPath() == null ? "" : u.getPath();
                while (path.startsWith("/")) path = path.substring(1);
                if (path.isEmpty() || path.endsWith("/")) path += "index.html";
                if (path.contains("..")) return notFound();
                return asset(c, "site/" + path, path);
            }
            if ("fonts.googleapis.com".equals(host)) {
                return asset(c, "fonts/fonts.css", "fonts.css");
            }
            if ("fonts.gstatic.com".equals(host)) {
                String name = u.getLastPathSegment();
                if (name == null || name.contains("..")) return null;
                return asset(c, "fonts/" + name, name);
            }
        } catch (Exception ignored) {
        }
        return null; // autres adresses : comportement normal
    }

    private static WebResourceResponse asset(Context c, String assetPath, String name) {
        try {
            InputStream in = c.getAssets().open(assetPath);
            Map<String, String> headers = new HashMap<>();
            headers.put("Cache-Control", "no-cache");
            headers.put("Access-Control-Allow-Origin", "*");
            String mime = mime(name);
            String enc = mime.startsWith("text/") || mime.contains("javascript") || mime.contains("json") ? "UTF-8" : null;
            return new WebResourceResponse(mime, enc, 200, "OK", headers, in);
        } catch (Exception e) {
            return notFound();
        }
    }

    private static WebResourceResponse notFound() {
        return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found", new HashMap<>(), null);
    }

    private static String mime(String name) {
        String n = name.toLowerCase();
        if (n.endsWith(".html")) return "text/html";
        if (n.endsWith(".js")) return "application/javascript";
        if (n.endsWith(".css")) return "text/css";
        if (n.endsWith(".json") || n.endsWith(".webmanifest")) return "application/json";
        if (n.endsWith(".mp3")) return "audio/mpeg";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".svg")) return "image/svg+xml";
        if (n.endsWith(".woff2")) return "font/woff2";
        if (n.endsWith(".woff")) return "font/woff";
        if (n.endsWith(".ttf")) return "font/ttf";
        return "application/octet-stream";
    }
}

// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.http;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * Localhost-only HTTP server. Every request needs a localhost Host header (DNS rebinding);
 * non-GET /api/* calls need header X-L2Studio: 1 (CSRF). GET handlers must never change state.
 * Everything else is served from the web dist folder.
 */
public final class WebServer {

    public interface Handler {
        void handle(Req req, Res res) throws Exception;
    }

    /** Thrown by handlers for a clean 4xx answer with a message for the UI. */
    public static final class ApiError extends RuntimeException {
        public final int status;

        public ApiError(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    private final Map<String, Handler> routes = new HashMap<>();
    private final Path webRoot;
    private HttpServer server;
    private int port;

    public WebServer(Path webRoot) {
        this.webRoot = webRoot;
    }

    public void route(String method, String path, Handler h) {
        routes.put(method + " " + path, h);
    }

    public int port() {
        return port;
    }

    public void start(int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 64);
        server.createContext("/", this::dispatch);
        server.setExecutor(Executors.newFixedThreadPool(Math.max(4, Runtime.getRuntime().availableProcessors())));
        server.start();
        this.port = server.getAddress().getPort();
    }

    public void stop() {
        if (server != null) server.stop(0);
    }

    private boolean hostOk(HttpExchange ex) {
        String host = ex.getRequestHeaders().getFirst("Host");
        if (host == null) return false;
        host = host.toLowerCase(Locale.ROOT);
        return host.equals("127.0.0.1:" + port) || host.equals("localhost:" + port);
    }

    private void dispatch(HttpExchange ex) {
        try (ex) {
            Res res = new Res(ex);
            try {
                if (!hostOk(ex)) {
                    res.error(403, "Bad host");
                    return;
                }
                String path = ex.getRequestURI().getRawPath();
                String method = ex.getRequestMethod().toUpperCase(Locale.ROOT);
                if (path.startsWith("/api/")) {
                    // state-changing calls need the custom header (forces CORS preflight → CSRF-safe);
                    // GETs are read-only by design, so <img src="/api/..."> works.
                    if (!method.equals("GET") && !"1".equals(ex.getRequestHeaders().getFirst("X-L2Studio"))) {
                        res.error(403, "Missing X-L2Studio header");
                        return;
                    }
                    String origin = ex.getRequestHeaders().getFirst("Origin");
                    if (origin != null && !origin.equals("http://127.0.0.1:" + port) && !origin.equals("http://localhost:" + port)) {
                        res.error(403, "Bad origin");
                        return;
                    }
                    Handler h = routes.get(method + " " + path);
                    if (h == null) {
                        res.error(404, "No route " + method + " " + path);
                        return;
                    }
                    h.handle(new Req(ex), res);
                } else if (method.equals("GET")) {
                    serveStatic(path, res);
                } else {
                    res.error(405, "Method not allowed");
                }
            } catch (ApiError e) {
                res.error(e.status, e.getMessage());
            } catch (Exception e) {
                e.printStackTrace();
                res.error(500, e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        } catch (Exception ignored) {
            // client went away
        }
    }

    private static final Map<String, String> MIME = Map.of(
            "html", "text/html; charset=utf-8", "js", "text/javascript; charset=utf-8",
            "css", "text/css; charset=utf-8", "svg", "image/svg+xml", "png", "image/png",
            "json", "application/json", "ico", "image/x-icon", "woff2", "font/woff2");

    private void serveStatic(String rawPath, Res res) throws IOException {
        String p = URLDecoder.decode(rawPath, StandardCharsets.UTF_8);
        if (p.equals("/") || p.isEmpty()) p = "/index.html";
        Path f = webRoot.resolve(p.substring(1)).normalize();
        if (!f.startsWith(webRoot) || !Files.isRegularFile(f)) {
            f = webRoot.resolve("index.html"); // SPA fallback
            if (!Files.isRegularFile(f)) {
                res.error(404, "UI not built: run build.ps1");
                return;
            }
        }
        String name = f.getFileName().toString();
        String ext = name.contains(".") ? name.substring(name.lastIndexOf('.') + 1) : "";
        res.header("Cache-Control", name.equals("index.html") ? "no-store" : "max-age=31536000, immutable");
        byte[] data = Files.readAllBytes(f);
        if (name.equals("index.html")) { // tells the interface which language to load
            data = new String(data, StandardCharsets.UTF_8).replaceFirst("<html lang=\"[^\"]*\"", "<html lang=\"" + l2studio.core.I18n.lang() + "\"").getBytes(StandardCharsets.UTF_8);
        }
        res.bytes(200, MIME.getOrDefault(ext, "application/octet-stream"), data);
    }

    public static final class Req {
        private final HttpExchange ex;
        private final Map<String, String> query = new LinkedHashMap<>();

        Req(HttpExchange ex) {
            this.ex = ex;
            String q = ex.getRequestURI().getRawQuery();
            if (q != null) {
                for (String kv : q.split("&")) {
                    if (kv.isEmpty()) continue;
                    int i = kv.indexOf('=');
                    String k = URLDecoder.decode(i < 0 ? kv : kv.substring(0, i), StandardCharsets.UTF_8);
                    String v = i < 0 ? "" : URLDecoder.decode(kv.substring(i + 1), StandardCharsets.UTF_8);
                    query.put(k, v);
                }
            }
        }

        public String q(String k) {
            String v = query.get(k);
            if (v == null || v.isEmpty()) throw new ApiError(400, "Missing parameter: " + k);
            return v;
        }

        public String q(String k, String def) {
            String v = query.get(k);
            return v == null || v.isEmpty() ? def : v;
        }

        public int qi(String k, int def) {
            String v = query.get(k);
            if (v == null || v.isEmpty()) return def;
            try {
                return Integer.parseInt(v);
            } catch (NumberFormatException e) {
                throw new ApiError(400, "Bad number: " + k);
            }
        }

        public byte[] body(int maxBytes) throws IOException {
            try (InputStream in = ex.getRequestBody()) {
                byte[] b = in.readNBytes(maxBytes + 1);
                if (b.length > maxBytes) throw new ApiError(413, "Body too large");
                return b;
            }
        }

        public Map<String, Object> jsonBody() throws IOException {
            return Json.parseObject(new String(body(4 << 20), StandardCharsets.UTF_8));
        }
    }

    public static final class Res {
        private final HttpExchange ex;
        private boolean sent;

        Res(HttpExchange ex) {
            this.ex = ex;
        }

        public void header(String k, String v) {
            ex.getResponseHeaders().set(k, v);
        }

        public void bytes(int status, String type, byte[] data) throws IOException {
            if (sent) return;
            sent = true;
            ex.getResponseHeaders().set("Content-Type", type);
            ex.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            ex.sendResponseHeaders(status, data.length == 0 ? -1 : data.length);
            if (data.length > 0) {
                try (OutputStream os = ex.getResponseBody()) {
                    os.write(data);
                }
            }
        }

        public void json(Object o) throws IOException {
            header("Cache-Control", "no-store");
            bytes(200, "application/json; charset=utf-8", Json.write(o).getBytes(StandardCharsets.UTF_8));
        }

        public void png(byte[] data, boolean cacheable) throws IOException {
            header("Cache-Control", cacheable ? "max-age=3600" : "no-store");
            bytes(200, "image/png", data);
        }

        public void error(int status, String msg) {
            try {
                bytes(status, "application/json; charset=utf-8",
                        Json.write(Map.of("error", msg == null ? "error" : msg)).getBytes(StandardCharsets.UTF_8));
            } catch (IOException ignored) {
            }
        }
    }
}

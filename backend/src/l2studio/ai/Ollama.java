// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.ai;

import static l2studio.core.I18n.tr;

import l2studio.http.Json;
import l2studio.http.WebServer.ApiError;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Client of the Ollama service on this PC. The address is fixed to loopback and models that Ollama would run in its
 * cloud are left out, so nothing the assistant reads leaves the computer.
 */
public final class Ollama {
    public static final String LOCAL = "http://127.0.0.1:11434";

    public record Model(String name, long bytes, String params, boolean tools) {
    }

    /** One tool call of the model. */
    public record Call(String name, Map<String, Object> args) {
    }

    public record Reply(String text, List<Call> calls, boolean stopped) {
    }

    private final String base;
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(Duration.ofSeconds(2)).build();

    public Ollama(String base) {
        String host = URI.create(base).getHost();
        if (!"127.0.0.1".equals(host)) throw new IllegalArgumentException("local address only: " + base);
        this.base = base;
    }

    /** Version of the running service, null when it does not answer. */
    public String version() {
        try {
            return String.valueOf(get("/api/version").get("version"));
        } catch (IOException e) {
            return null;
        }
    }

    public List<Model> models() throws IOException {
        List<Model> out = new ArrayList<>();
        if (!(get("/api/tags").get("models") instanceof List<?> l)) return out;
        for (Object o : l) {
            if (!(o instanceof Map<?, ?> m)) continue;
            String name = String.valueOf(m.get("name"));
            if (m.get("remote_host") != null || m.get("remote_model") != null || name.endsWith("-cloud") || name.endsWith(":cloud")) continue;
            boolean chat = !(m.get("capabilities") instanceof List<?> c) || c.contains("completion");
            if (!chat) continue;
            boolean tools = m.get("capabilities") instanceof List<?> c && c.contains("tools");
            String params = m.get("details") instanceof Map<?, ?> d && d.get("parameter_size") != null ? d.get("parameter_size").toString() : "";
            out.add(new Model(name, m.get("size") instanceof Number n ? n.longValue() : 0, params, tools));
        }
        return out;
    }

    /** Names of the models that are in memory now. */
    public List<String> loaded() throws IOException {
        List<String> out = new ArrayList<>();
        if (get("/api/ps").get("models") instanceof List<?> l) for (Object o : l) if (o instanceof Map<?, ?> m) out.add(String.valueOf(m.get("name")));
        return out;
    }

    /** Frees the memory (and the video memory, which the game client needs too). */
    public void unload(String model) throws IOException {
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("model", model);
        b.put("keep_alive", 0);
        post("/api/generate", b).close();
    }

    /** Streams one answer: {@code onText} gets the whole text so far. Stops as soon as {@code stop} says so. */
    public Reply chat(String model, List<Map<String, Object>> messages, List<Map<String, Object>> tools, int ctx, int maxTokens,
                      Consumer<String> onText, BooleanSupplier stop) throws IOException {
        Map<String, Object> opt = new LinkedHashMap<>();
        opt.put("num_ctx", ctx);
        opt.put("num_predict", maxTokens);
        opt.put("temperature", 0); // facts, not fantasy; the same question gives the same answer
        opt.put("seed", 1);
        Map<String, Object> b = new LinkedHashMap<>();
        b.put("model", model);
        b.put("messages", messages);
        if (!tools.isEmpty()) b.put("tools", tools);
        b.put("stream", true);
        b.put("keep_alive", "10m");
        b.put("options", opt);
        StringBuilder text = new StringBuilder();
        List<Call> calls = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(post("/api/chat", b), StandardCharsets.UTF_8))) {
            String line;
            while ((line = r.readLine()) != null) {
                if (stop.getAsBoolean()) return new Reply(text.toString(), List.of(), true);
                if (line.isBlank()) continue;
                Map<String, Object> m = Json.parseObject(line);
                if (m.get("error") != null) throw new ApiError(502, "Ollama: " + m.get("error"));
                if (m.get("message") instanceof Map<?, ?> msg) {
                    if (msg.get("content") instanceof String c && !c.isEmpty()) {
                        text.append(c);
                        onText.accept(text.toString());
                    }
                    if (msg.get("tool_calls") instanceof List<?> l) for (Object o : l) {
                        if (o instanceof Map<?, ?> t && t.get("function") instanceof Map<?, ?> f) calls.add(call(f));
                    }
                }
                if (Boolean.TRUE.equals(m.get("done"))) break;
            }
        }
        return new Reply(text.toString(), calls, false);
    }

    static Call call(Map<?, ?> f) {
        Map<String, Object> args = new LinkedHashMap<>();
        Object a = f.get("arguments") != null ? f.get("arguments") : f.get("parameters");
        if (a instanceof String s && s.strip().startsWith("{")) a = Json.parse(s);
        if (a instanceof Map<?, ?> m) for (Map.Entry<?, ?> e : m.entrySet()) args.put(String.valueOf(e.getKey()), e.getValue());
        return new Call(String.valueOf(f.get("name")), args);
    }

    private Map<String, Object> get(String path) throws IOException {
        HttpRequest q = HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofSeconds(5)).GET().build();
        try (InputStream in = send(q)) {
            return Json.parseObject(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        }
    }

    private InputStream post(String path, Map<String, Object> body) throws IOException {
        // the first answer waits until the model is read from the disk
        return send(HttpRequest.newBuilder(URI.create(base + path)).timeout(Duration.ofMinutes(5)).header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(Json.write(body), StandardCharsets.UTF_8)).build());
    }

    private InputStream send(HttpRequest q) throws IOException {
        try {
            HttpResponse<InputStream> r = http.send(q, HttpResponse.BodyHandlers.ofInputStream());
            if (r.statusCode() == 200) return r.body();
            try (InputStream in = r.body()) {
                String t = new String(in.readNBytes(2000), StandardCharsets.UTF_8);
                throw new ApiError(502, "Ollama: " + (t.isBlank() ? "HTTP " + r.statusCode() : t));
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("interrupted", e);
        }
    }

    // ------------------------------------------------------------ the program

    /** ollama.exe of this PC, null when it is not installed. */
    public static Path exe() {
        List<Path> dirs = new ArrayList<>();
        String local = System.getenv("LOCALAPPDATA"), pf = System.getenv("ProgramFiles"), path = System.getenv("PATH");
        if (local != null) dirs.add(Path.of(local, "Programs", "Ollama"));
        if (pf != null) dirs.add(Path.of(pf, "Ollama"));
        if (path != null) for (String d : path.split(";")) {
            try {
                if (!d.isBlank()) dirs.add(Path.of(d.strip().replace("\"", "")));
            } catch (java.nio.file.InvalidPathException e) {
                // a broken entry of PATH
            }
        }
        for (Path d : dirs) if (Files.isRegularFile(d.resolve("ollama.exe"))) return d.resolve("ollama.exe");
        return null;
    }

    /** Starts "ollama serve" without a window and waits until it answers. It stays running when the studio is closed. */
    public String start(Path log) throws IOException, InterruptedException {
        String v = version();
        if (v != null) return v;
        Path exe = exe();
        if (exe == null) throw new ApiError(404, tr("Ollama не установлена на этом ПК"));
        Files.createDirectories(log.getParent());
        ProcessBuilder pb = new ProcessBuilder(exe.toString(), "serve");
        pb.environment().put("OLLAMA_HOST", base.substring("http://".length()));
        pb.redirectErrorStream(true).redirectOutput(log.toFile());
        Process p = pb.start();
        for (int i = 0; i < 60; i++) {
            Thread.sleep(500);
            v = version();
            if (v != null) return v;
            if (!p.isAlive()) break;
        }
        throw new ApiError(500, tr("Ollama не запустилась, подробности в файле {0}", log));
    }
}

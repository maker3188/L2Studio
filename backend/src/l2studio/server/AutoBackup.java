// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.server;

import static l2studio.core.I18n.tr;

import l2studio.http.Json;
import l2studio.http.WebServer.ApiError;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * automatic database copies while the studio runs. Only files labelled "-auto.sql" are ever rotated away;
 * hand-made copies and the safety copies made before a restore are never touched.
 */
public final class AutoBackup {
    static final String TAG = "-auto.sql";
    private static final long MIN_FREE = 1L << 30;

    private final DbCtl db;
    private final Path dataDir;
    private final Path settings;
    private volatile boolean enabled = true;
    private volatile int intervalHours = 6;
    private volatile int keep = 20;
    private volatile String lastError = "";
    private volatile long lastTry;
    private volatile boolean running;

    public AutoBackup(DbCtl db, Path dataDir) {
        this.db = db;
        this.dataDir = dataDir;
        this.settings = dataDir.resolve("auto-backup.json");
        load();
    }

    private void load() {
        try {
            if (!Files.isRegularFile(settings)) return;
            Map<String, Object> m = Json.parseObject(Files.readString(settings, StandardCharsets.UTF_8));
            if (m.get("enabled") instanceof Boolean b) enabled = b;
            if (m.get("intervalHours") instanceof Number n) intervalHours = clamp(n.intValue(), 1, 168);
            if (m.get("keep") instanceof Number n) keep = clamp(n.intValue(), 1, 200);
        } catch (IOException | RuntimeException e) {
            lastError = tr("Не прочитаны настройки автокопий, действуют стандартные: {0}", e.getMessage());
        }
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    /** Starts the background check (every minute; the first one 30 s after start). */
    public void start() {
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(30_000);
                while (true) {
                    tick();
                    Thread.sleep(60_000);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "auto-backup");
        t.setDaemon(true);
        t.start();
    }

    private List<Map<String, Object>> autoFiles() throws IOException {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> b : db.backups()) if (String.valueOf(b.get("file")).endsWith(TAG)) out.add(b); // newest first
        return out;
    }

    /** One pass: make a copy if the newest automatic one is older than the interval, then rotate. */
    public synchronized void tick() {
        if (!enabled || running || !db.dbUp()) return;
        try {
            List<Map<String, Object>> files = autoFiles();
            long newest = files.isEmpty() ? 0 : ((Number) files.get(0).get("mtime")).longValue();
            long now = System.currentTimeMillis();
            if (now - newest < intervalHours * 3_600_000L || now - lastTry < 10 * 60_000L) return;
            lastTry = now;
            running = true;
            long free = Files.getFileStore(dataDir).getUsableSpace();
            long last = files.isEmpty() ? 0 : ((Number) files.get(0).get("size")).longValue();
            if (free < MIN_FREE || free < last * 3) {
                lastError = tr("Мало места на диске ({0} МБ свободно) — автокопия пропущена", free / (1 << 20));
                return;
            }
            db.backup("auto");
            lastError = "";
            rotate();
        } catch (Exception e) {
            lastError = e instanceof ApiError ? e.getMessage() : String.valueOf(e);
        } finally {
            running = false;
        }
    }

    /** Deletes the oldest automatic copies beyond the keep limit (nothing else). */
    public void rotate() throws IOException {
        List<Map<String, Object>> files = autoFiles();
        for (int i = keep; i < files.size(); i++) {
            String f = String.valueOf(files.get(i).get("file"));
            if (!f.endsWith(TAG) || f.contains("/") || f.contains("\\")) continue;
            Files.deleteIfExists(dataDir.resolve("db-backups").resolve(f));
        }
    }

    public synchronized Map<String, Object> set(Map<String, Object> body) throws IOException {
        if (body.get("enabled") instanceof Boolean b) enabled = b;
        if (body.get("intervalHours") instanceof Number n) intervalHours = clamp(n.intValue(), 1, 168);
        if (body.get("keep") instanceof Number n) keep = clamp(n.intValue(), 1, 200);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("enabled", enabled);
        m.put("intervalHours", intervalHours);
        m.put("keep", keep);
        Files.createDirectories(dataDir);
        Files.writeString(settings, Json.write(m), StandardCharsets.UTF_8);
        lastTry = 0;
        return status();
    }

    public Map<String, Object> status() throws IOException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("enabled", enabled);
        m.put("intervalHours", intervalHours);
        m.put("keep", keep);
        List<Map<String, Object>> files = autoFiles();
        long total = 0;
        for (Map<String, Object> f : files) total += ((Number) f.get("size")).longValue();
        m.put("count", files.size());
        m.put("totalBytes", total);
        m.put("last", files.isEmpty() ? null : files.get(0));
        m.put("nextAt", files.isEmpty() ? null : ((Number) files.get(0).get("mtime")).longValue() + intervalHours * 3_600_000L);
        m.put("lastError", lastError);
        m.put("running", running);
        m.put("dbUp", db.dbUp());
        m.put("freeBytes", Files.getFileStore(dataDir).getUsableSpace());
        return m;
    }
}

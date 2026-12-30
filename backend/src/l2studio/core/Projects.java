// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.core;

import static l2studio.core.I18n.tr;

import l2studio.http.Json;
import l2studio.http.WebServer.ApiError;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The studio is separate from any server and client; a "project" is one server + one client pair it works with.
 * Every project has its own settings, journal, backups, database copies and caches, so an undo in one project can
 * never touch another one. The list lives in {@code data/projects.json}. The project that existed before projects
 * did (id "main") keeps its files where they always were (the data folder itself), so nothing is moved or rewritten.
 */
public final class Projects {
    public static final String MAIN = "main";

    public record Project(String id, String name, String dir) {
    }

    private final Path dataRoot;
    private final Path cacheRoot;
    private final Path file;
    private final List<Project> list = new ArrayList<>();
    private String active = MAIN;

    private Projects(Path dataRoot, Path cacheRoot) {
        this.dataRoot = dataRoot.toAbsolutePath().normalize();
        this.cacheRoot = cacheRoot.toAbsolutePath().normalize();
        this.file = this.dataRoot.resolve("projects.json");
    }

    /** Opens the list; the first time ever it is created with the one existing project. */
    public static Projects open(Path dataRoot, Path cacheRoot) throws IOException {
        Projects p = new Projects(dataRoot, cacheRoot);
        Files.createDirectories(p.dataRoot);
        if (Files.isRegularFile(p.file)) {
            p.read();
        } else {
            p.list.add(new Project(MAIN, tr("Основной проект"), ""));
            p.active = MAIN;
            p.save();
        }
        return p;
    }

    @SuppressWarnings("unchecked")
    private void read() throws IOException {
        Map<String, Object> m = Json.parseObject(Files.readString(file, StandardCharsets.UTF_8));
        list.clear();
        if (m.get("projects") instanceof List<?> l) {
            for (Object o : l) {
                if (!(o instanceof Map<?, ?> pm)) continue;
                Map<String, Object> e = (Map<String, Object>) pm;
                String id = String.valueOf(e.getOrDefault("id", ""));
                String name = String.valueOf(e.getOrDefault("name", id));
                String dir = String.valueOf(e.getOrDefault("dir", ""));
                if (!validId(id) || !validDir(id, dir) || byId(id) != null) continue;
                list.add(new Project(id, name.isBlank() ? id : name, dir));
            }
        }
        if (list.isEmpty()) list.add(new Project(MAIN, tr("Основной проект"), ""));
        active = m.get("active") instanceof String s && byId(s) != null ? s : list.get(0).id();
    }

    private static boolean validId(String id) {
        return id.matches("[a-z][a-z0-9]{0,15}");
    }

    /** The only places a project may keep files: the data folder itself (legacy "main") or projects/<its id>. */
    private static boolean validDir(String id, String dir) {
        return dir.isEmpty() ? id.equals(MAIN) : dir.equals("projects/" + id);
    }

    private synchronized void save() throws IOException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("active", active);
        List<Object> l = new ArrayList<>();
        for (Project p : list) {
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("id", p.id());
            e.put("name", p.name());
            e.put("dir", p.dir());
            l.add(e);
        }
        m.put("projects", l);
        Path tmp = file.resolveSibling("projects.json.tmp");
        Files.writeString(tmp, Json.write(m), StandardCharsets.UTF_8);
        Fs.replace(tmp, file);
    }

    private Project byId(String id) {
        for (Project p : list) if (p.id().equals(id)) return p;
        return null;
    }

    public synchronized Project active() {
        return byId(active);
    }

    public synchronized List<Project> all() {
        return List.copyOf(list);
    }

    /** Settings, journal, backups, logs and database copies of the project. */
    public Path dirOf(Project p) {
        return p.dir().isEmpty() ? dataRoot : dataRoot.resolve(p.dir());
    }

    /** Indexes and thumbnails of the project (rebuilt from its client and server any time). */
    public Path cacheOf(Project p) {
        return p.dir().isEmpty() ? cacheRoot : cacheRoot.resolve(p.dir());
    }

    public synchronized Project create(String name, int port) throws IOException {
        return create(name, port, Map.of());
    }

    /**
     * {@code initial}: settings the project starts with (chosen server and client, the computer-level paths of the open
     * project). Its sandbox folder is always its own, never shared with another project.
     */
    public synchronized Project create(String name, int port, Map<String, String> initial) throws IOException {
        String n = cleanName(name);
        for (Project p : list) if (p.name().equalsIgnoreCase(n)) throw new ApiError(409, tr("Проект с таким именем уже есть"));
        int k = 2;
        while (byId("p" + k) != null || Files.exists(dataRoot.resolve("projects").resolve("p" + k))) k++;
        Project p = new Project("p" + k, n, "projects/p" + k);
        Path dir = dirOf(p);
        Files.createDirectories(dir);
        // a new project starts empty: no silent auto-fill (it would find and pick the same server as the others);
        // the service port stays the same, because the open window reloads itself on that address
        Map<String, Object> cfg = new LinkedHashMap<>();
        cfg.put("port", port);
        cfg.put("autoDetect", false);
        for (Map.Entry<String, String> e : initial.entrySet()) if (Config.PATHS.contains(e.getKey()) && !e.getKey().equals("sandboxDir")) cfg.put(e.getKey(), e.getValue());
        cfg.put("sandboxDir", dir.resolve("sandbox").toString());
        Files.writeString(dir.resolve("config.json"), Json.write(cfg), StandardCharsets.UTF_8);
        list.add(p);
        save();
        return p;
    }

    public synchronized void rename(String id, String name) throws IOException {
        Project p = require(id);
        String n = cleanName(name);
        for (Project o : list) if (!o.id().equals(id) && o.name().equalsIgnoreCase(n)) throw new ApiError(409, tr("Проект с таким именем уже есть"));
        list.set(list.indexOf(p), new Project(p.id(), n, p.dir()));
        save();
    }

    /** Takes the project off the list. Its folder (journal, backups, database copies) is left on disk. */
    public synchronized Path remove(String id) throws IOException {
        Project p = require(id);
        if (p.id().equals(active)) throw new ApiError(409, tr("Нельзя убрать открытый проект — сначала переключитесь на другой"));
        if (list.size() < 2) throw new ApiError(409, tr("Это единственный проект"));
        list.remove(p);
        save();
        return dirOf(p);
    }

    public synchronized Project setActive(String id) throws IOException {
        Project p = require(id);
        active = p.id();
        save();
        return p;
    }

    private Project require(String id) {
        Project p = byId(id == null ? "" : id);
        if (p == null) throw new ApiError(404, tr("Нет такого проекта"));
        return p;
    }

    private static String cleanName(String name) {
        String n = name == null ? "" : name.strip().replaceAll("\\s+", " ");
        if (n.isEmpty()) throw new ApiError(400, tr("Введите имя проекта"));
        if (n.length() > 60) throw new ApiError(400, tr("Имя длиннее 60 символов"));
        return n;
    }

    /** For the UI: every project with the server and client folders from its own settings (read-only). */
    @SuppressWarnings("unchecked")
    public synchronized Map<String, Object> describe() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("active", active);
        List<Object> l = new ArrayList<>();
        for (Project p : list) {
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("id", p.id());
            e.put("name", p.name());
            e.put("dir", dirOf(p).toString());
            String server = "";
            String client = "";
            Path cfg = dirOf(p).resolve("config.json");
            if (Files.isRegularFile(cfg)) {
                try {
                    Map<String, Object> m = Json.parseObject(Files.readString(cfg, StandardCharsets.UTF_8));
                    server = String.valueOf(m.getOrDefault("serverDir", ""));
                    client = String.valueOf(m.getOrDefault("clientDir", ""));
                } catch (IOException | RuntimeException ignored) {
                    // unreadable settings: shown as not set
                }
            }
            e.put("serverDir", server);
            e.put("clientDir", client);
            e.put("active", p.id().equals(active));
            l.add(e);
        }
        out.put("projects", l);
        return out;
    }
}

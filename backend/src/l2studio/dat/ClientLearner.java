// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.dat;

import static l2studio.core.I18n.tr;

import l2studio.core.Config;
import l2studio.core.History;
import l2studio.http.Json;
import l2studio.http.WebServer.ApiError;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/**
 * Studies the client: which chronicle it is, which .dat files are built differently from the standard ones, and how.
 * The work itself is done by the bridge (command "learn"); here is everything around it: the first copies of the files
 * to compare with, accepted structures, and watching the client folder while an add-on is being installed.
 *
 * data/learn/report.json  the last result
 * data/learn/found/*.xml  structures found and not accepted yet
 * data/learn/base/*.dat   the files as they were when the studio first saw the client
 * data/structures/*.xml   accepted structures: every table of the studio is read and written with them
 */
public final class ClientLearner {
    private static final Set<String> PACKAGES = Set.of("utx", "ukx", "usx", "uax", "unr", "ugx", "u", "xdat", "ini", "int", "dll", "htm", "html", "bik", "webm");
    private static final int MAX_EVENTS = 200;

    private final Config config;
    private final DatStore dat;
    private final History history;
    private final Path dir, found, base;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "client-learner");
        t.setDaemon(true);
        return t;
    });

    private volatile boolean running;
    private volatile Map<String, Object> progress = Map.of();
    private volatile String error;
    private Map<String, Object> report = new LinkedHashMap<>();
    private final List<Map<String, Object>> events = new ArrayList<>();
    private boolean watch;
    private String cleanDir = "";
    private String studied = "";                                  // client folder the report is about
    private Map<String, String> seen = new HashMap<>();           // .dat → size_mtime
    private Map<String, String> packs = new HashMap<>();          // other files of the client
    private final Map<String, String> settling = new HashMap<>(); // changed, waiting until the copying is over
    private int tick;
    private String tried = "";                                    // client the first study was started for by the studio itself

    public ClientLearner(Config config, DatStore dat, History history) {
        this.config = config;
        this.dat = dat;
        this.history = history;
        this.dir = history.dir().resolve("learn");
        this.found = dir.resolve("found");
        this.base = dir.resolve("base");
        load();
        worker.scheduleWithFixedDelay(this::look, 3, 2, TimeUnit.SECONDS);
    }

    private Path system() {
        return config.clientDir().resolve("system");
    }

    // ---------------------------------------------------------------- state

    private void load() {
        try {
            Path r = dir.resolve("report.json");
            if (Files.isRegularFile(r)) report = new LinkedHashMap<>(Json.parseObject(Files.readString(r, StandardCharsets.UTF_8)));
            Path s = dir.resolve("state.json");
            if (!Files.isRegularFile(s)) return;
            Map<String, Object> m = Json.parseObject(Files.readString(s, StandardCharsets.UTF_8));
            watch = Boolean.TRUE.equals(m.get("watch"));
            if (m.get("cleanDir") instanceof String c) cleanDir = c;
            if (m.get("client") instanceof String c) studied = c;
            if (m.get("seen") instanceof Map<?, ?> x) x.forEach((k, v) -> seen.put(String.valueOf(k), String.valueOf(v)));
            if (m.get("packs") instanceof Map<?, ?> x) x.forEach((k, v) -> packs.put(String.valueOf(k), String.valueOf(v)));
            if (m.get("events") instanceof List<?> l) for (Object o : l) if (o instanceof Map<?, ?> e) events.add(map(e));
        } catch (IOException | RuntimeException e) {
            error = e.getMessage();
        }
    }

    private static Map<String, Object> map(Map<?, ?> m) {
        Map<String, Object> out = new LinkedHashMap<>();
        m.forEach((k, v) -> out.put(String.valueOf(k), v));
        return out;
    }

    private synchronized void store() {
        try {
            Files.createDirectories(dir);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("client", studied);
            m.put("watch", watch);
            m.put("cleanDir", cleanDir);
            m.put("seen", seen);
            m.put("packs", packs);
            m.put("events", events);
            write(dir.resolve("state.json"), Json.write(m));
            write(dir.resolve("report.json"), Json.write(report));
        } catch (IOException e) {
            error = e.getMessage();
        }
    }

    private static void write(Path f, String text) throws IOException {
        Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
        Files.writeString(tmp, text, StandardCharsets.UTF_8);
        l2studio.core.Fs.replace(tmp, f);
    }

    public synchronized Map<String, Object> status(boolean full) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("problem", config.clientProblem() != null ? config.clientProblem() : dat.bridge().problem());
        m.put("running", running);
        m.put("progress", progress);
        m.put("error", error);
        m.put("watch", watch);
        m.put("cleanDir", cleanDir);
        m.put("chronicle", config.chronicle());
        m.put("chronicleFixed", config.chronicleFixed());
        boolean mine = studied.equals(config.clientDir().toString());
        m.put("studied", mine && report.get("files") != null);
        m.put("at", report.get("at"));
        m.put("events", events);
        if (!mine) return m;
        m.put("voted", report.get("voted"));
        m.put("asked", report.get("asked"));
        m.put("votes", report.get("votes"));
        if (full) {
            List<Object> out = new ArrayList<>();
            for (Map<String, Object> f : files()) {
                Map<String, Object> x = new LinkedHashMap<>(f);
                x.put("accepted", dat.hasLearned(String.valueOf(f.get("file"))));
                out.add(x);
            }
            m.put("files", out);
        }
        return m;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> files() {
        return report.get("files") instanceof List<?> l ? (List<Map<String, Object>>) (List<?>) l : List.of();
    }

    private Map<String, Object> entry(String file) {
        for (Map<String, Object> f : files()) if (file.equalsIgnoreCase(String.valueOf(f.get("file")))) return f;
        throw new ApiError(404, tr("Файл {0} ещё не изучен", file));
    }

    // ---------------------------------------------------------------- studying

    public Map<String, Object> start() {
        String p = config.clientProblem() != null ? config.clientProblem() : dat.bridge().problem();
        if (p != null) throw new ApiError(503, p);
        synchronized (this) {
            if (running) throw new ApiError(409, tr("Клиент уже изучается"));
            running = true;
            error = null;
            progress = Map.of("stage", "read", "done", 0, "of", 0);
        }
        worker.execute(() -> guarded(this::studyAll));
        return status(false);
    }

    public Map<String, Object> stop() {
        dat.bridge().stop();
        return status(false);
    }

    private interface Work {
        void run() throws Exception;
    }

    private void guarded(Work w) {
        try {
            w.run();
        } catch (Exception e) {
            error = e.getMessage() == null ? e.toString() : e.getMessage();
        } finally {
            running = false;
            progress = Map.of();
            store();
        }
    }

    /** Another client in the settings: what was learned about the previous one is put aside, not lost and not used. */
    private void sameClient() throws IOException {
        String client = config.clientDir().toString();
        if (client.equals(studied) || config.clientProblem() != null) return;
        if (!studied.isEmpty()) {
            putAside(dat.bridge().structures);
            putAside(dir);
            History.version++;
        }
        synchronized (this) {
            studied = client;
            report = new LinkedHashMap<>();
            events.clear();
            seen.clear();
            packs.clear();
        }
        store();
    }

    private void studyAll() throws Exception {
        sameClient();
        Files.createDirectories(found);
        Map<String, Object> r = learn(system(), config.chronicleFixed() ? config.chronicle() : "?");
        String voted = String.valueOf(r.get("voted"));
        if (!config.chronicleFixed() && r.get("votes") instanceof Map<?, ?> v && v.get(voted) instanceof Number n && n.intValue() >= 5) config.learnedChronicle(voted);
        synchronized (this) {
            keepFields(r);
            r.put("at", LocalDateTime.now().withNano(0).toString());
            report = r;
            seen = stamps();
            packs = packages();
        }
        acceptSure();
        keepBase();
        History.version++;
    }

    private Map<String, Object> learn(Path what, String chronicle) throws Exception {
        Path ref = !cleanDir.isEmpty() && Files.isDirectory(Path.of(cleanDir).resolve("system")) ? Path.of(cleanDir).resolve("system") : Files.isDirectory(base) ? base : null;
        List<String> args = new ArrayList<>(List.of("learn", chronicle, what.toString(), found.toString()));
        if (ref != null) args.add(ref.toString());
        dat.bridge().run(true, line -> {
            if (!line.startsWith("{\"stage\"")) return;
            try {
                progress = Json.parseObject(line);
            } catch (RuntimeException ignored) {
                // a cut line
            }
        }, args.toArray(new String[0]));
        return new LinkedHashMap<>(Json.parseObject(Files.readString(found.resolve("report.json"), StandardCharsets.UTF_8)));
    }

    private static void putAside(Path d) throws IOException {
        if (!Files.isDirectory(d)) return;
        Files.move(d, d.resolveSibling(d.getFileName() + "-" + System.currentTimeMillis()));
    }

    /** A structure accepted earlier is not worked out again: what was said about its fields stays. */
    private void keepFields(Map<String, Object> r) {
        if (!(r.get("files") instanceof List<?> l)) return;
        for (Object o : l) {
            if (!(o instanceof Map<?, ?> f) || !"accepted".equals(f.get("status"))) continue;
            @SuppressWarnings("unchecked") Map<String, Object> now = (Map<String, Object>) f;
            for (Map<String, Object> old : files()) {
                if (!String.valueOf(old.get("file")).equalsIgnoreCase(String.valueOf(now.get("file")))) continue;
                Map<String, Object> size = new LinkedHashMap<>(now);
                now.putAll(old);
                for (String k : List.of("size", "modified", "ms")) now.put(k, size.get(k));
                if ("known".equals(now.get("status"))) now.put("status", "accepted");
            }
        }
    }

    /** What is certain is used at once; everything else waits for the user. */
    private void acceptSure() throws IOException {
        for (Map<String, Object> f : files()) {
            if (sure(f) && !dat.hasLearned(String.valueOf(f.get("file")))) accept0(String.valueOf(f.get("file")));
        }
    }

    private static boolean sure(Map<String, Object> f) {
        return Set.of("other", "learned").contains(String.valueOf(f.get("status"))) && "high".equals(f.get("confidence"))
                && Set.of("same", "equal").contains(String.valueOf(f.get("verified")));
    }

    private void accept0(String file) throws IOException {
        Path x = found.resolve(file.toLowerCase(Locale.ROOT) + ".xml");
        if (!Files.isRegularFile(x)) throw new ApiError(404, tr("Для {0} нет найденной структуры", file));
        Path to = dat.learnedFile(file);
        Files.createDirectories(to.getParent());
        Files.copy(x, to, StandardCopyOption.REPLACE_EXISTING);
        History.version++;
    }

    public Map<String, Object> accept(String file) throws IOException {
        Map<String, Object> f = entry(file);
        if (!Set.of("same", "equal").contains(String.valueOf(f.get("verified")))) throw new ApiError(422, tr("Структура {0} не прошла проверку обратной сборкой: использовать её нельзя", file));
        accept0(file);
        return status(true);
    }

    public Map<String, Object> revoke(String file) throws IOException {
        entry(file);
        Files.deleteIfExists(dat.learnedFile(file));
        History.version++;
        return status(true);
    }

    /** Gives a new field a readable name, in the found structure and in the accepted one. */
    public synchronized Map<String, Object> rename(String file, String field, String name) throws IOException {
        Map<String, Object> f = entry(file);
        String to = name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
        if (!to.matches("[a-z][a-z0-9_]{0,39}")) throw new ApiError(400, tr("Имя поля: латинские буквы, цифры и _, начинается с буквы"));
        Map<String, Object> hit = null;
        if (f.get("fields") instanceof List<?> l) {
            for (Object o : l) {
                @SuppressWarnings("unchecked") Map<String, Object> x = (Map<String, Object>) o;
                if (to.equals(x.get("name"))) throw new ApiError(409, tr("Поле {0} уже есть", to));
                if (field.equals(x.get("name"))) hit = x;
            }
        }
        if (hit == null || !"new".equals(hit.get("origin"))) throw new ApiError(422, tr("Переименовать можно только новое поле"));
        for (Path x : List.of(found.resolve(file.toLowerCase(Locale.ROOT) + ".xml"), dat.learnedFile(file))) {
            if (!Files.isRegularFile(x)) continue;
            String s = Files.readString(x, StandardCharsets.UTF_8);
            if (s.contains("name=\"" + to + "\"")) throw new ApiError(409, tr("Поле {0} уже есть", to));
            Files.writeString(x, s.replace("name=\"" + field + "\"", "name=\"" + to + "\"").replace("size=\"#" + field + "\"", "size=\"#" + to + "\""), StandardCharsets.UTF_8);
        }
        hit.put("name", to);
        History.version++;
        store();
        return status(true);
    }

    public Map<String, Object> structure(String file) throws IOException {
        entry(file);
        Path x = dat.hasLearned(file) ? dat.learnedFile(file) : found.resolve(file.toLowerCase(Locale.ROOT) + ".xml");
        return Map.of("file", file, "xml", Files.isRegularFile(x) ? Files.readString(x, StandardCharsets.UTF_8) : "");
    }

    public List<Object> chronicles() throws Exception {
        List<Object> out = new ArrayList<>();
        if (dat.bridge().run("chronicles").get("chronicles") instanceof List<?> l) out.addAll(l);
        return out;
    }

    public Map<String, Object> chronicle(String name) throws Exception {
        if (!name.isEmpty() && !chronicles().contains(name)) throw new ApiError(400, tr("Нет такой хроники: {0}", name));
        config.fixChronicle(name);
        History.version++;
        return status(false);
    }

    // ---------------------------------------------------------------- the copies to compare with

    private void keepBase() throws IOException {
        if (Files.isDirectory(base)) return;
        copyBase();
    }

    private void copyBase() throws IOException {
        Path tmp = dir.resolve("base.tmp");
        deleteFlat(tmp);
        Files.createDirectories(tmp);
        for (Path p : dats()) Files.copy(p, tmp.resolve(p.getFileName()), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
        deleteFlat(base);
        Files.move(tmp, base);
    }

    private static void deleteFlat(Path d) throws IOException {
        if (!Files.isDirectory(d)) return;
        try (Stream<Path> s = Files.list(d)) {
            for (Path p : s.toList()) Files.delete(p);
        }
        Files.delete(d);
    }

    /** The client as it is now becomes the one later changes are compared with. */
    public Map<String, Object> rebase() throws IOException {
        if (running) throw new ApiError(409, tr("Клиент уже изучается"));
        copyBase();
        synchronized (this) {
            events.clear();
            packs = packages();
        }
        store();
        return status(true);
    }

    public Map<String, Object> clean(String path) {
        String p = path == null ? "" : path.trim();
        if (!p.isEmpty()) {
            String why = Config.clientProblemOf(p);
            if (why != null) throw new ApiError(400, why);
            if (Path.of(p).toAbsolutePath().normalize().equals(config.clientDir().toAbsolutePath().normalize())) throw new ApiError(400, tr("Это и есть ваш клиент: нужна другая папка"));
        }
        synchronized (this) {
            cleanDir = p;
        }
        store();
        return status(false);
    }

    private Path reference() {
        if (!cleanDir.isEmpty()) return Path.of(cleanDir).resolve("system");
        return base;
    }

    // ---------------------------------------------------------------- what exactly changed

    private record Rec(String key, String title, Map<String, String> vals) {
    }

    /** Records added, removed and changed against the clean client (or the first copy). */
    public Map<String, Object> diff(String file) throws Exception {
        Path now = system().resolve(entry(file).get("file").toString());
        Path was = reference().resolve(now.getFileName().toString());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("file", file);
        m.put("against", cleanDir.isEmpty() ? "base" : "clean");
        if (!Files.isRegularFile(was)) {
            m.put("noReference", true);
            return m;
        }
        if (Files.mismatch(now, was) < 0) {
            m.put("same", true);
            return m;
        }
        DatStore.Table a, b;
        b = dat.read(now, true);
        try {
            a = dat.read(was, false);
        } catch (ApiError e) {
            a = dat.read(was, true); // the old file already had the learned structure
        }
        int depth = keyDepth(a, b);
        boolean[] shown = shown(b, depth);
        Map<String, String> names = names(file);
        Map<String, Rec> old = records(a, depth, shown, names), cur = records(b, depth, shown, names);
        List<String> columns = new ArrayList<>(b.columns);
        columns.removeAll(a.columns);
        m.put("newColumns", columns);
        List<String> gone = new ArrayList<>(a.columns);
        gone.removeAll(b.columns);
        m.put("goneColumns", gone);
        int added = 0, removed = 0, changed = 0;
        List<Object> rows = new ArrayList<>();
        for (Map.Entry<String, Rec> x : cur.entrySet()) {
            Rec r = x.getValue(), o = old.get(x.getKey());
            if (o == null) {
                added++;
                if (added <= 200) rows.add(row("added", r, List.of()));
                continue;
            }
            List<Object> fields = new ArrayList<>();
            for (Map.Entry<String, String> e : r.vals.entrySet()) {
                String w = o.vals.get(e.getKey());
                if (w != null && !w.equals(e.getValue())) fields.add(List.of(e.getKey(), cut(w), cut(e.getValue())));
            }
            if (fields.isEmpty()) continue;
            changed++;
            if (changed <= 200) rows.add(row("changed", r, fields));
        }
        for (Map.Entry<String, Rec> x : old.entrySet()) {
            Rec r = x.getValue();
            if (cur.containsKey(x.getKey())) continue;
            removed++;
            if (removed <= 200) rows.add(row("removed", r, List.of()));
        }
        m.put("added", added);
        m.put("removed", removed);
        m.put("changed", changed);
        m.put("rows", rows);
        return m;
    }

    private static Map<String, Object> row(String kind, Rec r, List<Object> fields) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kind", kind);
        m.put("key", r.key);
        m.put("title", r.title);
        m.put("fields", fields.size() > 12 ? fields.subList(0, 12) : fields);
        m.put("more", Math.max(0, fields.size() - 12));
        return m;
    }

    private static String cut(String s) {
        return s.length() > 160 ? s.substring(0, 160) + "…" : s;
    }

    /** How many first fields make a record unique in both files (id; id + level; …). */
    private static int keyDepth(DatStore.Table a, DatStore.Table b) {
        int max = Math.min(4, Math.min(a.columns.size(), b.columns.size()));
        for (int d = 1; d < max; d++) {
            if (!a.columns.subList(0, d).equals(b.columns.subList(0, d))) return Math.max(1, d - 1);
            if (unique(a, d) && unique(b, d)) return d;
        }
        return 1;
    }

    private static boolean unique(DatStore.Table t, int d) {
        Set<String> s = new java.util.HashSet<>();
        for (DatStore.Row r : t.rows) if (!s.add(key(r, d))) return false;
        return true;
    }

    private static String key(DatStore.Row r, int d) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < d; i++) sb.append(i > 0 ? " / " : "").append(r.vals[i] == null ? "" : r.vals[i]);
        return sb.toString();
    }

    /** Key fields that are the same in every record (tag=0) say nothing and are not shown. */
    private static boolean[] shown(DatStore.Table t, int d) {
        boolean[] s = new boolean[d];
        for (DatStore.Row r : t.rows) for (int i = 0; i < d; i++) if (!java.util.Objects.equals(r.vals[i], t.rows.getFirst().vals[i])) s[i] = true;
        boolean any = false;
        for (boolean x : s) any |= x;
        if (!any) java.util.Arrays.fill(s, true);
        return s;
    }

    /** Tables that give a name to the ids of another table. */
    private static final Map<String, String> NAMES = Map.of("weapongrp", "itemname", "armorgrp", "itemname", "etcitemgrp", "itemname", "npcgrp", "npcname", "skillgrp", "skillname");

    private Map<String, String> names(String file) {
        Map<String, String> out = new HashMap<>();
        String base = file.toLowerCase(Locale.ROOT).replaceFirst("(_classic)?(-[a-z]+)?\\.dat$", ""), of = NAMES.get(base);
        if (of == null) return out;
        try {
            for (Path p : dats()) {
                String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                if (!n.equals(of + "-e.dat") && !n.equals(of + "-ru.dat") && !n.equals(of + ".dat")) continue;
                DatStore.Table t = dat.read(p, true);
                Integer name = t.colIndex.get("name");
                int id = -1;
                for (int i = 0; i < Math.min(3, t.columns.size()) && id < 0; i++) if (t.columns.get(i).contains("id")) id = i;
                if (name == null || id < 0) continue;
                for (DatStore.Row r : t.rows) if (r.vals[id] != null && r.vals[name] != null) out.putIfAbsent(r.vals[id], cut(r.vals[name].replaceAll("^\\[|]$", "")));
                break;
            }
        } catch (Exception e) {
            // without names the ids are still there
        }
        return out;
    }

    private static Map<String, Rec> records(DatStore.Table t, int d, boolean[] shown, Map<String, String> names) {
        Map<String, Rec> out = new LinkedHashMap<>();
        Map<String, Integer> repeat = new HashMap<>();
        Integer name = t.colIndex.get("name");
        for (DatStore.Row r : t.rows) {
            StringBuilder sb = new StringBuilder();
            String called = null;
            for (int i = 0; i < d; i++) {
                String x = r.vals[i] == null ? "" : r.vals[i];
                if (i > 0) sb.append('\u0001');
                sb.append(x);
                if (shown[i] && called == null) called = names.get(x);
            }
            String k = sb.toString();
            int n = repeat.merge(k, 1, Integer::sum);
            if (n > 1) k += " #" + n;
            Map<String, String> v = new LinkedHashMap<>();
            for (int i = 0; i < r.vals.length; i++) if (r.vals[i] != null) v.put(t.columns.get(i), r.vals[i]);
            String title = name != null && r.vals[name] != null ? cut(r.vals[name].replaceAll("^\\[|]$", "")) : called == null ? "" : called;
            StringBuilder show = new StringBuilder();
            for (int i = 0; i < d; i++) if (shown[i]) show.append(show.isEmpty() ? "" : " / ").append(r.vals[i] == null ? "" : r.vals[i]);
            if (n > 1) show.append(" #").append(n);
            out.put(k, new Rec(show.toString(), title, v));
        }
        return out;
    }

    // ---------------------------------------------------------------- add-ons: files beside .dat

    /** Files of the client that a clean client does not have, or has with another size. */
    public Map<String, Object> addons() throws IOException {
        Map<String, Object> m = new LinkedHashMap<>();
        if (cleanDir.isEmpty()) {
            m.put("noReference", true);
            return m;
        }
        Map<String, Long> now = sizes(config.clientDir()), was = sizes(Path.of(cleanDir));
        List<Object> added = new ArrayList<>(), changed = new ArrayList<>(), removed = new ArrayList<>();
        for (Map.Entry<String, Long> e : now.entrySet()) {
            Long w = was.get(e.getKey());
            if (w == null) added.add(List.of(e.getKey(), e.getValue()));
            else if (!w.equals(e.getValue()) || Files.mismatch(config.clientDir().resolve(e.getKey()), Path.of(cleanDir).resolve(e.getKey())) >= 0) changed.add(List.of(e.getKey(), e.getValue()));
        }
        was.forEach((k, v) -> {
            if (!now.containsKey(k)) removed.add(List.of(k, v));
        });
        m.put("added", added);
        m.put("changed", changed);
        m.put("removed", removed);
        return m;
    }

    private static Map<String, Long> sizes(Path client) throws IOException {
        Map<String, Long> out = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        try (Stream<Path> s = Files.walk(client, 3)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                int dot = n.lastIndexOf('.');
                if (dot < 0 || !(PACKAGES.contains(n.substring(dot + 1)) || n.endsWith(".dat")) || !Files.isRegularFile(p)) continue;
                out.put(client.relativize(p).toString().replace('\\', '/'), Files.size(p));
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- watching

    public Map<String, Object> watch(boolean on) {
        synchronized (this) {
            watch = on;
            if (on && studied.equals(config.clientDir().toString())) {
                try {
                    seen = stamps();
                    packs = packages();
                } catch (IOException e) {
                    error = e.getMessage();
                }
            }
        }
        store();
        return status(false);
    }

    private List<Path> dats() throws IOException {
        try (Stream<Path> s = Files.list(system())) {
            return s.filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".dat")).sorted().toList();
        }
    }

    private static String stamp(Path p) throws IOException {
        return Files.size(p) + "_" + Files.getLastModifiedTime(p).toMillis();
    }

    private Map<String, String> stamps() throws IOException {
        Map<String, String> m = new HashMap<>();
        for (Path p : dats()) m.put(p.getFileName().toString(), stamp(p));
        return m;
    }

    private Map<String, String> packages() throws IOException {
        Map<String, String> m = new HashMap<>();
        Path client = config.clientDir();
        try (Stream<Path> s = Files.walk(client, 2)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                int dot = n.lastIndexOf('.');
                if (dot < 0 || !PACKAGES.contains(n.substring(dot + 1)) || !Files.isRegularFile(p)) continue;
                m.put(client.relativize(p).toString().replace('\\', '/'), stamp(p));
            }
        }
        return m;
    }

    /** Every two seconds: a changed .dat is studied as soon as its copying is over. */
    private void look() {
        try {
            if (running) return;
            if (!studied.isEmpty()) sameClient();
            // a client seen for the first time is studied at once: nothing is written into it and it takes seconds
            String client = config.clientDir().toString();
            if (report.get("files") == null && !tried.equals(client) && config.clientProblem() == null && dat.bridge().problem() == null) {
                tried = client;
                running = true;
                guarded(this::studyAll);
                return;
            }
            if (!watch || report.get("files") == null || config.clientProblem() != null || !studied.equals(config.clientDir().toString())) return;
            Map<String, String> now = stamps();
            List<String> ready = new ArrayList<>();
            boolean news = false;
            for (Map.Entry<String, String> e : now.entrySet()) {
                if (e.getValue().equals(seen.get(e.getKey()))) {
                    settling.remove(e.getKey());
                    continue;
                }
                if (e.getValue().equals(settling.put(e.getKey(), e.getValue()))) ready.add(e.getKey());
            }
            for (String gone : new ArrayList<>(seen.keySet())) {
                if (now.containsKey(gone)) continue;
                seen.remove(gone);
                event(gone, "removed", null);
                news = true;
            }
            Collections.sort(ready);
            for (String f : ready) {
                boolean fresh = !seen.containsKey(f);
                settling.remove(f);
                seen.put(f, now.get(f));
                studyOne(f, fresh);
                news = true;
            }
            if (++tick % 5 == 0) {
                Map<String, String> p = packages();
                for (Map.Entry<String, String> e : p.entrySet()) {
                    String w = packs.get(e.getKey());
                    if (e.getValue().equals(w)) continue;
                    if (!e.getValue().equals(settling.put(e.getKey(), e.getValue()))) {
                        if (w == null) p.put(e.getKey(), "");
                        else p.put(e.getKey(), w);
                        continue;
                    }
                    settling.remove(e.getKey());
                    event(e.getKey(), w == null || w.isEmpty() ? "added" : "changed", null);
                    news = true;
                }
                for (String k : packs.keySet()) {
                    if (p.containsKey(k)) continue;
                    event(k, "removed", null);
                    news = true;
                }
                packs = p;
            }
            if (news) store();
        } catch (Exception e) {
            error = e.getMessage() == null ? e.toString() : e.getMessage();
        }
    }

    private void studyOne(String file, boolean fresh) throws Exception {
        running = true;
        progress = Map.of("stage", "learn", "file", file, "done", 0, "of", 1);
        try {
            Map<String, Object> r = learn(system().resolve(file), config.chronicle());
            synchronized (this) {
                @SuppressWarnings("unchecked") Map<String, Object> f = (Map<String, Object>) ((List<?>) r.get("files")).getFirst();
                boolean fits = "accepted".equals(f.get("status"));
                keepFields(r);
                List<Object> all = new ArrayList<>(files());
                all.removeIf(o -> file.equalsIgnoreCase(String.valueOf(((Map<?, ?>) o).get("file"))));
                all.add(f);
                all.sort(java.util.Comparator.comparing(o -> String.valueOf(((Map<?, ?>) o).get("file")).toLowerCase(Locale.ROOT)));
                report.put("files", all);
                // the file changed so much that the accepted structure does not fit any more: a sure new one replaces it
                if (!fits) {
                    if (sure(f)) accept0(file);
                    else if (dat.hasLearned(file)) Files.deleteIfExists(dat.learnedFile(file));
                }
            }
            History.version++;
            Map<String, Object> what = null;
            try {
                what = diff(file);
            } catch (ApiError e) {
                // not readable yet: the event says so by its status
            }
            event(file, fresh ? "added" : "changed", what);
        } finally {
            running = false;
            progress = Map.of();
        }
    }

    private synchronized void event(String file, String kind, Map<String, Object> diff) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("time", LocalDateTime.now().withNano(0).toString());
        e.put("file", file);
        e.put("kind", kind);
        if (file.toLowerCase(Locale.ROOT).endsWith(".dat") && !kind.equals("removed")) {
            for (Map<String, Object> f : files()) {
                if (!file.equalsIgnoreCase(String.valueOf(f.get("file")))) continue;
                e.put("status", f.get("status"));
                e.put("confidence", f.get("confidence"));
                e.put("ready", dat.hasLearned(file) || "known".equals(f.get("status")));
            }
        }
        if (diff != null) for (String k : List.of("added", "removed", "changed", "newColumns", "goneColumns", "same")) if (diff.get(k) != null) e.put(k.equals("added") || k.equals("removed") || k.equals("changed") ? "rows" + Character.toUpperCase(k.charAt(0)) + k.substring(1) : k, diff.get(k));
        List<Map<String, Object>> h = history.list();
        if (!h.isEmpty() && String.valueOf(h.getFirst().get("file")).replace('\\', '/').endsWith("/" + file)
                && LocalDateTime.parse(String.valueOf(h.getFirst().get("time"))).isAfter(LocalDateTime.now().minusSeconds(30))) e.put("own", true);
        events.addFirst(e);
        while (events.size() > MAX_EVENTS) events.removeLast();
    }
}

// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.mobius;

import static l2studio.core.I18n.tr;

import l2studio.core.Chronicles;
import l2studio.core.Config;
import l2studio.core.Env;
import l2studio.core.History;
import l2studio.http.Json;
import l2studio.http.WebServer.ApiError;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Updates of the server build from the L2J Mobius team. The commit the server was made of ("base"), the newest one and
 * the server itself are compared file by file: what only the team changed is taken, what only the owner changed stays,
 * what both changed is merged by lines, and real conflicts are shown. Jars are built from the sources of the new version.
 * Everything replaced goes into one archive first, so an update is undone as a whole.
 */
public final class MobiusUpdates {
    private static final Set<String> TEXT = Set.of("ini", "xml", "htm", "html", "java", "txt", "sql", "properties", "cfg", "sh", "bat", "vbs", "xsd", "json", "md", "csv", "js", "conf");
    private static final int LIST = 400;
    private static final int AHEAD = 600, READERS = Math.clamp(Runtime.getRuntime().availableProcessors(), 4, 12);

    /** One file of the plan. {@code root}: "server" or "java" (the owner's own sources). */
    private record Item(String root, String path, String action, String why, byte[] result, List<Merge3.Conflict> conflicts, int taken) {
        String id() {
            return root + "/" + path;
        }
    }

    private final Config config;
    private final History history;
    private final Path dir;
    private final MobiusRepo repo = new MobiusRepo();

    private Map<String, Object> state = new LinkedHashMap<>();
    private volatile boolean running, stop;
    private volatile String stage = "", error;
    private volatile Map<String, Object> done;      // result of the last finished job
    private List<Item> plan = List.of();
    private Map<String, Object> planInfo;
    private Map<String, Path> jars = Map.of();

    public MobiusUpdates(Config config, History history) {
        this.config = config;
        this.history = history;
        this.dir = history.dir().resolve("mobius");
        try {
            Path f = dir.resolve("state.json");
            if (Files.isRegularFile(f)) state = new LinkedHashMap<>(Json.parseObject(Files.readString(f, StandardCharsets.UTF_8)));
        } catch (IOException | RuntimeException e) {
            error = e.getMessage();
        }
        Thread t = new Thread(this::daily, "mobius-updates");
        t.setDaemon(true);
        t.start();
    }

    private void daily() {
        try {
            for (Thread.sleep(20_000); ; Thread.sleep(3_600_000)) {
                String at = string("checkedAt");
                if (!Boolean.TRUE.equals(state.get("auto")) || running || (!at.isEmpty() && LocalDateTime.parse(at).isAfter(LocalDateTime.now().minusHours(23)))) continue;
                try {
                    check();
                } catch (Exception ignored) {
                    // no internet now: the next hour
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private String string(String k) {
        return state.get(k) instanceof String s ? s : "";
    }

    private synchronized void store() throws IOException {
        Files.createDirectories(dir);
        Path f = dir.resolve("state.json"), tmp = dir.resolve("state.json.tmp");
        Files.writeString(tmp, Json.write(state), StandardCharsets.UTF_8);
        l2studio.core.Fs.replace(tmp, f);
    }

    private Chronicles.Chronicle chronicle() {
        Chronicles.Chronicle c = Chronicles.of(config.serverDir());
        if (c == null) throw new ApiError(422, tr("Сборка сервера не узнана как L2J Mobius: обновления для неё получить нельзя"));
        return c;
    }

    // ---------------------------------------------------------------- what is new

    public synchronized Map<String, Object> status() {
        Map<String, Object> m = new LinkedHashMap<>();
        Chronicles.Chronicle c = Chronicles.of(config.serverDir());
        m.put("problem", config.serverProblem() != null ? config.serverProblem() : c == null ? tr("Сборка сервера не узнана как L2J Mobius: обновления для неё получить нельзя") : null);
        m.put("chronicle", c == null ? "" : c.title());
        m.put("folder", c == null ? "" : c.folder());
        m.put("web", c == null ? MobiusRepo.WEB : MobiusRepo.WEB + "/-/tree/master/" + c.folder());
        boolean same = c != null && c.folder().equals(state.get("folder"));
        for (String k : List.of("base", "baseDate", "baseBy", "checkedAt", "commits", "jarBase")) m.put(k, same ? state.get(k) : null);
        m.put("auto", Boolean.TRUE.equals(state.get("auto")));
        m.put("sourceDir", string("sourceDir"));
        m.put("jarDate", jarDate());
        if (state.get("last") instanceof Map<?, ?> l) {
            Map<String, Object> last = new LinkedHashMap<>();
            for (String k : List.of("time", "backup", "to", "jars")) last.put(k, l.get(k));
            m.put("last", last);
        } else m.put("last", null);
        m.put("running", running);
        m.put("stage", stage);
        m.put("error", error);
        m.put("plan", planInfo);
        m.put("done", done);
        m.put("serverUp", up());
        return m;
    }

    private boolean up() {
        return Env.portOpen(config.gamePort()) || Env.portOpen(config.loginPort());
    }

    /** Build date from the manifest of the server's jar, ISO; "" = none. */
    private String jarDate() {
        Path jar = config.serverDir().resolve("libs").resolve("GameServer.jar");
        if (!Files.isRegularFile(jar)) return "";
        try (JarFile j = new JarFile(jar.toFile())) {
            String d = j.getManifest() == null ? null : j.getManifest().getMainAttributes().getValue("Build-Date");
            if (d == null) return "";
            try {
                return ZonedDateTime.parse(d, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z", Locale.ENGLISH)).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime() + "Z";
            } catch (java.time.DateTimeException e) {
                return d.length() < 10 ? "" : LocalDate.parse(d.substring(0, 10)) + "T23:59:59Z";
            }
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    public Map<String, Object> check() throws Exception {
        Chronicles.Chronicle c = chronicle();
        if (!c.folder().equals(state.get("folder"))) {
            for (String k : List.of("base", "baseDate", "baseBy", "commits", "checkedAt", "jarBase", "srcBase")) state.remove(k);
            state.put("folder", c.folder());
        }
        if (string("base").isEmpty()) {
            String d = jarDate();
            if (d.isEmpty()) throw new ApiError(422, tr("По файлам сервера не видно, когда он собран. Укажите дату сборки вручную"));
            baseAt(c, d, "jar");
        }
        List<MobiusRepo.Commit> l = repo.commits(c.folder(), string("baseDate"), null, 500);
        List<Object> out = new ArrayList<>();
        for (MobiusRepo.Commit x : l) if (!x.id().equals(state.get("base"))) out.add(x.map());
        state.put("commits", out);
        state.put("checkedAt", LocalDateTime.now().withNano(0).toString());
        store();
        return status();
    }

    private void baseAt(Chronicles.Chronicle c, String until, String by) throws Exception {
        List<MobiusRepo.Commit> b = repo.commits(c.folder(), null, until, 1);
        if (b.isEmpty()) throw new ApiError(422, tr("На эту дату сборки {0} у команды Mobius ещё не было", c.title()));
        state.put("base", b.getFirst().id());
        state.put("baseDate", b.getFirst().date());
        state.put("baseBy", by);
        store();
    }

    /** The owner says when the server was built: the version of that day becomes the base. */
    public Map<String, Object> base(String date) throws Exception {
        busy();
        LocalDate d;
        try {
            d = LocalDate.parse(date);
        } catch (java.time.DateTimeException e) {
            throw new ApiError(400, tr("Дата в виде ГГГГ-ММ-ДД"));
        }
        Chronicles.Chronicle c = chronicle();
        state.put("folder", c.folder());
        state.remove("jarBase");
        state.remove("srcBase");
        baseAt(c, d + "T23:59:59Z", "hand");
        dropPlan();
        return check();
    }

    public Map<String, Object> settings(Map<String, Object> b) throws IOException {
        busy();
        if (b.get("auto") instanceof Boolean a) state.put("auto", a);
        if (b.get("sourceDir") instanceof String s) {
            String v = s.trim();
            if (!v.isEmpty() && !Files.isDirectory(Path.of(v).resolve("java").resolve("org").resolve("l2jmobius"))) throw new ApiError(400, tr("В этой папке нет java\\org\\l2jmobius: нужна папка с исходниками вашей сборки"));
            state.put("sourceDir", v);
            dropPlan();
        }
        store();
        return status();
    }

    private synchronized void dropPlan() {
        plan = List.of();
        planInfo = null;
        jars = Map.of();
        done = null;
    }

    // ---------------------------------------------------------------- jobs

    private void busy() {
        if (running) throw new ApiError(409, tr("Подождите: идёт работа с обновлением"));
    }

    private interface Job {
        void run() throws Exception;
    }

    private Map<String, Object> job(Job j) {
        synchronized (this) {
            busy();
            running = true;
            stop = false;
            error = null;
            stage = "";
        }
        Thread t = new Thread(() -> {
            try {
                j.run();
            } catch (Throwable e) {
                Throwable c = e instanceof java.util.concurrent.ExecutionException && e.getCause() != null ? e.getCause() : e;
                error = c.getMessage() == null ? c.toString() : c.getMessage();
            } finally {
                running = false;
                stage = "";
            }
        }, "mobius-job");
        t.setDaemon(true);
        t.start();
        return status();
    }

    public Map<String, Object> stop() {
        stop = true;
        return status();
    }

    private void step(String s) {
        if (stop) throw new ApiError(409, tr("Остановлено"));
        stage = s;
    }

    private Path archive(String folder, String sha) throws Exception {
        Path f = dir.resolve("archives").resolve(folder + "-" + sha.substring(0, 12) + ".zip");
        if (Files.isRegularFile(f)) return f;
        repo.archive(folder, sha, f, n -> stage = tr("Скачиваю исходники Mobius: {0} МБ", n >> 20), () -> stop);
        return f;
    }

    /** path inside the build ("dist/game/...", "java/...") → entry. */
    static Map<String, ZipEntry> entries(ZipFile z, String folder) {
        Map<String, ZipEntry> m = new TreeMap<>();
        String mark = "/" + folder + "/";
        z.stream().filter(e -> !e.isDirectory()).forEach(e -> {
            int i = e.getName().indexOf(mark);
            if (i > 0) m.put(e.getName().substring(i + mark.length()), e);
        });
        return m;
    }

    private static boolean differ(ZipEntry a, ZipEntry b) {
        return a == null || b == null || a.getCrc() != b.getCrc() || a.getSize() != b.getSize();
    }

    /**
     * The version the owner's sources were made from. An update done without them leaves them older than the server:
     * taken for the new version, all their old lines would look like the owner's own work and go back into the jar.
     */
    private String sourceBase(Path own, String folder, String base) throws Exception {
        TreeSet<String> ids = new TreeSet<>(List.of(base));
        for (String k : List.of("srcBase", "jarBase")) if (!string(k).isEmpty()) ids.add(string(k));
        if (ids.size() == 1) return base;
        String best = base;
        long most = -1;
        Map<String, byte[]> files = null;
        for (String id : ids) {
            step(tr("Узнаю версию ваших исходников"));
            try (ZipFile z = new ZipFile(archive(folder, id).toFile())) {
                Map<String, ZipEntry> e = entries(z, folder);
                e.keySet().removeIf(p -> !p.endsWith(".java") || !p.startsWith("java/"));
                if (files == null) files = new HashMap<>();
                List<String> more = e.keySet().stream().filter(java.util.function.Predicate.not(files::containsKey)).toList();
                files.putAll(ahead(more, config.serverDir(), own.toString()));
                long n = 0;
                for (Map.Entry<String, ZipEntry> x : e.entrySet()) {
                    byte[] mine = files.get(x.getKey());
                    if (mine != null && same(mine, read(z, x.getValue()), true)) n++;
                }
                if (n > most || n == most && id.equals(string("srcBase"))) { // a tie: the studio did not update them
                    most = n;
                    best = id;
                }
            }
        }
        return best;
    }

    static byte[] read(ZipFile z, ZipEntry e) throws IOException {
        if (e == null) return null;
        try (InputStream in = z.getInputStream(e)) {
            return in.readAllBytes();
        }
    }

    // ---------------------------------------------------------------- the plan

    public Map<String, Object> prepare() {
        Chronicles.Chronicle c = chronicle();
        if (string("base").isEmpty() || !(state.get("commits") instanceof List<?> l)) throw new ApiError(409, tr("Сначала проверьте обновления"));
        if (l.isEmpty() && string("jarBase").isEmpty()) throw new ApiError(409, tr("Новых изменений нет"));
        // no news, but the jars were left old by the last update: only they are made
        String next = l.isEmpty() ? string("base") : String.valueOf(((Map<?, ?>) l.getFirst()).get("id"));
        return job(() -> plan(c, string("base"), next));
    }

    private void plan(Chronicles.Chronicle c, String base, String next) throws Exception {
        dropPlan();
        Path oz = archive(c.folder(), base), nz = archive(c.folder(), next);
        List<Item> items = new ArrayList<>();
        Map<String, Object> info = new LinkedHashMap<>();
        Path server = config.serverDir(), work = dir.resolve("build");
        String own = string("sourceDir");
        List<String> javaChanged = new ArrayList<>(), sql = new ArrayList<>(), mineOnly = new ArrayList<>();
        int same = 0, all = 0;
        boolean libs = false;
        String[] oldBuild = {""}, newBuild = {""};
        String srcBase = own.isEmpty() ? base : sourceBase(Path.of(own), c.folder(), base);
        try (ZipFile o = new ZipFile(oz.toFile()); ZipFile n = new ZipFile(nz.toFile()); ZipFile src = new ZipFile(archive(c.folder(), srcBase).toFile())) {
            Map<String, ZipEntry> oe = entries(o, c.folder()), ne = entries(n, c.folder()), se = entries(src, c.folder());
            if (ne.containsKey("build.xml")) newBuild[0] = new String(read(n, ne.get("build.xml")), StandardCharsets.UTF_8);
            TreeSet<String> paths = new TreeSet<>(oe.keySet());
            paths.addAll(ne.keySet());
            if (!srcBase.equals(base)) se.keySet().stream().filter(p -> p.startsWith("java/")).forEach(paths::add);
            Map<String, byte[]> files = new HashMap<>(); // the owner's files of the next few hundred paths
            List<String> order = new ArrayList<>(paths);
            for (int at = 0; at < order.size(); at++) {
                if (at % AHEAD == 0) {
                    step(tr("Сравниваю с вашим сервером: {0}%", 100 * at / order.size()));
                    files = ahead(order.subList(at, Math.min(order.size(), at + AHEAD)), server, own);
                }
                String p = order.get(at);
                ZipEntry eo = oe.get(p), en = ne.get(p);
                boolean changed = differ(eo, en);
                if (p.startsWith("java/")) {
                    if (changed) javaChanged.add(p.substring(5));
                    if (own.isEmpty()) continue;
                    Item it = compare("java", p, files.get(p), read(src, se.get(p)), read(n, en), differ(se.get(p), en), mineOnly);
                    if (it != null) items.add(it);
                    continue;
                }
                String to = p.startsWith("dist/") ? p.substring(5) : p.equals("readme.txt") ? p : null;
                if (to == null || to.endsWith("-sources.jar")) continue;
                int top = to.indexOf('/');
                if (top > 0 && !Files.isDirectory(server.resolve(to.substring(0, top)))) continue; // a part the owner does not keep
                if (changed && to.startsWith("libs/")) libs = true;
                if (changed && to.endsWith(".sql")) sql.add(to);
                int was = mineOnly.size();
                byte[] bo = read(o, eo);
                Item it = compare("server", to, files.get(p), bo, read(n, en), changed, mineOnly);
                if (eo != null) {
                    all++;
                    if (mineOnly.size() == was && (it == null || !Set.of("merge", "conflict", "kept").contains(it.action))) same++;
                }
                if (it != null) items.add(it);
            }
        }
        String jarBase = string("jarBase").isEmpty() ? base : string("jarBase"); // an earlier update may have left the jars alone
        boolean needJars = !javaChanged.isEmpty() || libs || !jarBase.equals(base);
        Map<String, Path> built = Map.of();
        if (needJars) {
            try (ZipFile o = new ZipFile(archive(c.folder(), jarBase).toFile())) {
                ZipEntry e = entries(o, c.folder()).get("build.xml");
                if (e != null) oldBuild[0] = new String(read(o, e), StandardCharsets.UTF_8);
            }
            wipe(work);
            step(tr("Собираю jar новой версии (около минуты)"));
            Map<String, byte[]> code = own.isEmpty() ? Map.of() : ownSources(Path.of(own), items, srcBase, c.folder(), mineOnly);
            CompletableFuture<Map<String, Path>> old = null;
            if (own.isEmpty()) {
                // the same compiler builds the base too: only so is it seen whether the owner's jar has code of its own
                Path before = archive(c.folder(), jarBase);
                old = CompletableFuture.supplyAsync(() -> {
                    try {
                        return new MobiusBuild(before, c.folder(), Map.of(), work.resolve("old")).run(() -> stop);
                    } catch (Exception e) {
                        return Map.of();
                    }
                });
            }
            built = new TreeMap<>(new MobiusBuild(nz, c.folder(), code, work.resolve("new")).run(() -> stop));
            // a jar the old version made too and the owner does not keep stays away; a new one of the team is added
            built.keySet().removeIf(j -> !Files.isRegularFile(jarPlace(j)) && oldBuild[0].contains("/" + j + "\""));
            info.put("ownCode", own.isEmpty() ? ownCode(old.get()) : List.of());
            info.put("ownCodeKnown", !own.isEmpty() || !old.get().isEmpty());
            int need = MobiusBuild.release(newBuild[0]), have = serverJava();
            if (have > 0 && need > have) info.put("javaOld", List.of(need, have));
        }
        info.put("from", base);
        info.put("srcFrom", srcBase);
        info.put("to", next);
        info.put("share", all == 0 ? 0 : Math.round(1000.0 * same / all) / 10.0);
        Map<String, Integer> count = new TreeMap<>();
        List<Object> list = new ArrayList<>();
        items.sort(Comparator.comparingInt((Item i) -> List.of("conflict", "merge", "kept", "delete", "new", "update").indexOf(i.action)).thenComparing(Item::id));
        for (Item i : items) {
            count.merge(i.action, 1, Integer::sum);
            if (list.size() < LIST || i.action.equals("conflict")) list.add(show(i));
        }
        info.put("count", count);
        info.put("files", list);
        info.put("java", javaChanged.size());
        info.put("jars", new ArrayList<>(built.keySet()));
        info.put("sql", sql);
        info.put("mine", mineOnly.size());
        info.put("mineFiles", mineOnly.size() > LIST ? mineOnly.subList(0, LIST) : mineOnly);
        synchronized (this) {
            plan = items;
            jars = built;
            planInfo = info;
        }
    }

    private Map<String, Object> show(Item i) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", i.id());
        m.put("action", i.action);
        m.put("why", i.why);
        if (i.taken > 0) m.put("taken", i.taken);
        List<Object> cs = new ArrayList<>();
        for (Merge3.Conflict c : i.conflicts) {
            if (cs.size() == 5) break;
            cs.add(Map.of("line", c.line() + 1, "mine", clip(c.mine()), "theirs", clip(c.theirs())));
        }
        m.put("conflicts", cs);
        m.put("places", i.conflicts.size());
        return m;
    }

    private static String clip(List<String> l) {
        String s = String.join("\n", l.size() > 12 ? l.subList(0, 12) : l);
        s = new String(s.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
        return s.length() > 1500 ? s.substring(0, 1500) + "…" : s;
    }

    /** Where a file of the build lies at the owner; null = the owner has no place for it. */
    private static Path place(String p, Path server, String own) {
        if (p.startsWith("java/")) return own.isEmpty() ? null : Path.of(own).resolve(p);
        return p.startsWith("dist/") ? server.resolve(p.substring(5)) : p.equals("readme.txt") ? server.resolve(p) : null;
    }

    /** Reads several files at once: an antivirus checks each one on opening, and one by one that takes minutes. */
    private static Map<String, byte[]> ahead(List<String> paths, Path server, String own) throws Exception {
        Map<String, byte[]> m = new java.util.concurrent.ConcurrentHashMap<>();
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(READERS)) {
            List<java.util.concurrent.Callable<Void>> jobs = new ArrayList<>();
            for (String p : paths) {
                Path f = place(p, server, own);
                if (f != null) jobs.add(() -> {
                    if (Files.isRegularFile(f)) m.put(p, Files.readAllBytes(f));
                    return null;
                });
            }
            for (var j : pool.invokeAll(jobs)) j.get();
        } catch (java.util.concurrent.ExecutionException e) {
            throw e.getCause() instanceof Exception x ? x : e;
        }
        return m;
    }

    /** null = nothing to do with this file. */
    private static Item compare(String root, String path, byte[] mine, byte[] base, byte[] next, boolean changed, List<String> mineOnly) {
        boolean text = TEXT.contains(path.substring(path.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT));
        boolean asBase = base != null && mine != null && same(mine, base, text);
        if (!changed) {
            if (mine != null && !asBase) mineOnly.add(root + "/" + path);
            return null;
        }
        if (mine == null) {
            if (base != null) return next == null ? null : new Item(root, path, "kept", "gone", null, List.of(), 0);
            return new Item(root, path, "new", null, next, List.of(), 0);
        }
        if (next != null && same(mine, next, text)) return null;
        if (asBase) return next == null ? new Item(root, path, "delete", null, null, List.of(), 0) : new Item(root, path, "update", null, text ? endings(mine, next) : next, List.of(), 0);
        if (next == null) return new Item(root, path, "kept", "removed", null, List.of(), 0);
        if (!text || base == null) return new Item(root, path, "conflict", text ? "both" : "binary", text ? endings(mine, next) : next, List.of(), 0);
        Merge3.Result r = Merge3.merge(plain(base), plain(mine), plain(next));
        if (r.text() == null) return new Item(root, path, "conflict", "different", endings(mine, next), List.of(), 0);
        byte[] merged = endings(mine, r.text().getBytes(StandardCharsets.ISO_8859_1));
        if (r.conflicts().isEmpty()) return same(merged, mine, true) ? null : new Item(root, path, "merge", null, merged, List.of(), r.taken());
        return new Item(root, path, "conflict", "lines", merged, r.conflicts(), r.taken());
    }

    /** Bytes as characters one to one: whatever the encoding is, nothing is lost. */
    private static String plain(byte[] b) {
        return new String(b, StandardCharsets.ISO_8859_1).replace("\r\n", "\n");
    }

    private static boolean same(byte[] a, byte[] b, boolean text) {
        return Arrays.equals(a, b) || (text && plain(a).equals(plain(b)));
    }

    /** {@code b} with the line ends the owner's file has. */
    private static byte[] endings(byte[] mine, byte[] b) {
        String s = plain(b);
        int crlf = 0, lf = 0;
        for (int i = 0; i < mine.length; i++) if (mine[i] == '\n') {
            if (i > 0 && mine[i - 1] == '\r') crlf++;
            else lf++;
        }
        return (crlf > lf ? s.replace("\n", "\r\n") : s).getBytes(StandardCharsets.ISO_8859_1);
    }

    private static void write(Path f, byte[] b) throws IOException {
        Files.createDirectories(f.getParent());
        l2studio.core.Fs.write(f, b);
    }

    private static Path safe(Path root, String p) {
        Path f = root.resolve(p).normalize();
        if (!f.startsWith(root)) throw new ApiError(422, tr("В архиве недопустимый путь: {0}", p));
        return f;
    }

    /** What of the owner's sources goes into the build: merged files, files only the owner changed, files only the owner has. */
    private Map<String, byte[]> ownSources(Path own, List<Item> items, String base, String folder, List<String> mineOnly) throws Exception {
        Map<String, byte[]> out = new TreeMap<>();
        Set<String> known = new java.util.HashSet<>();
        for (Item i : items) {
            if (!i.root.equals("java")) continue;
            known.add(i.path);
            Path f = own.resolve(i.path);
            // the owner's file as it will be after the update; a conflict without a choice keeps the owner's lines
            byte[] b = i.action.equals("conflict") && !i.why.equals("lines") || i.action.equals("kept") ? Files.isRegularFile(f) ? Files.readAllBytes(f) : null : i.result;
            out.put(i.path.substring(5), b);
        }
        for (String m : mineOnly) if (m.startsWith("java/java/")) out.put(m.substring(10), Files.readAllBytes(own.resolve(m.substring(5))));
        try (ZipFile o = new ZipFile(archive(folder, base).toFile())) {
            known.addAll(entries(o, folder).keySet());
        }
        try (Stream<Path> s = Files.walk(own.resolve("java"))) {
            for (Path p : (Iterable<Path>) s.filter(x -> x.toString().endsWith(".java"))::iterator) {
                String rel = own.relativize(p).toString().replace('\\', '/');
                if (known.contains(rel)) continue;
                out.put(rel.substring(5), Files.readAllBytes(p));
                mineOnly.add("java/" + rel);
            }
        }
        return out;
    }

    private Path jarPlace(String jar) {
        return config.serverDir().resolve(jar.equals("DatabaseInstaller.jar") ? "db_installer" : "libs").resolve(jar);
    }

    /** Classes of the owner's jars that the build of the base does not have or has different. */
    private List<String> ownCode(Map<String, Path> base) throws IOException {
        TreeSet<String> out = new TreeSet<>();
        for (Map.Entry<String, Path> e : base.entrySet()) {
            Path mine = jarPlace(e.getKey());
            if (!Files.isRegularFile(mine)) continue;
            Map<String, Long> a = crc(mine), b = crc(e.getValue());
            List<String> differ = new ArrayList<>();
            for (Map.Entry<String, Long> x : a.entrySet()) {
                Long y = b.get(x.getKey());
                if (y == null) out.add(x.getKey());
                else if (!y.equals(x.getValue())) differ.add(x.getKey());
            }
            // another compiler makes other bytes of the same code: then only new and missing classes tell something
            if (differ.size() < a.size() / 3) out.addAll(differ);
        }
        return new ArrayList<>(out);
    }

    private static Map<String, Long> crc(Path jar) throws IOException {
        Map<String, Long> m = new HashMap<>();
        try (ZipFile z = new ZipFile(jar.toFile())) {
            z.stream().filter(e -> e.getName().endsWith(".class")).forEach(e -> m.put(e.getName(), e.getCrc()));
        }
        return m;
    }

    /** Major version of the Java the server runs on; 0 = not known. */
    private int serverJava() {
        try {
            Path r = config.serverJava().getParent().getParent().resolve("release");
            var m = java.util.regex.Pattern.compile("JAVA_VERSION=\"(\\d+)").matcher(Files.readString(r));
            return m.find() ? Integer.parseInt(m.group(1)) : 0;
        } catch (IOException | RuntimeException e) {
            return 0;
        }
    }

    // ---------------------------------------------------------------- applying and undoing

    /** {@code choice}: file id → "theirs" (take the team's version of a conflict file) or "skip"; a conflict without a choice keeps the owner's lines. */
    public Map<String, Object> apply(Map<String, Object> b) {
        if (planInfo == null) throw new ApiError(409, tr("Сначала подготовьте обновление"));
        if (up()) throw new ApiError(409, tr("Сначала остановите сервер: пока он работает, его файлы заняты"));
        Map<String, String> choice = new HashMap<>();
        if (b.get("choice") instanceof Map<?, ?> m) m.forEach((k, v) -> choice.put(String.valueOf(k), String.valueOf(v)));
        boolean withJars = !Boolean.FALSE.equals(b.get("jars"));
        return job(() -> apply0(choice, withJars));
    }

    private Path place(Item i) {
        return i.root.equals("java") ? safe(Path.of(string("sourceDir")), i.path) : safe(config.serverDir(), i.path);
    }

    private ZipFile planned(String which) throws Exception {
        return new ZipFile(archive(string("folder"), String.valueOf(planInfo.get(which))).toFile());
    }

    private static String inBuild(Item i) {
        return i.root.equals("java") || i.path.equals("readme.txt") ? i.path : "dist/" + i.path;
    }

    private void apply0(Map<String, String> choice, boolean withJars) throws Exception {
        step(tr("Делаю резервную копию"));
        Map<Path, byte[]> put = new LinkedHashMap<>();
        List<Path> drop = new ArrayList<>();
        Map<String, byte[]> owner = ahead(plan.stream().map(MobiusUpdates::inBuild).toList(), config.serverDir(), string("sourceDir"));
        try (ZipFile n = planned("to"); ZipFile o = planned("from"); ZipFile src = planned("srcFrom")) {
            Map<String, ZipEntry> ne = entries(n, string("folder")), oe = entries(o, string("folder")), se = entries(src, string("folder"));
            for (Item i : plan) {
                String ch = choice.getOrDefault(i.id(), "");
                if (i.action.equals("kept") || ch.equals("skip")) continue;
                Path f = place(i);
                String p = inBuild(i);
                byte[] next = read(n, ne.get(p));
                // the plan may be hours old: the file is compared again, so an edit made meanwhile is not lost
                Item now = compare(i.root, i.path, owner.get(p), i.root.equals("java") ? read(src, se.get(p)) : read(o, oe.get(p)), next, true, new ArrayList<>());
                if (now == null) continue;
                if (!now.action.equals(i.action) || !Arrays.equals(now.result, i.result)) throw new ApiError(409, tr("Файл {0} изменился после подготовки. Подготовьте обновление заново", i.path));
                if (i.action.equals("delete")) drop.add(f);
                else if (i.action.equals("conflict")) {
                    if (ch.equals("theirs")) put.put(f, next);
                    else if (i.why.equals("lines")) put.put(f, i.result);
                } else put.put(f, i.result);
            }
        }
        if (withJars) for (Map.Entry<String, Path> j : jars.entrySet()) put.put(jarPlace(j.getKey()), Files.readAllBytes(j.getValue()));
        // ---- copy of everything that will be replaced
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        Path zip = dir.resolve("backup-" + stamp + ".zip");
        List<Object> created = new ArrayList<>(), saved = new ArrayList<>();
        try (OutputStream os = Files.newOutputStream(zip); ZipOutputStream z = new ZipOutputStream(os)) {
            List<Path> touch = new ArrayList<>(put.keySet());
            touch.addAll(drop);
            for (Path f : touch) {
                if (!Files.isRegularFile(f)) {
                    created.add(f.toString());
                    continue;
                }
                z.putNextEntry(new ZipEntry(String.valueOf(saved.size())));
                Files.copy(f, z);
                z.closeEntry();
                saved.add(f.toString());
            }
        }
        Map<String, Object> last = new LinkedHashMap<>();
        last.put("time", LocalDateTime.now().withNano(0).toString());
        last.put("backup", zip.toString());
        last.put("saved", saved);
        last.put("created", created);
        for (String k : List.of("base", "baseDate", "baseBy", "commits", "jarBase", "srcBase")) last.put(k, state.get(k));
        last.put("to", planInfo.get("to"));
        last.put("jars", withJars && !jars.isEmpty());
        state.put("last", last);
        store();
        stage = tr("Записываю файлы: {0}", put.size() + drop.size());
        History.version++;
        try {
            for (Map.Entry<Path, byte[]> e : put.entrySet()) {
                Files.createDirectories(e.getKey().getParent());
                Path tmp = e.getKey().resolveSibling(e.getKey().getFileName() + ".l2tmp");
                try {
                    Files.write(tmp, e.getValue());
                    l2studio.core.Fs.replace(tmp, e.getKey());
                } finally {
                    l2studio.core.Fs.delete(tmp);
                }
            }
            for (Path f : drop) l2studio.core.Fs.delete(f);
        } catch (IOException e) {
            restore(last);
            state.remove("last");
            store();
            throw new ApiError(500, tr("Не удалось записать {0}. Все файлы возвращены как были", e.getMessage()));
        } finally {
            History.version++;
        }
        Object to = planInfo.get("to");
        int files = put.size() + drop.size();
        String date = state.get("commits") instanceof List<?> l && !l.isEmpty() ? String.valueOf(((Map<?, ?>) l.getFirst()).get("date")) : string("baseDate");
        if (withJars) state.remove("jarBase");
        else if (!jars.isEmpty() && string("jarBase").isEmpty()) state.put("jarBase", state.get("base"));
        if (!string("sourceDir").isEmpty()) state.remove("srcBase");
        else if (string("srcBase").isEmpty()) state.put("srcBase", state.get("base")); // sources shown later are of this version
        state.put("base", to);
        state.put("baseDate", date);
        state.put("baseBy", "update");
        state.put("commits", List.of());
        store();
        dropPlan();
        wipe(dir.resolve("build"));
        List<Object> keep = new ArrayList<>(); // the old ones are needed again after an undo
        keep.add(to);
        for (String k : List.of("base", "jarBase", "srcBase")) {
            keep.add(last.get(k));
            keep.add(state.get(k));
        }
        keepArchives(keep.stream().filter(x -> x instanceof String i && i.length() > 12).map(x -> ((String) x).substring(0, 12)).toList());
        done = Map.of("kind", "applied", "files", files, "backup", zip.toString());
    }

    @SuppressWarnings("unchecked")
    private static void restore(Map<String, Object> last) throws IOException {
        List<Object> saved = (List<Object>) last.get("saved");
        try (ZipFile z = new ZipFile(String.valueOf(last.get("backup")))) {
            for (int i = 0; i < saved.size(); i++) {
                byte[] b = read(z, z.getEntry(String.valueOf(i)));
                if (b == null) throw new IOException("backup entry " + i);
                Path f = Path.of(String.valueOf(saved.get(i)));
                if (Files.isRegularFile(f) && Arrays.equals(Files.readAllBytes(f), b)) continue;
                write(f, b);
            }
        }
        for (Object c : (List<Object>) last.get("created")) l2studio.core.Fs.delete(Path.of(String.valueOf(c)));
    }

    /** Puts back every file the last update touched. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> rollback() {
        if (!(state.get("last") instanceof Map<?, ?> l)) throw new ApiError(409, tr("Отменять нечего"));
        if (up()) throw new ApiError(409, tr("Сначала остановите сервер: пока он работает, его файлы заняты"));
        Map<String, Object> last = (Map<String, Object>) l;
        return job(() -> {
            stage = tr("Возвращаю файлы");
            History.version++;
            restore(last);
            History.version++;
            for (String k : List.of("base", "baseDate", "baseBy", "commits", "jarBase", "srcBase")) state.put(k, last.get(k));
            state.remove("last");
            store();
            dropPlan();
            done = Map.of("kind", "undone", "files", ((List<Object>) last.get("saved")).size() + ((List<Object>) last.get("created")).size());
        });
    }

    private void keepArchives(List<String> ids) throws IOException {
        try (Stream<Path> s = Files.list(dir.resolve("archives"))) {
            for (Path p : s.toList()) if (ids.stream().noneMatch(p.toString()::contains)) Files.deleteIfExists(p);
        }
    }

    private static void wipe(Path d) throws IOException {
        if (!Files.isDirectory(d)) return;
        try (Stream<Path> s = Files.walk(d)) {
            for (Path p : s.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }

    // ---------------------------------------------------------------- a clean server of any chronicle

    public List<Object> builds() {
        List<Object> out = new ArrayList<>();
        for (Chronicles.Chronicle c : Chronicles.all()) out.add(Map.of("id", c.id(), "title", c.title(), "client", !c.dat().isEmpty()));
        return out;
    }

    /** Downloads the newest version of a chronicle, builds it and lays out a ready server folder. */
    public Map<String, Object> clean(String id, String target) {
        Chronicles.Chronicle c = Chronicles.byId(id);
        if (c == null) throw new ApiError(400, tr("Нет такой сборки"));
        if (target == null || target.isBlank()) throw new ApiError(400, tr("Укажите папку для сервера"));
        Path to = Path.of(target.trim()).toAbsolutePath().normalize();
        if (to.getParent() == null) throw new ApiError(400, tr("Корень диска нельзя"));
        try (Stream<Path> s = Files.isDirectory(to) ? Files.list(to) : Stream.empty()) {
            if (s.findAny().isPresent() || Files.isRegularFile(to)) throw new ApiError(409, tr("Папка не пуста: выберите пустую или новую"));
        } catch (IOException e) {
            throw new ApiError(400, tr("Нет доступа к папке"));
        }
        return job(() -> {
            done = null;
            step(tr("Узнаю последнюю версию"));
            List<MobiusRepo.Commit> l = repo.commits(c.folder(), null, null, 1);
            if (l.isEmpty()) throw new ApiError(502, tr("В репозитории Mobius нет папки {0}", c.folder()));
            Path zip = archive(c.folder(), l.getFirst().id()), work = dir.resolve("build");
            wipe(work);
            step(tr("Собираю jar (около минуты)"));
            Map<String, Path> built = new MobiusBuild(zip, c.folder(), Map.of(), work.resolve("new")).run(() -> stop);
            step(tr("Раскладываю сервер по папкам"));
            try (ZipFile z = new ZipFile(zip.toFile())) {
                for (Map.Entry<String, ZipEntry> e : entries(z, c.folder()).entrySet()) {
                    String p = e.getKey();
                    if (p.endsWith("-sources.jar") || !(p.startsWith("dist/") || p.equals("readme.txt"))) continue;
                    write(safe(to, p.startsWith("dist/") ? p.substring(5) : p), read(z, e.getValue()));
                }
            }
            for (Map.Entry<String, Path> j : built.entrySet()) {
                Path f = to.resolve(j.getKey().equals("DatabaseInstaller.jar") ? "db_installer" : "libs").resolve(j.getKey());
                Files.createDirectories(f.getParent());
                Files.copy(j.getValue(), f);
            }
            wipe(work);
            done = Map.of("kind", "clean", "dir", to.toString(), "title", c.title(), "commit", l.getFirst().map());
        });
    }
}

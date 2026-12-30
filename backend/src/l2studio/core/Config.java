// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.core;

import static l2studio.core.I18n.tr;

import l2studio.http.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Project settings, stored in data/config.json. Every path of the PC the studio runs on lives here
 * (nothing is hard-coded): an empty value means "not set" and is filled by {@link #detectAll} when it can be found.
 */
public final class Config {
    public static final String DEFAULT_CHRONICLE = "CT2.6 HighFive";

    /** Path settings, in the order the UI shows them. */
    public static final List<String> PATHS = List.of("serverDir", "clientDir", "mariadbDir", "myIni", "datEngineDir",
            "sandboxDir", "secretsFile", "mobiusDistDir", "serverJava");

    private final Path file;
    private final Path home;
    private final Map<String, String> paths = new LinkedHashMap<>();
    private int port = 7788;
    /** The structure set for .dat files chosen by hand; used only when chronicleFixed. */
    private String chronicle = DEFAULT_CHRONICLE;
    private boolean chronicleFixed;
    /** What the client itself turned out to be when the studio studied it; empty = not studied yet. */
    private String clientChronicle = "";
    private String serverSeen;
    private String serverDat = "";
    private boolean firstRun;
    /** false for a project created in the studio: its paths are chosen by the user, never silently filled in. */
    private boolean autoDetect = true;

    public Config(Path file) {
        this(file, file.toAbsolutePath().getParent() == null ? Path.of(".") : file.toAbsolutePath().getParent().getParent());
    }

    public Config(Path file, Path home) {
        this.file = file;
        this.home = home == null ? Path.of(".").toAbsolutePath() : home.toAbsolutePath().normalize();
        for (String k : PATHS) paths.put(k, "");
    }

    public synchronized void load() throws IOException {
        if (Files.isRegularFile(file)) {
            Map<String, Object> m = Json.parseObject(Files.readString(file, StandardCharsets.UTF_8));
            for (String k : PATHS) if (m.get(k) instanceof String s) paths.put(k, s.trim());
            if (m.get("port") instanceof Integer p) port = p;
            if (m.get("chronicle") instanceof String s) chronicle = s;
            chronicleFixed = Boolean.TRUE.equals(m.get("chronicleFixed"));
            if (m.get("clientChronicle") instanceof String s) clientChronicle = s;
            if (Boolean.FALSE.equals(m.get("autoDetect"))) autoDetect = false;
        } else {
            firstRun = true;
        }
        // fill what is empty (also the keys older versions did not have), never overwrite a value the user set
        if (!autoDetect) return;
        if (!detectAll(false).isEmpty() || firstRun) save();
    }

    public synchronized void save() throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(tmp, Json.write(toMap()), StandardCharsets.UTF_8);
        Fs.replace(tmp, file);
    }

    public synchronized Map<String, Object> toMap() {
        Map<String, Object> m = new LinkedHashMap<>(paths);
        m.put("port", port);
        m.put("chronicle", chronicle());
        if (chronicleFixed) m.put("chronicleFixed", true);
        if (!clientChronicle.isEmpty()) m.put("clientChronicle", clientChronicle);
        if (!autoDetect) m.put("autoDetect", false);
        return m;
    }

    /** Settings plus a check of every path, the ports read from the server configs and what build/client was recognised. */
    public synchronized Map<String, Object> describe() {
        Map<String, Object> m = toMap();
        m.put("home", home.toString());
        m.put("clientOk", clientProblem() == null);
        m.put("clientProblem", clientProblem());
        m.put("serverOk", serverProblem() == null);
        m.put("serverProblem", serverProblem());
        m.put("datOk", datProblem() == null);
        m.put("datProblem", datProblem());
        Map<String, Object> checks = new LinkedHashMap<>();
        for (String k : PATHS) {
            Map<String, Object> c = new LinkedHashMap<>();
            String p = problem(k);
            c.put("ok", p == null);
            c.put("problem", p);
            c.put("optional", optional(k));
            checks.put(k, c);
        }
        m.put("checks", checks);
        m.put("ready", PATHS.stream().allMatch(k -> optional(k) || problem(k) == null));
        m.put("layoutWarnings", layoutWarnings());
        m.put("firstRun", firstRun);
        Map<String, Object> ports = new LinkedHashMap<>();
        ports.put("db", dbPort());
        ports.put("login", loginPort());
        ports.put("game", gamePort());
        ports.put("link", linkPort());
        m.put("ports", ports);
        m.put("build", BuildInfo.detect(serverDir(), clientDir()));
        return m;
    }

    /** Settings the studio works without (with fewer features). */
    public static boolean optional(String key) {
        return switch (key) {
            case "serverDir", "clientDir" -> false;
            default -> true;
        };
    }

    /** Why a path setting is not usable (null = fine, or optional and empty). */
    public synchronized String problem(String key) {
        String v = paths.getOrDefault(key, "");
        if (v.isBlank()) {
            return switch (key) {
                case "serverDir" -> tr("Не указана папка сервера");
                case "clientDir" -> tr("Не указана папка клиента");
                case "mariadbDir" -> tr("Не указана — запуск базы, бэкапы и SQL недоступны");
                case "datEngineDir" -> tr("Не указан — правка .dat клиента недоступна");
                case "sandboxDir" -> tr("Не указана — песочница недоступна");
                default -> null;
            };
        }
        return switch (key) {
            case "clientDir" -> clientProblem();
            case "serverDir" -> serverProblem();
            case "datEngineDir" -> datProblem();
            case "mariadbDir" -> Files.isRegularFile(Path.of(v).resolve("mariadbd.exe")) || Files.isRegularFile(Path.of(v).resolve("mysqld.exe"))
                    ? null : tr("Нет mariadbd.exe — укажите папку bin MariaDB");
            case "myIni" -> Files.isRegularFile(Path.of(v)) ? null : tr("Файл не найден");
            case "secretsFile" -> Files.isRegularFile(Path.of(v)) ? null : tr("Файл не найден");
            case "serverJava" -> Files.isRegularFile(Path.of(v)) && v.toLowerCase(Locale.ROOT).endsWith(".exe") ? null : tr("Нужен путь к java.exe");
            case "mobiusDistDir" -> Files.isDirectory(Path.of(v).resolve("game").resolve("config")) ? null : tr("Нет game\\config — укажите папку dist исходников");
            case "sandboxDir" -> sandboxProblem(Path.of(v));
            default -> null;
        };
    }

    /**
     * The studio, the server and the client are three separate things. Warns (does not block) when one folder lies inside
     * another: an update of the studio unpacked over its folder, or deleting it, must never touch the server or the client.
     */
    public synchronized List<String> layoutWarnings() {
        List<String> w = new ArrayList<>();
        Path h = home.toAbsolutePath().normalize();
        for (String k : List.of("serverDir", "clientDir")) {
            String v = paths.getOrDefault(k, "");
            if (v.isBlank()) continue;
            Path n;
            try {
                n = Path.of(v).toAbsolutePath().normalize();
            } catch (RuntimeException e) {
                continue;
            }
            boolean srv = k.equals("serverDir");
            if (n.startsWith(h)) w.add(tr("Папка {0} лежит внутри папки студии ({1}). Вынесите её: обновление или удаление студии заденет {2}.", srv ? tr("сервера") : tr("клиента"), h, srv ? tr("сервер") : tr("клиент")));
            else if (h.startsWith(n)) w.add(tr("Студия установлена внутри папки {0} ({1}). Перенесите студию в отдельную папку, например C:\\L2Studio.", srv ? tr("сервера") : tr("клиента"), n));
        }
        return w;
    }

    private String sandboxProblem(Path p) {
        Path n = p.toAbsolutePath().normalize();
        if (n.getParent() == null) return tr("Корень диска нельзя");
        for (String k : List.of("serverDir", "clientDir")) {
            String o = paths.get(k);
            if (o.isBlank()) continue;
            Path op = Path.of(o).toAbsolutePath().normalize();
            if (n.startsWith(op) || op.startsWith(n)) return tr("Песочница не может быть внутри папки сервера/клиента или содержать её");
        }
        if (n.equals(home) || home.startsWith(n)) return tr("Песочница не может содержать папку студии");
        if (Files.isDirectory(n) && !Files.isRegularFile(n.resolve("sandbox.json")) && !Files.isRegularFile(n.resolve(".l2studio-sandbox"))) {
            try (DirectoryStream<Path> d = Files.newDirectoryStream(n)) {
                if (d.iterator().hasNext()) return tr("Папка не пуста и не песочница — выберите пустую или новую");
            } catch (IOException e) {
                return tr("Нет доступа к папке");
            }
        }
        return null;
    }

    public synchronized String clientProblem() {
        return clientProblemOf(paths.get("clientDir"));
    }

    /** Why this folder is not a usable client (null = fine). */
    public static String clientProblemOf(String v) {
        if (v == null || v.isBlank()) return tr("Не указана папка клиента");
        Path c = Path.of(v);
        if (!Files.isDirectory(c)) return tr("Папка не найдена");
        if (!Files.isDirectory(c.resolve("system"))) return tr("Нет папки system — это не папка клиента");
        if (!Files.isDirectory(c.resolve("SysTextures"))) return tr("Нет папки SysTextures");
        return null;
    }

    public synchronized String serverProblem() {
        return serverProblemOf(paths.get("serverDir"));
    }

    /** Why this folder is not a usable server (null = fine). */
    public static String serverProblemOf(String v) {
        if (v == null || v.isBlank()) return tr("Не указана папка сервера");
        Path s = Path.of(v);
        if (!Files.isDirectory(s)) return tr("Папка не найдена");
        if (!Files.isDirectory(s.resolve("game").resolve("data"))) return tr("Нет game\\data — это не папка сервера");
        return null;
    }

    public synchronized String datProblem() {
        String v = paths.get("datEngineDir");
        if (v.isBlank()) return tr("Не указан движок L2ClientDat");
        Path d = Path.of(v);
        if (!Files.isRegularFile(d.resolve("libs").resolve("L2ClientDat.jar"))) return tr("Нет libs\\L2ClientDat.jar — это не папка dist движка L2ClientDat");
        if (!Files.isDirectory(d.resolve("data").resolve("structure"))) return tr("Нет data\\structure");
        return null;
    }

    public synchronized void update(Map<String, Object> m) throws IOException {
        for (String k : PATHS) {
            if (!(m.get(k) instanceof String s)) continue;
            String v = s.trim();
            if (v.length() > 1 && v.startsWith("\"") && v.endsWith("\"")) v = v.substring(1, v.length() - 1).trim();
            if (!v.isEmpty() && !Path.of(v).isAbsolute()) throw new l2studio.http.WebServer.ApiError(400, tr("Нужен полный путь: {0}", v));
            if (k.equals("clientDir") && !v.equals(paths.get(k))) clientChronicle = "";
            paths.put(k, v);
        }
        firstRun = false;
        portCache.clear();
        save();
    }

    // ------------------------------------------------------------- getters

    private Path path(String key) {
        String v = paths.get(key);
        return v == null || v.isBlank() ? null : Path.of(v);
    }

    public synchronized Path clientDir() {
        Path p = path("clientDir");
        return p == null ? home.resolve("no-client") : p;
    }

    public synchronized Path serverDir() {
        Path p = path("serverDir");
        return p == null ? home.resolve("no-server") : p;
    }

    public synchronized Path datEngineDir() {
        Path p = path("datEngineDir");
        return p == null ? home.resolve("engine").resolve("L2ClientDat") : p;
    }

    /** MariaDB bin folder (mariadbd.exe, mariadb.exe, mariadb-dump.exe, mariadb-admin.exe). */
    public synchronized Path mariadbBin() {
        Path p = path("mariadbDir");
        if (p == null) throw new l2studio.http.WebServer.ApiError(409, tr("В настройках не указана папка MariaDB (bin)"));
        return p;
    }

    public synchronized Path mariadbExe(String name) {
        Path bin = mariadbBin();
        Path p = bin.resolve(name);
        if (!Files.isRegularFile(p) && name.startsWith("mariadb")) {
            Path old = bin.resolve(name.replace("mariadb-dump", "mysqldump").replace("mariadb-admin", "mysqladmin")
                    .replace("mariadbd", "mysqld").replace("mariadb.exe", "mysql.exe"));
            if (Files.isRegularFile(old)) return old;
        }
        return p;
    }

    /** my.ini MariaDB starts with, or null (then mariadbd uses its own defaults). */
    public synchronized Path myIni() {
        return path("myIni");
    }

    /** Where MariaDB writes its *.err log: datadir of my.ini, else next to my.ini, else bin\..\data. */
    public synchronized Path dbDataDir() {
        Path ini = myIni();
        if (ini != null && Files.isRegularFile(ini)) {
            try {
                Matcher m = Pattern.compile("(?m)^\\s*datadir\\s*=\\s*\"?([^\"\\r\\n]+?)\"?\\s*$").matcher(Files.readString(ini, StandardCharsets.ISO_8859_1));
                if (m.find()) return Path.of(m.group(1).trim());
            } catch (Exception ignored) {
                // fall through
            }
            return ini.toAbsolutePath().getParent();
        }
        Path bin = path("mariadbDir");
        return bin == null || bin.getParent() == null ? home.resolve("no-db") : bin.getParent().resolve("data");
    }

    public synchronized Path sandboxDir() {
        Path p = path("sandboxDir");
        if (p == null) throw new l2studio.http.WebServer.ApiError(409, tr("В настройках не указана папка песочницы"));
        return p.toAbsolutePath().normalize();
    }

    /** True when the sandbox folder is set and safe; the only folder Sandbox is allowed to delete. */
    public synchronized String sandboxCheck() {
        return problem("sandboxDir");
    }

    /** Optional text file with a line "root password: …"; null = use the server's Database.ini account. */
    public synchronized Path secretsFile() {
        return path("secretsFile");
    }

    /** Folder with the build's default configs (dist), or null. */
    public synchronized Path mobiusDistDir() {
        return path("mobiusDistDir");
    }

    /** java.exe for LoginServer/GameServer: the configured one, else the one the studio runs on. */
    public synchronized Path serverJava() {
        Path p = path("serverJava");
        return p != null ? p : Path.of(System.getProperty("java.home"), "bin", "java.exe");
    }

    /** The structure set .dat files are read with: chosen by hand, else told by the client itself, else by the server it serves. */
    public synchronized String chronicle() {
        if (chronicleFixed) return chronicle;
        if (!clientChronicle.isEmpty()) return clientChronicle;
        String dir = paths.get("serverDir");
        if (!dir.equals(serverSeen)) {
            serverSeen = dir;
            Chronicles.Chronicle c = dir.isEmpty() ? null : Chronicles.of(serverDir());
            serverDat = c == null ? "" : c.dat();
        }
        return serverDat.isEmpty() ? DEFAULT_CHRONICLE : serverDat;
    }

    public synchronized boolean chronicleFixed() {
        return chronicleFixed;
    }

    /** Empty = decide automatically again. */
    public synchronized void fixChronicle(String name) throws IOException {
        chronicleFixed = !name.isEmpty();
        if (chronicleFixed) chronicle = name;
        save();
    }

    public synchronized void learnedChronicle(String name) throws IOException {
        if (name.equals(clientChronicle)) return;
        clientChronicle = name;
        save();
    }

    public synchronized int port() {
        return port;
    }

    public synchronized boolean firstRun() {
        return firstRun;
    }

    public Path home() {
        return home;
    }

    // ---------------------------------------------------------------- ports

    private final Map<String, int[]> portCache = new java.util.concurrent.ConcurrentHashMap<>();

    private int iniPort(String key, Path ini, Pattern p, int def) {
        int[] c = portCache.get(key);
        long now = System.currentTimeMillis();
        if (c != null && now / 1000 < c[1]) return c[0];
        int v = def;
        try {
            if (ini != null && Files.isRegularFile(ini)) {
                Matcher m = p.matcher(Files.readString(ini, StandardCharsets.ISO_8859_1));
                if (m.find()) v = Integer.parseInt(m.group(1));
            }
        } catch (Exception ignored) {
            // default
        }
        if (v <= 0 || v > 65535) v = def;
        portCache.put(key, new int[] {v, (int) (now / 1000 + 3)});
        return v;
    }

    /** DB port from the game Database.ini URL (jdbc:mysql://host:PORT/db), default 3306. */
    public int dbPort() {
        Path s = path("serverDir");
        return iniPort("db", s == null ? null : s.resolve("game").resolve("config").resolve("Database.ini"),
                Pattern.compile("(?m)^\\s*URL\\s*=\\s*jdbc:(?:mysql|mariadb)://[^/:\\s]+:(\\d+)/"), 3306);
    }

    /** Client-facing login port (login/config/Server.ini LoginserverPort), default 2106. */
    public int loginPort() {
        Path s = path("serverDir");
        return iniPort("login", s == null ? null : s.resolve("login").resolve("config").resolve("Server.ini"),
                Pattern.compile("(?m)^\\s*LoginserverPort\\s*=\\s*(\\d+)"), 2106);
    }

    /** Game port (game/config/Server.ini GameserverPort), default 7777. */
    public int gamePort() {
        Path s = path("serverDir");
        return iniPort("game", s == null ? null : s.resolve("game").resolve("config").resolve("Server.ini"),
                Pattern.compile("(?m)^\\s*GameserverPort\\s*=\\s*(\\d+)"), 7777);
    }

    /** Login↔game link port (login/config/Server.ini LoginPort), default 9014. */
    public int linkPort() {
        Path s = path("serverDir");
        return iniPort("link", s == null ? null : s.resolve("login").resolve("config").resolve("Server.ini"),
                Pattern.compile("(?m)^\\s*LoginPort\\s*=\\s*(\\d+)"), 9014);
    }

    // ------------------------------------------------------------ detection

    /**
     * Fills empty path settings with what is found on this PC (or, with force, every one). Returns what changed.
     * Read-only search of a few typical places, at most a couple of levels deep.
     */
    public synchronized Map<String, String> detectAll(boolean force) {
        Map<String, String> changed = new LinkedHashMap<>();
        for (String k : PATHS) {
            if (!force && !paths.get(k).isBlank()) continue;
            String found = detect(k);
            if (found != null && !found.equals(paths.get(k))) {
                paths.put(k, found);
                changed.put(k, found);
            }
        }
        if (!changed.isEmpty()) portCache.clear();
        return changed;
    }

    /** Candidates for one setting, best first (none found = empty list). */
    public synchronized List<String> candidates(String key) {
        List<Path> roots = roots();
        Set<Path> out = new LinkedHashSet<>();
        switch (key) {
            case "serverDir" -> scan(roots, 3, p -> Files.isDirectory(p.resolve("game").resolve("data"))
                    && Files.isDirectory(p.resolve("libs")) && Files.isDirectory(p.resolve("login")), out);
            case "clientDir" -> {
                List<Path> r = new ArrayList<>(roots);
                String uh = System.getProperty("user.home");
                if (uh != null) for (String d : List.of("Downloads", "Desktop", "Documents", "Games")) r.add(Path.of(uh, d));
                for (String pf : List.of("ProgramFiles", "ProgramFiles(x86)")) {
                    String v = System.getenv(pf);
                    if (v != null) r.add(Path.of(v));
                }
                scan(r, 3, p -> Files.isDirectory(p.resolve("system")) && Files.isDirectory(p.resolve("SysTextures")), out);
            }
            case "mariadbDir" -> {
                running("mariadbd.exe").or(() -> running("mysqld.exe")).ifPresent(e -> out.add(e.getParent()));
                List<Path> r = new ArrayList<>(roots);
                for (String pf : List.of("ProgramFiles", "ProgramFiles(x86)")) {
                    String v = System.getenv(pf);
                    if (v != null) r.add(Path.of(v));
                }
                String pathEnv = System.getenv("PATH");
                if (pathEnv != null) for (String s : pathEnv.split(";")) {
                    try {
                        Path p = Path.of(s.trim());
                        if (Files.isRegularFile(p.resolve("mariadbd.exe"))) out.add(p);
                    } catch (Exception ignored) {
                        // bad PATH entry
                    }
                }
                scan(r, 4, p -> Files.isRegularFile(p.resolve("mariadbd.exe")), out);
            }
            case "myIni" -> {
                Path bin = path("mariadbDir");
                List<Path> c = new ArrayList<>();
                runningArg("mariadbd.exe", "--defaults-file=").ifPresent(c::add);
                if (bin != null && bin.getParent() != null) c.add(bin.getParent().resolve("data").resolve("my.ini"));
                Path s = path("serverDir");
                if (s != null && s.getParent() != null) c.add(s.getParent().resolve("data").resolve("my.ini"));
                if (home.getParent() != null) c.add(home.getParent().resolve("data").resolve("my.ini"));
                for (Path p : c) if (Files.isRegularFile(p)) out.add(p);
            }
            case "datEngineDir" -> {
                List<Path> c = new ArrayList<>();
                c.add(home.resolve("engine").resolve("L2ClientDat"));
                c.add(home.resolve("tools").resolve("L2ClientDat").resolve("dist"));
                for (Path p : c) if (Files.isRegularFile(p.resolve("libs").resolve("L2ClientDat.jar"))) out.add(p);
                scan(roots, 4, p -> Files.isRegularFile(p.resolve("libs").resolve("L2ClientDat.jar")) && Files.isDirectory(p.resolve("data").resolve("structure")), out);
            }
            case "sandboxDir" -> {
                Path s = path("serverDir");
                if (s != null && s.getParent() != null && Files.isRegularFile(s.getParent().resolve("sandbox").resolve("sandbox.json")))
                    out.add(s.getParent().resolve("sandbox"));
                out.add(home.resolve("sandbox"));
            }
            case "secretsFile" -> {
                Path s = path("serverDir");
                if (s != null && s.getParent() != null && Files.isRegularFile(s.getParent().resolve("SECRETS.txt"))) out.add(s.getParent().resolve("SECRETS.txt"));
            }
            case "mobiusDistDir" -> scan(roots, 4, p -> p.getFileName() != null && p.getFileName().toString().equalsIgnoreCase("dist")
                    && Files.isDirectory(p.resolve("game").resolve("config")) && Files.isDirectory(p.resolve("login").resolve("config"))
                    && !p.toString().toLowerCase(Locale.ROOT).contains("sandbox"), out);
            default -> {
                // serverJava: left empty = the studio's own java
            }
        }
        List<String> list = new ArrayList<>();
        for (Path p : out) list.add(p.toAbsolutePath().normalize().toString());
        if (key.equals("mobiusDistDir")) list.sort((a, b) -> Boolean.compare(!hf(a), !hf(b)));
        return list;
    }

    private static boolean hf(String s) {
        String l = s.toLowerCase(Locale.ROOT);
        return l.contains("highfive") || l.contains("high_five") || l.contains("ct_2.6");
    }

    private String detect(String key) {
        List<String> c = candidates(key);
        return c.isEmpty() ? null : c.get(0);
    }

    /** Where to look: the studio's parent folders and the root of every fixed drive. */
    private List<Path> roots() {
        Set<Path> r = new LinkedHashSet<>();
        // the parent of the studio folder is a good place unless it is a system one (an installed studio sits in AppData\Local)
        Path par = home.getParent();
        if (par != null && !par.toString().toLowerCase(Locale.ROOT).contains("\\appdata\\") && par.getParent() != null) r.add(par);
        for (Path root : java.nio.file.FileSystems.getDefault().getRootDirectories()) {
            if (Files.isDirectory(root)) r.add(root);
        }
        // the user's own folders, where downloaded servers and clients usually end up
        String uh = System.getProperty("user.home");
        if (uh != null) for (String d : List.of("Downloads", "Desktop", "Documents", "Games")) {
            Path p = Path.of(uh, d);
            if (Files.isDirectory(p)) r.add(p);
        }
        return new ArrayList<>(r);
    }

    private static final Set<String> SKIP = Set.of("windows", "$recycle.bin", "system volume information", "programdata", "node_modules",
            ".git", "appdata", "recovery", "perflogs", "msocache");

    /** Breadth-first: each root, then its subfolders down to depth; directories only, system folders skipped. */
    private static void scan(List<Path> roots, int depth, Predicate<Path> hit, Set<Path> out) {
        List<Path> level = new ArrayList<>(roots);
        Set<Path> seen = new LinkedHashSet<>();
        int budget = 30000; // when spent, deeper folders are not listed, but every folder already queued is still checked
        for (int d = 0; d <= depth && !level.isEmpty(); d++) {
            List<Path> next = new ArrayList<>();
            for (Path p : level) {
                if (!seen.add(p)) continue;
                try {
                    if (hit.test(p)) {
                        out.add(p);
                        continue;
                    }
                } catch (Exception ignored) {
                    continue;
                }
                if (d == depth) continue;
                try (DirectoryStream<Path> ds = Files.newDirectoryStream(p, Files::isDirectory)) {
                    for (Path c : ds) {
                        if (--budget < 0) break;
                        String n = c.getFileName() == null ? "" : c.getFileName().toString().toLowerCase(Locale.ROOT);
                        if (SKIP.contains(n) || n.startsWith(".")) continue;
                        next.add(c);
                    }
                } catch (Exception ignored) {
                    // no access
                }
            }
            level = next;
        }
    }

    /** A --name=value argument of a running process (the command line of an own-user process is readable). */
    private static java.util.Optional<Path> runningArg(String exe, String prefix) {
        return ProcessHandle.allProcesses().filter(h -> h.info().command().orElse("").toLowerCase(Locale.ROOT).endsWith("\\" + exe))
                .map(h -> h.info().commandLine().orElse("")).map(c -> {
                    int i = c.indexOf(prefix);
                    if (i < 0) return null;
                    String v = c.substring(i + prefix.length());
                    if (v.startsWith("\"")) v = v.substring(1, Math.max(1, v.indexOf('"', 1)));
                    else if (v.indexOf(' ') > 0) v = v.substring(0, v.indexOf(' '));
                    try {
                        return Path.of(v);
                    } catch (Exception e) {
                        return null;
                    }
                }).filter(java.util.Objects::nonNull).findFirst();
    }

    private static java.util.Optional<Path> running(String exe) {
        return ProcessHandle.allProcesses().map(h -> h.info().command().orElse(""))
                .filter(c -> c.toLowerCase(Locale.ROOT).endsWith("\\" + exe)).findFirst().map(Path::of);
    }
}

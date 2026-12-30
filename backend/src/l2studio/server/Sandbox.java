// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.server;

import static l2studio.core.I18n.tr;

import l2studio.core.Config;
import l2studio.http.WebServer.ApiError;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * a separate copy of LoginServer + GameServer (config and data) and of the database, on other ports,
 * so scenarios can run real server code without touching the live world. Shares only the read-only jars.
 */
public final class Sandbox {
    public static final String DB = "l2sandbox";
    public static final int LOGIN_PORT = 12108;
    public static final int LINK_PORT = 19014;
    public static final int GAME_PORT = 17779;
    private static final List<String> NAMES = List.of("login", "game");

    private final Config config;
    private final Path dataDir;
    private final Secrets secrets;
    private final ServerCtl ctl;
    private final Map<String, Process> spawned = new ConcurrentHashMap<>();
    private volatile boolean creating;

    public Sandbox(Config config, Path dataDir, Secrets secrets, ServerCtl ctl) {
        this.config = config;
        this.dataDir = dataDir;
        this.secrets = secrets;
        this.ctl = ctl;
    }

    private Path server() {
        return config.serverDir();
    }

    /** The sandbox folder from the settings: the only folder this class creates and deletes. */
    private Path root() {
        String why = config.sandboxCheck();
        if (why != null) throw new ApiError(409, tr("Папка песочницы в настройках: {0}", why));
        return config.sandboxDir();
    }

    private String mariadb(String exe) {
        return config.mariadbExe(exe).toString();
    }

    private String dbPortArg() {
        return "-P" + config.dbPort();
    }

    private static int port(String name) {
        return name.equals("login") ? LOGIN_PORT : GAME_PORT;
    }

    private static String check(String name) {
        if (!NAMES.contains(name)) throw new ApiError(400, tr("Неизвестная служба песочницы: {0}", name));
        return name;
    }

    private Optional<ProcessHandle> find(String name) {
        Process p = spawned.get(name);
        if (p != null && p.isAlive()) return Optional.of(p.toHandle());
        long pid = ServerCtl.listenerPid(port(name));
        if (pid > 0) return ProcessHandle.of(pid).filter(ProcessHandle::isAlive);
        return Optional.empty();
    }

    /** The database a copied service would connect to. */
    private String dbOf(String name) throws IOException {
        Path ini = root().resolve(name).resolve("config").resolve("Database.ini");
        if (!Files.isRegularFile(ini)) return "";
        Matcher m = Pattern.compile("(?m)^URL\\s*=\\s*jdbc:mysql://[^/\\s]+/([A-Za-z0-9_]+)").matcher(Files.readString(ini, StandardCharsets.UTF_8));
        return m.find() ? m.group(1) : "";
    }

    private boolean exists() {
        if (config.sandboxCheck() != null) return false;
        return Files.isRegularFile(config.sandboxDir().resolve("sandbox.json"));
    }

    // ---------------------------------------------------------------- status

    public Map<String, Object> status() throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("exists", exists());
        m.put("creating", creating);
        m.put("root", config.sandboxCheck() == null ? config.sandboxDir().toString() : "");
        m.put("rootProblem", config.sandboxCheck());
        m.put("db", DB);
        m.put("dbUp", ctl.dbUp());
        if (exists()) m.put("createdAt", Files.readString(root().resolve("sandbox.json"), StandardCharsets.UTF_8).trim());
        List<Map<String, Object>> list = new ArrayList<>();
        for (String n : NAMES) {
            Optional<ProcessHandle> h = find(n);
            boolean open = ServerCtl.portOpen(port(n));
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("name", n);
            s.put("title", n.equals("login") ? tr("LoginServer (песочница)") : tr("GameServer (песочница)"));
            s.put("port", port(n));
            s.put("running", h.isPresent());
            s.put("pid", h.map(ProcessHandle::pid).orElse(null));
            s.put("state", h.isEmpty() ? "stopped" : (open ? "running" : "starting"));
            list.add(s);
        }
        m.put("services", list);
        return m;
    }

    // ---------------------------------------------------------------- create

    /** Throws unless the sandbox lives exactly where it must: the one directory this class is allowed to delete. */
    private void guard(Path p) {
        if (!p.toAbsolutePath().normalize().equals(root())) throw new IllegalStateException(tr("не песочница: {0}", p));
    }

    private void deleteTree(Path root) throws IOException {
        guard(root);
        if (!Files.exists(root)) return;
        try (Stream<Path> w = Files.walk(root)) {
            List<Path> all = w.sorted(java.util.Comparator.reverseOrder()).toList();
            for (Path p : all) Files.delete(p);
        }
    }

    private static void copyTree(Path from, Path to) throws IOException {
        try (Stream<Path> w = Files.walk(from)) {
            for (Path p : (Iterable<Path>) w::iterator) {
                Path t = to.resolve(from.relativize(p).toString());
                if (Files.isDirectory(p)) Files.createDirectories(t);
                else {
                    Files.createDirectories(t.getParent());
                    Files.copy(p, t, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    /** Replaces the value of "Key = ..." (first occurrence, keeps the file's line endings). */
    public static void setKey(Path file, String key, String value) throws IOException {
        String text = Files.readString(file, StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("(?m)^(" + Pattern.quote(key) + "\\s*=\\s*)[^\\r\\n]*").matcher(text);
        if (!m.find()) throw new ApiError(500, tr("В {0} нет параметра {1}", file.getFileName(), key));
        Files.writeString(file, text.substring(0, m.start()) + m.group(1) + value + text.substring(m.end()), StandardCharsets.UTF_8);
    }

    /** Points the URL line (not the comment above it) at the sandbox database. */
    public static void setDb(Path ini) throws IOException {
        String text = Files.readString(ini, StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("(?m)^(URL\\s*=\\s*jdbc:mysql://[^/\\s]+/)[A-Za-z0-9_]+").matcher(text);
        if (!m.find()) throw new ApiError(500, tr("В Database.ini нет адреса базы"));
        Files.writeString(ini, text.substring(0, m.start()) + m.group(1) + DB + text.substring(m.end()), StandardCharsets.UTF_8);
    }

    private void rootSql(String sql) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(mariadb("mariadb.exe"), "-h127.0.0.1", dbPortArg(), "-u" + secrets.adminUser(), "-B", "-e", sql);
        pb.environment().put("MYSQL_PWD", secrets.adminPassword());
        Path err = dataDir.resolve("logs").resolve("sandbox-db.err");
        Files.createDirectories(err.getParent());
        pb.redirectError(err.toFile());
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        Process p = pb.start();
        if (!p.waitFor(60, java.util.concurrent.TimeUnit.SECONDS) || p.exitValue() != 0) {
            p.destroyForcibly();
            throw new ApiError(500, tr("SQL песочницы не выполнен: {0}", Files.readString(err, StandardCharsets.UTF_8).trim()));
        }
    }

    private List<String> hostsOfUser(String user) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(mariadb("mariadb.exe"), "-h127.0.0.1", dbPortArg(), "-u" + secrets.adminUser(), "-B", "-N", "-e",
                "SELECT Host FROM mysql.global_priv WHERE User='" + user.replace("'", "''") + "'");
        pb.environment().put("MYSQL_PWD", secrets.adminPassword());
        pb.redirectError(ProcessBuilder.Redirect.DISCARD);
        Process p = pb.start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        p.waitFor();
        List<String> hosts = new ArrayList<>();
        for (String h : out.split("\\R")) if (!h.isBlank()) hosts.add(h.trim());
        return hosts;
    }

    /** Throws the old sandbox away and builds a fresh one from the current server files and database. */
    public synchronized Map<String, Object> create() throws Exception {
        if (creating) throw new ApiError(409, tr("Песочница уже пересоздаётся"));
        for (String n : NAMES) if (find(n).isPresent()) throw new ApiError(409, tr("Сначала остановите песочницу ({0} ещё работает)", n));
        if (!ctl.dbUp()) throw new ApiError(409, tr("Для копии базы нужна запущенная база — запустите её на вкладке «Сервер»"));
        creating = true;
        try {
            Path src = server();
            Path root = root();
            deleteTree(root);
            Files.createDirectories(root);
            Files.writeString(root.resolve(".l2studio-sandbox"), "L2 Studio sandbox: this folder is deleted and rebuilt by L2 Studio", StandardCharsets.UTF_8);
            for (String part : NAMES) {
                Path from = src.resolve(part);
                Path to = root.resolve(part);
                Files.createDirectories(to);
                for (String sub : new String[] {"config", "data"}) if (Files.isDirectory(from.resolve(sub))) copyTree(from.resolve(sub), to.resolve(sub));
                try (Stream<Path> w = Files.list(from)) {
                    for (Path f : (Iterable<Path>) w::iterator) {
                        String n = f.getFileName().toString();
                        if (Files.isRegularFile(f) && (n.endsWith(".cfg") || n.endsWith(".txt"))) Files.copy(f, to.resolve(n), StandardCopyOption.REPLACE_EXISTING);
                    }
                }
                Files.createDirectories(to.resolve("log"));
            }
            // other ports and the other database; the live world keeps its own
            Path g = root.resolve("game").resolve("config");
            Path l = root.resolve("login").resolve("config");
            setKey(g.resolve("Server.ini"), "LoginPort", Integer.toString(LINK_PORT));
            setKey(g.resolve("Server.ini"), "GameserverPort", Integer.toString(GAME_PORT));
            setKey(l.resolve("Server.ini"), "LoginPort", Integer.toString(LINK_PORT));
            setKey(l.resolve("Server.ini"), "LoginserverPort", Integer.toString(LOGIN_PORT));
            setDb(g.resolve("Database.ini"));
            setDb(l.resolve("Database.ini"));

            String user = secrets.user();
            rootSql("DROP DATABASE IF EXISTS `" + DB + "`; CREATE DATABASE `" + DB + "` CHARACTER SET utf8mb4");
            for (String host : hostsOfUser(user))
                rootSql("GRANT ALL PRIVILEGES ON `" + DB + "`.* TO '" + user.replace("'", "''") + "'@'" + host.replace("'", "''") + "'");
            rootSql("FLUSH PRIVILEGES");
            copyDatabase();
            Files.writeString(root.resolve("sandbox.json"), LocalDateTime.now().withNano(0).toString(), StandardCharsets.UTF_8);
        } finally {
            creating = false;
        }
        return status();
    }

    /** mariadb-dump of the live database piped into the sandbox database. */
    private void copyDatabase() throws Exception {
        Path err = dataDir.resolve("logs").resolve("sandbox-db.err");
        Files.createDirectories(err.getParent());
        ProcessBuilder dump = new ProcessBuilder(mariadb("mariadb-dump.exe"), "-h127.0.0.1", dbPortArg(), "-u" + secrets.user(),
                "--single-transaction", "--routines", "--default-character-set=utf8mb4", secrets.database());
        dump.environment().put("MYSQL_PWD", secrets.password());
        dump.redirectError(err.toFile());
        ProcessBuilder load = new ProcessBuilder(mariadb("mariadb.exe"), "-h127.0.0.1", dbPortArg(), "-u" + secrets.adminUser(),
                "--default-character-set=utf8mb4", DB);
        load.environment().put("MYSQL_PWD", secrets.adminPassword());
        load.redirectError(ProcessBuilder.Redirect.appendTo(err.toFile()));
        load.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        List<Process> ps = ProcessBuilder.startPipeline(List.of(dump, load));
        for (Process p : ps) {
            if (!p.waitFor(15, java.util.concurrent.TimeUnit.MINUTES) || p.exitValue() != 0) {
                for (Process q : ps) q.destroyForcibly();
                throw new ApiError(500, tr("Копирование базы не удалось: {0}", Files.readString(err, StandardCharsets.UTF_8).trim()));
            }
        }
    }

    // ------------------------------------------------------------ start/stop

    public Map<String, Object> start(String name) throws Exception {
        check(name);
        if (!exists()) throw new ApiError(409, tr("Песочницы нет — сначала создайте её"));
        if (creating) throw new ApiError(409, tr("Песочница пересоздаётся"));
        if (find(name).isPresent() || ServerCtl.portOpen(port(name))) throw new ApiError(409, tr("Уже запущен (порт {0})", port(name)));
        if (name.equals("game") && !ServerCtl.portOpen(LOGIN_PORT)) throw new ApiError(409, tr("Сначала запустите LoginServer песочницы"));
        if (!DB.equals(dbOf(name))) throw new ApiError(409, tr("Database.ini песочницы смотрит не на {0} — пересоздайте песочницу (живая база не трогается)", DB));
        Path dir = root().resolve(name);
        List<String> cmd = new ArrayList<>();
        cmd.add(config.serverJava().toString());
        Path cfg = dir.resolve("java.cfg");
        if (Files.isRegularFile(cfg)) {
            for (String t : Files.readString(cfg, StandardCharsets.UTF_8).trim().split("\\s+")) {
                if (t.isEmpty() || t.startsWith("-Xmx") || t.startsWith("-Xms")) continue; // sandbox runs next to the live server
                cmd.add(t);
            }
        }
        cmd.add("-Xmx2g");
        cmd.add("-Xms512m");
        cmd.add("-jar");
        cmd.add(server().resolve("libs").resolve(name.equals("login") ? "LoginServer.jar" : "GameServer.jar").toString());
        Path logs = dataDir.resolve("logs");
        Files.createDirectories(logs);
        Path out = logs.resolve("sandbox-" + name + ".out");
        Files.writeString(out, tr("\n===== {0} старт песочницы =====\n", LocalDateTime.now().withNano(0)), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(dir.toFile()).redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.appendTo(out.toFile()));
        pb.redirectInput(ProcessBuilder.Redirect.from(new File("NUL")));
        spawned.put(name, pb.start());
        return status();
    }

    public Map<String, Object> stop(String name, boolean force) throws Exception {
        check(name);
        Optional<ProcessHandle> h = find(name);
        if (h.isEmpty()) throw new ApiError(409, tr("Не запущен"));
        if (force) h.get().destroyForcibly();
        else ctl.graceful(h.get().pid());
        return status();
    }

    public Map<String, Object> tail(String name, int kb) throws IOException {
        check(name);
        Path f = dataDir.resolve("logs").resolve("sandbox-" + name + ".out");
        Map<String, Object> m = new LinkedHashMap<>();
        if (!Files.isRegularFile(f)) {
            m.put("text", "");
            return m;
        }
        long size = Files.size(f);
        int len = (int) Math.min(size, Math.max(1, Math.min(kb, 512)) * 1024L);
        byte[] buf = new byte[len];
        try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(f.toFile(), "r")) {
            r.seek(size - len);
            r.readFully(buf);
        }
        String text = new String(buf, StandardCharsets.UTF_8);
        if (len < size && text.indexOf('\n') >= 0) text = text.substring(text.indexOf('\n') + 1);
        m.put("text", text);
        return m;
    }
}

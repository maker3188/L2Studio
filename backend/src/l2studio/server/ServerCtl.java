// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.server;

import static l2studio.core.I18n.tr;

import com.sun.tools.attach.VirtualMachine;
import l2studio.core.Config;
import l2studio.http.WebServer.ApiError;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.zip.ZipEntry;

/** Start / stop / status / logs of MariaDB, LoginServer and GameServer (also adopts ones started by the .bat files). */
public final class ServerCtl {
    public static final List<String> NAMES = List.of("db", "login", "game");

    private final Config config;
    private final Path dataDir;
    private final Secrets secrets;
    private final Map<String, Long> startedAt = new ConcurrentHashMap<>();
    private final Map<String, Boolean> wantStop = new ConcurrentHashMap<>();

    public ServerCtl(Config config, Path dataDir, Secrets secrets) {
        this.config = config;
        this.dataDir = dataDir;
        this.secrets = secrets;
    }

    private int port(String name) {
        return switch (name) {
            case "db" -> config.dbPort();
            case "login" -> config.loginPort();
            default -> config.gamePort();
        };
    }

    public Config config() {
        return config;
    }

    /** Is the database port (from the server's Database.ini) answering? */
    public boolean dbUp() {
        return dbOpen(config.dbPort());
    }

    private volatile ProcessHandle dbSeen;
    private volatile int dbSeenPort;

    /**
     * A bare connect-and-close makes MariaDB write "Aborted connection" to its log each time, and the interface asks every 2 seconds.
     * So once the port has answered, the process that listens on it is remembered and only its life is checked.
     */
    private boolean dbOpen(int port) {
        ProcessHandle p = dbSeen;
        if (p != null && dbSeenPort == port && p.isAlive()) return true;
        dbSeen = null;
        if (!portOpen(port)) return false;
        long pid = listenerPid(port);
        if (pid > 0) {
            dbSeenPort = port;
            dbSeen = ProcessHandle.of(pid).orElse(null);
        }
        return true;
    }

    private static String title(String name) {
        return switch (name) {
            case "db" -> "MariaDB";
            case "login" -> "LoginServer";
            default -> "GameServer";
        };
    }

    private static String check(String name) {
        if (!NAMES.contains(name)) throw new ApiError(400, tr("Неизвестная служба: {0}", name));
        return name;
    }

    public static boolean portOpen(int port) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), 400);
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private final Map<String, Process> spawned = new ConcurrentHashMap<>();
    private volatile long cimAt;
    private volatile Map<String, Long> cimPids = Map.of();

    /** pid listening on a TCP port (netstat: Java cannot read other processes' command lines on Windows). */
    static long listenerPid(int port) {
        try {
            Process p = new ProcessBuilder("netstat", "-ano", "-p", "tcp").redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.ISO_8859_1);
            p.waitFor();
            for (String line : out.split("\\R")) {
                String[] t = line.trim().split("\\s+");
                if (t.length >= 5 && t[3].equals("LISTENING") && t[1].endsWith(":" + port)) return Long.parseLong(t[4]);
            }
        } catch (IOException | NumberFormatException e) {
            return -1;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return -1;
    }

    /** Fallback for a service that is still loading (port not open yet): query command lines through PowerShell, cached. */
    private synchronized Map<String, Long> cim() {
        if (System.currentTimeMillis() - cimAt < 4000) return cimPids;
        Map<String, Long> m = new ConcurrentHashMap<>();
        try {
            String ps = "Get-CimInstance Win32_Process | Where-Object { $_.CommandLine -match 'LoginServer.jar|GameServer.jar|mariadbd' } | ForEach-Object { \"$($_.ProcessId)|$($_.CommandLine)\" }";
            Process p = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", ps).redirectErrorStream(true).start();
            String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            p.waitFor();
            for (String line : out.split("\\R")) {
                int i = line.indexOf('|');
                if (i < 1) continue;
                long pid;
                try {
                    pid = Long.parseLong(line.substring(0, i).trim());
                } catch (NumberFormatException e) {
                    continue;
                }
                String c = line.substring(i + 1).toLowerCase();
                if (c.contains("loginserver.jar")) m.put("login", pid);
                else if (c.contains("gameserver.jar")) m.put("game", pid);
                else if (c.contains("mariadbd") || c.contains("mysqld")) m.put("db", pid);
            }
        } catch (IOException e) {
            // keep empty
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        cimPids = m;
        cimAt = System.currentTimeMillis();
        return m;
    }

    /** The live process of the service (also ones started by the .bat files). */
    public Optional<ProcessHandle> find(String name) {
        Process sp = spawned.get(name);
        if (sp != null && sp.isAlive()) return Optional.of(sp.toHandle());
        long pid = listenerPid(port(name));
        if (pid > 0) return ProcessHandle.of(pid).filter(ProcessHandle::isAlive);
        Long c = cim().get(name);
        return c == null ? Optional.empty() : ProcessHandle.of(c).filter(ProcessHandle::isAlive);
    }

    public boolean isUp(String name) {
        return find(name).isPresent();
    }

    public Map<String, Object> status() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (String n : NAMES) list.add(one(n));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("services", list);
        return m;
    }

    private Map<String, Object> one(String n) {
        Optional<ProcessHandle> h = find(n);
        boolean open = n.equals("db") ? dbUp() : portOpen(port(n));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", n);
        m.put("title", title(n));
        m.put("port", port(n));
        m.put("running", h.isPresent());
        m.put("pid", h.map(ProcessHandle::pid).orElse(null));
        m.put("portOpen", open);
        String state = h.isEmpty() ? (open ? "foreign" : "stopped") : (open ? "running" : "starting");
        if (h.isPresent() && wantStop.getOrDefault(n, false)) state = "stopping";
        m.put("state", state);
        long since = h.flatMap(p -> p.info().startInstant()).map(i -> i.toEpochMilli()).orElse(0L);
        m.put("uptimeSec", since > 0 ? (System.currentTimeMillis() - since) / 1000 : null);
        m.put("viaStudio", startedAt.containsKey(n) && h.isPresent());
        return m;
    }

    // ---------------------------------------------------------------- start

    public Map<String, Object> start(String name) throws Exception {
        check(name);
        if (isUp(name)) throw new ApiError(409, tr("{0} уже запущен", title(name)));
        if (!name.equals("db") && !dbUp()) throw new ApiError(409, tr("Сначала запустите базу (MariaDB, порт {0})", config.dbPort()));
        if (name.equals("game") && !portOpen(config.loginPort()))
            throw new ApiError(409, tr("Сначала запустите LoginServer (порт {0}), иначе гейм не зарегистрируется", config.loginPort()));
        if (name.equals("login") && portOpen(config.loginPort())) throw new ApiError(409, tr("Порт {0} занят другим процессом", config.loginPort()));
        if (name.equals("db") && portOpen(config.dbPort())) throw new ApiError(409, tr("Порт {0} занят другим процессом", config.dbPort()));
        wantStop.put(name, false);
        spawn(name);
        return status();
    }

    private void spawn(String name) throws Exception {
        Path logs = dataDir.resolve("logs");
        Files.createDirectories(logs);
        Path out = logs.resolve(name + ".out");
        List<String> cmd = new ArrayList<>();
        File cwd;
        if (name.equals("db")) {
            Path exe = config.mariadbExe("mariadbd.exe");
            if (!Files.isRegularFile(exe)) throw new ApiError(409, tr("Не найден {0} — проверьте папку MariaDB в настройках", exe));
            cmd.add(exe.toString());
            if (config.myIni() != null) cmd.add("--defaults-file=" + config.myIni());
            cwd = exe.getParent().toFile();
        } else {
            Path server = config.serverDir();
            Path dir = server.resolve(name.equals("login") ? "login" : "game");
            cmd.add(config.serverJava().toString());
            Path cfg = dir.resolve("java.cfg");
            if (Files.isRegularFile(cfg)) {
                for (String t : Files.readString(cfg, StandardCharsets.UTF_8).trim().split("\\s+")) if (!t.isEmpty()) cmd.add(t);
            }
            cmd.add("-jar");
            cmd.add(server.resolve("libs").resolve(name.equals("login") ? "LoginServer.jar" : "GameServer.jar").toString());
            cwd = dir.toFile();
        }
        ProcessBuilder pb = new ProcessBuilder(cmd).directory(cwd).redirectErrorStream(true);
        pb.redirectOutput(ProcessBuilder.Redirect.appendTo(out.toFile()));
        pb.redirectInput(ProcessBuilder.Redirect.from(new File("NUL")));
        Files.writeString(out, tr("\n===== {0} старт из L2 Studio =====\n", java.time.LocalDateTime.now().withNano(0)),
                StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        Process p = pb.start();
        spawned.put(name, p);
        cimAt = 0;
        startedAt.put(name, System.currentTimeMillis());
        p.onExit().thenAccept(pr -> {
            // exit code 2 = "restart" requested from inside the server (what the .bat loop did)
            if (pr.exitValue() == 2 && !wantStop.getOrDefault(name, false) && !name.equals("db")) {
                try {
                    Thread.sleep(2000);
                    spawn(name);
                } catch (Exception ignored) {
                    // the UI shows the service as stopped
                }
            }
        });
    }

    // ----------------------------------------------------------------- stop

    public Map<String, Object> stop(String name, boolean force) throws Exception {
        check(name);
        Optional<ProcessHandle> h = find(name);
        if (h.isEmpty()) throw new ApiError(409, tr("{0} не запущен", title(name)));
        if (name.equals("db") && !force && (isUp("game") || isUp("login")))
            throw new ApiError(409, tr("Сначала остановите GameServer и LoginServer: иначе они потеряют базу и не сохранят персонажей"));
        wantStop.put(name, true);
        if (force) {
            h.get().destroyForcibly();
        } else if (name.equals("db")) {
            runAdminShutdown();
        } else {
            graceful(h.get().pid());
        }
        return status();
    }

    public Map<String, Object> restart(String name) throws Exception {
        check(name);
        if (isUp(name)) {
            stop(name, false);
            long end = System.currentTimeMillis() + 120_000;
            while (isUp(name) && System.currentTimeMillis() < end) Thread.sleep(500);
            if (isUp(name)) throw new ApiError(504, tr("{0} не остановился за 2 минуты (идёт сохранение?). Подождите или нажмите «Принудительно»", title(name)));
            Thread.sleep(1500);
        }
        return start(name);
    }

    private void runAdminShutdown() throws Exception {
        ProcessBuilder pb = new ProcessBuilder(config.mariadbExe("mariadb-admin.exe").toString(), "-u" + secrets.adminUser(), "-h127.0.0.1",
                "-P" + config.dbPort(), "shutdown");
        pb.environment().put("MYSQL_PWD", secrets.adminPassword());
        pb.redirectErrorStream(true);
        Process p = pb.start();
        byte[] out = p.getInputStream().readAllBytes();
        if (!p.waitFor(30, java.util.concurrent.TimeUnit.SECONDS) || p.exitValue() != 0) {
            throw new ApiError(500, "mariadb-admin shutdown: " + new String(out, StandardCharsets.UTF_8).trim());
        }
    }

    /** Writes a one-class agent jar once (the target JVM keeps it open afterwards, so it is never rewritten). */
    private Path agentJar(Class<?> agent, String file) throws IOException {
        Path jar = dataDir.resolve(file);
        String res = agent.getName().replace('.', '/') + ".class";
        try (InputStream in = agent.getClassLoader().getResourceAsStream(res)) {
            if (in == null) throw new IOException(tr("нет класса агента"));
            byte[] bytes = in.readAllBytes();
            Path marker = dataDir.resolve(file + ".size");
            String want = Integer.toString(bytes.length);
            if (Files.isRegularFile(jar) && Files.isRegularFile(marker) && Files.readString(marker).trim().equals(want)) return jar;
            Manifest mf = new Manifest();
            mf.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
            mf.getMainAttributes().putValue("Agent-Class", agent.getName());
            try (JarOutputStream jo = new JarOutputStream(Files.newOutputStream(jar), mf)) {
                jo.putNextEntry(new ZipEntry(res));
                jo.write(bytes);
                jo.closeEntry();
            }
            Files.writeString(marker, want);
        }
        return jar;
    }

    private void attach(long pid, Path jar, String args) throws Exception {
        VirtualMachine vm = VirtualMachine.attach(Long.toString(pid));
        try {
            vm.loadAgent(jar.toString(), args);
        } finally {
            vm.detach();
        }
    }

    /** System.exit(0) inside the target JVM through Attach: runs the shutdown hooks, saves characters. */
    public void graceful(long pid) throws Exception {
        attach(pid, agentJar(ExitAgent.class, "exit-agent.jar"), "");
    }

    /** What //reload does, run inside the live GameServer. kind: html (arg = file below data/html, empty = all), item, npc, skill, ... */
    public Map<String, Object> reload(String kind, String arg) throws Exception {
        if (!List.of("html", "config", "item", "npc", "skill", "multisell", "buylist", "teleport", "skilltree", "classlist", "armorset", "recipe", "initequip", "templates").contains(kind))
            throw new ApiError(400, tr("Неизвестный вид перезагрузки: {0}", kind));
        if (arg.contains("..") || arg.contains(":") || arg.startsWith("/") || arg.startsWith("\\"))
            throw new ApiError(400, tr("Плохой путь"));
        Optional<ProcessHandle> h = find("game");
        if (h.isEmpty() || !portOpen(config.gamePort())) throw new ApiError(409, tr("Гейм-сервер не запущен (или ещё грузится)"));
        Path result = dataDir.resolve("logs").resolve("reload.result");
        Files.createDirectories(result.getParent());
        Files.deleteIfExists(result);
        attach(h.get().pid(), agentJar(ReloadAgent.class, "reload-agent.jar"), result + "\n" + kind + "\n" + arg);
        String out = Files.isRegularFile(result) ? Files.readString(result, StandardCharsets.UTF_8).trim() : tr("ERR агент не вернул результат");
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ok", out.startsWith("OK"));
        m.put("message", out);
        m.put("kind", kind);
        m.put("arg", arg);
        if (!out.startsWith("OK")) throw new ApiError(500, tr("Перезагрузка не удалась: {0}", out));
        return m;
    }

    // ----------------------------------------------------------------- logs

    private List<Path> logFiles(String name) throws IOException {
        List<Path> files = new ArrayList<>();
        Path own = dataDir.resolve("logs").resolve(name + ".out");
        if (Files.isRegularFile(own)) files.add(own);
        Path dir = switch (name) {
            case "db" -> config.dbDataDir();
            default -> config.serverDir().resolve(name.equals("login") ? "login" : "game").resolve("log");
        };
        String ext = name.equals("db") ? ".err" : ".log";
        if (Files.isDirectory(dir)) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*" + ext)) {
                for (Path p : ds) if (Files.isRegularFile(p) && Files.size(p) > 0) files.add(p);
            }
        }
        files.sort((a, b) -> Long.compare(b.toFile().lastModified(), a.toFile().lastModified()));
        return files;
    }

    public List<Map<String, Object>> logs(String name) throws IOException {
        check(name);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Path p : logFiles(name)) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("file", p.getFileName().toString());
            m.put("size", Files.size(p));
            m.put("mtime", p.toFile().lastModified());
            out.add(m);
        }
        return out;
    }

    private static final java.util.regex.Pattern LOGLINE = java.util.regex.Pattern.compile("^(\\d{4}\\.\\d\\d\\.\\d\\d \\d\\d:\\d\\d:\\d\\d[,.]\\d+)\\t([A-Z]+)\\t(\\d+)\\t(\\S+)\\t(.*)$");
    private static final java.util.regex.Pattern FILEREF = java.util.regex.Pattern.compile("([A-Za-z]:[\\\\/][^\\s'\"<>|]+?\\.(?:xml|htm|html|ini|txt|java|ts)|data[\\\\/][^\\s'\"<>|]+?\\.(?:xml|htm|html))");

    /** WARNING / SEVERE lines (with a few lines of stack trace) from the server's own logs, grouped by message. */
    public Map<String, Object> problems(String name) throws IOException {
        check(name);
        if (name.equals("db")) throw new ApiError(400, tr("Только для гейма и логина"));
        Path dir = Path.of(config.toMap().get("serverDir").toString(), name.equals("login") ? "login" : "game", "log");
        Map<String, Map<String, Object>> groups = new LinkedHashMap<>();
        List<String> scanned = new ArrayList<>();
        for (String f : new String[] {"java0.log", "error0.log"}) {
            Path p = dir.resolve(f);
            if (!Files.isRegularFile(p)) continue;
            scanned.add(f);
            long size = Files.size(p);
            int len = (int) Math.min(size, 1_500_000L);
            byte[] buf = new byte[len];
            try (RandomAccessFile raf = new RandomAccessFile(p.toFile(), "r")) {
                raf.seek(size - len);
                raf.readFully(buf);
            }
            Map<String, Object> cur = null;
            int extra = 0;
            for (String line : new String(buf, StandardCharsets.UTF_8).split("\\R")) {
                java.util.regex.Matcher m = LOGLINE.matcher(line);
                if (m.matches()) {
                    cur = null;
                    String level = m.group(2);
                    if (!level.equals("WARNING") && !level.equals("SEVERE")) continue;
                    String msg = m.group(5).trim();
                    String key = level + "|" + m.group(4) + "|" + msg;
                    cur = groups.get(key);
                    if (cur == null) {
                        cur = new LinkedHashMap<>();
                        cur.put("level", level);
                        cur.put("time", m.group(1));
                        cur.put("source", m.group(4).substring(m.group(4).lastIndexOf('.') + 1));
                        cur.put("message", msg);
                        cur.put("detail", new ArrayList<String>());
                        cur.put("count", 0);
                        java.util.regex.Matcher fm = FILEREF.matcher(msg);
                        if (fm.find()) cur.put("file", fm.group(1).replace('\\', '/'));
                        groups.put(key, cur);
                    }
                    cur.put("count", (Integer) cur.get("count") + 1);
                    cur.put("last", m.group(1));
                    extra = 0;
                } else if (cur != null && !line.isBlank() && extra < 4) {
                    @SuppressWarnings("unchecked")
                    List<String> d = (List<String>) cur.get("detail");
                    if (d.size() < 4 && ((Integer) cur.get("count")) == 1) d.add(line.trim());
                    extra++;
                }
            }
        }
        List<Map<String, Object>> items = new ArrayList<>(groups.values());
        items.sort((x, y) -> {
            int lv = (x.get("level").equals("SEVERE") ? 0 : 1) - (y.get("level").equals("SEVERE") ? 0 : 1);
            return lv != 0 ? lv : y.get("time").toString().compareTo(x.get("time").toString());
        });
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("items", items.size() > 200 ? items.subList(0, 200) : items);
        m.put("total", items.size());
        m.put("scanned", scanned);
        return m;
    }

    public Map<String, Object> tail(String name, String file, int kb) throws IOException {
        check(name);
        Path target = null;
        for (Path p : logFiles(name)) if (p.getFileName().toString().equals(file)) target = p;
        if (target == null) throw new ApiError(404, tr("Нет такого лога"));
        long size = Files.size(target);
        int len = (int) Math.min(size, Math.max(1, Math.min(kb, 512)) * 1024L);
        byte[] buf = new byte[len];
        try (RandomAccessFile f = new RandomAccessFile(target.toFile(), "r")) {
            f.seek(size - len);
            f.readFully(buf);
        }
        String text = new String(buf, StandardCharsets.UTF_8);
        if (len < size) {
            int nl = text.indexOf('\n');
            if (nl >= 0) text = text.substring(nl + 1);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("file", file);
        m.put("size", size);
        m.put("text", text);
        return m;
    }
}

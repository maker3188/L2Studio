// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.server;

import static l2studio.core.I18n.tr;

import l2studio.http.Json;
import l2studio.http.WebServer.ApiError;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Database access through the mariadb.exe command line (no JDBC dependency). Passwords go through env only. */
public final class DbCtl {
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,64}");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private final Secrets secrets;
    private final ServerCtl ctl;
    private final Path dataDir;

    public DbCtl(Secrets secrets, ServerCtl ctl, Path dataDir) {
        this.secrets = secrets;
        this.ctl = ctl;
        this.dataDir = dataDir;
    }

    public boolean dbUp() {
        return ctl.dbUp();
    }

    private Path backupDir() throws IOException {
        Path d = dataDir.resolve("db-backups");
        Files.createDirectories(d);
        return d;
    }

    private ProcessBuilder base(String exe, List<String> extra) throws IOException {
        List<String> cmd = new ArrayList<>();
        cmd.add(ctl.config().mariadbExe(exe).toString());
        cmd.add("-h127.0.0.1");
        cmd.add("-P" + ctl.config().dbPort());
        cmd.add("-u" + secrets.user());
        cmd.addAll(extra);
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.environment().put("MYSQL_PWD", secrets.password());
        return pb;
    }

    private void needUp() {
        if (!ctl.dbUp()) throw new ApiError(409, tr("База не запущена — запустите её на вкладке «Сервер»"));
    }

    // ----------------------------------------------------------- queries

    /** Runs SQL, returns the (last) result set. At most maxRows rows are read. */
    public Map<String, Object> run(String sql, int maxRows) throws Exception {
        needUp();
        Path err = dataDir.resolve("logs").resolve("db-client.err");
        Files.createDirectories(err.getParent());
        ProcessBuilder pb = base("mariadb.exe", List.of("-B", "--binary-as-hex", "--default-character-set=utf8mb4",
                "--connect-timeout=5", "-e", sql, secrets.database()));
        pb.redirectError(err.toFile());
        Process p = pb.start();
        List<String> columns = new ArrayList<>();
        List<List<String>> rows = new ArrayList<>();
        boolean truncated = false;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            String line = r.readLine();
            if (line != null) {
                for (String c : line.split("\t", -1)) columns.add(unescape(c));
                while ((line = r.readLine()) != null) {
                    if (rows.size() >= maxRows) {
                        truncated = true;
                        p.destroy();
                        break;
                    }
                    List<String> row = new ArrayList<>();
                    for (String c : line.split("\t", -1)) row.add("NULL".equals(c) ? null : unescape(c));
                    rows.add(row);
                }
            }
        }
        if (!p.waitFor(30, java.util.concurrent.TimeUnit.SECONDS)) p.destroyForcibly();
        if (!truncated && p.exitValue() != 0) {
            String msg = Files.isRegularFile(err) ? Files.readString(err, StandardCharsets.UTF_8).trim() : tr("ошибка клиента");
            throw new ApiError(400, msg.length() > 600 ? msg.substring(0, 600) : msg);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("columns", columns);
        m.put("rows", rows);
        m.put("truncated", truncated);
        return m;
    }

    private static String unescape(String s) {
        if (s.indexOf('\\') < 0) return s;
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length()) {
                char n = s.charAt(++i);
                sb.append(switch (n) {
                    case 't' -> '\t';
                    case 'n' -> '\n';
                    case '0' -> '\0';
                    default -> n;
                });
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String lit(String s) {
        return "'" + s.replace("\\", "\\\\").replace("'", "''") + "'";
    }

    public Map<String, Object> status() throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        boolean up = ctl.dbUp();
        m.put("up", up);
        if (up) {
            m.put("database", secrets.database());
            m.put("user", secrets.user());
        }
        return m;
    }

    public Map<String, Object> tables() throws Exception {
        Map<String, Object> r = run("SELECT TABLE_NAME, TABLE_ROWS, ROUND(DATA_LENGTH/1024) FROM information_schema.TABLES WHERE TABLE_SCHEMA="
                + lit(secrets.database()) + " ORDER BY TABLE_NAME", 2000);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Object o : (List<?>) r.get("rows")) {
            List<?> row = (List<?>) o;
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("name", row.get(0));
            t.put("rows", row.get(1) == null ? 0 : Long.parseLong(String.valueOf(row.get(1))));
            t.put("kb", row.get(2) == null ? 0 : Long.parseLong(String.valueOf(row.get(2))));
            out.add(t);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("tables", out);
        return m;
    }

    public Map<String, Object> table(String name, String q, int offset, int limit) throws Exception {
        if (!NAME.matcher(name).matches()) throw new ApiError(400, tr("Плохое имя таблицы"));
        Map<String, Object> cols = run("SHOW COLUMNS FROM `" + name + "`", 500);
        List<String> names = new ArrayList<>();
        List<Map<String, Object>> colInfo = new ArrayList<>();
        for (Object o : (List<?>) cols.get("rows")) {
            List<?> row = (List<?>) o;
            names.add(String.valueOf(row.get(0)));
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("name", row.get(0));
            c.put("type", row.get(1));
            c.put("key", row.get(3));
            colInfo.add(c);
        }
        if (names.isEmpty()) throw new ApiError(404, tr("Нет такой таблицы"));
        String where = "";
        if (!q.isBlank()) {
            StringBuilder cc = new StringBuilder();
            for (String c : names) cc.append(cc.length() > 0 ? "," : "").append('`').append(c).append('`');
            where = " WHERE CONCAT_WS(' '," + cc + ") LIKE " + lit("%" + q.replace("%", "\\%").replace("_", "\\_") + "%");
        }
        Map<String, Object> cnt = run("SELECT COUNT(*) FROM `" + name + "`" + where, 1);
        long total = Long.parseLong(String.valueOf(((List<?>) ((List<?>) cnt.get("rows")).get(0)).get(0)));
        Map<String, Object> data = run("SELECT * FROM `" + name + "`" + where + " LIMIT " + Math.max(1, Math.min(limit, 500))
                + " OFFSET " + Math.max(0, offset), 500);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("table", name);
        m.put("columns", colInfo);
        m.put("total", total);
        m.put("rows", data.get("rows"));
        return m;
    }

    // ------------------------------------------------------------ console

    private static String firstWord(String sql) {
        String t = sql.trim();
        int i = 0;
        while (i < t.length() && Character.isLetter(t.charAt(i))) i++;
        return t.substring(0, i).toLowerCase();
    }

    /** One statement only, no comments (outside string literals). Returns the statement without trailing ';'. */
    private static String single(String sql) {
        String t = sql.trim();
        char q = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (q != 0) {
                if (c == '\\') i++;
                else if (c == q) q = 0;
                continue;
            }
            if (c == '\'' || c == '"' || c == '`') q = c;
            else if (c == '#' || (c == '-' && i + 1 < t.length() && t.charAt(i + 1) == '-') || (c == '/' && i + 1 < t.length() && t.charAt(i + 1) == '*'))
                throw new ApiError(400, tr("Комментарии в запросе не поддерживаются"));
            else if (c == ';') {
                if (t.substring(i + 1).isBlank()) return t.substring(0, i).trim();
                throw new ApiError(400, tr("Один запрос за раз"));
            }
        }
        if (q != 0) throw new ApiError(400, tr("Не закрыта кавычка"));
        return t;
    }

    public Map<String, Object> query(String sql, boolean write, boolean confirm) throws Exception {
        String s = single(sql);
        String w = firstWord(s);
        boolean isRead = List.of("select", "show", "describe", "desc", "explain").contains(w);
        boolean isWrite = List.of("update", "insert", "delete", "replace").contains(w);
        if (!isRead && !isWrite) throw new ApiError(400, tr("Разрешены SELECT / SHOW / DESCRIBE / EXPLAIN и (в режиме записи) UPDATE / INSERT / DELETE / REPLACE"));
        String low = s.toLowerCase();
        if (low.contains("into outfile") || low.contains("into dumpfile") || low.contains("load_file")) throw new ApiError(400, tr("Работа с файлами запрещена"));
        if (isRead) {
            Map<String, Object> r = run("SET SESSION TRANSACTION READ ONLY; " + s, 1000);
            r.put("kind", "read");
            return r;
        }
        if (!write || !confirm) throw new ApiError(400, tr("Изменение данных: включите режим записи и подтвердите"));
        needUp();
        // a fresh backup first, unless one was made in the last 10 minutes
        long newest = 0;
        for (Map<String, Object> b : backups()) newest = Math.max(newest, ((Number) b.get("mtime")).longValue());
        String backup = null;
        if (System.currentTimeMillis() - newest > 10 * 60_000L) backup = backup(tr("перед-запросом"));
        Map<String, Object> r = run(s + "; SELECT ROW_COUNT() AS affected", 1);
        r.put("kind", "write");
        r.put("backup", backup);
        action("sql", s.length() > 500 ? s.substring(0, 500) + "…" : s, r);
        return r;
    }

    // ----------------------------------------------------------- characters

    public Map<String, Object> characters(String q) throws Exception {
        String where = q.isBlank() ? "" : " WHERE char_name LIKE " + lit("%" + q + "%") + " OR account_name LIKE " + lit("%" + q + "%");
        Map<String, Object> r = run("SELECT charId, char_name, account_name, level, classid, online, accesslevel FROM characters" + where
                + " ORDER BY online DESC, level DESC, char_name LIMIT 300", 300);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("columns", r.get("columns"));
        m.put("rows", r.get("rows"));
        return m;
    }

    /** accesslevel: 0 = player, 100 = GM (as in the README). Only for characters that are offline. */
    public Map<String, Object> setAccess(long charId, int level) throws Exception {
        if (level != 0 && level != 100) throw new ApiError(400, tr("Допустимо 0 (игрок) или 100 (GM)"));
        Map<String, Object> r = run("SELECT char_name, online FROM characters WHERE charId=" + charId, 1);
        List<?> rows = (List<?>) r.get("rows");
        if (rows.isEmpty()) throw new ApiError(404, tr("Нет такого персонажа"));
        List<?> row = (List<?>) rows.get(0);
        if (!"0".equals(String.valueOf(row.get(1)))) throw new ApiError(409, tr("Персонаж в игре — сначала выйдите из игры (иначе сервер перезапишет изменение)"));
        Map<String, Object> w = run("UPDATE characters SET accesslevel=" + level + " WHERE charId=" + charId + "; SELECT ROW_COUNT() AS affected", 1);
        action("access", row.get(0) + " → " + level, w);
        return characters(String.valueOf(row.get(0)));
    }

    // -------------------------------------------------------------- backups

    public List<Map<String, Object>> backups() throws IOException {
        List<Map<String, Object>> out = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(backupDir(), "*.sql")) {
            for (Path p : ds) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("file", p.getFileName().toString());
                m.put("size", Files.size(p));
                m.put("mtime", p.toFile().lastModified());
                out.add(m);
            }
        }
        out.sort((a, b) -> Long.compare(((Number) b.get("mtime")).longValue(), ((Number) a.get("mtime")).longValue()));
        return out;
    }

    public String backup(String label) throws Exception {
        needUp();
        String clean = label == null ? "" : label.replaceAll("[^A-Za-zА-Яа-яІіЇїЄє0-9_-]", "");
        String file = secrets.database() + "-" + STAMP.format(LocalDateTime.now()) + (clean.isEmpty() ? "" : "-" + clean) + ".sql";
        Path target = backupDir().resolve(file);
        Path tmp = backupDir().resolve(file + ".part");
        ProcessBuilder pb = base("mariadb-dump.exe", List.of("--single-transaction", "--routines", "--default-character-set=utf8mb4", secrets.database()));
        pb.redirectOutput(tmp.toFile());
        Path err = dataDir.resolve("logs").resolve("db-client.err");
        Files.createDirectories(err.getParent());
        pb.redirectError(err.toFile());
        Process p = pb.start();
        if (!p.waitFor(10, java.util.concurrent.TimeUnit.MINUTES) || p.exitValue() != 0) {
            p.destroyForcibly();
            Files.deleteIfExists(tmp);
            throw new ApiError(500, tr("Не удалось сделать дамп: {0}", Files.isRegularFile(err) ? Files.readString(err, StandardCharsets.UTF_8).trim() : ""));
        }
        Files.move(tmp, target);
        action("backup", file, null);
        return file;
    }

    public Map<String, Object> restore(String file) throws Exception {
        needUp();
        if (ctl.isUp("game") || ctl.isUp("login")) throw new ApiError(409, tr("Остановите GameServer и LoginServer перед восстановлением базы"));
        Path src = null;
        for (Map<String, Object> b : backups()) if (b.get("file").equals(file)) src = backupDir().resolve(file);
        if (src == null) throw new ApiError(404, tr("Нет такой копии"));
        String safety = backup(tr("до-восстановления"));
        ProcessBuilder pb = base("mariadb.exe", List.of("--default-character-set=utf8mb4", secrets.database()));
        pb.redirectInput(src.toFile());
        Path err = dataDir.resolve("logs").resolve("db-client.err");
        pb.redirectError(err.toFile());
        pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
        Process p = pb.start();
        if (!p.waitFor(15, java.util.concurrent.TimeUnit.MINUTES) || p.exitValue() != 0) {
            p.destroyForcibly();
            throw new ApiError(500, tr("Восстановление не удалось: {0} (копия до восстановления: {1})", Files.readString(err, StandardCharsets.UTF_8).trim(), safety));
        }
        action("restore", file, null);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("restored", file);
        m.put("safety", safety);
        return m;
    }

    // -------------------------------------------------------------- actions

    private synchronized void action(String kind, String what, Map<String, Object> result) throws IOException {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("time", LocalDateTime.now().withNano(0).toString());
        e.put("kind", kind);
        e.put("what", what);
        if (result != null && result.get("rows") instanceof List<?> l && !l.isEmpty() && l.get(0) instanceof List<?> r0 && !r0.isEmpty())
            e.put("affected", r0.get(0));
        Files.writeString(dataDir.resolve("db-actions.jsonl"), Json.write(e) + "\n", StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    public List<Object> actions() throws IOException {
        File f = dataDir.resolve("db-actions.jsonl").toFile();
        List<Object> out = new ArrayList<>();
        if (!f.isFile()) return out;
        List<String> lines = Files.readAllLines(f.toPath(), StandardCharsets.UTF_8);
        for (int i = Math.max(0, lines.size() - 50); i < lines.size(); i++) {
            if (!lines.get(i).isBlank()) out.add(Json.parseObject(lines.get(i)));
        }
        java.util.Collections.reverse(out);
        return out;
    }
}

// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.Config;
import l2studio.core.History;
import l2studio.http.WebServer.ApiError;
import l2studio.tex.TexStore;

import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Server HTML (game/data/html): file list, read/save with backup, and a linter calibrated on the real files.
 * Facts taken from the server itself: AbstractHtmlPacket cuts a page at 17 200 characters; admin command
 * "//reload html [file]" reloads the cache; NPC links are bypass commands (npc_%objectId%_Link / _Chat / _multisell / _Buy).
 */
public final class HtmlStudio {

    static final int MAX = 17200;
    static final Set<String> CLOSE = Set.of("html", "body", "head", "title", "table", "tr", "td", "font", "a", "center");
    static final Set<String> VOID = Set.of("br", "br1", "img", "button", "edit", "combobox", "multiedit");
    static final Pattern TAG = Pattern.compile("<(/?)([a-zA-Z][a-zA-Z0-9]*)([^>]*)>");
    static final Pattern ATTR = Pattern.compile("([a-zA-Z_]+)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>\"']+))");

    public enum Code {
        TOO_LONG("error", tr("Страница длиннее 17 200 символов"),
                tr("Сервер (AbstractHtmlPacket) обрезает страницу на 17 200 символах: хвост пропадёт, теги останутся незакрытыми. Разбейте страницу на две.")),
        LINK_MISSING("error", tr("Ссылка ведёт в никуда"),
                tr("Кнопка или ссылка зовёт файл html, мультиселл или магазин, которого нет на сервере: игрок получит пустую страницу или ошибку.")),
        TEXTURE_MISSING("warn", tr("Текстуры нет в клиенте"),
                tr("src, back, fore или background ссылаются на текстуру, которой нет в пакетах клиента: на её месте в игре пусто. Проверка работает, когда индекс текстур готов.")),
        UNCLOSED("warn", tr("Тег не закрыт"),
                tr("Открыт table/tr/td/font/a/center/…, а закрывающего тега нет или он стоит не там. Клиент разбирает такой html терпимо, но вёрстка может поехать.")),
        STRAY_CLOSE("warn", tr("Лишний закрывающий тег"), tr("Закрывающий тег без открывающего: клиент его игнорирует, но это почти всегда опечатка.")),
        UNKNOWN_TAG("warn", tr("Неизвестный тег"),
                tr("Тег не встречается ни в одном из оригинальных файлов сервера (используются html, head, title, body, table, tr, td, font, a, center, br, br1, img, button, edit, combobox, multiedit). Клиент HF его, скорее всего, не поддерживает.")),
        NO_HTML("info", tr("Нет тега <html>"), tr("Страница без <html> — сервер оборачивает её сам; в оригинальных файлах так не принято.")),
        BUTTON_SIZE("info", tr("Кнопка без размера"), tr("У button нет width и height: в окне клиента кнопка может не нарисоваться."));

        final String sev, title, hint;

        Code(String sev, String title, String hint) {
            this.sev = sev;
            this.title = title;
            this.hint = hint;
        }
    }

    private final Config config;
    private final History history;
    private final TexStore tex;

    private List<String> files = List.of();                 // relative paths, sorted
    private Map<String, Integer> ids = Map.of();
    private Set<String> namesLower = Set.of();               // all file names, lowercase
    private Set<String> pathsLower = Set.of();               // all relative paths, lowercase
    private Set<String> multisells = Set.of(), buylists = Set.of();
    private String stamp = "";
    private long stampAt;
    private Set<String> texKeys;
    private long texKeysAt;

    public HtmlStudio(Config config, History history, TexStore tex) {
        this.config = config;
        this.history = history;
        this.tex = tex;
    }

    private Path dataDir() {
        return config.serverDir().resolve("game").resolve("data");
    }

    private Path htmlDir() {
        return dataDir().resolve("html");
    }

    private synchronized void ensure() throws Exception {
        if (config.serverProblem() != null) throw new ApiError(503, tr("Сервер: {0}", config.serverProblem()));
        long now = System.currentTimeMillis();
        if (!files.isEmpty() && now - stampAt < 1500) return;
        Path root = htmlDir();
        if (!Files.isDirectory(root)) throw new ApiError(404, tr("Нет папки game\\data\\html"));
        List<String> list = new ArrayList<>();
        long latest = 0;
        try (Stream<Path> s = Files.walk(root)) {
            for (Path p : s.filter(Files::isRegularFile).toList()) {
                String n = p.getFileName().toString().toLowerCase(Locale.ROOT);
                if (!n.endsWith(".htm") && !n.endsWith(".html")) continue;
                list.add(root.relativize(p).toString().replace('\\', '/'));
                latest = Math.max(latest, Files.getLastModifiedTime(p).toMillis());
            }
        }
        String st = list.size() + "_" + latest + "_" + multiStamp();
        stampAt = now;
        if (st.equals(stamp)) return;
        list.sort(Comparator.comparing(x -> x.toLowerCase(Locale.ROOT)));
        Map<String, Integer> idm = new HashMap<>();
        Set<String> nm = new HashSet<>(), pl = new HashSet<>();
        for (int i = 0; i < list.size(); i++) {
            idm.put(list.get(i), i);
            pl.add(list.get(i).toLowerCase(Locale.ROOT));
            nm.add(list.get(i).substring(list.get(i).lastIndexOf('/') + 1).toLowerCase(Locale.ROOT));
        }
        files = list;
        ids = idm;
        pathsLower = pl;
        namesLower = nm;
        multisells = baseNames(dataDir().resolve("multisell"));
        buylists = baseNames(dataDir().resolve("buylists"));
        stamp = st;
    }

    private String multiStamp() throws Exception {
        long n = 0, t = 0;
        for (String d : List.of("multisell", "buylists")) {
            Path p = dataDir().resolve(d);
            if (!Files.isDirectory(p)) continue;
            try (Stream<Path> s = Files.walk(p)) {
                for (Path f : s.filter(Files::isRegularFile).toList()) {
                    n++;
                    t = Math.max(t, Files.getLastModifiedTime(f).toMillis());
                }
            }
        }
        return n + "_" + t;
    }

    private static Set<String> baseNames(Path dir) throws Exception {
        Set<String> out = new HashSet<>();
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path f : s.filter(Files::isRegularFile).toList()) {
                String n = f.getFileName().toString().toLowerCase(Locale.ROOT);
                if (n.endsWith(".xml")) out.add(n.substring(0, n.length() - 4));
            }
        }
        return out;
    }

    private synchronized Set<String> texKeys() {
        long now = System.currentTimeMillis();
        if (texKeys == null || now - texKeysAt > 30_000) {
            texKeys = tex.refKeys();
            texKeysAt = now;
        }
        return texKeys;
    }

    // ---------------------------------------------------------------- list / read / save

    public synchronized Map<String, Object> list(String q, int offset, int limit) throws Exception {
        ensure();
        String ql = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        List<Map<String, Object>> rows = new ArrayList<>();
        int total = 0;
        for (int i = 0; i < files.size(); i++) {
            String f = files.get(i);
            if (!ql.isEmpty() && !f.toLowerCase(Locale.ROOT).contains(ql)) continue;
            if (total >= offset && rows.size() < Math.min(limit, 500)) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", i);
                m.put("path", f);
                rows.add(m);
            }
            total++;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", total);
        out.put("all", files.size());
        out.put("rows", rows);
        return out;
    }

    private Path resolve(String rel) throws Exception {
        if (rel == null || rel.isEmpty()) throw new ApiError(400, tr("Нет пути файла"));
        Path root = htmlDir().toAbsolutePath().normalize();
        Path p = root.resolve(rel).normalize();
        String n = p.getFileName() == null ? "" : p.getFileName().toString().toLowerCase(Locale.ROOT);
        if (!p.startsWith(root) || (!n.endsWith(".htm") && !n.endsWith(".html"))) throw new ApiError(400, tr("Недопустимый путь: {0}", rel));
        if (!Files.isRegularFile(p)) throw new ApiError(404, tr("Нет файла {0}", rel));
        return p;
    }

    static String sha(byte[] b) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (byte x : MessageDigest.getInstance("SHA-1").digest(b)) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    /** UTF-8 text of the file or an error if the bytes are not valid UTF-8 (we never rewrite such files). */
    private static String decode(byte[] bytes, String rel) throws ApiError {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            throw new ApiError(422, tr("{0}: файл не в UTF-8 — студия его не открывает, чтобы не испортить символы", rel));
        }
    }

    public synchronized Map<String, Object> read(String path, int id) throws Exception {
        ensure();
        String rel = path;
        if ((rel == null || rel.isEmpty()) && id >= 0 && id < files.size()) rel = files.get(id);
        Path p = resolve(rel);
        byte[] bytes = Files.readAllBytes(p);
        String text = decode(bytes, rel);
        String rel2 = htmlDir().toAbsolutePath().normalize().relativize(p).toString().replace('\\', '/');
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("path", rel2);
        m.put("id", ids.getOrDefault(rel2, -1));
        m.put("hash", sha(bytes));
        m.put("crlf", text.contains("\r\n"));
        m.put("text", text.replace("\r\n", "\n"));
        m.put("length", text.length());
        m.putAll(lint(text.replace("\r\n", "\n"), rel2));
        return m;
    }

    public synchronized Map<String, Object> save(String path, String text, String hash) throws Exception {
        ensure();
        Path p = resolve(path);
        byte[] cur = Files.readAllBytes(p);
        String old = decode(cur, path);
        if (hash != null && !hash.isEmpty() && !hash.equals(sha(cur)))
            throw new ApiError(409, tr("Файл изменён снаружи после того, как вы его открыли. Закройте и откройте его заново, чтобы не затереть чужие правки."));
        boolean crlf = old.contains("\r\n");
        String body = text.replace("\r\n", "\n");
        if (crlf) body = body.replace("\n", "\r\n");
        if (body.equals(old)) throw new ApiError(400, tr("Нет изменений"));
        final byte[] out = body.getBytes(StandardCharsets.UTF_8);
        Map<String, Object> e = history.write(p, "server", "edit", "HTML " + path, f -> Files.write(f, out));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("history", e);
        r.put("hash", sha(out));
        r.put("next", List.of(tr("Сервер: в игре GM-командой //reload html {0} (или //reload html — весь кэш)", path)));
        return r;
    }

    /** PNG of a texture by client reference (for the preview): "L2UI_CT1.Button_DF". */
    public byte[] textureByRef(String ref) throws Exception {
        Map<String, Object> m = tex.resolve(ref == null ? "" : ref);
        if (m == null) throw new ApiError(404, tr("Текстура не найдена: {0}", ref));
        return tex.image((String) m.get("pkg"), (String) m.get("name"), 0, l2studio.tex.TexCodec.Mode.RGBA);
    }

    // ---------------------------------------------------------------- lint

    record Issue(Code code, int line, String text) {
    }

    static int lineOf(int[] starts, int pos) {
        int lo = 0, hi = starts.length - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (starts[mid] <= pos) lo = mid;
            else hi = mid - 1;
        }
        return lo + 1;
    }

    static Map<String, String> attrs(String s) {
        Map<String, String> m = new LinkedHashMap<>();
        Matcher a = ATTR.matcher(s);
        while (a.find()) m.putIfAbsent(a.group(1).toLowerCase(Locale.ROOT), a.group(2) != null ? a.group(2) : a.group(3) != null ? a.group(3) : a.group(4));
        return m;
    }

    /** Lint a text (also the unsaved editor buffer). path = relative file path or "" for a new page. */
    public synchronized Map<String, Object> lint(String text, String path) throws Exception {
        ensure();
        String t = text.replace("\r\n", "\n");
        int[] starts;
        {
            List<Integer> st = new ArrayList<>();
            st.add(0);
            for (int i = 0; i < t.length(); i++) if (t.charAt(i) == '\n') st.add(i + 1);
            starts = st.stream().mapToInt(Integer::intValue).toArray();
        }
        List<Issue> issues = new ArrayList<>();
        List<Map<String, Object>> links = new ArrayList<>();
        Set<String> keys = texKeys();

        if (t.length() > MAX) issues.add(new Issue(Code.TOO_LONG, lineOf(starts, MAX), tr("{0} символов, лимит {1}: обрежется после строки {2}", t.length(), MAX, lineOf(starts, MAX))));
        if (!t.toLowerCase(Locale.ROOT).contains("<html")) issues.add(new Issue(Code.NO_HTML, 1, ""));

        String fname = path.substring(path.lastIndexOf('/') + 1);
        Matcher idm = Pattern.compile("^(\\d+)(?:-|\\.)").matcher(fname);
        String npcId = idm.find() ? idm.group(1) : null;
        String dir = path.contains("/") ? path.substring(0, path.lastIndexOf('/') + 1) : "";

        // blank out comments so tags inside are ignored
        StringBuilder cleaned = new StringBuilder(t);
        Matcher cm = Pattern.compile("<!--.*?-->", Pattern.DOTALL).matcher(t);
        while (cm.find()) for (int i = cm.start(); i < cm.end(); i++) if (cleaned.charAt(i) != '\n') cleaned.setCharAt(i, ' ');

        record Open(String name, int line) {
        }
        List<Open> stack = new ArrayList<>();
        Matcher m = TAG.matcher(cleaned);
        Set<String> seenUnknown = new HashSet<>();
        while (m.find()) {
            boolean closing = !m.group(1).isEmpty();
            String name = m.group(2).toLowerCase(Locale.ROOT);
            int line = lineOf(starts, m.start());
            if (!CLOSE.contains(name) && !VOID.contains(name)) {
                if (seenUnknown.add(name)) issues.add(new Issue(Code.UNKNOWN_TAG, line, "<" + name + ">"));
                continue;
            }
            if (closing) {
                if (VOID.contains(name)) continue;
                int at = -1;
                for (int i = stack.size() - 1; i >= 0; i--) if (stack.get(i).name().equals(name)) {
                    at = i;
                    break;
                }
                if (at < 0) {
                    issues.add(new Issue(Code.STRAY_CLOSE, line, "</" + name + ">"));
                    continue;
                }
                for (int i = stack.size() - 1; i > at; i--) issues.add(new Issue(Code.UNCLOSED, stack.get(i).line(), tr("<{0}> не закрыт до </{1}> (строка {2})", stack.get(i).name(), name, line)));
                while (stack.size() > at) stack.remove(stack.size() - 1);
                continue;
            }
            if (CLOSE.contains(name)) stack.add(new Open(name, line));
            Map<String, String> at = attrs(m.group(3));
            if (name.equals("button") && (!at.containsKey("width") || !at.containsKey("height"))) issues.add(new Issue(Code.BUTTON_SIZE, line, at.getOrDefault("value", "")));
            if (keys != null) {
                for (String a : List.of("src", "back", "fore", "background")) {
                    String v = at.get(a);
                    if (v == null || v.isBlank() || !v.contains(".") || v.contains("%")) continue; // %VAR% is filled in by the server
                    if (!keys.contains(v.trim().toLowerCase(Locale.ROOT))) issues.add(new Issue(Code.TEXTURE_MISSING, line, a + "=\"" + v + "\""));
                }
            }
            String act = at.get("action");
            if (act != null && act.trim().toLowerCase(Locale.ROOT).startsWith("bypass")) {
                String cmd = act.trim().substring(6).trim();
                if (cmd.startsWith("-h ")) cmd = cmd.substring(3).trim();
                String[] parts = cmd.split("\\s+", 2);
                String head = parts[0].replace("%objectId%", "").replaceFirst("^npc__?", "").toLowerCase(Locale.ROOT);
                String arg = parts.length > 1 ? parts[1].trim() : "";
                String label = at.getOrDefault("value", "");
                String kind = "other", target = cmd, openPath = null;
                Boolean ok = null;
                switch (head) {
                    case "link" -> {
                        kind = "html";
                        target = arg;
                        String low = arg.toLowerCase(Locale.ROOT);
                        ok = pathsLower.contains(low);
                        if (ok) openPath = files.get(ids.get(canon(low)));
                    }
                    case "chat" -> {
                        kind = "chat";
                        target = arg;
                        if (npcId != null && arg.matches("-?\\d+")) {
                            int n = Integer.parseInt(arg);
                            String file = npcId + (n == 0 ? "" : "-" + n) + ".htm";
                            target = file;
                            ok = namesLower.contains(file) || namesLower.contains(file + "l");
                            if (ok) openPath = sameDirOrAny(dir, file);
                        }
                    }
                    case "multisell", "exc_multisell" -> {
                        kind = "multisell";
                        target = "multisell/" + arg + ".xml";
                        ok = multisells.contains(arg.toLowerCase(Locale.ROOT));
                    }
                    case "buy" -> {
                        kind = "buylist";
                        target = "buylists/" + arg + ".xml";
                        ok = buylists.contains(arg.toLowerCase(Locale.ROOT));
                    }
                    default -> {
                    }
                }
                if (ok != null && !ok) issues.add(new Issue(Code.LINK_MISSING, line, target + (label.isEmpty() ? "" : tr("  (кнопка «{0}»)", label))));
                if (links.size() < 300) {
                    Map<String, Object> l = new LinkedHashMap<>();
                    l.put("line", line);
                    l.put("kind", kind);
                    l.put("target", target);
                    l.put("ok", ok);
                    l.put("path", openPath);
                    links.add(l);
                }
            }
        }
        for (Open o : stack) issues.add(new Issue(Code.UNCLOSED, o.line(), tr("<{0}> не закрыт", o.name())));
        issues.sort(Comparator.comparingInt(Issue::line));

        List<Map<String, Object>> out = new ArrayList<>();
        for (Issue i : issues) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("code", i.code().name());
            o.put("sev", i.code().sev);
            o.put("title", i.code().title);
            o.put("hint", i.code().hint);
            o.put("line", i.line());
            o.put("text", i.text());
            out.add(o);
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("issues", out);
        res.put("links", links);
        res.put("length", t.length());
        res.put("max", MAX);
        res.put("texturesChecked", keys != null);
        res.put("npcId", npcId == null ? null : Integer.valueOf(npcId));
        return res;
    }

    /** Lowercased path -> the real path key in `ids`. */
    private String canon(String lower) {
        for (String f : files) if (f.toLowerCase(Locale.ROOT).equals(lower)) return f;
        return lower;
    }

    private String sameDirOrAny(String dir, String fileLower) {
        String want = (dir + fileLower).toLowerCase(Locale.ROOT);
        String any = null;
        for (String f : files) {
            String l = f.toLowerCase(Locale.ROOT);
            if (l.equals(want)) return f;
            if (any == null && l.endsWith("/" + fileLower)) any = f;
            if (any == null && l.equals(fileLower)) any = f;
        }
        return any;
    }

    /** Whole-tree report: summary per code, or the files of one code. */
    public synchronized Map<String, Object> check(String code, int offset, int limit) throws Exception {
        ensure();
        Map<String, Object> out = new LinkedHashMap<>();
        Map<String, List<Object[]>> byCode = new LinkedHashMap<>();
        for (Code c : Code.values()) byCode.put(c.name(), new ArrayList<>());
        int bad = 0;
        for (String f : files) {
            Path p = htmlDir().resolve(f);
            String text;
            try {
                text = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(Files.readAllBytes(p))).toString();
            } catch (Exception e) {
                bad++;
                continue;
            }
            Map<String, Object> l = lint(text, f);
            for (Object o : (List<?>) l.get("issues")) {
                @SuppressWarnings("unchecked") Map<String, Object> im = (Map<String, Object>) o;
                byCode.get((String) im.get("code")).add(new Object[]{f, im.get("line"), im.get("text")});
            }
        }
        if (code == null || code.isEmpty()) {
            List<Map<String, Object>> sum = new ArrayList<>();
            for (Code c : Code.values()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("code", c.name());
                m.put("sev", c.sev);
                m.put("title", c.title);
                m.put("hint", c.hint);
                m.put("count", byCode.get(c.name()).size());
                Set<Object> fs = new HashSet<>();
                for (Object[] o : byCode.get(c.name())) fs.add(o[0]);
                m.put("files", fs.size());
                sum.add(m);
            }
            out.put("summary", sum);
            out.put("files", files.size());
            out.put("notUtf8", bad);
            out.put("texturesChecked", texKeys() != null);
            return out;
        }
        Code c;
        try {
            c = Code.valueOf(code);
        } catch (IllegalArgumentException e) {
            throw new ApiError(400, tr("Нет такой проверки: {0}", code));
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        List<Object[]> all = byCode.get(c.name());
        for (int i = Math.max(0, offset); i < Math.min(all.size(), offset + Math.min(limit, 1000)); i++) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("path", all.get(i)[0]);
            m.put("line", all.get(i)[1]);
            m.put("text", all.get(i)[2]);
            rows.add(m);
        }
        out.put("code", c.name());
        out.put("hint", c.hint);
        out.put("total", all.size());
        out.put("rows", rows);
        return out;
    }
}

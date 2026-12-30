// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.Config;
import l2studio.core.History;
import l2studio.http.WebServer.ApiError;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Quest numbers. Quests are Java scripts, not data, so the logic is out of reach; what an administrator really changes is
 * the numbers: minimum level, item counts, drop chances (static final constants) and the literals of the reward calls
 * (giveAdena, addExpAndSp, rewardItems, giveItems). Only the digits of one literal are replaced, the rest of the file stays as it is.
 * The server compiles scripts when it starts, a replaced number keeps the file valid.
 */
public final class QuestEditor {
    private static final Pattern CONST = Pattern.compile("^(\\s*(?:(?:private|public|protected)\\s+)?static\\s+final\\s+)(int|long|double|float)(\\s+)(\\w+)(\\s*=\\s*)(-?\\d+(?:\\.\\d+)?)([LlFfDd]?)(\\s*;.*)$");
    private static final Pattern CALL = Pattern.compile("\\b(giveAdena|addExpAndSp|rewardItems|giveItems)\\s*\\(");
    private static final Pattern LITERAL = Pattern.compile("(-?\\d+)([Ll]?)");
    private static final Pattern SUPER_ID = Pattern.compile("super\\s*\\(\\s*(\\d+)");
    private static final Pattern TITLE = Pattern.compile("/\\*\\*\\s*\\R?\\s*\\*\\s*([^\\r\\n@]+)");
    private static final Pattern PARAM_NAME = Pattern.compile("(?i)(LEVEL|COUNT|CHANCE|AMOUNT|REWARD|ADENA|EXP|SP|RATE|TIME|DELAY|DISTANCE|RADIUS|LIMIT|NUM|MAX|MIN|PRICE|COST)");
    /** which argument of the call holds a number a person would want to change */
    private static final Map<String, int[]> ARGS = Map.of("giveAdena", new int[]{1}, "addExpAndSp", new int[]{1, 2}, "rewardItems", new int[]{2}, "giveItems", new int[]{2});

    private final Config config;
    private final NpcIndex npcs;
    private final History history;

    private String cacheKey;
    private List<Quest> cache = List.of();

    public QuestEditor(Config config, NpcIndex npcs, History history) {
        this.config = config;
        this.npcs = npcs;
        this.history = history;
    }

    record Quest(String file, String folder, int id, String name, int minLevel, int numbers, int rewards) {
    }

    private Path root() {
        return config.serverDir().resolve("game").resolve("data").resolve("scripts").resolve("quests");
    }

    private String rel(Path p) {
        return root().relativize(p).toString().replace('\\', '/');
    }

    private Path script(String file) {
        if (file == null || !file.endsWith(".java") || file.contains("..") || file.contains("\\") || file.startsWith("/")) throw new ApiError(400, tr("Файл: только скрипт квеста (.java) в data/scripts/quests"));
        Path p = root().resolve(file).normalize();
        if (!p.startsWith(root().normalize()) || !Files.isRegularFile(p)) throw new ApiError(404, tr("Нет файла {0}", file));
        return p;
    }

    private synchronized void load() throws IOException {
        Path root = root();
        if (!Files.isDirectory(root)) {
            cache = List.of();
            return;
        }
        List<Path> files;
        try (Stream<Path> s = Files.walk(root)) {
            files = s.filter(p -> p.getFileName().toString().matches("Q\\d+_.*\\.java")).sorted().toList();
        }
        StringBuilder k = new StringBuilder().append(History.version);
        for (Path p : files) k.append('|').append(Files.size(p)).append('_').append(Files.getLastModifiedTime(p).toMillis());
        if (k.toString().equals(cacheKey)) return;
        List<Quest> out = new ArrayList<>();
        for (Path p : files) {
            String text = Files.readString(p, StandardCharsets.UTF_8);
            Matcher sid = SUPER_ID.matcher(text);
            int id = sid.find() ? Integer.parseInt(sid.group(1)) : Integer.parseInt(p.getFileName().toString().replaceAll("^Q0*(\\d+)_.*", "$1"));
            Matcher t = TITLE.matcher(text);
            String name = t.find() ? t.group(1).trim() : "";
            if (name.length() < 3 || !name.matches(".*[A-Za-z].*")) name = p.getFileName().toString().replaceAll("^Q\\d+_|\\.java$", "").replaceAll("([a-z])([A-Z])", "$1 $2") + " (" + id + ")";
            int min = 0, nums = 0, rewards = 0;
            for (String line : text.split("\\R")) {
                Matcher c = CONST.matcher(line);
                if (c.matches()) {
                    if (c.group(4).equals("MIN_LEVEL")) min = (int) Double.parseDouble(c.group(6));
                    if (isParam(c.group(4))) nums++;
                }
                Matcher m = CALL.matcher(line);
                while (m.find()) rewards++;
            }
            out.add(new Quest(rel(p), p.getParent().getFileName().toString(), id, name, min, nums, rewards));
        }
        cache = out;
        cacheKey = k.toString();
    }

    private static boolean isParam(String name) {
        return PARAM_NAME.matcher(name).find();
    }

    /** Script file -> quest name, for links from other sections. */
    public synchronized Map<String, String> names() throws IOException {
        load();
        Map<String, String> m = new LinkedHashMap<>();
        for (Quest x : cache) m.put(x.file, x.name);
        return m;
    }

    public synchronized Map<String, Object> list(String q, int offset, int limit) throws IOException {
        load();
        String s = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        List<Quest> sel = new ArrayList<>();
        for (Quest x : cache)
            if (s.isEmpty() || x.name.toLowerCase(Locale.ROOT).contains(s) || String.valueOf(x.id).equals(s) || x.file.toLowerCase(Locale.ROOT).contains(s)) sel.add(x);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total", sel.size());
        m.put("all", cache.size());
        List<Object> rows = new ArrayList<>();
        int end = Math.min(sel.size(), Math.max(0, offset) + Math.max(1, Math.min(limit, 500)));
        for (int i = Math.max(0, offset); i < end; i++) {
            Quest x = sel.get(i);
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("file", x.file);
            r.put("id", x.id);
            r.put("name", x.name);
            r.put("minLevel", x.minLevel);
            r.put("numbers", x.numbers);
            r.put("rewards", x.rewards);
            rows.add(r);
        }
        m.put("rows", rows);
        return m;
    }

    private static List<String> args(String line, int open, int[] endOut) {
        List<String> out = new ArrayList<>();
        int depth = 1, from = open;
        boolean str = false;
        for (int i = open; i < line.length(); i++) {
            char c = line.charAt(i);
            if (str) {
                if (c == '\\') i++;
                else if (c == '"') str = false;
                continue;
            }
            if (c == '"') str = true;
            else if (c == '(') depth++;
            else if (c == ')' && --depth == 0) {
                out.add(line.substring(from, i));
                endOut[0] = i;
                return out;
            } else if (c == ',' && depth == 1) {
                out.add(line.substring(from, i));
                from = i + 1;
            }
        }
        return null;
    }

    /** Card of one quest: numbers, reward calls with literals, the rest of the constants (ids). */
    public synchronized Map<String, Object> card(String file) throws Exception {
        Path p = script(file);
        String text = Files.readString(p, StandardCharsets.UTF_8);
        String[] lines = text.split("\\R", -1);
        Map<String, Long> consts = new HashMap<>();
        List<Object> params = new ArrayList<>(), others = new ArrayList<>(), calls = new ArrayList<>();
        for (int i = 0; i < lines.length; i++) {
            Matcher c = CONST.matcher(lines[i]);
            if (!c.matches()) continue;
            if (!c.group(2).equals("double") && !c.group(2).equals("float")) consts.put(c.group(4), (long) Double.parseDouble(c.group(6)));
        }
        for (int i = 0; i < lines.length; i++) {
            Matcher c = CONST.matcher(lines[i]);
            if (c.matches()) {
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("line", i + 1);
                r.put("type", c.group(2));
                r.put("name", c.group(4));
                r.put("value", c.group(6) + c.group(7));
                (isParam(c.group(4)) ? params : others).add(r);
            }
            Matcher m = CALL.matcher(lines[i]);
            int k = 0;
            while (m.find()) {
                int[] end = new int[1];
                List<String> a = args(lines[i], m.end(), end);
                int my = k++;
                if (a == null) continue;
                String fn = m.group(1);
                List<Object> editable = new ArrayList<>();
                for (int idx : ARGS.get(fn)) {
                    if (idx >= a.size()) continue;
                    Matcher lit = LITERAL.matcher(a.get(idx).trim());
                    if (lit.matches()) editable.add(Map.of("arg", idx, "value", a.get(idx).trim()));
                }
                if (editable.isEmpty()) continue;
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("line", i + 1);
                r.put("call", fn);
                r.put("k", my);
                r.put("text", lines[i].trim());
                r.put("editable", editable);
                if (!fn.equals("giveAdena") && !fn.equals("addExpAndSp") && a.size() > 1) {
                    String id = a.get(1).trim();
                    Long v = id.matches("\\d+") ? Long.valueOf(id) : consts.get(id);
                    if (v != null) {
                        String[] ni = null;
                        try {
                            ni = npcs.itemIndex().nameIcon(v.intValue());
                        } catch (Exception e) {
                            // the name is a convenience only: without the item index the card still works
                        }
                        r.put("item", Map.of("id", v, "name", ni == null ? "" : ni[0], "icon", ni == null || ni[1] == null ? "" : ni[1]));
                    }
                }
                calls.add(r);
            }
        }
        // rewards first (adena, experience, reward items), the many quest-item hand-outs after them
        List<String> rank = List.of("giveAdena", "addExpAndSp", "rewardItems", "giveItems");
        calls.sort((a, b) -> Integer.compare(rank.indexOf(((Map<?, ?>) a).get("call")), rank.indexOf(((Map<?, ?>) b).get("call"))));
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("file", file);
        res.put("params", params);
        res.put("others", others);
        res.put("calls", calls);
        return res;
    }

    // ------------------------------------------------------------------ editing

    private static String checkValue(String type, String raw) {
        String v = raw == null ? "" : raw.trim();
        boolean real = type.equals("double") || type.equals("float");
        if (real ? !v.matches("-?\\d+(\\.\\d+)?") : !v.matches("-?\\d{1,18}")) throw new ApiError(400, tr("Значение «{0}»: ожидается {1}", v, real ? tr("число") : tr("целое число")));
        if (type.equals("int") && Math.abs(Long.parseLong(v)) > Integer.MAX_VALUE) throw new ApiError(400, tr("Значение «{0}» не помещается в int", v));
        return v;
    }

    /**
     * body: {file, changes:[{line, name?: constant, old, value} | {line, call, k, arg, old, value}]}.
     * Every change is checked against the current text (line and old value) so a stale card cannot write over something else.
     */
    @SuppressWarnings("unchecked")
    public synchronized Map<String, Object> edit(Map<String, Object> body) throws Exception {
        String file = String.valueOf(body.get("file"));
        Path p = script(file);
        if (!(body.get("changes") instanceof List<?> ch) || ch.isEmpty()) throw new ApiError(400, tr("Нечего менять"));
        if (ch.size() > 200) throw new ApiError(400, tr("Слишком много правок за раз"));
        String text = Files.readString(p, StandardCharsets.UTF_8);
        // keep every line ending exactly as it was (a file may even mix them)
        List<String> seps = new ArrayList<>();
        Matcher sm = Pattern.compile("\\R").matcher(text);
        while (sm.find()) seps.add(sm.group());
        String[] lines = text.split("\\R", -1);
        List<String> what = new ArrayList<>();
        for (Object o : ch) {
            Map<String, Object> c = (Map<String, Object>) o;
            int ln = (int) Double.parseDouble(String.valueOf(c.get("line"))) - 1;
            if (ln < 0 || ln >= lines.length) throw new ApiError(409, tr("Строки {0} больше нет — обновите карточку", ln + 1));
            String old = String.valueOf(c.get("old")).trim();
            String line = lines[ln];
            if (c.get("call") == null) {
                Matcher m = CONST.matcher(line);
                if (!m.matches() || !m.group(4).equals(String.valueOf(c.get("name"))) || !(m.group(6) + m.group(7)).equals(old))
                    throw new ApiError(409, tr("Строка {0} уже другая (файл менялся) — обновите карточку", ln + 1));
                String v = checkValue(m.group(2), String.valueOf(c.get("value")));
                lines[ln] = m.group(1) + m.group(2) + m.group(3) + m.group(4) + m.group(5) + v + m.group(7) + m.group(8);
                what.add(m.group(4) + " = " + v);
            } else {
                String fn = String.valueOf(c.get("call"));
                int[] allowed = ARGS.get(fn);
                int arg = (int) Double.parseDouble(String.valueOf(c.get("arg"))), k = (int) Double.parseDouble(String.valueOf(c.get("k")));
                if (allowed == null || java.util.Arrays.stream(allowed).noneMatch(x -> x == arg)) throw new ApiError(400, tr("Этот аргумент править нельзя"));
                Matcher m = CALL.matcher(line);
                int seen = 0;
                boolean done = false;
                while (m.find()) {
                    if (seen++ != k || !m.group(1).equals(fn)) continue;
                    int[] end = new int[1];
                    List<String> a = args(line, m.end(), end);
                    if (a == null || arg >= a.size()) break;
                    String cur = a.get(arg), trimmed = cur.trim();
                    Matcher lit = LITERAL.matcher(trimmed);
                    if (!lit.matches() || !trimmed.equals(old)) break;
                    String v = checkValue("long", String.valueOf(c.get("value")));
                    int from = m.end();
                    for (int i = 0; i < arg; i++) from += a.get(i).length() + 1;
                    int lead = cur.length() - cur.stripLeading().length();
                    lines[ln] = line.substring(0, from + lead) + v + lit.group(2) + line.substring(from + lead + trimmed.length());
                    what.add(fn + " " + old + " → " + v);
                    done = true;
                    break;
                }
                if (!done) throw new ApiError(409, tr("Строка {0} уже другая (файл менялся) — обновите карточку", ln + 1));
            }
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.length; i++) sb.append(lines[i]).append(i < seps.size() ? seps.get(i) : "");
        String out = sb.toString();
        if (out.equals(text)) throw new ApiError(400, tr("Нет изменений"));
        Map<String, Object> h = history.write(p, "server", "edit", tr("Квест {0}: {1}", file.replaceAll("^.*/|\\.java$", ""), String.join("; ", what)), f -> Files.writeString(f, out, StandardCharsets.UTF_8));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("changed", ch.size());
        r.put("history", List.of(h));
        r.put("next", List.of(tr("Скрипты квестов компилируются при старте гейм-сервера — перезапустите его, чтобы число заработало.")));
        return r;
    }
}

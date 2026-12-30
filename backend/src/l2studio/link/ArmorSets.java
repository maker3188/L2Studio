// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.History;
import l2studio.http.WebServer.ApiError;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * armor sets (data/stats/armorsets/*.xml), as ArmorSetData of L2J Mobius HF reads them: one chest per set
 * (several {@code <chest>} = the last wins), the set is looked up by chest id (a second set with the same chest replaces the
 * first), legs / head / gloves / feet / shield are lists of alternatives, skills / shield_skill / enchant6skill, stat bonuses.
 * List with checks, edit one set (the whole {@code <set>} block is rewritten), create a set, delete a set.
 */
public final class ArmorSets {
    static final String DIR = "stats/armorsets";
    static final String NEW_FILE = DIR + "/studio.xml";
    static final List<String> PARTS = List.of("chest", "legs", "head", "gloves", "feet", "shield");
    static final List<String> SKILLS = List.of("skill", "shield_skill", "enchant6skill");
    static final List<String> STATS = List.of("str", "dex", "con", "int", "wit", "men");
    static final Map<String, Set<String>> BODY = Map.of(
            "chest", Set.of("chest", "onepiece", "alldress"), "legs", Set.of("legs"), "head", Set.of("head"),
            "gloves", Set.of("gloves"), "feet", Set.of("feet"), "shield", Set.of("lhand"));
    static final Map<String, String> PART_RU = Map.of("chest", tr("кираса"), "legs", tr("штаны"), "head", tr("шлем"), "gloves", tr("перчатки"), "feet", tr("сапоги"), "shield", tr("щит"));

    private final ItemIndex items;
    private final SkillIndex skills;
    private final History history;
    private final Path data;

    public ArmorSets(Path data, ItemIndex items, SkillIndex skills, History history) {
        this.data = data;
        this.items = items;
        this.skills = skills;
        this.history = history;
    }

    /** One parsed set. */
    static final class Set0 {
        String file, idAttr;
        int ordinal;
        final Map<String, List<Integer>> parts = new LinkedHashMap<>();
        final Map<String, List<int[]>> skills = new LinkedHashMap<>();
        final Map<String, Integer> stats = new LinkedHashMap<>();
        final List<Map<String, Object>> issues = new ArrayList<>();

        int chest() {
            List<Integer> c = parts.getOrDefault("chest", List.of());
            return c.isEmpty() ? 0 : c.get(c.size() - 1);
        }
    }

    private static String attr(String text, NpcEditor.El e, String name) {
        Matcher a = Pattern.compile("\\s" + Pattern.quote(name) + "\\s*=\\s*\"([^\"]*)\"").matcher(text);
        a.region(e.start, e.openEnd);
        return a.find() ? a.group(1).trim() : null;
    }

    private static int num(String s) {
        try {
            return s == null ? Integer.MIN_VALUE : Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return Integer.MIN_VALUE;
        }
    }

    private List<Path> files() throws Exception {
        Path dir = data.resolve(DIR);
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> p.toString().toLowerCase().endsWith(".xml")).sorted().toList();
        }
    }

    private static List<NpcEditor.El> setEls(String text) {
        int start = text.indexOf("<list");
        if (start < 0) return List.of();
        NpcEditor.El root = NpcEditor.tree(text, start, text.length());
        List<NpcEditor.El> out = new ArrayList<>();
        for (NpcEditor.El k : root.kids) if (k.name.equalsIgnoreCase("set")) out.add(k);
        return out;
    }

    private static Set0 parse(String rel, String text, NpcEditor.El s, int ord) {
        Set0 r = new Set0();
        r.file = rel;
        r.ordinal = ord;
        r.idAttr = attr(text, s, "id");
        for (NpcEditor.El k : s.kids) {
            if (PARTS.contains(k.name)) r.parts.computeIfAbsent(k.name, x -> new ArrayList<>()).add(num(attr(text, k, "id")));
            else if (SKILLS.contains(k.name)) r.skills.computeIfAbsent(k.name, x -> new ArrayList<>()).add(new int[]{num(attr(text, k, "id")), num(attr(text, k, "level"))});
            else if (STATS.contains(k.name)) r.stats.merge(k.name, num(attr(text, k, "val")), (a, b) -> a == Integer.MIN_VALUE || b == Integer.MIN_VALUE ? Integer.MIN_VALUE : a + b);
        }
        return r;
    }

    private List<Set0> loadAll() throws Exception {
        List<Set0> all = new ArrayList<>();
        for (Path p : files()) {
            String text = Files.readString(p, StandardCharsets.UTF_8);
            String rel = data.relativize(p).toString().replace('\\', '/');
            int ord = 0;
            for (NpcEditor.El s : setEls(text)) all.add(parse(rel, text, s, ord++));
        }
        return all;
    }

    private static void issue(Set0 s, String sev, String text) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sev", sev);
        m.put("text", text);
        s.issues.add(m);
    }

    private void check(List<Set0> all) throws Exception {
        Map<Integer, Set0> byChest = new HashMap<>();
        for (Set0 s : all) {
            int ch = s.chest();
            Set0 prev = ch == 0 ? null : byChest.put(ch, s);
            if (prev != null) {
                issue(prev, "error", tr("Кираса {0} есть и в сете {1} #{2} — тот загружается позже и заменяет этот сет целиком", ch, s.file, s.ordinal + 1));
                issue(s, "warn", tr("Заменяет сет {0} #{1} с той же кирасой {2}", prev.file, prev.ordinal + 1, ch));
            }
        }
        Map<Integer, Integer> levels = new HashMap<>();
        for (Map<String, Object> k : skills.serverSkills()) levels.put((Integer) k.get("id"), (Integer) k.get("levels"));
        for (Set0 s : all) {
            List<Integer> chests = s.parts.getOrDefault("chest", List.of());
            if (chests.isEmpty()) issue(s, "error", tr("Нет <chest> — сервер ищет сет по кирасе, этот сет никогда не включится"));
            if (chests.size() > 1) issue(s, "warn", tr("Несколько <chest>: сервер берёт только последнюю ({0}), остальные игнорируются", s.chest()));
            for (Map.Entry<String, List<Integer>> en : s.parts.entrySet()) {
                for (int id : en.getValue()) {
                    String part = PART_RU.get(en.getKey());
                    if (id == Integer.MIN_VALUE) {
                        issue(s, "error", tr("{0}: id не число", part));
                        continue;
                    }
                    ItemIndex.Entry e = items.entry(id);
                    if (e == null || e.srv == null) {
                        issue(s, "error", tr("{0} {1}: такого предмета нет на сервере", part, id));
                        continue;
                    }
                    String bp = e.srv.sets.get("bodypart");
                    if (!"Armor".equals(e.srv.type) && !"lhand".equals(bp)) issue(s, "error", tr("{0} {1} ({2}): это не броня ({3})", part, id, e.displayName(), e.srv.type));
                    else if (bp != null && !BODY.get(en.getKey()).contains(bp)) issue(s, "warn", tr("{0} {1} ({2}): надевается в слот «{3}», а в сете стоит как {4}", part, id, e.displayName(), bp, part));
                }
            }
            int ch = s.chest();
            ItemIndex.Entry ce = ch > 0 ? items.entry(ch) : null;
            String cbp = ce != null && ce.srv != null ? ce.srv.sets.get("bodypart") : null;
            if (("onepiece".equals(cbp) || "alldress".equals(cbp)) && !s.parts.getOrDefault("legs", List.of()).isEmpty())
                issue(s, "error", tr("Кираса {0} — цельный доспех ({1}), он освобождает слот штанов; а сет требует штаны — сет никогда не соберётся", ch, cbp));
            for (Map.Entry<String, List<int[]>> en : s.skills.entrySet()) {
                for (int[] sk : en.getValue()) {
                    Integer lv = levels.get(sk[0]);
                    if (lv == null) issue(s, "error", tr("{0} {1}: такого скилла нет на сервере", en.getKey(), sk[0]));
                    else if (sk[1] < 1 || sk[1] > lv) issue(s, "error", tr("{0} {1} ур. {2}: у скилла уровней {3}", en.getKey(), sk[0], sk[1], lv));
                }
            }
            if (s.skills.getOrDefault("shield_skill", List.of()).size() > 0 && s.parts.getOrDefault("shield", List.of()).isEmpty())
                issue(s, "warn", tr("Есть бонус за щит (shield_skill), но щитов в сете нет — бонус не включится"));
            if (s.skills.isEmpty() && s.stats.values().stream().allMatch(v -> v == 0)) issue(s, "warn", tr("Сет ничего не даёт: нет скиллов и бонусов к статам"));
            for (Map.Entry<String, Integer> st : s.stats.entrySet()) {
                if (st.getValue() == Integer.MIN_VALUE) issue(s, "error", tr("{0}: val не число", st.getKey()));
                else if (Math.abs(st.getValue()) > 10) issue(s, "warn", tr("{0} {1}{2} — необычно много (в оригинале ±1…3)", st.getKey().toUpperCase(), st.getValue() > 0 ? "+" : "", st.getValue()));
            }
        }
    }

    private Map<String, Object> json(Set0 s, boolean full) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("file", s.file);
        m.put("ordinal", s.ordinal);
        m.put("idAttr", s.idAttr);
        m.put("chest", s.chest());
        String[] ni = s.chest() > 0 ? items.nameIcon(s.chest()) : null;
        m.put("name", ni == null ? null : ni[0]);
        m.put("icon", ni == null ? null : ni[1]);
        m.put("issues", s.issues);
        if (full) {
            Map<String, Object> parts = new LinkedHashMap<>();
            for (String p : PARTS) {
                List<Map<String, Object>> l = new ArrayList<>();
                for (int id : s.parts.getOrDefault(p, List.of())) {
                    String[] x = id > 0 ? items.nameIcon(id) : null;
                    Map<String, Object> o = new LinkedHashMap<>();
                    o.put("id", id);
                    o.put("name", x == null ? null : x[0]);
                    o.put("icon", x == null ? null : x[1]);
                    l.add(o);
                }
                parts.put(p, l);
            }
            m.put("parts", parts);
            Map<String, Object> sk = new LinkedHashMap<>();
            for (String k : SKILLS) {
                List<Map<String, Object>> l = new ArrayList<>();
                for (int[] x : s.skills.getOrDefault(k, List.of())) {
                    Map<String, Object> o = new LinkedHashMap<>();
                    o.put("id", x[0]);
                    o.put("level", x[1]);
                    String[] n = skills.nameIcon(x[0], Math.max(1, x[1]));
                    o.put("name", n == null ? null : n[0]);
                    l.add(o);
                }
                sk.put(k, l);
            }
            m.put("skills", sk);
            Map<String, Object> st = new LinkedHashMap<>();
            for (String k : STATS) st.put(k, s.stats.getOrDefault(k, 0));
            m.put("stats", st);
        }
        return m;
    }

    /** body: { q?, problems? } */
    public synchronized Map<String, Object> list(Map<String, Object> body) throws Exception {
        String q = String.valueOf(body.getOrDefault("q", "")).trim().toLowerCase();
        boolean problems = Boolean.TRUE.equals(body.get("problems"));
        List<Set0> all = loadAll();
        check(all);
        List<Map<String, Object>> rows = new ArrayList<>();
        int err = 0, warn = 0;
        for (Set0 s : all) {
            boolean e = s.issues.stream().anyMatch(i -> "error".equals(i.get("sev")));
            boolean w = s.issues.stream().anyMatch(i -> "warn".equals(i.get("sev")));
            if (e) err++;
            else if (w) warn++;
            if (problems && !e && !w) continue;
            Map<String, Object> j = json(s, false);
            if (!q.isEmpty()) {
                StringBuilder hay = new StringBuilder(String.valueOf(j.get("name")).toLowerCase()).append(' ').append(s.file);
                for (List<Integer> l : s.parts.values()) for (int id : l) hay.append(' ').append(id);
                if (!hay.toString().contains(q)) continue;
            }
            rows.add(j);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("total", all.size());
        r.put("withErrors", err);
        r.put("withWarnings", warn);
        r.put("rows", rows);
        return r;
    }

    private Set0 find(List<Set0> all, String file, int ordinal) {
        for (Set0 s : all) if (s.file.equals(file) && s.ordinal == ordinal) return s;
        throw new ApiError(404, tr("Нет сета {0} #{1}", file, ordinal + 1));
    }

    public synchronized Map<String, Object> get(String file, int ordinal) throws Exception {
        List<Set0> all = loadAll();
        check(all);
        return json(find(all, file, ordinal), true);
    }

    // ------------------------------------------------------------ write

    private Path safe(String rel) {
        if (!rel.startsWith(DIR + "/") || rel.contains("..") || !rel.endsWith(".xml") || rel.substring(DIR.length() + 1).contains("/"))
            throw new ApiError(400, tr("Файл сета должен лежать прямо в {0}", DIR));
        return data.resolve(rel);
    }

    private static int intOf(Object o, String what) {
        try {
            return (int) Double.parseDouble(String.valueOf(o).trim());
        } catch (Exception e) {
            throw new ApiError(400, tr("{0}: ожидается целое число", what));
        }
    }

    /** body: { idAttr?, parts:{chest:[id], legs:[…]…}, skills:{skill:[{id,level}]…}, stats:{str:n…} } → XML block. */
    private String blockXml(Map<String, Object> body, String ind, String eol) throws Exception {
        String i2 = ind + "\t";
        StringBuilder sb = new StringBuilder();
        String idAttr = body.get("idAttr") == null ? "" : String.valueOf(body.get("idAttr")).trim();
        if (!idAttr.isEmpty() && !idAttr.matches("\\d{1,7}")) throw new ApiError(400, tr("id сета: целое число"));
        sb.append(ind).append(idAttr.isEmpty() ? "<set>" : "<set id=\"" + idAttr + "\">").append(eol);
        Map<?, ?> parts = body.get("parts") instanceof Map<?, ?> m ? m : Map.of();
        List<?> chest = parts.get("chest") instanceof List<?> l ? l : List.of();
        if (chest.size() != 1) throw new ApiError(400, tr("Нужна ровно одна кираса (сервер ищет сет по ней)"));
        for (String p : PARTS) {
            if (!(parts.get(p) instanceof List<?> l)) continue;
            Set<Integer> seen = new java.util.HashSet<>();
            for (Object o : l) {
                int id = intOf(o instanceof Map<?, ?> mm ? mm.get("id") : o, PART_RU.get(p));
                if (id <= 0) throw new ApiError(400, tr("{0}: id должен быть больше 0", PART_RU.get(p)));
                if (!seen.add(id)) continue;
                ItemIndex.Entry e = items.entry(id);
                if (e == null || e.srv == null) throw new ApiError(400, tr("{0} {1}: такого предмета нет на сервере", PART_RU.get(p), id));
                sb.append(i2).append('<').append(p).append(" id=\"").append(id).append("\" /> <!-- ").append(e.displayName().replace("--", "-")).append(" -->").append(eol);
            }
        }
        Map<?, ?> sk = body.get("skills") instanceof Map<?, ?> m ? m : Map.of();
        for (String k : SKILLS) {
            if (!(sk.get(k) instanceof List<?> l)) continue;
            for (Object o : l) {
                if (!(o instanceof Map<?, ?> mm)) throw new ApiError(400, tr("{0}: плохой элемент", k));
                int id = intOf(mm.get("id"), k + " id"), lv = intOf(mm.get("level"), tr("{0} уровень", k));
                if (id <= 0 || lv <= 0) throw new ApiError(400, tr("{0}: id и уровень больше 0", k));
                String[] n = skills.nameIcon(id, lv);
                sb.append(i2).append('<').append(k).append(" id=\"").append(id).append("\" level=\"").append(lv).append("\" />")
                        .append(n == null || n[0] == null || n[0].isEmpty() ? "" : " <!-- " + n[0].replace("--", "-") + " -->").append(eol);
            }
        }
        Map<?, ?> st = body.get("stats") instanceof Map<?, ?> m ? m : Map.of();
        for (String k : STATS) {
            if (st.get(k) == null) continue;
            int v = intOf(st.get(k), k);
            if (Math.abs(v) > 100) throw new ApiError(400, tr("{0}: больше 100 по модулю", k));
            if (v != 0) sb.append(i2).append('<').append(k).append(" val=\"").append(v).append("\" />").append(eol);
        }
        sb.append(ind).append("</set>").append(eol);
        return sb.toString();
    }

    private Map<String, Object> done(Map<String, Object> h, String file, int ordinal) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("file", file);
        r.put("ordinal", ordinal);
        r.put("history", h);
        r.put("next", List.of(tr("Сервер: «Применить в игре» → Сеты брони (как //reload sets); у игроков в надетом сете бонус пересчитается при следующей смене экипировки")));
        return r;
    }

    /** Rewrites set #ordinal of the file. body also carries expectChest (the chest the editor saw) to refuse a stale edit. */
    public synchronized Map<String, Object> update(String file, int ordinal, Map<String, Object> body) throws Exception {
        Path p = safe(file);
        String text = Files.readString(p, StandardCharsets.UTF_8);
        List<NpcEditor.El> els = setEls(text);
        if (ordinal < 0 || ordinal >= els.size()) throw new ApiError(404, tr("Нет сета {0} #{1}", file, ordinal + 1));
        NpcEditor.El el = els.get(ordinal);
        Set0 cur = parse(file, text, el, ordinal);
        if (body.get("expectChest") != null && intOf(body.get("expectChest"), "expectChest") != cur.chest())
            throw new ApiError(409, tr("Файл изменился: сет #{0} уже другой — откройте его заново", ordinal + 1));
        int ls = text.lastIndexOf('\n', el.start - 1) + 1;
        String ind = text.substring(ls, el.start).isBlank() ? text.substring(ls, el.start) : "\t";
        String eol = text.contains("\r\n") ? "\r\n" : "\n";
        String xml = blockXml(body, ind, eol);
        int s = text.substring(ls, el.start).isBlank() ? ls : el.start;
        int nl = text.indexOf('\n', el.end);
        int e = nl < 0 ? text.length() : nl + 1;
        if (!text.substring(el.end, e).isBlank()) e = el.end;
        String out = text.substring(0, s) + xml + text.substring(e);
        if (out.equals(text)) throw new ApiError(400, tr("Нет изменений"));
        ServerXml.validate(out, file);
        Map<String, Object> h = history.write(p, "server", "edit", tr("Сет брони {0} #{1} (кираса {2})", file, ordinal + 1, cur.chest()),
                f -> Files.writeString(f, out, StandardCharsets.UTF_8));
        return done(h, file, ordinal);
    }

    /** New set at the end of stats/armorsets/studio.xml (created when missing). */
    public synchronized Map<String, Object> create(Map<String, Object> body) throws Exception {
        Path p = data.resolve(NEW_FILE);
        String text = Files.exists(p) ? Files.readString(p, StandardCharsets.UTF_8)
                : "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<list xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" xsi:noNamespaceSchemaLocation=\"../../xsd/armorSets.xsd\">\n</list>\n";
        String eol = text.contains("\r\n") ? "\r\n" : "\n";
        String xml = blockXml(body, "\t", eol);
        int close = text.lastIndexOf("</list>");
        if (close < 0) throw new ApiError(500, tr("{0}: нет </list>", NEW_FILE));
        int at = text.lastIndexOf('\n', close - 1) + 1;
        if (!text.substring(at, close).isBlank()) at = close;
        String out = text.substring(0, at) + xml + text.substring(at);
        ServerXml.validate(out, NEW_FILE);
        int ord = setEls(out).size() - 1;
        Map<String, Object> h = history.write(p, "server", Files.exists(p) ? "edit" : "create", tr("Новый сет брони в {0}", NEW_FILE),
                f -> Files.writeString(f, out, StandardCharsets.UTF_8));
        return done(h, NEW_FILE, ord);
    }

    public synchronized Map<String, Object> delete(String file, int ordinal, int expectChest) throws Exception {
        Path p = safe(file);
        String text = Files.readString(p, StandardCharsets.UTF_8);
        List<NpcEditor.El> els = setEls(text);
        if (ordinal < 0 || ordinal >= els.size()) throw new ApiError(404, tr("Нет сета {0} #{1}", file, ordinal + 1));
        NpcEditor.El el = els.get(ordinal);
        if (parse(file, text, el, ordinal).chest() != expectChest) throw new ApiError(409, tr("Файл изменился — откройте сет заново"));
        int ls = text.lastIndexOf('\n', el.start - 1) + 1;
        int s = text.substring(ls, el.start).isBlank() ? ls : el.start;
        int nl = text.indexOf('\n', el.end);
        int e = nl < 0 ? text.length() : nl + 1;
        if (!text.substring(el.end, e).isBlank()) e = el.end;
        String out = text.substring(0, s) + text.substring(e);
        ServerXml.validate(out, file);
        Map<String, Object> h = history.write(p, "server", "edit", tr("Удалён сет брони {0} #{1} (кираса {2})", file, ordinal + 1, expectChest),
                f -> Files.writeString(f, out, StandardCharsets.UTF_8));
        return done(h, file, -1);
    }
}

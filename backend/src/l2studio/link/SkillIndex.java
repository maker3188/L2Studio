// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.Config;
import l2studio.dat.DatStore;
import l2studio.http.WebServer.ApiError;
import l2studio.tex.TexStore;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Skills as one thing: server stats/skills (+ enchant routes, skill trees, pets, items, NPCs that use them)
 * and client skillname-e.dat + skillgrp.dat, level by level (enchant levels are route*100+n, e.g. 101..130).
 */
public final class SkillIndex {

    public enum Code {
        NO_CLIENT(ItemIndex.Sev.warn, tr("Нет в клиенте"),
                tr("Скилл есть на сервере, но его id нет ни в skillname-e.dat, ни в skillgrp.dat: в игре у него нет названия, описания и иконки (пустой значок на панели и в бафах). Для скиллов, которые видит только NPC, это часто не важно.")),
        LEVELS_MISSING(ItemIndex.Sev.warn, tr("Не хватает уровней в клиенте"),
                tr("На сервере у скилла больше уровней, чем в клиенте: на этих уровнях в игре пустое описание или значок. Добавьте строки уровней в skillname-e.dat и skillgrp.dat.")),
        ENCHANT_MISSING(ItemIndex.Sev.warn, tr("Нет заточки в клиенте"),
                tr("На сервере у скилла есть маршрут заточки (enchantGroupN), а в клиенте нет уровней N01…: в окне заточки этот маршрут не показывается или пустой.")),
        ICON_MISSING(ItemIndex.Sev.warn, tr("Иконка не найдена"),
                tr("skillgrp ссылается на текстуру иконки, которой нет в пакетах клиента: в игре пустой квадрат.")),
        REF_MISSING(ItemIndex.Sev.error, tr("Ссылка на несуществующий скилл"),
                tr("Дерево скиллов класса, предмет или питомец ссылаются на скилл (или уровень), которого нет в stats/skills: изучить или получить его нельзя, сервер пишет ошибку. Ссылки NPC — во вкладке NPC.")),
        DUP_SERVER(ItemIndex.Sev.warn, tr("Дубль id на сервере"),
                tr("Один id описан в нескольких основных файлах: работает последний загруженный.")),
        NAME_DIFF(ItemIndex.Sev.info, tr("Название отличается"),
                tr("Название на сервере и в клиенте (уровень 1) разное. Игрок видит клиентское.")),
        CLIENT_ONLY(ItemIndex.Sev.info, tr("Только в клиенте"),
                tr("Скилл есть в клиенте, но не на сервере. Обычно это нормально (неиспользуемые скиллы корейского клиента)."));

        final ItemIndex.Sev sev;
        final String title, hint;

        Code(ItemIndex.Sev sev, String title, String hint) {
            this.sev = sev;
            this.title = title;
            this.hint = hint;
        }
    }

    record Issue(Code code, String text) {
    }

    static final String NAMES = "skillname-e.dat";
    static final String GRP = "skillgrp.dat";

    /** One client level: skillname + skillgrp fields. */
    static final class Cli {
        int nameRow = -1, grpRow = -1;
        String name, desc, enchName, enchDesc;
        String icon, operate, mp, range, hitTime, magic, debuff;
    }

    static final class Entry {
        final int id;
        SkillData.SrvSkill srv;
        final TreeMap<Integer, Cli> cli = new TreeMap<>();
        final List<Issue> issues = new ArrayList<>();

        Entry(int id) {
            this.id = id;
        }

        ItemIndex.Sev worst() {
            ItemIndex.Sev w = null;
            for (Issue i : issues) if (w == null || i.code.sev.ordinal() < w.ordinal()) w = i.code.sev;
            return w;
        }

        Cli first() {
            Cli c = cli.get(1);
            return c != null ? c : cli.isEmpty() ? null : cli.firstEntry().getValue();
        }

        String name() {
            Cli c = first();
            if (c != null && c.name != null && !c.name.isEmpty()) return c.name;
            return srv != null ? srv.name : "";
        }

        String icon() {
            Cli c = first();
            if (c != null && c.icon != null && !c.icon.isEmpty()) return c.icon;
            return srv != null ? srv.icon : null;
        }

        String operate() {
            if (srv == null) return null;
            for (String[] p : srv.props) if (p[0].equals("operateType")) return p[1];
            return null;
        }
    }

    private final Config config;
    private final DatStore dat;
    private final TexStore tex;
    private final ItemIndex items;
    private final NpcIndex npcs;

    private Map<Integer, Entry> entries = Map.of();
    private SkillData server;
    private String stamp = "";
    private long stampCheckedAt;
    private long stampCheckedVer = -1;
    private boolean iconsChecked;
    private long builtMs;

    public SkillIndex(Config config, DatStore dat, TexStore tex, ItemIndex items, NpcIndex npcs) {
        this.config = config;
        this.dat = dat;
        this.tex = tex;
        this.items = items;
        this.npcs = npcs;
    }

    private Path dataDir() {
        return config.serverDir().resolve("game").resolve("data");
    }

    private String currentStamp() throws Exception {
        return SkillData.stampOf(dataDir()) + "|" + ServerData.stampOf(dataDir()) + "|" + dat.stamp(NAMES) + "|" + dat.stamp(GRP);
    }

    private synchronized void ensure() throws Exception {
        if (config.serverProblem() != null) throw new ApiError(503, tr("Сервер: {0}", config.serverProblem()));
        if (config.clientProblem() != null) throw new ApiError(503, tr("Клиент: {0}", config.clientProblem()));
        long nowMs = System.currentTimeMillis();
        if (!stamp.isEmpty() && nowMs - stampCheckedAt < 3000 && stampCheckedVer == l2studio.core.History.version) return;
        String s = currentStamp();
        stampCheckedAt = nowMs;
        stampCheckedVer = l2studio.core.History.version;
        if (s.equals(stamp) && (iconsChecked || tex.refKeys() == null)) return;
        long t0 = System.currentTimeMillis();
        SkillData sd = server != null && s.startsWith(server.stamp + "|") ? server : SkillData.load(dataDir());
        Map<Integer, Entry> m = new TreeMap<>();
        for (SkillData.SrvSkill k : sd.skills.values()) m.computeIfAbsent(k.id, Entry::new).srv = k;

        if (dat.readable(NAMES)) {
            DatStore.Projection p = dat.project(NAMES, "skill_id", "skill_level", "name", "desc", "enchant_name", "enchant_desc");
            for (int r = 0; r < p.rows().size(); r++) {
                String[] v = p.rows().get(r);
                Integer id = ItemIndex.num(v[0]), lv = ItemIndex.num(v[1]);
                if (id == null || lv == null) continue;
                Cli c = m.computeIfAbsent(id, Entry::new).cli.computeIfAbsent(lv, k -> new Cli());
                if (c.nameRow >= 0) continue;
                c.nameRow = r;
                c.name = ItemIndex.unwrap(v[2]);
                c.desc = ItemIndex.unwrap(v[3]);
                c.enchName = ItemIndex.unwrap(v[4]);
                c.enchDesc = ItemIndex.unwrap(v[5]);
            }
        }
        if (dat.readable(GRP)) {
            DatStore.Projection p = dat.project(GRP, "skill_id", "skill_level", "icon", "operate_type", "mp_consume", "cast_range", "hit_time", "is_magic", "debuff");
            for (int r = 0; r < p.rows().size(); r++) {
                String[] v = p.rows().get(r);
                Integer id = ItemIndex.num(v[0]), lv = ItemIndex.num(v[1]);
                if (id == null || lv == null) continue;
                Cli c = m.computeIfAbsent(id, Entry::new).cli.computeIfAbsent(lv, k -> new Cli());
                if (c.grpRow >= 0) continue;
                c.grpRow = r;
                c.icon = ItemIndex.unwrap(v[2]);
                c.operate = v[3];
                c.mp = v[4];
                c.range = v[5];
                c.hitTime = v[6];
                c.magic = v[7];
                c.debuff = v[8];
            }
        }

        Set<String> texKeys = tex.refKeys();
        for (Entry e : m.values()) {
            SkillData.SrvSkill k = e.srv;
            if (k == null) {
                e.issues.add(new Issue(Code.CLIENT_ONLY, e.name()));
                continue;
            }
            if (sd.duplicates.containsKey(e.id)) e.issues.add(new Issue(Code.DUP_SERVER, tr("{0} и {1}", k.file, String.join(", ", sd.duplicates.get(e.id)))));
            if (e.cli.isEmpty()) {
                e.issues.add(new Issue(Code.NO_CLIENT, tr("{0} (уровней {1})", k.name, k.levels)));
            } else {
                List<Integer> noName = new ArrayList<>(), noGrp = new ArrayList<>();
                for (int lv = 1; lv <= k.levels; lv++) {
                    Cli c = e.cli.get(lv);
                    if (c == null || c.nameRow < 0) noName.add(lv);
                    if (c == null || c.grpRow < 0) noGrp.add(lv);
                }
                List<String> parts = new ArrayList<>();
                if (!noName.isEmpty()) parts.add(tr("{0}: нет ур. {1}", NAMES, ranges(noName)));
                if (!noGrp.isEmpty()) parts.add(tr("{0}: нет ур. {1}", GRP, ranges(noGrp)));
                if (!parts.isEmpty()) e.issues.add(new Issue(Code.LEVELS_MISSING, String.join("; ", parts)));
                List<String> routes = new ArrayList<>();
                for (int r : k.routes.keySet()) {
                    int size = k.routeSize(sd.groupSizes, r);
                    int have = 0;
                    for (int n = 1; n <= size; n++) {
                        Cli c = e.cli.get(r * 100 + n);
                        if (c != null && c.nameRow >= 0 && c.grpRow >= 0) have++;
                    }
                    if (size > 0 && have < size) routes.add(tr("маршрут {0}: {1} из {2}", r, have, size));
                }
                if (!routes.isEmpty()) e.issues.add(new Issue(Code.ENCHANT_MISSING, String.join(", ", routes)));
                Cli c1 = e.first();
                if (c1 != null && c1.name != null && !ItemIndex.norm(c1.name).equals(ItemIndex.norm(k.name)))
                    e.issues.add(new Issue(Code.NAME_DIFF, tr("сервер «{0}», клиент «{1}»", k.name, c1.name)));
            }
            if (texKeys != null) {
                Set<String> bad = new TreeSet<>();
                for (Cli c : e.cli.values())
                    if (c.icon != null && !c.icon.isEmpty() && !texKeys.contains(c.icon.toLowerCase(Locale.ROOT))) bad.add(c.icon);
                if (!bad.isEmpty()) e.issues.add(new Issue(Code.ICON_MISSING, String.join(", ", bad)));
            }
        }
        // references from skill trees, pets, items
        Map<Integer, List<String>> badRefs = new TreeMap<>();
        for (SkillData.Use u : sd.uses) {
            String bad = refProblem(sd, u.skillId(), u.level());
            if (bad != null) badRefs.computeIfAbsent(u.skillId(), x -> new ArrayList<>()).add(useKind(u.kind()) + " " + u.owner() + ": " + bad + " (" + u.file() + ")");
        }
        for (int[] r : items.skillRefs()) {
            String bad = refProblem(sd, r[1], r[2]);
            if (bad != null) badRefs.computeIfAbsent(r[1], x -> new ArrayList<>()).add(tr("предмет {0}: {1}", r[0], bad));
        }
        for (Map.Entry<Integer, List<String>> b : badRefs.entrySet()) {
            Entry e = m.computeIfAbsent(b.getKey(), Entry::new);
            for (String t : b.getValue()) e.issues.add(new Issue(Code.REF_MISSING, t));
        }

        // a client file that cannot be read yet says nothing about what the client lacks
        if (dat.exists(NAMES) && !dat.readable(NAMES) || dat.exists(GRP) && !dat.readable(GRP))
            for (Entry e : m.values()) e.issues.removeIf(i -> i.code == Code.NO_CLIENT || i.code == Code.LEVELS_MISSING || i.code == Code.ENCHANT_MISSING);
        server = sd;
        entries = m;
        stamp = s;
        iconsChecked = texKeys != null;
        builtMs = System.currentTimeMillis() - t0;
    }

    /** null = the reference is valid. Level 0 or below = "any level" (pets). */
    static String refProblem(SkillData sd, int id, int level) {
        SkillData.SrvSkill s = sd.skills.get(id);
        if (s == null) return tr("скилла {0} нет", id);
        if (level <= 0) return null;
        if (level < 100) return level <= s.levels ? null : tr("ур. {0}, а уровней {1}", level, s.levels);
        int route = level / 100, n = level % 100, size = s.routeSize(sd.groupSizes, route);
        if (size == 0) return tr("заточка {0}: у скилла нет маршрута {1}", level, route);
        return n >= 1 && n <= size ? null : tr("заточка {0}: на маршруте {1} уровней {2}", level, route, size);
    }

    static String useKind(String k) {
        return switch (k) {
            case "pet" -> tr("питомец");
            case "tree" -> tr("дерево");
            default -> k;
        };
    }

    /** 1,2,3,5,7,8 -> "1–3, 5, 7–8". */
    static String ranges(List<Integer> v) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < v.size(); ) {
            int j = i;
            while (j + 1 < v.size() && v.get(j + 1) == v.get(j) + 1) j++;
            if (!sb.isEmpty()) sb.append(", ");
            sb.append(v.get(i));
            if (j > i) sb.append('–').append(v.get(j));
            i = j + 1;
        }
        return sb.toString();
    }

    static String kind(String operate) {
        if (operate == null) return "";
        if (operate.startsWith("P")) return "passive";
        if (operate.startsWith("T")) return "toggle";
        return "active";
    }

    // ---------------------------------------------------------------- API

    public synchronized Map<String, Object> list(String q, String kind, String issues, int offset, int limit) throws Exception {
        ensure();
        String ql = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        Integer qid = ItemIndex.num(ql);
        List<Entry> res = new ArrayList<>();
        for (Entry e : entries.values()) {
            if (kind != null && !kind.isEmpty() && !(e.srv != null && kind(e.operate()).equals(kind))) continue;
            if (issues != null && !issues.isEmpty()) {
                ItemIndex.Sev w = e.worst();
                boolean ok = switch (issues) {
                    case "error" -> w == ItemIndex.Sev.error;
                    default -> w != null && w != ItemIndex.Sev.info;
                };
                if (!ok) continue;
            }
            if (!ql.isEmpty()) {
                boolean hit = qid != null ? String.valueOf(e.id).startsWith(ql)
                        : e.name().toLowerCase(Locale.ROOT).contains(ql) || (e.srv != null && e.srv.name.toLowerCase(Locale.ROOT).contains(ql));
                if (!hit) continue;
            }
            res.add(e);
        }
        if (qid != null) res.sort(Comparator.comparing((Entry e) -> e.id != qid).thenComparingInt(e -> e.id));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", res.size());
        out.put("all", entries.size());
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = Math.max(0, offset); i < Math.min(res.size(), offset + Math.min(limit, 500)); i++) rows.add(brief(res.get(i)));
        out.put("rows", rows);
        return out;
    }

    private static Map<String, Object> brief(Entry e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.id);
        m.put("name", e.name());
        m.put("icon", e.icon());
        m.put("levels", e.srv != null ? e.srv.levels : (int) e.cli.keySet().stream().filter(l -> l < 100).count());
        m.put("operate", e.operate());
        m.put("kind", kind(e.operate()));
        m.put("routes", e.srv != null ? e.srv.routes.size() : 0);
        m.put("server", e.srv != null);
        m.put("client", !e.cli.isEmpty());
        ItemIndex.Sev w = e.worst();
        m.put("sev", w == null ? null : w.name());
        m.put("issues", e.issues.stream().filter(i -> i.code.sev != ItemIndex.Sev.info).count());
        return m;
    }

    public Map<String, Object> card(int id, int level) throws Exception {
        Map<String, Object> m;
        synchronized (this) {
            m = cardCore(id, level);
        }
        // users from other indexes, outside our lock (lock order: skills -> items/npcs only)
        List<Map<String, Object>> used = new ArrayList<>();
        for (int[] r : items.skillRefs()) {
            if (r[1] != id) continue;
            String[] ni = items.nameIcon(r[0]);
            used.add(use("item", r[0], ni == null ? tr("предмет {0}", r[0]) : ni[0], r[2], "", ni == null ? null : ni[1]));
        }
        int npcTotal = 0;
        for (Object[] r : npcs.skillRefs()) {
            if ((int) r[1] != id) continue;
            if (npcTotal++ >= 300) continue;
            used.add(use("npc", (int) r[0], r[4] + (r[5] == null ? "" : tr(" (ур. {0})", r[5])), (int) r[2], (boolean) r[3] ? tr("скилл AI") : "", null));
        }
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> trees = (List<Map<String, Object>>) m.remove("_trees");
        used.addAll(0, trees);
        m.put("used", used);
        m.put("npcTotal", npcTotal);
        return m;
    }

    private static Map<String, Object> use(String kind, int linkId, String owner, int level, String detail, String icon) {
        Map<String, Object> u = new LinkedHashMap<>();
        u.put("kind", kind);
        u.put("linkId", linkId);
        u.put("owner", owner);
        u.put("level", level);
        u.put("detail", detail);
        u.put("icon", icon);
        return u;
    }

    private Map<String, Object> cardCore(int id, int level) throws Exception {
        ensure();
        Entry e = entries.get(id);
        if (e == null) throw new ApiError(404, tr("Нет скилла {0} ни на сервере, ни в клиенте", id));
        Map<String, Object> m = brief(e);
        SkillData.SrvSkill k = e.srv;

        // levels to choose from
        List<Map<String, Object>> levels = new ArrayList<>();
        TreeSet<Integer> all = new TreeSet<>();
        if (k != null) {
            for (int lv = 1; lv <= k.levels; lv++) all.add(lv);
            for (int r : k.routes.keySet()) for (int n = 1; n <= k.routeSize(server.groupSizes, r); n++) all.add(r * 100 + n);
        }
        all.addAll(e.cli.keySet());
        for (int lv : all) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("level", lv);
            Cli c = e.cli.get(lv);
            o.put("label", lv < 100 ? String.valueOf(lv)
                    : c != null && c.enchName != null && !c.enchName.isEmpty() && !c.enchName.equals("none") ? c.enchName : "+" + (lv % 100));
            o.put("route", lv / 100);
            o.put("server", k != null && SkillIndex.refProblem(server, id, lv) == null);
            o.put("client", c != null && c.nameRow >= 0 && c.grpRow >= 0);
            levels.add(o);
        }
        m.put("levelList", levels);
        int at = all.contains(level) ? level : all.isEmpty() ? 1 : all.first();
        m.put("at", at);

        if (k != null) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("name", k.name);
            s.put("file", k.file);
            s.put("custom", k.custom);
            s.put("overrides", k.overrides);
            s.put("icon", k.icon);
            List<Map<String, Object>> routes = new ArrayList<>();
            for (Map.Entry<Integer, Integer> r : k.routes.entrySet()) {
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("route", r.getKey());
                o.put("group", r.getValue());
                o.put("size", server.groupSizes.getOrDefault(r.getValue(), 0));
                Cli c = e.cli.get(r.getKey() * 100 + 1);
                o.put("name", c == null ? null : c.enchName);
                routes.add(o);
            }
            s.put("routes", routes);
            List<List<String>> props = new ArrayList<>();
            if (SkillIndex.refProblem(server, id, at) == null) for (String[] p : SkillData.propsAt(k, at)) props.add(List.of(p));
            s.put("props", props);
            List<String> eff = at >= 100 && k.enchantEffects.containsKey(at / 100) ? k.enchantEffects.get(at / 100) : k.effects;
            s.put("effects", eff);
            s.put("effectsEnchanted", at >= 100 && k.enchantEffects.containsKey(at / 100));
            s.put("tables", k.tables.size());
            s.put("extra", new TreeSet<>(k.extra));
            m.put("srv", s);
        }
        Cli c = e.cli.get(at);
        if (c != null) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("nameRow", c.nameRow);
            o.put("grpRow", c.grpRow);
            o.put("name", c.name);
            o.put("desc", c.desc);
            o.put("enchName", c.enchName);
            o.put("enchDesc", c.enchDesc);
            o.put("icon", c.icon);
            o.put("operate", c.operate);
            o.put("mp", c.mp);
            o.put("range", c.range);
            o.put("hitTime", c.hitTime);
            o.put("magic", c.magic);
            o.put("debuff", c.debuff);
            m.put("cli", o);
        }
        List<Map<String, Object>> trees = new ArrayList<>();
        for (SkillData.Use u : server.uses) {
            if (u.skillId() != id || trees.size() >= 300) continue;
            Map<String, Object> o = use(u.kind(), u.linkId(), u.owner(), u.level(), u.detail(), null);
            o.put("file", u.file());
            trees.add(o);
        }
        m.put("_trees", trees);
        List<Map<String, Object>> is = new ArrayList<>();
        for (Issue i : e.issues) is.add(issueJson(i, e.id));
        m.put("problems", is);
        return m;
    }

    private static Map<String, Object> issueJson(Issue i, int id) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("code", i.code.name());
        m.put("sev", i.code.sev.name());
        m.put("title", i.code.title);
        m.put("text", i.text);
        return m;
    }

    public synchronized Map<String, Object> check(String code, int offset, int limit) throws Exception {
        ensure();
        Map<String, Object> out = new LinkedHashMap<>();
        if (code == null || code.isEmpty()) {
            Map<Code, int[]> cnt = new LinkedHashMap<>();
            for (Code c : Code.values()) cnt.put(c, new int[1]);
            for (Entry e : entries.values()) for (Issue i : e.issues) cnt.get(i.code)[0]++;
            List<Map<String, Object>> sum = new ArrayList<>();
            for (Map.Entry<Code, int[]> c : cnt.entrySet()) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("code", c.getKey().name());
                m.put("sev", c.getKey().sev.name());
                m.put("title", c.getKey().title);
                m.put("hint", c.getKey().hint);
                m.put("count", c.getValue()[0]);
                sum.add(m);
            }
            out.put("summary", sum);
            int srv = 0, cli = 0, both = 0;
            for (Entry e : entries.values()) {
                if (e.srv != null) srv++;
                if (!e.cli.isEmpty()) cli++;
                if (e.srv != null && !e.cli.isEmpty()) both++;
            }
            out.put("serverItems", srv);
            out.put("clientItems", cli);
            out.put("both", both);
            out.put("iconsChecked", iconsChecked);
            out.put("serverErrors", server.errors);
            out.put("buildMs", builtMs);
            return out;
        }
        Code c;
        try {
            c = Code.valueOf(code);
        } catch (IllegalArgumentException ex) {
            throw new ApiError(400, tr("Нет такой проверки: {0}", code));
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        int total = 0;
        for (Entry e : entries.values()) {
            for (Issue i : e.issues) {
                if (i.code != c) continue;
                if (total >= offset && rows.size() < Math.min(limit, 1000)) {
                    Map<String, Object> m = issueJson(i, e.id);
                    m.put("name", e.name());
                    m.put("icon", e.icon());
                    rows.add(m);
                }
                total++;
            }
        }
        out.put("code", c.name());
        out.put("hint", c.hint);
        out.put("total", total);
        out.put("rows", rows);
        return out;
    }

    /** Data dir of the server (for editors). */
    Path dataPath() {
        return dataDir();
    }

    /** Server file of a skill (relative to data), null if the server has no such skill. */
    synchronized String fileOf(int id) throws Exception {
        ensure();
        SkillData.SrvSkill k = server.skills.get(id);
        return k == null ? null : k.file;
    }

    /** Every server skill: id, name, levels, file, table names. For batch selection. */
    synchronized List<Map<String, Object>> serverSkills() throws Exception {
        ensure();
        List<Map<String, Object>> out = new ArrayList<>();
        for (SkillData.SrvSkill k : server.skills.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", k.id);
            m.put("name", k.name);
            m.put("levels", k.levels);
            m.put("file", k.file);
            m.put("tables", k.tables.keySet().stream().filter(t -> t.indexOf('@') < 0).collect(java.util.stream.Collectors.toCollection(java.util.TreeSet::new)));
            out.add(m);
        }
        out.sort((x, y) -> Integer.compare((int) x.get("id"), (int) y.get("id")));
        return out;
    }

    /** Name and icon for other cards; null = unknown. */
    synchronized String[] nameIcon(int id, int level) throws Exception {
        ensure();
        Entry e = entries.get(id);
        if (e == null) return null;
        Cli c = e.cli.get(level);
        return new String[]{c != null && c.name != null ? c.name : e.name(), c != null && c.icon != null ? c.icon : e.icon()};
    }

    public synchronized Map<String, Object> stats() {
        return Map.of("skills", entries.size(), "built", !stamp.isEmpty(), "ms", builtMs);
    }
}

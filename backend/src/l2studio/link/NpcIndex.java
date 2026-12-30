// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.Config;
import l2studio.dat.DatStore;
import l2studio.http.WebServer.ApiError;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * NPCs as one thing: server stats/npcs (+ spawns, skills) and client npcname-e.dat + npcgrp.dat.
 * The client knows an NPC by its displayId when the server sets one, otherwise by its id.
 */
public final class NpcIndex {

    public enum Code {
        NO_CLIENT_GRP(ItemIndex.Sev.error, tr("Нет модели в клиенте"),
                tr("NPC есть на сервере, но его id (или displayId) нет в npcgrp.dat: клиент не знает, как его показать — NPC невидим, а клиент может вылететь, когда NPC появится рядом. Укажите displayId существующего NPC или добавьте строку в npcgrp.dat.")),
        NO_CLIENT_NAME(ItemIndex.Sev.warn, tr("Нет имени в клиенте"),
                tr("id (или displayId) нет в npcname-e.dat: над NPC пустое имя. Не проблема, если включён usingServerSideName.")),
        MINION_MISSING(ItemIndex.Sev.error, tr("Миньон не существует"),
                tr("В <minions> указан id NPC, которого нет на сервере: свита не появится, сервер пишет ошибку.")),
        SPAWN_MISSING(ItemIndex.Sev.error, tr("Спаун несуществующего NPC"),
                tr("В spawns/ стоит id, которого нет в stats/npcs: сервер пропускает этот спаун с ошибкой при загрузке.")),
        SKILL_MISSING(ItemIndex.Sev.warn, tr("Скилла нет на сервере"),
                tr("В skillList или в параметрах AI указан скилл (или его уровень), которого нет в stats/skills: сервер его пропускает, NPC остаётся без этой способности.")),
        DUP_SERVER(ItemIndex.Sev.warn, tr("Дубль id на сервере"),
                tr("Один id описан в нескольких основных файлах: работает последний загруженный.")),
        DUP_CLIENT(ItemIndex.Sev.warn, tr("Дубль id в клиенте"),
                tr("Один id встречается в npcname-e.dat или npcgrp.dat несколько раз: клиент возьмёт одну из строк.")),
        NAME_DIFF(ItemIndex.Sev.info, tr("Имя отличается"),
                tr("Имя на сервере и в клиенте разное. Игрок видит клиентское (если не включён usingServerSideName).")),
        CLIENT_ONLY(ItemIndex.Sev.info, tr("Только в клиенте"),
                tr("NPC есть в клиенте, но ни один NPC сервера на него не ссылается. Обычно это нормально."));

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

    static final String NAMES = "npcname-e.dat";
    static final String GRP = "npcgrp.dat";
    static final String SK_NAMES = "skillname-e.dat";
    static final String SK_GRP = "skillgrp.dat";

    static final class Entry {
        final int id;
        NpcData.SrvNpc srv;
        int nameRow = -1, grpRow = -1;
        String cName, cNick, cNickColor;
        String[] grp; // class_name, mesh_name, texture_name, property_list
        final List<Issue> issues = new ArrayList<>();

        Entry(int id) {
            this.id = id;
        }

        ItemIndex.Sev worst() {
            ItemIndex.Sev w = null;
            for (Issue i : issues) if (w == null || i.code.sev.ordinal() < w.ordinal()) w = i.code.sev;
            return w;
        }
    }

    /** Client rows by client id. */
    record ClientNpc(int nameRow, String name, String nick, String nickColor, int grpRow, String[] grp) {
    }

    private final Config config;
    private final DatStore dat;
    private final ItemIndex items;

    private Map<Integer, Entry> entries = Map.of();
    private Map<Integer, ClientNpc> client = Map.of();
    private Map<Long, String[]> skillCli = Map.of(); // id<<16|level -> name, icon
    private Map<Integer, String[]> skillCliAny = Map.of();
    private NpcData server;
    private String stamp = "";
    private long stampCheckedAt;
    private long stampCheckedVer = -1;
    private long builtMs;

    public NpcIndex(Config config, DatStore dat, ItemIndex items) {
        this.config = config;
        this.dat = dat;
        this.items = items;
    }

    private Path dataDir() {
        return config.serverDir().resolve("game").resolve("data");
    }

    private String currentStamp() throws Exception {
        return NpcData.stampOf(dataDir()) + "|" + dat.stamp(NAMES) + "|" + dat.stamp(GRP) + "|" + dat.stamp(SK_NAMES) + "|" + dat.stamp(SK_GRP);
    }

    private synchronized void ensure() throws Exception {
        if (config.serverProblem() != null) throw new ApiError(503, tr("Сервер: {0}", config.serverProblem()));
        if (config.clientProblem() != null) throw new ApiError(503, tr("Клиент: {0}", config.clientProblem()));
        long nowMs = System.currentTimeMillis();
        if (!stamp.isEmpty() && nowMs - stampCheckedAt < 3000 && stampCheckedVer == l2studio.core.History.version) return;
        String s = currentStamp();
        stampCheckedAt = nowMs;
        stampCheckedVer = l2studio.core.History.version;
        if (s.equals(stamp)) return;
        long t0 = System.currentTimeMillis();
        NpcData nd = server != null && s.startsWith(server.stamp + "|") ? server : NpcData.load(dataDir());

        // client
        Map<Integer, Integer> dupName = new HashMap<>(), dupGrp = new HashMap<>();
        Map<Integer, Object[]> raw = new HashMap<>(); // id -> {nameRow, name, nick, color, grpRow, grp[]}
        if (dat.readable(NAMES)) {
            DatStore.Projection p = dat.project(NAMES, "id", "name", "nick", "nickcolor");
            for (int r = 0; r < p.rows().size(); r++) {
                String[] v = p.rows().get(r);
                Integer id = ItemIndex.num(v[0]);
                if (id == null) continue;
                Object[] o = raw.computeIfAbsent(id, k -> new Object[]{-1, null, null, null, -1, null});
                if ((int) o[0] >= 0) {
                    dupName.merge(id, 1, Integer::sum);
                    continue;
                }
                o[0] = r;
                o[1] = ItemIndex.unwrap(v[1]);
                o[2] = ItemIndex.unwrap(v[2]);
                o[3] = v[3];
            }
        }
        if (dat.readable(GRP)) {
            DatStore.Projection p = dat.project(GRP, "npc_id", "class_name", "mesh_name", "texture_name", "property_list");
            for (int r = 0; r < p.rows().size(); r++) {
                String[] v = p.rows().get(r);
                Integer id = ItemIndex.num(v[0]);
                if (id == null) continue;
                Object[] o = raw.computeIfAbsent(id, k -> new Object[]{-1, null, null, null, -1, null});
                if ((int) o[4] >= 0) {
                    dupGrp.merge(id, 1, Integer::sum);
                    continue;
                }
                o[4] = r;
                o[5] = new String[]{v[1], v[2], v[3], v[4]};
            }
        }
        Map<Integer, ClientNpc> cli = new HashMap<>();
        raw.forEach((id, o) -> cli.put(id, new ClientNpc((int) o[0], (String) o[1], (String) o[2], (String) o[3], (int) o[4], (String[]) o[5])));

        // client skills: names and icons
        Map<Long, String[]> sk = new HashMap<>();
        Map<Integer, String[]> skAny = new HashMap<>();
        if (dat.readable(SK_NAMES)) {
            DatStore.Projection p = dat.project(SK_NAMES, "skill_id", "skill_level", "name");
            for (String[] v : p.rows()) {
                Integer id = ItemIndex.num(v[0]), lv = ItemIndex.num(v[1]);
                if (id == null || lv == null) continue;
                String[] o = sk.computeIfAbsent(key(id, lv), k -> new String[2]);
                o[0] = ItemIndex.unwrap(v[2]);
                skAny.putIfAbsent(id, o);
            }
        }
        if (dat.readable(SK_GRP)) {
            DatStore.Projection p = dat.project(SK_GRP, "skill_id", "skill_level", "icon");
            for (String[] v : p.rows()) {
                Integer id = ItemIndex.num(v[0]), lv = ItemIndex.num(v[1]);
                if (id == null || lv == null) continue;
                String[] o = sk.computeIfAbsent(key(id, lv), k -> new String[2]);
                if (o[1] == null) o[1] = ItemIndex.unwrap(v[2]);
                skAny.putIfAbsent(id, o);
            }
        }

        // entries: every server NPC, plus client NPCs nobody points at
        Map<Integer, Entry> m = new TreeMap<>();
        Set<Integer> usedClient = new HashSet<>();
        for (NpcData.SrvNpc n : nd.npcs.values()) {
            Entry e = new Entry(n.id);
            e.srv = n;
            int cid = n.clientId();
            usedClient.add(cid);
            ClientNpc c = cli.get(cid);
            if (c != null) attach(e, c);
            m.put(n.id, e);
        }
        for (Map.Entry<Integer, ClientNpc> c : cli.entrySet()) {
            if (usedClient.contains(c.getKey()) || m.containsKey(c.getKey())) continue;
            Entry e = new Entry(c.getKey());
            attach(e, c.getValue());
            e.issues.add(new Issue(Code.CLIENT_ONLY, e.cName == null ? "" : e.cName));
            m.put(c.getKey(), e);
        }

        // issues
        for (Entry e : m.values()) {
            NpcData.SrvNpc n = e.srv;
            if (n == null) continue;
            String via = n.displayId != null ? " (displayId " + n.displayId + ")" : "";
            // fake players are drawn as characters (server sends name and look), npcgrp/npcname are not used
            if (e.grpRow < 0 && !n.fakePlayer) e.issues.add(new Issue(Code.NO_CLIENT_GRP, n.name + via));
            if (e.nameRow < 0 && !n.ssName && !n.fakePlayer) e.issues.add(new Issue(Code.NO_CLIENT_NAME, n.name + via));
            if (e.nameRow >= 0 && !n.ssName && !ItemIndex.norm(n.name).equals(ItemIndex.norm(e.cName)))
                e.issues.add(new Issue(Code.NAME_DIFF, tr("сервер «{0}», клиент «{1}»", n.name, e.cName)));
            int cid = n.clientId();
            if (dupName.containsKey(cid)) e.issues.add(new Issue(Code.DUP_CLIENT, NAMES + ": id " + cid));
            if (dupGrp.containsKey(cid)) e.issues.add(new Issue(Code.DUP_CLIENT, GRP + ": id " + cid));
            if (nd.duplicates.containsKey(n.id)) e.issues.add(new Issue(Code.DUP_SERVER, tr("{0} и {1}", n.file, String.join(", ", nd.duplicates.get(n.id)))));
            for (int[] mi : n.minions)
                if (!nd.npcs.containsKey(mi[0])) e.issues.add(new Issue(Code.MINION_MISSING, "id " + mi[0]));
            List<NpcData.SkillRef> all = new ArrayList<>(n.skills);
            all.addAll(n.aiSkills);
            Set<Long> seenSk = new HashSet<>();
            for (NpcData.SkillRef r : all) {
                if (!seenSk.add(key(r.id(), r.level()))) continue;
                String bad = skillProblem(nd, r);
                if (bad != null) e.issues.add(new Issue(Code.SKILL_MISSING, bad));
            }
        }
        for (Map.Entry<Integer, List<NpcData.Spawn>> sp : nd.spawns.entrySet()) {
            if (nd.npcs.containsKey(sp.getKey())) continue;
            Entry e = m.computeIfAbsent(sp.getKey(), Entry::new);
            Set<String> files = new java.util.TreeSet<>();
            for (NpcData.Spawn s0 : sp.getValue()) files.add(s0.file());
            e.issues.add(new Issue(Code.SPAWN_MISSING, String.join(", ", files)));
        }

        // a client file that cannot be read yet says nothing about what the client lacks
        if (dat.exists(NAMES) && !dat.readable(NAMES)) for (Entry e : m.values()) e.issues.removeIf(i -> i.code == Code.NO_CLIENT_NAME);
        if (dat.exists(GRP) && !dat.readable(GRP)) for (Entry e : m.values()) e.issues.removeIf(i -> i.code == Code.NO_CLIENT_GRP);
        server = nd;
        client = cli;
        skillCli = sk;
        skillCliAny = skAny;
        entries = m;
        stamp = s;
        builtMs = System.currentTimeMillis() - t0;
    }

    private static String skillProblem(NpcData nd, NpcData.SkillRef r) {
        NpcData.SrvSkill s = nd.skills.get(r.id());
        if (s == null) return tr("скилл {0} ур. {1}", r.id(), r.level());
        // enchant routes are levels 101+; they are not counted in "levels"
        if (r.level() > s.levels && r.level() < 100) return tr("{0} ({1}): ур. {2}, на сервере уровней {3}", s.name, r.id(), r.level(), s.levels);
        return null;
    }

    private static void attach(Entry e, ClientNpc c) {
        e.nameRow = c.nameRow();
        e.cName = c.name();
        e.cNick = c.nick();
        e.cNickColor = c.nickColor();
        e.grpRow = c.grpRow();
        e.grp = c.grp();
    }

    static long key(int id, int level) {
        return ((long) id << 16) | (level & 0xffff);
    }

    static String displayName(Entry e) {
        if (e.srv != null && (e.srv.ssName || e.cName == null || e.cName.isEmpty())) return e.srv.name;
        return e.cName == null ? "" : e.cName;
    }

    static String displayTitle(Entry e) {
        if (e.srv != null && (e.srv.ssTitle || e.cNick == null)) return e.srv.title;
        return e.cNick;
    }

    static String group(String type) {
        if (type == null) return "";
        return switch (type) {
            case "Monster", "FeedableBeast", "FriendlyMob", "Chest", "TamedBeast", "ControllableMob" -> "monster";
            case "RaidBoss", "GrandBoss" -> "boss";
            default -> "npc";
        };
    }

    // ---------------------------------------------------------------- API

    public synchronized Map<String, Object> list(String q, String grp, String issues, int offset, int limit) throws Exception {
        ensure();
        String ql = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        Integer qid = ItemIndex.num(ql);
        List<Entry> res = new ArrayList<>();
        for (Entry e : entries.values()) {
            if (grp != null && !grp.isEmpty() && !(e.srv != null && group(e.srv.type).equals(grp))) continue;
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
                        : has(e.cName, ql) || has(e.cNick, ql) || (e.srv != null && (has(e.srv.name, ql) || has(e.srv.title, ql)));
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

    private static boolean has(String s, String q) {
        return s != null && s.toLowerCase(Locale.ROOT).contains(q);
    }

    private static Map<String, Object> brief(Entry e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.id);
        m.put("name", displayName(e));
        String t = displayTitle(e);
        m.put("title", t == null || t.isEmpty() ? null : t);
        m.put("level", e.srv != null ? e.srv.level : null);
        m.put("type", e.srv != null ? e.srv.type : null);
        m.put("typeName", e.srv != null ? NpcData.TYPE_RU.getOrDefault(e.srv.type, e.srv.type) : null);
        m.put("group", e.srv != null ? group(e.srv.type) : null);
        m.put("server", e.srv != null);
        m.put("client", e.grpRow >= 0);
        ItemIndex.Sev w = e.worst();
        m.put("sev", w == null ? null : w.name());
        m.put("issues", e.issues.stream().filter(i -> i.code.sev != ItemIndex.Sev.info).count());
        return m;
    }

    private static double amount(String s) {
        try {
            return Double.parseDouble(s.trim());
        } catch (NumberFormatException | NullPointerException e) {
            return 1;
        }
    }

    /** Every server NPC that has the item in its drop or spoil list (for «where to farm»): id, name, level, type, kind, nominal chance % (group × item), spawned count. */
    public synchronized List<Map<String, Object>> dropSources(int itemId) throws Exception {
        ensure();
        List<Map<String, Object>> out = new ArrayList<>();
        for (NpcData.SrvNpc n : server.npcs.values()) {
            for (NpcData.Drop d : n.drops) {
                if (d.itemId() != itemId) continue;
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("id", n.id);
                o.put("name", n.name);
                o.put("level", n.level);
                o.put("type", n.type);
                o.put("kind", d.kind());
                o.put("chance", d.chance());
                o.put("expected", d.chance() * (amount(d.min()) + amount(d.max())) / 2);
                int cnt = 0;
                for (NpcData.Spawn sp : server.spawns.getOrDefault(n.id, List.of())) cnt += sp.count();
                o.put("spawns", cnt);
                out.add(o);
            }
        }
        return out;
    }

    public synchronized Map<String, Object> card(int id) throws Exception {
        ensure();
        Entry e = entries.get(id);
        if (e == null) throw new ApiError(404, tr("Нет NPC {0} ни на сервере, ни в клиенте", id));
        Map<String, Object> m = brief(e);
        NpcData.SrvNpc n = e.srv;
        if (n != null) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("name", n.name);
            s.put("title", n.title);
            s.put("displayId", n.displayId);
            s.put("ssName", n.ssName);
            s.put("ssTitle", n.ssTitle);
            s.put("fakePlayer", n.fakePlayer);
            s.put("file", n.file);
            s.put("custom", n.custom);
            s.put("overrides", n.overrides);
            List<List<String>> info = new ArrayList<>();
            if (n.race != null) info.add(List.of(tr("Раса"), n.race));
            if (n.sex != null) info.add(List.of(tr("Пол"), n.sex));
            if (n.exp != null && !n.exp.isEmpty()) info.add(List.of(tr("Опыт"), n.exp));
            if (n.sp != null && !n.sp.isEmpty()) info.add(List.of("SP", n.sp));
            for (String[] a : n.ai) info.add(List.of("ai." + a[0], a[1]));
            s.put("info", info);
            List<List<String>> st = new ArrayList<>();
            for (String[] a : n.stats) st.add(List.of(a[0], a[1]));
            s.put("stats", st);
            m.put("srv", s);

            List<Map<String, Object>> sk = new ArrayList<>();
            for (NpcData.SkillRef r : n.skills) sk.add(skillJson(r, false));
            for (NpcData.SkillRef r : n.aiSkills) sk.add(skillJson(r, true));
            m.put("skills", sk);

            List<Map<String, Object>> drops = new ArrayList<>();
            for (NpcData.Drop d : n.drops) {
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("kind", d.kind());
                o.put("group", d.group());
                o.put("itemId", d.itemId());
                String[] ni = items.nameIcon(d.itemId());
                o.put("name", ni == null ? null : ni[0]);
                o.put("icon", ni == null ? null : ni[1]);
                o.put("add", ni == null || ni[2] == null || ni[2].isEmpty() ? null : ni[2]);
                o.put("count", d.min().equals(d.max()) ? d.min() : d.min() + "–" + d.max());
                o.put("chance", ServerData.pct(d.chance()));
                drops.add(o);
            }
            m.put("drops", drops);

            List<Map<String, Object>> mins = new ArrayList<>();
            for (int[] mi : n.minions) {
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("id", mi[0]);
                o.put("count", mi[1]);
                Entry me = entries.get(mi[0]);
                o.put("name", me == null ? null : displayName(me));
                mins.add(o);
            }
            m.put("minions", mins);
        }
        List<NpcData.Spawn> sp = server.spawns.getOrDefault(id, List.of());
        List<Map<String, Object>> spr = new ArrayList<>();
        int count = 0;
        for (NpcData.Spawn s0 : sp) {
            count += s0.count();
            if (spr.size() >= 200) continue;
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("file", s0.file());
            o.put("where", s0.where());
            o.put("count", s0.count());
            o.put("respawn", s0.respawn());
            spr.add(o);
        }
        m.put("spawns", spr);
        m.put("spawnTotal", sp.size());
        m.put("spawnCount", count);
        if (e.nameRow >= 0 || e.grpRow >= 0) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("clientId", n != null ? n.clientId() : e.id);
            c.put("nameRow", e.nameRow);
            c.put("name", e.cName);
            c.put("nick", e.cNick);
            c.put("nickColor", e.cNickColor);
            c.put("grpRow", e.grpRow);
            if (e.grp != null) {
                c.put("className", ItemIndex.unwrap(e.grp[0]));
                c.put("mesh", ItemIndex.unwrap(e.grp[1]));
                List<String> tex = new ArrayList<>();
                Matcher mt = ItemIndex.REF.matcher(e.grp[2]);
                while (mt.find()) tex.add(mt.group(1));
                c.put("textures", tex);
                // property_list: {skill;level;skill;level...} = what the client shows in the target window
                List<Map<String, Object>> props = new ArrayList<>();
                Matcher pm = PAIRS.matcher(e.grp[3]);
                while (pm.find()) props.add(skillJson(new NpcData.SkillRef(Integer.parseInt(pm.group(1)), Integer.parseInt(pm.group(2))), false));
                c.put("props", props);
            }
            m.put("cli", c);
        }
        List<Map<String, Object>> is = new ArrayList<>();
        for (Issue i : e.issues) is.add(issueJson(i, e.id));
        m.put("problems", is);
        return m;
    }

    static final Pattern PAIRS = Pattern.compile("(\\d+);(\\d+)");

    private Map<String, Object> skillJson(NpcData.SkillRef r, boolean ai) {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("id", r.id());
        o.put("level", r.level());
        o.put("ai", ai);
        String[] c = skillCli.get(key(r.id(), r.level()));
        if (c == null) c = skillCliAny.get(r.id());
        NpcData.SrvSkill s = server.skills.get(r.id());
        o.put("name", c != null && c[0] != null ? c[0] : s != null ? s.name : null);
        o.put("icon", c == null ? null : c[1]);
        o.put("server", s != null);
        return o;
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

    /** Data-dir-relative file of the active (custom wins) definition, or null. */
    synchronized String fileOf(int id) throws Exception {
        ensure();
        NpcData.SrvNpc n = server.npcs.get(id);
        return n == null ? null : n.file;
    }

    /** Highest level of the skill defined on the server, 0 = no such skill. */
    synchronized int skillMaxLevel(int id) {
        NpcData.SrvSkill s = server == null ? null : server.skills.get(id);
        return s == null ? 0 : s.levels;
    }

    /** Monsters for the levelling simulator: id, name, level, exp, sp, hp, spawned count (only mobs that stand in spawns/). */
    public synchronized List<Map<String, Object>> monsters() throws Exception {
        ensure();
        List<Map<String, Object>> out = new ArrayList<>();
        for (NpcData.SrvNpc n : server.npcs.values()) {
            if (!"Monster".equals(n.type)) continue;
            int cnt = 0;
            for (NpcData.Spawn sp : server.spawns.getOrDefault(n.id, List.of())) cnt += sp.count();
            double exp = 0, spv = 0, hp = 0;
            try {
                exp = n.exp == null ? 0 : Double.parseDouble(n.exp);
                spv = n.sp == null ? 0 : Double.parseDouble(n.sp);
            } catch (NumberFormatException ignored) {
            }
            for (String[] st : n.stats)
                if ("HP".equals(st[0])) {
                    try {
                        hp = Double.parseDouble(st[1]);
                    } catch (NumberFormatException ignored) {
                    }
                }
            int lv;
            try {
                lv = Integer.parseInt(n.level);
            } catch (NumberFormatException e) {
                continue;
            }
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", n.id);
            o.put("name", n.name);
            o.put("level", lv);
            o.put("exp", exp);
            o.put("sp", spv);
            o.put("hp", hp);
            o.put("spawns", cnt);
            out.add(o);
        }
        return out;
    }

    /** All server NPCs of the given types (e.g. GrandBoss): id, name, level, type, spawned count. */
    public synchronized List<Map<String, Object>> npcsOfType(String... types) throws Exception {
        ensure();
        Set<String> want = new HashSet<>(Arrays.asList(types));
        List<Map<String, Object>> out = new ArrayList<>();
        for (NpcData.SrvNpc n : server.npcs.values()) {
            if (!want.contains(n.type)) continue;
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", n.id);
            o.put("name", n.name);
            o.put("level", n.level);
            o.put("type", n.type);
            int cnt = 0;
            for (NpcData.Spawn sp : server.spawns.getOrDefault(n.id, List.of())) cnt += sp.count();
            o.put("spawns", cnt);
            out.add(o);
        }
        out.sort((x, y) -> Integer.compare((int) x.get("id"), (int) y.get("id")));
        return out;
    }

    /** Every NPC that has at least one spawn, of any type: id, name, type, spawned count. */
    public synchronized List<Map<String, Object>> spawnedNpcs() throws Exception {
        ensure();
        List<Map<String, Object>> out = new ArrayList<>();
        for (NpcData.SrvNpc n : server.npcs.values()) {
            int cnt = 0;
            for (NpcData.Spawn sp : server.spawns.getOrDefault(n.id, List.of())) cnt += sp.count();
            if (cnt == 0) continue;
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", n.id);
            o.put("name", n.name);
            o.put("type", n.type);
            o.put("spawns", cnt);
            out.add(o);
        }
        out.sort((x, y) -> Integer.compare((int) x.get("id"), (int) y.get("id")));
        return out;
    }

    /** All server NPCs: id, name, level (0 if unknown), type, spawned count. For bulk selection. */
    public synchronized List<Map<String, Object>> serverNpcs() throws Exception {
        ensure();
        List<Map<String, Object>> out = new ArrayList<>();
        for (NpcData.SrvNpc n : server.npcs.values()) {
            int cnt = 0;
            for (NpcData.Spawn sp : server.spawns.getOrDefault(n.id, List.of())) cnt += sp.count();
            int lv = 0;
            try {
                lv = n.level == null ? 0 : (int) Math.round(Double.parseDouble(n.level.trim()));
            } catch (NumberFormatException ignored) {
                // level stays 0
            }
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", n.id);
            o.put("name", n.name);
            o.put("level", lv);
            o.put("type", n.type);
            o.put("spawns", cnt);
            out.add(o);
        }
        out.sort((x, y) -> Integer.compare((int) x.get("id"), (int) y.get("id")));
        return out;
    }

    synchronized String skillName(int id) {
        NpcData.SrvSkill s = server == null ? null : server.skills.get(id);
        return s == null ? null : s.name;
    }

    synchronized Map<Integer, String> npcNames(java.util.Collection<Integer> ids) throws Exception {
        ensure();
        Map<Integer, String> out = new HashMap<>();
        for (int id : ids) {
            NpcData.SrvNpc n = server.npcs.get(id);
            if (n != null) out.put(id, n.title == null || n.title.isEmpty() ? n.name : n.name + " (" + n.title + ")");
        }
        return out;
    }

    synchronized String npcName(int id) throws Exception {
        ensure();
        NpcData.SrvNpc n = server.npcs.get(id);
        if (n == null) return null;
        return n.title == null || n.title.isEmpty() ? n.name : n.name + " (" + n.title + ")";
    }

    /** {level, type} of the server NPC or null. */
    synchronized String[] levelType(int id) throws Exception {
        ensure();
        NpcData.SrvNpc n = server.npcs.get(id);
        return n == null ? null : new String[]{n.level, n.type, n.name};
    }

    Path dataPath() {
        return dataDir();
    }

    ItemIndex itemIndex() {
        return items;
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
            int srv = 0, both = 0;
            for (Entry e : entries.values()) {
                if (e.srv != null) srv++;
                if (e.srv != null && e.grpRow >= 0) both++;
            }
            out.put("serverItems", srv);
            out.put("clientItems", client.size());
            out.put("both", both);
            out.put("iconsChecked", true);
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
                    m.put("name", displayName(e));
                    m.put("icon", null);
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

    /** NPC -> skill references: {npcId, skillId, level, ai 0/1} and the NPC display name. */
    synchronized List<Object[]> skillRefs() throws Exception {
        ensure();
        List<Object[]> out = new ArrayList<>();
        for (Entry e : entries.values()) {
            if (e.srv == null) continue;
            for (NpcData.SkillRef r : e.srv.skills) out.add(new Object[]{e.id, r.id(), r.level(), false, displayName(e), e.srv.level});
            for (NpcData.SkillRef r : e.srv.aiSkills) out.add(new Object[]{e.id, r.id(), r.level(), true, displayName(e), e.srv.level});
        }
        return out;
    }

    public synchronized Map<String, Object> stats() {
        return Map.of("npcs", entries.size(), "built", !stamp.isEmpty(), "ms", builtMs);
    }
}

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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Items as one thing: server XML (game/data/stats/items) + client itemname-e.dat + *grp.dat + icon texture,
 * plus where the item is used (multisell, buylist, drop, spoil) and integrity issues.
 */
public final class ItemIndex {

    public enum Sev { error, warn, info }

    /** Issue catalogue: what it means in the game and what to do. */
    public enum Code {
        NO_CLIENT_NAME(Sev.error, tr("Нет названия в клиенте"),
                tr("Предмет есть на сервере, но не в itemname-e.dat: в игре он без названия и описания. Добавьте строку в itemname-e.dat (создание предмета в карточке).")),
        NO_CLIENT_GRP(Sev.error, tr("Нет графики в клиенте"),
                tr("Предмет есть на сервере, но не в weapongrp/armorgrp/etcitemgrp: в игре у него нет иконки и модели. Добавьте строку в нужный *grp.dat.")),
        REF_MISSING(Sev.error, tr("Ссылка на несуществующий предмет"),
                tr("Мультиселл, магазин или дроп ссылаются на id, которого нет на сервере: такая строка не работает или сервер пишет ошибку при загрузке.")),
        WRONG_GRP(Sev.info, tr("Графика в другом файле"),
                tr("Тип на сервере не совпадает с файлом графики клиента (например, браслет питомца — Armor на сервере, но в etcitemgrp). Для оригинальных предметов так задумано NCSoft; для своих предметов кладите графику в файл по типу. Щиты (lhand) в weapongrp — норма и сюда не попадают.")),
        ICON_MISSING(Sev.warn, tr("Иконка не найдена"),
                tr("Клиент ссылается на текстуру иконки, которой нет в пакетах клиента: в игре будет пустой квадрат.")),
        DUP_SERVER(Sev.warn, tr("Дубль id на сервере"),
                tr("Один id описан в нескольких основных файлах сервера: работает последний загруженный, остальные молча игнорируются.")),
        DUP_CLIENT(Sev.warn, tr("Дубль id в клиенте"),
                tr("Один id встречается в файле клиента несколько раз: клиент возьмёт одну из строк.")),
        CLIENT_ONLY(Sev.info, tr("Только в клиенте"),
                tr("Предмет есть в клиенте, но не на сервере: в игре он не появится. Обычно это нормально (неиспользуемые предметы корейского клиента).")),
        NAME_DIFF(Sev.info, tr("Название отличается"),
                tr("Название на сервере и в клиенте разное. Игрок видит клиентское; серверное — в логах и GM-командах."));

        final Sev sev;
        final String title;
        final String hint;

        Code(Sev sev, String title, String hint) {
            this.sev = sev;
            this.title = title;
            this.hint = hint;
        }
    }

    record Issue(Code code, String text) {
    }

    static final String NAMES = "itemname-e.dat";
    static final Map<String, String> GRP = new LinkedHashMap<>();

    static {
        GRP.put("Weapon", "weapongrp.dat");
        GRP.put("Armor", "armorgrp.dat");
        GRP.put("EtcItem", "etcitemgrp.dat");
    }

    static final class Entry {
        final int id;
        ServerData.SrvItem srv;
        int nameRow = -1;
        String cName, cAdd, cDesc;
        String grpFile;
        int grpRow = -1;
        String icons;
        String cWeight;
        final List<Issue> issues = new ArrayList<>();

        Entry(int id) {
            this.id = id;
        }

        Sev worst() {
            Sev w = null;
            for (Issue i : issues) if (w == null || i.code.sev.ordinal() < w.ordinal()) w = i.code.sev;
            return w;
        }

        String displayName() {
            if (cName != null && !cName.isEmpty()) return cName;
            return srv != null ? srv.name : "";
        }

        String firstIcon() {
            if (icons != null) {
                Matcher m = REF.matcher(icons);
                if (m.find()) return m.group(1);
            }
            return srv != null ? srv.sets.get("icon") : null;
        }
    }

    static final Pattern REF = Pattern.compile("\\[([A-Za-z0-9_]+\\.[A-Za-z0-9_.]+)\\]");

    private final Config config;
    private final DatStore dat;
    private final TexStore tex;

    private Map<Integer, Entry> entries = Map.of();
    private ServerData server;
    private String stamp = "";
    private long stampCheckedAt;
    private long stampCheckedVer = -1;
    private boolean iconsChecked;
    private long builtMs;

    public ItemIndex(Config config, DatStore dat, TexStore tex) {
        this.config = config;
        this.dat = dat;
        this.tex = tex;
    }

    private Path dataDir() {
        return config.serverDir().resolve("game").resolve("data");
    }

    private String currentStamp() throws Exception {
        StringBuilder sb = new StringBuilder(ServerData.stampOf(dataDir()));
        sb.append('|').append(dat.stamp(NAMES));
        for (String g : GRP.values()) sb.append('|').append(dat.stamp(g));
        return sb.toString();
    }

    /** Rebuild if server XML or client dats changed (or icons could not be checked yet because textures were indexing). */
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
        ServerData sd = server != null && s.startsWith(server.stamp + "|") ? server : ServerData.load(dataDir());
        Map<Integer, Entry> m = new TreeMap<>();
        for (ServerData.SrvItem it : sd.items.values()) m.computeIfAbsent(it.id, Entry::new).srv = it;

        // client names
        Map<Integer, Integer> seen = new java.util.HashMap<>();
        if (dat.readable(NAMES)) {
            DatStore.Projection p = dat.project(NAMES, "id", "name", "additionalname", "description");
            for (int r = 0; r < p.rows().size(); r++) {
                String[] v = p.rows().get(r);
                Integer id = num(v[0]);
                if (id == null) continue;
                Entry e = m.computeIfAbsent(id, Entry::new);
                if (e.nameRow >= 0) {
                    if (seen.merge(id, 1, Integer::sum) == 1) e.issues.add(new Issue(Code.DUP_CLIENT, tr("itemname-e.dat: строки {0} и {1}", e.nameRow + 1, r + 1)));
                    continue;
                }
                e.nameRow = r;
                e.cName = unwrap(v[1]);
                e.cAdd = unwrap(v[2]);
                e.cDesc = unwrap(v[3]);
            }
        }
        // client graphics
        for (String g : GRP.values()) {
            if (!dat.readable(g)) continue;
            DatStore.Projection p = dat.project(g, "object_id", "icon", "weight");
            for (int r = 0; r < p.rows().size(); r++) {
                String[] v = p.rows().get(r);
                Integer id = num(v[0]);
                if (id == null) continue;
                Entry e = m.computeIfAbsent(id, Entry::new);
                if (e.grpFile != null) {
                    e.issues.add(new Issue(Code.DUP_CLIENT, tr("графика: {0} и {1}", e.grpFile, g)));
                    continue;
                }
                e.grpFile = g;
                e.grpRow = r;
                e.icons = v[1];
                e.cWeight = v[2];
            }
        }

        // issues
        Set<String> texKeys = tex.refKeys();
        for (Entry e : m.values()) {
            ServerData.SrvItem s0 = e.srv;
            if (s0 != null) {
                if (e.nameRow < 0) e.issues.add(new Issue(Code.NO_CLIENT_NAME, s0.name));
                if (e.grpFile == null) e.issues.add(new Issue(Code.NO_CLIENT_GRP, s0.type + " → " + GRP.getOrDefault(s0.type, "?")));
                else if (GRP.containsKey(s0.type) && !GRP.get(s0.type).equals(e.grpFile)
                        && !("Armor".equals(s0.type) && "lhand".equals(s0.sets.get("bodypart")) && "weapongrp.dat".equals(e.grpFile)))
                    e.issues.add(new Issue(Code.WRONG_GRP, tr("сервер: {0}, клиент: {1}", s0.type, e.grpFile)));
                if (sd.duplicates.containsKey(e.id))
                    e.issues.add(new Issue(Code.DUP_SERVER, tr("{0} и {1}", s0.file, String.join(", ", sd.duplicates.get(e.id)))));
                if (e.cName != null && !sameName(s0.name, e.cName, e.cAdd))
                    e.issues.add(new Issue(Code.NAME_DIFF, tr("сервер «{0}», клиент «{1}»", s0.name, e.cName)));
            } else if (e.nameRow >= 0 || e.grpFile != null) {
                e.issues.add(new Issue(Code.CLIENT_ONLY, e.displayName()));
            }
            if (texKeys != null && e.icons != null) {
                Matcher mt = REF.matcher(e.icons);
                while (mt.find()) {
                    if (!texKeys.contains(mt.group(1).toLowerCase(Locale.ROOT))) e.issues.add(new Issue(Code.ICON_MISSING, mt.group(1)));
                }
            }
        }
        for (Map.Entry<Integer, List<ServerData.Ref>> r : sd.refs.entrySet()) {
            if (sd.items.containsKey(r.getKey())) continue;
            Entry e = m.computeIfAbsent(r.getKey(), Entry::new);
            for (ServerData.Ref ref : r.getValue())
                e.issues.add(new Issue(Code.REF_MISSING, kindName(ref.kind()) + " " + ref.owner() + " (" + ref.file() + ")"));
        }
        // a client file that cannot be read yet says nothing about what the client lacks
        if (dat.exists(NAMES) && !dat.readable(NAMES)) for (Entry e : m.values()) e.issues.removeIf(i -> i.code == Code.NO_CLIENT_NAME || i.code == Code.CLIENT_ONLY);
        boolean grp = true;
        for (String g : GRP.values()) grp &= !dat.exists(g) || dat.readable(g);
        if (!grp) for (Entry e : m.values()) e.issues.removeIf(i -> i.code == Code.NO_CLIENT_GRP);
        server = sd;
        entries = m;
        stamp = s;
        iconsChecked = texKeys != null;
        builtMs = System.currentTimeMillis() - t0;
    }

    /** Server "Lance - Critical Stun" == client name "Lance" + additionalname "Critical Stun"; <> and () are the same. */
    static boolean sameName(String srv, String name, String add) {
        String s = norm(srv);
        if (s.equals(norm(name))) return true;
        if (add == null || add.isEmpty()) return false;
        return s.equals(norm(name + " - " + add)) || s.equals(norm(name + " " + add)) || s.equals(norm(name + " (" + add + ")"));
    }

    static String norm(String v) {
        return v == null ? "" : v.replace('<', '(').replace('>', ')').replaceAll("\\s+", " ").trim().toLowerCase(Locale.ROOT);
    }

    static String kindName(String k) {
        return switch (k) {
            case "multisell-in" -> tr("мультиселл (цена)");
            case "multisell-out" -> tr("мультиселл (товар)");
            case "buylist" -> tr("магазин");
            case "spoil" -> tr("спойл");
            default -> tr("дроп");
        };
    }

    static Integer num(String v) {
        if (v == null) return null;
        try {
            return Integer.parseInt(v.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static String unwrap(String v) {
        if (v == null) return null;
        return v.length() >= 2 && v.startsWith("[") && v.endsWith("]") ? v.substring(1, v.length() - 1) : v;
    }

    // ---------------------------------------------------------------- API

    public synchronized Map<String, Object> list(String q, String type, String issues, int offset, int limit) throws Exception {
        ensure();
        String ql = q == null ? "" : q.trim().toLowerCase(Locale.ROOT);
        Integer qid = num(ql);
        List<Entry> res = new ArrayList<>();
        for (Entry e : entries.values()) {
            if (type != null && !type.isEmpty()) {
                String t = e.srv != null ? e.srv.type : e.grpFile == null ? "" : switch (e.grpFile) {
                    case "weapongrp.dat" -> "Weapon";
                    case "armorgrp.dat" -> "Armor";
                    default -> "EtcItem";
                };
                if (!t.equals(type)) continue;
            }
            if (issues != null && !issues.isEmpty()) {
                Sev w = e.worst();
                boolean ok = switch (issues) {
                    case "error" -> w == Sev.error;
                    case "warn" -> w == Sev.error || w == Sev.warn;
                    case "server" -> e.srv != null;
                    default -> w != null && w != Sev.info;
                };
                if (!ok) continue;
            }
            if (!ql.isEmpty()) {
                boolean hit = qid != null ? String.valueOf(e.id).startsWith(ql)
                        : contains(e.cName, ql) || (e.srv != null && contains(e.srv.name, ql)) || contains(e.cAdd, ql);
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
        out.put("iconsChecked", iconsChecked);
        return out;
    }

    private static boolean contains(String s, String q) {
        return s != null && s.toLowerCase(Locale.ROOT).contains(q);
    }

    private Map<String, Object> brief(Entry e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", e.id);
        m.put("name", e.displayName());
        m.put("add", e.cAdd == null || e.cAdd.isEmpty() ? null : e.cAdd);
        m.put("type", e.srv != null ? e.srv.type : null);
        m.put("server", e.srv != null);
        m.put("client", e.nameRow >= 0);
        m.put("icon", e.firstIcon());
        Sev w = e.worst();
        m.put("sev", w == null ? null : w.name());
        m.put("issues", e.issues.stream().filter(i -> i.code.sev != Sev.info).count());
        return m;
    }

    public synchronized Map<String, Object> card(int id) throws Exception {
        ensure();
        Entry e = entries.get(id);
        if (e == null) throw new ApiError(404, tr("Нет предмета {0} ни на сервере, ни в клиенте", id));
        Map<String, Object> m = brief(e);
        if (e.srv != null) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("name", e.srv.name);
            s.put("type", e.srv.type);
            s.put("file", e.srv.file);
            s.put("custom", e.srv.custom);
            s.put("overrides", e.srv.overrides);
            List<List<String>> sets = new ArrayList<>();
            e.srv.sets.forEach((k, v) -> sets.add(List.of(k, v)));
            s.put("sets", sets);
            List<List<String>> stats = new ArrayList<>();
            for (ServerData.Stat st : e.srv.stats) stats.add(List.of(st.type(), st.value()));
            s.put("stats", stats);
            s.put("extra", e.srv.extra);
            List<List<Integer>> sk = new ArrayList<>();
            for (int[] x : e.srv.skills) sk.add(List.of(x[0], x[1]));
            s.put("skills", sk);
            m.put("srv", s);
        }
        if (e.nameRow >= 0 || e.grpFile != null) {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("nameFile", e.nameRow >= 0 ? NAMES : null);
            c.put("nameRow", e.nameRow);
            c.put("name", e.cName);
            c.put("add", e.cAdd);
            c.put("desc", e.cDesc);
            c.put("grpFile", e.grpFile);
            c.put("grpRow", e.grpRow);
            List<String> icons = new ArrayList<>();
            if (e.icons != null) {
                Matcher mt = REF.matcher(e.icons);
                while (mt.find()) icons.add(mt.group(1));
            }
            c.put("icons", icons);
            c.put("weight", e.cWeight);
            m.put("cli", c);
        }
        List<Map<String, Object>> is = new ArrayList<>();
        for (Issue i : e.issues) is.add(issueJson(i, e.id));
        m.put("problems", is);
        List<Map<String, Object>> used = new ArrayList<>();
        List<ServerData.Ref> refs = server.refs.getOrDefault(id, List.of());
        for (ServerData.Ref r : refs.subList(0, Math.min(refs.size(), 300))) {
            Map<String, Object> u = new LinkedHashMap<>();
            u.put("kind", r.kind());
            u.put("kindName", kindName(r.kind()));
            u.put("owner", r.owner());
            u.put("file", r.file());
            u.put("detail", r.detail());
            used.add(u);
        }
        m.put("used", used);
        m.put("usedTotal", refs.size());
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

    /** Integrity report: summary per issue type, or the items of one type (paged). */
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
                if (e.nameRow >= 0) cli++;
                if (e.srv != null && e.nameRow >= 0) both++;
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
                    m.put("name", e.displayName());
                    m.put("icon", e.firstIcon());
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

    /** Server items whose handler is "Recipes" (recipe scrolls): id -> display name. */
    synchronized Map<Integer, String> recipeScrolls() throws Exception {
        ensure();
        Map<Integer, String> out = new TreeMap<>();
        for (Entry e : entries.values()) if (e.srv != null && "Recipes".equals(e.srv.sets.get("handler"))) out.put(e.id, e.displayName());
        return out;
    }

    /** Fresh entry for editing (null = unknown id). */
    synchronized Entry entry(int id) throws Exception {
        ensure();
        return entries.get(id);
    }

    /** Display name and icon for other cards (drops in an NPC card); null = unknown id. */
    synchronized String[] nameIcon(int id) throws Exception {
        ensure();
        Entry e = entries.get(id);
        return e == null ? null : new String[]{e.displayName(), e.firstIcon(), e.cAdd};
    }

    /** Bulk form of nameIcon: one freshness check for many ids. */
    synchronized Map<Integer, String[]> nameIcons(java.util.Collection<Integer> ids) throws Exception {
        ensure();
        Map<Integer, String[]> out = new java.util.HashMap<>();
        for (int id : ids) {
            Entry e = entries.get(id);
            if (e != null) out.put(id, new String[]{e.displayName(), e.firstIcon(), e.cAdd});
        }
        return out;
    }

    /** For the drop simulator: id -> herb flag (ex_immediate_effect), only items that exist on the server. */
    synchronized Map<Integer, Boolean> serverItems(java.util.Collection<Integer> ids) throws Exception {
        ensure();
        Map<Integer, Boolean> out = new java.util.HashMap<>();
        for (int id : ids) {
            Entry e = entries.get(id);
            if (e != null && e.srv != null) out.put(id, "true".equalsIgnoreCase(e.srv.sets.get("ex_immediate_effect")));
        }
        return out;
    }

    /** For the craft simulator: id -> {name, price, sourceKinds}. Only items that exist on the server. */
    synchronized Map<Integer, Map<String, Object>> craftInfo(java.util.Collection<Integer> ids) throws Exception {
        ensure();
        Map<Integer, Map<String, Object>> out = new java.util.HashMap<>();
        for (int id : ids) {
            Entry e = entries.get(id);
            if (e == null || e.srv == null) continue;
            Map<String, Object> o = new java.util.LinkedHashMap<>();
            o.put("name", e.srv.name);
            long price = 0;
            try {
                price = Long.parseLong(e.srv.sets.getOrDefault("price", "0").trim());
            } catch (NumberFormatException ignored) {
            }
            o.put("price", price);
            o.put("grade", e.srv.sets.get("crystal_type"));
            o.put("sellable", !"false".equalsIgnoreCase(e.srv.sets.get("is_sellable")));
            Set<String> kinds = new java.util.TreeSet<>();
            for (ServerData.Ref r : server.refs.getOrDefault(id, List.of())) kinds.add(r.kind());
            o.put("kinds", kinds);
            out.put(id, o);
        }
        return out;
    }

    /** Item -> skill references: {itemId, skillId, level}. */
    synchronized List<int[]> skillRefs() throws Exception {
        ensure();
        List<int[]> out = new ArrayList<>();
        for (ServerData.SrvItem it : server.items.values()) for (int[] s : it.skills) out.add(new int[]{it.id, s[0], s[1]});
        return out;
    }

    /** Next id after every id known to the server or the client. */
    public synchronized int suggestId() throws Exception {
        ensure();
        int max = 0;
        for (int id : entries.keySet()) max = Math.max(max, id);
        return max + 1;
    }

    Path dataDirPath() {
        return dataDir();
    }

    /** For tests and the status bar. */
    public synchronized Map<String, Object> stats() {
        return Map.of("items", entries.size(), "built", !stamp.isEmpty(), "ms", builtMs);
    }
}

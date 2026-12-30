// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.History;
import l2studio.http.WebServer.ApiError;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * player classes as L2J Mobius HF builds them. classList.xml (names, parent for the UI), templates (base stats and
 * creationPoints: a new character of a base class appears at a random node), initialEquipment.xml (items given at creation,
 * equipped=true is put on when the item can be worn), skill trees: a class's complete tree = the common tree (classSkillTree
 * without classId) + the trees of its chain by the parentClassId attribute of {@code <skillTree>} (not classList), later ones
 * overwriting the same skill id+level; a level is learnt only when the previous one is known. Config overrides of the spawn
 * point and starting adena/level/SP are reported.
 */
public final class ClassStudio {
    static final String EQUIP = "stats/players/initialEquipment.xml";
    static final String TEMPLATES = "stats/players/templates";
    static final String TREES = "stats/players/skillTrees";

    private final Path data;
    private final ItemIndex items;
    private final SkillIndex skills;
    private final History history;

    public ClassStudio(Path data, ItemIndex items, SkillIndex skills, History history) {
        this.data = data;
        this.items = items;
        this.skills = skills;
        this.history = history;
    }

    // ------------------------------------------------------------- model

    static final class Cls {
        int id, parent = -1, listParent = -1;
        String name;
        int tier;
        int root;
    }

    /** One {@code <skill>} of a tree. */
    static final class Learn {
        int skillId, level, getLevel;
        long sp;
        boolean autoGet, byNpc, byFs;
        String file;
        int treeClass; // -1 = common tree
        final List<long[]> items = new ArrayList<>();
        final List<int[]> pre = new ArrayList<>();
        final List<String> extra = new ArrayList<>();
    }

    static final class Template {
        String file;
        final Map<String, String> stats = new LinkedHashMap<>();
        final List<int[]> points = new ArrayList<>();
    }

    private record Loaded(Map<Integer, Cls> classes, Map<Integer, Template> templates, Map<Integer, List<long[]>> equip,
                          Map<Integer, List<Learn>> trees, List<Learn> common, Map<Integer, Integer> treeParent,
                          Map<Integer, Set<String>> treeFiles, List<String> fileIssues) {
    }

    private Loaded cache;
    private String cacheKey = "";

    private static DocumentBuilder builder() throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setIgnoringComments(true);
        return f.newDocumentBuilder();
    }

    private List<Path> xmls(String dir) throws Exception {
        Path d = data.resolve(dir);
        if (!Files.isDirectory(d)) return List.of();
        try (Stream<Path> s = Files.walk(d)) {
            return s.filter(p -> Files.isRegularFile(p) && p.toString().toLowerCase().endsWith(".xml")).sorted().toList();
        }
    }

    private String rel(Path p) {
        return data.relativize(p).toString().replace('\\', '/');
    }

    private String key() throws Exception {
        StringBuilder sb = new StringBuilder().append(History.version);
        List<Path> all = new ArrayList<>(xmls(TEMPLATES));
        all.addAll(xmls(TREES));
        all.add(data.resolve(EQUIP));
        all.add(data.resolve("stats/players/classList.xml"));
        for (Path p : all) if (Files.isRegularFile(p)) sb.append('|').append(Files.size(p)).append('_').append(Files.getLastModifiedTime(p).toMillis());
        return sb.toString();
    }

    private synchronized Loaded load() throws Exception {
        String k = key();
        if (cache != null && k.equals(cacheKey)) return cache;
        DocumentBuilder b = builder();
        List<String> fileIssues = new ArrayList<>();
        // classes
        Map<Integer, Cls> classes = new TreeMap<>();
        Path cl = data.resolve("stats/players/classList.xml");
        if (!Files.isRegularFile(cl)) throw new ApiError(404, tr("Нет stats/players/classList.xml"));
        for (Element e : NpcData.children(b.parse(cl.toFile()).getDocumentElement())) {
            if (!e.getTagName().equals("class")) continue;
            Cls c = new Cls();
            c.id = NpcData.intAttr(e, "classId");
            c.name = e.getAttribute("name");
            int p = NpcData.intAttr(e, "parentClassId");
            c.listParent = p == Integer.MIN_VALUE ? -1 : p;
            classes.put(c.id, c);
        }
        // templates
        Map<Integer, Template> templates = new HashMap<>();
        for (Path p : xmls(TEMPLATES)) {
            Document d;
            try {
                d = b.parse(p.toFile());
            } catch (Exception ex) {
                fileIssues.add(tr("{0}: XML не читается — {1}", rel(p), ex.getMessage()));
                continue;
            }
            Element root = d.getDocumentElement();
            Element cid = NpcData.child(root, "classId");
            if (cid == null) continue;
            int id;
            try {
                id = Integer.parseInt(cid.getTextContent().trim());
            } catch (NumberFormatException ex) {
                fileIssues.add(tr("{0}: classId не число", rel(p)));
                continue;
            }
            Template t = new Template();
            t.file = rel(p);
            Element sd = NpcData.child(root, "staticData");
            if (sd != null) {
                for (Element e : NpcData.children(sd)) {
                    String n = e.getTagName();
                    if (n.equals("creationPoints")) {
                        for (Element node : NpcData.children(e))
                            if (node.getTagName().equals("node")) t.points.add(new int[] {NpcData.intAttr(node, "x"), NpcData.intAttr(node, "y"), NpcData.intAttr(node, "z")});
                    } else if (n.startsWith("base") && NpcData.children(e).isEmpty()) t.stats.put(n, e.getTextContent().trim());
                    else if (n.equals("baseMoveSpd")) {
                        Element run = NpcData.child(e, "run");
                        if (run != null) t.stats.put("runSpd", run.getTextContent().trim());
                    }
                }
            }
            if (templates.containsKey(id)) fileIssues.add(tr("{0}: шаблон класса {1} уже есть в {2} — сервер возьмёт загруженный позже", rel(p), id, templates.get(id).file));
            templates.put(id, t);
        }
        // initial equipment
        Map<Integer, List<long[]>> equip = new TreeMap<>();
        Path eq = data.resolve(EQUIP);
        if (Files.isRegularFile(eq)) {
            for (Element e : NpcData.children(b.parse(eq.toFile()).getDocumentElement())) {
                if (!e.getTagName().equals("equipment")) continue;
                List<long[]> l = new ArrayList<>();
                for (Element it : NpcData.children(e)) {
                    if (!it.getTagName().equals("item")) continue;
                    long cnt;
                    try {
                        cnt = Long.parseLong(it.getAttribute("count").trim());
                    } catch (NumberFormatException ex) {
                        cnt = -1;
                    }
                    l.add(new long[] {NpcData.intAttr(it, "id"), cnt, "true".equalsIgnoreCase(it.getAttribute("equipped")) ? 1 : 0});
                }
                equip.put(NpcData.intAttr(e, "classId"), l); // a later block replaces an earlier one, like the server's map
            }
        }
        // trees
        Map<Integer, List<Learn>> trees = new HashMap<>();
        Map<Integer, Integer> treeParent = new HashMap<>();
        Map<Integer, Set<String>> treeFiles = new HashMap<>();
        List<Learn> common = new ArrayList<>();
        for (Path p : xmls(TREES)) {
            Document d;
            try {
                d = b.parse(p.toFile());
            } catch (Exception ex) {
                fileIssues.add(tr("{0}: XML не читается — {1}", rel(p), ex.getMessage()));
                continue;
            }
            for (Element tree : NpcData.children(d.getDocumentElement())) {
                if (!tree.getTagName().equals("skillTree") || !tree.getAttribute("type").equals("classSkillTree")) continue;
                int cid = NpcData.intAttr(tree, "classId");
                int par = NpcData.intAttr(tree, "parentClassId");
                if (cid != Integer.MIN_VALUE && par != Integer.MIN_VALUE && par != cid && par > -1) treeParent.putIfAbsent(cid, par);
                if (cid != Integer.MIN_VALUE) treeFiles.computeIfAbsent(cid, x -> new java.util.TreeSet<>()).add(rel(p));
                for (Element s : NpcData.children(tree)) {
                    if (!s.getTagName().equals("skill")) continue;
                    Learn l = new Learn();
                    l.skillId = NpcData.intAttr(s, "skillId");
                    l.level = NpcData.intAttr(s, "skillLevel");
                    int gl = NpcData.intAttr(s, "getLevel");
                    l.getLevel = gl == Integer.MIN_VALUE ? 0 : gl;
                    try {
                        l.sp = s.getAttribute("levelUpSp").isBlank() ? 0 : Long.parseLong(s.getAttribute("levelUpSp").trim());
                    } catch (NumberFormatException ex) {
                        l.sp = -1;
                    }
                    l.autoGet = "true".equalsIgnoreCase(s.getAttribute("autoGet"));
                    l.byNpc = "true".equalsIgnoreCase(s.getAttribute("learnedByNpc"));
                    l.byFs = "true".equalsIgnoreCase(s.getAttribute("learnedByFS"));
                    l.file = rel(p);
                    l.treeClass = cid == Integer.MIN_VALUE ? -1 : cid;
                    for (Element c : NpcData.children(s)) {
                        switch (c.getTagName()) {
                            case "item" -> {
                                long cnt;
                                try {
                                    cnt = Long.parseLong(c.getAttribute("count").trim());
                                } catch (NumberFormatException ex) {
                                    cnt = -1;
                                }
                                l.items.add(new long[] {NpcData.intAttr(c, "id"), cnt});
                            }
                            case "preRequisiteSkill" -> l.pre.add(new int[] {NpcData.intAttr(c, "id"), NpcData.intAttr(c, "lvl")});
                            default -> l.extra.add(c.getTagName() + (c.getTextContent().isBlank() ? "" : " " + c.getTextContent().trim()));
                        }
                    }
                    if (cid == Integer.MIN_VALUE) common.add(l);
                    else trees.computeIfAbsent(cid, x -> new ArrayList<>()).add(l);
                }
            }
        }
        // The server inherits by the skillTree parentClassId; classList's parent is only read into ClassInfoHolder, unused.
        for (Cls c : classes.values()) c.parent = treeParent.getOrDefault(c.id, c.listParent);
        for (Cls c : classes.values()) {
            int t = 0, cur = c.id;
            Set<Integer> seen = new java.util.HashSet<>();
            while (classes.containsKey(cur) && classes.get(cur).parent >= 0 && seen.add(cur)) {
                cur = classes.get(cur).parent;
                t++;
            }
            c.tier = t;
            c.root = cur;
        }
        cache = new Loaded(classes, templates, equip, trees, common, treeParent, treeFiles, fileIssues);
        cacheKey = k;
        return cache;
    }

    /** The chain the server uses: this class, then parents by the skillTree parentClassId, root first. */
    private static List<Integer> chain(Loaded l, int id) {
        List<Integer> out = new ArrayList<>();
        Integer cur = id;
        Set<Integer> seen = new java.util.HashSet<>();
        while (cur != null && seen.add(cur)) {
            out.addFirst(cur);
            cur = l.treeParent().get(cur);
        }
        return out;
    }

    /** Complete tree as SkillTreeData builds it: common, then the chain root→class; same skill id+level overwritten. */
    private static Map<Long, Learn> complete(Loaded l, int id, Map<Long, Learn> overridden) {
        Map<Long, Learn> m = new LinkedHashMap<>();
        for (Learn x : l.common()) m.put(hash(x), x);
        for (int c : chain(l, id)) {
            for (Learn x : l.trees().getOrDefault(c, List.of())) {
                Learn prev = m.put(hash(x), x);
                if (prev != null && overridden != null && prev.treeClass != x.treeClass) overridden.put(hash(x), prev);
            }
        }
        return m;
    }

    private static long hash(Learn x) {
        return ((long) x.skillId << 20) | (x.level & 0xFFFFF);
    }

    private static Map<String, Object> issue(String sev, String text) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sev", sev);
        m.put("text", text);
        return m;
    }

    // ------------------------------------------------------------- checks

    private List<Map<String, Object>> check(Loaded l, Cls c, Map<Integer, Integer> skillLevels) throws Exception {
        List<Map<String, Object>> out = new ArrayList<>();
        boolean base = c.parent < 0;
        Template t = l.templates().get(c.id);
        if (t == null) out.add(issue("error", tr("Нет шаблона (stats/players/templates) — сервер не знает статов класса")));
        else if (base && t.points.isEmpty()) out.add(issue("error", tr("Нет точек появления (creationPoints) — создание персонажа этого класса упадёт")));
        if (!l.trees().containsKey(c.id)) out.add(issue("warn", tr("Нет своего дерева скиллов — сервер пишет «Skilltree for class is not defined», учить нечего")));
        Integer tp = l.treeParent().get(c.id);
        if (c.listParent >= 0 && l.trees().containsKey(c.id) && tp == null)
            out.add(issue("error", tr("В дереве скиллов нет parentClassId (в classList родитель {0}) — скиллы прошлых профессий этому классу не достанутся", c.listParent)));
        else if (tp != null && c.listParent != tp)
            out.add(issue("info", tr("В classList.xml родитель {0}, а в дереве скиллов {1}. Сервер наследует скиллы по дереву; родителя из classList он не использует — неточность только в справочнике", c.listParent, tp)));
        if (base) {
            List<long[]> eq = l.equip().get(c.id);
            if (eq == null) out.add(issue("info", tr("Нет стартовых вещей (initialEquipment.xml) — персонаж появится голым")));
            else out.addAll(equipIssues(eq));
        }
        Map<Long, Learn> tree = complete(l, c.id, null);
        Map<Integer, Set<Integer>> levels = new HashMap<>();
        for (Learn x : tree.values()) levels.computeIfAbsent(x.skillId, k -> new java.util.TreeSet<>()).add(x.level);
        int bad = 0;
        for (Learn x : l.trees().getOrDefault(c.id, List.of())) {
            if (bad > 40) break;
            String who = tr("скилл {0} ур. {1}", x.skillId, x.level);
            Integer max = skillLevels.get(x.skillId);
            if (max == null) {
                out.add(issue("error", tr("{0}: такого скилла нет на сервере", who)));
                bad++;
                continue;
            }
            if (x.level < 1 || (x.level > max && x.level < 100)) {
                out.add(issue("error", tr("{0}: у скилла уровней {1}", who, max)));
                bad++;
            }
            if (x.level > 1 && x.level < 100 && !levels.get(x.skillId).contains(x.level - 1)) {
                out.add(issue("error", tr("{0}: нет ур. {1} в дереве — сервер учит уровень только после предыдущего, этот не выучить", who, x.level - 1)));
                bad++;
            }
            if (!x.autoGet && !x.byNpc && !x.byFs) {
                out.add(issue("warn", tr("{0}: ни autoGet, ни learnedByNpc, ни learnedByFS — так его не получить", who)));
                bad++;
            }
            if (x.sp < 0) out.add(issue("error", tr("{0}: levelUpSp не число", who)));
            for (long[] it : x.items) {
                ItemIndex.Entry e = items.entry((int) it[0]);
                if (e == null || e.srv == null) {
                    out.add(issue("error", tr("{0}: нужен предмет {1}, а его нет на сервере", who, it[0])));
                    bad++;
                }
            }
            for (int[] p : x.pre) if (!skillLevels.containsKey(p[0])) out.add(issue("error", tr("{0}: предварительный скилл {1} не существует", who, p[0])));
        }
        return out;
    }

    private List<Map<String, Object>> equipIssues(List<long[]> eq) throws Exception {
        List<Map<String, Object>> out = new ArrayList<>();
        Map<String, Long> slots = new HashMap<>();
        for (long[] it : eq) {
            ItemIndex.Entry e = items.entry((int) it[0]);
            if (e == null || e.srv == null) {
                out.add(issue("error", tr("Стартовый предмет {0} не существует — сервер пропустит его («Could not create item»)", it[0])));
                continue;
            }
            if (it[1] <= 0) out.add(issue("error", tr("Стартовый предмет {0}: количество {1}", it[0], it[1])));
            if (it[1] > 1 && !"true".equalsIgnoreCase(e.srv.sets.get("is_stackable")) && !"EtcItem".equals(e.srv.type))
                out.add(issue("warn", tr("{0} ×{1}: предмет не складывается — будет {2} отдельных вещей", e.displayName(), it[1], it[1])));
            String bp = e.srv.sets.get("bodypart");
            if (it[2] == 1) {
                if (bp == null || bp.isBlank()) out.add(issue("info", tr("{0}: equipped=true, но это не надевается — просто ляжет в инвентарь", e.displayName())));
                else {
                    Long prev = slots.put(bp, it[0]);
                    if (prev != null) out.add(issue("warn", tr("Слот «{0}»: надеваются и {1}, и {2} — останется надетым последний", bp, prev, it[0])));
                }
            }
        }
        return out;
    }

    private Map<Integer, Integer> skillLevels() throws Exception {
        Map<Integer, Integer> m = new HashMap<>();
        for (Map<String, Object> s : skills.serverSkills()) m.put((Integer) s.get("id"), (Integer) s.get("levels"));
        return m;
    }

    /** Config settings that change what a new character gets. */
    private List<String> overrides() {
        List<String> out = new ArrayList<>();
        Path cfg = data.getParent().resolve("config");
        if ("true".equalsIgnoreCase(ini(cfg.resolve("Custom/StartingLocation.ini"), "CustomStartingLocation")))
            out.add(tr("Custom/StartingLocation.ini: CustomStartingLocation = True — все новые персонажи появляются в {0}, {1}, {2}; точки классов не используются", ini(cfg.resolve("Custom/StartingLocation.ini"), "CustomStartingLocX"), ini(cfg.resolve("Custom/StartingLocation.ini"), "CustomStartingLocY"), ini(cfg.resolve("Custom/StartingLocation.ini"), "CustomStartingLocZ")));
        if ("true".equalsIgnoreCase(ini(cfg.resolve("Custom/FactionSystem.ini"), "EnableFactionSystem")))
            out.add(tr("Custom/FactionSystem.ini: фракции включены — новые персонажи появляются в StartingLocation = {0}", ini(cfg.resolve("Custom/FactionSystem.ini"), "StartingLocation")));
        for (String k : List.of("StartingAdena", "StartingLevel", "StartingSP")) {
            String v = ini(cfg.resolve("Player.ini"), k);
            if (v != null && !v.equals("0") && !(k.equals("StartingLevel") && v.equals("1"))) out.add("Player.ini: " + k + " = " + v);
        }
        Path races = cfg.resolve("Custom/AllowedPlayerRaces.ini");
        for (String r : List.of("Human", "Elf", "DarkElf", "Orc", "Dwarf", "Kamael"))
            if ("false".equalsIgnoreCase(ini(races, "Allow" + r))) out.add(tr("Custom/AllowedPlayerRaces.ini: Allow{0} = False — эту расу создать нельзя", r));
        return out;
    }

    private static String ini(Path p, String key) {
        try {
            Matcher m = Pattern.compile("(?m)^\\s*" + Pattern.quote(key) + "\\s*=\\s*(.*?)\\s*$").matcher(Files.readString(p, StandardCharsets.ISO_8859_1));
            return m.find() ? m.group(1) : null;
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------- read API

    public synchronized Map<String, Object> list() throws Exception {
        Loaded l = load();
        Map<Integer, Integer> sl = skillLevels();
        List<Map<String, Object>> rows = new ArrayList<>();
        int err = 0, warn = 0;
        for (Cls c : l.classes().values()) {
            List<Map<String, Object>> is = check(l, c, sl);
            boolean e = is.stream().anyMatch(i -> "error".equals(i.get("sev")));
            boolean w = is.stream().anyMatch(i -> "warn".equals(i.get("sev")));
            if (e) err++;
            else if (w) warn++;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.id);
            m.put("name", c.name);
            m.put("parent", c.parent);
            m.put("tier", c.tier);
            m.put("root", c.root);
            m.put("skills", complete(l, c.id, null).size());
            m.put("errors", is.stream().filter(i -> "error".equals(i.get("sev"))).count());
            m.put("warnings", is.stream().filter(i -> "warn".equals(i.get("sev"))).count());
            rows.add(m);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", rows.size());
        out.put("withErrors", err);
        out.put("withWarnings", warn);
        out.put("common", l.common().size());
        out.put("overrides", overrides());
        out.put("fileIssues", l.fileIssues());
        out.put("rows", rows);
        return out;
    }

    private Map<String, Object> itemJson(long id, long count) throws Exception {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("id", id);
        o.put("count", count);
        String[] ni = items.nameIcon((int) id);
        o.put("name", ni == null ? null : ni[0]);
        o.put("icon", ni == null ? null : ni[1]);
        return o;
    }

    public synchronized Map<String, Object> card(int id) throws Exception {
        Loaded l = load();
        Cls c = l.classes().get(id);
        if (c == null) throw new ApiError(404, tr("Нет класса {0}", id));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.id);
        m.put("name", c.name);
        m.put("parent", c.parent);
        m.put("listParent", c.listParent);
        m.put("tier", c.tier);
        m.put("root", c.root);
        m.put("base", c.parent < 0);
        List<Map<String, Object>> ch = new ArrayList<>();
        for (int x : chain(l, id)) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", x);
            Cls cx = l.classes().get(x);
            o.put("name", cx == null ? tr("класс {0}", x) : cx.name);
            o.put("files", l.treeFiles().getOrDefault(x, Set.of()));
            ch.add(o);
        }
        m.put("chain", ch);
        List<Map<String, Object>> kids = new ArrayList<>();
        for (Cls k : l.classes().values()) if (k.parent == id) kids.add(Map.of("id", k.id, "name", k.name));
        m.put("children", kids);
        m.put("issues", check(l, c, skillLevels()));
        Template t = l.templates().get(id);
        if (t != null) {
            Map<String, Object> tm = new LinkedHashMap<>();
            tm.put("file", t.file);
            tm.put("stats", t.stats);
            List<Map<String, Object>> pts = new ArrayList<>();
            for (int[] p : t.points) pts.add(Map.of("x", p[0], "y", p[1], "z", p[2]));
            tm.put("points", pts);
            tm.put("rev", rev(t.file));
            m.put("template", tm);
        } else m.put("template", null);
        List<long[]> eq = l.equip().get(id);
        if (eq != null) {
            List<Map<String, Object>> el = new ArrayList<>();
            for (long[] it : eq) {
                Map<String, Object> o = itemJson(it[0], it[1]);
                o.put("equipped", it[2] == 1);
                el.add(o);
            }
            m.put("equipment", el);
        } else m.put("equipment", null);
        m.put("equipRev", rev(EQUIP));
        // complete tree
        Map<Long, Learn> over = new HashMap<>();
        Map<Long, Learn> tree = complete(l, id, over);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Learn x : tree.values()) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("skillId", x.skillId);
            o.put("level", x.level);
            String[] n = skills.nameIcon(x.skillId, Math.max(1, x.level));
            o.put("name", n == null ? null : n[0]);
            o.put("icon", n == null ? null : n[1]);
            o.put("getLevel", x.getLevel);
            o.put("sp", x.sp);
            o.put("how", x.autoGet ? "auto" : x.byNpc ? "npc" : x.byFs ? "fs" : "none");
            o.put("flags", List.of(x.autoGet, x.byNpc, x.byFs));
            o.put("from", x.treeClass);
            o.put("file", x.file);
            List<Map<String, Object>> its = new ArrayList<>();
            for (long[] it : x.items) its.add(itemJson(it[0], it[1]));
            o.put("items", its);
            List<Map<String, Object>> pre = new ArrayList<>();
            for (int[] p : x.pre) {
                String[] pn = skills.nameIcon(p[0], Math.max(1, p[1]));
                Map<String, Object> pm = new LinkedHashMap<>();
                pm.put("id", p[0]);
                pm.put("lvl", p[1]);
                pm.put("name", pn == null ? null : pn[0]);
                pre.add(pm);
            }
            o.put("pre", pre);
            o.put("extra", x.extra);
            Learn ov = over.get(hash(x));
            o.put("overrides", ov == null ? null : ov.treeClass);
            rows.add(o);
        }
        rows.sort((a, b) -> {
            int g = Integer.compare((Integer) a.get("getLevel"), (Integer) b.get("getLevel"));
            if (g != 0) return g;
            int s = Integer.compare((Integer) a.get("skillId"), (Integer) b.get("skillId"));
            return s != 0 ? s : Integer.compare((Integer) a.get("level"), (Integer) b.get("level"));
        });
        m.put("tree", rows);
        Map<String, String> revs = new LinkedHashMap<>();
        for (String f : l.treeFiles().getOrDefault(id, Set.of())) revs.put(f, rev(f));
        m.put("treeRevs", revs);
        m.put("overrides", overrides());
        return m;
    }

    // ------------------------------------------------------------- write: skill tree rows

    private static final Pattern ATTR = Pattern.compile("([\\w.:-]+)\\s*=\\s*\"([^\"]*)\"");

    private static Map<String, String> attrs(String text, NpcEditor.El e) {
        Map<String, String> m = new LinkedHashMap<>();
        Matcher a = ATTR.matcher(text);
        a.region(e.start, e.openEnd);
        while (a.find()) m.put(a.group(1), a.group(2));
        return m;
    }

    private static String indentOf(String text, int pos) {
        int ls = text.lastIndexOf('\n', pos - 1) + 1;
        String pre = text.substring(ls, pos);
        return pre.isBlank() ? pre : "";
    }

    /**
     * body: { rev, file, orig: {skillId, level} | null, delete?, skillId, level, getLevel, sp, autoGet, learnedByNpc, learnedByFS,
     * items: [{id, count}], pre: [{id, lvl}] } → one {@code <skill>} of this class's own {@code <skillTree>} in that file.
     * Unknown attributes and other children (race, socialClass…) of an edited row are kept.
     */
    public synchronized Map<String, Object> saveTreeSkill(int classId, Map<String, Object> body) throws Exception {
        Loaded l = load();
        Cls c = l.classes().get(classId);
        if (c == null) throw new ApiError(404, tr("Нет класса {0}", classId));
        Set<String> own = l.treeFiles().getOrDefault(classId, Set.of());
        if (own.isEmpty()) throw new ApiError(409, tr("У класса нет своего дерева скиллов — создайте файл в stats/players/skillTrees вручную"));
        String file = body.get("file") instanceof String f && !f.isBlank() ? f : own.iterator().next();
        if (!own.contains(file)) throw new ApiError(400, tr("{0}: не дерево этого класса", file));
        checkRev(file, body);
        Map<?, ?> orig = body.get("orig") instanceof Map<?, ?> o ? o : null;
        boolean del = Boolean.TRUE.equals(body.get("delete"));
        if (del && orig == null) throw new ApiError(400, tr("Что удалять: нужен orig"));
        Path p = data.resolve(file);
        String text = Files.readString(p, StandardCharsets.UTF_8);
        String eol = text.contains("\r\n") ? "\r\n" : "\n";
        int root = text.indexOf("<list");
        if (root < 0) throw new ApiError(500, tr("{0}: нет <list>", file));
        NpcEditor.El tree = null;
        for (NpcEditor.El k : NpcEditor.tree(text, root, text.length()).kids) {
            if (!k.name.equals("skillTree")) continue;
            Map<String, String> a = attrs(text, k);
            if ("classSkillTree".equals(a.get("type")) && String.valueOf(classId).equals(a.get("classId"))) {
                tree = k;
                break; // the first block of this class in the file
            }
        }
        if (tree == null || tree.self) throw new ApiError(409, tr("{0}: нет блока <skillTree> класса {1}", file, classId));
        List<NpcEditor.El> skillEls = tree.kids.stream().filter(k -> k.name.equals("skill")).toList();
        NpcEditor.El cur = null;
        if (orig != null) {
            String oid = String.valueOf(intOf(orig.get("skillId"), "orig.skillId")), olv = String.valueOf(intOf(orig.get("level"), "orig.level"));
            for (NpcEditor.El k : skillEls) {
                Map<String, String> a = attrs(text, k);
                if (oid.equals(a.get("skillId")) && olv.equals(a.get("skillLevel"))) {
                    if (cur != null) throw new ApiError(409, tr("В блоке два одинаковых скилла {0} ур. {1} — правьте файл вручную", oid, olv));
                    cur = k;
                }
            }
            if (cur == null) throw new ApiError(409, tr("Скилл {0} ур. {1} в {2} не найден — обновите карточку", oid, olv, file));
        }
        String what;
        String out;
        if (del) {
            if (skillEls.size() == 1) throw new ApiError(400, tr("Это единственный скилл блока — схема сервера требует хотя бы один"));
            what = tr("убран скилл {0} ур. {1}", orig.get("skillId"), orig.get("level"));
            int[] r = lineSpan(text, cur);
            out = text.substring(0, r[0]) + text.substring(r[1]);
        } else {
            int sid = intOf(body.get("skillId"), tr("id скилла")), lv = intOf(body.get("level"), tr("Уровень скилла"));
            int gl = intOf(body.get("getLevel"), tr("Уровень персонажа"));
            long sp = longOf(body.getOrDefault("sp", 0), "SP");
            Map<Integer, Integer> sl = skillLevels();
            if (!sl.containsKey(sid)) throw new ApiError(400, tr("Скилла {0} нет на сервере", sid));
            if (lv < 1 || lv > sl.get(sid)) throw new ApiError(400, tr("Скилл {0}: уровни 1–{1}", sid, sl.get(sid)));
            if (gl < 1 || gl > 85) throw new ApiError(400, tr("Уровень персонажа: 1–85 (схема сервера)"));
            if (sp < 0) throw new ApiError(400, tr("SP не может быть меньше 0"));
            for (NpcEditor.El k : skillEls) {
                if (k == cur) continue;
                Map<String, String> a = attrs(text, k);
                if (String.valueOf(sid).equals(a.get("skillId")) && String.valueOf(lv).equals(a.get("skillLevel")))
                    throw new ApiError(400, tr("Скилл {0} ур. {1} уже есть в этом дереве", sid, lv));
            }
            List<long[]> its = new ArrayList<>();
            for (Object o : body.get("items") instanceof List<?> x ? x : List.of()) {
                if (!(o instanceof Map<?, ?> m)) throw new ApiError(400, tr("Предмет: плохой элемент"));
                int id = intOf(m.get("id"), tr("id предмета"));
                long cnt = longOf(m.get("count"), tr("Количество"));
                if (cnt <= 0) throw new ApiError(400, tr("Предмет {0}: количество больше 0", id));
                ItemIndex.Entry e = items.entry(id);
                if (e == null || e.srv == null) throw new ApiError(400, tr("Предмета {0} нет на сервере", id));
                its.add(new long[] {id, cnt});
            }
            List<int[]> pre = new ArrayList<>();
            for (Object o : body.get("pre") instanceof List<?> x ? x : List.of()) {
                if (!(o instanceof Map<?, ?> m)) throw new ApiError(400, tr("Предварительный скилл: плохой элемент"));
                int id = intOf(m.get("id"), tr("id предварительного скилла")), plv = intOf(m.get("lvl"), tr("Уровень предварительного скилла"));
                if (!sl.containsKey(id)) throw new ApiError(400, tr("Предварительного скилла {0} нет на сервере", id));
                if (plv < 1 || plv > sl.get(id)) throw new ApiError(400, tr("Предварительный скилл {0}: уровни 1–{1}", id, sl.get(id)));
                pre.add(new int[] {id, plv});
            }
            String name = null;
            for (Map<String, Object> sk : skills.serverSkills()) if (((Integer) sk.get("id")) == sid) name = String.valueOf(sk.get("name"));
            Map<String, String> a = cur == null ? new LinkedHashMap<>() : attrs(text, cur);
            Map<String, String> na = new LinkedHashMap<>();
            na.put("skillName", ServerXml.esc(name == null || name.isBlank() ? "skill " + sid : name));
            na.put("skillId", String.valueOf(sid));
            na.put("skillLevel", String.valueOf(lv));
            na.put("getLevel", String.valueOf(gl));
            if (sp > 0) na.put("levelUpSp", String.valueOf(sp));
            for (String[] f : new String[][] {{"autoGet", "autoGet"}, {"learnedByNpc", "learnedByNpc"}, {"learnedByFS", "learnedByFS"}})
                if (Boolean.TRUE.equals(body.get(f[1]))) na.put(f[0], "true");
            Set<String> known = Set.of("skillName", "skillId", "skillLevel", "getLevel", "levelUpSp", "autoGet", "learnedByNpc", "learnedByFS");
            Map<String, String> fa = new LinkedHashMap<>();
            for (Map.Entry<String, String> e : a.entrySet()) if (!known.contains(e.getKey())) fa.put(e.getKey(), e.getValue());
            Map<String, String> ordered = new LinkedHashMap<>(na);
            ordered.putAll(fa); // unknown attributes (residenceSkill…) after the known ones
            String ind;
            int at;
            if (cur != null) ind = indentOf(text, cur.start);
            else ind = skillEls.isEmpty() ? indentOf(text, tree.start) + "\t" : indentOf(text, skillEls.getFirst().start);
            String ci = ind + "\t";
            StringBuilder sb = new StringBuilder(ind).append("<skill");
            for (Map.Entry<String, String> e : ordered.entrySet()) sb.append(' ').append(e.getKey()).append("=\"").append(e.getValue()).append('"');
            List<String> kids = new ArrayList<>();
            if (cur != null)
                for (NpcEditor.El k : cur.kids) if (!k.name.equals("item") && !k.name.equals("preRequisiteSkill")) kids.add(text.substring(k.start, k.end));
            for (int[] x : pre) kids.add("<preRequisiteSkill id=\"" + x[0] + "\" lvl=\"" + x[1] + "\" />");
            for (long[] x : its) kids.add("<item id=\"" + x[0] + "\" count=\"" + x[1] + "\" />");
            if (kids.isEmpty()) sb.append(" />");
            else {
                sb.append('>').append(eol);
                for (String k : kids) sb.append(ci).append(k).append(eol);
                sb.append(ind).append("</skill>");
            }
            sb.append(eol);
            if (cur != null) {
                int[] r = lineSpan(text, cur);
                out = text.substring(0, r[0]) + sb + text.substring(r[1]);
                what = tr("скилл {0} ур. {1}", sid, lv);
            } else {
                at = -1;
                for (NpcEditor.El k : skillEls) {
                    String g = attrs(text, k).get("getLevel");
                    int kg;
                    try {
                        kg = Integer.parseInt(g);
                    } catch (Exception ex) {
                        kg = 0;
                    }
                    if (kg > gl) {
                        at = lineSpan(text, k)[0];
                        break;
                    }
                }
                if (at < 0) at = skillEls.isEmpty() ? tree.openEnd : lineSpan(text, skillEls.getLast())[1];
                if (at == tree.openEnd) sb.insert(0, eol);
                out = text.substring(0, at) + sb + text.substring(at);
                what = tr("добавлен скилл {0} ур. {1}", sid, lv);
            }
        }
        if (out.equals(text)) throw new ApiError(400, tr("Нет изменений"));
        ServerXml.validate(out, file);
        String fo = out;
        Map<String, Object> h = history.write(p, "server", "edit", tr("Дерево скиллов {0}: {1}", c.name, what), f -> Files.writeString(f, fo, StandardCharsets.UTF_8));
        return done(h, tr("Персонажи увидят изменения после «Применить в игре» → Деревья скиллов (или перезапуска гейм-сервера). Уже выученные скиллы не отнимаются"));
    }

    /** The element with its own line when it stands alone on it: [lineStart, after the line break]. */
    private static int[] lineSpan(String text, NpcEditor.El e) {
        int ls = text.lastIndexOf('\n', e.start - 1) + 1;
        int s = text.substring(ls, e.start).isBlank() ? ls : e.start;
        int nl = text.indexOf('\n', e.end);
        int end = nl < 0 ? text.length() : nl + 1;
        if (!text.substring(e.end, end).isBlank()) end = e.end;
        return new int[] {s, end};
    }

    // ------------------------------------------------------------- write: initial equipment

    /** body: { items: [{id, count, equipped}] } → the {@code <equipment classId>} block (created when missing). */
    public synchronized Map<String, Object> saveEquipment(int classId, Map<String, Object> body) throws Exception {
        Loaded l = load();
        Cls c = l.classes().get(classId);
        if (c == null) throw new ApiError(404, tr("Нет класса {0}", classId));
        if (c.parent >= 0) throw new ApiError(400, tr("Стартовые вещи выдаются только при создании персонажа — это начальные классы"));
        List<?> list = body.get("items") instanceof List<?> x ? x : List.of();
        if (list.isEmpty()) throw new ApiError(400, tr("Нужен хотя бы один предмет (схема сервера требует item)"));
        checkRev(EQUIP, body);
        Path p = data.resolve(EQUIP);
        String text = Files.readString(p, StandardCharsets.UTF_8);
        String eol = text.contains("\r\n") ? "\r\n" : "\n";
        StringBuilder sb = new StringBuilder();
        sb.append("\t<equipment classId=\"").append(classId).append("\">").append(eol);
        for (Object o : list) {
            if (!(o instanceof Map<?, ?> m)) throw new ApiError(400, tr("Предмет: плохой элемент"));
            int id = intOf(m.get("id"), tr("id предмета"));
            long cnt = longOf(m.get("count"), tr("Количество"));
            if (cnt <= 0) throw new ApiError(400, tr("Предмет {0}: количество больше 0", id));
            ItemIndex.Entry e = items.entry(id);
            if (e == null || e.srv == null) throw new ApiError(400, tr("Предмет {0}: такого нет на сервере", id));
            sb.append("\t\t<item id=\"").append(id).append("\" count=\"").append(cnt).append('"');
            if (Boolean.TRUE.equals(m.get("equipped"))) sb.append(" equipped=\"true\"");
            sb.append(" /> <!-- ").append(e.displayName().replace("--", "-")).append(" -->").append(eol);
        }
        sb.append("\t</equipment>").append(eol);
        int root = text.indexOf("<list");
        if (root < 0) throw new ApiError(500, tr("{0}: нет <list>", EQUIP));
        NpcEditor.El el = null;
        for (NpcEditor.El k : NpcEditor.tree(text, root, text.length()).kids) {
            if (!k.name.equals("equipment")) continue;
            Matcher a = Pattern.compile("\\sclassId\\s*=\\s*\"(\\d+)\"").matcher(text);
            a.region(k.start, k.openEnd);
            if (a.find() && Integer.parseInt(a.group(1)) == classId) el = k; // the last one wins, like on the server
        }
        String out;
        if (el != null) {
            int ls = text.lastIndexOf('\n', el.start - 1) + 1;
            int s = text.substring(ls, el.start).isBlank() ? ls : el.start;
            int nl = text.indexOf('\n', el.end);
            int e = nl < 0 ? text.length() : nl + 1;
            if (!text.substring(el.end, e).isBlank()) e = el.end;
            out = text.substring(0, s) + sb + text.substring(e);
        } else {
            int close = text.lastIndexOf("</list>");
            int at = text.lastIndexOf('\n', close - 1) + 1;
            if (!text.substring(at, close).isBlank()) at = close;
            out = text.substring(0, at) + "\t<!-- " + c.name.replace("--", "-") + " -->" + eol + sb + text.substring(at);
        }
        if (out.equals(text)) throw new ApiError(400, tr("Нет изменений"));
        ServerXml.validate(out, EQUIP);
        Map<String, Object> h = history.write(p, "server", "edit", tr("Стартовые вещи: {0}", c.name), f -> Files.writeString(f, out, StandardCharsets.UTF_8));
        return done(h, tr("Новые персонажи получат эти вещи после перезапуска гейм-сервера (или «Применить в игре» → Стартовые вещи)"));
    }

    // ------------------------------------------------------------- write: creation points

    /** body: { points: [{x, y, z}] } → the {@code <creationPoints>} block of the class template. */
    public synchronized Map<String, Object> savePoints(int classId, Map<String, Object> body) throws Exception {
        Loaded l = load();
        Cls c = l.classes().get(classId);
        Template t = l.templates().get(classId);
        if (c == null || t == null) throw new ApiError(404, tr("Нет шаблона класса {0}", classId));
        List<?> list = body.get("points") instanceof List<?> x ? x : List.of();
        if (list.isEmpty()) throw new ApiError(400, tr("Нужна хотя бы одна точка — иначе создание персонажа упадёт"));
        if (list.size() > 200) throw new ApiError(400, tr("Слишком много точек"));
        checkRev(t.file, body);
        Path p = data.resolve(t.file);
        String text = Files.readString(p, StandardCharsets.UTF_8);
        String eol = text.contains("\r\n") ? "\r\n" : "\n";
        Matcher m = Pattern.compile("([ \\t]*)<creationPoints>.*?</creationPoints>[ \\t]*", Pattern.DOTALL).matcher(text);
        if (!m.find()) throw new ApiError(409, tr("{0}: нет <creationPoints> — правьте файл вручную", t.file));
        if (m.find(m.end())) throw new ApiError(409, tr("{0}: несколько <creationPoints>", t.file));
        m.find(0);
        String ind = m.group(1);
        StringBuilder sb = new StringBuilder(ind).append("<creationPoints>").append(eol);
        for (Object o : list) {
            if (!(o instanceof Map<?, ?> pt)) throw new ApiError(400, tr("Точка: плохой элемент"));
            int x = intOf(pt.get("x"), "x"), y = intOf(pt.get("y"), "y"), z = intOf(pt.get("z"), "z");
            if (Math.abs(x) > 400_000 || Math.abs(y) > 400_000 || Math.abs(z) > 30_000) throw new ApiError(400, tr("Точка {0}, {1}, {2}: вне карты мира", x, y, z));
            sb.append(ind).append('\t').append("<node x=\"").append(x).append("\" y=\"").append(y).append("\" z=\"").append(z).append("\" />").append(eol);
        }
        sb.append(ind).append("</creationPoints>");
        String out = text.substring(0, m.start()) + sb + text.substring(m.end());
        if (out.equals(text)) throw new ApiError(400, tr("Нет изменений"));
        ServerXml.validate(out, t.file);
        Map<String, Object> h = history.write(p, "server", "edit", tr("Точки появления: {0}", c.name), f -> Files.writeString(f, out, StandardCharsets.UTF_8));
        return done(h, c.parent >= 0 ? tr("Это не начальный класс: его точки сервер при создании персонажа не использует")
                : tr("Новые персонажи появятся здесь после перезапуска гейм-сервера (или «Применить в игре» → Шаблоны классов)"));
    }

    /** Revision of a file for stale-edit protection: size + mtime. */
    private String rev(String file) throws Exception {
        Path p = data.resolve(file);
        return Files.isRegularFile(p) ? Files.size(p) + "_" + Files.getLastModifiedTime(p).toMillis() : "none";
    }

    private void checkRev(String file, Map<String, Object> body) throws Exception {
        Object r = body.get("rev");
        if (r == null) throw new ApiError(400, tr("Нет rev — обновите карточку"));
        if (!rev(file).equals(String.valueOf(r))) throw new ApiError(409, tr("{0} изменился после открытия карточки — обновите и повторите", file));
    }

    private static Map<String, Object> done(Map<String, Object> h, String next) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("history", h);
        r.put("next", List.of(next));
        return r;
    }

    private static int intOf(Object o, String what) {
        long v = longOf(o, what);
        if (v > Integer.MAX_VALUE || v < Integer.MIN_VALUE) throw new ApiError(400, tr("{0}: слишком большое", what));
        return (int) v;
    }

    private static long longOf(Object o, String what) {
        try {
            double d = Double.parseDouble(String.valueOf(o).trim());
            if (d != Math.floor(d)) throw new NumberFormatException();
            return (long) d;
        } catch (Exception e) {
            throw new ApiError(400, tr("{0}: ожидается целое число", what));
        }
    }
}

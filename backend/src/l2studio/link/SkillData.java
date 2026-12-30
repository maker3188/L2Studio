// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Read-only snapshot of server skills (L2J Mobius HF): stats/skills (custom/ overrides base, CustomSkillsLoad),
 * per-level tables (#name = one value per level), enchant routes (enchantGroupN -> EnchantSkillGroups.xml),
 * and who learns or uses a skill: class skill trees, pets (PetSkillData.xml).
 */
final class SkillData {

    static final class SrvSkill {
        int id, levels;
        String name, file, icon;
        boolean custom;
        String overrides;
        final TreeMap<Integer, Integer> routes = new TreeMap<>();               // route -> enchant group id
        final Map<String, String[]> tables = new HashMap<>();                    // "#castRange" -> values
        final List<String[]> props = new ArrayList<>();                          // tag, raw text (maybe #table)
        final Map<Integer, Map<String, String>> enchant = new TreeMap<>();       // route -> prop -> raw
        final List<String> effects = new ArrayList<>();
        final Map<Integer, List<String>> enchantEffects = new TreeMap<>();
        final List<String> extra = new ArrayList<>();                            // cond, ... (not shown in detail)

        /** Number of enchant levels on a route (0 = no such route). */
        int routeSize(Map<Integer, Integer> groupSizes, int route) {
            Integer g = routes.get(route);
            return g == null ? 0 : groupSizes.getOrDefault(g, 0);
        }
    }

    /** Who learns or uses a skill. kind: tree, pet. */
    record Use(String kind, int skillId, int level, String owner, String detail, String file, int linkId) {
    }

    final Map<Integer, SrvSkill> skills = new HashMap<>();
    final Map<Integer, List<String>> duplicates = new HashMap<>();
    final Map<Integer, Integer> groupSizes = new HashMap<>();
    final Map<Integer, String> classNames = new HashMap<>();
    final List<Use> uses = new ArrayList<>();
    final List<String> errors = new ArrayList<>();
    String stamp;

    static final List<String> DIRS = List.of("stats/skills", "stats/players/skillTrees");
    static final List<String> FILES = List.of("EnchantSkillGroups.xml", "PetSkillData.xml", "stats/players/classList.xml");

    static String stampOf(Path data) throws IOException {
        long n = 0, latest = 0, total = 0;
        List<Path> all = new ArrayList<>();
        for (String sub : DIRS) all.addAll(xmls(data.resolve(sub)));
        for (String f : FILES) if (Files.isRegularFile(data.resolve(f))) all.add(data.resolve(f));
        for (Path p : all) {
            n++;
            latest = Math.max(latest, Files.getLastModifiedTime(p).toMillis());
            total += Files.size(p);
        }
        return n + "_" + latest + "_" + total;
    }

    private static List<Path> xmls(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(x -> x.toString().endsWith(".xml")).sorted(Comparator.comparing(Path::toString)).toList();
        }
    }

    static SkillData load(Path data) throws Exception {
        SkillData sd = new SkillData();
        sd.stamp = stampOf(data);
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setNamespaceAware(false);
        f.setIgnoringComments(true);
        DocumentBuilder b = f.newDocumentBuilder();

        Path dir = data.resolve("stats").resolve("skills");
        List<Path> base = new ArrayList<>(), custom = new ArrayList<>();
        for (Path p : xmls(dir)) (dir.relativize(p).toString().toLowerCase(Locale.ROOT).startsWith("custom") ? custom : base).add(p);
        for (Path p : base) sd.loadSkills(b, data, p, false);
        for (Path p : custom) sd.loadSkills(b, data, p, true);

        Document g = sd.parse(b, data, data.resolve("EnchantSkillGroups.xml"));
        if (g != null) {
            for (Element grp : NpcData.children(g.getDocumentElement())) {
                if (!grp.getTagName().equals("group")) continue;
                int n = 0;
                for (Element e : NpcData.children(grp)) if (e.getTagName().equals("enchant")) n++;
                sd.groupSizes.put(NpcData.intAttr(grp, "id"), n);
            }
        }
        Document cl = sd.parse(b, data, data.resolve("stats").resolve("players").resolve("classList.xml"));
        if (cl != null)
            for (Element c : NpcData.children(cl.getDocumentElement()))
                if (c.getTagName().equals("class")) sd.classNames.put(NpcData.intAttr(c, "classId"), c.getAttribute("name"));

        for (Path p : xmls(data.resolve("stats").resolve("players").resolve("skillTrees"))) sd.loadTree(b, data, p);
        Document pets = sd.parse(b, data, data.resolve("PetSkillData.xml"));
        if (pets != null) {
            for (Element e : NpcData.children(pets.getDocumentElement())) {
                if (!e.getTagName().equals("skill")) continue;
                int npc = NpcData.intAttr(e, "npcId");
                sd.uses.add(new Use("pet", NpcData.intAttr(e, "skillId"), NpcData.intAttr(e, "skillLevel"), tr("питомец {0}", npc),
                        "", "PetSkillData.xml", npc));
            }
        }
        return sd;
    }

    private Document parse(DocumentBuilder b, Path data, Path p) {
        if (!Files.isRegularFile(p)) return null;
        try {
            return b.parse(p.toFile());
        } catch (Exception e) {
            errors.add(data.relativize(p) + ": " + e.getMessage());
            return null;
        }
    }

    private static String rel(Path data, Path p) {
        return data.relativize(p).toString().replace('\\', '/');
    }

    private void loadSkills(DocumentBuilder b, Path data, Path p, boolean isCustom) {
        Document d = parse(b, data, p);
        if (d == null) return;
        String rel = rel(data, p);
        for (Element e : NpcData.children(d.getDocumentElement())) {
            if (!e.getTagName().equals("skill")) continue;
            int id = NpcData.intAttr(e, "id");
            if (id == Integer.MIN_VALUE) continue;
            SrvSkill s = new SrvSkill();
            s.id = id;
            s.levels = Math.max(1, NpcData.intAttr(e, e.hasAttribute("toLevel") ? "toLevel" : "levels")); // renamed in 12.2026
            s.name = e.getAttribute("name");
            s.file = rel;
            s.custom = isCustom;
            for (int r = 1; r <= 8; r++) {
                int g = NpcData.intAttr(e, "enchantGroup" + r);
                if (g != Integer.MIN_VALUE) s.routes.put(r, g);
            }
            for (Element c : NpcData.children(e)) {
                String t = c.getTagName();
                if (t.equals("table")) {
                    String v = c.getTextContent().trim();
                    s.tables.put(c.getAttribute("name"), v.isEmpty() ? new String[0] : v.split("\\s+"));
                } else if (t.equals("icon")) {
                    s.icon = c.getTextContent().trim();
                } else if (t.equals("effects")) {
                    effects(s, c);
                } else if (t.matches("enchant\\d+effects")) {
                    s.enchantEffects.put(Integer.parseInt(t.replaceAll("\\D", "")), effectNames(c));
                } else if (t.matches("enchant\\d+")) {
                    s.enchant.computeIfAbsent(Integer.parseInt(t.substring(7)), k -> new LinkedHashMap<>()).put(c.getAttribute("name"), c.getTextContent().trim());
                } else if (isValues(c)) {
                    levelValues(s, c, t, true);
                } else if (NpcData.children(c).isEmpty() && !c.hasAttributes()) {
                    s.props.add(new String[]{t, c.getTextContent().trim()});
                } else {
                    s.extra.add(t);
                }
            }
            SrvSkill prev = skills.get(id);
            if (prev != null) {
                if (isCustom && !prev.custom) s.overrides = prev.file;
                else duplicates.computeIfAbsent(id, k -> new ArrayList<>()).add(prev.file);
            }
            skills.put(id, s);
        }
    }

    // ---- files since 12.2026: <power><value level="1">10</value>…</power>, enchant routes as fromSubLevel="101" toSubLevel="130"

    private static boolean isValues(Element c) {
        List<Element> k = NpcData.children(c);
        return !k.isEmpty() && k.stream().allMatch(v -> v.getTagName().equals("value") && NpcData.children(v).isEmpty());
    }

    /** Level values become the table "#key", values of an enchant route the table "#key@route": the rest of the studio reads both formats the same way. */
    private static void levelValues(SrvSkill s, Element c, String key, boolean prop) {
        String[] lv = new String[s.levels];
        boolean any = false;
        for (Element v : NpcData.children(c)) {
            String text = v.getTextContent().trim();
            int sub = NpcData.intAttr(v, "fromSubLevel"), subTo = NpcData.intAttr(v, "toSubLevel");
            if (sub == Integer.MIN_VALUE) sub = subTo = NpcData.intAttr(v, "subLevel");
            if (sub > 100) {
                int route = sub / 100;
                String name = "#" + key + "@" + route;
                String[] t = s.tables.getOrDefault(name, new String[0]);
                int from = sub % 100, to = Math.max(from, subTo - route * 100);
                if (from < 1 || to > 99) continue;
                if (t.length < to) t = java.util.Arrays.copyOf(t, to);
                for (int i = from; i <= to; i++) t[i - 1] = text;
                s.tables.put(name, t);
                if (prop) s.enchant.computeIfAbsent(route, k -> new LinkedHashMap<>()).put(key, name);
                continue;
            }
            int from = NpcData.intAttr(v, "level"), to = from;
            if (from == Integer.MIN_VALUE) {
                from = NpcData.intAttr(v, "fromLevel");
                to = NpcData.intAttr(v, "toLevel");
                if (from == Integer.MIN_VALUE) {
                    from = 1;
                    to = s.levels;
                }
            }
            for (int i = Math.max(1, from); i <= Math.min(s.levels, to); i++) lv[i - 1] = text;
            any = true;
        }
        if (!any) return;
        s.tables.put("#" + key, lv);
        if (prop && s.props.stream().noneMatch(p -> p[0].equals(key))) s.props.add(new String[]{key, "#" + key});
    }

    private static void effects(SrvSkill s, Element effects) {
        Map<String, Integer> seen = new HashMap<>();
        for (Element ef : NpcData.children(effects)) {
            if (!ef.getTagName().equals("effect")) continue;
            String name = ef.getAttribute("name");
            int sub = NpcData.intAttr(ef, "fromSubLevel");
            if (sub > 100) {
                s.enchantEffects.computeIfAbsent(sub / 100, k -> new ArrayList<>()).add(name);
                continue;
            }
            s.effects.add(name);
            int n = seen.merge(name, 1, Integer::sum);
            for (Element p : NpcData.children(ef)) if (isValues(p)) levelValues(s, p, name + (n > 1 ? n : "") + "." + p.getTagName(), false);
        }
    }

    private static List<String> effectNames(Element effects) {
        List<String> out = new ArrayList<>();
        for (Element ef : NpcData.children(effects)) if (ef.getTagName().equals("effect")) out.add(ef.getAttribute("name"));
        return out;
    }

    private void loadTree(DocumentBuilder b, Path data, Path p) {
        Document d = parse(b, data, p);
        if (d == null) return;
        String rel = rel(data, p);
        for (Element tree : NpcData.children(d.getDocumentElement())) {
            if (!tree.getTagName().equals("skillTree")) continue;
            String type = tree.getAttribute("type");
            int cls = NpcData.intAttr(tree, "classId");
            String owner = cls != Integer.MIN_VALUE ? classNames.getOrDefault(cls, tr("класс {0}", cls)) : treeName(type);
            for (Element s : NpcData.children(tree)) {
                if (!s.getTagName().equals("skill")) continue;
                String lvl = s.getAttribute("getLevel");
                StringBuilder det = new StringBuilder();
                if (!lvl.isEmpty()) det.append(tr("с ур. ")).append(lvl);
                if ("true".equals(s.getAttribute("autoGet"))) det.append(det.isEmpty() ? "" : ", ").append(tr("сам"));
                else if ("true".equals(s.getAttribute("learnedByNpc"))) det.append(det.isEmpty() ? "" : ", ").append(tr("у учителя"));
                if (!NpcData.children(s).isEmpty()) {
                    for (Element it : NpcData.children(s))
                        if (it.getTagName().equals("item")) det.append(det.isEmpty() ? "" : ", ").append(tr("книга ")).append(it.getAttribute("id"));
                }
                uses.add(new Use("tree", NpcData.intAttr(s, "skillId"), NpcData.intAttr(s, "skillLevel"), owner, det.toString(), rel,
                        cls == Integer.MIN_VALUE ? -1 : cls));
            }
        }
    }

    static String treeName(String type) {
        return switch (type) {
            case "collectSkillTree" -> tr("собираемые скиллы");
            case "fishingSkillTree" -> tr("рыбалка");
            case "gameMasterAuraSkillTree", "gameMasterSkillTree" -> "GM";
            case "heroSkillTree" -> tr("герой");
            case "nobleSkillTree" -> tr("дворянин");
            case "pledgeSkillTree" -> tr("клан");
            case "subPledgeSkillTree" -> tr("отряд клана");
            case "subClassSkillTree" -> tr("сабкласс");
            case "transferSkillTree" -> tr("перенос скиллов");
            case "transformSkillTree" -> tr("трансформация");
            default -> type;
        };
    }

    // ---------------------------------------------------------------- level values

    /** Raw value of a prop at a level: "#table" picks the level's entry. Enchant levels (route*100+n) use enchantN overrides. */
    static String valueAt(SrvSkill s, String raw, int level) {
        if (raw == null || !raw.startsWith("#")) return raw;
        String[] t = s.tables.get(raw);
        if (t == null || t.length == 0) return tr("{0} (нет таблицы)", raw);
        int i = level >= 100 ? level % 100 : level;
        String v = t[Math.max(0, Math.min(t.length, i) - 1)];
        return v == null ? "—" : v; // the file has no value for this level
    }

    /** Server properties at a level, in file order: tag, value, raw (when from a table), enchanted (from enchantN). */
    static List<String[]> propsAt(SrvSkill s, int level) {
        List<String[]> out = new ArrayList<>();
        int route = level >= 100 ? level / 100 : 0;
        Map<String, String> ench = route > 0 ? s.enchant.getOrDefault(route, Map.of()) : Map.of();
        int base = route > 0 ? s.levels : level;
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String[] p : s.props) {
            String raw = ench.get(p[0]);
            if (raw != null) {
                seen.add(p[0]);
                out.add(new String[]{p[0], valueAt(s, raw, level), raw.startsWith("#") ? raw : "", "1"});
            } else {
                out.add(new String[]{p[0], valueAt(s, p[1], base), p[1].startsWith("#") ? p[1] : "", ""});
            }
        }
        for (Map.Entry<String, String> e : ench.entrySet())
            if (!seen.contains(e.getKey())) out.add(new String[]{e.getKey(), valueAt(s, e.getValue(), level), e.getValue().startsWith("#") ? e.getValue() : "", "1"});
        return out;
    }
}

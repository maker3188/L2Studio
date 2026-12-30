// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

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
import java.util.stream.Stream;

/**
 * Read-only snapshot of server NPC data (L2J Mobius HF, game/data):
 * stats/npcs (custom/ overrides base when CustomNpcData = True), spawns/, and skill names + level counts from stats/skills.
 */
final class NpcData {

    record Drop(String kind, int itemId, String min, String max, double chance, String group) {
    }

    record Spawn(String file, String where, int count, String respawn) {
    }

    record SkillRef(int id, int level) {
    }

    static final class SrvNpc {
        int id;
        Integer displayId;
        String name, title, type, level;
        boolean ssName, ssTitle;
        boolean fakePlayer;     // shown with a player model, not npcgrp
        String file;
        boolean custom;
        String overrides;
        String race, sex, exp, sp;
        final List<String[]> stats = new ArrayList<>();   // label, value
        final List<String[]> ai = new ArrayList<>();
        final List<SkillRef> skills = new ArrayList<>();
        final List<SkillRef> aiSkills = new ArrayList<>(); // <parameters><skill>: skills the AI script casts
        final List<Drop> drops = new ArrayList<>();
        final List<int[]> minions = new ArrayList<>();      // id, count

        int clientId() {
            return displayId != null ? displayId : id;
        }
    }

    static final class SrvSkill {
        int id, levels;
        String name, file;
    }

    final Map<Integer, SrvNpc> npcs = new HashMap<>();
    final Map<Integer, List<String>> duplicates = new HashMap<>();
    final Map<Integer, List<Spawn>> spawns = new HashMap<>();
    final Map<Integer, SrvSkill> skills = new HashMap<>();
    final List<String> errors = new ArrayList<>();
    String stamp;

    static final List<String> DIRS = List.of("stats/npcs", "spawns", "stats/skills");

    static String stampOf(Path data) throws IOException {
        long n = 0, latest = 0, total = 0;
        for (String sub : DIRS) {
            Path d = data.resolve(sub);
            if (!Files.isDirectory(d)) continue;
            try (Stream<Path> s = Files.walk(d)) {
                for (Path p : s.filter(f -> f.toString().endsWith(".xml")).toList()) {
                    n++;
                    latest = Math.max(latest, Files.getLastModifiedTime(p).toMillis());
                    total += Files.size(p);
                }
            }
        }
        return n + "_" + latest + "_" + total;
    }

    static NpcData load(Path data) throws Exception {
        NpcData nd = new NpcData();
        nd.stamp = stampOf(data);
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setNamespaceAware(false);
        f.setIgnoringComments(true);
        DocumentBuilder b = f.newDocumentBuilder();
        for (Path p : baseThenCustom(data.resolve("stats").resolve("npcs"))) nd.loadNpcs(b, data, p);
        for (Path p : baseThenCustom(data.resolve("stats").resolve("skills"))) nd.loadSkills(b, data, p);
        for (Path p : sorted(data.resolve("spawns"))) nd.loadSpawns(b, data, p);
        return nd;
    }

    private static List<Path> sorted(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(x -> x.toString().endsWith(".xml")).sorted(Comparator.comparing(Path::toString)).toList();
        }
    }

    /** Base files first, then custom/ (which replaces base definitions by id). */
    private static List<Path> baseThenCustom(Path dir) throws IOException {
        List<Path> base = new ArrayList<>(), custom = new ArrayList<>();
        for (Path p : sorted(dir)) (isCustom(dir, p) ? custom : base).add(p);
        base.addAll(custom);
        return base;
    }

    private static boolean isCustom(Path dir, Path p) {
        return dir.relativize(p).toString().toLowerCase(Locale.ROOT).startsWith("custom");
    }

    private Document parse(DocumentBuilder b, Path data, Path p) {
        try {
            return b.parse(p.toFile());
        } catch (Exception e) {
            errors.add(data.relativize(p) + ": " + e.getMessage());
            return null;
        }
    }

    static List<Element> children(Element e) {
        List<Element> out = new ArrayList<>();
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) if (n instanceof Element c) out.add(c);
        return out;
    }

    static Element child(Element e, String tag) {
        for (Element c : children(e)) if (c.getTagName().equals(tag)) return c;
        return null;
    }

    static int intAttr(Element e, String a) {
        try {
            return Integer.parseInt(e.getAttribute(a).trim());
        } catch (NumberFormatException ex) {
            return Integer.MIN_VALUE;
        }
    }

    private void loadNpcs(DocumentBuilder b, Path data, Path p) {
        Document d = parse(b, data, p);
        if (d == null) return;
        String rel = rel(data, p);
        boolean custom = rel.toLowerCase(Locale.ROOT).startsWith("stats/npcs/custom");
        for (Element e : children(d.getDocumentElement())) {
            if (!e.getTagName().equals("npc")) continue; // only top-level: <minions><npc> are references
            int id = intAttr(e, "id");
            if (id == Integer.MIN_VALUE) continue;
            SrvNpc n = new SrvNpc();
            n.id = id;
            int disp = intAttr(e, "displayId");
            if (disp != Integer.MIN_VALUE && disp != id) n.displayId = disp;
            n.name = e.getAttribute("name");
            n.title = e.getAttribute("title");
            n.type = e.getAttribute("type");
            n.level = e.getAttribute("level");
            n.ssName = "true".equalsIgnoreCase(e.getAttribute("usingServerSideName"));
            n.ssTitle = "true".equalsIgnoreCase(e.getAttribute("usingServerSideTitle"));
            n.file = rel;
            n.custom = custom;
            for (Element c : children(e)) {
                switch (c.getTagName()) {
                    case "race" -> n.race = c.getTextContent().trim();
                    case "sex" -> n.sex = c.getTextContent().trim();
                    case "acquire" -> {
                        n.exp = c.getAttribute("exp");
                        n.sp = c.getAttribute("sp");
                    }
                    case "stats" -> readStats(c, n);
                    case "skillList" -> {
                        for (Element s : children(c)) if (s.getTagName().equals("skill")) n.skills.add(new SkillRef(intAttr(s, "id"), intAttr(s, "level")));
                    }
                    case "parameters" -> {
                        for (Element s : children(c)) {
                            if (s.getTagName().equals("skill")) n.aiSkills.add(new SkillRef(intAttr(s, "id"), intAttr(s, "level")));
                            if (s.getTagName().equals("minions"))
                                for (Element m : children(s)) if (m.getTagName().equals("npc")) n.minions.add(new int[]{intAttr(m, "id"), Math.max(1, intAttr(m, "count"))});
                        }
                    }
                    case "ai" -> {
                        for (String a : List.of("type", "aggroRange", "clanHelpRange", "isAggressive", "isChaos"))
                            if (c.hasAttribute(a)) n.ai.add(new String[]{a, c.getAttribute(a)});
                    }
                    case "dropLists" -> readDrops(c, n);
                    case "fakePlayer" -> n.fakePlayer = true;
                    default -> {
                    }
                }
            }
            SrvNpc prev = npcs.get(id);
            if (prev != null) {
                if (custom && !prev.custom) n.overrides = prev.file;
                else duplicates.computeIfAbsent(id, k -> new ArrayList<>()).add(prev.file);
            }
            npcs.put(id, n);
        }
    }

    private static void readStats(Element st, SrvNpc n) {
        Element v = child(st, "vitals"), at = child(st, "attack"), df = child(st, "defence"), sp = child(st, "speed");
        if (v != null) {
            add(n, "HP", v.getAttribute("hp"));
            add(n, "MP", v.getAttribute("mp"));
        }
        if (at != null) {
            add(n, "P. Atk.", at.getAttribute("physical"));
            add(n, "M. Atk.", at.getAttribute("magical"));
            add(n, tr("Скор. атаки"), at.getAttribute("attackSpeed"));
            add(n, tr("Дальность"), at.getAttribute("range"));
            add(n, tr("Оружие"), at.getAttribute("type"));
        }
        if (df != null) {
            add(n, "P. Def.", df.getAttribute("physical"));
            add(n, "M. Def.", df.getAttribute("magical"));
        }
        if (sp != null) {
            Element w = child(sp, "walk"), r = child(sp, "run");
            if (w != null) add(n, tr("Шаг"), w.getAttribute("ground"));
            if (r != null) add(n, tr("Бег"), r.getAttribute("ground"));
        }
        for (String a : List.of("str", "dex", "con", "int", "wit", "men")) add(n, a.toUpperCase(Locale.ROOT), st.getAttribute(a));
    }

    private static void add(SrvNpc n, String k, String v) {
        if (v == null || v.isEmpty()) return;
        n.stats.add(new String[]{k, round(v)});
    }

    /** "1673.05473" -> "1673.05"; integers unchanged. */
    static String round(String v) {
        int dot = v.indexOf('.');
        if (dot < 0 || v.length() - dot <= 3) return v;
        try {
            java.math.BigDecimal b = new java.math.BigDecimal(v).setScale(2, java.math.RoundingMode.HALF_UP).stripTrailingZeros();
            return b.toPlainString();
        } catch (NumberFormatException e) {
            return v;
        }
    }

    private static void readDrops(Element lists, SrvNpc n) {
        for (Element kind : children(lists)) {
            String kd = kind.getTagName().equals("spoil") ? "spoil" : "drop";
            for (Element c : children(kind)) {
                if (c.getTagName().equals("group")) {
                    String g = c.getAttribute("chance");
                    for (Element it : children(c)) if (it.getTagName().equals("item")) n.drops.add(drop(kd, it, g));
                } else if (c.getTagName().equals("item")) n.drops.add(drop(kd, c, ""));
            }
        }
    }

    private static Drop drop(String kind, Element it, String group) {
        double chance = ServerData.dbl(it.getAttribute("chance"));
        if (!group.isEmpty()) chance = ServerData.dbl(group) * chance / 100.0;
        return new Drop(kind, intAttr(it, "id"), it.getAttribute("min"), it.getAttribute("max"), chance, group.isEmpty() ? "" : ServerData.pct(ServerData.dbl(group)));
    }

    private void loadSkills(DocumentBuilder b, Path data, Path p) {
        Document d = parse(b, data, p);
        if (d == null) return;
        String rel = rel(data, p);
        for (Element e : children(d.getDocumentElement())) {
            if (!e.getTagName().equals("skill")) continue;
            int id = intAttr(e, "id");
            if (id == Integer.MIN_VALUE) continue;
            SrvSkill s = new SrvSkill();
            s.id = id;
            s.levels = Math.max(1, intAttr(e, e.hasAttribute("toLevel") ? "toLevel" : "levels")); // renamed in 12.2026
            s.name = e.getAttribute("name");
            s.file = rel;
            skills.put(id, s);
        }
    }

    private void loadSpawns(DocumentBuilder b, Path data, Path p) {
        Document d = parse(b, data, p);
        if (d == null) return;
        String rel = rel(data, p);
        for (Element sp : children(d.getDocumentElement())) {
            if (!sp.getTagName().equals("spawn")) continue;
            String where = !sp.getAttribute("name").isEmpty() ? sp.getAttribute("name") : sp.getAttribute("zone");
            for (Element c : children(sp)) collectSpawn(c, rel, where);
        }
    }

    private void collectSpawn(Element c, String rel, String where) {
        if (c.getTagName().equals("npc")) {
            int id = intAttr(c, "id");
            if (id == Integer.MIN_VALUE) return;
            String w = where;
            if (c.hasAttribute("x")) w = (w.isEmpty() ? "" : w + " · ") + c.getAttribute("x") + ", " + c.getAttribute("y") + ", " + c.getAttribute("z");
            int count = intAttr(c, "count");
            spawns.computeIfAbsent(id, k -> new ArrayList<>()).add(new Spawn(rel, w, count == Integer.MIN_VALUE ? 1 : count, respawn(c)));
        } else if (c.getTagName().equals("group")) {
            for (Element g : children(c)) collectSpawn(g, rel, where);
        }
    }

    /** Respawn in seconds: respawnDelay="45" or, since 12.2026, respawnTime="45sec". */
    private static String respawn(Element c) {
        String t = c.getAttribute("respawnTime");
        if (t.isEmpty()) return c.getAttribute("respawnDelay");
        long s = SpawnFormat.seconds(t);
        return s < 0 ? t : String.valueOf(s);
    }

    private static String rel(Path data, Path p) {
        return data.relativize(p).toString().replace('\\', '/');
    }

    /** For the card: "Мирный житель" etc. Unknown types are shown as is. */
    static final Map<String, String> TYPE_RU = new LinkedHashMap<>();

    static {
        TYPE_RU.put("Monster", tr("Монстр"));
        TYPE_RU.put("RaidBoss", tr("Рейд-босс"));
        TYPE_RU.put("GrandBoss", tr("Эпик-босс"));
        TYPE_RU.put("Folk", "NPC");
        TYPE_RU.put("Merchant", tr("Торговец"));
        TYPE_RU.put("Teleporter", tr("Телепортер"));
        TYPE_RU.put("Warehouse", tr("Склад"));
        TYPE_RU.put("Guard", tr("Стража"));
        TYPE_RU.put("Pet", tr("Питомец"));
    }
}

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
 * Read-only snapshot of the server's data (L2J Mobius HF layout under game/data):
 * items (stats/items, custom/ overrides base), multisells, buylists, NPC drop/spoil lists.
 */
final class ServerData {

    record Stat(String type, String value) {
    }

    static final class SrvItem {
        int id;
        String type;
        String name;
        String file;            // relative to game/data
        boolean custom;
        String overrides;       // base file this custom item replaces
        final Map<String, String> sets = new LinkedHashMap<>();
        final List<Stat> stats = new ArrayList<>();
        final List<String> extra = new ArrayList<>(); // other child elements: skills, conditions, ...
        final List<int[]> skills = new ArrayList<>();  // <skills><skill id level>: id, level
    }

    /** Where an item id is used. kind: multisell-in, multisell-out, buylist, drop, spoil. */
    record Ref(String kind, String file, String owner, String detail) {
    }

    final Map<Integer, SrvItem> items = new HashMap<>();
    final Map<Integer, List<String>> duplicates = new HashMap<>(); // id -> other base files defining it
    final Map<Integer, List<Ref>> refs = new HashMap<>();
    final Map<Integer, String> npcNames = new HashMap<>();
    final List<String> errors = new ArrayList<>();
    String stamp;

    static String stampOf(Path data) throws IOException {
        long n = 0, latest = 0, total = 0;
        for (String sub : List.of("stats/items", "multisell", "buylists", "stats/npcs")) {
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

    static ServerData load(Path data) throws Exception {
        ServerData sd = new ServerData();
        sd.stamp = stampOf(data);
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setNamespaceAware(false);
        DocumentBuilder b = f.newDocumentBuilder();

        Path items = data.resolve("stats").resolve("items");
        List<Path> base = new ArrayList<>(), custom = new ArrayList<>();
        try (Stream<Path> s = Files.walk(items)) {
            for (Path p : s.filter(x -> x.toString().endsWith(".xml")).sorted(Comparator.comparing(Path::toString)).toList()) {
                if (items.relativize(p).toString().toLowerCase(Locale.ROOT).startsWith("custom")) custom.add(p);
                else base.add(p);
            }
        }
        for (Path p : base) sd.loadItems(b, data, p, false);
        for (Path p : custom) sd.loadItems(b, data, p, true);

        sd.loadNpcs(b, data);
        sd.loadMultisells(b, data);
        sd.loadBuylists(b, data);
        return sd;
    }

    private Document parse(DocumentBuilder b, Path data, Path p) {
        try {
            return b.parse(p.toFile());
        } catch (Exception e) {
            errors.add(data.relativize(p) + ": " + e.getMessage());
            return null;
        }
    }

    private static List<Element> children(Element e) {
        List<Element> out = new ArrayList<>();
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) if (n instanceof Element c) out.add(c);
        return out;
    }

    private static int intAttr(Element e, String a) {
        try {
            return Integer.parseInt(e.getAttribute(a).trim());
        } catch (NumberFormatException ex) {
            return Integer.MIN_VALUE;
        }
    }

    private void loadItems(DocumentBuilder b, Path data, Path p, boolean isCustom) {
        Document d = parse(b, data, p);
        if (d == null) return;
        String rel = data.relativize(p).toString().replace('\\', '/');
        NodeList list = d.getDocumentElement().getElementsByTagName("item");
        for (int i = 0; i < list.getLength(); i++) {
            Element e = (Element) list.item(i);
            if (!(e.getParentNode() instanceof Element parent) || !parent.getTagName().equals("list")) continue;
            int id = intAttr(e, "id");
            if (id == Integer.MIN_VALUE) continue;
            SrvItem it = new SrvItem();
            it.id = id;
            it.type = e.getAttribute("type");
            it.name = e.getAttribute("name");
            it.file = rel;
            it.custom = isCustom;
            for (Element c : children(e)) {
                switch (c.getTagName()) {
                    case "set" -> it.sets.put(c.getAttribute("name"), c.getAttribute("val"));
                    case "stats" -> {
                        for (Element s : children(c)) if (s.getTagName().equals("stat")) it.stats.add(new Stat(s.getAttribute("type"), s.getTextContent().trim()));
                    }
                    case "skills" -> {
                        it.extra.add("skills");
                        for (Element s : children(c)) if (s.getTagName().equals("skill")) it.skills.add(new int[]{intAttr(s, "id"), intAttr(s, "level")});
                    }
                    default -> it.extra.add(c.getTagName());
                }
            }
            SrvItem prev = items.get(id);
            if (prev != null) {
                if (isCustom && !prev.custom) it.overrides = prev.file;
                else duplicates.computeIfAbsent(id, k -> new ArrayList<>()).add(prev.file);
            }
            items.put(id, it);
        }
    }

    private void ref(int id, Ref r) {
        if (id <= 0) return; // negative ids are points (PC bang, clan reputation, fame), not items
        refs.computeIfAbsent(id, k -> new ArrayList<>()).add(r);
    }

    private void loadNpcs(DocumentBuilder b, Path data) throws IOException {
        Path dir = data.resolve("stats").resolve("npcs");
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : s.filter(x -> x.toString().endsWith(".xml")).sorted().toList()) {
                Document d = parse(b, data, p);
                if (d == null) continue;
                String rel = data.relativize(p).toString().replace('\\', '/');
                // only top-level <npc>: those inside <parameters><minions> are references without names
                for (Element npc : children(d.getDocumentElement())) {
                    if (!npc.getTagName().equals("npc")) continue;
                    int npcId = intAttr(npc, "id");
                    String owner = npcId + " " + npc.getAttribute("name") + (npc.getAttribute("level").isEmpty() ? "" : tr(" (ур. {0})", npc.getAttribute("level")));
                    npcNames.put(npcId, npc.getAttribute("name"));
                    NodeList drops = npc.getElementsByTagName("dropLists");
                    for (int k = 0; k < drops.getLength(); k++) {
                        for (Element kind : children((Element) drops.item(k))) {
                            String kd = kind.getTagName().equals("spoil") ? "spoil" : "drop";
                            NodeList its = kind.getElementsByTagName("item");
                            for (int j = 0; j < its.getLength(); j++) {
                                Element it = (Element) its.item(j);
                                String group = it.getParentNode() instanceof Element g && g.getTagName().equals("group") ? g.getAttribute("chance") : "";
                                // Mobius: a group rolls first, then the item inside it -> overall = group% * item% / 100
                                double chance = dbl(it.getAttribute("chance"));
                                if (!group.isEmpty()) chance = dbl(group) * chance / 100.0;
                                String count = it.getAttribute("min").equals(it.getAttribute("max")) ? it.getAttribute("min") : it.getAttribute("min") + "–" + it.getAttribute("max");
                                String detail = tr("{0} шт, шанс {1}", count, pct(chance));
                                ref(intAttr(it, "id"), new Ref(kd, rel, owner, detail));
                            }
                        }
                    }
                }
            }
        }
    }

    static double dbl(String s) {
        try {
            return Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** 3 significant digits: 100%, 12.5%, 0.0675%, 0.000213%. */
    static String pct(double p) {
        if (p <= 0) return "0%";
        if (p >= 100) return "100%";
        java.math.BigDecimal b = new java.math.BigDecimal(p).round(new java.math.MathContext(3));
        return b.stripTrailingZeros().toPlainString() + "%";
    }

    private void loadMultisells(DocumentBuilder b, Path data) throws IOException {
        Path dir = data.resolve("multisell");
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : s.filter(x -> x.toString().endsWith(".xml")).sorted().toList()) {
                Document d = parse(b, data, p);
                if (d == null) continue;
                String rel = data.relativize(p).toString().replace('\\', '/');
                String owner = p.getFileName().toString().replace(".xml", "");
                for (String tag : List.of("ingredient", "production")) {
                    NodeList l = d.getDocumentElement().getElementsByTagName(tag);
                    for (int i = 0; i < l.getLength(); i++) {
                        Element e = (Element) l.item(i);
                        ref(intAttr(e, "id"), new Ref(tag.equals("ingredient") ? "multisell-in" : "multisell-out", rel, owner, "× " + e.getAttribute("count")));
                    }
                }
            }
        }
    }

    private void loadBuylists(DocumentBuilder b, Path data) throws IOException {
        Path dir = data.resolve("buylists");
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : s.filter(x -> x.toString().endsWith(".xml")).sorted().toList()) {
                Document d = parse(b, data, p);
                if (d == null) continue;
                String rel = data.relativize(p).toString().replace('\\', '/');
                String owner = p.getFileName().toString().replace(".xml", "");
                NodeList l = d.getDocumentElement().getElementsByTagName("item");
                for (int i = 0; i < l.getLength(); i++) {
                    Element e = (Element) l.item(i);
                    String price = e.getAttribute("price");
                    ref(intAttr(e, "id"), new Ref("buylist", rel, owner, price.isEmpty() ? "" : tr("цена {0}", price)));
                }
            }
        }
    }
}

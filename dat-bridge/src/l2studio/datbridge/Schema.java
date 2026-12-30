/*
 * L2 Studio — DAT bridge.
 * Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * A .dat structure as a tree that can be copied and changed. It is read from the same XML files the L2ClientDat
 * engine uses and is written back in the same format, so whatever the learner finds is usable by the engine as is.
 */
package l2studio.datbridge;

import org.w3c.dom.Element;
import org.w3c.dom.Node;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class Schema {

    enum Kind { VAR, FOR, WRAP, WRITE, IF, ELSE, MASK, MACRO }

    static final class N {
        Kind kind;
        String name = "";
        String type = "";                 // VAR: reader; MACRO: definition name
        int size = -1;                    // FOR: fixed count
        String ref;                       // FOR: counter name; IF/ELSE/MASK: tested name
        String val;                       // IF/ELSE/MASK
        Map<String, String> attrs = new LinkedHashMap<>(); // everything else, kept for writing
        List<N> kids = new ArrayList<>();
        String origin;                    // null = as in the base; "new" / "type" = changed by the learner
        String was;                       // previous type of a retyped field
        int slot = -1, refSlot = -1;      // filled by link()

        N copy() {
            N n = new N();
            n.kind = kind;
            n.name = name;
            n.type = type;
            n.size = size;
            n.ref = ref;
            n.val = val;
            n.attrs = attrs;
            n.origin = origin;
            n.was = was;
            // a macro is never changed inside, its children can be shared
            if (kind == Kind.MACRO) n.kids = new ArrayList<>(kids.stream().map(N::copy).toList());
            else for (N k : kids) n.kids.add(k.copy());
            return n;
        }

        static N var(String name, String type) {
            N n = new N();
            n.kind = Kind.VAR;
            n.name = name;
            n.type = type;
            n.origin = "new";
            return n;
        }

        static N loop(String name, String counter, N... kids) {
            N n = new N();
            n.kind = Kind.FOR;
            n.name = name;
            n.ref = counter;
            n.origin = "new";
            n.attrs = Map.of("hidden", "true");
            n.kids.addAll(List.of(kids));
            return n;
        }
    }

    String file = "";     // structure file without .xml
    String version = "";  // <file pattern="...">
    boolean raw, safe;
    String format;
    N root = new N();
    int slots;
    List<String> edits = new ArrayList<>();

    Schema copy() {
        Schema s = new Schema();
        s.file = file;
        s.version = version;
        s.raw = raw;
        s.safe = safe;
        s.format = format;
        s.root = root.copy();
        s.edits = new ArrayList<>(edits);
        return s;
    }

    /** Gives every name a number: values of counters are then kept in a plain array while reading. */
    Schema link() {
        Map<String, Integer> m = new HashMap<>();
        link(root, m);
        slots = m.size();
        return this;
    }

    private static void link(N n, Map<String, Integer> m) {
        if (n.kind == Kind.VAR) n.slot = m.computeIfAbsent(n.name, k -> m.size());
        if (n.ref != null) n.refSlot = m.computeIfAbsent(n.ref, k -> m.size());
        for (N k : n.kids) link(k, m);
    }

    /** Two structures with the same signature read a file in the same way. */
    String signature() {
        StringBuilder sb = new StringBuilder();
        for (N k : root.kids) sign(k, sb, false);
        return sb.toString();
    }

    /** The same, but also telling apart which of two neighbours of one type is the new one. */
    String fullSignature() {
        StringBuilder sb = new StringBuilder();
        for (N k : root.kids) sign(k, sb, true);
        return sb.toString();
    }

    private static void sign(N n, StringBuilder sb, boolean full) {
        switch (n.kind) {
            case VAR, MACRO -> sb.append(full ? "new".equals(n.origin) ? "+" : n.name + ':' : "").append(n.type).append(',');
            case WRITE -> { }
            default -> {
                sb.append(n.kind.name()).append(n.size).append(n.kind == Kind.IF || n.kind == Kind.ELSE || n.kind == Kind.MASK ? n.ref + n.val : n.kind == Kind.FOR && n.ref != null ? n.ref : "").append('(');
                for (N k : n.kids) sign(k, sb, full);
                sb.append(')');
            }
        }
    }

    // ---- reading the engine's XML ----

    record Link(String pattern, String file, String version) {
    }

    static final class Library {
        final Map<String, List<N>> definitions = new HashMap<>();
        final Map<String, Map<String, Schema>> files = new HashMap<>();
        final Map<String, List<Link>> chronicles = new LinkedHashMap<>();

        Schema find(Link l) {
            Map<String, Schema> v = files.get(l.file);
            return v == null ? null : v.get(l.version);
        }

        /** The structures the engine's authors describe for this file name, by chronicle. */
        Map<String, Schema> forFile(String name) {
            Map<String, Schema> out = byName(name.toLowerCase());
            // copies and variants made by hand: Armorgrp(BACKUP).dat, itemname-e_old.dat, OneDayReward_Classic-e.dat
            for (String cut : CUTS) {
                if (!out.isEmpty()) break;
                String other = name.toLowerCase().replaceFirst(cut, "$1");
                if (!other.equals(name.toLowerCase())) out = byName(other);
            }
            return out;
        }

        private static final List<String> CUTS = List.of("[ _.-]*\\(.*?\\)(.*\\.dat)$", "[ _.-]*(?:backup|copy|old|orig|original|new|dec|enc|custom|mod|\\d+)(\\.dat)$",
                "_[a-z0-9]+((?:-[a-z]{1,3})?\\.dat)$", "^[a-z0-9]+_(.*\\.dat)$");

        private Map<String, Schema> byName(String low) {
            Map<String, Schema> out = new LinkedHashMap<>();
            for (Map.Entry<String, List<Link>> e : chronicles.entrySet()) {
                for (Link l : e.getValue()) {
                    Schema s = low.matches(l.pattern.toLowerCase()) ? find(l) : null;
                    if (s != null) {
                        out.put(e.getKey(), s);
                        break;
                    }
                }
            }
            return out;
        }
    }

    static Library library(Path data) throws Exception {
        Library lib = new Library();
        Element defs = xml(data.resolve("definitions.xml").toFile());
        for (Element d : elements(defs)) lib.definitions.put(d.getAttribute("name"), parse(d, lib));
        for (File f : list(data.resolve("structure").resolve("dats"))) load(f, lib);
        for (File f : list(data.resolve("structure"))) {
            Element root = xml(f);
            List<Link> links = new ArrayList<>();
            for (Element l : elements(root)) {
                if (l.getTagName().equalsIgnoreCase("link")) links.add(new Link(l.getAttribute("pattern"), l.getAttribute("file"), l.getAttribute("version")));
            }
            if (!links.isEmpty()) lib.chronicles.put(root.getAttribute("name"), links);
        }
        return lib;
    }

    static void load(File f, Library lib) throws Exception {
        String base = f.getName().substring(0, f.getName().length() - 4);
        for (Element e : elements(xml(f))) {
            if (!e.getTagName().equalsIgnoreCase("file")) continue;
            Schema s = new Schema();
            s.file = base;
            s.version = e.getAttribute("pattern");
            s.raw = e.getAttribute("isRaw").equalsIgnoreCase("true");
            s.safe = e.getAttribute("isSafePackage").equalsIgnoreCase("true");
            s.format = e.getAttribute("format").isEmpty() ? null : e.getAttribute("format");
            s.root.kids.addAll(parse(e, lib));
            lib.files.computeIfAbsent(base, k -> new LinkedHashMap<>()).put(s.version, s.link());
        }
    }

    private static List<N> parse(Element parent, Library lib) {
        List<N> out = new ArrayList<>();
        for (Element e : elements(parent)) {
            N n = new N();
            n.name = e.getAttribute("name");
            for (int i = 0; i < e.getAttributes().getLength(); i++) {
                Node a = e.getAttributes().item(i);
                if (!Set.of("name", "reader", "size", "param", "val").contains(a.getNodeName())) n.attrs.put(a.getNodeName(), a.getNodeValue());
            }
            String tag = e.getTagName().toLowerCase();
            switch (tag) {
                case "node" -> {
                    n.type = e.getAttribute("reader");
                    List<N> def = lib.definitions.get(n.type);
                    n.kind = def == null ? Kind.VAR : Kind.MACRO;
                    if (def != null) for (N d : def) n.kids.add(d.copy());
                }
                case "for" -> {
                    n.kind = Kind.FOR;
                    String size = e.getAttribute("size");
                    if (size.startsWith("#")) n.ref = size.substring(1);
                    else if (!size.isEmpty()) n.size = Integer.parseInt(size);
                    else n.ref = n.name;
                    n.kids = parse(e, lib);
                }
                case "wrapper" -> {
                    n.kind = Kind.WRAP;
                    n.kids = parse(e, lib);
                }
                case "write" -> n.kind = Kind.WRITE;
                case "if", "mask" -> {
                    n.kind = tag.equals("if") ? Kind.IF : Kind.MASK;
                    n.ref = e.getAttribute("param").substring(1);
                    n.val = e.getAttribute("val");
                    n.kids = parse(e, lib);
                }
                case "else" -> {
                    n.kind = Kind.ELSE;
                    N prev = out.isEmpty() ? null : out.getLast();
                    if (prev == null) continue;
                    n.ref = prev.ref;
                    n.val = prev.val;
                    n.kids = parse(e, lib);
                }
                default -> {
                    continue;
                }
            }
            out.add(n);
        }
        return out;
    }

    private static Element xml(File f) throws Exception {
        DocumentBuilderFactory fac = DocumentBuilderFactory.newInstance();
        fac.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return fac.newDocumentBuilder().parse(f).getDocumentElement();
    }

    private static List<Element> elements(Element p) {
        List<Element> out = new ArrayList<>();
        for (Node n = p.getFirstChild(); n != null; n = n.getNextSibling()) if (n instanceof Element e) out.add(e);
        return out;
    }

    private static List<File> list(Path dir) {
        File[] f = dir.toFile().listFiles((d, n) -> n.toLowerCase().endsWith(".xml"));
        if (f == null) return List.of();
        Arrays.sort(f);
        return List.of(f);
    }

    // ---- writing ----

    String toXml(String pattern) {
        StringBuilder sb = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\r\n<list>\r\n\t<file pattern=\"").append(esc(pattern)).append('"');
        if (raw) sb.append(" isRaw=\"true\"");
        if (safe) sb.append(" isSafePackage=\"true\"");
        if (format != null) sb.append(" format=\"").append(esc(format)).append('"');
        sb.append(">\r\n");
        for (N k : root.kids) write(k, 2, sb);
        return sb.append("\t</file>\r\n</list>\r\n").toString();
    }

    private static void write(N n, int depth, StringBuilder sb) {
        String tag = switch (n.kind) {
            case VAR, MACRO -> "node";
            case FOR -> "for";
            case WRAP -> "wrapper";
            case WRITE -> "write";
            case IF -> "if";
            case ELSE -> "else";
            case MASK -> "mask";
        };
        sb.append("\t".repeat(depth)).append('<').append(tag);
        if (n.kind != Kind.ELSE) sb.append(" name=\"").append(esc(n.name)).append('"');
        if (n.kind == Kind.VAR || n.kind == Kind.MACRO) sb.append(" reader=\"").append(n.type).append('"');
        if (n.kind == Kind.FOR) sb.append(" size=\"").append(n.size >= 0 ? String.valueOf(n.size) : "#" + esc(n.ref)).append('"');
        if (n.kind == Kind.IF || n.kind == Kind.MASK) sb.append(" param=\"#").append(esc(n.ref)).append("\" val=\"").append(esc(n.val)).append('"');
        n.attrs.forEach((k, v) -> sb.append(' ').append(k).append("=\"").append(esc(v)).append('"'));
        if (n.kind == Kind.VAR || n.kind == Kind.MACRO || n.kind == Kind.WRITE) {
            sb.append(" />\r\n");
            return;
        }
        sb.append(">\r\n");
        for (N k : n.kids) write(k, depth + 1, sb);
        sb.append("\t".repeat(depth)).append("</").append(tag).append(">\r\n");
    }

    static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace("\"", "&quot;");
    }

    /** Names already used, so that a new field never clashes with an old one. */
    Set<String> names() {
        Set<String> out = new LinkedHashSet<>();
        names(root, out);
        return out;
    }

    private static void names(N n, Set<String> out) {
        out.add(n.name);
        for (N k : n.kids) names(k, out);
    }
}

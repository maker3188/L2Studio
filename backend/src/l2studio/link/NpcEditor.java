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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Text-level edits of one {@code <npc>}: any attribute / leaf text by path, the whole drop list and the skill list.
 * Everything outside the touched spots keeps its bytes (comments, order, indentation).
 */
public final class NpcEditor {
    private final NpcIndex npcs;
    private final History history;

    public NpcEditor(NpcIndex npcs, History history) {
        this.npcs = npcs;
        this.history = history;
    }

    // ------------------------------------------------------------ mini tree

    static final class El {
        String name;
        int start, openEnd, closeStart, end;
        boolean self;
        El parent;
        final List<El> kids = new ArrayList<>();
    }

    private static final Pattern TAG = Pattern.compile("<!--.*?-->|<\\?.*?\\?>|<(/?)([A-Za-z_][\\w.:-]*)((?:\\s+[\\w.:-]+\\s*=\\s*\"[^\"]*\")*)\\s*(/?)>", Pattern.DOTALL);
    private static final Pattern ATTR = Pattern.compile("([\\w.:-]+)\\s*=\\s*\"([^\"]*)\"");

    static El tree(String text, int from, int to) {
        Matcher m = TAG.matcher(text);
        m.region(from, to);
        El root = null, cur = null;
        while (m.find()) {
            if (m.group(2) == null) continue; // comment / PI
            if (m.group(1).equals("/")) {
                if (cur == null) throw new ApiError(500, tr("XML: лишний </{0}>", m.group(2)));
                cur.closeStart = m.start();
                cur.end = m.end();
                cur = cur.parent;
                if (cur == null) break;
                continue;
            }
            El e = new El();
            e.name = m.group(2);
            e.start = m.start();
            e.openEnd = m.end();
            e.self = m.group(4).equals("/");
            e.parent = cur;
            if (cur != null) cur.kids.add(e);
            else root = e;
            if (e.self) {
                e.closeStart = e.end = m.end();
                if (cur == null) break;
            } else {
                cur = e;
            }
        }
        if (root == null) throw new ApiError(500, tr("XML: нет корневого элемента"));
        return root;
    }

    static String unesc(String v) {
        return v.replace("&quot;", "\"").replace("&lt;", "<").replace("&gt;", ">").replace("&apos;", "'").replace("&amp;", "&");
    }

    private static String segment(El e) {
        if (e.parent == null) return "";
        int same = 0, idx = 0;
        for (El k : e.parent.kids) {
            if (k.name.equals(e.name)) {
                if (k == e) idx = same;
                same++;
            }
        }
        return same > 1 ? e.name + "[" + idx + "]" : e.name;
    }

    private static String pathOf(El e) {
        List<String> segs = new ArrayList<>();
        for (El x = e; x.parent != null; x = x.parent) segs.add(0, segment(x));
        return String.join("/", segs);
    }

    private static El find(El root, String path) {
        El cur = root;
        if (path.isEmpty()) return cur;
        for (String seg : path.split("/")) {
            Matcher m = Pattern.compile("([\\w.:-]+)(?:\\[(\\d+)])?").matcher(seg);
            if (!m.matches()) throw new ApiError(400, tr("Плохой путь: {0}", path));
            int want = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
            El next = null;
            int i = 0;
            for (El k : cur.kids) {
                if (k.name.equals(m.group(1))) {
                    if (i == want) {
                        next = k;
                        break;
                    }
                    i++;
                }
            }
            if (next == null) throw new ApiError(400, tr("Нет элемента {0}", path));
            cur = next;
        }
        return cur;
    }

    // ------------------------------------------------------------ block

    private record Block(Path file, String rel, String text, int start, int end) {
    }

    private Block block(int id) throws Exception {
        String rel = npcs.fileOf(id);
        if (rel == null) throw new ApiError(404, tr("NPC {0} нет на сервере", id));
        Path file = npcs.dataPath().resolve(rel);
        String text = Files.readString(file, StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("<npc\\s+id=\"" + id + "\"[\\s>/]").matcher(text);
        if (!m.find()) throw new ApiError(404, tr("{0}: нет <npc id=\"{1}\">", rel, id));
        El root = tree(text, m.start(), text.length());
        return new Block(file, rel, text, root.start, root.end);
    }

    // ------------------------------------------------------------ read

    public synchronized Map<String, Object> read(int id) throws Exception {
        Block b = block(id);
        El root = tree(b.text, b.start, b.end);
        List<Map<String, Object>> attrs = new ArrayList<>();
        collect(b.text, root, attrs);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("file", b.rel);
        m.put("attrs", attrs);
        m.put("drops", drops(b.text, root));
        m.put("skills", skills(b.text, root));
        return m;
    }

    private static void collect(String text, El e, List<Map<String, Object>> out) {
        if (e.name.equals("dropLists") || e.name.equals("skillList")) return;
        String p = pathOf(e);
        Matcher a = ATTR.matcher(text.substring(e.start, e.openEnd));
        while (a.find()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("path", p + "@" + a.group(1));
            m.put("value", unesc(a.group(2)));
            m.put("readOnly", e.parent == null && a.group(1).equals("id"));
            out.add(m);
        }
        if (!e.self && e.kids.isEmpty()) {
            String t = text.substring(e.openEnd, e.closeStart);
            if (!t.isBlank() && !t.contains("<")) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("path", p + "#text");
                m.put("value", unesc(t.trim()));
                m.put("readOnly", false);
                out.add(m);
            }
        }
        for (El k : e.kids) collect(text, k, out);
    }

    private static Map<String, String> attrs(String text, El e) {
        Map<String, String> m = new LinkedHashMap<>();
        Matcher a = ATTR.matcher(text.substring(e.start, e.openEnd));
        while (a.find()) m.put(a.group(1), unesc(a.group(2)));
        return m;
    }

    private static Map<String, Object> itemJson(String text, El it) {
        Map<String, String> a = attrs(text, it);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", a.getOrDefault("id", ""));
        m.put("min", a.getOrDefault("min", "1"));
        m.put("max", a.getOrDefault("max", "1"));
        m.put("chance", a.getOrDefault("chance", "100"));
        return m;
    }

    private static Map<String, Object> drops(String text, El root) {
        List<Object> groups = new ArrayList<>(), loose = new ArrayList<>(), spoil = new ArrayList<>();
        for (El dl : root.kids) {
            if (!dl.name.equals("dropLists")) continue;
            for (El kind : dl.kids) {
                boolean isSpoil = kind.name.equals("spoil");
                if (!isSpoil && !kind.name.equals("drop")) continue;
                for (El c : kind.kids) {
                    if (c.name.equals("group")) {
                        List<Object> items = new ArrayList<>();
                        for (El it : c.kids) if (it.name.equals("item")) items.add(itemJson(text, it));
                        Map<String, Object> g = new LinkedHashMap<>();
                        g.put("chance", attrs(text, c).getOrDefault("chance", "100"));
                        g.put("items", items);
                        if (!isSpoil) groups.add(g);
                    } else if (c.name.equals("item")) {
                        (isSpoil ? spoil : loose).add(itemJson(text, c));
                    }
                }
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("groups", groups);
        m.put("items", loose);
        m.put("spoil", spoil);
        return m;
    }

    private static List<Object> skills(String text, El root) {
        List<Object> out = new ArrayList<>();
        for (El sl : root.kids) {
            if (!sl.name.equals("skillList")) continue;
            for (El s : sl.kids) {
                if (!s.name.equals("skill")) continue;
                Map<String, String> a = attrs(text, s);
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", a.getOrDefault("id", ""));
                m.put("level", a.getOrDefault("level", "1"));
                out.add(m);
            }
        }
        return out;
    }

    /** Names (and icons) for ids typed in the editor. */
    public Map<String, Object> names(List<Integer> itemIds, List<Integer> skillIds) throws Exception {
        Map<String, Object> items = new LinkedHashMap<>();
        Map<Integer, String[]> bulk = npcs.itemIndex().nameIcons(itemIds);
        for (int i : itemIds) {
            String[] ni = bulk.get(i);
            if (ni == null) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", ni[0]);
            m.put("icon", ni[1]);
            items.put(String.valueOf(i), m);
        }
        Map<String, Object> skills = new LinkedHashMap<>();
        npcs.fileOf(-1);
        for (int i : skillIds) {
            String n = npcs.skillName(i);
            if (n != null) skills.put(String.valueOf(i), n);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("items", items);
        r.put("skills", skills);
        return r;
    }

    // ------------------------------------------------------------ write

    private static String eolOf(String text) {
        return text.contains("\r\n") ? "\r\n" : "\n";
    }

    private static String indentAt(String text, int pos) {
        int ls = text.lastIndexOf('\n', pos - 1) + 1;
        int i = ls;
        while (i < text.length() && (text.charAt(i) == '\t' || text.charAt(i) == ' ')) i++;
        return text.substring(ls, i);
    }

    /** Replace [start,end) of an element with new text, swallowing its whole line(s) when it stands alone. */
    private static String replaceElement(String text, El e, String replacement) {
        int ls = text.lastIndexOf('\n', e.start - 1) + 1;
        int s = text.substring(ls, e.start).isBlank() ? ls : e.start;
        int nl = text.indexOf('\n', e.end);
        int le = nl < 0 ? text.length() : nl + 1;
        int en = text.substring(e.end, le).isBlank() ? le : e.end;
        return text.substring(0, s) + replacement + text.substring(en);
    }

    private static String num(Object v, String what, boolean decimal, double max) {
        String s = String.valueOf(v).trim();
        if (!s.matches(decimal ? "\\d+(\\.\\d+)?" : "\\d+")) throw new ApiError(400, tr("{0}: ожидается {1} («{2}»)", what, decimal ? tr("число") : tr("целое число"), s));
        if (Double.parseDouble(s) > max) throw new ApiError(400, tr("{0}: больше {1}", what, (long) max));
        return s;
    }

    private String itemLine(String ind, Object o, String what, String eol) throws Exception {
        if (!(o instanceof Map<?, ?> m)) throw new ApiError(400, tr("{0}: плохой элемент", what));
        String id = num(m.get("id"), what + " id", false, Integer.MAX_VALUE);
        String min = num(m.get("min"), what + " min", false, Long.MAX_VALUE);
        String max = num(m.get("max"), what + " max", false, Long.MAX_VALUE);
        if (Long.parseLong(min) > Long.parseLong(max)) throw new ApiError(400, tr("{0} {1}: min больше max", what, id));
        if (Long.parseLong(id) == 0) throw new ApiError(400, what + ": id 0");
        String chance = num(m.get("chance"), tr("{0} {1} шанс", what, id), true, 100);
        ItemIndex.Entry e = npcs.itemIndex().entry(Integer.parseInt(id));
        String name = e == null ? "" : e.displayName().replace("--", "-");
        return ind + "<item id=\"" + id + "\" min=\"" + min + "\" max=\"" + max + "\" chance=\"" + chance + "\" />"
                + (name.isEmpty() ? "" : " <!-- " + name + " -->") + eol;
    }

    private String dropsXml(Map<?, ?> d, String ind, String eol) throws Exception {
        StringBuilder drop = new StringBuilder(), spoil = new StringBuilder();
        String i2 = ind + "\t\t", i3 = ind + "\t\t\t";
        if (d.get("groups") instanceof List<?> groups) {
            int n = 0;
            for (Object go : groups) {
                n++;
                if (!(go instanceof Map<?, ?> g)) continue;
                String ch = num(g.get("chance"), tr("Группа {0} шанс", n), true, 100);
                StringBuilder items = new StringBuilder();
                if (g.get("items") instanceof List<?> its) for (Object it : its) items.append(itemLine(i3 + "\t", it, tr("Дроп"), eol));
                if (items.length() == 0) continue;
                drop.append(i3).append("<group chance=\"").append(ch).append("\">").append(eol).append(items).append(i3).append("</group>").append(eol);
            }
        }
        if (d.get("items") instanceof List<?> loose) for (Object it : loose) drop.append(itemLine(i3, it, tr("Дроп"), eol));
        if (d.get("spoil") instanceof List<?> sp) for (Object it : sp) spoil.append(itemLine(i3, it, tr("Спойл"), eol));
        if (drop.length() == 0 && spoil.length() == 0) return "";
        StringBuilder sb = new StringBuilder();
        sb.append(ind).append("<dropLists>").append(eol);
        if (drop.length() > 0) sb.append(i2).append("<drop>").append(eol).append(drop).append(i2).append("</drop>").append(eol);
        if (spoil.length() > 0) sb.append(i2).append("<spoil>").append(eol).append(spoil).append(i2).append("</spoil>").append(eol);
        sb.append(ind).append("</dropLists>").append(eol);
        return sb.toString();
    }

    private String skillsXml(List<?> list, String ind, String eol) {
        if (list.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        sb.append(ind).append("<skillList>").append(eol);
        for (Object o : list) {
            if (!(o instanceof Map<?, ?> m)) throw new ApiError(400, tr("Скилл: плохой элемент"));
            String id = num(m.get("id"), tr("Скилл id"), false, Integer.MAX_VALUE);
            String lv = num(m.get("level"), tr("Скилл {0} уровень", id), false, 1000);
            if (Integer.parseInt(lv) == 0) throw new ApiError(400, tr("Скилл {0}: уровень 0", id));
            String name = npcs.skillName(Integer.parseInt(id));
            sb.append(ind).append("\t<skill id=\"").append(id).append("\" level=\"").append(lv).append("\" />")
                    .append(name == null || name.isEmpty() ? "" : " <!-- " + name.replace("--", "-") + " -->").append(eol);
        }
        sb.append(ind).append("</skillList>").append(eol);
        return sb.toString();
    }

    /** Insert a new child block after the first existing sibling from `after`, else before {@code </npc>}. */
    private static String insertChild(String text, El root, String xml, String... after) {
        if (root.self) throw new ApiError(400, tr("NPC записан одним тегом без вложенных элементов — сначала добавьте ему структуру вручную"));
        for (String a : after) {
            for (El k : root.kids) {
                if (k.name.equals(a)) {
                    int nl = text.indexOf('\n', k.end);
                    int pos = nl < 0 ? k.end : nl + 1;
                    return text.substring(0, pos) + xml + text.substring(pos);
                }
            }
        }
        int ls = text.lastIndexOf('\n', root.closeStart - 1) + 1;
        return text.substring(0, ls) + xml + text.substring(ls);
    }

    /**
     * body: { attrs?: {path: value}, drops?: {groups:[{chance, items:[{id,min,max,chance}]}], items:[...], spoil:[...]}, skills?: [{id, level}] }
     */
    public synchronized Map<String, Object> update(int id, Map<String, Object> body) throws Exception {
        Block b = block(id);
        String text = b.text;
        String eol = eolOf(text);
        List<String> what = new ArrayList<>();

        if (body.get("attrs") instanceof Map<?, ?> am && !am.isEmpty()) {
            // apply from the end of the file backwards so earlier offsets stay valid
            List<Object[]> edits = new ArrayList<>();
            El root = tree(text, b.start, text.length());
            for (Map.Entry<?, ?> en : am.entrySet()) {
                String path = String.valueOf(en.getKey());
                String val = String.valueOf(en.getValue());
                if (val.contains("\n") || val.contains("\r")) throw new ApiError(400, tr("{0}: перевод строки недопустим", path));
                int at = path.indexOf('@'), hash = path.indexOf("#text");
                if (at < 0 && hash < 0) throw new ApiError(400, tr("Плохой путь: {0}", path));
                El e = find(root, at >= 0 ? path.substring(0, at) : path.substring(0, hash));
                if (at >= 0) {
                    String attr = path.substring(at + 1);
                    if (e.parent == null && attr.equals("id")) throw new ApiError(400, tr("id NPC не меняется здесь"));
                    Matcher a = Pattern.compile("(\\s" + Pattern.quote(attr) + "\\s*=\\s*\")([^\"]*)(\")").matcher(text);
                    a.region(e.start, e.openEnd);
                    if (!a.find()) throw new ApiError(400, tr("Нет атрибута {0}", path));
                    edits.add(new Object[]{a.start(2), a.end(2), ServerXml.esc(val)});
                } else {
                    if (e.self || !e.kids.isEmpty()) throw new ApiError(400, tr("У {0} нет простого текста", path));
                    String inner = text.substring(e.openEnd, e.closeStart);
                    int lead = inner.length() - inner.stripLeading().length();
                    int trail = inner.length() - inner.stripTrailing().length();
                    edits.add(new Object[]{e.openEnd + lead, e.closeStart - trail, ServerXml.esc(val)});
                }
                what.add(path);
            }
            edits.sort((x, y) -> Integer.compare((Integer) y[0], (Integer) x[0]));
            for (Object[] ed : edits) text = text.substring(0, (Integer) ed[0]) + ed[2] + text.substring((Integer) ed[1]);
        }

        if (body.get("drops") instanceof Map<?, ?> d) {
            El root = tree(text, b.start, text.length());
            El old = null;
            for (El k : root.kids) if (k.name.equals("dropLists")) old = k;
            String ind = old != null ? indentAt(text, old.start) : ServerXml.childIndent(text.substring(root.start, root.end));
            String xml = dropsXml(d, ind, eol);
            if (old != null) text = replaceElement(text, old, xml);
            else if (!xml.isEmpty()) text = insertChild(text, root, xml, "ai", "skillList", "status");
            what.add(tr("дроп"));
        }

        if (body.get("skills") instanceof List<?> sl) {
            El root = tree(text, b.start, text.length());
            El old = null;
            for (El k : root.kids) if (k.name.equals("skillList")) old = k;
            String ind = old != null ? indentAt(text, old.start) : ServerXml.childIndent(text.substring(root.start, root.end));
            String xml = skillsXml(sl, ind, eol);
            if (old != null) text = replaceElement(text, old, xml);
            else if (!xml.isEmpty()) text = insertChild(text, root, xml, "status", "stats");
            what.add(tr("скиллы"));
        }

        if (text.equals(b.text)) throw new ApiError(400, tr("Нет изменений"));
        ServerXml.validate(text, b.rel);
        final String out = text;
        String label = what.size() > 4 ? what.subList(0, 4) + " …" : what.toString();
        Map<String, Object> h = history.write(b.file, "server", "edit", "NPC " + id + ": " + label + " (" + b.rel + ")",
                f -> Files.writeString(f, out, StandardCharsets.UTF_8));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", id);
        r.put("history", h);
        r.put("next", List.of(tr("Сервер: «Применить в игре» → NPC (как //reload npc); уже стоящие NPC обновятся после респавна")));
        return r;
    }
}

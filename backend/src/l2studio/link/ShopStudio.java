// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.History;
import l2studio.http.WebServer.ApiError;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Shops: multisell/*.xml (exchange lists) and buylists/*.xml (NPC shops). Read, search, edit as a whole file. */
public final class ShopStudio {
    private static final Set<String> MS_TAGS = Set.of("list", "npcs", "npc", "item", "ingredient", "production");
    private static final Set<String> BL_TAGS = Set.of("list", "npcs", "npc", "item");

    private final NpcIndex npcs;
    private final History history;
    private String stamp;
    private List<Map<String, Object>> index = List.of();
    private Map<String, Set<Integer>> idsByFile = Map.of();

    public ShopStudio(NpcIndex npcs, History history) {
        this.npcs = npcs;
        this.history = history;
    }

    private static String dirName(String kind) {
        return switch (kind) {
            case "multisell" -> "multisell";
            case "buylist" -> "buylists";
            default -> throw new ApiError(400, tr("kind: multisell или buylist"));
        };
    }

    private Path dir(String kind) {
        return npcs.dataPath().resolve(dirName(kind));
    }

    private Path resolve(String kind, String file) {
        String f = file.replace('\\', '/');
        if (f.contains("..") || f.startsWith("/") || !f.toLowerCase().endsWith(".xml")) throw new ApiError(400, tr("Плохое имя файла"));
        Path base = dir(kind).normalize();
        Path p = base.resolve(f).normalize();
        if (!p.startsWith(base)) throw new ApiError(400, tr("Плохое имя файла"));
        if (!Files.isRegularFile(p)) throw new ApiError(404, tr("Нет файла {0}", file));
        return p;
    }

    private static DocumentBuilder builder() throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        return f.newDocumentBuilder();
    }

    private static List<Element> kids(Element e) {
        List<Element> out = new ArrayList<>();
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) if (n instanceof Element x) out.add(x);
        return out;
    }

    private static Map<String, String> attrs(Element e) {
        Map<String, String> m = new LinkedHashMap<>();
        NamedNodeMap a = e.getAttributes();
        for (int i = 0; i < a.getLength(); i++) m.put(a.item(i).getNodeName(), a.item(i).getNodeValue());
        return m;
    }

    private static String unknownTag(Element e, Set<String> ok) {
        if (!ok.contains(e.getTagName())) return e.getTagName();
        for (Element k : kids(e)) {
            String u = unknownTag(k, ok);
            if (u != null) return u;
        }
        return null;
    }

    // ------------------------------------------------------------ list / search

    private synchronized void ensure() throws Exception {
        StringBuilder st = new StringBuilder();
        List<Path> all = new ArrayList<>();
        for (String k : new String[] {"multisell", "buylist"}) {
            Path d = dir(k);
            if (!Files.isDirectory(d)) continue;
            try (Stream<Path> w = Files.walk(d)) {
                w.filter(Files::isRegularFile).filter(p -> p.toString().toLowerCase().endsWith(".xml")).sorted().forEach(all::add);
            }
        }
        long max = 0;
        for (Path p : all) max = Math.max(max, Files.getLastModifiedTime(p).toMillis());
        st.append(all.size()).append('|').append(max);
        if (st.toString().equals(stamp)) return;
        List<Map<String, Object>> idx = new ArrayList<>();
        Map<String, Set<Integer>> ids = new HashMap<>();
        Pattern idp = Pattern.compile("<(?:ingredient|production|item)\\b[^>]*\\bid=\"(\\d+)\"");
        Pattern np = Pattern.compile("<npc>\\s*(\\d+)\\s*</npc>");
        for (Path p : all) {
            String kind = p.startsWith(dir("multisell")) ? "multisell" : "buylist";
            String rel = dir(kind).relativize(p).toString().replace('\\', '/');
            String text = Files.readString(p, StandardCharsets.UTF_8);
            Set<Integer> s = new LinkedHashSet<>();
            Matcher m = idp.matcher(text);
            while (m.find()) s.add(Integer.parseInt(m.group(1)));
            List<Integer> nl = new ArrayList<>();
            Matcher n = np.matcher(text);
            while (n.find()) nl.add(Integer.parseInt(n.group(1)));
            int entries = 0;
            Matcher it = Pattern.compile("<item\\b").matcher(text);
            while (it.find()) entries++;
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("kind", kind);
            e.put("file", rel);
            e.put("id", rel.replaceAll("^.*/", "").replaceAll("\\.xml$", ""));
            e.put("entries", entries);
            e.put("npcs", nl);
            idx.add(e);
            ids.put(kind + ":" + rel, s);
        }
        index = idx;
        idsByFile = ids;
        stamp = st.toString();
    }

    /** q: file id / name part, or "item:57" = lists that use the item, or "npc:30006" = lists bound to the NPC. */
    public synchronized Map<String, Object> list(String kind, String q) throws Exception {
        ensure();
        String t = q.trim().toLowerCase();
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map<String, Object> e : index) {
            if (!kind.isEmpty() && !kind.equals(e.get("kind"))) continue;
            boolean ok;
            if (t.isEmpty()) ok = true;
            else if (t.startsWith("item:")) ok = idsByFile.get(e.get("kind") + ":" + e.get("file")).contains(parse(t.substring(5)));
            else if (t.startsWith("npc:")) ok = ((List<?>) e.get("npcs")).contains(parse(t.substring(4)));
            else ok = e.get("file").toString().toLowerCase().contains(t);
            if (ok) rows.add(e);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total", rows.size());
        m.put("rows", rows.size() > 2000 ? rows.subList(0, 2000) : rows);
        return m;
    }

    private static int parse(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    // ------------------------------------------------------------ read

    public synchronized Map<String, Object> read(String kind, String file) throws Exception {
        Path p = resolve(kind, file);
        byte[] bytes = Files.readAllBytes(p);
        Document d = builder().parse(new ByteArrayInputStream(bytes));
        Element root = d.getDocumentElement();
        String unknown = unknownTag(root, kind.equals("multisell") ? MS_TAGS : BL_TAGS);
        List<Integer> npcList = new ArrayList<>();
        List<Object> entries = new ArrayList<>();
        Set<Integer> itemIds = new LinkedHashSet<>();
        for (Element c : kids(root)) {
            if (c.getTagName().equals("npcs")) {
                for (Element n : kids(c)) {
                    int v = parse(n.getTextContent());
                    if (v > 0) npcList.add(v);
                }
            } else if (c.getTagName().equals("item")) {
                if (kind.equals("multisell")) {
                    List<Object> ing = new ArrayList<>(), prod = new ArrayList<>();
                    for (Element x : kids(c)) {
                        Map<String, String> a = attrs(x);
                        itemIds.add(parse(a.getOrDefault("id", "")));
                        if (x.getTagName().equals("ingredient")) ing.add(a);
                        else if (x.getTagName().equals("production")) prod.add(a);
                    }
                    Map<String, Object> e = new LinkedHashMap<>();
                    e.put("ingredients", ing);
                    e.put("productions", prod);
                    entries.add(e);
                } else {
                    Map<String, String> a = attrs(c);
                    itemIds.add(parse(a.getOrDefault("id", "")));
                    entries.add(a);
                }
            }
        }
        Map<String, Object> names = new LinkedHashMap<>();
        Map<Integer, String[]> bulk = npcs.itemIndex().nameIcons(itemIds);
        for (int id : itemIds) {
            String[] ni = bulk.get(id);
            if (ni == null) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", ni[0]);
            m.put("icon", ni[1]);
            names.put(String.valueOf(id), m);
        }
        Map<String, Object> npcNames = new LinkedHashMap<>();
        Map<Integer, String> nbulk = npcs.npcNames(npcList);
        for (int n : npcList) {
            String nm = nbulk.get(n);
            if (nm != null) npcNames.put(String.valueOf(n), nm);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kind", kind);
        m.put("file", file);
        m.put("hash", HtmlStudio.sha(bytes));
        m.put("listAttrs", attrs(root).entrySet().stream().filter(e -> !e.getKey().startsWith("xmlns") && !e.getKey().startsWith("xsi:"))
                .collect(LinkedHashMap::new, (mm, e) -> mm.put(e.getKey(), e.getValue()), Map::putAll));
        m.put("npcs", npcList);
        m.put("entries", entries);
        m.put("itemNames", names);
        m.put("npcNames", npcNames);
        m.put("lostComments", lostComments(new String(bytes, StandardCharsets.UTF_8)));
        m.put("editable", unknown == null);
        m.put("readOnlyReason", unknown == null ? null : tr("В файле есть элемент <{0}>, который редактор не знает — только просмотр", unknown));
        return m;
    }

    /** Comments other than the item / NPC name ones (those are regenerated); they do not survive a save. */
    static int lostComments(String text) {
        String[] lines = text.split("\\R");
        int n = 0;
        for (int i = 0; i < lines.length; i++) {
            String t = lines[i].trim();
            if (!t.contains("<!--")) continue;
            if (t.startsWith("<item") || t.startsWith("<npc>")) continue;
            if (t.startsWith("<!--") && i + 1 < lines.length) {
                String nx = lines[i + 1].trim();
                if (nx.startsWith("<ingredient") || nx.startsWith("<production")) continue;
            }
            n++;
        }
        return n;
    }

    // ------------------------------------------------------------ save

    private static String num(Object v, String what, boolean allowZero) {
        String s = String.valueOf(v == null ? "" : v).trim();
        if (!s.matches("\\d{1,18}")) throw new ApiError(400, tr("{0}: ожидается целое число («{1}»)", what, s));
        if (!allowZero && Long.parseLong(s) == 0) throw new ApiError(400, tr("{0}: не может быть 0", what));
        return s;
    }

    private Map<Integer, String[]> nameCache = Map.of();

    private static void collectIds(Object o, Set<Integer> out) {
        if (o instanceof Map<?, ?> m) {
            Object id = m.get("id");
            if (id != null && String.valueOf(id).trim().matches("\\d{1,9}")) out.add(Integer.parseInt(String.valueOf(id).trim()));
            for (Object v : m.values()) collectIds(v, out);
        } else if (o instanceof List<?> l) {
            for (Object v : l) collectIds(v, out);
        }
    }

    private String nameComment(String id) throws Exception {
        String[] ni = nameCache.get(Integer.parseInt(id));
        return ni == null || ni[0] == null || ni[0].isEmpty() ? null : ni[0].replace("--", "-");
    }

    private String msLine(String ind, String tag, Object o, String eol) throws Exception {
        if (!(o instanceof Map<?, ?> m)) throw new ApiError(400, tr("Плохая строка"));
        String id = num(m.get("id"), tag + " id", false);
        String count = num(m.get("count"), tr("{0} {1} количество", tag, id), false);
        StringBuilder sb = new StringBuilder();
        String nm = nameComment(id);
        if (nm != null) sb.append(ind).append("<!-- ").append(nm).append(" -->").append(eol);
        sb.append(ind).append('<').append(tag).append(" count=\"").append(count).append("\" id=\"").append(id).append('"');
        for (Map.Entry<?, ?> e : m.entrySet()) {
            String k = String.valueOf(e.getKey());
            if (k.equals("id") || k.equals("count")) continue;
            if (!k.matches("[A-Za-z_]\\w*")) throw new ApiError(400, tr("Плохой атрибут {0}", k));
            String v = String.valueOf(e.getValue()).trim();
            if (!v.isEmpty()) sb.append(' ').append(k).append("=\"").append(ServerXml.esc(v)).append('"');
        }
        sb.append(" />").append(eol);
        return sb.toString();
    }

    public synchronized Map<String, Object> save(String kind, String file, Map<String, Object> body, String hash) throws Exception {
        Path p = resolve(kind, file);
        byte[] cur = Files.readAllBytes(p);
        if (hash != null && !hash.isEmpty() && !hash.equals(HtmlStudio.sha(cur)))
            throw new ApiError(409, tr("Файл изменён снаружи после открытия. Откройте его заново."));
        Map<String, Object> was = read(kind, file);
        if (!Boolean.TRUE.equals(was.get("editable"))) throw new ApiError(409, String.valueOf(was.get("readOnlyReason")));
        Set<Integer> ids = new java.util.HashSet<>();
        collectIds(body.get("entries"), ids);
        nameCache = npcs.itemIndex().nameIcons(ids);
        String old = new String(cur, StandardCharsets.UTF_8);
        String eol = old.contains("\r\n") ? "\r\n" : "\n";
        Matcher rm = Pattern.compile("<list\\b[^>]*>").matcher(old);
        if (!rm.find()) throw new ApiError(500, tr("Нет <list>"));
        String rootOpen = rm.group();
        // list-level flags (applyTaxes, maintainEnchantment ...): replace in the original open tag
        if (body.get("listAttrs") instanceof Map<?, ?> la) {
            for (Map.Entry<?, ?> e : la.entrySet()) {
                String k = String.valueOf(e.getKey());
                if (!k.matches("[A-Za-z_]\\w*")) throw new ApiError(400, tr("Плохой атрибут {0}", k));
                String v = e.getValue() == null ? "" : String.valueOf(e.getValue()).trim();
                Matcher am = Pattern.compile("\\s" + k + "=\"[^\"]*\"").matcher(rootOpen);
                if (am.find()) rootOpen = rootOpen.substring(0, am.start()) + (v.isEmpty() ? "" : " " + k + "=\"" + ServerXml.esc(v) + "\"") + rootOpen.substring(am.end());
                else if (!v.isEmpty()) rootOpen = rootOpen.replaceFirst("^<list", "<list " + k + "=\"" + ServerXml.esc(v) + "\"");
            }
        }
        StringBuilder sb = new StringBuilder();
        String head = old.substring(0, rm.start());
        sb.append(head.isBlank() ? "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" + eol : head).append(rootOpen).append(eol);
        if (body.get("npcs") instanceof List<?> nl && !nl.isEmpty()) {
            sb.append("\t<npcs>").append(eol);
            List<Integer> nids = new ArrayList<>();
            for (Object n : nl) nids.add(Integer.parseInt(num(n, "NPC", false)));
            Map<Integer, String> nbulk = npcs.npcNames(nids);
            for (Object n : nl) {
                String id = num(n, "NPC", false);
                String nm = nbulk.get(Integer.parseInt(id));
                sb.append("\t\t<npc>").append(id).append("</npc>").append(nm == null ? "" : " <!-- " + nm.replace("--", "-") + " -->").append(eol);
            }
            sb.append("\t</npcs>").append(eol);
        }
        int n = 0;
        if (body.get("entries") instanceof List<?> el) {
            for (Object o : el) {
                n++;
                if (!(o instanceof Map<?, ?> e)) throw new ApiError(400, tr("Строка {0}: плохой формат", n));
                if (kind.equals("multisell")) {
                    List<?> ing = e.get("ingredients") instanceof List<?> l ? l : List.of();
                    List<?> prod = e.get("productions") instanceof List<?> l ? l : List.of();
                    if (prod.isEmpty()) throw new ApiError(400, tr("Строка {0}: нет того, что получает игрок", n));
                    sb.append("\t<item>").append(eol);
                    for (Object i : ing) sb.append(msLine("\t\t", "ingredient", i, eol));
                    for (Object i : prod) sb.append(msLine("\t\t", "production", i, eol));
                    sb.append("\t</item>").append(eol);
                } else {
                    String id = num(e.get("id"), tr("Строка {0} id", n), false);
                    sb.append("\t<item id=\"").append(id).append('"');
                    for (String k : new String[] {"count", "price", "restock_delay"}) {
                        Object v = e.get(k);
                        if (v == null || String.valueOf(v).isBlank()) continue;
                        sb.append(' ').append(k).append("=\"").append(num(v, tr("Строка {0} {1}", n, k), !k.equals("count"))).append('"');
                    }
                    String nm = nameComment(id);
                    sb.append(" />").append(nm == null ? "" : " <!-- " + nm + " -->").append(eol);
                }
            }
        }
        sb.append("</list>").append(eol);
        String text = sb.toString();
        if (text.equals(old)) throw new ApiError(400, tr("Нет изменений"));
        ServerXml.validate(text, dirName(kind) + "/" + file);
        final byte[] out = text.getBytes(StandardCharsets.UTF_8);
        Map<String, Object> h = history.write(p, "server", "edit", (kind.equals("multisell") ? tr("Мультиселл ") : tr("Магазин ")) + file, f -> Files.write(f, out));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("history", h);
        r.put("hash", HtmlStudio.sha(out));
        r.put("next", List.of(tr("Сервер: «Применить в игре» → {0}", kind.equals("multisell") ? tr("Мультиселлы (//reload multisell)") : tr("Магазины (//reload buylist)"))));
        return r;
    }
}

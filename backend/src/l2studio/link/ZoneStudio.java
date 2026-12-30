// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.History;
import l2studio.http.WebServer.ApiError;

import java.io.IOException;
import java.nio.file.Files;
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
import java.util.stream.Stream;

/**
 * Zone table over data/zones/*.xml: every {@code <zone>} with its type, shape, height range and parameters
 * ({@code <stat name val>}), vertices ({@code <node X Y>}); single and bulk edits of parameters, adding and
 * deleting zones, switching a whole file off. Text-level edits like the spawn table: only the touched tag changes.
 * A zone is addressed by file + its order in the file; the name travels along as a check against a stale table.
 */
public final class ZoneStudio {
    private static final Pattern ATTR = Pattern.compile("([\\w.:-]+)\\s*=\\s*\"([^\"]*)\"");
    private static final List<String> NUMERIC_ATTRS = List.of("minZ", "maxZ", "rad");
    private static final Set<String> SHAPES = Set.of("Cuboid", "NPoly", "Cylinder");
    private static final int MAX_ZONES_PER_CALL = 5000;

    private final Path data;
    private final History history;

    private String cacheKey;
    private List<Zone> cache = List.of();
    private List<String> cacheIssues = List.of();

    public ZoneStudio(Path data, History history) {
        this.data = data;
        this.history = history;
    }

    record Zone(String file, int ord, Map<String, String> attrs, Map<String, String> stats, int nodes, int spawns, boolean disabled) {
        String name() {
            return attrs.getOrDefault("name", "");
        }

        String type() {
            return attrs.getOrDefault("type", "");
        }

        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("file", file);
            m.put("ord", ord);
            m.put("name", name());
            m.put("id", attrs.getOrDefault("id", ""));
            m.put("type", type());
            m.put("shape", attrs.getOrDefault("shape", ""));
            m.put("minZ", attrs.getOrDefault("minZ", ""));
            m.put("maxZ", attrs.getOrDefault("maxZ", ""));
            m.put("rad", attrs.getOrDefault("rad", ""));
            m.put("nodes", nodes);
            m.put("spawns", spawns);
            m.put("stats", stats);
            m.put("disabled", disabled);
            return m;
        }
    }

    // ------------------------------------------------------------------ reading

    private List<Path> files() throws IOException {
        Path d = data.resolve("zones");
        if (!Files.isDirectory(d)) return List.of();
        try (Stream<Path> s = Files.walk(d)) {
            return s.filter(p -> Files.isRegularFile(p) && p.toString().toLowerCase(Locale.ROOT).endsWith(".xml")).sorted().toList();
        }
    }

    private String rel(Path p) {
        return data.relativize(p).toString().replace('\\', '/');
    }

    private Path zoneFile(String file) {
        if (file == null || !file.startsWith("zones/") || file.contains("..") || file.contains("\\") || !file.endsWith(".xml")) throw new ApiError(400, tr("Файл: только zones/*.xml"));
        Path p = data.resolve(file).normalize();
        if (!p.startsWith(data.resolve("zones").normalize()) || !Files.isRegularFile(p)) throw new ApiError(404, tr("Нет файла {0}", file));
        return p;
    }

    private static Map<String, String> attrs(String text, NpcEditor.El e) {
        Map<String, String> m = new LinkedHashMap<>();
        Matcher a = ATTR.matcher(text);
        a.region(e.start, e.openEnd);
        while (a.find()) m.put(a.group(1), NpcEditor.unesc(a.group(2)));
        return m;
    }

    private static NpcEditor.El root(String text) {
        int root = text.indexOf("<list");
        if (root < 0) throw new ApiError(500, tr("Нет <list>"));
        return NpcEditor.tree(text, root, text.length());
    }

    private static List<NpcEditor.El> zonesOf(NpcEditor.El root) {
        return root.kids.stream().filter(k -> k.name.equals("zone")).toList();
    }

    private synchronized void load() throws IOException {
        List<Path> fs = files();
        StringBuilder k = new StringBuilder().append(History.version);
        for (Path p : fs) k.append('|').append(Files.size(p)).append('_').append(Files.getLastModifiedTime(p).toMillis());
        if (k.toString().equals(cacheKey)) return;
        List<Zone> out = new ArrayList<>();
        List<String> issues = new ArrayList<>();
        for (Path p : fs) {
            String rel = rel(p);
            try {
                String text = Files.readString(p);
                NpcEditor.El root = root(text);
                boolean disabled = "false".equalsIgnoreCase(attrs(text, root).get("enabled"));
                int ord = 0;
                for (NpcEditor.El z : zonesOf(root)) {
                    Map<String, String> stats = new LinkedHashMap<>();
                    int nodes = 0, spawns = 0;
                    for (NpcEditor.El c : z.kids) {
                        if (c.name.equals("stat")) {
                            Map<String, String> a = attrs(text, c);
                            stats.put(a.getOrDefault("name", ""), a.getOrDefault("val", ""));
                        } else if (c.name.equals("node")) nodes++;
                        else if (c.name.equals("spawn")) spawns++;
                    }
                    out.add(new Zone(rel, ord++, attrs(text, z), stats, nodes, spawns, disabled));
                }
            } catch (Exception ex) {
                issues.add(rel + ": " + ex.getMessage());
            }
        }
        cache = out;
        cacheIssues = issues;
        cacheKey = k.toString();
    }

    /** q: part of name / id / file; type; file; kind: disabled | nostat. */
    private List<Zone> filter(Map<String, Object> f) throws IOException {
        load();
        String q = f.get("q") instanceof String s ? s.trim().toLowerCase(Locale.ROOT) : "";
        String type = f.get("type") instanceof String s ? s.trim() : "";
        String file = f.get("file") instanceof String s ? s.trim() : "";
        String kind = f.get("kind") instanceof String s ? s : "";
        List<Zone> out = new ArrayList<>();
        for (Zone z : cache) {
            if (!type.isEmpty() && !z.type().equals(type)) continue;
            if (!file.isEmpty() && !z.file.equals(file)) continue;
            if (kind.equals("disabled") && !z.disabled) continue;
            if (!q.isEmpty() && !(z.name().toLowerCase(Locale.ROOT).contains(q) || z.attrs.getOrDefault("id", "").equals(q) || z.file.toLowerCase(Locale.ROOT).contains(q)))
                continue;
            out.add(z);
        }
        return out;
    }

    public synchronized Map<String, Object> list(Map<String, Object> f, int offset, int limit) throws IOException {
        List<Zone> all = filter(f);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total", all.size());
        List<Object> rows = new ArrayList<>();
        int end = Math.min(all.size(), Math.max(0, offset) + Math.max(1, Math.min(limit, 500)));
        for (int i = Math.max(0, offset); i < end; i++) rows.add(all.get(i).toMap());
        m.put("rows", rows);
        TreeMap<String, Integer> types = new TreeMap<>();
        TreeMap<String, Boolean> files = new TreeMap<>();
        for (Zone z : cache) {
            types.merge(z.type(), 1, Integer::sum);
            files.put(z.file, z.disabled);
        }
        m.put("types", types);
        m.put("files", files);
        m.put("all", cache.size());
        m.put("issues", cacheIssues);
        return m;
    }

    /** Full card of one zone: attributes, parameters, vertices, restart points. */
    public synchronized Map<String, Object> zone(String file, int ord, String name) throws IOException {
        Path p = zoneFile(file);
        String text = Files.readString(p);
        List<NpcEditor.El> zs = zonesOf(root(text));
        if (ord < 0 || ord >= zs.size()) throw new ApiError(409, tr("Зона не найдена — обновите таблицу"));
        NpcEditor.El z = zs.get(ord);
        Map<String, String> a = attrs(text, z);
        if (name != null && !name.equals(a.getOrDefault("name", ""))) throw new ApiError(409, tr("Это уже другая зона (файл менялся) — обновите таблицу"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("file", file);
        m.put("ord", ord);
        m.put("attrs", a);
        List<Object> stats = new ArrayList<>(), nodes = new ArrayList<>(), spawns = new ArrayList<>();
        for (NpcEditor.El c : z.kids) {
            Map<String, String> ca = attrs(text, c);
            switch (c.name) {
                case "stat" -> stats.add(Map.of("name", ca.getOrDefault("name", ""), "val", ca.getOrDefault("val", "")));
                case "node" -> nodes.add(List.of(ca.getOrDefault("X", ""), ca.getOrDefault("Y", "")));
                case "spawn" -> spawns.add(ca);
                default -> {
                }
            }
        }
        m.put("stats", stats);
        m.put("nodes", nodes);
        m.put("spawns", spawns);
        return m;
    }

    // ------------------------------------------------------------------ editing

    private static String clean(String v, String what) {
        String s = v == null ? "" : v.trim();
        if (s.length() > 400) throw new ApiError(400, tr("{0}: слишком длинно", what));
        if (s.matches(".*[\"<>&\\r\\n].*")) throw new ApiError(400, tr("{0}: нельзя использовать \" < > & и переводы строк", what));
        return s;
    }

    private static String num(Object o, String what, long min, long max) {
        long n;
        try {
            double d = Double.parseDouble(String.valueOf(o).trim());
            if (d != Math.floor(d)) throw new NumberFormatException();
            n = (long) d;
        } catch (NumberFormatException e) {
            throw new ApiError(400, tr("{0}: ожидается целое число", what));
        }
        if (n < min || n > max) throw new ApiError(400, tr("{0}: от {1} до {2}", what, min, max));
        return String.valueOf(n);
    }

    private static String newOpen(String open, Map<String, String> set) {
        String o = open;
        for (Map.Entry<String, String> kv : set.entrySet()) {
            Matcher m = Pattern.compile("(\\s" + Pattern.quote(kv.getKey()) + "\\s*=\\s*\")[^\"]*(\")").matcher(o);
            if (m.find()) o = o.substring(0, m.start()) + m.group(1) + kv.getValue() + m.group(2) + o.substring(m.end());
            else o = o.replaceFirst("(\\s*/?>)$", " " + kv.getKey() + "=\"" + kv.getValue() + "\"$1");
        }
        return o;
    }

    private static long zOf(String v) {
        try {
            return Long.parseLong(v == null ? "0" : v.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private record Edit(int start, int end, String text) {
    }

    private static String apply(String text, List<Edit> edits) {
        List<Edit> es = new ArrayList<>(edits);
        es.sort(Comparator.comparingInt((Edit e) -> e.start).reversed());
        String out = text;
        for (Edit e : es) out = out.substring(0, e.start) + e.text + out.substring(e.end);
        return out;
    }

    private Map<String, Object> write(Path p, String text, String out, String what) throws Exception {
        if (out.equals(text)) throw new ApiError(400, tr("Нет изменений"));
        ServerXml.validate(out, rel(p));
        return history.write(p, "server", "edit", what, f -> Files.writeString(f, out));
    }

    private static Map<String, Object> result(List<Map<String, Object>> history, int changed) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("changed", changed);
        r.put("history", history);
        r.put("next", List.of(tr("Зоны читаются при старте гейм-сервера — перезапустите его, чтобы правка заработала.")));
        return r;
    }

    private static String indentOf(String text, NpcEditor.El first, String fallback) {
        int ls = text.lastIndexOf('\n', first.start - 1) + 1;
        String ws = text.substring(ls, first.start);
        return ws.isBlank() ? ws : fallback;
    }

    private static String eol(String text) {
        return text.contains("\r\n") ? "\r\n" : "\n";
    }

    /** Edits of one zone → text replacements. */
    @SuppressWarnings("unchecked")
    private List<Edit> zoneEdits(String text, NpcEditor.El z, Map<String, Object> body, boolean nodesAllowed) {
        List<Edit> edits = new ArrayList<>();
        Map<String, String> a = attrs(text, z);
        String shape = a.getOrDefault("shape", "");
        String eol = eol(text);
        // attributes
        if (body.get("set") instanceof Map<?, ?> sm && !sm.isEmpty()) {
            Map<String, String> set = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : sm.entrySet()) {
                String k = String.valueOf(e.getKey());
                if (!NUMERIC_ATTRS.contains(k)) throw new ApiError(400, tr("Атрибут {0} править нельзя (имя, тип и форма заданы скриптами и сервером)", k));
                set.put(k, num(e.getValue(), k, k.equals("rad") ? 1 : -32768, 32767 * 8L));
            }
            if (set.containsKey("rad") && !shape.equals("Cylinder")) throw new ApiError(400, tr("Радиус бывает только у цилиндра (Cylinder)"));
            if (set.containsKey("minZ") || set.containsKey("maxZ")) {
                long lo = zOf(set.getOrDefault("minZ", a.get("minZ"))), hi = zOf(set.getOrDefault("maxZ", a.get("maxZ")));
                if (lo > hi) throw new ApiError(400, tr("Зона «{0}»: minZ ({1}) больше maxZ ({2})", a.getOrDefault("name", ""), lo, hi));
            }
            String open = text.substring(z.start, z.openEnd);
            String no = newOpen(open, set);
            if (!no.equals(open)) edits.add(new Edit(z.start, z.openEnd, no));
        }
        // parameters: stats {name: value | null}
        if (body.get("stats") instanceof Map<?, ?> st && !st.isEmpty()) {
            List<NpcEditor.El> stats = z.kids.stream().filter(c -> c.name.equals("stat")).toList();
            List<String> toAdd = new ArrayList<>();
            for (Map.Entry<?, ?> e : st.entrySet()) {
                String name = clean(String.valueOf(e.getKey()), tr("Имя параметра"));
                if (name.isEmpty()) throw new ApiError(400, tr("Имя параметра пустое"));
                NpcEditor.El cur = null;
                for (NpcEditor.El s : stats) {
                    if (!name.equals(attrs(text, s).get("name"))) continue;
                    if (cur != null) throw new ApiError(400, tr("Параметр «{0}» указан в зоне «{1}» несколько раз — правьте его в файле вручную", name, a.getOrDefault("name", "")));
                    cur = s;
                }
                if (e.getValue() == null) {
                    if (cur == null) continue;
                    int ls = text.lastIndexOf('\n', cur.start - 1) + 1;
                    int s0 = text.substring(ls, cur.start).isBlank() ? ls : cur.start;
                    int nl = text.indexOf('\n', cur.end);
                    int e0 = nl >= 0 && text.substring(cur.end, nl).isBlank() ? nl + 1 : cur.end;
                    edits.add(new Edit(s0, e0, ""));
                } else {
                    String val = clean(String.valueOf(e.getValue()), tr("Значение «{0}»", name));
                    if (cur != null) {
                        String open = text.substring(cur.start, cur.openEnd);
                        String no = newOpen(open, Map.of("val", val));
                        if (!no.equals(open)) edits.add(new Edit(cur.start, cur.openEnd, no));
                    } else {
                        toAdd.add("<stat name=\"" + name + "\" val=\"" + val + "\" />");
                    }
                }
            }
            if (!toAdd.isEmpty()) {
                int at;
                String indent;
                if (!stats.isEmpty()) {
                    NpcEditor.El last = stats.get(stats.size() - 1);
                    at = last.end;
                    indent = indentOf(text, last, "\t\t");
                } else {
                    at = z.openEnd;
                    indent = z.kids.isEmpty() ? "\t\t" : indentOf(text, z.kids.get(0), "\t\t");
                }
                StringBuilder sb = new StringBuilder();
                for (String s : toAdd) sb.append(eol).append(indent).append(s);
                edits.add(new Edit(at, at, sb.toString()));
            }
        }
        // vertices
        if (body.get("nodes") instanceof List<?> nl) {
            if (!nodesAllowed) throw new ApiError(400, tr("Вершины здесь править нельзя"));
            List<NpcEditor.El> nodes = z.kids.stream().filter(c -> c.name.equals("node")).toList();
            int minN = shape.equals("NPoly") ? 3 : shape.equals("Cuboid") ? 2 : 1;
            int maxN = shape.equals("NPoly") ? 200 : shape.equals("Cuboid") ? 2 : 1;
            if (nl.size() < minN || nl.size() > maxN)
                throw new ApiError(400, tr("У формы {0} вершин {1} (сейчас {2})", shape, minN == maxN ? tr("ровно {0}", minN) : tr("от {0} до {1}", minN, maxN), nl.size()));
            if (nodes.isEmpty()) throw new ApiError(400, tr("В зоне нет вершин — правка невозможна"));
            NpcEditor.El first = nodes.get(0), last = nodes.get(nodes.size() - 1);
            // the vertices must form one run: only whitespace between them, otherwise we would delete foreign content
            for (int i = 0; i + 1 < nodes.size(); i++)
                if (!text.substring(nodes.get(i).end, nodes.get(i + 1).start).isBlank())
                    throw new ApiError(400, tr("Между вершинами есть комментарии или другие теги — вершины этой зоны правьте в файле вручную"));
            String indent = indentOf(text, first, "\t\t");
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < nl.size(); i++) {
                if (!(nl.get(i) instanceof List<?> xy) || xy.size() != 2) throw new ApiError(400, tr("Вершина: пара [X, Y]"));
                if (i > 0) sb.append(eol).append(indent);
                sb.append("<node X=\"").append(num(xy.get(0), "X", -2_000_000, 2_000_000)).append("\" Y=\"").append(num(xy.get(1), "Y", -2_000_000, 2_000_000)).append("\" />");
            }
            edits.add(new Edit(first.start, last.end, sb.toString()));
        }
        return edits;
    }

    /** body: {file, ord, name, set?: {minZ,maxZ,rad}, stats?: {name: value|null}, nodes?: [[x,y]…]} — one zone. */
    public synchronized Map<String, Object> edit(Map<String, Object> body) throws Exception {
        String file = String.valueOf(body.get("file"));
        int ord = (int) Double.parseDouble(String.valueOf(body.get("ord")));
        Path p = zoneFile(file);
        String text = Files.readString(p);
        List<NpcEditor.El> zs = zonesOf(root(text));
        if (ord < 0 || ord >= zs.size()) throw new ApiError(409, tr("Зона не найдена — обновите таблицу"));
        NpcEditor.El z = zs.get(ord);
        String name = attrs(text, z).getOrDefault("name", "");
        if (!name.equals(String.valueOf(body.get("name")))) throw new ApiError(409, tr("Это уже другая зона (файл менялся) — обновите таблицу"));
        List<Edit> edits = zoneEdits(text, z, body, true);
        if (edits.isEmpty()) throw new ApiError(400, tr("Нет изменений"));
        List<String> what = new ArrayList<>();
        if (body.get("set") instanceof Map<?, ?> m) m.keySet().forEach(k -> what.add(String.valueOf(k)));
        if (body.get("stats") instanceof Map<?, ?> m) m.keySet().forEach(k -> what.add(String.valueOf(k)));
        if (body.get("nodes") != null) what.add(tr("вершины"));
        String out = apply(text, edits);
        return result(List.of(write(p, text, out, tr("Зоны: «{0}» — {1} ({2})", name, String.join(", ", what), file))), 1);
    }

    /**
     * body: {filter | entries:[{file,ord,name}], op: setStat | mulStat | setZ, stat, value, addMissing, dryRun}.
     * setStat: sets the parameter (only in zones that have it, with addMissing — adds it to the others);
     * mulStat: multiplies a numeric parameter; setZ: minZ/maxZ (stat = "minZ" | "maxZ").
     */
    @SuppressWarnings("unchecked")
    public synchronized Map<String, Object> bulk(Map<String, Object> body) throws Exception {
        String op = String.valueOf(body.get("op"));
        if (!List.of("setStat", "mulStat", "setZ").contains(op)) throw new ApiError(400, "op: setStat | mulStat | setZ");
        String stat = clean(String.valueOf(body.getOrDefault("stat", "")), tr("Параметр"));
        if (stat.isEmpty()) throw new ApiError(400, tr("Нужен параметр"));
        if (op.equals("setZ") && !stat.equals("minZ") && !stat.equals("maxZ")) throw new ApiError(400, tr("setZ: minZ или maxZ"));
        boolean addMissing = Boolean.TRUE.equals(body.get("addMissing"));
        String raw = String.valueOf(body.get("value")).trim();
        double mul = 0;
        String value = null;
        if (op.equals("mulStat")) {
            try {
                mul = Double.parseDouble(raw.replace(',', '.'));
            } catch (NumberFormatException e) {
                throw new ApiError(400, tr("Множитель: нужно число"));
            }
            if (mul <= 0 || mul > 1000) throw new ApiError(400, tr("Множитель: от 0 (не включая) до 1000"));
        } else if (op.equals("setZ")) {
            value = num(raw, stat, -32768, 32767);
        } else {
            value = clean(raw, tr("Значение"));
        }
        List<Zone> sel = new ArrayList<>();
        if (body.get("entries") instanceof List<?> l) {
            load();
            if (l.size() > MAX_ZONES_PER_CALL) throw new ApiError(400, tr("Слишком много зон за раз"));
            java.util.Set<String> keys = new java.util.HashSet<>();
            for (Object o : l) if (o instanceof Map<?, ?> m) keys.add(m.get("file") + "#" + m.get("ord") + "#" + m.get("name"));
            for (Zone z : cache) if (keys.contains(z.file + "#" + z.ord + "#" + z.name())) sel.add(z);
        } else if (body.get("filter") instanceof Map<?, ?> f) {
            sel = filter((Map<String, Object>) f);
        } else {
            throw new ApiError(400, tr("Нужен filter или entries"));
        }
        Map<String, List<Zone>> perFile = new LinkedHashMap<>();
        Map<String, Map<Integer, Map<String, Object>>> bodies = new LinkedHashMap<>();
        List<Object> examples = new ArrayList<>();
        int skipped = 0, unchanged = 0, changed = 0;
        for (Zone z : sel) {
            String cur = op.equals("setZ") ? z.attrs.get(stat) : z.stats.get(stat);
            String nv;
            if (op.equals("mulStat")) {
                if (cur == null) {
                    skipped++;
                    continue;
                }
                double d;
                try {
                    d = Double.parseDouble(cur.trim());
                } catch (NumberFormatException e) {
                    skipped++;
                    continue;
                }
                double r = d * mul;
                nv = r == Math.rint(r) ? String.valueOf((long) r) : String.valueOf(Math.round(r * 1000) / 1000.0);
            } else {
                if (cur == null && !addMissing && !op.equals("setZ")) {
                    skipped++;
                    continue;
                }
                nv = value;
            }
            if (nv.equals(cur)) {
                unchanged++;
                continue;
            }
            changed++;
            perFile.computeIfAbsent(z.file, k -> new ArrayList<>()).add(z);
            Map<String, Object> b = new LinkedHashMap<>();
            if (op.equals("setZ")) b.put("set", Map.of(stat, nv));
            else b.put("stats", Map.of(stat, nv));
            bodies.computeIfAbsent(z.file, k -> new LinkedHashMap<>()).put(z.ord, b);
            if (examples.size() < 12) {
                Map<String, Object> ex = new LinkedHashMap<>();
                ex.put("file", z.file);
                ex.put("name", z.name());
                ex.put("from", cur == null ? "" : cur);
                ex.put("to", nv);
                examples.add(ex);
            }
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("matched", sel.size());
        r.put("changed", changed);
        r.put("unchanged", unchanged);
        r.put("skipped", skipped);
        r.put("files", perFile.size());
        r.put("examples", examples);
        if (Boolean.TRUE.equals(body.get("dryRun")) || changed == 0) {
            r.put("applied", false);
            return r;
        }
        if (perFile.size() > 100) throw new ApiError(400, tr("Слишком много файлов за раз ({0})", perFile.size()));
        // check every file first: a stale table stops the whole operation
        Map<String, String> texts = new LinkedHashMap<>();
        for (Map.Entry<String, List<Zone>> e : perFile.entrySet()) {
            String text = Files.readString(zoneFile(e.getKey()));
            List<NpcEditor.El> zs = zonesOf(root(text));
            for (Zone z : e.getValue())
                if (z.ord >= zs.size() || !z.name().equals(attrs(text, zs.get(z.ord)).get("name")))
                    throw new ApiError(409, tr("{0}: файл изменился после загрузки таблицы — обновите её. Ничего не записано", e.getKey()));
            texts.put(e.getKey(), text);
        }
        String label = switch (op) {
            case "mulStat" -> stat + " ×" + trim(mul);
            case "setZ" -> stat + " = " + value;
            default -> stat + " = " + value;
        };
        // build and validate every file before the first one is written: a refusal leaves all of them untouched
        Map<String, String> outs = new LinkedHashMap<>();
        for (Map.Entry<String, List<Zone>> e : perFile.entrySet()) {
            String text = texts.get(e.getKey());
            List<NpcEditor.El> zs = zonesOf(root(text));
            List<Edit> edits = new ArrayList<>();
            for (Zone z : e.getValue()) edits.addAll(zoneEdits(text, zs.get(z.ord), bodies.get(e.getKey()).get(z.ord), false));
            String out = apply(text, edits);
            ServerXml.validate(out, e.getKey());
            outs.put(e.getKey(), out);
        }
        List<Map<String, Object>> hist = new ArrayList<>();
        for (Map.Entry<String, String> e : outs.entrySet())
            hist.add(write(zoneFile(e.getKey()), texts.get(e.getKey()), e.getValue(), tr("Зоны: {0}, зон {1} ({2})", label, perFile.get(e.getKey()).size(), e.getKey())));
        r.put("applied", true);
        r.put("history", hist);
        r.put("next", List.of(tr("Зоны читаются при старте гейм-сервера — перезапустите его, чтобы правки заработали.")));
        return r;
    }

    private static String trim(double v) {
        return v == Math.floor(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    /** body: {file, ord, name} → the zone removed together with its comment line above if that comment is its own. */
    public synchronized Map<String, Object> delete(Map<String, Object> body) throws Exception {
        String file = String.valueOf(body.get("file"));
        int ord = (int) Double.parseDouble(String.valueOf(body.get("ord")));
        Path p = zoneFile(file);
        String text = Files.readString(p);
        List<NpcEditor.El> zs = zonesOf(root(text));
        if (ord < 0 || ord >= zs.size()) throw new ApiError(409, tr("Зона не найдена — обновите таблицу"));
        NpcEditor.El z = zs.get(ord);
        String name = attrs(text, z).getOrDefault("name", "");
        if (!name.equals(String.valueOf(body.get("name")))) throw new ApiError(409, tr("Это уже другая зона (файл менялся) — обновите таблицу"));
        int ls = text.lastIndexOf('\n', z.start - 1) + 1;
        int s = text.substring(ls, z.start).isBlank() ? ls : z.start;
        int nl = text.indexOf('\n', z.end);
        int e = nl >= 0 && text.substring(z.end, nl).isBlank() ? nl + 1 : z.end;
        String out = text.substring(0, s) + text.substring(e);
        return result(List.of(write(p, text, out, tr("Зоны: удалена «{0}» ({1})", name, file))), 1);
    }

    /**
     * body: {file, name, type, shape, minZ, maxZ, rad?, nodes: [[x,y]…], stats?: {name: value}} → new zone at the end of the file.
     * The type must already be used on the server (the server creates zones by type name).
     */
    public synchronized Map<String, Object> add(Map<String, Object> body) throws Exception {
        String file = String.valueOf(body.get("file"));
        Path p = zoneFile(file);
        load();
        String type = clean(String.valueOf(body.get("type")), tr("Тип"));
        if (cache.stream().noneMatch(z -> z.type().equals(type))) throw new ApiError(400, tr("Неизвестный тип зоны «{0}» — выберите из тех, что уже есть на сервере", type));
        String shape = String.valueOf(body.get("shape"));
        if (!SHAPES.contains(shape)) throw new ApiError(400, tr("Форма: Cuboid | NPoly | Cylinder"));
        String name = clean(String.valueOf(body.get("name")), tr("Имя"));
        if (name.isEmpty()) throw new ApiError(400, tr("Нужно имя зоны"));
        String minZ = num(body.get("minZ"), "minZ", -32768, 32767), maxZ = num(body.get("maxZ"), "maxZ", -32768, 32767);
        if (Long.parseLong(minZ) > Long.parseLong(maxZ)) throw new ApiError(400, tr("minZ больше maxZ"));
        if (!(body.get("nodes") instanceof List<?> nodes)) throw new ApiError(400, tr("Нужны вершины"));
        int need = shape.equals("NPoly") ? 3 : shape.equals("Cuboid") ? 2 : 1;
        if (nodes.size() < need || (!shape.equals("NPoly") && nodes.size() != need)) throw new ApiError(400, tr("Вершин для {0}: {1}", shape, shape.equals("NPoly") ? tr("не меньше 3") : tr("ровно {0}", need)));
        String text = Files.readString(p);
        NpcEditor.El root = root(text);
        String eol = eol(text);
        StringBuilder z = new StringBuilder();
        z.append("\t<zone name=\"").append(name).append("\" type=\"").append(type).append("\" shape=\"").append(shape).append("\" minZ=\"").append(minZ).append("\" maxZ=\"").append(maxZ).append('"');
        if (shape.equals("Cylinder")) z.append(" rad=\"").append(num(body.get("rad"), "rad", 1, 1_000_000)).append('"');
        z.append('>').append(eol);
        if (body.get("stats") instanceof Map<?, ?> sm)
            for (Map.Entry<?, ?> e : sm.entrySet()) z.append("\t\t<stat name=\"").append(clean(String.valueOf(e.getKey()), tr("Параметр"))).append("\" val=\"").append(clean(String.valueOf(e.getValue()), tr("Значение"))).append("\" />").append(eol);
        for (Object o : nodes) {
            if (!(o instanceof List<?> xy) || xy.size() != 2) throw new ApiError(400, tr("Вершина: пара [X, Y]"));
            z.append("\t\t<node X=\"").append(num(xy.get(0), "X", -2_000_000, 2_000_000)).append("\" Y=\"").append(num(xy.get(1), "Y", -2_000_000, 2_000_000)).append("\" />").append(eol);
        }
        z.append("\t</zone>").append(eol);
        int at = text.lastIndexOf('\n', root.closeStart - 1) + 1;
        if (!text.substring(at, root.closeStart).isBlank()) at = root.closeStart;
        String out = text.substring(0, at) + z + text.substring(at);
        return result(List.of(write(p, text, out, tr("Зоны: добавлена «{0}» ({1}, {2}) в {3}", name, type, shape, file))), 1);
    }

    /** body: {file, enabled} → {@code <list enabled="…">}: a disabled file loads no zones at all. */
    public synchronized Map<String, Object> toggle(Map<String, Object> body) throws Exception {
        String file = String.valueOf(body.get("file"));
        boolean on = Boolean.TRUE.equals(body.get("enabled"));
        Path p = zoneFile(file);
        String text = Files.readString(p);
        NpcEditor.El root = root(text);
        String open = text.substring(root.start, root.openEnd);
        String no = newOpen(open, Map.of("enabled", on ? "true" : "false"));
        String out = text.substring(0, root.start) + no + text.substring(root.openEnd);
        return result(List.of(write(p, text, out, tr("Зоны: файл {0} ({1})", on ? tr("включён") : tr("отключён"), file))), 1);
    }
}

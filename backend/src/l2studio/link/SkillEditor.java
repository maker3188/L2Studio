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
 * text-level edits of one {@code <skill>}: per-level tables ({@code <table name="#x">v1 v2 …</table>}),
 * simple leaf properties, the {@code levels} count (adding / removing levels) — plus a batch operation over
 * one table name across many skills. Everything outside the touched spots keeps its bytes.
 */
public final class SkillEditor {
    static final int MAX_VALUES = 1000, MAX_BATCH = 2000;
    private static final Pattern TOKEN = Pattern.compile("[^\\s<>&\"]+");
    private static final Pattern NUM = Pattern.compile("-?\\d+(\\.\\d+)?");
    private final SkillIndex skills;
    private final History history;

    public SkillEditor(SkillIndex skills, History history) {
        this.skills = skills;
        this.history = history;
    }

    private record Block(Path file, String rel, String text, NpcEditor.El root) {
    }

    private Block block(int id) throws Exception {
        String rel = skills.fileOf(id);
        if (rel == null) throw new ApiError(404, tr("Скилла {0} нет на сервере", id));
        Path file = skills.dataPath().resolve(rel);
        String text = Files.readString(file, StandardCharsets.UTF_8);
        Matcher m = Pattern.compile("<skill\\s+id=\"" + id + "\"[\\s>/]").matcher(text);
        if (!m.find()) throw new ApiError(404, tr("{0}: нет <skill id=\"{1}\">", rel, id));
        NpcEditor.El root = NpcEditor.tree(text, m.start(), text.length());
        if (root.self) throw new ApiError(400, tr("Скилл {0} записан одним тегом — нечего править", id));
        return new Block(file, rel, text, root);
    }

    private static String attr(String text, NpcEditor.El e, String name) {
        Matcher a = Pattern.compile("\\s" + Pattern.quote(name) + "\\s*=\\s*\"([^\"]*)\"").matcher(text);
        a.region(e.start, e.openEnd);
        return a.find() ? NpcEditor.unesc(a.group(1)) : null;
    }

    private static boolean hasAttrs(String text, NpcEditor.El e) {
        return text.substring(e.start, e.openEnd).contains("=");
    }

    private static String inner(String text, NpcEditor.El e) {
        return e.self ? "" : text.substring(e.openEnd, e.closeStart).trim();
    }

    private static int levelsOf(String text, NpcEditor.El root) {
        String v = attr(text, root, "toLevel"); // since 12.2026
        if (v == null) v = attr(text, root, "levels");
        try {
            return v == null ? 1 : Math.max(1, Integer.parseInt(v.trim()));
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    /**
     * Files since 12.2026 have no {@code <table>}: {@code <power><value level="1">10</value>…</power>}. Every element with one value
     * for each level 1..n (its enchant values aside) is shown and edited as the table "#power", of an effect as "#StatModify.amount".
     */
    private static Map<String, List<NpcEditor.El>> levelTables(String text, NpcEditor.El root, int levels) {
        Map<String, List<NpcEditor.El>> out = new LinkedHashMap<>();
        for (NpcEditor.El k : root.kids) {
            if (!k.name.equals("effects")) {
                addTable(text, k, "#" + k.name, levels, out);
                continue;
            }
            Map<String, Integer> seen = new java.util.HashMap<>();
            for (NpcEditor.El ef : k.kids) {
                if (!ef.name.equals("effect") || attr(text, ef, "fromSubLevel") != null) continue;
                String name = String.valueOf(attr(text, ef, "name"));
                int n = seen.merge(name, 1, Integer::sum);
                for (NpcEditor.El p : ef.kids) addTable(text, p, "#" + name + (n > 1 ? n : "") + "." + p.name, levels, out);
            }
        }
        return out;
    }

    private static void addTable(String text, NpcEditor.El e, String name, int levels, Map<String, List<NpcEditor.El>> out) {
        List<NpcEditor.El> vals = new ArrayList<>();
        for (NpcEditor.El v : e.kids) {
            if (!v.name.equals("value") || v.self || !v.kids.isEmpty()) return;
            if (attr(text, v, "fromSubLevel") != null || attr(text, v, "subLevel") != null) continue;
            if (!String.valueOf(vals.size() + 1).equals(attr(text, v, "level")) || !TOKEN.matcher(inner(text, v)).matches()) return;
            vals.add(v);
        }
        if (!vals.isEmpty() && vals.size() == levels) out.putIfAbsent(name, vals);
    }

    // ------------------------------------------------------------ read

    public synchronized Map<String, Object> read(int id) throws Exception {
        Block b = block(id);
        int levels = levelsOf(b.text, b.root);
        List<Map<String, Object>> tables = new ArrayList<>(), props = new ArrayList<>();
        for (NpcEditor.El k : b.root.kids) {
            if (k.name.equals("table")) {
                String in = inner(b.text, k);
                List<String> vals = in.isEmpty() ? List.of() : List.of(in.split("\\s+"));
                Map<String, Object> t = new LinkedHashMap<>();
                t.put("name", attr(b.text, k, "name"));
                t.put("values", vals);
                t.put("perLevel", vals.size() == levels);
                t.put("numeric", vals.stream().allMatch(v -> NUM.matcher(v).matches()));
                tables.add(t);
            } else if (!k.self && k.kids.isEmpty() && !hasAttrs(b.text, k) && !k.name.equals("icon")) {
                Map<String, Object> p = new LinkedHashMap<>();
                p.put("tag", k.name);
                p.put("value", NpcEditor.unesc(inner(b.text, k)));
                props.add(p);
            }
        }
        for (Map.Entry<String, List<NpcEditor.El>> e : levelTables(b.text, b.root, levels).entrySet()) {
            List<String> vals = e.getValue().stream().map(v -> inner(b.text, v)).toList();
            Map<String, Object> t = new LinkedHashMap<>();
            t.put("name", e.getKey());
            t.put("values", vals);
            t.put("perLevel", true);
            t.put("numeric", vals.stream().allMatch(v -> NUM.matcher(v).matches()));
            tables.add(t);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("name", attr(b.text, b.root, "name"));
        m.put("file", b.rel);
        m.put("levels", levels);
        m.put("tables", tables);
        m.put("props", props);
        return m;
    }

    // ------------------------------------------------------------ write

    private static List<String> tokens(Object o, String what) {
        if (!(o instanceof List<?> l)) throw new ApiError(400, tr("{0}: ожидается список значений", what));
        if (l.isEmpty()) throw new ApiError(400, tr("{0}: пустая таблица", what));
        if (l.size() > MAX_VALUES) throw new ApiError(400, tr("{0}: больше {1} значений", what, MAX_VALUES));
        List<String> out = new ArrayList<>();
        for (Object v : l) {
            String s = String.valueOf(v).trim();
            if (!TOKEN.matcher(s).matches()) throw new ApiError(400, tr("{0}: плохое значение «{1}»", what, s));
            out.add(s);
        }
        return out;
    }

    /**
     * body: { tables?: {"#name": [v…]}, props?: {tag: value}, levels?: n }.
     * Changing {@code levels} requires every per-level table (length = old levels) to be sent with the new length.
     */
    public synchronized Map<String, Object> update(int id, Map<String, Object> body) throws Exception {
        Block b = block(id);
        String text = b.text;
        int oldLevels = levelsOf(text, b.root);
        int newLevels = oldLevels;
        if (body.get("levels") != null) {
            String lv = String.valueOf(body.get("levels")).trim();
            if (!lv.matches("\\d{1,3}") || Integer.parseInt(lv) < 1) throw new ApiError(400, tr("Уровней: целое от 1 до 999"));
            newLevels = Integer.parseInt(lv);
        }
        Map<?, ?> tin = body.get("tables") instanceof Map<?, ?> m ? m : Map.of();
        Map<?, ?> pin = body.get("props") instanceof Map<?, ?> m ? m : Map.of();

        List<Object[]> edits = new ArrayList<>();
        List<String> what = new ArrayList<>();
        java.util.Set<String> seenTables = new java.util.HashSet<>();
        List<String> mustExtend = new ArrayList<>();
        for (NpcEditor.El k : b.root.kids) {
            if (!k.name.equals("table")) continue;
            String name = attr(text, k, "name");
            String in = inner(text, k);
            int len = in.isEmpty() ? 0 : in.split("\\s+").length;
            if (name != null && tin.containsKey(name)) {
                seenTables.add(name);
                List<String> vals = tokens(tin.get(name), name);
                if (len == oldLevels && vals.size() != newLevels)
                    throw new ApiError(400, tr("{0}: значений {1}, а уровней {2}", name, vals.size(), newLevels));
                String joined = String.join(" ", vals);
                if (k.self) throw new ApiError(400, tr("{0}: таблица записана одним тегом", name));
                if (!joined.equals(in)) {
                    String raw = text.substring(k.openEnd, k.closeStart);
                    int lead = raw.length() - raw.stripLeading().length(), trail = raw.length() - raw.stripTrailing().length();
                    edits.add(new Object[]{k.openEnd + lead, k.closeStart - trail, joined});
                    what.add(name);
                }
            } else if (newLevels != oldLevels && len == oldLevels) {
                mustExtend.add(name);
            }
        }
        if (newLevels != oldLevels && attr(text, b.root, "toLevel") != null)
            throw new ApiError(400, tr("В этой сборке значения скилла записаны по уровням (<value level>): число уровней меняйте в файле вручную"));
        for (Map.Entry<String, List<NpcEditor.El>> e : levelTables(text, b.root, oldLevels).entrySet()) {
            if (!tin.containsKey(e.getKey()) || !seenTables.add(e.getKey())) continue;
            List<String> vals = tokens(tin.get(e.getKey()), e.getKey());
            if (vals.size() != oldLevels) throw new ApiError(400, tr("{0}: значений {1}, а уровней {2}", e.getKey(), vals.size(), oldLevels));
            boolean any = false;
            for (int i = 0; i < vals.size(); i++) {
                NpcEditor.El v = e.getValue().get(i);
                if (vals.get(i).equals(inner(text, v))) continue;
                String raw = text.substring(v.openEnd, v.closeStart);
                int lead = raw.length() - raw.stripLeading().length(), trail = raw.length() - raw.stripTrailing().length();
                edits.add(new Object[]{v.openEnd + lead, v.closeStart - trail, vals.get(i)});
                any = true;
            }
            if (any) what.add(e.getKey());
        }
        if (!mustExtend.isEmpty())
            throw new ApiError(400, tr("Уровней станет {0} — пришлите и эти таблицы с новой длиной: {1}", newLevels, String.join(", ", mustExtend)));
        for (Object key : tin.keySet())
            if (!seenTables.contains(String.valueOf(key))) throw new ApiError(400, tr("Нет таблицы {0} у скилла {1}", key, id));

        for (Map.Entry<?, ?> en : pin.entrySet()) {
            String tag = String.valueOf(en.getKey());
            String val = String.valueOf(en.getValue()).trim();
            if (val.isEmpty() || val.contains("\n") || val.contains("\r")) throw new ApiError(400, tr("{0}: пустое значение или перевод строки", tag));
            NpcEditor.El hit = null;
            for (NpcEditor.El k : b.root.kids)
                if (k.name.equals(tag) && !k.self && k.kids.isEmpty() && !hasAttrs(text, k)) {
                    if (hit != null) throw new ApiError(400, tr("{0}: таких полей несколько — правьте файл вручную", tag));
                    hit = k;
                }
            if (hit == null) throw new ApiError(400, tr("Нет простого поля <{0}> у скилла {1}", tag, id));
            if (val.startsWith("#") && !tableNames(text, b.root).contains(val)) throw new ApiError(400, tr("{0}: нет таблицы {1}", tag, val));
            String raw = text.substring(hit.openEnd, hit.closeStart);
            if (raw.trim().equals(ServerXml.esc(val))) continue;
            int lead = raw.length() - raw.stripLeading().length(), trail = raw.length() - raw.stripTrailing().length();
            edits.add(new Object[]{hit.openEnd + lead, hit.closeStart - trail, ServerXml.esc(val)});
            what.add(tag);
        }

        if (newLevels != oldLevels) {
            Matcher a = Pattern.compile("(\\slevels\\s*=\\s*\")([^\"]*)(\")").matcher(text);
            a.region(b.root.start, b.root.openEnd);
            if (!a.find()) throw new ApiError(400, tr("У скилла нет атрибута levels — добавьте его вручную"));
            edits.add(new Object[]{a.start(2), a.end(2), String.valueOf(newLevels)});
            what.add("levels " + oldLevels + "→" + newLevels);
        }
        if (edits.isEmpty()) throw new ApiError(400, tr("Нет изменений"));
        edits.sort((x, y) -> Integer.compare((Integer) y[0], (Integer) x[0]));
        for (Object[] ed : edits) text = text.substring(0, (Integer) ed[0]) + ed[2] + text.substring((Integer) ed[1]);

        ServerXml.validate(text, b.rel);
        final String out = text;
        String label = what.size() > 4 ? what.subList(0, 4) + " …" : what.toString();
        Map<String, Object> h = history.write(b.file, "server", "edit", tr("Скилл {0}: {1} ({2})", id, label, b.rel),
                f -> Files.writeString(f, out, StandardCharsets.UTF_8));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", id);
        r.put("history", h);
        List<String> next = new ArrayList<>();
        next.add(tr("Сервер: «Применить в игре» → Скиллы (как //reload skill); у игроков, уже имеющих скилл, значения обновятся сразу, а длинные эффекты — после переналожения"));
        if (newLevels > oldLevels)
            next.add(tr("Новые уровни сами не выучатся: добавьте их в дерево класса (stats/players/skillTrees) и проверьте, что у клиента есть строки для них (иначе нет имени/иконки)"));
        r.put("next", next);
        return r;
    }

    static final String CUSTOM_FILE = "stats/skills/custom/studio-skills.xml";

    /**
     * «Create based on»: copies the whole {@code <skill>} block of {@code srcId} under a free id and a new name into
     * stats/skills/custom/studio-skills.xml (loaded when CustomSkillsLoad = True). body: { newId, name }.
     */
    public synchronized Map<String, Object> copy(int srcId, Map<String, Object> body) throws Exception {
        Block b = block(srcId);
        String nid = String.valueOf(body.getOrDefault("newId", "")).trim();
        if (!nid.matches("\\d{1,7}") || Integer.parseInt(nid) < 1) throw new ApiError(400, tr("Новый id: целое от 1 до 9999999"));
        int newId = Integer.parseInt(nid);
        if (skills.fileOf(newId) != null) throw new ApiError(400, tr("Скилл {0} уже есть на сервере ({1})", newId, skills.fileOf(newId)));
        String name = String.valueOf(body.getOrDefault("name", "")).trim();
        if (name.isEmpty() || name.length() > 100 || name.contains("\n")) throw new ApiError(400, tr("Имя: от 1 до 100 символов, одной строкой"));

        int ls = b.text.lastIndexOf('\n', b.root.start - 1) + 1;
        String indent = b.text.substring(ls, b.root.start).isBlank() ? b.text.substring(ls, b.root.start) : "\t";
        String block = b.text.substring(b.root.start, b.root.end);
        String open = block.substring(0, b.root.openEnd - b.root.start);
        String open2 = open.replaceFirst("(\\sid\\s*=\\s*\")\\d+(\")", "$1" + newId + "$2");
        Matcher nm = Pattern.compile("(\\sname\\s*=\\s*\")[^\"]*(\")").matcher(open2);
        open2 = nm.find() ? open2.substring(0, nm.start()) + nm.group(1) + ServerXml.esc(name) + nm.group(2) + open2.substring(nm.end())
                : open2.replaceFirst("(\\sid\\s*=\\s*\"\\d+\")", "$1 name=\"" + Matcher.quoteReplacement(ServerXml.esc(name)) + "\"");
        String copy = open2 + block.substring(open.length());

        Path file = skills.dataPath().resolve(CUSTOM_FILE);
        boolean fresh = !Files.exists(file);
        if (fresh) {
            Files.createDirectories(file.getParent());
            Files.writeString(file, "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" + nl0(b.text)
                    + "<list xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" xsi:noNamespaceSchemaLocation=\"../../../xsd/skills.xsd\">" + nl0(b.text)
                    + "</list>" + nl0(b.text), StandardCharsets.UTF_8);
        }
        String cur = Files.readString(file, StandardCharsets.UTF_8);
        int close = cur.lastIndexOf("</list>");
        if (close < 0) throw new ApiError(500, tr("{0}: нет </list>", CUSTOM_FILE));
        int at = cur.lastIndexOf('\n', close - 1) + 1;
        if (!cur.substring(at, close).isBlank()) at = close;
        String eol = cur.contains("\r\n") ? "\r\n" : "\n";
        String out = cur.substring(0, at) + indent + "<!-- " + tr("studio: копия скилла {0} ({1})", srcId, b.rel) + " -->" + eol
                + indent + copy.replace("\r\n", "\n").replace("\n", eol) + eol + cur.substring(at);
        ServerXml.validate(out, CUSTOM_FILE);
        Map<String, Object> h = history.write(file, "server", "create", tr("Скилл {0} «{1}» на основе {2} ({3})", newId, name, srcId, CUSTOM_FILE),
                f -> Files.writeString(f, out, StandardCharsets.UTF_8));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", newId);
        r.put("file", CUSTOM_FILE);
        r.put("history", h);
        List<String> next = new ArrayList<>();
        if (!customLoadOn()) next.add(tr("ВНИМАНИЕ: в config/General.ini CustomSkillsLoad не True — сервер не прочитает папку custom"));
        next.add(tr("Сервер: «Применить в игре» → Скиллы (как //reload skill)"));
        next.add(tr("Клиент: у нового id нет строк в skillname-e.dat / skillgrp.dat — в игре не будет имени и иконки. Добавьте строки (раздел «Данные») или используйте id, который клиент уже знает"));
        next.add(tr("Чтобы скилл изучался — добавьте его в дерево класса (stats/players/skillTrees) или выдайте предметом/NPC"));
        r.put("next", next);
        return r;
    }

    private static String nl0(String sample) {
        return sample.contains("\r\n") ? "\r\n" : "\n";
    }

    private boolean customLoadOn() {
        try {
            Path ini = skills.dataPath().getParent().resolve("config").resolve("General.ini");
            Matcher m = Pattern.compile("(?m)^\\s*CustomSkillsLoad\\s*=\\s*(\\S+)").matcher(Files.readString(ini, StandardCharsets.UTF_8));
            return m.find() && m.group(1).equalsIgnoreCase("true");
        } catch (Exception e) {
            return false;
        }
    }

    /** Lowest free id ≥ from (no server skill with it). */
    public Map<String, Object> freeId(int from) throws Exception {
        java.util.Set<Integer> used = new java.util.HashSet<>();
        for (Map<String, Object> s : skills.serverSkills()) used.add((Integer) s.get("id"));
        int id = Math.max(1, from);
        while (used.contains(id)) id++;
        return Map.of("id", id);
    }

    private static java.util.Set<String> tableNames(String text, NpcEditor.El root) {
        java.util.Set<String> s = new java.util.HashSet<>();
        for (NpcEditor.El k : root.kids) if (k.name.equals("table")) s.add(attr(text, k, "name"));
        return s;
    }

    // ------------------------------------------------------------ batch

    /** Applies op to values[from-1 .. to-1]; integer tables stay integers. Non-numeric values are left alone. */
    static List<String> transform(List<String> vals, String op, double v, int from, int to) {
        boolean ints = vals.stream().allMatch(x -> x.matches("-?\\d+"));
        List<String> out = new ArrayList<>(vals);
        for (int i = Math.max(1, from); i <= Math.min(vals.size(), to); i++) {
            String s = vals.get(i - 1);
            if (!NUM.matcher(s).matches()) continue;
            double x = Double.parseDouble(s);
            double y = switch (op) {
                case "scale" -> x * v;
                case "add" -> x + v;
                case "set" -> v;
                default -> throw new ApiError(400, tr("Операция: scale / add / set"));
            };
            out.set(i - 1, ints ? String.valueOf(Math.round(y)) : DropBulk.fmt(y));
        }
        return out;
    }

    /**
     * body: { table:"#power", op:"scale|add|set", value, from?, to?, select:{ids?[], q?, all?}, apply? }.
     * Changes one table in every selected skill that has it; preview first.
     */
    public Map<String, Object> batch(Map<String, Object> body) throws Exception {
        String table = String.valueOf(body.getOrDefault("table", "")).trim();
        if (!table.matches("#[\\w.]+")) throw new ApiError(400, tr("Таблица: имя вида #power"));
        String op = String.valueOf(body.get("op"));
        if (!java.util.Set.of("scale", "add", "set").contains(op)) throw new ApiError(400, tr("Операция: scale / add / set"));
        double value;
        try {
            value = Double.parseDouble(String.valueOf(body.get("value")).trim().replace(',', '.'));
        } catch (Exception e) {
            throw new ApiError(400, tr("Значение: ожидается число"));
        }
        if (op.equals("scale") && (value <= 0 || value > 100)) throw new ApiError(400, tr("Множитель: от 0 (не вкл.) до 100"));
        int from = body.get("from") == null ? 1 : (int) Double.parseDouble(String.valueOf(body.get("from")));
        int to = body.get("to") == null ? Integer.MAX_VALUE : (int) Double.parseDouble(String.valueOf(body.get("to")));
        if (from < 1 || to < from) throw new ApiError(400, tr("Уровни: от ≥ 1, до ≥ от"));
        boolean apply = Boolean.TRUE.equals(body.get("apply"));

        Map<?, ?> sel = body.get("select") instanceof Map<?, ?> m ? m : Map.of();
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        if (sel.get("ids") instanceof List<?> l) for (Object o : l) ids.add((int) Double.parseDouble(String.valueOf(o)));
        String q = sel.get("q") == null ? "" : String.valueOf(sel.get("q")).trim().toLowerCase();
        boolean all = Boolean.TRUE.equals(sel.get("all"));
        if (ids.isEmpty() && q.isEmpty() && !all) throw new ApiError(400, tr("Не выбраны скиллы: ids, часть имени или all:true"));

        List<Map<String, Object>> picked = new ArrayList<>();
        for (Map<String, Object> s : skills.serverSkills()) {
            int id = (Integer) s.get("id");
            if (!((java.util.Set<?>) s.get("tables")).contains(table)) continue;
            if (!ids.isEmpty() && !ids.contains(id)) continue;
            if (!q.isEmpty() && !String.valueOf(s.get("name")).toLowerCase().contains(q) && !String.valueOf(id).equals(q)) continue;
            picked.add(s);
        }
        if (apply && picked.size() > MAX_BATCH) throw new ApiError(400, tr("Выбрано {0} скиллов — за раз не больше {1}", picked.size(), MAX_BATCH));

        List<Map<String, Object>> rows = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        int changed = 0, written = 0, failed = 0;
        for (Map<String, Object> s : picked) {
            int id = (Integer) s.get("id");
            Map<String, Object> cur;
            try {
                cur = read(id);
            } catch (ApiError e) {
                if (errors.size() < 20) errors.add(id + ": " + e.getMessage());
                continue;
            }
            List<String> before = null;
            for (Object t : (List<?>) cur.get("tables"))
                if (t instanceof Map<?, ?> tm && table.equals(tm.get("name"))) before = ((List<?>) tm.get("values")).stream().map(String::valueOf).toList();
            if (before == null || before.isEmpty()) continue;
            List<String> after = transform(before, op, value, from, to);
            if (after.equals(before)) continue;
            changed++;
            if (rows.size() < 300) {
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("id", id);
                r.put("name", s.get("name"));
                r.put("levels", s.get("levels"));
                r.put("before", before);
                r.put("after", after);
                rows.add(r);
            }
            if (apply) {
                try {
                    update(id, Map.of("tables", Map.of(table, after)));
                    written++;
                } catch (ApiError e) {
                    failed++;
                    if (errors.size() < 20) errors.add(id + ": " + e.getMessage());
                }
            }
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("matched", picked.size());
        res.put("changed", changed);
        res.put("applied", apply);
        res.put("written", written);
        res.put("failed", failed);
        res.put("rows", rows);
        res.put("errors", errors);
        if (apply && written > 0)
            res.put("next", List.of(tr("Сервер: «Применить в игре» → Скиллы (как //reload skill)"),
                    tr("Откат: раздел «Журнал», по одной записи на каждый скилл")));
        return res;
    }
}

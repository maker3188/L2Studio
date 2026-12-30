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
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Spawn table over data/spawns/*.xml: every {@code <npc>} entry of every spawn block as one row (count, respawn, …),
 * single and bulk edits, add an NPC to an existing block, delete an entry. Text-level edits: only the touched tag
 * changes, comments, order, indentation and line endings of the rest of the file stay as they are.
 * The map (WorldMap) edits points and territory shapes; this is the table side of the same files.
 */
public final class SpawnStudio {
    private static final Pattern ATTR = Pattern.compile("([\\w.:-]+)\\s*=\\s*\"([^\"]*)\"");
    private static final List<String> FIELDS = List.of("count", "respawnDelay", "respawnRandom", "chaseRange");
    private static final int MAX_ENTRIES_PER_CALL = 5000;

    private final Path data;
    private final NpcIndex npcs;
    private final History history;

    private String cacheKey;
    private List<Entry> cache = List.of();
    private List<String> cacheIssues = List.of();

    public SpawnStudio(Path data, NpcIndex npcs, History history) {
        this.data = data;
        this.npcs = npcs;
        this.history = history;
    }

    record Entry(String file, int ord, int spawnOrd, String where, int id, String name, Map<String, String> attrs, boolean territory, boolean disabled) {
        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("file", file);
            m.put("ord", ord);
            m.put("spawnOrd", spawnOrd);
            m.put("where", where);
            m.put("id", id);
            m.put("name", name);
            m.put("count", attrs.getOrDefault("count", ""));
            m.put("respawnDelay", attrs.getOrDefault("respawnDelay", ""));
            m.put("respawnRandom", attrs.getOrDefault("respawnRandom", ""));
            m.put("chaseRange", attrs.getOrDefault("chaseRange", ""));
            m.put("x", attrs.getOrDefault("x", ""));
            m.put("y", attrs.getOrDefault("y", ""));
            m.put("z", attrs.getOrDefault("z", ""));
            m.put("period", attrs.getOrDefault("periodOfDay", ""));
            m.put("territory", territory);
            m.put("disabled", disabled);
            return m;
        }
    }

    // ------------------------------------------------------------------ reading

    private List<Path> files() throws IOException {
        Path d = data.resolve("spawns");
        if (!Files.isDirectory(d)) return List.of();
        try (Stream<Path> s = Files.walk(d)) {
            return s.filter(p -> Files.isRegularFile(p) && p.toString().toLowerCase(Locale.ROOT).endsWith(".xml")).sorted().toList();
        }
    }

    private String rel(Path p) {
        return data.relativize(p).toString().replace('\\', '/');
    }

    private Path spawnFile(String file) {
        if (file == null || !file.startsWith("spawns/") || file.contains("..") || file.contains("\\") || !file.endsWith(".xml")) throw new ApiError(400, tr("Файл: только spawns/*.xml"));
        Path p = data.resolve(file).normalize();
        if (!p.startsWith(data.resolve("spawns").normalize()) || !Files.isRegularFile(p)) throw new ApiError(404, tr("Нет файла {0}", file));
        return p;
    }

    private static Map<String, String> attrs(String text, NpcEditor.El e) {
        Map<String, String> m = new LinkedHashMap<>();
        Matcher a = ATTR.matcher(text);
        a.region(e.start, e.openEnd);
        // the element's own name is not an attribute; skip anything before the first space
        while (a.find()) m.put(a.group(1), NpcEditor.unesc(a.group(2)));
        return m;
    }

    private static NpcEditor.El root(String text) {
        int root = text.indexOf("<list");
        if (root < 0) throw new ApiError(500, tr("Нет <list>"));
        return NpcEditor.tree(text, root, text.length());
    }

    /** Every {@code <npc>} entry in document order (groups are entered), with the index of its {@code <spawn>}. */
    private static void collect(NpcEditor.El parent, int spawnOrd, List<NpcEditor.El> out, List<Integer> spawnOf) {
        for (NpcEditor.El c : parent.kids) {
            if (c.name.equals("npc")) {
                out.add(c);
                spawnOf.add(spawnOrd);
            } else if (c.name.equals("group")) {
                collect(c, spawnOrd, out, spawnOf);
            }
        }
    }

    private static List<NpcEditor.El> entriesOf(NpcEditor.El root, List<Integer> spawnOf) {
        List<NpcEditor.El> out = new ArrayList<>();
        int so = 0;
        for (NpcEditor.El s : root.kids) {
            if (!s.name.equals("spawn")) continue;
            collect(s, so++, out, spawnOf);
        }
        return out;
    }

    private synchronized void load() throws IOException {
        List<Path> fs = files();
        StringBuilder k = new StringBuilder().append(History.version);
        for (Path p : fs) k.append('|').append(Files.size(p)).append('_').append(Files.getLastModifiedTime(p).toMillis());
        if (k.toString().equals(cacheKey)) return;
        List<Entry> out = new ArrayList<>();
        List<String> issues = new ArrayList<>();
        Map<Integer, String> names = new java.util.HashMap<>();
        for (Path p : fs) {
            String rel = rel(p);
            try {
                String text = Files.readString(p);
                NpcEditor.El root = root(text);
                boolean listOff = "false".equalsIgnoreCase(attrs(text, root).get("enabled"));
                List<Integer> spawnOf = new ArrayList<>();
                List<NpcEditor.El> es = entriesOf(root, spawnOf);
                // territory/zone name of each spawn block
                List<NpcEditor.El> spawns = root.kids.stream().filter(s -> s.name.equals("spawn")).toList();
                for (int i = 0; i < es.size(); i++) {
                    NpcEditor.El e = es.get(i);
                    Map<String, String> a = SpawnFormat.read(attrs(text, e));
                    int id;
                    try {
                        id = Integer.parseInt(a.getOrDefault("id", "").trim());
                    } catch (NumberFormatException ex) {
                        continue;
                    }
                    NpcEditor.El sp = spawns.get(spawnOf.get(i));
                    Map<String, String> sa = attrs(text, sp);
                    String where = !sa.getOrDefault("name", "").isEmpty() ? sa.get("name") : sa.getOrDefault("zone", "");
                    boolean terr = !a.containsKey("x"); // area spawn (territory or named zone); a point has its own coordinates
                    String nm = names.computeIfAbsent(id, key -> {
                        try {
                            String n = npcs.npcName(key);
                            return n == null ? "" : n;
                        } catch (Exception ex) {
                            return "";
                        }
                    });
                    boolean off = listOff || "false".equalsIgnoreCase(sa.get("spawnByDefault"))
                            || (e.parent != null && e.parent.name.equals("group") && "false".equalsIgnoreCase(attrs(text, e.parent).get("spawnByDefault")));
                    out.add(new Entry(rel, i, spawnOf.get(i), where, id, nm, a, terr, off));
                }
            } catch (Exception ex) {
                issues.add(rel + ": " + ex.getMessage());
            }
        }
        cache = out;
        cacheIssues = issues;
        cacheKey = k.toString();
    }

    /** q: NPC id or part of name / block name / file; folder: spawns/<folder>/; kind: territory | point. */
    private List<Entry> filter(Map<String, Object> f) throws IOException {
        load();
        String q = f.get("q") instanceof String s ? s.trim().toLowerCase(Locale.ROOT) : "";
        String folder = f.get("folder") instanceof String s ? s.trim() : "";
        String kind = f.get("kind") instanceof String s ? s : "";
        boolean numeric = q.matches("\\d{1,9}");
        List<Entry> out = new ArrayList<>();
        for (Entry e : cache) {
            if (!folder.isEmpty() && !e.file.startsWith("spawns/" + folder + "/")) continue;
            if (kind.equals("territory") && !e.territory) continue;
            if (kind.equals("point") && e.territory) continue;
            if (kind.equals("disabled") && !e.disabled) continue;
            if (Boolean.TRUE.equals(f.get("noBoss")) && "true".equalsIgnoreCase(e.attrs.get("dbSave"))) continue; // raid bosses have their own section
            if (!q.isEmpty()) {
                if (numeric ? e.id != Integer.parseInt(q) : !(e.name.toLowerCase(Locale.ROOT).contains(q) || e.where.toLowerCase(Locale.ROOT).contains(q) || e.file.toLowerCase(Locale.ROOT).contains(q))) continue;
            }
            out.add(e);
        }
        return out;
    }

    public synchronized Map<String, Object> list(Map<String, Object> f, int offset, int limit) throws IOException {
        List<Entry> all = filter(f);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total", all.size());
        List<Object> rows = new ArrayList<>();
        int end = Math.min(all.size(), Math.max(0, offset) + Math.max(1, Math.min(limit, 500)));
        for (int i = Math.max(0, offset); i < end; i++) rows.add(all.get(i).toMap());
        m.put("rows", rows);
        TreeSet<String> folders = new TreeSet<>(Comparator.naturalOrder());
        for (Entry e : cache) {
            String[] p = e.file.split("/");
            if (p.length > 2) folders.add(p[1]);
        }
        m.put("folders", folders);
        m.put("all", cache.size());
        m.put("issues", cacheIssues);
        m.put("canToggle", !SpawnFormat.isNew(data)); // the new files have no <list enabled>
        return m;
    }

    // ------------------------------------------------------------------ editing

    record Change(int ord, int id, Map<String, String> set) {
    }

    private static String newOpen(String open, Map<String, String> set) {
        String o = open;
        for (Map.Entry<String, String> kv : set.entrySet()) {
            Matcher m = Pattern.compile("(\\s" + Pattern.quote(kv.getKey()) + "\\s*=\\s*\")[^\"]*(\")").matcher(o);
            if (kv.getValue() == null) {
                // remove the attribute with the space before it
                Matcher r = Pattern.compile("\\s+" + Pattern.quote(kv.getKey()) + "\\s*=\\s*\"[^\"]*\"").matcher(o);
                if (r.find()) o = o.substring(0, r.start()) + o.substring(r.end());
            } else if (m.find()) {
                o = o.substring(0, m.start()) + m.group(1) + kv.getValue() + m.group(2) + o.substring(m.end());
            } else {
                o = o.replaceFirst("(\\s*/?>)$", " " + kv.getKey() + "=\"" + kv.getValue() + "\"$1");
            }
        }
        return o;
    }

    private Map<String, Object> write(Path p, String text, String out, String what) throws Exception {
        if (out.equals(text)) throw new ApiError(400, tr("Нет изменений"));
        ServerXml.validate(out, rel(p));
        Map<String, Object> h = history.write(p, "server", "edit", what, f -> Files.writeString(f, out));
        return h;
    }

    /** Applies the changes of one file (checked against the NPC ids the client saw) and returns the journal entry. */
    private Map<String, Object> applyFile(String file, List<Change> changes, String what) throws Exception {
        Path p = spawnFile(file);
        String text = Files.readString(p);
        List<Integer> spawnOf = new ArrayList<>();
        List<NpcEditor.El> es = entriesOf(root(text), spawnOf);
        List<Change> sorted = new ArrayList<>(changes);
        sorted.sort(Comparator.comparingInt((Change c) -> c.ord).reversed());
        boolean isNew = SpawnFormat.isNew(data, text);
        String out = text;
        for (Change c : sorted) {
            if (c.ord < 0 || c.ord >= es.size()) throw new ApiError(409, tr("{0}: запись #{1} не найдена — обновите таблицу", file, c.ord));
            NpcEditor.El e = es.get(c.ord);
            if (!String.valueOf(c.id).equals(attrs(text, e).get("id"))) throw new ApiError(409, tr("{0}: запись #{1} уже другая (файл менялся) — обновите таблицу", file, c.ord));
            String open = text.substring(e.start, e.openEnd);
            String no = newOpen(open, SpawnFormat.write(isNew, c.set, attrs(text, e)));
            out = out.substring(0, e.start) + no + out.substring(e.openEnd);
        }
        return write(p, text, out, what + " (" + file + ")");
    }

    private static String field(String name, String v) {
        if (v == null || v.isBlank()) {
            if (name.equals("respawnRandom") || name.equals("chaseRange")) return null;
            throw new ApiError(400, tr("{0}: нужно число", name));
        }
        long n;
        try {
            n = Long.parseLong(v.trim());
        } catch (NumberFormatException e) {
            throw new ApiError(400, tr("{0}: ожидается целое число", name));
        }
        if (n < (name.equals("count") ? 1 : 0)) throw new ApiError(400, name + ": " + (name.equals("count") ? tr("не меньше 1") : tr("не меньше 0")));
        if (n > 10_000_000L) throw new ApiError(400, tr("{0}: слишком большое значение", name));
        return String.valueOf(n);
    }

    /** body: {file, ord, id, set: {count?, respawnDelay?, respawnRandom?, chaseRange?}} — one entry. */
    @SuppressWarnings("unchecked")
    public synchronized Map<String, Object> edit(Map<String, Object> body) throws Exception {
        String file = String.valueOf(body.get("file"));
        int ord = intOf(body.get("ord"), "ord"), id = intOf(body.get("id"), "id");
        Map<String, String> set = new LinkedHashMap<>();
        if (!(body.get("set") instanceof Map<?, ?> sm) || sm.isEmpty()) throw new ApiError(400, tr("Нечего менять"));
        for (Map.Entry<?, ?> e : ((Map<?, ?>) sm).entrySet()) {
            String k = String.valueOf(e.getKey());
            if (!FIELDS.contains(k)) throw new ApiError(400, tr("Поле {0} править нельзя", k));
            set.put(k, field(k, e.getValue() == null ? null : String.valueOf(e.getValue())));
        }
        String nm = "";
        try {
            nm = npcs.npcName(id) == null ? "" : " «" + npcs.npcName(id) + "»";
        } catch (Exception ignored) {
            // name is only for the journal
        }
        return result(applyFile(file, List.of(new Change(ord, id, set)), tr("Спауны: NPC {0}{1} — {2}", id, nm, String.join(", ", set.keySet()))), 1);
    }

    private static Map<String, Object> result(Map<String, Object> history, int changed) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("changed", changed);
        r.put("history", List.of(history));
        r.put("next", List.of(tr("Спауны читаются при старте гейм-сервера — перезапустите его, чтобы правка заработала.")));
        return r;
    }

    /**
     * body: {filter | entries:[{file,ord,id}], op: mulCount | mulRespawn | setCount | setRespawn, value, dryRun}.
     * dryRun returns what would change; otherwise writes one journal entry per file.
     */
    @SuppressWarnings("unchecked")
    public synchronized Map<String, Object> bulk(Map<String, Object> body) throws Exception {
        String op = String.valueOf(body.get("op"));
        double value;
        try {
            value = Double.parseDouble(String.valueOf(body.get("value")).trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            throw new ApiError(400, tr("value: нужно число"));
        }
        boolean mul = op.equals("mulCount") || op.equals("mulRespawn");
        if (!mul && !op.equals("setCount") && !op.equals("setRespawn")) throw new ApiError(400, "op: mulCount | mulRespawn | setCount | setRespawn");
        if (mul && (value <= 0 || value > 1000)) throw new ApiError(400, tr("Множитель: от 0 (не включая) до 1000"));
        if (!mul && (value < (op.equals("setCount") ? 1 : 0) || value > 10_000_000 || value != Math.floor(value))) throw new ApiError(400, tr("Значение: целое {0}", op.equals("setCount") ? tr("от 1") : tr("от 0")));
        List<Entry> sel = new ArrayList<>();
        if (body.get("entries") instanceof List<?> l) {
            load();
            if (l.size() > MAX_ENTRIES_PER_CALL) throw new ApiError(400, tr("Слишком много записей за раз"));
            java.util.Set<String> keys = new java.util.HashSet<>();
            for (Object o : l) if (o instanceof Map<?, ?> m) keys.add(m.get("file") + "#" + m.get("ord") + "#" + m.get("id"));
            for (Entry e : cache) if (keys.contains(e.file + "#" + e.ord + "#" + e.id)) sel.add(e);
        } else if (body.get("filter") instanceof Map<?, ?> f) {
            sel = filter((Map<String, Object>) f);
        } else {
            throw new ApiError(400, tr("Нужен filter или entries"));
        }
        String attr = op.endsWith("Count") ? "count" : "respawnDelay";
        Map<String, List<Change>> perFile = new LinkedHashMap<>();
        List<Object> examples = new ArrayList<>();
        int skipped = 0, unchanged = 0, changed = 0;
        for (Entry e : sel) {
            String cur = e.attrs.get(attr);
            long now;
            if (cur == null) {
                if (attr.equals("count")) now = 1;
                else if (op.equals("mulRespawn")) {
                    skipped++;
                    continue;
                } else now = 0;
            } else {
                try {
                    now = Long.parseLong(cur.trim());
                } catch (NumberFormatException ex) {
                    skipped++;
                    continue;
                }
            }
            long nv = mul ? Math.round(now * value) : (long) value;
            if (attr.equals("count") && nv < 1) nv = 1;
            if (nv < 0) nv = 0;
            if (nv > 10_000_000L) nv = 10_000_000L;
            if (nv == now && cur != null) {
                unchanged++;
                continue;
            }
            changed++;
            perFile.computeIfAbsent(e.file, k -> new ArrayList<>()).add(new Change(e.ord, e.id, Map.of(attr, String.valueOf(nv))));
            if (examples.size() < 12) {
                Map<String, Object> ex = new LinkedHashMap<>();
                ex.put("file", e.file);
                ex.put("id", e.id);
                ex.put("name", e.name);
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
        r.put("field", attr);
        if (Boolean.TRUE.equals(body.get("dryRun")) || changed == 0) {
            r.put("applied", false);
            return r;
        }
        if (perFile.size() > 300) throw new ApiError(400, tr("Слишком много файлов за раз ({0})", perFile.size()));
        String label = switch (op) {
            case "mulCount" -> tr("количество ×{0}", trim(value));
            case "mulRespawn" -> tr("респаун ×{0}", trim(value));
            case "setCount" -> tr("количество = {0}", trim(value));
            default -> tr("респаун = {0}", trim(value));
        };
        List<Object> hist = new ArrayList<>();
        // all files are checked before the first is written, so a stale table stops the whole operation
        for (Map.Entry<String, List<Change>> e : perFile.entrySet()) {
            Path p = spawnFile(e.getKey());
            String text = Files.readString(p);
            List<Integer> sp = new ArrayList<>();
            List<NpcEditor.El> es = entriesOf(root(text), sp);
            for (Change c : e.getValue())
                if (c.ord >= es.size() || !String.valueOf(c.id).equals(attrs(text, es.get(c.ord)).get("id")))
                    throw new ApiError(409, tr("{0}: файл изменился после загрузки таблицы — обновите её. Ничего не записано", e.getKey()));
        }
        for (Map.Entry<String, List<Change>> e : perFile.entrySet())
            hist.add(applyFile(e.getKey(), e.getValue(), tr("Спауны: {0}, записей {1}", label, e.getValue().size())));
        r.put("applied", true);
        r.put("history", hist);
        r.put("next", List.of(tr("Спауны читаются при старте гейм-сервера — перезапустите его, чтобы правки заработали.")));
        return r;
    }

    private static String trim(double v) {
        return v == Math.floor(v) ? String.valueOf((long) v) : String.valueOf(v);
    }

    /** body: {file, ord, id} → the entry removed; its {@code <spawn>} too when no other NPC is left in it. */
    public synchronized Map<String, Object> delete(Map<String, Object> body) throws Exception {
        String file = String.valueOf(body.get("file"));
        int ord = intOf(body.get("ord"), "ord"), id = intOf(body.get("id"), "id");
        Path p = spawnFile(file);
        String text = Files.readString(p);
        List<Integer> spawnOf = new ArrayList<>();
        NpcEditor.El root = root(text);
        List<NpcEditor.El> es = entriesOf(root, spawnOf);
        if (ord < 0 || ord >= es.size()) throw new ApiError(409, tr("Запись не найдена — обновите таблицу"));
        NpcEditor.El e = es.get(ord);
        if (!String.valueOf(id).equals(attrs(text, e).get("id"))) throw new ApiError(409, tr("Запись уже другая (файл менялся) — обновите таблицу"));
        List<NpcEditor.El> spawns = root.kids.stream().filter(s -> s.name.equals("spawn")).toList();
        NpcEditor.El sp = spawns.get(spawnOf.get(ord));
        long others = 0;
        for (int i = 0; i < es.size(); i++) if (i != ord && spawnOf.get(i).equals(spawnOf.get(ord))) others++;
        NpcEditor.El target = others == 0 ? sp : e;
        int[] r = lineSpan(text, target.start, target.end);
        String out = text.substring(0, r[0]) + text.substring(r[1]);
        return result(write(p, text, out, tr("Спауны: удалён NPC {0}{1} ({2})", id, others == 0 ? tr(" вместе с пустым блоком") : "", file)), 1);
    }

    /** body: {file, spawnOrd, id, count, respawnDelay} → a new {@code <npc>} line in an existing block that has a territory. */
    public synchronized Map<String, Object> add(Map<String, Object> body) throws Exception {
        String file = String.valueOf(body.get("file"));
        int so = intOf(body.get("spawnOrd"), "spawnOrd"), id = intOf(body.get("id"), "id");
        String count = field("count", String.valueOf(body.getOrDefault("count", 1)));
        String rsp = field("respawnDelay", String.valueOf(body.getOrDefault("respawnDelay", 60)));
        String name = npcs.npcName(id);
        if (name == null) throw new ApiError(400, tr("NPC {0} нет на сервере", id));
        Path p = spawnFile(file);
        String text = Files.readString(p);
        NpcEditor.El root = root(text);
        List<NpcEditor.El> spawns = root.kids.stream().filter(s -> s.name.equals("spawn")).toList();
        if (so < 0 || so >= spawns.size()) throw new ApiError(409, tr("Блок не найден — обновите таблицу"));
        NpcEditor.El sp = spawns.get(so);
        if (sp.self || sp.kids.stream().noneMatch(c -> c.name.equals("territory") || c.name.equals("territories"))) throw new ApiError(400, tr("Добавлять можно только в блок с территорией"));
        String eol = text.contains("\r\n") ? "\r\n" : "\n";
        NpcEditor.El last = null;
        for (NpcEditor.El c : sp.kids) if (c.name.equals("npc")) last = c;
        String indent = "\t\t";
        int at;
        if (last != null) {
            int ls = text.lastIndexOf('\n', last.start - 1) + 1;
            if (text.substring(ls, last.start).isBlank()) indent = text.substring(ls, last.start);
            int nl = text.indexOf('\n', last.end);
            at = nl < 0 ? text.length() : nl + 1;
        } else {
            // the schema wants the NPCs of the block before its groups
            NpcEditor.El group = sp.kids.stream().filter(c -> c.name.equals("group")).findFirst().orElse(null);
            int before = group != null ? group.start : sp.closeStart;
            at = text.lastIndexOf('\n', before - 1) + 1;
            if (!text.substring(at, before).isBlank()) at = before;
        }
        String respawn = SpawnFormat.isNew(data, text) ? "respawnTime=\"" + SpawnFormat.duration(Long.parseLong(rsp), null) : "respawnDelay=\"" + rsp;
        String line = indent + "<npc id=\"" + id + "\" count=\"" + count + "\" " + respawn + "\" /> <!-- " + name.replace("--", "-") + " -->" + eol;
        String out = text.substring(0, at) + line + text.substring(at);
        return result(write(p, text, out, tr("Спауны: в блок добавлен NPC {0} «{1}» ×{2} ({3})", id, name, count, file)), 1);
    }

    /** body: {file, enabled} → {@code <list enabled="…">}: a disabled list is not spawned by the server at all. */
    public synchronized Map<String, Object> toggle(Map<String, Object> body) throws Exception {
        String file = String.valueOf(body.get("file"));
        boolean on = Boolean.TRUE.equals(body.get("enabled"));
        Path p = spawnFile(file);
        String text = Files.readString(p);
        if (SpawnFormat.isNew(data, text)) throw new ApiError(409, tr("В этой сборке файл спаунов целиком не отключается: сервер больше не читает enabled у <list>. Удалите ненужные записи — их вернёт «Журнал»"));
        NpcEditor.El root = root(text);
        String open = text.substring(root.start, root.openEnd);
        String no = newOpen(open, Map.of("enabled", on ? "true" : "false"));
        String out = text.substring(0, root.start) + no + text.substring(root.openEnd);
        return result(write(p, text, out, tr("Спауны: файл {0} ({1})", on ? tr("включён") : tr("отключён"), file)), 1);
    }

    // ------------------------------------------------------------------ for the raid boss editor (new format: bosses live in these files)

    synchronized List<Entry> entries() throws IOException {
        load();
        return cache;
    }

    /** Checked, journaled change of several entries; files are all verified before the first one is written. */
    synchronized List<Object> apply(Map<String, List<Change>> perFile, String what) throws Exception {
        for (Map.Entry<String, List<Change>> e : perFile.entrySet()) {
            String text = Files.readString(spawnFile(e.getKey()));
            List<NpcEditor.El> es = entriesOf(root(text), new ArrayList<>());
            for (Change c : e.getValue())
                if (c.ord >= es.size() || !String.valueOf(c.id).equals(attrs(text, es.get(c.ord)).get("id")))
                    throw new ApiError(409, tr("{0}: файл изменился после загрузки таблицы — обновите её. Ничего не записано", e.getKey()));
        }
        List<Object> hist = new ArrayList<>();
        for (Map.Entry<String, List<Change>> e : perFile.entrySet()) hist.add(applyFile(e.getKey(), e.getValue(), what));
        return hist;
    }

    /** A new boss line: after the last dbSave entry of the server, so it lands in the block that already holds the raid bosses. */
    synchronized Map<String, Object> addBoss(int id, String name, long x, long y, long z, long heading, long delay, long random, long amount) throws Exception {
        Entry last = null;
        for (Entry e : entries()) if ("true".equalsIgnoreCase(e.attrs.get("dbSave"))) last = e;
        if (last == null) throw new ApiError(409, tr("В spawns/ нет ни одного босса с dbSave — непонятно, куда добавить нового"));
        Path p = spawnFile(last.file);
        String text = Files.readString(p);
        List<NpcEditor.El> es = entriesOf(root(text), new ArrayList<>());
        NpcEditor.El e = es.get(last.ord);
        String eol = text.contains("\r\n") ? "\r\n" : "\n";
        int ls = text.lastIndexOf('\n', e.start - 1) + 1;
        String indent = text.substring(ls, e.start).isBlank() ? text.substring(ls, e.start) : "\t\t";
        int nl = text.indexOf('\n', e.end);
        int at = nl < 0 ? e.end : nl + 1;
        String line = indent + "<npc id=\"" + id + "\"" + (amount > 1 ? " count=\"" + amount + "\"" : "") + " x=\"" + x + "\" y=\"" + y + "\" z=\"" + z + "\""
                + (heading > 0 ? " heading=\"" + heading + "\"" : "") + " respawnTime=\"" + SpawnFormat.duration(delay, delay % 3600 == 0 ? "1hour" : null) + "\""
                + (random > 0 ? " respawnRandom=\"" + SpawnFormat.duration(random, random % 3600 == 0 ? "1hour" : null) + "\"" : "") + " dbSave=\"true\" /> <!-- " + name.replace("--", "-") + " -->" + eol;
        return write(p, text, text.substring(0, at) + line + text.substring(at), tr("Рейд-боссы: добавлен {0} «{1}» ({2})", id, name, last.file));
    }

    // ------------------------------------------------------------------ helpers

    private static int intOf(Object o, String what) {
        try {
            double d = Double.parseDouble(String.valueOf(o).trim());
            if (d != Math.floor(d) || Math.abs(d) > 2_000_000_000) throw new NumberFormatException();
            return (int) d;
        } catch (Exception e) {
            throw new ApiError(400, tr("{0}: ожидается целое число", what));
        }
    }

    private static int[] lineSpan(String text, int start, int end) {
        int ls = text.lastIndexOf('\n', start - 1) + 1;
        int s = text.substring(ls, start).isBlank() ? ls : start;
        int nl = text.indexOf('\n', end);
        int e = nl < 0 ? text.length() : nl + 1;
        String rest = text.substring(end, e).trim();
        // a trailing "<!-- NPC name -->" comment belongs to the line and goes with it
        boolean comment = rest.startsWith("<!--") && rest.endsWith("-->") && rest.indexOf("-->") == rest.length() - 3;
        if (!rest.isEmpty() && !comment) e = end;
        return new int[]{s, e};
    }
}

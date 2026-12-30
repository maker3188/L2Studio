// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.BuildInfo;
import l2studio.core.Config;
import l2studio.core.Env;
import l2studio.core.History;
import l2studio.http.Json;
import l2studio.http.WebServer.ApiError;
import l2studio.tex.TexCodec;
import l2studio.tex.TexStore;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Change packs (.l2pack): a set of the studio's own edits that can be handed to another admin and applied to another
 * server. A pack is a zip with {@code manifest.json} and the payload files.
 * <ul>
 *   <li><b>xml</b>: one {@code <item>}/{@code <npc>}/{@code <skill>} element of data/stats, by id. It is compared and
 *       replaced as a text block, so the rest of the target file (and the target admin's other edits) is untouched.</li>
 *   <li><b>file</b>: a whole text file (html dialogs, spawns, ...) under game/data.</li>
 *   <li><b>texture</b>: one client texture as PNG, applied through the normal (backed up, undoable) replace.</li>
 * </ul>
 * A pack is data from a stranger: paths are checked against a whitelist (no scripts, no jars, nothing outside
 * game/data), sizes are limited, nothing is written before the admin has seen the preview, and every write goes
 * through the change journal, so it can be undone.
 */
public final class Packs {
    public static final int FORMAT = 1;
    public static final int MAX_BYTES = 64 << 20;
    static final int MAX_ENTRIES = 5000;
    private static final Set<String> TAGS = Set.of("item", "npc", "skill");
    private static final Set<String> TEXT_EXT = Set.of("xml", "htm", "html", "txt");
    private static final Pattern OPEN = Pattern.compile("^[ \\t]*<(item|npc|skill)\\s+id=\"(\\d+)\"[^>]*?(/?)>", Pattern.MULTILINE);

    private final Config config;
    private final History history;
    private final TexStore tex;
    private final l2studio.dat.DatStore dat;

    public Packs(Config config, History history, TexStore tex, l2studio.dat.DatStore dat) {
        this.config = config;
        this.history = history;
        this.tex = tex;
        this.dat = dat;
    }

    // ------------------------------------------------------------------ what can go into a pack

    /** The studio's own edits (from the journal) as units that can be put into a pack. */
    public synchronized Map<String, Object> candidates() throws IOException {
        Path server = config.serverDir();
        List<Map<String, Object>> units = new ArrayList<>();
        Map<String, List<Map<String, Object>>> byFile = new LinkedHashMap<>();
        List<Map<String, Object>> all = new ArrayList<>(history.list());
        java.util.Collections.reverse(all); // oldest first
        for (Map<String, Object> e : all) {
            if (Boolean.TRUE.equals(e.get("undone")) || "undo".equals(e.get("action"))) continue;
            if (!(e.get("file") instanceof String f)) continue;
            byFile.computeIfAbsent(f, k -> new ArrayList<>()).add(e);
        }
        for (Map.Entry<String, List<Map<String, Object>>> en : byFile.entrySet()) {
            Path file = Path.of(en.getKey());
            List<Map<String, Object>> es = en.getValue();
            Map<String, Object> first = es.get(0);
            String module = String.valueOf(first.get("module"));
            List<Object> ids = new ArrayList<>();
            for (Map<String, Object> e : es) ids.add(e.get("id"));
            if (module.equals("textures")) {
                java.util.Set<String> seen = new java.util.LinkedHashSet<>();
                for (Map<String, Object> e : es) {
                    String t = String.valueOf(e.get("target"));
                    int i = t.indexOf(" · ");
                    if (i < 0) i = t.indexOf(" \uFFFD ");
                    if (i < 0 || !seen.add(t)) continue;
                    String key = t.substring(0, i);
                    String name = t.substring(i + 3);
                    units.add(unit("tex|" + key + "|" + name, "texture", tr("Текстура {0} ({1})", name, key), key, true, "", List.of(e.get("id"))));
                }
            } else if (module.equals("dat")) {
                String fname = file.getFileName().toString();
                if (fname.equalsIgnoreCase("L2GameDataName.dat")) continue; // follows the other files automatically
                if (dat == null || !dat.packable(fname)) {
                    units.add(unit("dat|" + fname, "dat", tr("Таблица {0}", fname), fname, false, tr("Для этого .dat пока нет ключа записи, в пакет он не кладётся"), ids));
                    continue;
                }
                try {
                    Map<String, String> base = dat.records(fname, dat.backupText(fname, Path.of(String.valueOf(first.get("backup")))));
                    Map<String, String> cur = dat.records(fname, dat.liveText(fname));
                    if (base == null || cur == null) {
                        units.add(unit("dat|" + fname, "dat", tr("Таблица {0}", fname), fname, false, tr("В файле повторяются ключи записей, пакет был бы небезопасен"), ids));
                        continue;
                    }
                    for (Map.Entry<String, String> ce : cur.entrySet()) {
                        if (!ce.getValue().equals(base.get(ce.getKey())))
                            units.add(unit("dat|" + fname + "|" + ce.getKey(), "dat", datLabel(fname, ce.getKey(), ce.getValue()), fname, true, "", ids));
                    }
                    for (String k : base.keySet())
                        if (!cur.containsKey(k))
                            units.add(unit("dat|" + fname + "|" + k, "dat", tr("{0} — удалена", datLabel(fname, k, base.get(k))), fname, false, tr("Удаление записей в пакет не кладётся"), ids));
                } catch (ApiError | java.io.IOException e) {
                    units.add(unit("dat|" + fname, "dat", tr("Таблица {0}", fname), fname, false, e.getMessage(), ids));
                } catch (Exception e) {
                    units.add(unit("dat|" + fname, "dat", tr("Таблица {0}", fname), fname, false, tr("Не удалось прочитать: {0}", e), ids));
                }
            } else if (server != null && file.toAbsolutePath().normalize().startsWith(server.toAbsolutePath().normalize())) {
                String rel = rel(server, file);
                String why = pathProblem(rel);
                if (why != null) {
                    units.add(unit("file|" + rel, "file", rel, rel, false, why, ids));
                    continue;
                }
                Path backup = Path.of(String.valueOf(first.get("backup")));
                boolean created = Boolean.TRUE.equals(first.get("created"));
                String base = created ? null : readText(backup);
                String cur = Files.isRegularFile(file) ? readText(file) : null;
                if (cur == null || java.util.Objects.equals(norm(base), norm(cur))) continue;
                if (rel.startsWith("game/data/stats/") && rel.endsWith(".xml")) {
                    Map<String, String> b0 = base == null ? Map.of() : blocks(base);
                    Map<String, String> b1 = blocks(cur);
                    int before = units.size();
                    for (Map.Entry<String, String> be : b1.entrySet()) {
                        if (!norm(be.getValue()).equals(norm(b0.get(be.getKey())))) {
                            String[] tk = be.getKey().split(":");
                            units.add(unit("xml|" + rel + "|" + be.getKey(), "xml", labelOf(tk[0], tk[1], be.getValue()), rel, true, "", ids));
                        }
                    }
                    for (String k : b0.keySet()) {
                        if (!b1.containsKey(k)) {
                            String[] tk = k.split(":");
                            units.add(unit("xml|" + rel + "|" + k, "xml", tr("{0} — удалён", labelOf(tk[0], tk[1], b0.get(k))), rel, false,
                                    tr("Удаление элементов в пакет не кладётся"), ids));
                        }
                    }
                    if (units.size() > before) continue;
                }
                units.add(unit("file|" + rel, "file", rel, rel, true, "", ids));
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("units", units);
        out.put("build", build());
        return out;
    }

    private static Map<String, Object> unit(String id, String kind, String label, String file, boolean ok, String why, List<Object> entries) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("kind", kind);
        m.put("label", label);
        m.put("file", file);
        m.put("supported", ok);
        m.put("reason", why);
        m.put("entries", entries);
        return m;
    }

    private Map<String, Object> build() {
        try {
            return BuildInfo.detect(config.serverDir(), config.clientDir());
        } catch (Exception e) {
            return Map.of();
        }
    }

    // ------------------------------------------------------------------ build a pack

    public byte[] build(Map<String, Object> meta, List<String> ids) throws Exception {
        if (ids == null || ids.isEmpty()) throw new ApiError(400, tr("Ничего не выбрано"));
        Path server = config.serverDir();
        Map<String, Map<String, Object>> byId = new LinkedHashMap<>();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> units = (List<Map<String, Object>>) candidates().get("units");
        for (Map<String, Object> u : units) byId.put((String) u.get("id"), u);
        List<Object> ops = new ArrayList<>();
        Map<String, byte[]> payload = new LinkedHashMap<>();
        int n = 0;
        for (String id : ids) {
            Map<String, Object> u = byId.get(id);
            if (u == null) throw new ApiError(404, tr("Такой правки уже нет в журнале: {0}", id));
            if (!Boolean.TRUE.equals(u.get("supported"))) throw new ApiError(400, u.get("label") + ": " + u.get("reason"));
            String[] p = id.split("\\|", 4);
            Map<String, Object> op = new LinkedHashMap<>();
            op.put("id", id);
            op.put("label", u.get("label"));
            switch (p[0]) {
                case "xml" -> {
                    String[] tk = p[2].split(":");
                    String cur = readText(server.resolve(p[1]));
                    String after = blocks(cur).get(p[2]);
                    String before = baselineBlock(p[1], p[2]);
                    op.put("type", "xml");
                    op.put("file", p[1]);
                    op.put("tag", tk[0]);
                    op.put("num", Integer.parseInt(tk[1]));
                    op.put("before", before);
                    op.put("after", after);
                }
                case "file" -> {
                    byte[] data = Files.readAllBytes(server.resolve(p[1]));
                    byte[] base = baselineBytes(p[1]);
                    String name = "files/" + (++n);
                    payload.put(name, data);
                    op.put("type", "file");
                    op.put("file", p[1]);
                    op.put("before", base == null ? null : sha(base));
                    op.put("after", sha(data));
                    op.put("data", name);
                }
                case "dat" -> {
                    String fname = p[1];
                    Path file = config.clientDir().resolve("system").resolve(fname);
                    String baseLine = dat.records(fname, dat.backupText(fname, baselineBackup(file))).get(p[2]);
                    String curLine = dat.records(fname, dat.liveText(fname)).get(p[2]);
                    op.put("type", "dat");
                    op.put("file", fname);
                    op.put("key", p[2]);
                    op.put("before", baseLine);
                    op.put("after", curLine);
                }
                case "tex" -> {
                    String name = "tex/" + (++n) + ".png";
                    payload.put(name, tex.image(p[1], p[2], 0, TexCodec.Mode.RGBA));
                    op.put("type", "texture");
                    op.put("pkg", p[1]);
                    op.put("name", p[2]);
                    op.put("data", name);
                }
                default -> throw new ApiError(400, tr("Неизвестный вид правки: {0}", id));
            }
            ops.add(op);
        }
        Map<String, Object> man = new LinkedHashMap<>();
        man.put("format", FORMAT);
        man.put("name", str(meta.get("name"), tr("Без названия")));
        man.put("author", str(meta.get("author"), ""));
        man.put("description", str(meta.get("description"), ""));
        man.put("created", LocalDateTime.now().withNano(0).toString());
        man.put("studio", l2studio.Main.VERSION);
        Map<String, Object> b = build();
        Map<String, Object> target = new LinkedHashMap<>();
        target.put("server", str(b.get("server"), ""));
        target.put("chronicle", str(b.get("serverChronicle"), ""));
        man.put("target", target);
        man.put("ops", ops);
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bo)) {
            put(z, "manifest.json", Json.write(man).getBytes(StandardCharsets.UTF_8));
            for (Map.Entry<String, byte[]> e : payload.entrySet()) put(z, e.getKey(), e.getValue());
        }
        return bo.toByteArray();
    }

    private static void put(ZipOutputStream z, String name, byte[] data) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        z.write(data);
        z.closeEntry();
    }

    private String baselineBlock(String rel, String key) throws IOException {
        byte[] b = baselineBytes(rel);
        return b == null ? null : blocks(new String(b, StandardCharsets.UTF_8)).get(key);
    }

    private Path baselineBackup(Path file) {
        Path f = file.toAbsolutePath().normalize();
        List<Map<String, Object>> all = new ArrayList<>(history.list());
        java.util.Collections.reverse(all);
        for (Map<String, Object> e : all) {
            if (Boolean.TRUE.equals(e.get("undone")) || "undo".equals(e.get("action"))) continue;
            if (e.get("file") instanceof String ef && Path.of(ef).toAbsolutePath().normalize().equals(f)) return Path.of(String.valueOf(e.get("backup")));
        }
        throw new ApiError(404, tr("Нет бэкапа для {0}", file.getFileName()));
    }

    private static String datLabel(String fname, String key, String line) {
        Matcher m = Pattern.compile("\\tname=\\[([^\\]]*)\\]").matcher(line);
        String nm = m.find() ? " «" + m.group(1) + "»" : "";
        String what = switch (fname.toLowerCase(Locale.ROOT).replace(".dat", "")) {
            case "itemname-e", "weapongrp", "armorgrp", "etcitemgrp" -> tr("Предмет");
            case "npcname-e", "npcgrp" -> "NPC";
            case "skillname-e", "skillgrp" -> tr("Скилл");
            case "recipe-c" -> tr("Рецепт");
            default -> tr("Запись");
        };
        return what + " " + key.replace(":", tr(" ур.")) + nm + " (" + fname + ")";
    }

    /** The file as it was before the first still-active studio edit of it; null = the studio created it. */
    private byte[] baselineBytes(String rel) throws IOException {
        Path file = config.serverDir().resolve(rel).toAbsolutePath().normalize();
        List<Map<String, Object>> all = new ArrayList<>(history.list());
        java.util.Collections.reverse(all);
        for (Map<String, Object> e : all) {
            if (Boolean.TRUE.equals(e.get("undone")) || "undo".equals(e.get("action"))) continue;
            if (!(e.get("file") instanceof String f) || !Path.of(f).toAbsolutePath().normalize().equals(file)) continue;
            if (Boolean.TRUE.equals(e.get("created"))) return null;
            return Files.readAllBytes(Path.of(String.valueOf(e.get("backup"))));
        }
        return Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
    }

    // ------------------------------------------------------------------ read a pack (untrusted)

    public record Pack(Map<String, Object> manifest, Map<String, byte[]> files) {
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> ops() {
            return (List<Map<String, Object>>) (List<?>) manifest.get("ops");
        }
    }

    public static Pack read(byte[] zip) throws IOException {
        Map<String, byte[]> files = new HashMap<>();
        long total = 0;
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(zip))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                if (e.isDirectory()) continue;
                if (files.size() >= MAX_ENTRIES) throw new ApiError(422, tr("Слишком много файлов в пакете"));
                String name = e.getName();
                if (name.contains("..") || name.startsWith("/") || name.contains("\\") || name.contains(":"))
                    throw new ApiError(422, tr("Недопустимое имя в пакете: {0}", name));
                byte[] data = z.readNBytes(MAX_BYTES - (int) Math.min(total, MAX_BYTES) + 1);
                total += data.length;
                if (total > MAX_BYTES) throw new ApiError(413, tr("Пакет больше {0} МБ после распаковки", MAX_BYTES >> 20));
                files.put(name, data);
            }
        } catch (java.util.zip.ZipException ex) {
            throw new ApiError(422, tr("Это не пакет L2 Studio (файл повреждён)"));
        }
        byte[] m = files.get("manifest.json");
        if (m == null) throw new ApiError(422, tr("Это не пакет L2 Studio: нет manifest.json"));
        Map<String, Object> man;
        try {
            man = Json.parseObject(new String(m, StandardCharsets.UTF_8));
        } catch (Exception ex) {
            throw new ApiError(422, tr("manifest.json не читается"));
        }
        if (!(man.get("format") instanceof Number f) || f.intValue() != FORMAT)
            throw new ApiError(422, tr("Формат пакета не поддерживается этой версией студии (нужна новее?)"));
        if (!(man.get("ops") instanceof List<?> l)) throw new ApiError(422, tr("В пакете нет списка правок"));
        for (Object o : l) if (!(o instanceof Map<?, ?>)) throw new ApiError(422, tr("Список правок повреждён"));
        return new Pack(man, files);
    }

    // ------------------------------------------------------------------ preview and apply

    public Map<String, Object> preview(byte[] zip) throws Exception {
        Pack pack = read(zip);
        List<Object> out = new ArrayList<>();
        for (Map<String, Object> op : pack.ops()) {
            Map<String, Object> r = new LinkedHashMap<>();
            Check c = check(pack, op);
            r.put("id", str(op.get("id"), ""));
            r.put("type", str(op.get("type"), ""));
            r.put("label", str(op.get("label"), ""));
            r.put("file", str(op.get("file"), str(op.get("pkg"), "")));
            r.put("status", c.status);
            r.put("detail", c.detail);
            out.add(r);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", str(pack.manifest.get("name"), ""));
        m.put("author", str(pack.manifest.get("author"), ""));
        m.put("description", str(pack.manifest.get("description"), ""));
        m.put("created", str(pack.manifest.get("created"), ""));
        m.put("studio", str(pack.manifest.get("studio"), ""));
        m.put("target", pack.manifest.get("target") instanceof Map<?, ?> t ? t : Map.of());
        List<String> warn = new ArrayList<>();
        if (pack.manifest.get("target") instanceof Map<?, ?> t) {
            Map<String, Object> b = build();
            String c0 = str(t.get("chronicle"), "");
            String c1 = str(b.get("serverChronicle"), "");
            if (!c0.isEmpty() && !c1.isEmpty() && !c0.equals(c1)) warn.add(tr("Пакет сделан для хроники «{0}», а у вас «{1}». Проверьте изменения внимательно.", c0, c1));
        }
        m.put("warnings", warn);
        m.put("ops", out);
        return m;
    }

    public Map<String, Object> apply(byte[] zip, List<String> ids, boolean overwrite) throws Exception {
        Pack pack = read(zip);
        String packName = str(pack.manifest.get("name"), tr("пакет"));
        List<Object> results = new ArrayList<>();
        int done = 0;
        // .dat records are written per file (one draft, one verified save), so they are collected first
        Map<String, List<Map<String, Object>>> datResults = new LinkedHashMap<>();
        Map<String, List<l2studio.dat.DatStore.Rec>> datRecs = new LinkedHashMap<>();
        for (Map<String, Object> op : pack.ops()) {
            String id = str(op.get("id"), "");
            if (ids != null && !ids.contains(id)) continue;
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("id", id);
            r.put("label", str(op.get("label"), ""));
            try {
                Check c = check(pack, op);
                if (c.status.equals("blocked") || c.status.equals("missing")) {
                    r.put("result", "skipped");
                    r.put("detail", c.detail);
                } else if (c.status.equals("same")) {
                    r.put("result", "skipped");
                    r.put("detail", tr("Уже применено"));
                } else if (c.status.equals("conflict") && !overwrite) {
                    r.put("result", "skipped");
                    r.put("detail", tr("Конфликт: {0}", c.detail));
                } else if (str(op.get("type"), "").equals("dat")) {
                    String f = str(op.get("file"), "");
                    datRecs.computeIfAbsent(f, k -> new ArrayList<>()).add(new l2studio.dat.DatStore.Rec(str(op.get("key"), ""),
                            op.get("before") instanceof String b ? b : null, str(op.get("after"), "")));
                    datResults.computeIfAbsent(f, k -> new ArrayList<>()).add(r);
                } else {
                    r.put("journal", write(pack, op, packName));
                    r.put("result", "applied");
                    done++;
                }
            } catch (ApiError e) {
                r.put("result", "error");
                r.put("detail", e.getMessage());
            }
            results.add(r);
        }
        for (Map.Entry<String, List<l2studio.dat.DatStore.Rec>> e : datRecs.entrySet()) {
            try {
                Map<String, Object> saved = dat.applyRecords(e.getKey(), e.getValue());
                Object hist = saved.get("history") instanceof List<?> l && !l.isEmpty() ? ((Map<?, ?>) l.get(l.size() - 1)).get("id") : null;
                for (Map<String, Object> r : datResults.get(e.getKey())) {
                    r.put("journal", hist);
                    r.put("result", "applied");
                    done++;
                }
            } catch (ApiError ex) {
                for (Map<String, Object> r : datResults.get(e.getKey())) {
                    r.put("result", "error");
                    r.put("detail", ex.getMessage());
                }
            }
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("applied", done);
        m.put("results", results);
        return m;
    }

    private record Check(String status, String detail) {
    }

    private Check check(Pack pack, Map<String, Object> op) throws IOException {
        String type = str(op.get("type"), "");
        Path server = config.serverDir();
        switch (type) {
            case "xml", "file" -> {
                if (server == null) return new Check("blocked", tr("Не задана папка сервера"));
                String rel = str(op.get("file"), "");
                String why = pathProblem(rel);
                if (why != null) return new Check("blocked", why);
                Path f = server.resolve(rel).toAbsolutePath().normalize();
                if (!f.startsWith(server.toAbsolutePath().normalize())) return new Check("blocked", tr("Путь за пределами сервера"));
                if (type.equals("file")) {
                    String data = str(op.get("data"), "");
                    byte[] payload = pack.files.get(data);
                    if (payload == null) return new Check("blocked", tr("В пакете нет файла {0}", data));
                    if (!f.startsWith(server.toAbsolutePath().normalize().resolve("game").resolve("data"))) return new Check("blocked", tr("Путь вне game/data"));
                    if (!sha(payload).equals(str(op.get("after"), ""))) return new Check("blocked", tr("Содержимое не совпадает с контрольной суммой"));
                    if (!Files.exists(f)) return new Check("new", tr("Новый файл"));
                    String cur = sha(Files.readAllBytes(f));
                    String after = str(op.get("after"), "");
                    if (cur.equals(after)) return new Check("same", "");
                    String before = op.get("before") instanceof String s ? s : null;
                    if (before != null && before.equals(cur)) return new Check("ok", tr("Файл будет заменён"));
                    return new Check("conflict", tr("файл у вас уже изменён, перезапись затрёт его целиком"));
                }
                String tag = str(op.get("tag"), "");
                if (!TAGS.contains(tag) || !(op.get("num") instanceof Number num)) return new Check("blocked", tr("Недопустимый элемент"));
                if (!rel.startsWith("game/data/stats/") || !rel.endsWith(".xml")) return new Check("blocked", tr("XML-элементы разрешены только в game/data/stats"));
                if (!(op.get("after") instanceof String after) || after.length() > 200_000 || !after.contains("<" + tag)) return new Check("blocked", tr("Повреждённый элемент"));
                String key = tag + ":" + num.intValue();
                if (!Files.isRegularFile(f)) {
                    String where = findElsewhere(f.getParent(), tag, num.intValue(), f);
                    return where != null ? new Check("conflict", tr("id {0} уже занят в {1}", num.intValue(), where)) : new Check("new", tr("Новый файл с элементом"));
                }
                Map<String, String> cur = blocks(readText(f));
                String c = cur.get(key);
                if (c == null) {
                    String where = findElsewhere(f.getParent(), tag, num.intValue(), f);
                    if (where != null) return new Check("conflict", tr("id {0} уже занят в {1}", num.intValue(), where));
                    return new Check(op.get("before") == null ? "new" : "conflict", op.get("before") == null ? tr("Новый элемент") : tr("в файле нет такого элемента"));
                }
                if (norm(c).equals(norm(after))) return new Check("same", "");
                if (op.get("before") instanceof String before && norm(before).equals(norm(c))) return new Check("ok", tr("Элемент будет заменён"));
                return new Check("conflict", tr("элемент у вас уже отличается от того, с которого сделан пакет"));
            }
            case "dat" -> {
                String file = str(op.get("file"), "");
                if (dat == null || config.clientDir() == null) return new Check("missing", tr("Не задана папка клиента"));
                if (!file.matches("[A-Za-z0-9_-]{1,60}\\.dat") || !dat.packable(file)) return new Check("blocked", tr("Этот .dat в пакеты не принимается"));
                if (!(op.get("key") instanceof String key) || !(op.get("after") instanceof String after)) return new Check("blocked", tr("Повреждённая запись"));
                if (Env.clientRunning()) return new Check("blocked", tr("Клиент L2 запущен — закройте игру"));
                try {
                    String st = dat.recordState(file, new l2studio.dat.DatStore.Rec(key, op.get("before") instanceof String b ? b : null, after));
                    if (st.startsWith("blocked:")) return new Check("blocked", st.substring(8));
                    return switch (st) {
                        case "same" -> new Check("same", "");
                        case "ok" -> new Check("ok", tr("Запись будет заменена"));
                        case "new" -> new Check("new", tr("Новая запись"));
                        default -> new Check("conflict", tr("запись у вас уже отличается от той, с которой сделан пакет"));
                    };
                } catch (ApiError e) {
                    return new Check("missing", e.getMessage());
                } catch (Exception e) {
                    return new Check("missing", tr("Не удалось прочитать {0}: {1}", file, e));
                }
            }
            case "texture" -> {
                if (Env.clientRunning()) return new Check("blocked", tr("Клиент L2 запущен — закройте игру"));
                if (config.clientDir() == null) return new Check("missing", tr("Не задана папка клиента"));
                String pkg = str(op.get("pkg"), "");
                String name = str(op.get("name"), "");
                byte[] png = pack.files.get(str(op.get("data"), ""));
                if (png == null) return new Check("blocked", tr("В пакете нет картинки"));
                try {
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> list = (List<Map<String, Object>>) tex.list(pkg).get("textures");
                    boolean has = list.stream().anyMatch(t -> name.equalsIgnoreCase(String.valueOf(t.get("name"))));
                    if (!has) return new Check("missing", tr("В вашем клиенте нет текстуры {0}", name));
                } catch (ApiError e) {
                    return new Check("missing", tr("В вашем клиенте нет пакета {0}", pkg));
                }
                try {
                    if (sameImage(tex.decode(pkg, name)[0], javax.imageio.ImageIO.read(new ByteArrayInputStream(png)))) return new Check("same", "");
                } catch (Exception ignored) {
                    // cannot compare: treat as different
                }
                return new Check("ok", tr("Картинка заменит текущую"));
            }
            default -> {
                return new Check("blocked", tr("Неизвестный вид правки: {0}", type));
            }
        }
    }

    private Object write(Pack pack, Map<String, Object> op, String packName) throws Exception {
        String type = str(op.get("type"), "");
        Path server = config.serverDir();
        String label = tr("Пакет «{0}»: {1}", packName, str(op.get("label"), ""));
        switch (type) {
            case "file" -> {
                Path f = server.resolve(str(op.get("file"), "")).toAbsolutePath().normalize();
                byte[] data = pack.files.get(str(op.get("data"), ""));
                Files.createDirectories(f.getParent());
                return history.write(f, "server", Files.exists(f) ? "edit" : "create", label, file -> Files.write(file, data)).get("id");
            }
            case "xml" -> {
                Path f = server.resolve(str(op.get("file"), "")).toAbsolutePath().normalize();
                String tag = str(op.get("tag"), "");
                int num = ((Number) op.get("num")).intValue();
                String after = (String) op.get("after");
                boolean exists = Files.isRegularFile(f);
                String text = exists ? readText(f) : null;
                String eol = text != null && text.contains("\r\n") ? "\r\n" : "\n";
                String block = after.replace("\r\n", "\n").replace("\n", eol);
                if (!block.endsWith(eol)) block += eol;
                String out;
                if (!exists) {
                    out = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" + eol + "<list xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" xsi:noNamespaceSchemaLocation=\"../../../xsd/"
                            + tag + "s.xsd\">" + eol + block + "</list>" + eol;
                } else {
                    int[] at = blockRange(text, tag, num);
                    if (at != null) {
                        out = text.substring(0, at[0]) + block + text.substring(at[1]);
                    } else {
                        int close = text.lastIndexOf("</list>");
                        if (close < 0) throw new ApiError(422, tr("{0}: нет </list>", str(op.get("file"), "")));
                        int ls = text.lastIndexOf('\n', close) + 1;
                        out = text.substring(0, ls) + block + text.substring(ls);
                    }
                }
                ServerXml.validate(out, str(op.get("file"), ""));
                final String result = out;
                Files.createDirectories(f.getParent());
                return history.write(f, "server", exists ? "edit" : "create", label, file -> Files.writeString(file, result, StandardCharsets.UTF_8)).get("id");
            }
            case "texture" -> {
                byte[] png = pack.files.get(str(op.get("data"), ""));
                return tex.replace(str(op.get("pkg"), ""), str(op.get("name"), ""), png).get("id");
            }
            default -> throw new ApiError(400, tr("Неизвестный вид правки"));
        }
    }

    // ------------------------------------------------------------------ helpers

    /** Same picture up to DXT re-compression noise (what the studio itself writes is not bit-identical to what it exported). */
    private static boolean sameImage(java.awt.image.BufferedImage a, java.awt.image.BufferedImage b) {
        if (a == null || b == null || a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) return false;
        long sum = 0;
        for (int y = 0; y < a.getHeight(); y++)
            for (int x = 0; x < a.getWidth(); x++) {
                int p = a.getRGB(x, y), q = b.getRGB(x, y);
                for (int sh = 0; sh < 32; sh += 8) sum += Math.abs(((p >> sh) & 255) - ((q >> sh) & 255));
            }
        return sum / (4.0 * a.getWidth() * a.getHeight()) < 3.0;
    }

    /** Null if the server-relative path may be touched by a pack, otherwise why not. */
    static String pathProblem(String rel) {
        if (rel == null || rel.isBlank()) return tr("Пустой путь");
        if (rel.contains("\\") || rel.contains("..") || rel.startsWith("/") || rel.contains(":") || rel.length() > 240) return tr("Недопустимый путь");
        if (!rel.startsWith("game/data/")) return tr("Пакеты меняют только game/data (не конфиги и не программы)");
        String low = rel.toLowerCase(Locale.ROOT);
        if (low.startsWith("game/data/scripts/") || low.contains("/scripts/")) return tr("Скрипты в пакеты не кладутся: это исполняемый код");
        int dot = low.lastIndexOf('.');
        String ext = dot < 0 ? "" : low.substring(dot + 1);
        if (!TEXT_EXT.contains(ext)) return tr("Тип файла .'{0}' в пакеты не кладётся", ext);
        return null;
    }

    private static String rel(Path server, Path file) {
        return server.toAbsolutePath().normalize().relativize(file.toAbsolutePath().normalize()).toString().replace('\\', '/');
    }

    private static String readText(Path p) throws IOException {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    private static String norm(String s) {
        return s == null ? "" : s.replace("\r\n", "\n").strip();
    }

    private static String str(Object o, String def) {
        return o instanceof String s ? s : def;
    }

    private static String sha(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String labelOf(String tag, String id, String block) {
        Matcher m = Pattern.compile("\\bname=\"([^\"]*)\"").matcher(block);
        String name = m.find() ? " «" + m.group(1) + "»" : "";
        String kind = switch (tag) {
            case "item" -> tr("Предмет");
            case "npc" -> "NPC";
            default -> tr("Скилл");
        };
        return kind + " " + id + name;
    }

    /** id of an element already used by another file of the same folder, or null. */
    private String findElsewhere(Path dir, String tag, int id, Path except) {
        if (dir == null || !Files.isDirectory(dir)) return null;
        try (var s = Files.list(dir)) {
            for (Path p : (Iterable<Path>) s.filter(x -> x.toString().endsWith(".xml") && !x.equals(except))::iterator) {
                if (blockRange(readText(p), tag, id) != null) return p.getFileName().toString();
            }
        } catch (Exception ignored) {
            // unreadable folder: no verdict
        }
        return null;
    }

    /** "tag:id" → text of every top-level element of the given tags (nested ones belong to their parent). */
    static Map<String, String> blocks(String text) {
        Map<String, String> out = new LinkedHashMap<>();
        Matcher m = OPEN.matcher(text);
        int from = 0;
        while (from < text.length() && m.find(from)) {
            int[] r = range(text, m);
            out.putIfAbsent(m.group(1) + ":" + m.group(2), text.substring(r[0], r[1]));
            from = Math.max(r[1], m.end());
        }
        return out;
    }

    static int[] blockRange(String text, String tag, int id) {
        Matcher m = Pattern.compile("^[ \\t]*<(" + Pattern.quote(tag) + ")\\s+id=\"(" + id + ")\"[^>]*?(/?)>", Pattern.MULTILINE).matcher(text);
        return m.find() ? range(text, m) : null;
    }

    /** [start, end) of the element opened by {@code m}: whole lines when it stands alone on them. */
    private static int[] range(String text, Matcher m) {
        String tag = m.group(1);
        int start = m.start();
        int end;
        if (m.group(3).equals("/")) {
            end = m.end();
        } else {
            Matcher t = Pattern.compile("<" + tag + "\\b[^>]*?(/?)>|</" + tag + ">").matcher(text);
            t.region(m.end(), text.length());
            int depth = 1;
            end = text.length();
            while (t.find()) {
                if (t.group().startsWith("</")) {
                    if (--depth == 0) {
                        end = t.end();
                        break;
                    }
                } else if (!"/".equals(t.group(1))) {
                    depth++;
                }
            }
        }
        int nl = text.indexOf('\n', end);
        int lineEnd = nl < 0 ? text.length() : nl + 1;
        return new int[]{start, text.substring(end, lineEnd).isBlank() ? lineEnd : end};
    }
}

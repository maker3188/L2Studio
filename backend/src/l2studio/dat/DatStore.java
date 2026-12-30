// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.dat;

import static l2studio.core.I18n.tr;

import l2studio.core.Config;
import l2studio.core.Env;
import l2studio.core.History;
import l2studio.http.WebServer.ApiError;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * Client system/*.dat as editable tables.
 * Text format of the engine: one record per line, "tag_begin\tk=v\t...\ttag_end".
 * Edits go to an in-memory draft; "save" builds the dat through the bridge, reads it back,
 * checks that every untouched record is byte-identical in text, and only then writes the live
 * file through {@link History} (backup + journal + undo).
 */
public final class DatStore {

    /** Files the HF structures cannot handle (verified by round-trip). */
    private static final Map<String, String> UNSUPPORTED = Map.of(
            "ridedata.dat", tr("В описаниях структур нет этого файла для High Five. Студия разбирает его сама: раздел «Изучение клиента»"),
            "l2gamedataname.dat", tr("Таблица имён — обновляется автоматически при сохранении других файлов"));

    private static final String[][] INFO = {
            // name (lowercase, without .dat), title, group
            {"itemname-e", tr("Названия и описания предметов"), tr("Предметы")},
            {"weapongrp", tr("Оружие: модели, иконки, параметры"), tr("Предметы")},
            {"armorgrp", tr("Броня и бижутерия: модели, иконки"), tr("Предметы")},
            {"etcitemgrp", tr("Прочие предметы: иконки, тип"), tr("Предметы")},
            {"additionalitemgrp", tr("Доп. параметры предметов"), tr("Предметы")},
            {"recipe-c", tr("Рецепты"), tr("Предметы")},
            {"hennagrp-e", tr("Татуировки (хенны)"), tr("Предметы")},
            {"optiondata_client-e", tr("Опции аугментации"), tr("Предметы")},
            {"variationeffectgrp-e", tr("Эффекты аугментации"), tr("Предметы")},
            {"productname-e", tr("Item Mall: товары"), tr("Предметы")},
            {"goodsicon", tr("Item Mall: иконки"), tr("Предметы")},
            {"mantleexception", tr("Плащи: исключения"), tr("Предметы")},
            {"hairaccessorylocgrp", tr("Аксессуары на голову: посадка"), tr("Предметы")},
            {"npcname-e", tr("Имена и титулы NPC"), "NPC"},
            {"npcgrp", tr("NPC: модели, анимации"), "NPC"},
            {"npcstring-e", tr("Фразы NPC"), "NPC"},
            {"mobskillanimgrp", tr("Анимации скиллов мобов"), "NPC"},
            {"raiddata-e", tr("Рейд-боссы (карта)"), "NPC"},
            {"skillname-e", tr("Названия и описания скиллов"), tr("Скиллы")},
            {"skillgrp", tr("Скиллы: иконки, анимации, MP"), tr("Скиллы")},
            {"skillsoundgrp", tr("Звуки скиллов"), tr("Скиллы")},
            {"skillsoundsource", tr("Источники звуков скиллов"), tr("Скиллы")},
            {"transformdata", tr("Трансформации"), tr("Скиллы")},
            {"additionaleffect", tr("Доп. эффекты"), tr("Скиллы")},
            {"systemmsg-e", tr("Системные сообщения"), tr("Тексты")},
            {"sysstring-e", tr("Строки интерфейса"), tr("Тексты")},
            {"actionname-e", tr("Действия (Alt+C)"), tr("Тексты")},
            {"commandname-e", tr("Команды чата"), tr("Тексты")},
            {"gametip-e", tr("Подсказки на загрузке"), tr("Тексты")},
            {"questname-e", tr("Квесты"), tr("Тексты")},
            {"classinfo-e", tr("Классы"), tr("Тексты")},
            {"eula-e", tr("Лицензионное соглашение"), tr("Тексты")},
            {"obscene-e", tr("Фильтр слов"), tr("Тексты")},
            {"shortcutalias", tr("Псевдонимы ярлыков"), tr("Тексты")},
            {"creditgrp-e", tr("Титры"), tr("Тексты")},
            {"zonename-e", tr("Зоны и регионы"), tr("Мир")},
            {"huntingzone-e", tr("Зоны охоты (карта)"), tr("Мир")},
            {"instantzonedata-e", tr("Инстансы"), tr("Мир")},
            {"castlename-e", tr("Замки и крепости"), tr("Мир")},
            {"servername-e", tr("Имена серверов"), tr("Мир")},
            {"staticobject-e", tr("Статические объекты"), tr("Мир")},
            {"exceptionminimapdata", tr("Мини-карта: исключения"), tr("Мир")},
            {"musicinfo", tr("Музыка"), tr("Мир")},
            {"entereventgrp", tr("События входа в зону"), tr("Мир")},
            {"symbolname-e", tr("Символы"), tr("Мир")},
            {"sceneplayerdata", tr("Ролики"), tr("Мир")},
            {"posteffectdata", tr("Пост-эффекты"), tr("Мир")},
            {"vehiclepartsgrp", tr("Транспорт: части"), tr("Мир")},
            {"logongrp", tr("Экран входа"), tr("Интерфейс")},
            {"charcreategrp", tr("Создание персонажа"), tr("Интерфейс")},
            {"chargrp", tr("Расы: модели"), tr("Интерфейс")},
    };

    /** One record. vals are aligned with Table.columns (null = this record has no such field). */
    static final class Row {
        String[] vals;
        int[] order;            // column indices in this record's own field order
        final int orig;         // index in the file as loaded, -1 = added
        TreeSet<Integer> changed = new TreeSet<>();

        Row(String[] vals, int[] order, int orig) {
            this.vals = vals;
            this.order = order;
            this.orig = orig;
        }

        Row copyAsNew() {
            Row r = new Row(vals.clone(), order.clone(), -1);
            return r;
        }
    }

    static final class Table {
        final String file;
        final long size;
        final long mtime;
        final String tag;
        final List<String> columns;
        final Map<String, Integer> colIndex = new HashMap<>();
        final List<Row> rows;
        String sep = "\n";
        int deleted;
        int version;
        boolean dirty;
        String cacheKey;
        String structure = "";
        int[] view;

        Table(String file, long size, long mtime, String tag, List<String> columns, List<Row> rows) {
            this.file = file;
            this.size = size;
            this.mtime = mtime;
            this.tag = tag;
            this.columns = columns;
            this.rows = rows;
            for (int i = 0; i < columns.size(); i++) colIndex.put(columns.get(i), i);
        }

        String line(Row r) {
            StringBuilder sb = new StringBuilder(tag).append("_begin");
            for (int c : r.order) sb.append('\t').append(columns.get(c)).append('=').append(r.vals[c]);
            return sb.append('\t').append(tag).append("_end").toString();
        }

        String text() {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < rows.size(); i++) {
                if (i > 0) sb.append(sep);
                sb.append(line(rows.get(i)));
            }
            return sb.toString();
        }

        int added() {
            int n = 0;
            for (Row r : rows) if (r.orig < 0) n++;
            return n;
        }

        int modified() {
            int n = 0;
            for (Row r : rows) if (r.orig >= 0 && !r.changed.isEmpty()) n++;
            return n;
        }
    }

    private final Config config;
    private final History history;
    private final Path cacheDir;
    private final DatBridge bridge;
    private final Map<String, Table> tables = new LinkedHashMap<>();

    public DatStore(Config config, History history, Path home) {
        this(config, history, home, home.resolve("cache"));
    }

    /** {@code cacheRoot} is the project's cache folder: decoded tables depend on its client. */
    public DatStore(Config config, History history, Path home, Path cacheRoot) {
        this.config = config;
        this.history = history;
        this.cacheDir = cacheRoot.resolve("dat");
        this.bridge = new DatBridge(config, home, home.resolve("data").resolve("dat-bridge.log"), history.dir().resolve("structures"));
    }

    private Path systemDir() {
        return config.clientDir().resolve("system");
    }

    private Path datFile(String name) {
        if (name == null || !name.toLowerCase(Locale.ROOT).endsWith(".dat") || name.contains("/") || name.contains("\\") || name.contains(".."))
            throw new ApiError(400, tr("file: имя .dat из папки system"));
        Path p = systemDir().resolve(name);
        if (!Files.isRegularFile(p)) throw new ApiError(404, tr("Нет файла {0}", name));
        String why = unsupported(name);
        if (why != null) throw new ApiError(422, why);
        return p;
    }

    String unsupported(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        if (n.equals("ridedata.dat") && !config.chronicle().equals("CT2.6 HighFive")) return null;
        return hasLearned(name) ? null : UNSUPPORTED.get(n);
    }

    // ---------------------------------------------------------------- learned structures

    DatBridge bridge() {
        return bridge;
    }

    Path learnedFile(String name) {
        return bridge.structures.resolve(name.toLowerCase(Locale.ROOT) + ".xml");
    }

    boolean hasLearned(String name) {
        return Files.isRegularFile(learnedFile(name));
    }

    /** Which structure a decoded text was made with; empty = the usual one, so the cache of older versions stays valid. */
    private String structure(String name) {
        String s = config.chronicle().equals(Config.DEFAULT_CHRONICLE) ? "" : "c" + Integer.toHexString(config.chronicle().hashCode());
        try {
            Path l = learnedFile(name);
            if (Files.isRegularFile(l)) s += "s" + Long.toHexString(Files.getLastModifiedTime(l).toMillis());
        } catch (IOException ignored) {
            // no learned structure
        }
        return s;
    }

    /** Text of any .dat (also one outside the client) as a table; the structure learned for its name is tried first. */
    Table read(Path file, boolean learned) throws Exception {
        Files.createDirectories(cacheDir);
        Path tmp = cacheDir.resolve(file.getFileName() + ".read-" + System.nanoTime() + ".tmp");
        try {
            bridge.run(learned, null, "decode", config.chronicle(), file.toString(), tmp.toString());
            return parse(file.getFileName().toString(), Files.size(file), 0, Files.readString(tmp, StandardCharsets.UTF_8));
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static String[] info(String name) {
        String base = name.toLowerCase(Locale.ROOT).replaceAll("\\.dat$", "");
        for (String[] i : INFO) if (i[0].equals(base)) return i;
        // the same table in another language: itemname-ru, itemname-eu
        String other = base.replaceAll("-[a-z]{1,3}$", "-e");
        if (!other.equals(base)) for (String[] i : INFO) if (i[0].equals(other)) return i;
        return null;
    }

    // ---------------------------------------------------------------- list

    public Map<String, Object> files() throws IOException {
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("problem", bridge.problem());
        List<Map<String, Object>> out = new ArrayList<>();
        Path sys = systemDir();
        if (Files.isDirectory(sys)) {
            try (Stream<Path> s = Files.list(sys)) {
                for (Path p : s.filter(f -> f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".dat"))
                        .sorted(Comparator.comparing(f -> f.getFileName().toString().toLowerCase(Locale.ROOT))).toList()) {
                    String name = p.getFileName().toString();
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("name", name);
                    m.put("size", Files.size(p));
                    String[] inf = info(name);
                    m.put("title", inf == null ? null : inf[1]);
                    m.put("group", inf == null ? tr("Прочее") : inf[2]);
                    m.put("unsupported", unsupported(name));
                    if (hasLearned(name)) m.put("learned", true);
                    Table t;
                    synchronized (tables) {
                        t = tables.get(name);
                    }
                    m.put("dirty", t != null && t.dirty);
                    out.add(m);
                }
            }
        }
        res.put("files", out);
        return res;
    }

    // ---------------------------------------------------------------- open / parse

    private Table table(String name) throws Exception {
        Path f = datFile(name);
        long size = Files.size(f);
        long mtime = Files.getLastModifiedTime(f).toMillis();
        String structure = structure(name);
        synchronized (tables) {
            Table t = tables.get(name);
            if (t != null && (t.dirty || (t.size == size && t.mtime == mtime && t.structure.equals(structure)))) return t;
        }
        Path cached = cacheDir.resolve(name + "__" + size + "_" + mtime + (structure.isEmpty() ? "" : "_" + structure) + ".txt");
        if (!Files.isRegularFile(cached)) {
            Files.createDirectories(cacheDir);
            Path tmp = cacheDir.resolve(name + ".decode-" + System.nanoTime() + ".tmp");
            try {
                bridge.run("decode", config.chronicle(), f.toString(), tmp.toString());
                l2studio.core.Fs.replace(tmp, cached);
            } finally {
                Files.deleteIfExists(tmp);
            }
            purgeOldCache(name, cached);
        }
        Table t = parse(name, size, mtime, Files.readString(cached, StandardCharsets.UTF_8));
        t.structure = structure;
        synchronized (tables) {
            tables.put(name, t);
            // keep memory bounded: at most 4 clean tables
            List<String> clean = new ArrayList<>();
            for (Map.Entry<String, Table> e : tables.entrySet()) if (!e.getValue().dirty && !e.getKey().equals(name)) clean.add(e.getKey());
            while (clean.size() > 3) tables.remove(clean.remove(0));
        }
        return t;
    }

    private void purgeOldCache(String name, Path keep) throws IOException {
        try (Stream<Path> s = Files.list(cacheDir)) {
            for (Path p : s.toList()) {
                String n = p.getFileName().toString();
                if (n.startsWith(name + "__") && !p.equals(keep)) Files.deleteIfExists(p);
            }
        }
    }

    static Table parse(String name, long size, long mtime, String text) {
        String sep = text.contains("\r\n") ? "\r\n" : "\n";
        String[] lines = text.isEmpty() ? new String[0] : text.split(sep, -1);
        String tag = null;
        List<String> columns = new ArrayList<>();
        Map<String, Integer> idx = new HashMap<>();
        List<String[]> keysPer = new ArrayList<>();
        List<String[]> valsPer = new ArrayList<>();
        for (int li = 0; li < lines.length; li++) {
            String l = lines[li];
            if (li == lines.length - 1 && l.isEmpty()) break;
            String[] f = l.split("\t", -1);
            if (f.length < 2 || !f[0].endsWith("_begin")) throw new ApiError(422, tr("{0}: строка {1} не в формате записи", name, li + 1));
            String t = f[0].substring(0, f[0].length() - 6);
            if (!f[f.length - 1].equals(t + "_end")) throw new ApiError(422, tr("{0}: строка {1} без {2}_end", name, li + 1, t));
            if (tag == null) tag = t;
            else if (!tag.equals(t)) throw new ApiError(422, tr("{0}: разные типы записей ({1}, {2}) — пока не поддерживается", name, tag, t));
            String[] ks = new String[f.length - 2];
            String[] vs = new String[f.length - 2];
            for (int i = 1; i < f.length - 1; i++) {
                int eq = f[i].indexOf('=');
                if (eq <= 0) throw new ApiError(422, tr("{0}: строка {1}, поле без '='", name, li + 1));
                ks[i - 1] = f[i].substring(0, eq);
                vs[i - 1] = f[i].substring(eq + 1);
                if (!idx.containsKey(ks[i - 1])) {
                    // insert a new column right after the previous key of this record, keeps natural order
                    int pos = i - 1 == 0 ? 0 : idx.get(ks[i - 2]) + 1;
                    columns.add(pos, ks[i - 1]);
                    idx.clear();
                    for (int c = 0; c < columns.size(); c++) idx.put(columns.get(c), c);
                }
            }
            keysPer.add(ks);
            valsPer.add(vs);
        }
        List<Row> rows = new ArrayList<>(keysPer.size());
        for (int r = 0; r < keysPer.size(); r++) {
            String[] ks = keysPer.get(r);
            String[] vs = valsPer.get(r);
            String[] vals = new String[columns.size()];
            int[] order = new int[ks.length];
            for (int i = 0; i < ks.length; i++) {
                int c = idx.get(ks[i]);
                if (vals[c] != null) throw new ApiError(422, tr("{0}: поле {1} повторяется в записи {2}", name, ks[i], r + 1));
                vals[c] = vs[i];
                order[i] = c;
            }
            rows.add(new Row(vals, order, r));
        }
        Table t = new Table(name, size, mtime, tag == null ? "rec" : tag, columns, rows);
        t.sep = sep;
        // the table must reproduce the engine text exactly, otherwise editing is unsafe
        String back = t.text();
        String norm = text.endsWith(sep) ? text.substring(0, text.length() - sep.length()) : text;
        if (!back.equals(norm)) throw new ApiError(500, tr("{0}: таблица не воспроизводит текст 1:1 — редактирование заблокировано", name));
        return t;
    }

    public Map<String, Object> open(String name) throws Exception {
        Table t = table(name);
        synchronized (t) {
            return describe(t);
        }
    }

    private Map<String, Object> describe(Table t) throws IOException {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("file", t.file);
        m.put("tag", t.tag);
        m.put("columns", t.columns);
        m.put("total", t.rows.size());
        m.put("dirty", t.dirty);
        m.put("modified", t.modified());
        m.put("added", t.added());
        m.put("deleted", t.deleted);
        Path f = systemDir().resolve(t.file);
        boolean stale = Files.isRegularFile(f) && (Files.size(f) != t.size || Files.getLastModifiedTime(f).toMillis() != t.mtime);
        m.put("stale", stale);
        String[] inf = info(t.file);
        m.put("title", inf == null ? null : inf[1]);
        return m;
    }

    // ---------------------------------------------------------------- read API for other modules

    /** Selected columns of every record (null = record has no such field), plus a stamp that changes with the data. */
    public record Projection(String file, List<String[]> rows, String stamp, boolean dirty) {
    }

    public boolean isDirty(String name) {
        synchronized (tables) {
            Table t = tables.get(name);
            return t != null && t.dirty;
        }
    }

    public boolean exists(String name) {
        return Files.isRegularFile(systemDir().resolve(name)) && unsupported(name) == null;
    }

    private final Map<String, String> unread = new java.util.concurrent.ConcurrentHashMap<>(); // file → stamp of the state that could not be read

    /**
     * The file is there and its structure is understood. A client of another chronicle or with a file changed by an add-on
     * must not stop the sections of the server: they go on without the client's part until the file is studied.
     */
    public boolean readable(String name) throws Exception {
        if (!exists(name)) return false;
        String s = stamp(name);
        if (s.equals(unread.get(name))) return false;
        try {
            table(name);
            unread.remove(name);
            return true;
        } catch (ApiError e) {
            unread.put(name, s);
            return false;
        }
    }

    /** Files the sections wanted and could not read. */
    public java.util.Set<String> unread() {
        return new TreeSet<>(unread.keySet());
    }

    /** Changes when the data a projection would return changes; never loads the table. */
    public String stamp(String name) throws IOException {
        Table t;
        synchronized (tables) {
            t = tables.get(name);
        }
        if (t != null && t.dirty) return t.size + "_" + t.mtime + "_" + t.version;
        Path f = systemDir().resolve(name);
        if (!Files.isRegularFile(f)) return "none";
        return Files.size(f) + "_" + Files.getLastModifiedTime(f).toMillis() + "_0" + structure(name);
    }

    public Projection project(String name, String... fields) throws Exception {
        Table t = table(name);
        synchronized (t) {
            int[] cols = new int[fields.length];
            for (int k = 0; k < fields.length; k++) {
                Integer c = t.colIndex.get(fields[k]);
                cols[k] = c == null ? -1 : c;
            }
            List<String[]> out = new ArrayList<>(t.rows.size());
            for (Row r : t.rows) {
                String[] v = new String[fields.length];
                for (int k = 0; k < cols.length; k++) v[k] = cols[k] < 0 ? null : r.vals[cols[k]];
                out.add(v);
            }
            return new Projection(name, out, t.size + "_" + t.mtime + "_" + (t.dirty ? t.version : 0), t.dirty);
        }
    }

    // ---------------------------------------------------------------- rows / search

    public Map<String, Object> rows(String name, String q, String sort, boolean desc, boolean onlyChanged, int offset, int limit) throws Exception {
        Table t = table(name);
        synchronized (t) {
            String key = (q == null ? "" : q) + "\u0001" + sort + "\u0001" + desc + "\u0001" + onlyChanged;
            if (t.view == null || !key.equals(t.cacheKey)) {
                t.view = buildView(t, q, sort, desc, onlyChanged);
                t.cacheKey = key;
            }
            int[] v = t.view;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("total", v.length);
            m.put("all", t.rows.size());
            List<Map<String, Object>> out = new ArrayList<>();
            int end = Math.min(v.length, Math.max(0, offset) + Math.max(1, Math.min(limit, 1000)));
            for (int i = Math.max(0, offset); i < end; i++) out.add(rowJson(t, v[i]));
            m.put("offset", offset);
            m.put("rows", out);
            return m;
        }
    }

    /** One record with its own field order (records of one file may differ, e.g. weapongrp with two meshes). */
    public Map<String, Object> row(String name, int i) throws Exception {
        Table t = table(name);
        synchronized (t) {
            if (i < 0 || i >= t.rows.size()) throw new ApiError(404, tr("Нет записи {0}", i));
            Map<String, Object> m = rowJson(t, i);
            List<Integer> order = new ArrayList<>();
            for (int c : t.rows.get(i).order) order.add(c);
            m.put("order", order);
            return m;
        }
    }

    private static Map<String, Object> rowJson(Table t, int i) {
        Row r = t.rows.get(i);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("i", i);
        m.put("orig", r.orig);
        m.put("vals", Arrays.asList(r.vals));
        m.put("changed", new ArrayList<>(r.changed));
        return m;
    }

    private static int[] buildView(Table t, String q, String sort, boolean desc, boolean onlyChanged) {
        Matcher mt = Matcher.of(t, q);
        List<Integer> res = new ArrayList<>();
        for (int i = 0; i < t.rows.size(); i++) {
            Row r = t.rows.get(i);
            if (onlyChanged && r.orig >= 0 && r.changed.isEmpty()) continue;
            if (mt.test(r)) res.add(i);
        }
        Integer sc = sort == null ? null : t.colIndex.get(sort);
        if (sc != null) {
            boolean numeric = true;
            for (int i : res) {
                String v = t.rows.get(i).vals[sc];
                if (v != null && !v.isEmpty() && parseNum(v) == null) {
                    numeric = false;
                    break;
                }
            }
            Comparator<Integer> cmp;
            final int col = sc;
            if (numeric) {
                cmp = Comparator.comparingDouble(i -> {
                    Double d = parseNum(t.rows.get(i).vals[col]);
                    return d == null ? Double.NEGATIVE_INFINITY : d;
                });
            } else {
                cmp = Comparator.comparing(i -> {
                    String v = t.rows.get(i).vals[col];
                    return v == null ? "" : v.toLowerCase(Locale.ROOT);
                });
            }
            if (desc) cmp = cmp.reversed();
            res.sort(cmp);
        }
        int[] out = new int[res.size()];
        for (int i = 0; i < out.length; i++) out[i] = res.get(i);
        return out;
    }

    static Double parseNum(String v) {
        if (v == null || v.isEmpty()) return null;
        char c = v.charAt(0);
        if (!(c == '-' || (c >= '0' && c <= '9'))) return null;
        try {
            return Double.parseDouble(v);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Query syntax: words are AND-ed; each word is
     *   text        — any field contains text (case-insensitive)
     *   field=value — exact match (brackets of [string] values are optional)
     *   field:text  — field contains text
     *   field>n, field<n — numeric compare
     */
    private record Matcher(List<java.util.function.Predicate<Row>> preds) {
        static Matcher of(Table t, String q) {
            List<java.util.function.Predicate<Row>> ps = new ArrayList<>();
            if (q != null) {
                for (String w : q.trim().split("\\s+")) {
                    if (w.isEmpty()) continue;
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("^([A-Za-z_][\\w]*)([=:<>])(.*)$").matcher(w);
                    Integer col = m.matches() ? t.colIndex.get(m.group(1)) : null;
                    if (col != null) {
                        final int c = col;
                        String op = m.group(2);
                        String val = m.group(3).toLowerCase(Locale.ROOT);
                        switch (op) {
                            case "=" -> ps.add(r -> r.vals[c] != null && (r.vals[c].equalsIgnoreCase(val) || r.vals[c].equalsIgnoreCase("[" + val + "]")));
                            case ":" -> ps.add(r -> r.vals[c] != null && r.vals[c].toLowerCase(Locale.ROOT).contains(val));
                            default -> {
                                Double n = parseNum(val);
                                if (n == null) {
                                    ps.add(r -> false);
                                } else {
                                    boolean gt = op.equals(">");
                                    ps.add(r -> {
                                        Double x = parseNum(r.vals[c]);
                                        return x != null && (gt ? x > n : x < n);
                                    });
                                }
                            }
                        }
                    } else {
                        String lw = w.toLowerCase(Locale.ROOT);
                        ps.add(r -> {
                            for (String v : r.vals) if (v != null && v.toLowerCase(Locale.ROOT).contains(lw)) return true;
                            return false;
                        });
                    }
                }
            }
            return new Matcher(ps);
        }

        boolean test(Row r) {
            for (var p : preds) if (!p.test(r)) return false;
            return true;
        }
    }

    // ---------------------------------------------------------------- edit draft

    /**
     * ops, applied in order (row = current index in the draft):
     *   {op:"set", row, field, value}   {op:"dup", row}   {op:"del", row}
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> edit(String name, List<Object> ops) throws Exception {
        Table t = table(name);
        synchronized (t) {
            // validate everything first, then apply: either all ops or none
            List<Row> work = new ArrayList<>(t.rows.size() + 16);
            Map<Row, Row> clones = new HashMap<>();
            work.addAll(t.rows);
            int deleted = 0;
            Integer lastRow = null;
            for (Object o : ops) {
                if (!(o instanceof Map)) throw new ApiError(400, tr("ops: список объектов"));
                Map<String, Object> op = (Map<String, Object>) o;
                int row = op.get("row") instanceof Integer i ? i : -1;
                if (row < 0 || row >= work.size()) throw new ApiError(400, tr("row вне диапазона: {0}", op.get("row")));
                switch (String.valueOf(op.get("op"))) {
                    case "set" -> {
                        String field = String.valueOf(op.get("field"));
                        Integer c = t.colIndex.get(field);
                        if (c == null) throw new ApiError(400, tr("Нет поля {0}", field));
                        if (!(op.get("value") instanceof String v)) throw new ApiError(400, tr("value: строка"));
                        if (v.indexOf('\t') >= 0 || v.indexOf('\n') >= 0 || v.indexOf('\r') >= 0)
                            throw new ApiError(400, tr("Табуляция и перенос строки в значении недопустимы"));
                        Row r = work.get(row);
                        if (r.vals[c] == null) throw new ApiError(400, tr("У записи {0} нет поля {1} (структура записи этого не допускает)", row, field));
                        String old = r.vals[c];
                        if ((old.startsWith("[") && old.endsWith("]")) && !(v.startsWith("[") && v.endsWith("]")))
                            throw new ApiError(400, tr("{0}: строковое значение пишется в [квадратных скобках]", field));
                        if ((old.startsWith("{") && old.endsWith("}")) && !(v.startsWith("{") && v.endsWith("}")))
                            throw new ApiError(400, tr("{0}: список пишется в {фигурных скобках}", field));
                        if (parseNum(old) != null && parseNum(v) == null)
                            throw new ApiError(400, tr("{0}: ожидается число, получено «{1}»", field, v));
                        Row w = clones.get(r);
                        if (w == null) {
                            w = new Row(r.vals.clone(), r.order, r.orig);
                            w.changed = new TreeSet<>(r.changed);
                            clones.put(r, w);
                            clones.put(w, w);
                            work.set(row, w);
                        }
                        w.vals[c] = v;
                        w.changed.add(c);
                    }
                    case "dup" -> {
                        Row n = work.get(row).copyAsNew();
                        clones.put(n, n);
                        work.add(row + 1, n);
                        lastRow = row + 1;
                    }
                    case "copy" -> {
                        int to = op.get("to") instanceof Integer i ? i : -1;
                        if (to < 0 || to > work.size()) throw new ApiError(400, tr("to вне диапазона: {0}", op.get("to")));
                        Row n = work.get(row).copyAsNew();
                        clones.put(n, n);
                        work.add(to, n);
                        lastRow = to;
                    }
                    case "del" -> {
                        Row r = work.remove(row);
                        if (r.orig >= 0) deleted++;
                    }
                    default -> throw new ApiError(400, "op: set | dup | del");
                }
            }
            t.rows.clear();
            t.rows.addAll(work);
            t.deleted += deleted;
            t.dirty = true;
            t.version++;
            t.view = null;
            t.cacheKey = null;
            Map<String, Object> m = describe(t);
            m.put("lastRow", lastRow);
            return m;
        }
    }

    public Map<String, Object> discard(String name) throws Exception {
        synchronized (tables) {
            tables.remove(name);
        }
        return open(name);
    }

    // ---------------------------------------------------------------- save

    public Map<String, Object> save(String name) throws Exception {
        Table t = table(name);
        synchronized (t) {
            if (!t.dirty) throw new ApiError(400, tr("Нет изменений"));
            if (Env.clientRunning()) throw new ApiError(409, tr("Клиент L2 запущен — закройте его, файл занят игрой"));
            Path live = datFile(name);
            if (Files.size(live) != t.size || Files.getLastModifiedTime(live).toMillis() != t.mtime)
                throw new ApiError(409, tr("Файл изменился на диске после открытия. Сбросьте правки и откройте заново"));

            String structure = structure(name);
            if (!structure.equals(t.structure)) throw new ApiError(409, tr("Структура файла изменилась после открытия. Сбросьте правки и откройте заново"));

            String text = t.text();
            Path work = cacheDir.resolve("work").resolve(name + "-" + System.currentTimeMillis());
            Files.createDirectories(work);
            try {
                Path in = work.resolve("in.txt");
                Files.writeString(in, text, StandardCharsets.UTF_8);
                Path out = work.resolve("out");
                Map<String, Object> r = bridge.run("build", config.chronicle(), in.toString(), live.toString(), out.toString());
                Path built = out.resolve(live.getFileName().toString());
                String check = Files.readString(out.resolve("check.txt"), StandardCharsets.UTF_8);

                // verification: same record count, untouched records identical, edited ones reported
                Table back = parse(name, 0, 0, check);
                if (back.rows.size() != t.rows.size())
                    throw new ApiError(500, tr("Проверка не прошла: записей {0} вместо {1}. Файл НЕ изменён", back.rows.size(), t.rows.size()));
                List<String> normalized = new ArrayList<>();
                for (int i = 0; i < t.rows.size(); i++) {
                    Row a = t.rows.get(i);
                    String la = t.line(a);
                    String lb = back.line(back.rows.get(i));
                    if (la.equals(lb)) continue;
                    if (a.orig >= 0 && a.changed.isEmpty())
                        throw new ApiError(500, tr("Проверка не прошла: изменилась нетронутая запись #{0}. Файл НЕ изменён", i));
                    if (normalized.size() < 20) normalized.add("#" + i);
                }

                boolean namesChanged = false;
                List<Map<String, Object>> entries = new ArrayList<>();
                String what = describeChange(t);
                if (Boolean.TRUE.equals(r.get("namesChanged"))) {
                    Path names = systemDir().resolve("L2GameDataName.dat");
                    Path newNames = out.resolve("L2GameDataName.dat");
                    // HF has no names table; a new one is never created, only an existing one updated
                    if (!Files.isRegularFile(names))
                        throw new ApiError(500, tr("Движок хочет создать L2GameDataName.dat, которого нет в клиенте. Файл НЕ изменён"));
                    entries.add(history.write(names, "dat", "save", tr("L2GameDataName.dat (новые имена для {0})", name),
                            f -> History.restoreInPlace(newNames, f)));
                    namesChanged = true;
                }
                entries.add(history.write(live, "dat", "save", name + ": " + what, f -> History.restoreInPlace(built, f)));

                // the read-back text is now the truth: cache it under the new stamp, drop the draft
                long size = Files.size(live);
                long mtime = Files.getLastModifiedTime(live).toMillis();
                Path cached = cacheDir.resolve(name + "__" + size + "_" + mtime + (structure.isEmpty() ? "" : "_" + structure) + ".txt");
                Files.writeString(cached, check, StandardCharsets.UTF_8);
                purgeOldCache(name, cached);
                synchronized (tables) {
                    tables.remove(name);
                }
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("saved", true);
                m.put("summary", what);
                m.put("namesChanged", namesChanged);
                m.put("normalized", normalized);
                m.put("history", entries);
                return m;
            } finally {
                deleteTree(work);
            }
        }
    }

    private static String describeChange(Table t) {
        List<String> p = new ArrayList<>();
        int mod = t.modified(), add = t.added();
        if (mod > 0) p.add(tr("изменено {0}", mod));
        if (add > 0) p.add(tr("добавлено {0}", add));
        if (t.deleted > 0) p.add(tr("удалено {0}", t.deleted));
        return p.isEmpty() ? tr("без изменений") : String.join(", ", p);
    }

    private static void deleteTree(Path dir) {
        try (Stream<Path> s = Files.walk(dir)) {
            s.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (IOException ignored) {
                    // temp leftovers are harmless
                }
            });
        } catch (IOException ignored) {
            // nothing to clean
        }
    }

    // ---------------------------------------------------------------- records for change packs

    /** Files whose records have a known unique key; only these can go into a change pack. */
    private static final Map<String, String[]> PACK_KEYS = Map.of(
            "itemname-e", new String[]{"id"},
            "weapongrp", new String[]{"object_id"},
            "armorgrp", new String[]{"object_id"},
            "etcitemgrp", new String[]{"object_id"},
            "recipe-c", new String[]{"id"},
            "npcname-e", new String[]{"id"},
            "npcgrp", new String[]{"npc_id"},
            "skillname-e", new String[]{"skill_id", "skill_level"},
            "skillgrp", new String[]{"skill_id", "skill_level"});

    /** One record of a pack: key, the line before the author's edit (null = new) and after it. */
    public record Rec(String key, String before, String after) {
    }

    public boolean packable(String name) {
        return PACK_KEYS.containsKey(name.toLowerCase(Locale.ROOT).replaceAll("\\.dat$", ""));
    }

    private String[] keyFields(String name) {
        String[] k = PACK_KEYS.get(name.toLowerCase(Locale.ROOT).replaceAll("\\.dat$", ""));
        if (k == null) throw new ApiError(422, tr("{0}: записи этого файла пока нельзя класть в пакет", name));
        return k;
    }

    /** "tag_begin\tk=v\t...\ttag_end" → ordered field map; null if the line is not one record. */
    static Map<String, String> parseLine(String line) {
        if (line == null || line.length() > 200_000) return null;
        String[] f = line.split("\t", -1);
        if (f.length < 3 || !f[0].endsWith("_begin")) return null;
        String tag = f[0].substring(0, f[0].length() - 6);
        if (!f[f.length - 1].equals(tag + "_end")) return null;
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 1; i < f.length - 1; i++) {
            int eq = f[i].indexOf('=');
            if (eq <= 0) return null;
            if (m.put(f[i].substring(0, eq), f[i].substring(eq + 1)) != null) return null;
        }
        return m;
    }

    static String keyOf(String[] fields, Map<String, String> rec) {
        StringBuilder sb = new StringBuilder();
        for (String f : fields) {
            String v = rec.get(f);
            if (v == null) return null;
            if (sb.length() > 0) sb.append(':');
            sb.append(v);
        }
        return sb.toString();
    }

    /** key → record line of a decoded text; null if the file has a duplicate key (then it cannot be packed safely). */
    public Map<String, String> records(String name, String text) {
        String[] kf = keyFields(name);
        Map<String, String> out = new LinkedHashMap<>();
        for (String line : text.split("\r?\n")) {
            if (line.isEmpty()) continue;
            Map<String, String> rec = parseLine(line);
            if (rec == null) continue;
            String k = keyOf(kf, rec);
            if (k == null || out.put(k, line) != null) return null;
        }
        return out;
    }

    /** Decoded text of the file as it is on disk now (the cache is shared with the table view). */
    public String liveText(String name) throws Exception {
        Path f = datFile(name);
        long size = Files.size(f), mtime = Files.getLastModifiedTime(f).toMillis();
        Path cached = cacheDir.resolve(name + "__" + size + "_" + mtime + ".txt");
        if (!Files.isRegularFile(cached)) {
            table(name); // fills the cache; a draft in memory does not matter, the file on disk is decoded
            if (!Files.isRegularFile(cached)) decodeTo(f, cached);
        }
        return Files.readString(cached, StandardCharsets.UTF_8);
    }

    /** Decoded text of a backup copy (its file name carries a stamp, the engine needs the real name). */
    public String backupText(String name, Path backup) throws Exception {
        Path cached = cacheDir.resolve("backups").resolve(backup.getFileName() + ".txt");
        if (!Files.isRegularFile(cached)) {
            Path tmpDir = cacheDir.resolve("work").resolve("bk-" + System.nanoTime());
            Files.createDirectories(tmpDir);
            try {
                Path copy = tmpDir.resolve(name);
                Files.copy(backup, copy);
                Files.createDirectories(cached.getParent());
                decodeTo(copy, cached);
            } finally {
                deleteTree(tmpDir);
            }
        }
        return Files.readString(cached, StandardCharsets.UTF_8);
    }

    private void decodeTo(Path dat, Path target) throws Exception {
        Files.createDirectories(cacheDir);
        Path tmp = cacheDir.resolve(target.getFileName() + ".decode-" + System.nanoTime() + ".tmp");
        try {
            bridge.run("decode", config.chronicle(), dat.toString(), tmp.toString());
            l2studio.core.Fs.replace(tmp, target);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /**
     * How a record of a pack relates to this file: "same", "ok" (equals the pack's "before"), "new", "conflict",
     * or "blocked:reason" (the record's structure does not fit the target file).
     */
    public String recordState(String name, Rec rec) throws Exception {
        String[] kf = keyFields(name);
        Map<String, String> want = parseLine(rec.after());
        if (want == null || keyOf(kf, want) == null || !keyOf(kf, want).equals(rec.key())) return tr("blocked:запись повреждена");
        if (rec.before() != null && parseLine(rec.before()) == null) return tr("blocked:запись повреждена");
        Table t = table(name);
        synchronized (t) {
            if (!rec.after().startsWith(t.tag + "_begin")) return tr("blocked:другой тип записей");
            Row at = null;
            for (Row r : t.rows) {
                if (rec.key().equals(keyOf(kf, rowMap(t, r)))) {
                    at = r;
                    break;
                }
            }
            if (at == null) return donor(t, want) == null ? tr("blocked:в вашем файле нет записи с такой структурой") : (rec.before() == null ? "new" : "conflict");
            String line = t.line(at);
            if (line.equals(rec.after())) return "same";
            List<String> ks = new ArrayList<>();
            for (int c : at.order) ks.add(t.columns.get(c));
            if (!ks.equals(new ArrayList<>(want.keySet()))) return tr("blocked:структура записи не совпадает с вашим клиентом");
            return rec.before() != null && line.equals(rec.before()) ? "ok" : "conflict";
        }
    }

    private static Map<String, String> rowMap(Table t, Row r) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int c : r.order) m.put(t.columns.get(c), r.vals[c]);
        return m;
    }

    /** A record of this table with exactly the field set (and order) of {@code want}, used as a template for a new one. */
    private static Integer donor(Table t, Map<String, String> want) {
        List<String> ks = new ArrayList<>(want.keySet());
        for (int i = 0; i < t.rows.size(); i++) {
            Row r = t.rows.get(i);
            if (r.order.length != ks.size()) continue;
            boolean same = true;
            for (int j = 0; j < ks.size() && same; j++) same = t.columns.get(r.order[j]).equals(ks.get(j));
            if (same) return i;
        }
        return null;
    }

    /**
     * Writes records of a pack into the file: one draft, one verified save, one journal entry. Either everything is
     * written or nothing. Refuses when the table has unsaved edits of the person (they would be mixed in).
     */
    public Map<String, Object> applyRecords(String name, List<Rec> recs) throws Exception {
        String[] kf = keyFields(name);
        Table t0 = table(name);
        synchronized (t0) {
            if (t0.dirty) throw new ApiError(409, tr("{0}: в таблице «Данные (DAT)» есть несохранённые правки — сохраните или сбросьте их", name));
            try {
                for (Rec rec : recs) {
                    Map<String, String> want = parseLine(rec.after());
                    if (want == null || !rec.key().equals(keyOf(kf, want))) throw new ApiError(422, tr("{0}: запись {1} повреждена", name, rec.key()));
                    Table t = table(name);
                    int at = -1;
                    for (int i = 0; i < t.rows.size() && at < 0; i++) if (rec.key().equals(keyOf(kf, rowMap(t, t.rows.get(i))))) at = i;
                    List<Object> ops = new ArrayList<>();
                    if (at < 0) {
                        Integer d = donor(t, want);
                        if (d == null) throw new ApiError(422, tr("{0}: для новой записи {1} нет подходящей структуры в вашем файле", name, rec.key()));
                        int to = insertAt(t, kf, rec.key());
                        ops.add(Map.of("op", "copy", "row", d, "to", to));
                        at = to;
                        Row donorRow = t.rows.get(d);
                        for (Map.Entry<String, String> e : want.entrySet()) {
                            if (!e.getValue().equals(donorRow.vals[t.colIndex.get(e.getKey())]))
                                ops.add(Map.of("op", "set", "row", at, "field", e.getKey(), "value", e.getValue()));
                        }
                    } else {
                        Row r = t.rows.get(at);
                        List<String> ks = new ArrayList<>();
                        for (int c : r.order) ks.add(t.columns.get(c));
                        if (!ks.equals(new ArrayList<>(want.keySet()))) throw new ApiError(422, tr("{0}: структура записи {1} не совпадает с вашим клиентом", name, rec.key()));
                        for (Map.Entry<String, String> e : want.entrySet()) {
                            if (!e.getValue().equals(r.vals[t.colIndex.get(e.getKey())]))
                                ops.add(Map.of("op", "set", "row", at, "field", e.getKey(), "value", e.getValue()));
                        }
                    }
                    if (!ops.isEmpty()) edit(name, ops);
                }
                Table t = table(name);
                if (!t.dirty) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("saved", false);
                    m.put("history", List.of());
                    return m;
                }
                return save(name);
            } catch (Exception e) {
                synchronized (tables) {
                    tables.remove(name);
                }
                throw e;
            }
        }
    }

    /** Position for a new record: after the last record whose numeric key is smaller, else at the end. */
    private static int insertAt(Table t, String[] kf, String key) {
        long[] nk = numKey(key);
        if (nk == null) return t.rows.size();
        int pos = 0;
        for (int i = 0; i < t.rows.size(); i++) {
            String k = keyOf(kf, rowMap(t, t.rows.get(i)));
            long[] ck = k == null ? null : numKey(k);
            if (ck == null) return t.rows.size();
            if (java.util.Arrays.compare(ck, nk) < 0) pos = i + 1;
        }
        return pos;
    }

    private static long[] numKey(String key) {
        String[] p = key.split(":");
        long[] out = new long[p.length];
        try {
            for (int i = 0; i < p.length; i++) out[i] = Long.parseLong(p[i]);
        } catch (NumberFormatException e) {
            return null;
        }
        return out;
    }

    // ---------------------------------------------------------------- history hooks

    /** After undo of a dat: clean tables are reloaded lazily (stamp changed); drafts are kept and shown as stale. */
    public void fileChanged(Path file) {
        String n = file.getFileName().toString();
        synchronized (tables) {
            Table t = tables.get(n);
            if (t != null && !t.dirty) tables.remove(n);
            if (n.equalsIgnoreCase("L2GameDataName.dat")) tables.values().removeIf(x -> !x.dirty);
        }
    }
}

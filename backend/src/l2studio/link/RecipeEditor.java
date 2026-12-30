// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.Env;
import l2studio.core.History;
import l2studio.dat.DatStore;
import l2studio.http.WebServer.ApiError;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * data/Recipes.xml as RecipeData / RecipeManager of L2J Mobius HF use it. A recipe is learnt from the scroll item whose
 * id is recipeId (handler "Recipes"), needs Create Item (dwarven, skill 172) or Create Common Item (1320) of at least
 * craftLevel, takes the ingredients and statUse MP/HP, succeeds with successRate %, and gives the production — or, with
 * productionRare, the masterwork with rarity × CraftMasterworkChanceRate % (only when CraftMasterwork = True or the rare
 * item is the product itself). The server validates against xsd/Recipes.xsd, but a schema error only goes to its log:
 * the recipe still loads. List with checks (incl. that schema), edit, create, delete, and the client's Recipe-c.dat
 * (the recipe book) compared and written.
 */
public final class RecipeEditor {
    static final String FILE = "Recipes.xml";
    static final String CLIENT = "Recipe-c.dat";
    static final int SKILL_DWARVEN = 172;
    static final int SKILL_COMMON = 1320;
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_ .'()+-]{1,80}");

    private final Path data;
    private final ItemIndex items;
    private final SkillIndex skills;
    private final DatStore dat;
    private final History history;

    public RecipeEditor(Path data, ItemIndex items, SkillIndex skills, DatStore dat, History history) {
        this.data = data;
        this.items = items;
        this.skills = skills;
        this.dat = dat;
        this.history = history;
    }

    /** One parsed recipe. */
    static final class R {
        int ord, id, recipeId, level, success;
        String name, type;
        int[] prod;
        int[] rare; // id, count, rarity
        final List<int[]> in = new ArrayList<>();
        final Map<String, Integer> use = new LinkedHashMap<>();
        final Map<String, Integer> alt = new LinkedHashMap<>();
        int line, endLine;
        final List<Map<String, Object>> issues = new ArrayList<>();
    }

    private Path file() {
        return data.resolve(FILE);
    }

    private static String attr(String text, NpcEditor.El e, String name) {
        Matcher a = Pattern.compile("\\s" + Pattern.quote(name) + "\\s*=\\s*\"([^\"]*)\"").matcher(text);
        a.region(e.start, e.openEnd);
        return a.find() ? NpcEditor.unesc(a.group(1).trim()) : null;
    }

    private static int num(String s) {
        try {
            return s == null ? Integer.MIN_VALUE : Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return Integer.MIN_VALUE;
        }
    }

    static List<NpcEditor.El> itemEls(String text) {
        int start = text.indexOf("<list");
        if (start < 0) return List.of();
        NpcEditor.El root = NpcEditor.tree(text, start, text.length());
        List<NpcEditor.El> out = new ArrayList<>();
        for (NpcEditor.El k : root.kids) if (k.name.equalsIgnoreCase("item")) out.add(k);
        return out;
    }

    private static int lineOf(int[] starts, int off) {
        int lo = 0, hi = starts.length - 1;
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (starts[mid] <= off) lo = mid;
            else hi = mid - 1;
        }
        return lo + 1;
    }

    private static int[] lineStarts(String text) {
        List<Integer> l = new ArrayList<>();
        l.add(0);
        for (int i = 0; i < text.length(); i++) if (text.charAt(i) == '\n') l.add(i + 1);
        int[] a = new int[l.size()];
        for (int i = 0; i < a.length; i++) a[i] = l.get(i);
        return a;
    }

    static R parse(String text, NpcEditor.El e, int ord) {
        R r = new R();
        r.ord = ord;
        r.id = num(attr(text, e, "id"));
        r.recipeId = num(attr(text, e, "recipeId"));
        r.name = attr(text, e, "name");
        r.level = num(attr(text, e, "craftLevel"));
        r.type = attr(text, e, "type");
        r.success = num(attr(text, e, "successRate"));
        for (NpcEditor.El k : e.kids) {
            switch (k.name) {
                case "ingredient" -> r.in.add(new int[] {num(attr(text, k, "id")), num(attr(text, k, "count"))});
                case "production" -> r.prod = new int[] {num(attr(text, k, "id")), num(attr(text, k, "count"))};
                case "productionRare" -> r.rare = new int[] {num(attr(text, k, "id")), num(attr(text, k, "count")), num(attr(text, k, "rarity"))};
                case "statUse" -> r.use.put(String.valueOf(attr(text, k, "name")), num(attr(text, k, "value")));
                case "altStatChange" -> r.alt.put(String.valueOf(attr(text, k, "name")), num(attr(text, k, "value")));
                default -> {
                    // unknown child: the server ignores it
                }
            }
        }
        return r;
    }

    // ------------------------------------------------------------- loading + checks (cached)

    private record Loaded(String text, List<R> all, List<String> fileIssues, Map<Integer, String[]> client, String clientNote) {
    }

    private Loaded cache;
    private String cacheKey = "";

    private String key() throws Exception {
        Path f = file();
        return (Files.isRegularFile(f) ? Files.size(f) + "_" + Files.getLastModifiedTime(f).toMillis() : "none") + "|" + History.version + "|"
                + (dat.exists(CLIENT) ? dat.stamp(CLIENT) : "noclient");
    }

    private synchronized Loaded load() throws Exception {
        String k = key();
        if (cache != null && k.equals(cacheKey)) return cache;
        Path f = file();
        if (!Files.isRegularFile(f)) throw new ApiError(404, tr("Нет data/{0}", FILE));
        String text = Files.readString(f, StandardCharsets.UTF_8);
        List<R> all = new ArrayList<>();
        int[] ls = lineStarts(text);
        int ord = 0;
        for (NpcEditor.El e : itemEls(text)) {
            R r = parse(text, e, ord++);
            r.line = lineOf(ls, e.start);
            r.endLine = lineOf(ls, Math.max(e.start, e.end - 1));
            all.add(r);
        }
        List<String> fileIssues = new ArrayList<>();
        Map<Integer, String[]> client = null;
        String clientNote = null;
        try {
            if (!dat.exists(CLIENT)) clientNote = tr("В клиенте нет {0}", CLIENT);
            else client = clientRows();
        } catch (Exception ex) {
            clientNote = tr("Книга рецептов клиента не прочитана: {0}", ex.getMessage());
        }
        check(text, all, fileIssues, client);
        cache = new Loaded(text, all, fileIssues, client, clientNote);
        cacheKey = k;
        return cache;
    }

    /** Recipe-c.dat by recipe id: name, recipe_id, level, product_id, product_num, mp_consume, success_rate, material, row index. */
    private Map<Integer, String[]> clientRows() throws Exception {
        DatStore.Projection p = dat.project(CLIENT, "id", "name", "recipe_id", "level", "product_id", "product_num", "mp_consume", "success_rate", "material");
        Map<Integer, String[]> out = new HashMap<>();
        for (int i = 0; i < p.rows().size(); i++) {
            String[] v = p.rows().get(i);
            int id = num(v[0]);
            if (id == Integer.MIN_VALUE || out.containsKey(id)) continue;
            String[] w = java.util.Arrays.copyOf(v, v.length + 1);
            w[v.length] = Integer.toString(i);
            out.put(id, w);
        }
        return out;
    }

    static List<int[]> materials(String s) {
        List<int[]> out = new ArrayList<>();
        if (s == null) return out;
        Matcher m = Pattern.compile("\\{(\\d+);(\\d+)\\}").matcher(s);
        while (m.find()) out.add(new int[] {Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))});
        return out;
    }

    private static void issue(R r, String sev, String text) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sev", sev);
        m.put("text", text);
        r.issues.add(m);
    }

    private Map<Integer, Integer> craftLevels() throws Exception {
        Map<Integer, Integer> lv = new HashMap<>();
        for (Map<String, Object> s : skills.serverSkills()) {
            int id = (Integer) s.get("id");
            if (id == SKILL_DWARVEN || id == SKILL_COMMON) lv.put(id, (Integer) s.get("levels"));
        }
        return lv;
    }

    /** Errors of the server's own schema (xsd/Recipes.xsd) by line; never thrown — the server only logs them. */
    private List<int[]> xsdLines(String text, List<String> msgs) {
        List<int[]> out = new ArrayList<>();
        Path xsd = data.resolve("xsd").resolve("Recipes.xsd");
        if (!Files.isRegularFile(xsd)) return out;
        try {
            javax.xml.validation.SchemaFactory sf = javax.xml.validation.SchemaFactory.newInstance(javax.xml.XMLConstants.W3C_XML_SCHEMA_NS_URI);
            sf.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true);
            javax.xml.validation.Validator v = sf.newSchema(xsd.toFile()).newValidator();
            v.setProperty(javax.xml.XMLConstants.ACCESS_EXTERNAL_DTD, "");
            v.setErrorHandler(new org.xml.sax.ErrorHandler() {
                @Override
                public void warning(org.xml.sax.SAXParseException e) {
                    // ignore
                }

                @Override
                public void error(org.xml.sax.SAXParseException e) {
                    String m = e.getMessage() == null ? "" : e.getMessage();
                    if (m.startsWith("cvc-attribute.3")) return; // duplicate of the facet message before it
                    out.add(new int[] {e.getLineNumber(), msgs.size()});
                    msgs.add(xsdText(m));
                }

                @Override
                public void fatalError(org.xml.sax.SAXParseException e) throws org.xml.sax.SAXException {
                    throw e;
                }
            });
            v.validate(new javax.xml.transform.stream.StreamSource(new StringReader(text)));
        } catch (Exception e) {
            msgs.add(tr("XML не читается: {0}", e.getMessage()));
            out.add(new int[] {0, msgs.size() - 1});
        }
        return out;
    }

    static String xsdText(String m) {
        Matcher e = Pattern.compile("cvc-enumeration-valid: Value '([^']*)' is not facet-valid with respect to enumeration '\\[([^\\]]*)\\]'").matcher(m);
        if (e.find()) return tr("значение {0} не из списка схемы [{1}]", e.group(1), e.group(2));
        Matcher mx = Pattern.compile("cvc-(max|min)Inclusive-valid: Value '([^']*)' is not facet-valid with respect to (?:max|min)Inclusive '([^']*)'").matcher(m);
        if (mx.find()) return tr("значение {0}{1}допустимого по схеме {2}", mx.group(2), mx.group(1).equals("max") ? tr(" больше ") : tr(" меньше "), mx.group(3));
        Matcher c = Pattern.compile("cvc-complex-type.2.4.[ab]: (?:Invalid content was found starting with element '([^']*)'|The content of element '([^']*)' is not complete)").matcher(m);
        if (c.find()) return c.group(1) != null ? tr("тег <{0}> не на своём месте или лишний (порядок по схеме: altStatChange, ingredient…, production, productionRare, statUse)", c.group(1))
                : tr("в <{0}> не хватает обязательного тега", c.group(2));
        return m;
    }

    private void check(String text, List<R> all, List<String> fileIssues, Map<Integer, String[]> client) throws Exception {
        Map<Integer, Integer> lv = craftLevels();
        Map<Integer, R> byId = new HashMap<>();
        Map<Integer, R> byScroll = new HashMap<>();
        for (R r : all) {
            R prev = byId.put(r.id, r);
            if (prev != null) {
                issue(prev, "error", tr("id {0} ещё раз ниже (строка {1}) — сервер берёт последний, этот рецепт не работает", r.id, r.line));
                issue(r, "warn", tr("Заменяет рецепт с тем же id {0} (строка {1})", r.id, prev.line));
            }
            R ps = byScroll.get(r.recipeId);
            if (ps != null) {
                issue(r, "warn", tr("Свиток {0} уже у рецепта {1} — какой из них выучится, сервер решает случайно (порядок в HashMap)", r.recipeId, ps.id));
                issue(ps, "warn", tr("Свиток {0} есть и у рецепта {1}", r.recipeId, r.id));
            } else byScroll.put(r.recipeId, r);
        }
        boolean[] mw = masterwork();
        for (R r : all) {
            if (r.id == Integer.MIN_VALUE || r.recipeId == Integer.MIN_VALUE || r.level == Integer.MIN_VALUE || r.success == Integer.MIN_VALUE || r.name == null || r.type == null)
                issue(r, "error", tr("Нет или не число: id / recipeId / name / craftLevel / type / successRate — сервер пропустит рецепт"));
            ItemIndex.Entry sc = r.recipeId > 0 ? items.entry(r.recipeId) : null;
            if (sc == null || sc.srv == null) issue(r, "error", tr("Свитка рецепта {0} нет на сервере — рецепт нельзя выучить", r.recipeId));
            else if (!"Recipes".equals(sc.srv.sets.get("handler"))) issue(r, "warn", tr("У свитка {0} ({1}) нет handler=\"Recipes\" — по нажатию ничего не произойдёт", r.recipeId, sc.displayName()));
            if (r.in.isEmpty()) issue(r, "error", tr("Нет ингредиентов — сервер скажет «No recipe for» и не даст крафтить"));
            Set<Integer> seen = new java.util.HashSet<>();
            for (int[] i : r.in) {
                ItemIndex.Entry e = i[0] > 0 ? items.entry(i[0]) : null;
                if (e == null || e.srv == null) issue(r, "error", tr("Ингредиента {0} нет на сервере", i[0]));
                if (i[1] <= 0) issue(r, "error", tr("Ингредиент {0}: количество {1}", i[0], i[1]));
                if (!seen.add(i[0])) issue(r, "warn", tr("Ингредиент {0} указан дважды — нужно будет оба количества сразу", i[0]));
            }
            if (r.prod == null) issue(r, "error", tr("Нет <production> — нечего создавать"));
            else {
                ItemIndex.Entry e = r.prod[0] > 0 ? items.entry(r.prod[0]) : null;
                if (e == null || e.srv == null) issue(r, "error", tr("Результата {0} нет на сервере", r.prod[0]));
                if (r.prod[1] <= 0) issue(r, "error", tr("Результат: количество {0}", r.prod[1]));
                if (seen.contains(r.prod[0])) issue(r, "warn", tr("Результат {0} есть и среди ингредиентов", r.prod[0]));
            }
            if (r.rare != null) {
                ItemIndex.Entry e = r.rare[0] > 0 ? items.entry(r.rare[0]) : null;
                if (e == null || e.srv == null) issue(r, "error", tr("Мастерворка {0} нет на сервере", r.rare[0]));
                boolean works = mw[0] || (r.prod != null && r.rare[0] == r.prod[0]);
                if (!works) issue(r, "warn", tr("Мастерворк не выпадет: в Player.ini CraftMasterwork = False"));
                if (r.rare[2] <= 0) issue(r, "warn", tr("Мастерворк: rarity {0} — никогда", r.rare[2]));
            }
            if (r.use.isEmpty()) issue(r, "warn", tr("Нет statUse — крафт бесплатный по MP/HP"));
            for (Map.Entry<String, Integer> u : r.use.entrySet()) {
                if (!u.getKey().equals("MP") && !u.getKey().equals("HP")) issue(r, "error", tr("statUse {0}: бывает только MP или HP", u.getKey()));
            }
            if (r.success != Integer.MIN_VALUE && r.success <= 0) issue(r, "error", tr("Шанс успеха {0}% — крафт никогда не удастся", r.success));
            else if (r.success > 100) issue(r, "warn", tr("Шанс успеха {0}% — больше 100 не бывает", r.success));
            Integer max = lv.get("common".equalsIgnoreCase(r.type) ? SKILL_COMMON : SKILL_DWARVEN);
            if (r.type != null && !"common".equalsIgnoreCase(r.type) && !"dwarven".equalsIgnoreCase(r.type))
                issue(r, "error", tr("type «{0}»: бывает dwarven или common", r.type));
            if (max != null && r.level != Integer.MIN_VALUE && r.level > max)
                issue(r, "error", tr("Уровень {0}, а у скилла {1} всего {2} — выучить рецепт нельзя", r.level, "common".equalsIgnoreCase(r.type) ? "Create Common Item" : "Create Item", max));
            // client book
            if (client != null) {
                String[] c = client.get(r.id);
                if (c == null) issue(r, "warn", tr("Нет в {0} — в книге рецептов клиента он будет пустым", CLIENT));
                else {
                    List<String> d = clientDiff(r, c);
                    if (!d.isEmpty()) issue(r, "warn", tr("Клиент ({0}) показывает другое: {1}", CLIENT, String.join("; ", d)));
                }
            }
        }
        // schema
        List<String> msgs = new ArrayList<>();
        for (int[] x : xsdLines(text, msgs)) {
            R hit = null;
            for (R r : all) if (x[0] >= r.line && x[0] <= r.endLine) {
                hit = r;
                break;
            }
            String m = tr("Схема Recipes.xsd: {0} — сервер напишет ошибку в лог при загрузке, но рецепт загрузит", msgs.get(x[1]));
            if (hit != null) {
                if (hit.issues.stream().noneMatch(i -> m.equals(i.get("text")))) issue(hit, "warn", m);
            } else fileIssues.add(m + (x[0] > 0 ? tr(" (строка {0})", x[0]) : ""));
        }
    }

    private List<String> clientDiff(R r, String[] c) {
        List<String> d = new ArrayList<>();
        String cn = c[1] == null ? "" : c[1].replaceAll("^\\[|\\]$", "");
        if (r.name != null && !r.name.equals(cn)) d.add(tr("имя {0}", cn));
        if (num(c[2]) != r.recipeId) d.add(tr("свиток {0}", c[2]));
        if (num(c[3]) != r.level) d.add(tr("уровень {0}", c[3]));
        if (r.prod != null && (num(c[4]) != r.prod[0] || num(c[5]) != r.prod[1])) d.add(tr("результат {0} ×{1}", c[4], c[5]));
        int mp = r.use.getOrDefault("MP", 0);
        if (num(c[6]) != mp) d.add("MP " + c[6]);
        if (num(c[7]) != r.success) d.add(tr("шанс {0}%", c[7]));
        List<int[]> cm = materials(c[8]);
        boolean same = cm.size() == r.in.size();
        for (int i = 0; same && i < cm.size(); i++) same = cm.get(i)[0] == r.in.get(i)[0] && cm.get(i)[1] == r.in.get(i)[1];
        if (!same) {
            StringBuilder sb = new StringBuilder(tr("материалы "));
            for (int[] m : cm) sb.append(m[0]).append('×').append(m[1]).append(' ');
            d.add(sb.toString().trim());
        }
        return d;
    }

    /** {CraftMasterwork, …} and the chance rate from game/config/Player.ini. */
    private boolean[] masterwork() {
        return new boolean[] {!"false".equalsIgnoreCase(ini("CraftMasterwork", "true"))};
    }

    private double masterworkRate() {
        try {
            return Double.parseDouble(ini("CraftMasterworkChanceRate", "1"));
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    private String ini(String key, String def) {
        Path p = data.getParent().resolve("config").resolve("Player.ini");
        try {
            Matcher m = Pattern.compile("(?m)^\\s*" + Pattern.quote(key) + "\\s*=\\s*(\\S+)").matcher(Files.readString(p, StandardCharsets.ISO_8859_1));
            if (m.find()) return m.group(1).trim();
        } catch (Exception ignored) {
            // default
        }
        return def;
    }

    // ------------------------------------------------------------- json

    private Map<String, Object> item(int id, long count) throws Exception {
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("id", id);
        o.put("count", count);
        String[] ni = id > 0 ? items.nameIcon(id) : null;
        o.put("name", ni == null ? null : ni[0]);
        o.put("icon", ni == null ? null : ni[1]);
        return o;
    }

    private Map<String, Object> json(R r, boolean full, Loaded l) throws Exception {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ord", r.ord);
        m.put("id", r.id);
        m.put("recipeId", r.recipeId);
        m.put("name", r.name);
        m.put("type", r.type);
        m.put("level", r.level);
        m.put("success", r.success);
        m.put("line", r.line);
        m.put("product", r.prod == null ? null : item(r.prod[0], r.prod[1]));
        m.put("issues", r.issues);
        if (!full) return m;
        m.put("scroll", item(r.recipeId, 1));
        List<Map<String, Object>> in = new ArrayList<>();
        for (int[] i : r.in) in.add(item(i[0], i[1]));
        m.put("ingredients", in);
        if (r.rare != null) {
            Map<String, Object> rr = item(r.rare[0], r.rare[1]);
            rr.put("rarity", r.rare[2]);
            m.put("rare", rr);
        } else m.put("rare", null);
        m.put("mp", r.use.get("MP"));
        m.put("hp", r.use.get("HP"));
        Map<String, Object> alt = new LinkedHashMap<>();
        for (String k : List.of("XP", "SP", "GIM")) alt.put(k, r.alt.get(k));
        m.put("alt", alt);
        Map<String, Object> mw = new LinkedHashMap<>();
        mw.put("enabled", masterwork()[0]);
        mw.put("rate", masterworkRate());
        m.put("masterwork", mw);
        Map<Integer, Integer> lv = craftLevels();
        m.put("maxLevel", Map.of("dwarven", lv.getOrDefault(SKILL_DWARVEN, 0), "common", lv.getOrDefault(SKILL_COMMON, 0)));
        m.put("clientNote", l.clientNote());
        String[] c = l.client() == null ? null : l.client().get(r.id);
        if (c != null) {
            Map<String, Object> cm = new LinkedHashMap<>();
            cm.put("name", c[1]);
            cm.put("recipeId", num(c[2]));
            cm.put("level", num(c[3]));
            cm.put("product", item(num(c[4]), num(c[5])));
            cm.put("mp", num(c[6]));
            cm.put("success", num(c[7]));
            List<Map<String, Object>> mats = new ArrayList<>();
            for (int[] x : materials(c[8])) mats.add(item(x[0], x[1]));
            cm.put("ingredients", mats);
            cm.put("same", clientDiff(r, c).isEmpty());
            m.put("client", cm);
        } else m.put("client", null);
        return m;
    }

    /** body: { q?, problems?, type? (dwarven|common) } */
    public synchronized Map<String, Object> list(Map<String, Object> body) throws Exception {
        String q = String.valueOf(body.getOrDefault("q", "")).trim().toLowerCase(Locale.ROOT);
        boolean problems = Boolean.TRUE.equals(body.get("problems"));
        String type = String.valueOf(body.getOrDefault("type", ""));
        Loaded l = load();
        List<Map<String, Object>> rows = new ArrayList<>();
        int err = 0, warn = 0;
        Set<Integer> scrolls = new java.util.HashSet<>();
        for (R r : l.all()) {
            scrolls.add(r.recipeId);
            boolean e = r.issues.stream().anyMatch(i -> "error".equals(i.get("sev")));
            boolean w = r.issues.stream().anyMatch(i -> "warn".equals(i.get("sev")));
            if (e) err++;
            else if (w) warn++;
            if (problems && !e && !w) continue;
            if (!type.isEmpty() && !type.equalsIgnoreCase(r.type)) continue;
            Map<String, Object> j = json(r, false, l);
            if (!q.isEmpty()) {
                Object p = j.get("product");
                String hay = (r.name + " " + r.id + " " + r.recipeId + " " + (p instanceof Map<?, ?> pm ? pm.get("name") + " " + pm.get("id") : "")).toLowerCase(Locale.ROOT);
                StringBuilder ing = new StringBuilder();
                for (int[] i : r.in) ing.append(' ').append(i[0]);
                if (!hay.contains(q) && !(" " + ing + " ").contains(" " + q + " ")) continue;
            }
            rows.add(j);
        }
        List<Map<String, Object>> orphans = new ArrayList<>();
        for (Map.Entry<Integer, String> s : items.recipeScrolls().entrySet()) {
            if (scrolls.contains(s.getKey())) continue;
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", s.getKey());
            o.put("name", s.getValue());
            orphans.add(o);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", l.all().size());
        out.put("withErrors", err);
        out.put("withWarnings", warn);
        out.put("fileIssues", l.fileIssues());
        out.put("orphanScrolls", orphans);
        out.put("clientNote", l.clientNote());
        out.put("rows", rows);
        return out;
    }

    private R find(Loaded l, int ord) {
        if (ord < 0 || ord >= l.all().size()) throw new ApiError(404, tr("Нет рецепта #{0}", ord + 1));
        return l.all().get(ord);
    }

    public synchronized Map<String, Object> get(int ord) throws Exception {
        Loaded l = load();
        return json(find(l, ord), true, l);
    }

    public synchronized Map<String, Object> freeId() throws Exception {
        int max = 0;
        for (R r : load().all()) max = Math.max(max, r.id);
        return Map.of("id", max + 1);
    }

    // ------------------------------------------------------------- write

    private static int intOf(Object o, String what) {
        try {
            double d = Double.parseDouble(String.valueOf(o).trim());
            if (d != Math.floor(d) || Math.abs(d) > Integer.MAX_VALUE) throw new NumberFormatException();
            return (int) d;
        } catch (Exception e) {
            throw new ApiError(400, tr("{0}: ожидается целое число", what));
        }
    }

    private void needItem(int id, String what) throws Exception {
        if (id <= 0) throw new ApiError(400, tr("{0}: id больше 0", what));
        ItemIndex.Entry e = items.entry(id);
        if (e == null || e.srv == null) throw new ApiError(400, tr("{0} {1}: такого предмета нет на сервере", what, id));
    }

    /** body → one {@code <item>} block in the schema's order. */
    private String blockXml(Map<String, Object> b, int id, String ind, String eol) throws Exception {
        int recipeId = intOf(b.get("recipeId"), tr("Свиток рецепта"));
        needItem(recipeId, tr("Свиток рецепта"));
        String name = String.valueOf(b.getOrDefault("name", "")).trim();
        if (!NAME.matcher(name).matches()) throw new ApiError(400, tr("Имя рецепта: латиница, цифры, _ (как mk_wooden_arrow), до 80 символов"));
        int level = intOf(b.get("level"), tr("Уровень крафта"));
        if (level < 1 || level > 99) throw new ApiError(400, tr("Уровень крафта: 1…99"));
        String type = String.valueOf(b.getOrDefault("type", "dwarven"));
        if (!type.equals("dwarven") && !type.equals("common")) throw new ApiError(400, tr("Тип: dwarven или common"));
        int success = intOf(b.get("success"), tr("Шанс успеха"));
        if (success < 1 || success > 100) throw new ApiError(400, tr("Шанс успеха: 1…100%"));
        String i2 = ind + "\t";
        StringBuilder sb = new StringBuilder();
        sb.append(ind).append("<item id=\"").append(id).append("\" recipeId=\"").append(recipeId).append("\" name=\"").append(ServerXml.esc(name))
                .append("\" craftLevel=\"").append(level).append("\" type=\"").append(type).append("\" successRate=\"").append(success).append("\">").append(eol);
        Map<?, ?> alt = b.get("alt") instanceof Map<?, ?> m ? m : Map.of();
        for (String k : List.of("XP", "SP", "GIM")) {
            Object v = alt.get(k);
            if (v == null || String.valueOf(v).isBlank()) continue;
            int n = intOf(v, "altStatChange " + k);
            if (n <= 0) throw new ApiError(400, tr("altStatChange {0}: больше 0", k));
            sb.append(i2).append("<altStatChange name=\"").append(k).append("\" value=\"").append(n).append("\" />").append(eol);
        }
        List<?> in = b.get("ingredients") instanceof List<?> l ? l : List.of();
        if (in.isEmpty()) throw new ApiError(400, tr("Нужен хотя бы один ингредиент"));
        if (in.size() > 50) throw new ApiError(400, tr("Слишком много ингредиентов"));
        Set<Integer> seen = new LinkedHashSet<>();
        for (Object o : in) {
            if (!(o instanceof Map<?, ?> m)) throw new ApiError(400, tr("Ингредиент: плохой элемент"));
            int iid = intOf(m.get("id"), tr("Ингредиент")), cnt = intOf(m.get("count"), tr("Количество ингредиента"));
            needItem(iid, tr("Ингредиент"));
            if (cnt <= 0) throw new ApiError(400, tr("Ингредиент {0}: количество больше 0", iid));
            if (!seen.add(iid)) throw new ApiError(400, tr("Ингредиент {0} указан дважды — сложите количество", iid));
            sb.append(i2).append("<ingredient id=\"").append(iid).append("\" count=\"").append(cnt).append("\" />").append(eol);
        }
        Map<?, ?> p = b.get("product") instanceof Map<?, ?> m ? m : null;
        if (p == null) throw new ApiError(400, tr("Нужен результат"));
        int pid = intOf(p.get("id"), tr("Результат")), pc = intOf(p.get("count"), tr("Количество результата"));
        needItem(pid, tr("Результат"));
        if (pc <= 0) throw new ApiError(400, tr("Количество результата больше 0"));
        sb.append(i2).append("<production id=\"").append(pid).append("\" count=\"").append(pc).append("\" />").append(eol);
        if (b.get("rare") instanceof Map<?, ?> r) {
            int rid = intOf(r.get("id"), tr("Мастерворк")), rc = intOf(r.get("count"), tr("Количество мастерворка")), ry = intOf(r.get("rarity"), tr("Шанс мастерворка"));
            needItem(rid, tr("Мастерворк"));
            if (rc <= 0) throw new ApiError(400, tr("Количество мастерворка больше 0"));
            if (ry < 1 || ry > 100) throw new ApiError(400, tr("Шанс мастерворка (rarity): 1…100"));
            sb.append(i2).append("<productionRare id=\"").append(rid).append("\" count=\"").append(rc).append("\" rarity=\"").append(ry).append("\" />").append(eol);
        }
        boolean any = false;
        for (String k : List.of("MP", "HP")) {
            Object v = b.get(k.toLowerCase(Locale.ROOT));
            if (v == null || String.valueOf(v).isBlank()) continue;
            int n = intOf(v, k);
            if (n <= 0) continue;
            any = true;
            sb.append(i2).append("<statUse name=\"").append(k).append("\" value=\"").append(n).append("\" />").append(eol);
        }
        if (!any) throw new ApiError(400, tr("Нужен расход MP или HP (схема требует statUse)"));
        sb.append(ind).append("</item>").append(eol);
        return sb.toString();
    }

    private Map<String, Object> done(Map<String, Object> h, int ord, int id) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ord", ord);
        r.put("id", id);
        r.put("history", h);
        r.put("next", List.of(tr("Сервер: «Применить в игре» → Рецепты (как //reload recipe)"), tr("Клиент: кнопка «Записать в клиент» обновит книгу рецептов (Recipe-c.dat)")));
        return r;
    }

    private NpcEditor.El elAt(String text, int ord, int expectId) {
        List<NpcEditor.El> els = itemEls(text);
        if (ord < 0 || ord >= els.size()) throw new ApiError(404, tr("Нет рецепта #{0}", ord + 1));
        NpcEditor.El el = els.get(ord);
        if (num(attr(text, el, "id")) != expectId) throw new ApiError(409, tr("Файл изменился: рецепт #{0} уже другой — откройте его заново", ord + 1));
        return el;
    }

    /** Rewrites recipe #ord; body.expectId = the id the editor saw. The id itself is kept. */
    public synchronized Map<String, Object> update(int ord, Map<String, Object> body) throws Exception {
        Path p = file();
        String text = Files.readString(p, StandardCharsets.UTF_8);
        int expect = intOf(body.get("expectId"), "expectId");
        NpcEditor.El el = elAt(text, ord, expect);
        int ls = text.lastIndexOf('\n', el.start - 1) + 1;
        boolean own = text.substring(ls, el.start).isBlank();
        String ind = own ? text.substring(ls, el.start) : "\t";
        String eol = text.contains("\r\n") ? "\r\n" : "\n";
        String xml = blockXml(body, expect, ind, eol);
        int s = own ? ls : el.start;
        int nl = text.indexOf('\n', el.end);
        int e = nl < 0 ? text.length() : nl + 1;
        if (!text.substring(el.end, e).isBlank()) e = el.end;
        String out = text.substring(0, s) + xml + text.substring(e);
        if (out.equals(text)) throw new ApiError(400, tr("Нет изменений"));
        ServerXml.validate(out, FILE);
        Map<String, Object> h = history.write(p, "server", "edit", tr("Рецепт {0} ({1})", expect, body.get("name")), f -> Files.writeString(f, out, StandardCharsets.UTF_8));
        return done(h, ord, expect);
    }

    /** New recipe at the end of Recipes.xml; body.id optional (default: max + 1), must be free. */
    public synchronized Map<String, Object> create(Map<String, Object> body) throws Exception {
        Path p = file();
        String text = Files.readString(p, StandardCharsets.UTF_8);
        List<NpcEditor.El> els = itemEls(text);
        Set<Integer> ids = new java.util.HashSet<>();
        int max = 0;
        for (NpcEditor.El el : els) {
            int i = num(attr(text, el, "id"));
            ids.add(i);
            max = Math.max(max, i);
        }
        int id = body.get("id") == null || String.valueOf(body.get("id")).isBlank() ? max + 1 : intOf(body.get("id"), tr("id рецепта"));
        if (id <= 0) throw new ApiError(400, tr("id рецепта больше 0"));
        if (ids.contains(id)) throw new ApiError(409, tr("Рецепт с id {0} уже есть", id));
        String eol = text.contains("\r\n") ? "\r\n" : "\n";
        String xml = blockXml(body, id, "\t", eol);
        int close = text.lastIndexOf("</list>");
        if (close < 0) throw new ApiError(500, tr("{0}: нет </list>", FILE));
        int at = text.lastIndexOf('\n', close - 1) + 1;
        if (!text.substring(at, close).isBlank()) at = close;
        String out = text.substring(0, at) + xml + text.substring(at);
        ServerXml.validate(out, FILE);
        Map<String, Object> h = history.write(p, "server", "edit", tr("Новый рецепт {0} ({1})", id, body.get("name")), f -> Files.writeString(f, out, StandardCharsets.UTF_8));
        return done(h, els.size(), id);
    }

    public synchronized Map<String, Object> delete(int ord, int expectId) throws Exception {
        Path p = file();
        String text = Files.readString(p, StandardCharsets.UTF_8);
        NpcEditor.El el = elAt(text, ord, expectId);
        int ls = text.lastIndexOf('\n', el.start - 1) + 1;
        int s = text.substring(ls, el.start).isBlank() ? ls : el.start;
        int nl = text.indexOf('\n', el.end);
        int e = nl < 0 ? text.length() : nl + 1;
        if (!text.substring(el.end, e).isBlank()) e = el.end;
        String out = text.substring(0, s) + text.substring(e);
        ServerXml.validate(out, FILE);
        Map<String, Object> h = history.write(p, "server", "edit", tr("Удалён рецепт {0}", expectId), f -> Files.writeString(f, out, StandardCharsets.UTF_8));
        Map<String, Object> r = done(h, -1, expectId);
        r.put("next", List.of(tr("Сервер: «Применить в игре» → Рецепты. Свиток рецепта остался предметом, но учить ему больше нечего"),
                tr("У игроков, уже выучивших рецепт, он пропадёт из книги после перезахода")));
        return r;
    }

    /** Writes recipe #ord into the client's Recipe-c.dat: the row with the same id, or a new row at the end. */
    public synchronized Map<String, Object> toClient(int ord, int expectId) throws Exception {
        if (Env.clientRunning()) throw new ApiError(409, tr("Клиент L2 запущен — закройте его, файлы клиента заняты игрой"));
        if (!dat.exists(CLIENT)) throw new ApiError(404, tr("В клиенте нет {0}", CLIENT));
        if (dat.isDirty(CLIENT)) throw new ApiError(409, tr("В {0} есть несохранённый черновик (раздел «Данные»). Запишите или сбросьте его", CLIENT));
        Loaded l = load();
        R r = find(l, ord);
        if (r.id != expectId) throw new ApiError(409, tr("Файл изменился — откройте рецепт заново"));
        if (r.prod == null || r.in.isEmpty() || r.name == null) throw new ApiError(400, tr("Сначала исправьте рецепт на сервере: нет результата или ингредиентов"));
        Map<String, String> vals = new LinkedHashMap<>();
        vals.put("name", "[" + r.name + "]");
        vals.put("id", Integer.toString(r.id));
        vals.put("recipe_id", Integer.toString(r.recipeId));
        vals.put("level", Integer.toString(r.level));
        vals.put("product_id", Integer.toString(r.prod[0]));
        vals.put("product_num", Integer.toString(r.prod[1]));
        vals.put("mp_consume", Integer.toString(r.use.getOrDefault("MP", 0)));
        vals.put("success_rate", Integer.toString(r.success));
        StringBuilder mat = new StringBuilder("{");
        for (int i = 0; i < r.in.size(); i++) mat.append(i > 0 ? ";" : "").append('{').append(r.in.get(i)[0]).append(';').append(r.in.get(i)[1]).append('}');
        vals.put("material", mat.append('}').toString());
        String[] c = l.client() == null ? null : l.client().get(r.id);
        List<Object> ops = new ArrayList<>();
        int row;
        boolean added = c == null;
        if (c != null) row = Integer.parseInt(c[9]);
        else {
            int total = dat.project(CLIENT, "id").rows().size();
            if (total == 0) throw new ApiError(500, tr("{0} пуст — не из чего сделать новую строку", CLIENT));
            ops.add(Map.of("op", "dup", "row", total - 1));
            row = total;
        }
        for (Map.Entry<String, String> v : vals.entrySet()) {
            Map<String, Object> op = new TreeMap<>();
            op.put("op", "set");
            op.put("row", row);
            op.put("field", v.getKey());
            op.put("value", v.getValue());
            ops.add(op);
        }
        Map<String, Object> h;
        try {
            dat.edit(CLIENT, ops);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> hl = (List<Map<String, Object>>) dat.save(CLIENT).get("history");
            h = hl.get(hl.size() - 1);
        } catch (Exception e) {
            if (dat.isDirty(CLIENT)) dat.discard(CLIENT);
            throw e;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("added", added);
        out.put("row", row);
        out.put("history", h);
        out.put("next", List.of(tr("Клиент: изменения видны после перезапуска игры. Игрокам нужно раздать новый {0}", CLIENT)));
        return out;
    }
}

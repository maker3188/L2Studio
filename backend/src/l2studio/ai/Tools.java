// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.ai;

import static l2studio.core.I18n.tr;

import l2studio.core.Config;
import l2studio.core.History;
import l2studio.http.WebServer.ApiError;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * What the local model may do: look things up, and suggest changes. No tool writes anything: a suggestion is shown to the
 * user, and only the button in the window applies it, through the same journaled editors as everywhere else in the studio.
 */
public final class Tools {
    /** The parts of the studio the tools use. Tests pass their own. */
    public interface Studio {
        Map<String, Object> list(String kind, String q, int limit) throws Exception;

        Map<String, Object> card(String kind, int id, int level) throws Exception;

        Map<String, Object> where(int itemId) throws Exception;

        Map<String, Object> cfgFiles() throws Exception;

        Map<String, Object> cfgRead(String file) throws Exception;

        Map<String, Object> cfgSet(String file, Map<String, Object> changes, String hash) throws Exception;

        Map<String, Object> respawn(String kind, Map<String, Object> body) throws Exception;

        List<String> status() throws Exception;
    }

    /** Collects what the window shows next to an answer. */
    public static final class Trace {
        final List<Map<String, Object>> refs = new ArrayList<>();
        final List<Map<String, Object>> proposals = new ArrayList<>();

        void ref(String kind, Object id, Object name) {
            for (Map<String, Object> r : refs) if (r.get("kind").equals(kind) && r.get("id").equals(id)) return;
            if (refs.size() < 12) refs.add(Map.of("kind", kind, "id", id, "name", String.valueOf(name)));
        }
    }

    interface Apply {
        Map<String, Object> run() throws Exception;
    }

    private record Pending(Map<String, Object> view, Apply apply) {
    }

    private static final int MAX_OUT = 2200;
    private static final int MAX_FILE = 3 << 20;
    private static final Pattern READABLE = Pattern.compile("(?i).+\\.(xml|html?|ini|java)");
    private static final Pattern WRITABLE = Pattern.compile("(?i).+\\.(xml|html?)");
    private static final Pattern PRIVATE = Pattern.compile("(?i).*(database|hexid|secret|credential).*");
    private static final Pattern PASSWORD_LINE = Pattern.compile("(?im)^(\\s*[\\w.]*(?:password|passwd|secret|token)[\\w.]*\\s*=).*$");

    private final Config config;
    private final History history;
    private final Studio studio;
    private final Path docs;
    private final Map<String, Pending> pending = new LinkedHashMap<>();
    private final AtomicLong seq = new AtomicLong(System.currentTimeMillis());

    public Tools(Config config, History history, Studio studio, Path docs) {
        this.config = config;
        this.history = history;
        this.studio = studio;
        this.docs = docs;
    }

    // ------------------------------------------------------------ what the model is told

    private static Map<String, Object> def(String name, String about, String required, String... params) {
        Map<String, Object> props = new LinkedHashMap<>();
        for (int i = 0; i < params.length; i += 2) {
            Map<String, Object> p = new LinkedHashMap<>();
            p.put("type", "string");
            int bar = params[i + 1].indexOf('|');
            if (bar > 0 && params[i + 1].startsWith("[")) {
                p.put("enum", List.of(params[i + 1].substring(1, params[i + 1].indexOf(']')).split("\\|")));
                p.put("description", params[i + 1].substring(params[i + 1].indexOf(']') + 1).strip());
            } else {
                p.put("description", params[i + 1]);
            }
            props.put(params[i], p);
        }
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("name", name);
        f.put("description", about);
        f.put("parameters", Map.of("type", "object", "properties", props, "required", required.isEmpty() ? List.of() : List.of(required.split(","))));
        return Map.of("type", "function", "function", f);
    }

    static final List<Map<String, Object>> DEFS = List.of(
            def("find", "Find an item, NPC (monster) or skill by its English name or its id. Shows the full card (stats, drop, price) when one fits.", "kind,query",
                    "kind", "[item|npc|skill] what to look for", "query", "English name or id, for example Wolf or 57", "level", "skill level, only for skills"),
            def("where_drops", "Which monsters drop an item, best first, with real chances at the rates of this server.", "item", "item", "English item name or item id"),
            def("config_search", "Search the server settings (*.ini): rates, limits, features. Shows file, key, value and meaning.", "query",
                    "query", "English keywords, for example: xp rate"),
            def("propose_config", "Suggest a new value of a server setting. The user sees it and applies it with a button.", "key,value",
                    "key", "exact key. Common ones: RateXp (experience), RateSp, DeathDropChanceMultiplier (drop chance of monsters), DeathDropAmountMultiplier (drop amount), SpoilDropChanceMultiplier (spoil), RaidDropChanceMultiplier (raid bosses). Find others with config_search", "value", "new value", "file", "file of the key, for example game/Rates.ini"),
            def("propose_respawn", "Suggest a respawn time change for many monsters or raid bosses. The user applies it with a button.", "kind,factor",
                    "kind", "[monsters|raidbosses] whose respawn", "factor", "the respawn time is multiplied by it: 0.5 = twice as fast, 2 = twice as slow",
                    "name", "only NPCs with this English name or from this spawn file; empty = all"),
            def("server_status", "Is the server running, and the latest warnings and errors of its log.", ""),
            def("search_files", "Search for a text in the server data: XML files, quest and AI scripts, NPC dialogs.", "text",
                    "text", "exact text to look for", "where", "[xml|scripts|html] which files"),
            def("read_file", "Read a part of a server file found with another tool.", "file", "file", "path as shown by the other tools", "line", "first line, default 1"),
            def("propose_text", "Suggest replacing a text in a server XML or HTML file. Read the file first. The user applies it with a button.", "file,old,new",
                    "file", "path of the file", "old", "exact text now, must occur once", "new", "new text"),
            def("studio_help", "Search the manual of L2 Studio: how to do something in the program.", "query", "query", "keywords in the language of the user"));

    // ------------------------------------------------------------ calls

    /** Short text for the window: what is being done. */
    static String title(Ollama.Call c) {
        Map<String, Object> a = repaired(c);
        return switch (c.name()) {
            case "find" -> tr("Ищу: {0}", str(a, "query"));
            case "where_drops" -> tr("Смотрю, откуда падает: {0}", str(a, "item"));
            case "config_search" -> tr("Ищу в настройках: {0}", str(a, "query"));
            case "propose_config" -> tr("Готовлю правку настройки: {0}", str(a, "key"));
            case "propose_respawn" -> tr("Готовлю правку респауна: ×{0}", str(a, "factor"));
            case "server_status" -> tr("Смотрю состояние сервера");
            case "search_files" -> tr("Ищу в файлах сервера: {0}", str(a, "text"));
            case "read_file" -> tr("Читаю файл: {0}", str(a, "file"));
            case "propose_text" -> tr("Готовлю правку файла: {0}", str(a, "file"));
            case "studio_help" -> tr("Ищу в справке студии: {0}", str(a, "query"));
            default -> c.name();
        };
    }

    /** Runs a tool. A failure is text for the model too, so it can try something else. */
    String run(Ollama.Call c, Trace t, BooleanSupplier stop) {
        Map<String, Object> a = repaired(c);
        try {
            String s = switch (c.name()) {
                case "find" -> find(str(a, "kind"), str(a, "query"), number(a, "level", 1), t);
                case "where_drops" -> whereDrops(str(a, "item"), t);
                case "config_search" -> configSearch(str(a, "query"));
                case "propose_config" -> proposeConfig(str(a, "file"), str(a, "key"), str(a, "value"), t);
                case "propose_respawn" -> proposeRespawn(str(a, "kind"), str(a, "factor"), str(a, "name"), t);
                case "server_status" -> String.join("\n", studio.status());
                case "search_files" -> searchFiles(str(a, "text"), str(a, "where"), stop);
                case "read_file" -> readFile(str(a, "file"), number(a, "line", 1));
                case "propose_text" -> proposeText(str(a, "file"), str(a, "old"), str(a, "new"), t);
                case "studio_help" -> help(str(a, "query"));
                default -> "There is no tool " + c.name();
            };
            return s.length() > MAX_OUT ? s.substring(0, MAX_OUT) + "\n… (cut)" : s;
        } catch (ApiError e) {
            return "ERROR: " + e.getMessage();
        } catch (Exception e) {
            return "ERROR: " + e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
        }
    }

    /** Small models misname the only argument ("keyword" instead of "query"): the value is taken anyway. */
    static Map<String, Object> repaired(Ollama.Call c) {
        for (Map<String, Object> d : DEFS) {
            if (!(d.get("function") instanceof Map<?, ?> f) || !c.name().equals(f.get("name")) || !(f.get("parameters") instanceof Map<?, ?> p)) continue;
            if (p.get("required") instanceof List<?> need && need.size() == 1 && !c.args().containsKey(String.valueOf(need.getFirst())) && c.args().size() == 1) {
                Object v = c.args().values().iterator().next();
                return Map.of(String.valueOf(need.getFirst()), v == null ? "" : v);
            }
        }
        return c.args();
    }

    static String str(Map<String, Object> a, String k) {
        Object v = a.get(k);
        if (v == null) return "";
        if (v instanceof Double d && d == Math.rint(d) && Math.abs(d) < 1e15) return String.valueOf(d.longValue());
        String s = String.valueOf(v);
        return k.equals("old") || k.equals("new") ? s : s.strip();
    }

    private static int number(Map<String, Object> a, String k, int def) {
        try {
            return Integer.parseInt(str(a, k));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> rows(Map<String, Object> m, String k) {
        return m.get(k) instanceof List<?> l ? (List<Map<String, Object>>) l : List.of();
    }

    private String find(String kind, String query, int level, Trace t) throws Exception {
        if (!List.of("item", "npc", "skill").contains(kind)) return "kind must be item, npc or skill";
        if (query.isEmpty()) return "query is empty";
        Map<String, Object> r = studio.list(kind, query, 200);
        List<Map<String, Object>> all = rows(r, "rows");
        if (all.isEmpty()) return "Nothing found for \"" + query + "\". Names on the server are English: try another or a shorter name.";
        List<Map<String, Object>> exact = new ArrayList<>(all.stream().filter(m -> query.equals(String.valueOf(m.get("id"))) || query.equalsIgnoreCase(String.valueOf(m.get("name")))).toList());
        // several NPCs share a name (the pet Wolf and the monster Wolf): the monster is meant most often
        exact.sort(java.util.Comparator.comparing((Map<String, Object> m) -> !query.equals(String.valueOf(m.get("id")))).thenComparing(m -> !List.of("Monster", "RaidBoss", "GrandBoss").contains(String.valueOf(m.get("type"))))
                .thenComparing(m -> Boolean.FALSE.equals(m.get("server"))));
        List<Map<String, Object>> rest = new ArrayList<>(all);
        rest.removeAll(exact);
        StringBuilder b = new StringBuilder();
        Map<String, Object> one = !exact.isEmpty() ? exact.getFirst() : all.size() == 1 ? all.getFirst() : null;
        if (one != null) {
            int id = ((Number) one.get("id")).intValue();
            t.ref(kind, id, one.get("name"));
            b.append(card(kind, id, level));
            exact.remove(one);
        }
        List<Map<String, Object>> others = new ArrayList<>(exact);
        others.addAll(rest);
        if (!others.isEmpty()) {
            b.append(one == null ? "Found " + r.get("total") + ", ask for one by id to see its card:\n" : "\nOther entries, not described above (" + others.size() + "):\n");
            int n = 0;
            for (Map<String, Object> m : others) {
                if (n++ >= (one == null ? 15 : 5)) break;
                b.append("- ").append(m.get("name")).append(" (id ").append(m.get("id"));
                if (m.get("level") != null) b.append(", level ").append(m.get("level"));
                if (m.get("levels") != null) b.append(", ").append(m.get("levels")).append(" levels");
                if (m.get("type") != null) b.append(", ").append(m.get("type"));
                b.append(")\n");
                if (one == null) t.ref(kind, m.get("id"), m.get("name"));
            }
        }
        return b.toString();
    }

    private String card(String kind, int id, int level) throws Exception {
        Map<String, Object> c = studio.card(kind, id, level);
        StringBuilder b = new StringBuilder();
        b.append(kind).append(" id ").append(id).append(": ").append(c.get("name"));
        for (String k : List.of("level", "levels", "type")) if (c.get(k) != null) b.append(", ").append(k).append(' ').append(c.get(k));
        b.append('\n');
        if (c.get("srv") instanceof Map<?, ?> s) {
            b.append("file: ").append(s.get("file")).append('\n');
            for (String k : List.of("info", "stats", "sets", "props")) if (s.get(k) instanceof Collection<?> l && !l.isEmpty()) b.append(k).append(": ").append(pairs(l, 30)).append('\n');
        } else {
            b.append("not on the server, only in the client\n");
        }
        if (c.get("cli") instanceof Map<?, ?> cli && cli.get("desc") != null && !cli.get("desc").toString().isBlank()) b.append("description: ").append(cli.get("desc")).append('\n');
        List<Map<String, Object>> drops = rows(c, "drops");
        if (!drops.isEmpty()) {
            b.append("drop (").append(drops.size()).append("), chances from the file, before the server rates:\n");
            int n = 0;
            for (Map<String, Object> d : drops) {
                if (n++ >= 15) break;
                b.append("- ").append(d.get("name")).append(" (id ").append(d.get("itemId")).append(") x").append(d.get("count")).append(", ").append(d.get("chance"));
                if (!"drop".equals(d.get("kind"))) b.append(", ").append(d.get("kind"));
                b.append('\n');
            }
        }
        if (c.get("spawnTotal") != null) {
            b.append("on the map: ").append(c.get("spawnTotal"));
            int n = 0;
            for (Map<String, Object> s : rows(c, "spawns")) if (n++ < 3) b.append("; ").append(s.get("file"));
            b.append('\n');
        }
        int n = 0;
        for (Map<String, Object> u : rows(c, "used")) {
            if (n++ == 0) b.append("used by:\n");
            if (n > 8) break;
            b.append("- ").append(u.getOrDefault("kindName", u.get("kind"))).append(": ").append(u.get("owner")).append(' ').append(u.get("detail")).append('\n');
        }
        return b.toString();
    }

    private static String pairs(Collection<?> l, int max) {
        StringBuilder b = new StringBuilder();
        int n = 0;
        for (Object o : l) {
            if (!(o instanceof List<?> p) || p.size() < 2 || n++ >= max || String.valueOf(p.get(0)).equals("icon")) continue;
            if (b.length() > 0) b.append(", ");
            b.append(p.get(0)).append('=').append(p.get(1));
        }
        return b.toString();
    }

    private String whereDrops(String item, Trace t) throws Exception {
        int id;
        if (item.matches("\\d{1,7}")) {
            id = Integer.parseInt(item);
        } else {
            List<Map<String, Object>> l = rows(studio.list("item", item, 200), "rows");
            if (l.isEmpty()) return "No item \"" + item + "\". Names on the server are English.";
            Map<String, Object> m = l.stream().filter(x -> item.equalsIgnoreCase(String.valueOf(x.get("name")))).findFirst().orElse(l.getFirst());
            id = ((Number) m.get("id")).intValue();
        }
        Map<String, Object> r = studio.where(id);
        t.ref("item", id, r.get("itemName"));
        List<Map<String, Object>> l = rows(r, "rows");
        if (l.isEmpty()) return r.get("itemName") + " (id " + id + ") does not drop from any monster.";
        // the owner asks where to farm: monsters that stand on the map come first, bosses apart
        List<Map<String, Object>> farm = l.stream().filter(x -> "Monster".equals(x.get("type")) && x.get("spawns") instanceof Number n && n.intValue() > 0).limit(7).toList();
        StringBuilder b = new StringBuilder(r.get("itemName") + " (id " + id + "): " + r.get("sources") + " sources in all.\n");
        b.append(farm.isEmpty() ? "No ordinary monster on the map drops it.\n" : "Ordinary monsters on the map, best first:\n");
        for (Map<String, Object> x : farm.isEmpty() ? l.subList(0, Math.min(7, l.size())) : farm) {
            b.append("- ").append(x.get("name")).append(" (id ").append(x.get("npcId")).append(", level ").append(x.get("level")).append(", ").append(x.get("type")).append("): ")
                    .append(x.get("kind")).append(", chance ").append(percent(x.get("perKill"))).append(" per kill, ").append(x.get("min")).append('-').append(x.get("max"))
                    .append(" pieces, on the map: ").append(x.get("spawns")).append('\n');
            t.ref("npc", x.get("npcId"), x.get("name"));
        }
        return b.toString();
    }

    private static String percent(Object v) {
        return v instanceof Number n ? String.format(Locale.ROOT, "%.4g%%", n.doubleValue() * 100) : "?";
    }

    // ------------------------------------------------------------ settings

    private static List<String> words(String q) {
        List<String> out = new ArrayList<>();
        for (String w : q.replaceAll("(?<=[a-z])(?=[A-Z])", " ").toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{Nd}]+")) {
            if (w.length() < 2 || List.of("the", "of", "for", "to", "in", "and", "server", "setting", "settings", "config").contains(w)) continue;
            if (w.length() > 4 && w.endsWith("s")) w = w.substring(0, w.length() - 1);
            out.add(w);
            if (w.equals("experience") || w.equals("exp")) out.add("xp");
        }
        return out;
    }

    private static java.util.Set<String> meaning(String key) {
        java.util.Set<String> s = new java.util.TreeSet<>();
        for (String w : words(key)) s.add(w.equals("experience") || w.equals("exp") ? "xp" : w);
        return s;
    }

    private String configSearch(String q) throws Exception {
        List<String> w = words(q);
        if (w.isEmpty()) return "query is empty";
        record Hit(int score, String file, Map<String, Object> e) {
        }
        List<Hit> hits = new ArrayList<>();
        for (Map<String, Object> f : rows(studio.cfgFiles(), "files")) {
            String file = String.valueOf(f.get("path"));
            if (PRIVATE.matcher(file).matches()) continue;
            for (Map<String, Object> e : rows(studio.cfgRead(file), "entries")) {
                String key = String.valueOf(e.get("key")).toLowerCase(Locale.ROOT), about = String.valueOf(e.get("comment")).toLowerCase(Locale.ROOT);
                int s = 0;
                for (String x : w) s += key.contains(x) ? 6 : about.contains(x) ? 2 : file.toLowerCase(Locale.ROOT).contains(x) ? 1 : 0;
                if (key.equals(String.join("", w)) || key.equalsIgnoreCase(q)) s += 20;
                if (s > 0) hits.add(new Hit(s * 100 - Math.min(99, key.length()), file, e));
            }
        }
        if (hits.isEmpty()) return "No setting fits \"" + q + "\".";
        hits.sort((x, y) -> Integer.compare(y.score, x.score));
        StringBuilder b = new StringBuilder();
        for (Hit h : hits.subList(0, Math.min(10, hits.size()))) {
            b.append(h.file).append(": ").append(h.e.get("key")).append(" = ").append(hide(String.valueOf(h.e.get("key")), String.valueOf(h.e.get("value"))));
            if (h.e.get("default") != null && !h.e.get("default").equals(h.e.get("value"))) b.append(" (default ").append(h.e.get("default")).append(')');
            String about = String.valueOf(h.e.get("comment")).replaceAll("-{3,}", " ").replaceAll("\\s+", " ").strip();
            if (!about.isEmpty()) b.append("  # ").append(about.length() > 180 ? about.substring(0, 180) + "…" : about);
            b.append('\n');
        }
        return b.toString();
    }

    private static String hide(String key, String value) {
        return key.matches("(?i).*(password|secret|token).*") && !value.matches("(?i)true|false|\\d*") ? "***" : value;
    }

    private String proposeConfig(String file, String key, String value, Trace t) throws Exception {
        if (key.isEmpty() || value.isEmpty()) return "key and value are needed";
        if (value.contains("\n") || value.contains("\r")) return "value must be one line";
        Map<String, Map<String, Object>> found = new TreeMap<>(), alike = new TreeMap<>();
        Map<String, Object> hash = new LinkedHashMap<>();
        java.util.Set<String> want0 = meaning(key);
        for (Map<String, Object> f : rows(studio.cfgFiles(), "files")) {
            String path = String.valueOf(f.get("path"));
            if (PRIVATE.matcher(path).matches()) continue;
            Map<String, Object> r = studio.cfgRead(path);
            for (Map<String, Object> e : rows(r, "entries")) {
                String k = String.valueOf(e.get("key"));
                if (key.equalsIgnoreCase(k)) found.put(path, e);
                else if (!want0.isEmpty() && want0.equals(meaning(k))) alike.put(path + "|" + k, e);
            }
            hash.put(path, r.get("hash"));
        }
        // "xp_rate" is RateXp: the same words in another order, when only one setting has them
        if (found.isEmpty() && alike.size() == 1) found.put(alike.keySet().iterator().next().split("\\|")[0], alike.values().iterator().next());
        if (found.isEmpty()) return "There is no setting \"" + key + "\". Similar settings are below: choose the right one and call propose_config again with its exact key.\n" + configSearch(key.replace('_', ' '));
        if (found.size() > 1) {
            String tail = file.replace('\\', '/').toLowerCase(Locale.ROOT);
            tail = tail.substring(tail.lastIndexOf('/') + 1);
            final String want = tail;
            if (!want.isEmpty()) found.keySet().removeIf(p -> !p.toLowerCase(Locale.ROOT).endsWith("/" + want));
            if (found.size() != 1) return "The key " + key + " is in several files, say which one in \"file\".";
        }
        String path = found.keySet().iterator().next();
        Map<String, Object> e = found.get(path);
        String real = String.valueOf(e.get("key")), now = String.valueOf(e.get("value"));
        if (now.equals(value)) return real + " is already " + value + ".";
        if (now.matches("(?i)true|false") && !value.matches("(?i)true|false")) return real + " is a switch: the value must be True or False.";
        if (now.matches("-?\\d+(\\.\\d+)?") && !value.matches("-?\\d+(\\.\\d+)?")) return real + " is a number: the value must be a number too.";
        if (now.matches("-?\\d+") && value.contains(".") && !String.valueOf(e.get("default")).contains("."))
            return real + " is a whole number.";
        String h = String.valueOf(hash.get(path));
        add(t, tr("Настройка {0}", real), path, List.of(change(real, now, value)), tr("Заработает после перезапуска гейм-сервера."),
                () -> studio.cfgSet(path, Map.of(real, value), h));
        return "Suggestion shown to the user: " + path + ": " + real + " " + now + " -> " + value + ". Nothing is written yet. Tell the user to check the card under this answer and press the button " + tr("Применить") + " on it.";
    }

    // ------------------------------------------------------------ respawn

    private String proposeRespawn(String kind, String factor, String name, Trace t) throws Exception {
        double f;
        try {
            f = Double.parseDouble(factor.replace(',', '.'));
        } catch (NumberFormatException e) {
            return "factor must be a number";
        }
        if (!(f > 0 && f <= 1000) || f == 1) return "factor must be above 0, up to 1000 and not 1";
        boolean raid = kind.startsWith("raid");
        if (!raid && !kind.startsWith("monster")) return "kind must be monsters or raidbosses";
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("op", "mulRespawn");
        body.put("value", f);
        if (raid) {
            if (!name.isEmpty()) {
                List<Object> ids = new ArrayList<>();
                for (Map<String, Object> r : rows(studio.list("npc", name, 200), "rows")) if ("RaidBoss".equals(r.get("type"))) ids.add(r.get("id"));
                if (ids.isEmpty()) return "There is no raid boss \"" + name + "\".";
                body.put("ids", ids);
            }
        } else {
            body.put("filter", Map.of("q", name, "noBoss", true));
        }
        Map<String, Object> dry = new LinkedHashMap<>(body);
        dry.put("dryRun", true);
        Map<String, Object> r = studio.respawn(raid ? "raid" : "spawns", dry);
        int n = r.get("changed") instanceof Number c ? c.intValue() : 0;
        if (n == 0) return "No spawn would change" + (name.isEmpty() ? "." : " for \"" + name + "\".");
        List<Map<String, Object>> ch = new ArrayList<>();
        for (Map<String, Object> x : rows(r, "examples")) {
            if (ch.size() >= 6) break;
            ch.add(change(x.get("name") + " (" + x.get("id") + ")", tr("{0} с", raid ? x.get("delayFrom") : x.get("from")), tr("{0} с", raid ? x.get("delayTo") : x.get("to"))));
        }
        add(t, raid ? tr("Респаун рейд-боссов ×{0}, боссов: {1}", factor, n) : tr("Респаун мобов ×{0}, записей: {1}", factor, n), name.isEmpty() ? tr("все") : name, ch,
                tr("Показаны первые примеры. Спауны читаются при старте гейм-сервера."), () -> studio.respawn(raid ? "raid" : "spawns", body));
        return "Suggestion shown to the user: respawn time x" + factor + " for " + n + (raid ? " raid bosses" : " spawn entries") + ". Nothing is written yet. Tell the user to check the card under this answer and press the button " + tr("Применить") + " on it.";
    }

    // ------------------------------------------------------------ files

    private Path root() {
        Path s = config.serverDir();
        if (s == null || config.serverProblem() != null) throw new ApiError(503, tr("Папка сервера не настроена"));
        return s.toAbsolutePath().normalize();
    }

    /** A server file by the path a tool showed: data/…, stats/…, game/config/…. Never outside the server, never a file with secrets. */
    private Path file(String rel) throws IOException {
        String r = rel.replace('\\', '/').strip();
        while (r.startsWith("./") || r.startsWith("/")) r = r.substring(r.indexOf('/') + 1);
        Path root = root();
        for (String prefix : List.of("", "game/", "game/data/", "game/data/scripts/", "game/data/html/")) {
            Path p;
            try {
                p = root.resolve(prefix + r).normalize();
            } catch (java.nio.file.InvalidPathException e) {
                break;
            }
            if (!p.startsWith(root.resolve("game")) && !p.startsWith(root.resolve("login").resolve("config"))) continue;
            if (!Files.isRegularFile(p)) continue;
            Path real = p.toRealPath();
            if (!real.startsWith(root.toRealPath()) || !READABLE.matcher(real.getFileName().toString()).matches() || PRIVATE.matcher(real.getFileName().toString()).matches())
                throw new ApiError(403, tr("Этот файл недоступен"));
            if (Files.size(p) > MAX_FILE) throw new ApiError(413, tr("Файл слишком большой"));
            return p;
        }
        throw new ApiError(404, tr("Нет файла {0}", rel));
    }

    private static String text(Path p) throws IOException {
        try {
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(Files.readAllBytes(p))).toString();
        } catch (CharacterCodingException e) {
            throw new ApiError(422, tr("{0}: файл не в UTF-8 — студия его не открывает", p.getFileName()));
        }
    }

    private String shown(Path p) {
        return root().relativize(p).toString().replace('\\', '/');
    }

    private String readFile(String rel, int line) throws IOException {
        Path p = file(rel);
        String[] l = PASSWORD_LINE.matcher(text(p)).replaceAll("$1 ***").split("\\R", -1);
        int from = Math.clamp(line, 1, l.length);
        StringBuilder b = new StringBuilder(shown(p) + ", " + l.length + " lines, from line " + from + ":\n");
        int i = from;
        for (; i <= l.length && b.length() < MAX_OUT - 200; i++) {
            String s = l[i - 1];
            b.append(s.length() > 400 ? s.substring(0, 400) + "…" : s).append('\n');
        }
        if (i <= l.length) b.append("… continue with line ").append(i);
        return b.toString();
    }

    private String searchFiles(String q, String where, BooleanSupplier stop) throws IOException {
        if (q.length() < 3) return "text is too short";
        Path data = root().resolve("game").resolve("data");
        Path dir = where.equals("scripts") ? data.resolve("scripts") : data; // dialogs lie in html/ and next to the scripts
        Pattern ext = Pattern.compile(where.equals("scripts") ? "(?i).+\\.java" : where.equals("html") ? "(?i).+\\.html?" : "(?i).+\\.xml");
        List<Path> files;
        try (Stream<Path> s = Files.walk(dir)) {
            files = s.filter(p -> ext.matcher(p.getFileName().toString()).matches() && !PRIVATE.matcher(p.getFileName().toString()).matches()).sorted().toList();
        }
        Pattern find = Pattern.compile(Pattern.quote(q), Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
        long until = System.nanoTime() + 15_000_000_000L;
        List<String> hits = java.util.Collections.synchronizedList(new ArrayList<>());
        java.util.concurrent.atomic.AtomicInteger skipped = new java.util.concurrent.atomic.AtomicInteger(), total = new java.util.concurrent.atomic.AtomicInteger();
        files.parallelStream().forEach(p -> {
            if (stop.getAsBoolean() || System.nanoTime() > until) {
                skipped.incrementAndGet();
                return;
            }
            try {
                if (Files.size(p) > MAX_FILE) return;
                String t = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
                java.util.regex.Matcher m = find.matcher(t);
                int inFile = 0;
                while (m.find()) {
                    total.incrementAndGet();
                    if (inFile++ >= 2 || hits.size() > 400) continue;
                    int a = t.lastIndexOf('\n', m.start()) + 1, z = t.indexOf('\n', m.start());
                    String line = t.substring(a, z < 0 ? t.length() : z).strip();
                    int no = 1;
                    for (int i = 0; i < a; i++) if (t.charAt(i) == '\n') no++;
                    hits.add(shown(p) + ":" + no + ": " + (line.length() > 180 ? line.substring(0, 180) + "…" : line));
                }
            } catch (IOException e) {
                skipped.incrementAndGet();
            }
        });
        String note = skipped.get() > 0 ? "\nNot everything was searched: " + skipped.get() + " files left." : "";
        if (hits.isEmpty()) return "\"" + q + "\" is not in " + files.size() + " files." + note;
        List<String> sorted = new ArrayList<>(hits);
        sorted.sort(null);
        return total.get() + " matching lines (a file can have many), the first ones:\n" + String.join("\n", sorted.subList(0, Math.min(14, sorted.size()))) + note;
    }

    private String proposeText(String rel, String old, String neu, Trace t) throws Exception {
        if (old.isBlank()) return "old is empty";
        Path p = file(rel);
        if (!WRITABLE.matcher(p.getFileName().toString()).matches()) return "Only XML and HTML files can be changed this way. For *.ini use propose_config; scripts are changed by the user.";
        String cur = text(p);
        boolean crlf = cur.contains("\r\n");
        String o = eol(old, crlf), n = eol(neu, crlf);
        if (o.equals(n)) return "old and new are the same";
        int at = cur.indexOf(o);
        if (at < 0) return "The text in \"old\" is not in the file. Read the file and copy the text exactly.";
        if (cur.indexOf(o, at + 1) >= 0) return "The text in \"old\" occurs several times. Take a longer piece.";
        String next = cur.substring(0, at) + n + cur.substring(at + o.length());
        if (p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".xml") && !wellFormed(next)) return "The file would no longer be valid XML. Check the tags in \"new\".";
        add(t, tr("Правка файла"), shown(p), List.of(change("", old, neu)), tr("Файл прочитается при старте гейм-сервера или через «Применить в игре»."), () -> {
            if (!text(p).equals(cur)) throw new ApiError(409, tr("Файл изменился после того, как была подготовлена правка. Спросите ещё раз."));
            Map<String, Object> e = history.write(p, "server", "edit", tr("ИИ-помощник: {0}", shown(p)), f -> Files.writeString(f, next, StandardCharsets.UTF_8));
            return Map.of("history", e);
        });
        return "Suggestion shown to the user for " + shown(p) + ". Nothing is written yet. Tell the user to check the card under this answer and press the button " + tr("Применить") + " on it.";
    }

    private static String eol(String s, boolean crlf) {
        String t = s.replace("\r\n", "\n");
        return crlf ? t.replace("\n", "\r\n") : t;
    }

    private static boolean wellFormed(String xml) {
        try {
            javax.xml.parsers.DocumentBuilderFactory f = javax.xml.parsers.DocumentBuilderFactory.newInstance();
            f.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            javax.xml.parsers.DocumentBuilder b = f.newDocumentBuilder();
            b.setErrorHandler(null);
            b.parse(new java.io.ByteArrayInputStream(xml.replace("\uFEFF", "").getBytes(StandardCharsets.UTF_8)));
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------ manual

    private String help(String q) throws IOException {
        List<String> w = new ArrayList<>();
        for (String x : words(q)) w.add(x.length() > 5 ? x.substring(0, x.length() - 2) : x); // Russian and Portuguese endings differ
        Path dir = docs.resolve(l2studio.core.I18n.lang());
        if (w.isEmpty() || !Files.isDirectory(dir)) return "Nothing found in the manual.";
        record Part(int score, String text) {
        }
        List<Part> parts = new ArrayList<>();
        List<Path> files;
        try (Stream<Path> s = Files.list(dir)) {
            files = s.filter(p -> p.toString().endsWith(".md")).sorted().toList();
        }
        for (Path f : files) for (String part : Files.readString(f, StandardCharsets.UTF_8).split("(?m)^(?=#{1,3} )")) {
            String low = part.toLowerCase(Locale.ROOT), head = low.lines().findFirst().orElse("");
            int s = 0;
            for (String x : w) s += head.contains(x) ? 5 : low.contains(x) ? 2 : 0;
            if (s > 0) parts.add(new Part(s, part.strip()));
        }
        if (parts.isEmpty()) return "Nothing found in the manual.";
        parts.sort((a, b) -> Integer.compare(b.score, a.score));
        StringBuilder b = new StringBuilder();
        for (Part p : parts.subList(0, Math.min(2, parts.size()))) b.append(p.text.length() > 1250 ? p.text.substring(0, 1250) + "…" : p.text).append("\n\n");
        return b.toString();
    }

    // ------------------------------------------------------------ suggestions

    private static Map<String, Object> change(String label, Object from, Object to) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("label", label);
        m.put("from", String.valueOf(from));
        m.put("to", String.valueOf(to));
        return m;
    }

    private synchronized void add(Trace t, String title, String target, List<Map<String, Object>> changes, String note, Apply apply) {
        Map<String, Object> v = new LinkedHashMap<>();
        v.put("id", "p" + seq.incrementAndGet());
        v.put("title", title);
        v.put("target", target);
        v.put("changes", changes);
        v.put("note", note);
        pending.put((String) v.get("id"), new Pending(v, apply));
        while (pending.size() > 50) pending.remove(pending.keySet().iterator().next());
        t.proposals.add(v);
    }

    /** The Apply button. Every suggestion can be applied once. */
    public Map<String, Object> apply(String id) throws Exception {
        Pending p;
        synchronized (this) {
            p = pending.remove(id);
        }
        if (p == null) throw new ApiError(410, tr("Это предложение уже применено или устарело. Спросите ещё раз."));
        Map<String, Object> r;
        try {
            r = p.apply.run();
        } catch (Exception e) {
            synchronized (this) {
                pending.put(id, p);
            }
            throw e;
        }
        List<Object> ids = new ArrayList<>();
        Object h = r.get("history");
        for (Object o : h instanceof List<?> l ? l : h == null ? List.of() : List.of(h)) if (o instanceof Map<?, ?> m && m.get("id") != null) ids.add(m.get("id"));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("title", p.view.get("title"));
        out.put("history", ids);
        return out;
    }
}

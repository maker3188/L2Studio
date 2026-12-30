// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.Config;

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
import java.util.stream.Stream;

/**
 * Static quest dossier: every quest script is read as text and its NPC ids, item ids and html pages are checked
 * against the server data. It cannot tell whether the quest logic is correct; it finds quests that cannot start
 * or that point at things that do not exist.
 */
public final class QuestDossier {
    private static final Pattern CONST_INT = Pattern.compile("static\\s+final\\s+int\\s+(\\w+)\\s*=\\s*(-?\\d+)\\s*;");
    private static final Pattern CONST_ARR = Pattern.compile("static\\s+final\\s+int\\s*\\[\\]\\s+(\\w+)\\s*=\\s*\\{([^}]*)\\}");
    private static final Pattern NPC_CALL = Pattern.compile("\\b(addStartNpc|addTalkId|addFirstTalkId|addKillId|addAttackId|addSpawnId)\\s*\\(");
    private static final Pattern ITEM_CALL = Pattern.compile("\\b(giveItems|takeItems|hasQuestItems|getQuestItemsCount|rewardItems|hasAtLeastOneQuestItem|hasAllQuestItems|takeAllItems|registerQuestItems)\\s*\\(");
    private static final Pattern HTML_LIT = Pattern.compile("\"([A-Za-z0-9_\\-]+\\.html?)\"");
    private static final Pattern SUPER_ID = Pattern.compile("super\\s*\\(\\s*(\\d+)");
    private static final Pattern MIN_LEVEL = Pattern.compile("MIN_LEVEL\\s*=\\s*(\\d+)");

    private final Config config;
    private final NpcIndex npcs;

    public QuestDossier(Config config, NpcIndex npcs) {
        this.config = config;
        this.npcs = npcs;
    }

    private static Map<String, Object> issue(String sev, String text) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sev", sev);
        m.put("text", text);
        return m;
    }

    private static String read(Path p) throws java.io.IOException {
        return new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
    }

    /** Text between the parenthesis opened at 'open' (the index after '(') and its matching ')'. */
    private static String balanced(String t, int open) {
        int depth = 1;
        for (int i = open; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '(') depth++;
            else if (c == ')' && --depth == 0) return t.substring(open, i);
        }
        return t.substring(open);
    }

    /** Arguments of a call → ids: digits, or constants (int / int[]) of the same file. */
    private static List<Integer> ids(String args, Map<String, int[]> consts, boolean skipFirst) {
        List<Integer> out = new ArrayList<>();
        String[] parts = args.split(",");
        for (int i = skipFirst ? 1 : 0; i < parts.length; i++) {
            String t = parts[i].trim();
            if (t.matches("-?\\d+")) out.add(Integer.parseInt(t));
            else if (consts.containsKey(t)) for (int v : consts.get(t)) out.add(v);
            else {
                Matcher m = Pattern.compile("\\{([^}]*)\\}").matcher(t);
                if (m.find()) for (String x : m.group(1).split(",")) if (x.trim().matches("-?\\d+")) out.add(Integer.parseInt(x.trim()));
            }
        }
        return out;
    }

    /** Folders / files switched off in config/Scripts.xml (an exclude without a matching include). */
    private Map<String, Set<String>> excludes() {
        Map<String, Set<String>> out = new HashMap<>();
        Path f = config.serverDir().resolve("game").resolve("config").resolve("Scripts.xml");
        if (!Files.isRegularFile(f)) return out;
        try {
            String t = read(f).replaceAll("(?s)<!--.*?-->", "");
            Matcher m = Pattern.compile("<exclude\\s+file=\"([^\"]+)\"\\s*(?:/>|>(.*?)</exclude>)", Pattern.DOTALL).matcher(t);
            while (m.find()) {
                Set<String> inc = new LinkedHashSet<>();
                if (m.group(2) != null) {
                    Matcher im = Pattern.compile("<include\\s+file=\"([^\"]+)\"").matcher(m.group(2));
                    while (im.find()) inc.add(im.group(1));
                }
                out.put(m.group(1), inc);
            }
        } catch (java.io.IOException e) {
            // no exclusions known
        }
        return out;
    }

    /** What the quest scripts mention: folder name -> facts. */
    private record Scan(Map<String, Map<String, Object>> parsed, Set<Integer> allItem, Map<String, Map<String, Set<Integer>>> roles,
                        Map<String, Set<Integer>> itemsOf, Map<String, Set<String>> htmlRefs, Map<String, Set<String>> htmlFiles) {
    }

    private static Scan scan(Path root) throws java.io.IOException {
        Map<String, Map<String, Object>> parsed = new TreeMap<>();
        Set<Integer> allItem = new LinkedHashSet<>();
        Map<String, Map<String, Set<Integer>>> roles = new HashMap<>();
        Map<String, Set<Integer>> itemsOf = new HashMap<>();
        Map<String, Set<String>> htmlRefs = new HashMap<>(), htmlFiles = new HashMap<>();
        List<Path> dirs;
        try (Stream<Path> w = Files.list(root)) {
            dirs = w.filter(Files::isDirectory).sorted().toList();
        }
        for (Path dir : dirs) {
            String name = dir.getFileName().toString();
            if (!name.startsWith("Q")) continue;
            Path java = dir.resolve(name + ".java");
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("name", name);
            Matcher nm = Pattern.compile("^Q(\\d+)_(.*)$").matcher(name);
            row.put("id", nm.find() ? Integer.parseInt(nm.group(1)) : 0);
            row.put("title", nm.reset().find() ? nm.group(2).replaceAll("([a-z])([A-Z])", "$1 $2") : name);
            parsed.put(name, row);
            Set<String> files = new LinkedHashSet<>();
            try (Stream<Path> w = Files.list(dir)) {
                for (Path f : (Iterable<Path>) w::iterator) {
                    String n = f.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (n.endsWith(".htm") || n.endsWith(".html")) files.add(n);
                }
            }
            htmlFiles.put(name, files);
            if (!Files.isRegularFile(java)) {
                row.put("noScript", true);
                continue;
            }
            String text = read(java).replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("(?m)//.*$", "");
            Map<String, int[]> consts = new HashMap<>();
            Matcher cm = CONST_INT.matcher(text);
            while (cm.find()) consts.put(cm.group(1), new int[] {Integer.parseInt(cm.group(2))});
            Matcher am = CONST_ARR.matcher(text);
            while (am.find()) {
                List<Integer> v = ids(am.group(2), consts, false);
                consts.put(am.group(1), v.stream().mapToInt(Integer::intValue).toArray());
            }
            Matcher mm = MIN_LEVEL.matcher(text);
            row.put("minLevel", mm.find() ? Integer.parseInt(mm.group(1)) : null);
            Matcher sm = SUPER_ID.matcher(text);
            if (sm.find() && ((Integer) row.get("id")) != 0 && Integer.parseInt(sm.group(1)) != (Integer) row.get("id"))
                row.put("idMismatch", Integer.parseInt(sm.group(1)));
            Map<String, Set<Integer>> r = new LinkedHashMap<>();
            Matcher nc = NPC_CALL.matcher(text);
            while (nc.find()) {
                String role = switch (nc.group(1)) {
                    case "addStartNpc" -> "start";
                    case "addTalkId", "addFirstTalkId" -> "talk";
                    case "addKillId", "addAttackId" -> "kill";
                    default -> "spawn";
                };
                for (int id : ids(balanced(text, nc.end()), consts, false)) {
                    r.computeIfAbsent(role, k -> new LinkedHashSet<>()).add(id);
                }
            }
            roles.put(name, r);
            Set<Integer> it = new LinkedHashSet<>();
            Matcher ic = ITEM_CALL.matcher(text);
            while (ic.find()) {
                String fn = ic.group(1);
                boolean reg = fn.equals("registerQuestItems");
                boolean single = fn.equals("giveItems") || fn.equals("takeItems") || fn.equals("rewardItems") || fn.equals("getQuestItemsCount"); // (player, itemId, count)
                String argText = balanced(text, ic.end());
                if (single) {
                    String[] at = argText.split(",");
                    argText = at.length > 1 ? at[1] : ""; // only the item id; an unresolvable one (Inventory.ADENA_ID) must not fall through to the count
                }
                List<Integer> got = ids(argText, consts, !reg && !single);
                for (int id : got) if (id > 0) it.add(id);
            }
            itemsOf.put(name, it);
            allItem.addAll(it);
            Set<String> refs = new LinkedHashSet<>();
            Matcher hm = HTML_LIT.matcher(text);
            while (hm.find()) if (!hm.group(1).startsWith("-")) refs.add(hm.group(1).toLowerCase(Locale.ROOT)); // "-01.html" is the tail of npcId + "-01.html"
            htmlRefs.put(name, refs);
        }
        return new Scan(parsed, allItem, roles, itemsOf, htmlRefs, htmlFiles);
    }

    private Scan linkScan;
    private long linkScanAt;
    private long linkScanVersion = -1;

    /**
     * Links between quests and the rest of the data. With an NPC or an item: the quests that mention it; with a script file: its NPCs and items.
     * names: script file -> quest name.
     */
    public synchronized Map<String, Object> links(int npc, int item, String file, Map<String, String> names) throws Exception {
        Path root = config.serverDir().resolve("game").resolve("data").resolve("scripts").resolve("quests");
        Map<String, Object> res = new LinkedHashMap<>();
        if (!Files.isDirectory(root)) return Map.of("quests", List.of(), "npcs", List.of(), "items", List.of());
        long version = l2studio.core.History.version;
        if (linkScan == null || linkScanVersion != version || System.currentTimeMillis() - linkScanAt > 120_000) {
            linkScan = scan(root);
            linkScanVersion = version;
            linkScanAt = System.currentTimeMillis();
        }
        List<Map<String, Object>> quests = new ArrayList<>();
        if (npc > 0 || item > 0) {
            for (String name : linkScan.parsed.keySet()) {
                List<String> as = new ArrayList<>();
                if (npc > 0) linkScan.roles.getOrDefault(name, Map.of()).forEach((role, ids) -> {
                    if (ids.contains(npc)) as.add(role);
                });
                if (item > 0 && linkScan.itemsOf.getOrDefault(name, Set.of()).contains(item)) as.add("item");
                String f = name + "/" + name + ".java";
                if (as.isEmpty() || !names.containsKey(f)) continue;
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("file", f);
                o.put("name", names.get(f));
                o.put("roles", as);
                o.put("minLevel", linkScan.parsed.get(name).get("minLevel"));
                quests.add(o);
            }
        }
        res.put("quests", quests);
        List<Map<String, Object>> npcList = new ArrayList<>(), itemList = new ArrayList<>();
        if (file != null && file.indexOf('/') > 0) {
            String name = file.substring(0, file.indexOf('/'));
            Map<Integer, Map<String, Object>> byId = new LinkedHashMap<>();
            for (Map.Entry<String, Set<Integer>> en : linkScan.roles.getOrDefault(name, Map.of()).entrySet()) {
                for (int id : en.getValue()) {
                    Map<String, Object> o = byId.get(id);
                    if (o == null) {
                        o = new LinkedHashMap<>();
                        o.put("id", id);
                        o.put("name", npcs.levelType(id) == null ? null : npcs.npcName(id));
                        o.put("roles", new ArrayList<String>());
                        byId.put(id, o);
                    }
                    @SuppressWarnings("unchecked")
                    List<String> l = (List<String>) o.get("roles");
                    l.add(en.getKey());
                }
            }
            npcList.addAll(byId.values());
            Set<Integer> its = linkScan.itemsOf.getOrDefault(name, Set.of());
            Map<Integer, Map<String, Object>> info = npcs.itemIndex().craftInfo(its);
            for (int id : its) {
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("id", id);
                o.put("name", info.get(id) == null ? null : info.get(id).get("name"));
                itemList.add(o);
            }
        }
        res.put("npcs", npcList);
        res.put("items", itemList);
        return res;
    }

    public Map<String, Object> run(Map<String, Object> body) throws Exception {
        Path root = config.serverDir().resolve("game").resolve("data").resolve("scripts").resolve("quests");
        String q = String.valueOf(body.getOrDefault("q", "")).trim().toLowerCase(Locale.ROOT);
        boolean onlyProblems = !Boolean.FALSE.equals(body.get("problems"));
        int limit = (int) Math.max(1, Math.min(600, Long.parseLong(String.valueOf(body.getOrDefault("limit", 300)))));
        Map<String, Object> res = new LinkedHashMap<>();
        if (!Files.isDirectory(root)) {
            res.put("summary", Map.of("quests", 0));
            res.put("rows", List.of());
            res.put("notes", List.of(tr("Нет папки data/scripts/quests")));
            return res;
        }
        Map<String, Set<String>> excl = excludes();
        Scan scan = scan(root);
        Map<String, Map<String, Object>> parsed = scan.parsed;
        Set<Integer> allItem = scan.allItem;
        Map<String, Map<String, Set<Integer>>> roles = scan.roles;
        Map<String, Set<Integer>> itemsOf = scan.itemsOf;
        Map<String, Set<String>> htmlRefs = scan.htmlRefs, htmlFiles = scan.htmlFiles;

        Set<String> anyQuestHas = new java.util.HashSet<>(); // pages may be served by another quest the script hands the event to
        for (Set<String> f : htmlFiles.values()) anyQuestHas.addAll(f);
        Path htmlRoot = config.serverDir().resolve("game").resolve("data").resolve("html");
        if (Files.isDirectory(htmlRoot)) {
            try (Stream<Path> w = Files.walk(htmlRoot)) { // the server also falls back to data/html (tutorial pages and the like)
                for (Path f : (Iterable<Path>) w::iterator) {
                    String n = f.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (n.endsWith(".htm") || n.endsWith(".html")) anyQuestHas.add(n);
                }
            }
        }
        Map<Integer, Map<String, Object>> npcInfo = new HashMap<>();
        for (Map<String, Object> n : npcs.spawnedNpcs()) npcInfo.put((int) n.get("id"), n);
        Map<Integer, Map<String, Object>> itemInfo = npcs.itemIndex().craftInfo(allItem);

        List<Map<String, Object>> rows = new ArrayList<>();
        int disabled = 0, errQ = 0, warnQ = 0;
        for (Map.Entry<String, Map<String, Object>> e : parsed.entrySet()) {
            String name = e.getKey();
            Map<String, Object> row = e.getValue();
            if (!q.isEmpty() && !(name.toLowerCase(Locale.ROOT).contains(q) || String.valueOf(row.get("id")).equals(q))) {
                // also match by NPC id of the quest
                boolean hit = false;
                if (q.matches("\\d+")) for (Set<Integer> s : roles.getOrDefault(name, Map.of()).values()) if (s.contains(Integer.parseInt(q))) hit = true;
                if (!hit) continue;
            }
            List<Map<String, Object>> issues = new ArrayList<>();
            boolean off = false;
            for (Map.Entry<String, Set<String>> x : excl.entrySet()) {
                String f = x.getKey();
                if ((f.equals("quests") || f.equals(name) || f.equals(name + ".java")) && !x.getValue().contains(name) && !x.getValue().contains(name + ".java")) off = true;
            }
            row.put("disabled", off);
            if (off) {
                disabled++;
                issues.add(issue("info", tr("Квест отключён в config/Scripts.xml — не загрузится")));
            } else if (Boolean.TRUE.equals(row.get("noScript"))) {
                issues.add(issue("warn", tr("В папке нет {0}.java: квест не загрузится", name)));
            } else {
                if (row.get("idMismatch") != null) issues.add(issue("warn", tr("Номер в имени папки ({0}) не совпадает с super({1})", row.get("id"), row.get("idMismatch"))));
                Map<String, Set<Integer>> r = roles.getOrDefault(name, Map.of());
                List<Map<String, Object>> npcList = new ArrayList<>();
                if (!r.containsKey("start")) issues.add(issue("info", tr("Нет addStartNpc — квест начинается событием/скриптом, а не диалогом")));
                for (Map.Entry<String, Set<Integer>> role : r.entrySet()) {
                    for (int id : role.getValue()) {
                        Map<String, Object> info = npcInfo.get(id);
                        String nm;
                        int spawns = 0;
                        boolean exists;
                        if (info != null) {
                            nm = String.valueOf(info.get("name"));
                            spawns = ((Number) info.get("spawns")).intValue();
                            exists = true;
                        } else {
                            String[] lt = npcs.levelType(id);
                            exists = lt != null;
                            nm = exists ? npcs.npcName(id) : null;
                        }
                        Map<String, Object> o = new LinkedHashMap<>();
                        o.put("id", id);
                        o.put("role", role.getKey());
                        o.put("name", nm);
                        o.put("spawns", spawns);
                        npcList.add(o);
                        String roleRu = switch (role.getKey()) {
                            case "start" -> tr("стартовый NPC");
                            case "kill" -> tr("моб");
                            case "talk" -> tr("NPC диалога");
                            default -> "NPC";
                        };
                        if (!exists) issues.add(issue("error", tr("{0} {1} отсутствует на сервере", roleRu, id)));
                        else if (spawns == 0 && !role.getKey().equals("spawn"))
                            issues.add(issue(role.getKey().equals("start") ? "error" : "warn", tr("{0} {1} (#{2}) нигде не стоит в spawns/{3}", roleRu, nm, id, role.getKey().equals("start") ? tr(" — квест не взять") : "")));
                    }
                }
                row.put("npcs", npcList);
                List<Map<String, Object>> itemList = new ArrayList<>();
                for (int id : itemsOf.getOrDefault(name, Set.of())) {
                    Map<String, Object> info = itemInfo.get(id);
                    Map<String, Object> o = new LinkedHashMap<>();
                    o.put("id", id);
                    o.put("name", info == null ? null : info.get("name"));
                    itemList.add(o);
                    if (info == null) issues.add(issue("error", tr("Предмет {0} отсутствует на сервере (giveItems/takeItems/hasQuestItems)", id)));
                }
                row.put("items", itemList);
                Set<String> have = htmlFiles.getOrDefault(name, Set.of());
                List<String> htmlList = new ArrayList<>();
                for (String h : htmlRefs.getOrDefault(name, Set.of())) {
                    htmlList.add(h);
                    if (!have.contains(h) && !anyQuestHas.contains(h)) issues.add(issue("error", tr("Страница {0} упомянута в скрипте, но файла в папке квеста нет — игрок увидит пустое окно", h)));
                }
                row.put("html", htmlList);
            }
            boolean hasErr = issues.stream().anyMatch(x -> "error".equals(x.get("sev")));
            boolean hasWarn = issues.stream().anyMatch(x -> "warn".equals(x.get("sev")));
            if (hasErr) errQ++;
            else if (hasWarn) warnQ++;
            row.put("issues", issues);
            row.put("_rank", hasErr ? 0 : hasWarn ? 1 : issues.isEmpty() ? 3 : 2);
            rows.add(row);
        }
        rows.sort((x, y) -> {
            int c = Integer.compare((int) x.get("_rank"), (int) y.get("_rank"));
            return c != 0 ? c : Integer.compare((int) x.get("id"), (int) y.get("id"));
        });
        List<Map<String, Object>> shown = new ArrayList<>();
        int total = 0;
        for (Map<String, Object> r : rows) {
            boolean problem = (int) r.get("_rank") < 2;
            r.remove("_rank");
            if (onlyProblems && !problem) continue;
            total++;
            if (shown.size() < limit) {
                if (q.isEmpty()) {
                    r.remove("npcs");
                    r.remove("items");
                    r.remove("html");
                }
                shown.add(r);
            }
        }
        Map<String, Object> sum = new LinkedHashMap<>();
        sum.put("quests", parsed.size());
        sum.put("disabled", disabled);
        sum.put("withErrors", errQ);
        sum.put("withWarnings", warnQ);
        res.put("summary", sum);
        res.put("rows", shown);
        res.put("total", total);
        res.put("notes", List.of(
                tr("Статический разбор текста скриптов: id NPC, предметов и страницы html сверяются с данными сервера. Логику условий (cond, награды, уровни) он не проверяет — квест всё равно нужно пройти руками."),
                tr("Id, заданные не числом и не константой файла (например, из чужого класса), пропускаются.")));
        return res;
    }
}

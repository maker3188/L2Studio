// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.Config;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * S2.1 "player clicker" (static form): opens the dialog of every spawned NPC the way the server resolves it
 * (Npc.getHtmlPath and the per-class overrides), then presses every button (bypass) and checks where it leads:
 * html page, multisell, buylist (with the NPC allow-lists), teleport table, quest. Nothing is started; the rules
 * are the ones of the Mobius sources. Dialogs driven by scripts (Script / quest events) are only counted.
 */
public final class DialogClicker {
    private static final Pattern ACTION = Pattern.compile("action\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')", Pattern.CASE_INSENSITIVE);
    private static final Pattern ITEM_ID = Pattern.compile("<(?:item|ingredient|production)\\b[^>]*?\\bid\\s*=\\s*\"(-?\\d+)\"");
    private static final Pattern NPC_TAG = Pattern.compile("<npc>\\s*(\\d+)\\s*</npc>");
    private static final Pattern LOC = Pattern.compile("<location\\b([^>]*)/?>");
    private static final Pattern ATTR = Pattern.compile("(\\w+)\\s*=\\s*\"([^\"]*)\"");
    private static final int MAX_PAGES = 40;

    private final Config config;
    private final NpcIndex npcs;

    public DialogClicker(Config config, NpcIndex npcs) {
        this.config = config;
        this.npcs = npcs;
    }

    private record Page(String path, String text) {
    }

    private record Multi(int entries, Set<Integer> items, Set<Integer> npcIds) {
    }

    private record Loc(String name, int x, int y, int z, int feeId) {
    }

    private static String dirOf(String type) {
        if (type == null) return "default";
        if (type.startsWith("VillageMaster")) return "villagemaster";
        return switch (type) {
            case "Merchant" -> "merchant";
            case "Guard" -> "guard";
            case "Fisherman" -> "fisherman";
            case "Adventurer" -> "adventurer_guildsman";
            case "Teleporter", "DungeonGatekeeper" -> "teleporter";
            case "Trainer" -> "trainer";
            case "Warehouse" -> "warehouse";
            case "PetManager" -> "petmanager";
            case "FortLogistics" -> "fortress";
            case "SchemeBuffer" -> "mods/SchemeBuffer";
            case "UCManager", "UCHelper" -> "undergroundColiseum";
            case "KrateisCubeManager", "KrateisMatchManager" -> "krateisCube";
            default -> "default";
        };
    }

    /** Types that must show a page: a missing page is an error there (the server has no fallback for them). */
    private static boolean strict(String type) {
        return type != null && (type.equals("Merchant") || type.equals("Teleporter") || type.equals("DungeonGatekeeper") || type.equals("Warehouse")
                || type.equals("Trainer") || type.equals("Fisherman") || type.equals("Adventurer") || type.equals("PetManager") || type.startsWith("VillageMaster"));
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

    public Map<String, Object> run(Map<String, Object> body) throws Exception {
        Path data = config.serverDir().resolve("game").resolve("data");
        Path html = data.resolve("html");
        String q = String.valueOf(body.getOrDefault("q", "")).trim().toLowerCase(Locale.ROOT);
        boolean onlyProblems = !Boolean.FALSE.equals(body.get("problems"));
        int limit = (int) Math.max(1, Math.min(1000, Long.parseLong(String.valueOf(body.getOrDefault("limit", 300)))));

        // ---- indexes
        Map<String, Path> pages = new HashMap<>();
        if (Files.isDirectory(html)) {
            try (Stream<Path> w = Files.walk(html)) {
                for (Path f : (Iterable<Path>) w::iterator) {
                    String n = f.getFileName().toString().toLowerCase(Locale.ROOT);
                    if (Files.isRegularFile(f) && (n.endsWith(".htm") || n.endsWith(".html"))) pages.put(html.relativize(f).toString().replace('\\', '/').toLowerCase(Locale.ROOT), f);
                }
            }
        }
        Map<String, Multi> multi = new HashMap<>();
        Map<Integer, Multi> buy = new HashMap<>();
        loadLists(data.resolve("multisell"), multi, null);
        loadLists(data.resolve("buylists"), null, buy);
        Map<Integer, List<Loc>> tele = loadTeleporters(data.resolve("teleporters"));
        Set<String> scripts = scriptNames(data.resolve("scripts"));
        Map<Integer, String> scriptOf = scriptIds(data.resolve("scripts"));

        Map<String, String> pageCache = new HashMap<>();
        Set<Integer> itemIds = new HashSet<>();

        List<Map<String, Object>> spawned = npcs.spawnedNpcs();
        List<Map<String, Object>> out = new ArrayList<>();
        List<Set<Integer>> mineList = new ArrayList<>();
        Map<String, Integer> byKind = new LinkedHashMap<>();
        int withDialog = 0, noDialog = 0, totalPages = 0, totalLinks = 0, errNpc = 0, warnNpc = 0, scriptLinks = 0, scanned = 0;
        for (Map<String, Object> n : spawned) {
            int id = (int) n.get("id");
            String type = (String) n.get("type");
            String name = String.valueOf(n.get("name"));
            if (!q.isEmpty() && !(String.valueOf(id).equals(q) || name.toLowerCase(Locale.ROOT).contains(q) || String.valueOf(type).toLowerCase(Locale.ROOT).contains(q))) continue;
            String dir = dirOf(type);
            String entry = "data/html/" + dir + "/" + id + ".htm";
            String entryKey = (dir + "/" + id + ".htm").toLowerCase(Locale.ROOT);
            boolean teleType = "Teleporter".equals(type) || "DungeonGatekeeper".equals(type);
            if (!strict(type) && !pages.containsKey(entryKey) && !"Guard".equals(type)) {
                noDialog++; // quest givers, monsters, scripted NPCs: nothing to click
                continue;
            }
            scanned++;
            List<Map<String, Object>> issues = new ArrayList<>();
            Set<Integer> mine = new HashSet<>();
            int pageCount = 0, linkCount = 0;
            if (!pages.containsKey(entryKey)) {
                noDialog++;
                if (scriptOf.containsKey(id)) issues.add(issue("info", tr("Нет страницы {0}: NPC упомянут в скрипте {1} — диалог ведёт он (живой прогон)", entry, scriptOf.get(id))));
                else if (teleType && tele.containsKey(id)) issues.add(issue("info", tr("Нет страницы {0}, но есть таблица телепортов — диалог ведёт скрипт", entry)));
                else issues.add(issue(strict(type) ? "error" : "warn", tr("Нет стартовой страницы {0}: игрок ничего не увидит (тип {1})", entry, type)));
            } else {
                withDialog++;
                ArrayDeque<String> queue = new ArrayDeque<>();
                Set<String> seen = new HashSet<>();
                queue.add(entryKey);
                seen.add(entryKey);
                while (!queue.isEmpty() && pageCount < MAX_PAGES) {
                    String key = queue.poll();
                    Path file = pages.get(key);
                    String text = pageCache.computeIfAbsent(key, k -> {
                        try {
                            return read(file);
                        } catch (java.io.IOException e) {
                            return "";
                        }
                    });
                    pageCount++;
                    Matcher am = ACTION.matcher(text);
                    while (am.find()) {
                        String act = am.group(1) != null ? am.group(1) : am.group(2);
                        String t = act.trim();
                        if (!t.toLowerCase(Locale.ROOT).startsWith("bypass")) continue;
                        String cmd = t.substring(6).trim();
                        if (cmd.startsWith("-h ")) cmd = cmd.substring(3).trim();
                        String[] parts = cmd.split("\\s+", 2);
                        String head = parts[0].replace("%objectId%", "").replaceFirst("^npc__?", "").toLowerCase(Locale.ROOT);
                        String arg = parts.length > 1 ? parts[1].trim() : "";
                        linkCount++;
                        String where = tr(" (стр. {0})", key.substring(key.lastIndexOf('/') + 1));
                        switch (head) {
                            case "chat" -> {
                                if (!arg.matches("-?\\d+")) break;
                                int v = Integer.parseInt(arg);
                                String nk = (dir + "/" + id + (v == 0 ? "" : "-" + v) + ".htm").toLowerCase(Locale.ROOT);
                                if (!pages.containsKey(nk)) issues.add(issue("error", tr("Chat {0} → нет страницы {1}/{2}{3}.htm{4}", v, dir, id, v == 0 ? "" : "-" + v, where)));
                                else if (seen.add(nk)) queue.add(nk);
                                byKind.merge("Chat", 1, Integer::sum);
                            }
                            case "link" -> {
                                String nk = arg.toLowerCase(Locale.ROOT);
                                if (!pages.containsKey(nk)) issues.add(issue("error", tr("Link → нет файла data/html/{0}{1}", arg, where)));
                                else if (seen.add(nk)) queue.add(nk);
                                byKind.merge("Link", 1, Integer::sum);
                            }
                            case "multisell", "exc_multisell" -> {
                                byKind.merge("Multisell", 1, Integer::sum);
                                Multi m = multi.get(arg.toLowerCase(Locale.ROOT));
                                if (m == null) issues.add(issue("error", tr("Мультиселл {0} не найден{1}", arg, where)));
                                else {
                                    if (m.entries() == 0) issues.add(issue("error", tr("Мультиселл {0} пуст{1}", arg, where)));
                                    if (!m.npcIds().isEmpty() && !m.npcIds().contains(id)) issues.add(issue("error", tr("Мультиселл {0} не разрешён этому NPC (список npc в файле){1}", arg, where)));
                                    mine.addAll(m.items());
                                }
                            }
                            case "buy" -> {
                                byKind.merge("Buy", 1, Integer::sum);
                                if (!arg.matches("\\d+")) break;
                                Multi m = buy.get(Integer.parseInt(arg));
                                if (m == null) issues.add(issue("error", tr("Список покупки {0} не найден{1}", arg, where)));
                                else {
                                    if (m.entries() == 0) issues.add(issue("error", tr("Список покупки {0} пуст{1}", arg, where)));
                                    if (!m.npcIds().contains(id)) issues.add(issue("error", tr("NPC нет в списке npc магазина {0}: сервер ответит «Npc not allowed in BuyList»{1}", arg, where)));
                                    mine.addAll(m.items());
                                }
                            }
                            case "showteleports", "teleport", "tele" -> {
                                byKind.merge("Teleport", 1, Integer::sum);
                                if (!tele.containsKey(id) && head.equals("showteleports")) issues.add(issue("error", tr("Кнопка «Teleport», но таблицы телепортов teleporters/*/{0}.xml нет{1}", id, where)));
                            }
                            case "quest" -> {
                                byKind.merge("Quest", 1, Integer::sum);
                                if (!arg.isEmpty() && !scripts.contains(arg.split("\\s+")[0].toLowerCase(Locale.ROOT))) issues.add(issue("warn", tr("Квест «{0}» не найден среди скриптов{1}", arg.split("\\s+")[0], where)));
                            }
                            case "script" -> scriptLinks++;
                            default -> byKind.merge("other", 1, Integer::sum);
                        }
                    }
                }
                if (!queue.isEmpty()) issues.add(issue("info", tr("Обход остановлен на {0} страницах", MAX_PAGES)));
            }
            if (tele.containsKey(id)) {
                int bad = 0;
                for (Loc l : tele.get(id)) {
                    if (l.x() == 0 && l.y() == 0 && l.z() == 0) {
                        issues.add(issue("error", tr("Телепорт «{0}» ведёт в 0,0,0", l.name())));
                        bad++;
                    }
                    if (l.feeId() > 0) mine.add(l.feeId());
                }
                if (tele.get(id).isEmpty() && bad == 0) issues.add(issue("warn", tr("Таблица телепортов пуста")));
            } else if (teleType) {
                issues.add(issue(scriptOf.containsKey(id) ? "info" : "warn", tr("Телепортёр без таблицы teleporters/*/{0}.xml{1}", id, scriptOf.containsKey(id) ? tr(" (NPC упомянут в скрипте {0})", scriptOf.get(id)) : "")));
            }
            totalPages += pageCount;
            totalLinks += linkCount;
            itemIds.addAll(mine);
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("id", id);
            o.put("name", name);
            o.put("type", type);
            o.put("spawns", n.get("spawns"));
            o.put("entry", entry);
            o.put("pages", pageCount);
            o.put("links", linkCount);
            o.put("issues", issues);
            out.add(o);
            mineList.add(mine);
        }
        // items referenced by the shops reached above must exist
        Map<Integer, Map<String, Object>> known = npcs.itemIndex().craftInfo(itemIds);
        Set<Integer> missing = new java.util.TreeSet<>();
        for (int it : itemIds) if (it > 0 && it != 65336 && it != 65436 && !known.containsKey(it)) missing.add(it);
        for (int k = 0; k < out.size(); k++) {
            @SuppressWarnings("unchecked") List<Map<String, Object>> iss = (List<Map<String, Object>>) out.get(k).get("issues");
            for (int it : mineList.get(k)) if (missing.contains(it)) iss.add(issue("error", tr("В магазине / таблице предмет {0} отсутствует в items — игрок увидит пустую строку", it)));
            boolean hasErr = iss.stream().anyMatch(x -> "error".equals(x.get("sev")));
            boolean hasWarn = iss.stream().anyMatch(x -> "warn".equals(x.get("sev")));
            if (hasErr) errNpc++;
            else if (hasWarn) warnNpc++;
            out.get(k).put("_rank", hasErr ? 0 : hasWarn ? 1 : iss.isEmpty() ? 3 : 2);
        }
        out.sort((x, y) -> {
            int c = Integer.compare((int) x.get("_rank"), (int) y.get("_rank"));
            return c != 0 ? c : Integer.compare((int) x.get("id"), (int) y.get("id"));
        });
        int total = 0;
        List<Map<String, Object>> shown = new ArrayList<>();
        for (Map<String, Object> o : out) {
            if (onlyProblems && (int) o.get("_rank") >= 2) continue;
            o.remove("_rank");
            total++;
            if (shown.size() < limit) shown.add(o);
        }
        Map<String, Object> sum = new LinkedHashMap<>();
        sum.put("npcs", scanned);
        sum.put("withDialog", withDialog);
        sum.put("withoutDialog", noDialog);
        sum.put("pages", totalPages);
        sum.put("buttons", totalLinks);
        sum.put("npcsWithErrors", errNpc);
        sum.put("npcsWithWarnings", warnNpc);
        sum.put("scriptButtons", scriptLinks);
        sum.put("byKind", byKind);
        sum.put("missingShopItems", new ArrayList<>(missing));
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("summary", sum);
        res.put("items", shown);
        res.put("total", total);
        res.put("notes", List.of(
                tr("Это статический обход по правилам сервера: страницы, мультиселлы, магазины, телепорты. Кнопки Script и диалоги квестов ведут скрипты — их проверяет только живой прогон."),
                tr("NPC без страницы показаны, только если их тип обязан иметь диалог (торговец, телепортёр, склад, тренер, рыбак и т.п.).")));
        return res;
    }

    // ------------------------------------------------------------------ loaders

    private static void loadLists(Path dir, Map<String, Multi> multi, Map<Integer, Multi> buy) throws java.io.IOException {
        if (!Files.isDirectory(dir)) return;
        try (Stream<Path> w = Files.walk(dir)) {
            for (Path f : (Iterable<Path>) w::iterator) {
                String n = f.getFileName().toString();
                if (!Files.isRegularFile(f) || !n.toLowerCase(Locale.ROOT).endsWith(".xml")) continue;
                String base = n.substring(0, n.length() - 4);
                String text = read(f);
                Set<Integer> items = new HashSet<>();
                int entries = 0;
                Matcher im = ITEM_ID.matcher(text);
                while (im.find()) items.add(Integer.parseInt(im.group(1)));
                Matcher cnt = Pattern.compile("<item\\b").matcher(text);
                while (cnt.find()) entries++;
                Set<Integer> npcIds = new HashSet<>();
                Matcher nm = NPC_TAG.matcher(text);
                while (nm.find()) npcIds.add(Integer.parseInt(nm.group(1)));
                Multi m = new Multi(entries, items, npcIds);
                if (multi != null) multi.put(base.toLowerCase(Locale.ROOT), m);
                if (buy != null && base.matches("\\d+")) buy.put(Integer.parseInt(base), m);
            }
        }
    }

    private static Map<Integer, List<Loc>> loadTeleporters(Path dir) throws java.io.IOException {
        Map<Integer, List<Loc>> out = new HashMap<>();
        if (!Files.isDirectory(dir)) return out;
        Pattern npcTag = Pattern.compile("<npc\\s+id\\s*=\\s*\"(\\d+)\"[^>]*>(.*?)</npc>", Pattern.DOTALL);
        try (Stream<Path> w = Files.walk(dir)) {
            for (Path f : (Iterable<Path>) w::iterator) {
                if (!Files.isRegularFile(f) || !f.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".xml")) continue;
                Matcher nm = npcTag.matcher(read(f));
                while (nm.find()) {
                    List<Loc> list = out.computeIfAbsent(Integer.parseInt(nm.group(1)), k -> new ArrayList<>());
                    Matcher lm = LOC.matcher(nm.group(2));
                    while (lm.find()) {
                        Map<String, String> at = new HashMap<>();
                        Matcher a = ATTR.matcher(lm.group(1));
                        while (a.find()) at.put(a.group(1), a.group(2));
                        list.add(new Loc(at.getOrDefault("name", ""), num(at.get("x")), num(at.get("y")), num(at.get("z")), num(at.get("feeId"))));
                    }
                }
            }
        }
        return out;
    }

    /** npc id (4-6 digits) -> first script file that mentions it: such NPCs are driven by scripts (onFirstTalk, quests, ai). */
    private static Map<Integer, String> scriptIds(Path dir) throws java.io.IOException {
        Map<Integer, String> out = new HashMap<>();
        if (!Files.isDirectory(dir)) return out;
        Pattern num = Pattern.compile("\\b\\d{4,6}\\b");
        try (Stream<Path> w = Files.walk(dir)) {
            for (Path f : (Iterable<Path>) w::iterator) {
                if (!Files.isRegularFile(f) || !f.getFileName().toString().endsWith(".java")) continue;
                Matcher m = num.matcher(read(f));
                String name = f.getFileName().toString();
                while (m.find()) out.putIfAbsent(Integer.parseInt(m.group()), name);
            }
        }
        return out;
    }

    private static int num(String s) {
        try {
            return s == null ? 0 : Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static Set<String> scriptNames(Path dir) throws java.io.IOException {
        Set<String> out = new HashSet<>();
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> w = Files.walk(dir)) {
            for (Path f : (Iterable<Path>) w::iterator) {
                String n = f.getFileName().toString();
                if (Files.isDirectory(f)) out.add(n.toLowerCase(Locale.ROOT));
                else if (n.endsWith(".java")) out.add(n.substring(0, n.length() - 5).toLowerCase(Locale.ROOT));
            }
        }
        return out;
    }
}

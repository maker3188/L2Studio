// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.Config;
import l2studio.http.WebServer.ApiError;
import l2studio.server.DbCtl;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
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
 * «Boss dossier»: everything an admin needs to know about an epic / raid boss in one place and a list of config problems.
 * Sources: the NPC card, GrandBoss.ini, the DB (grandboss_data / raidboss_spawnlist), the boss scripts (constants, skills,
 * entry conditions read from the Java source), instances/*.xml, zones, doors, shops (is the entry item obtainable).
 */
public final class BossDossier {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());

    private static final Pattern INT_CONST = Pattern.compile(
            "^\\s*(?:private |public |protected )?static final (?:int|long) (\\w+)\\s*=\\s*(-?\\d+)L?\\s*;\\s*(?://\\s*(.*))?$");
    private static final Pattern SKILL = Pattern.compile(
            "static final SkillHolder (\\w+)\\s*=\\s*new SkillHolder\\((\\d+),\\s*(\\d+)\\)\\s*;\\s*(?://\\s*(.*))?");
    private static final Pattern ZONE = Pattern.compile("getZoneById\\((\\d+)");
    private static final Pattern DOOR_ARRAY = Pattern.compile("static final int\\[\\]\\[?\\]? (\\w+)\\s*=");
    private static final Pattern COND = Pattern.compile(
            "getMemberCount|getCommandChannel|getPlayersInside|getLevel\\(\\)\\s*[<>]|isInParty|isLeader|hasQuestItems|getItemByItemId|"
                    + "destroyItemByItemId|takeItems|getQuestItemsCount|isHero|isNoble|getClanId|getReputation|getPkKills|isGM\\(\\)");
    private static final Pattern NEED_ITEM = Pattern.compile("(?:hasQuestItems|takeItems|getQuestItemsCount|getItemByItemId|destroyItemByItemId)\\s*\\(\\s*(?:\\w+\\s*,\\s*)?([A-Z][A-Z0-9_]+)");

    private final Config config;
    private final NpcIndex npcs;
    private final ConfigStudio cfgs;
    private final ShopStudio shops;
    private final DbCtl db;

    private long idsStamp;
    private Set<Integer> zoneIds = Set.of(), doorIds = Set.of();
    private long instStamp;
    private List<Inst> instances = List.of();

    public BossDossier(Config config, NpcIndex npcs, ConfigStudio cfgs, ShopStudio shops, DbCtl db) {
        this.config = config;
        this.npcs = npcs;
        this.cfgs = cfgs;
        this.shops = shops;
        this.db = db;
    }

    private Path data() {
        return config.serverDir().resolve("game").resolve("data");
    }

    // ------------------------------------------------------------------ list

    /** Epic bosses with their live status from the DB. */
    public Map<String, Object> list() throws Exception {
        Map<Integer, List<String>> st = new HashMap<>();
        boolean dbUp = true;
        List<List<String>> rows = sql("select boss_id, status, respawn_time from grandboss_data");
        if (rows == null) dbUp = false;
        else for (List<String> r : rows) st.put(Integer.parseInt(r.get(0)), r);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> n : npcs.npcsOfType("GrandBoss")) {
            List<String> r = st.get((int) n.get("id"));
            n.put("dbStatus", r == null ? null : Integer.parseInt(r.get(1)));
            n.put("dbRespawn", r == null ? null : when(r.get(2)));
            out.add(n);
        }
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("dbUp", dbUp);
        m.put("bosses", out);
        return m;
    }

    // ------------------------------------------------------------------ dossier

    private static final class Check {
        final String sev, text;

        Check(String sev, String text) {
            this.sev = sev;
            this.text = text;
        }
    }

    public Map<String, Object> dossier(int id) throws Exception {
        Map<String, Object> card = npcs.card(id);
        String type = (String) card.get("type");
        if (!Boolean.TRUE.equals(card.get("server"))) throw new ApiError(404, tr("NPC {0} нет на сервере", id));
        List<Check> checks = new ArrayList<>();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("id", id);
        out.put("name", card.get("name"));
        out.put("title", card.get("title"));
        out.put("level", card.get("level"));
        out.put("type", type);
        Object srv = card.get("srv");
        out.put("stats", srv instanceof Map<?, ?> sm ? sm.get("stats") : List.of());
        out.put("info", srv instanceof Map<?, ?> sm ? sm.get("info") : List.of());
        out.put("skills", card.get("skills"));
        out.put("minions", card.get("minions"));
        out.put("spawnCount", card.get("spawnCount"));
        if (!"GrandBoss".equals(type) && !"RaidBoss".equals(type)) checks.add(new Check("info", tr("Это не босс (тип {0}) — досье рассчитано на RaidBoss/GrandBoss", type)));
        double hp = statNum(out.get("stats"), "HP");
        if (hp <= 0) checks.add(new Check("error", tr("HP босса не задан или равен 0")));
        if (card.get("problems") instanceof List<?> pl)
            for (Object po : pl)
                if (po instanceof Map<?, ?> p && !"info".equals(String.valueOf(p.get("sev"))))
                    checks.add(new Check("error".equals(String.valueOf(p.get("sev"))) ? "error" : "warn", tr("Карточка NPC: {0} — {1}", p.get("title"), p.get("text"))));

        // ---- scripts
        List<Map<String, Object>> scripts = scripts(id, checks);
        out.put("scripts", scripts);

        // ---- respawn: GrandBoss.ini + DB
        Map<String, Object> respawn = new LinkedHashMap<>();
        String bossWord = String.valueOf(card.get("name")).replaceAll("[^A-Za-z]", "").toLowerCase(Locale.ROOT);
        List<Map<String, Object>> ini = new ArrayList<>();
        double interval = -1, random = -1;
        Map<String, Object> grandIni = null;
        try {
            grandIni = cfgs.read("game/GrandBoss.ini");
        } catch (Exception ex) {
            respawn.put("note", tr("GrandBoss.ini не найден: {0}", ex.getMessage()));
        }
        if (grandIni != null && bossWord.length() >= 3) {
            for (Object eo : (List<?>) grandIni.get("entries")) {
                Map<?, ?> e = (Map<?, ?>) eo;
                String key = String.valueOf(e.get("key"));
                if (!key.toLowerCase(Locale.ROOT).contains(bossWord)) continue;
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("key", key);
                o.put("value", e.get("value"));
                o.put("default", e.get("default"));
                o.put("comment", e.get("comment"));
                ini.add(o);
                double v = num(String.valueOf(e.get("value")));
                if (key.startsWith("IntervalOf")) interval = v;
                if (key.startsWith("RandomOf")) random = v;
                Matcher rg = Pattern.compile("Range\\s+(\\d+)\\s*-\\s*(\\d+)").matcher(String.valueOf(e.get("comment")));
                if (rg.find() && !Double.isNaN(v) && (v < Double.parseDouble(rg.group(1)) || v > Double.parseDouble(rg.group(2))))
                    checks.add(new Check("warn", tr("{0} = {1} вне допустимого диапазона {2}–{3} (по комментарию в GrandBoss.ini)", key, e.get("value"), rg.group(1), rg.group(2))));
            }
        }
        respawn.put("ini", ini);
        if (interval >= 0 && random >= 0) {
            respawn.put("intervalH", interval);
            respawn.put("randomH", random);
            respawn.put("minH", interval - random);
            respawn.put("maxH", interval + random);
            if (random > interval)
                checks.add(new Check("error", tr("Разброс респауна ({0} ч) больше интервала ({1} ч): формула скриптов «интервал ± разброс» даст нулевую или отрицательную задержку — босс может появиться сразу после убийства", fmt(random), fmt(interval))));
            else if (interval - random < 1)
                checks.add(new Check("warn", tr("Минимальная задержка респауна {0} ч — босс может вернуться почти сразу после убийства", fmt(interval - random))));
        } else if ("GrandBoss".equals(type) && ini.isEmpty()) {
            respawn.put("note", tr("В GrandBoss.ini нет настроек этого босса — время респауна задаёт скрипт или БД"));
        }
        List<Map<String, Object>> general = new ArrayList<>();
        for (String f : new String[]{"game/NPC.ini", "game/Rates.ini", "game/GrandBoss.ini"}) {
            Map<String, Object> ff;
            try {
                ff = cfgs.read(f);
            } catch (Exception ex) {
                continue;
            }
            for (Object eo : (List<?>) ff.get("entries")) {
                Map<?, ?> e = (Map<?, ?>) eo;
                String key = String.valueOf(e.get("key")), kl = key.toLowerCase(Locale.ROOT);
                if (!(kl.contains("raid") || kl.contains("boss")) || (!bossWord.isEmpty() && kl.contains(bossWord))) continue;
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("file", f.substring(f.indexOf('/') + 1));
                o.put("key", key);
                o.put("value", e.get("value"));
                o.put("default", e.get("default"));
                o.put("changed", e.get("default") != null && !String.valueOf(e.get("default")).equals(String.valueOf(e.get("value"))));
                o.put("comment", e.get("comment"));
                general.add(o);
            }
        }
        out.put("settings", general);
        Map<String, Object> dbRow = dbRow(id, type, out, checks, scripts);
        respawn.put("db", dbRow);
        out.put("respawn", respawn);

        // ---- instances
        List<Map<String, Object>> inst = new ArrayList<>();
        for (Inst i : instances()) if (i.npcs.contains(id)) inst.add(instJson(i, checks));
        out.put("instances", inst);

        // ---- entry hints from the zone config
        out.put("checks", checksJson(checks));
        return out;
    }

    // ------------------------------------------------------------------ DB

    private Map<String, Object> dbRow(int id, String type, Map<String, Object> out, List<Check> checks, List<Map<String, Object>> scripts) {
        Map<String, Object> m = new LinkedHashMap<>();
        boolean grand = "GrandBoss".equals(type);
        boolean files = !grand && SpawnFormat.isNew(data()); // raid bosses in spawns/, only timers in the DB
        List<List<String>> r = grand
                ? sql("select status, respawn_time, currentHP, currentMP, loc_x, loc_y, loc_z from grandboss_data where boss_id=" + id)
                : files ? sql("select 0, respawnTime, currentHp, currentMp, x, y, z from npc_respawns where id=" + id)
                : sql("select 0, respawn_time, currentHp, currentMp, loc_x, loc_y, loc_z from raidboss_spawnlist where boss_id=" + id);
        if (r == null) {
            m.put("dbUp", false);
            checks.add(new Check("info", tr("База данных не запущена — состояние босса (статус, время респауна) не проверено")));
            return m;
        }
        m.put("dbUp", true);
        m.put("table", grand ? "grandboss_data" : files ? "npc_respawns" : "raidboss_spawnlist");
        boolean usesGbm = false;
        for (Map<String, Object> s : scripts) if (Boolean.TRUE.equals(s.get("usesGrandBossManager"))) usesGbm = true;
        if (r.isEmpty()) {
            m.put("row", null);
            if (grand && usesGbm)
                checks.add(new Check("warn", tr("Скрипт босса хранит статус в grandboss_data, но строки с boss_id={0} в таблице нет. Босс работает с состоянием «жив» по умолчанию; строка появится после первой записи — проверьте, что респаун после убийства переживает рестарт", id)));
            else if (grand && scripts.isEmpty() && npcsSpawnCount(out) == 0)
                checks.add(new Check("info", tr("Босс нигде не используется: нет ни скрипта, ни спауна, ни строки в БД — похоже на запасной/устаревший id (например, старая версия эпика)")));
            else if (grand)
                checks.add(new Check("info", tr("Строки в grandboss_data нет — это нормально для боссов, которыми управляет скрипт инстанса")));
            else if (files)
                checks.add(new Check("info", tr("Строки в npc_respawns нет: сервер создаст её, когда впервые поставит босса (место и респаун — в spawns/)")));
            else
                checks.add(new Check("info", tr("Строки в raidboss_spawnlist нет: босс не спаунится из БД (спаун из spawns/ или скриптом)")));
            return m;
        }
        List<String> row = r.get(0);
        int status = (int) num(row.get(0));
        long respawn = (long) num(row.get(1));
        double curHp = num(row.get(2));
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("status", status);
        o.put("respawnTime", respawn == 0 ? null : when(row.get(1)));
        o.put("currentHp", curHp);
        o.put("currentMp", num(row.get(3)));
        o.put("x", row.get(4));
        o.put("y", row.get(5));
        o.put("z", row.get(6));
        m.put("row", o);
        if (grand && status != 0 && respawn == 0)
            checks.add(new Check("warn", tr("Статус босса в БД = {0}, а времени респауна нет: если «убит» — он не вернётся сам; сбросьте статус в 0 (раздел «База»)", status)));
        if (grand && status != 0 && respawn > 0 && respawn < System.currentTimeMillis())
            checks.add(new Check("info", tr("Время респауна в БД уже прошло ({0}), а статус {1} — скрипт сбросит его при запуске сервера; если нет — выставьте 0 вручную", when(row.get(1)), status)));
        if (!grand && respawn > 0 && respawn < System.currentTimeMillis() - 86_400_000L * 30)
            checks.add(new Check("info", tr("Время респауна в БД старше 30 дней — у рейда, видимо, давно никто не убивал")));
        if ("0".equals(row.get(4)) && "0".equals(row.get(5)))
            checks.add(new Check("warn", tr("Координаты в БД = 0,0,0: босс спавнится в начале координат, если скрипт не задаёт место сам")));
        return m;
    }

    // ------------------------------------------------------------------ scripts

    private List<Map<String, Object>> scripts(int id, List<Check> checks) throws Exception {
        Path root = data().resolve("scripts");
        List<Path> hits = new ArrayList<>();
        Pattern idRe = Pattern.compile("(?<![0-9A-Za-z_])" + id + "(?![0-9A-Za-z_])");
        for (Map.Entry<Path, String> e : scriptTexts(root).entrySet()) if (idRe.matcher(e.getValue()).find()) hits.add(e.getKey());
        ids();
        List<Map<String, Object>> out = new ArrayList<>();
        hits.sort((a, b) -> Integer.compare(rank(root.relativize(a).toString()), rank(root.relativize(b).toString())));
        int detailed = 0;
        for (Path p : hits) {
            String rel = root.relativize(p).toString().replace('\\', '/');
            boolean main = rank(rel) < 2;
            if (!main && detailed >= 3 && !rel.contains("Admin")) {
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("path", rel);
                o.put("brief", true);
                out.add(o);
                continue;
            }
            detailed++;
            out.add(analyse(p, rel, main, checks));
        }
        if (out.isEmpty() && ("GrandBoss".equals(npcsType(id)) || "RaidBoss".equals(npcsType(id))))
            checks.add(new Check("info", tr("Ни один скрипт не упоминает id {0}: у босса нет особой логики входа/боя (работает общий AI из XML)", id)));
        return out;
    }

    private Map<Path, String> scriptCache = Map.of();
    private long scriptCacheAt;

    /** All script sources, kept for 30 s: a pass over every boss (readiness) would otherwise re-read them per boss. */
    private synchronized Map<Path, String> scriptTexts(Path root) throws IOException {
        long now = System.currentTimeMillis();
        if (now - scriptCacheAt < 30_000 && !scriptCache.isEmpty()) return scriptCache;
        Map<Path, String> m = new java.util.LinkedHashMap<>();
        if (Files.isDirectory(root)) {
            try (Stream<Path> w = Files.walk(root)) {
                for (Path p : (Iterable<Path>) w.filter(x -> x.toString().endsWith(".java"))::iterator) {
                    try {
                        m.put(p, Files.readString(p, StandardCharsets.UTF_8));
                    } catch (IOException e) {
                        // unreadable file: skipped as before
                    }
                }
            }
        }
        scriptCache = m;
        scriptCacheAt = now;
        return m;
    }

    private String npcsType(int id) throws Exception {
        String[] lt = npcs.levelType(id);
        return lt == null ? null : lt[1];
    }

    private static int rank(String rel) {
        String r = rel.replace('\\', '/');
        if (r.startsWith("ai/bosses/")) return 0;
        if (r.startsWith("instances/")) return 1;
        if (r.startsWith("ai/")) return 2;
        if (r.startsWith("quests/")) return 4;
        return 3;
    }

    private Map<String, Object> analyse(Path p, String rel, boolean main, List<Check> checks) throws Exception {
        String text = Files.readString(p, StandardCharsets.UTF_8);
        String[] lines = text.split("\\R", -1);
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("path", rel);
        o.put("main", main);
        o.put("usesGrandBossManager", text.contains("GrandBossManager"));
        List<Map<String, Object>> limits = new ArrayList<>(), times = new ArrayList<>(), items = new ArrayList<>(), npcList = new ArrayList<>();
        List<Map<String, Object>> statuses = new ArrayList<>();
        List<Map<String, Object>> skills = new ArrayList<>();
        List<Map<String, Object>> conds = new ArrayList<>();
        Map<String, Long> constVals = new HashMap<>();
        Map<String, Integer> constLine = new HashMap<>();
        Set<Integer> itemIds = new HashSet<>();
        List<int[]> npcCandidates = new ArrayList<>();
        Map<String, Integer> doorArrays = new LinkedHashMap<>();
        List<Integer> doorList = new ArrayList<>();
        Set<Integer> zones = new java.util.TreeSet<>();
        String doorName = null;
        for (int i = 0; i < lines.length; i++) {
            String ln = lines[i];
            if (doorName != null) {
                Matcher dn = Pattern.compile("\\d{5,}").matcher(ln.replaceAll("//.*", ""));
                while (dn.find()) doorList.add(Integer.parseInt(dn.group()));
                if (ln.contains(";")) {
                    doorArrays.put(doorName, doorList.size());
                    doorName = null;
                }
                continue;
            }
            Matcher dm = DOOR_ARRAY.matcher(ln);
            if (dm.find() && dm.group(1).toUpperCase(Locale.ROOT).contains("DOOR")) {
                doorName = dm.group(1);
                Matcher dn = Pattern.compile("\\d{5,}").matcher(ln.substring(dm.end()).replaceAll("//.*", ""));
                while (dn.find()) doorList.add(Integer.parseInt(dn.group()));
                if (ln.contains(";")) {
                    doorArrays.put(doorName, doorList.size());
                    doorName = null;
                }
                continue;
            }
            Matcher z = ZONE.matcher(ln);
            while (z.find()) zones.add(Integer.parseInt(z.group(1)));
            Matcher sk = SKILL.matcher(ln);
            if (sk.find()) {
                Map<String, Object> s = new LinkedHashMap<>();
                int sid = Integer.parseInt(sk.group(2)), lv = Integer.parseInt(sk.group(3));
                s.put("name", sk.group(1));
                s.put("id", sid);
                s.put("level", lv);
                s.put("comment", sk.group(4));
                s.put("line", i + 1);
                String sn = npcs.skillName(sid);
                int max = npcs.skillMaxLevel(sid);
                s.put("serverName", sn);
                s.put("ok", sn != null && lv <= max);
                skills.add(s);
                if (sn == null) checks.add(new Check("error", tr("{0}:{1} — скилл {2} ({3}) не существует на сервере: босс/скрипт его не применит", rel, i + 1, sid, sk.group(1))));
                else if (lv > max) checks.add(new Check("error", tr("{0}:{1} — скилл {2} «{3}» запрошен уровня {4}, а на сервере максимум {5}", rel, i + 1, sid, sn, lv, max)));
                continue;
            }
            Matcher ic = INT_CONST.matcher(ln);
            if (ic.matches()) {
                String name = ic.group(1);
                long v = Long.parseLong(ic.group(2));
                constVals.put(name, v);
                constLine.put(name, i + 1);
                String up = name.toUpperCase(Locale.ROOT);
                Map<String, Object> c = new LinkedHashMap<>();
                c.put("name", name);
                c.put("value", v);
                c.put("comment", ic.group(3));
                c.put("line", i + 1);
                if (up.startsWith("STATUS")) {
                    statuses.add(c);
                } else if (up.contains("ITEM") || up.endsWith("_STONE") || up.contains("SCROLL")) {
                    String[] ni = npcs.itemIndex().nameIcon((int) v);
                    c.put("resolved", ni == null ? null : ni[0]);
                    items.add(c);
                    itemIds.add((int) v);
                    if (ni == null) checks.add(new Check("error", tr("{0}:{1} — предмет {2} ({3}) не существует на сервере", rel, i + 1, v, name)));
                } else if (up.matches(".*(PLAYERS?|PEOPLE|MEMBERS?|CHANNEL|MIN_|MAX_|LEVEL|COUNT|LIMIT).*") && !up.contains("_ID") && Math.abs(v) < 100000) {
                    limits.add(c);
                } else if (up.matches(".*(TIME|DELAY|DURATION|INTERVAL|PERIOD|MINUTES?|SECONDS?).*") && !up.contains("_ID")) {
                    times.add(c);
                } else if (!up.contains("SKILL") && !up.contains("ZONE") && !up.contains("DOOR") && v >= 12000 && v <= 40000) {
                    String nm = npcs.npcName((int) v);
                    c.put("resolved", nm);
                    npcList.add(c);
                    npcCandidates.add(new int[]{(int) v, i + 1, up.contains("NPC") || up.endsWith("_ID") ? 1 : 0});
                    if (nm == null && (up.contains("NPC") || up.contains("BOSS") || up.contains("MINION")))
                        checks.add(new Check("error", tr("{0}:{1} — NPC {2} ({3}) не существует на сервере: скрипт его не создаст", rel, i + 1, v, name)));
                }
                continue;
            }
            if (COND.matcher(ln).find() && conds.size() < 60) {
                String t = ln.trim();
                if (!t.startsWith("//") && !t.startsWith("*") && !t.startsWith("import ")) {
                    Map<String, Object> c = new LinkedHashMap<>();
                    c.put("line", i + 1);
                    c.put("text", t.length() > 170 ? t.substring(0, 170) + "…" : t);
                    conds.add(c);
                }
            }
        }
        // items the script actually demands from the player
        Set<String> needed = new HashSet<>();
        Matcher ne = NEED_ITEM.matcher(text);
        while (ne.find()) if (constVals.containsKey(ne.group(1))) needed.add(ne.group(1));
        List<Map<String, Object>> req = new ArrayList<>();
        for (String nm : needed) {
            int iid = (int) (long) constVals.get(nm);
            Map<String, Object> r = new LinkedHashMap<>();
            String[] ni = npcs.itemIndex().nameIcon(iid);
            r.put("name", nm);
            r.put("id", iid);
            r.put("item", ni == null ? null : ni[0]);
            r.put("line", constLine.get(nm));
            if (ni != null && main) {
                int sources = npcs.dropSources(iid).size();
                int buy = total(shops.list("buylist", "item:" + iid)), exch = total(shops.list("multisell", "item:" + iid));
                r.put("dropSources", sources);
                r.put("shops", buy + exch);
                if (sources == 0 && buy + exch == 0)
                    checks.add(new Check("warn", tr("Скрипт требует «{0}» ({1}), а в дропе, магазинах и обменах этого предмета нет — игроки не смогут его получить (кроме квеста/GM-выдачи)", ni[0], iid)));
            }
            req.add(r);
        }
        o.put("requiredItems", req);
        o.put("limits", limits);
        o.put("times", times);
        o.put("items", items);
        o.put("npcs", npcList);
        o.put("statuses", statuses);
        o.put("skills", skills);
        o.put("conditions", conds);
        List<Map<String, Object>> zl = new ArrayList<>();
        for (int zid : zones) {
            Map<String, Object> zo = new LinkedHashMap<>();
            zo.put("id", zid);
            boolean ok = zoneIds.contains(zid);
            zo.put("ok", ok);
            zl.add(zo);
            if (!ok) checks.add(new Check("error", tr("{0} — зона {1} не описана ни в одном data/zones/*.xml: скрипт получит null и упадёт при обращении к ней", rel, zid)));
        }
        o.put("zones", zl);
        List<Map<String, Object>> dl = new ArrayList<>();
        int missing = 0;
        for (int d : doorList) if (!doorIds.contains(d)) missing++;
        for (Map.Entry<String, Integer> e : doorArrays.entrySet()) {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("name", e.getKey());
            d.put("count", e.getValue());
            dl.add(d);
        }
        o.put("doors", dl);
        if (missing > 0) checks.add(new Check("error", tr("{0} — {1} из {2} дверей скрипта нет в Doors.xml: двери не откроются/не закроются", rel, missing, doorList.size())));
        return o;
    }

    private static int total(Map<String, Object> m) {
        return m.get("total") instanceof Number n ? n.intValue() : 0;
    }

    // ------------------------------------------------------------------ zones / doors / instances

    private void ids() throws IOException {
        long st = System.currentTimeMillis() / 20_000;
        if (st == idsStamp) return;
        idsStamp = st;
        Set<Integer> z = new HashSet<>(), d = new HashSet<>();
        Pattern zr = Pattern.compile("<zone\\b[^>]*?\\bid=\"(\\d+)\"");
        Path zd = data().resolve("zones");
        if (Files.isDirectory(zd)) {
            try (Stream<Path> w = Files.walk(zd)) {
                for (Path p : (Iterable<Path>) w.filter(x -> x.toString().endsWith(".xml"))::iterator) {
                    Matcher m = zr.matcher(Files.readString(p, StandardCharsets.UTF_8));
                    while (m.find()) z.add(Integer.parseInt(m.group(1)));
                }
            }
        }
        Path dd = doorsFile(data());
        if (Files.isRegularFile(dd)) {
            Matcher m = Pattern.compile("<door\\b[^>]*?\\sid=\"(\\d+)\"").matcher(Files.readString(dd, StandardCharsets.UTF_8));
            while (m.find()) d.add(Integer.parseInt(m.group(1)));
        }
        zoneIds = z;
        doorIds = d;
    }

    /** Doors.xml, since 12.2026 DoorData.xml. */
    static Path doorsFile(Path data) {
        Path p = data.resolve("DoorData.xml");
        return Files.isRegularFile(p) ? p : data.resolve("Doors.xml");
    }

    private static final class Inst {
        int id;
        String file, name;
        String activity = "", summon = "", emptyDestroy = "", exit = "";
        final List<String> resets = new ArrayList<>();
        String reenterStyle = "";
        final Set<Integer> npcs = new HashSet<>();
        final List<Integer> doors = new ArrayList<>();
    }

    private synchronized List<Inst> instances() throws IOException {
        long st = System.currentTimeMillis() / 20_000;
        if (st == instStamp) return instances;
        instStamp = st;
        Map<Integer, String> names = new HashMap<>();
        Path nf = data().resolve("InstanceNames.xml");
        if (Files.isRegularFile(nf)) {
            Matcher m = Pattern.compile("<instance\\s+id=\"(\\d+)\"\\s+name=\"([^\"]*)\"").matcher(Files.readString(nf, StandardCharsets.UTF_8));
            while (m.find()) names.put(Integer.parseInt(m.group(1)), m.group(2));
        }
        List<Inst> out = new ArrayList<>();
        Path dir = data().resolve("instances");
        if (Files.isDirectory(dir)) {
            try (Stream<Path> w = Files.walk(dir)) {
                for (Path p : (Iterable<Path>) w.filter(x -> x.toString().endsWith(".xml"))::iterator) {
                    String t = Files.readString(p, StandardCharsets.UTF_8);
                    Matcher im = Pattern.compile("<instance\\s+id=\"(\\d+)\"").matcher(t);
                    if (!im.find()) continue;
                    Inst i = new Inst();
                    i.id = Integer.parseInt(im.group(1));
                    i.file = dir.relativize(p).toString().replace('\\', '/');
                    i.name = names.get(i.id);
                    i.activity = attr(t, "activityTime", "val");
                    i.summon = attr(t, "allowSummon", "val");
                    i.emptyDestroy = attr(t, "emptyDestroyTime", "val");
                    Matcher ex = Pattern.compile("<exitPoint\\s+x=\"(-?\\d+)\"\\s+y=\"(-?\\d+)\"\\s+z=\"(-?\\d+)\"").matcher(t);
                    if (ex.find()) i.exit = ex.group(1) + ", " + ex.group(2) + ", " + ex.group(3);
                    Matcher re = Pattern.compile("<reenter\\s+additionStyle=\"(\\w+)\"").matcher(t);
                    if (re.find()) i.reenterStyle = re.group(1);
                    Matcher rs = Pattern.compile("<reset\\s+([^/]*)/>").matcher(t);
                    while (rs.find()) i.resets.add(rs.group(1).trim().replaceAll("\\s+", " "));
                    Matcher nm = Pattern.compile("<npc\\s+id=\"(\\d+)\"").matcher(t);
                    while (nm.find()) i.npcs.add(Integer.parseInt(nm.group(1)));
                    Matcher dm = Pattern.compile("<door\\b[^>]*?\\sid=\"(\\d+)\"").matcher(t);
                    while (dm.find()) i.doors.add(Integer.parseInt(dm.group(1)));
                    out.add(i);
                }
            }
        }
        instances = out;
        return out;
    }

    private static String attr(String t, String tag, String a) {
        Matcher m = Pattern.compile("<" + tag + "\\s[^>]*\\b" + a + "=\"([^\"]*)\"").matcher(t);
        return m.find() ? m.group(1) : "";
    }

    private Map<String, Object> instJson(Inst i, List<Check> checks) throws Exception {
        ids();
        Map<String, Object> o = new LinkedHashMap<>();
        o.put("id", i.id);
        o.put("name", i.name);
        o.put("file", i.file);
        o.put("activityMin", i.activity);
        o.put("allowSummon", i.summon);
        o.put("emptyDestroySec", i.emptyDestroy);
        o.put("exit", i.exit);
        o.put("reenter", i.resets);
        o.put("reenterStyle", i.reenterStyle);
        o.put("npcKinds", i.npcs.size());
        o.put("doors", i.doors.size());
        String label = tr("Инстанс {0}{1} ({2})", i.id, i.name == null ? "" : " «" + i.name + "»", i.file);
        if (i.name == null) checks.add(new Check("info", tr("{0}: нет имени в InstanceNames.xml — в игре и логах будет без названия", label)));
        if (i.activity.isEmpty() || "0".equals(i.activity)) checks.add(new Check("warn", tr("{0}: не задано activityTime — инстанс не закроется по таймеру", label)));
        if (i.exit.isEmpty()) checks.add(new Check("warn", tr("{0}: нет exitPoint — после окончания игроков некуда телепортировать", label)));
        if (i.resets.isEmpty()) checks.add(new Check("info", tr("{0}: нет расписания сброса входа (reenter) — вход можно повторять без ограничений", label)));
        int badNpc = 0, badDoor = 0;
        for (int n : i.npcs) if (npcs.npcName(n) == null) badNpc++;
        for (int d : i.doors) if (!doorIds.contains(d)) badDoor++;
        if (badNpc > 0) checks.add(new Check("error", tr("{0}: {1} видов NPC из spawnlist нет на сервере — они не появятся", label, badNpc)));
        if (badDoor > 0) checks.add(new Check("error", tr("{0}: {1} дверей из doorlist нет в Doors.xml", label, badDoor)));
        return o;
    }

    // ------------------------------------------------------------------ helpers

    @SuppressWarnings("unchecked")
    private List<List<String>> sql(String q) {
        try {
            return (List<List<String>>) db.run(q, 500).get("rows");
        } catch (Exception e) {
            return null;
        }
    }

    private static int npcsSpawnCount(Map<String, Object> out) {
        return out.get("spawnCount") instanceof Number n ? n.intValue() : 0;
    }

    private static String when(String ms) {
        long v = (long) num(ms);
        return v <= 0 ? "—" : WHEN.format(Instant.ofEpochMilli(v));
    }

    private static double num(String s) {
        try {
            return Double.parseDouble(s.trim());
        } catch (Exception e) {
            return Double.NaN;
        }
    }

    private static double statNum(Object stats, String label) {
        if (stats instanceof List<?> l)
            for (Object o : l)
                if (o instanceof List<?> p && p.size() >= 2 && label.equals(String.valueOf(p.get(0)))) {
                    double v = num(String.valueOf(p.get(1)));
                    return Double.isNaN(v) ? 0 : v;
                }
        return 0;
    }

    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(Math.round(v * 100) / 100.0);
    }

    private static List<Map<String, Object>> checksJson(List<Check> checks) {
        List<Map<String, Object>> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String sev : new String[]{"error", "warn", "info"})
            for (Check c : checks) {
                if (!c.sev.equals(sev) || !seen.add(c.text)) continue;
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("sev", c.sev);
                o.put("text", c.text);
                out.add(o);
            }
        return out;
    }
}

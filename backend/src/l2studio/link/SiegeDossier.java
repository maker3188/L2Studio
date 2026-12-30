// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.Config;
import l2studio.server.DbCtl;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * «Castle & siege dossier»: schedule, Siege.ini towers, zones, doors, castle NPC spawns and the DB state of all nine castles,
 * cross-checked (towers inside the battlefield, trap zones of the same castle, NPCs/doors/zones that exist, dates in the DB
 * that disagree with SiegeSchedule.xml, ...), plus a calendar of the coming sieges.
 */
public final class SiegeDossier {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final Locale LANG = Locale.forLanguageTag(l2studio.core.I18n.lang());
    private static final Pattern ATTR = Pattern.compile("(\\w+)=\"([^\"]*)\"");
    private static final Pattern ZONE_BLOCK = Pattern.compile("<zone\\b([^>]*)>(.*?)</zone>", Pattern.DOTALL);

    private final Config config;
    private final NpcIndex npcs;
    private final ConfigStudio cfgs;
    private final DbCtl db;

    public SiegeDossier(Config config, NpcIndex npcs, ConfigStudio cfgs, DbCtl db) {
        this.config = config;
        this.npcs = npcs;
        this.cfgs = cfgs;
        this.db = db;
    }

    private Path data() {
        return config.serverDir().resolve("game").resolve("data");
    }

    private record Zone(String file, String name, int id, String type, int minZ, int maxZ, int castleId, List<int[]> nodes, int spawns) {
        boolean contains(long x, long y, long z) {
            if (nodes.size() < 3 || z < minZ || z > maxZ) return false;
            boolean in = false;
            for (int i = 0, j = nodes.size() - 1; i < nodes.size(); j = i++) {
                int[] a = nodes.get(i), b = nodes.get(j);
                if ((a[1] > y) != (b[1] > y) && x < (double) (b[0] - a[0]) * (y - a[1]) / (b[1] - a[1]) + a[0]) in = !in;
            }
            return in;
        }
    }

    private static final class Door {
        int id, hp, pdef, mdef;
        String name = "";
        long x, y, z;
        boolean wall;
    }

    private static final class Check {
        final String sev, text;

        Check(String sev, String text) {
            this.sev = sev;
            this.text = text;
        }
    }

    public Map<String, Object> all() throws Exception {
        Map<String, Object> out = new LinkedHashMap<>();
        ZoneId zone = ZoneId.systemDefault();
        ZonedDateTime now = ZonedDateTime.now(zone);
        out.put("now", WHEN.format(now));
        out.put("zone", zone.getId());

        // ---- global Siege.ini
        Map<String, String> ini = new LinkedHashMap<>();
        List<Map<String, Object>> iniEntries = new ArrayList<>();
        for (Object eo : (List<?>) cfgs.read("game/Siege.ini").get("entries")) {
            Map<?, ?> e = (Map<?, ?>) eo;
            ini.put(String.valueOf(e.get("key")), String.valueOf(e.get("value")));
            iniEntries.add(Map.of("key", String.valueOf(e.get("key")), "value", String.valueOf(e.get("value")), "comment", String.valueOf(e.get("comment"))));
        }
        int cycle = (int) num(ini.get("SiegeCycle"), 2);
        int length = (int) num(ini.get("SiegeLength"), 120);
        Map<String, Object> glob = new LinkedHashMap<>();
        for (String k : new String[]{"SiegeCycle", "SiegeLength", "MaxFlags", "SiegeClanMinLevel", "AttackerMaxClans", "DefenderMaxClans", "AttackerRespawn", "BloodAllianceReward"})
            if (ini.containsKey(k)) glob.put(k, ini.get(k));
        out.put("global", glob);

        // ---- schedule
        Map<Integer, Map<String, String>> sched = new TreeMap<>();
        Path sf = config.serverDir().resolve("game").resolve("config").resolve("SiegeSchedule.xml");
        if (Files.isRegularFile(sf)) {
            Matcher m = Pattern.compile("<schedule\\b([^>]*)/>").matcher(Files.readString(sf, StandardCharsets.UTF_8));
            while (m.find()) {
                Map<String, String> a = attrs(m.group(1));
                sched.put((int) num(a.get("castleId"), -1), a);
            }
        }

        // ---- DB
        Map<Integer, List<String>> castleRows = new HashMap<>();
        boolean dbUp = true;
        List<List<String>> cr = sql("select id,name,taxPercent,treasury,siegeDate,regTimeOver,regTimeEnd from castle");
        if (cr == null) dbUp = false;
        else for (List<String> r : cr) castleRows.put(Integer.parseInt(r.get(0)), r);
        out.put("dbUp", dbUp);
        Map<Integer, String> owners = new HashMap<>();
        Map<Integer, int[]> clansBy = new HashMap<>();
        Map<Integer, Integer> guards = countBy("castle_siege_guards", "isHired=1");
        Map<Integer, Integer> funcs = countBy("castle_functions", null);
        Map<Integer, Integer> doorUp = countBy("castle_doorupgrade", null);
        Map<Integer, Integer> trapUp = countBy("castle_trapupgrade", null);
        if (dbUp) {
            List<List<String>> ow = sql("select hasCastle, clan_name from clan_data where hasCastle>0");
            if (ow != null) for (List<String> r : ow) owners.put(Integer.parseInt(r.get(0)), r.get(1));
            List<List<String>> sc = sql("select castle_id, type, count(*) from siege_clans group by castle_id, type");
            if (sc != null)
                for (List<String> r : sc) {
                    int type = Integer.parseInt(r.get(1)); // 0 defender, 1 attacker, 2 defender waiting for approval (-1 = owner, not counted)
                    if (type >= 0 && type <= 2) clansBy.computeIfAbsent(Integer.parseInt(r.get(0)), k -> new int[3])[type] = Integer.parseInt(r.get(2));
                }
        }

        // ---- zones, doors
        List<Zone> zones = new ArrayList<>();
        for (String f : new String[]{"castle_siege.xml", "castle_hall.xml", "castle_hq.xml", "castle_teleport.xml", "castle_trap.xml"}) zones.addAll(readZones(f));
        Map<Integer, Zone> zoneById = new HashMap<>();
        for (Zone z : zones) if (z.id > 0) zoneById.put(z.id, z);
        List<Door> doors = readDoors();

        List<Map<String, Object>> castles = new ArrayList<>();
        Map<String, int[]> slots = new TreeMap<>();
        List<Map<String, Object>> calendar = new ArrayList<>();
        for (Map.Entry<Integer, Map<String, String>> se : sched.entrySet()) {
            int cid = se.getKey();
            Map<String, String> sc = se.getValue();
            String name = sc.getOrDefault("castleName", "Castle " + cid);
            List<Check> checks = new ArrayList<>();
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("id", cid);
            c.put("name", name);

            // schedule vs DB date
            boolean enabled = !"false".equalsIgnoreCase(sc.get("siegeEnabled"));
            DayOfWeek day = parseDay(sc.get("day"));
            int hour = (int) num(sc.get("hour"), 16);
            Map<String, Object> sch = new LinkedHashMap<>();
            sch.put("enabled", enabled);
            sch.put("day", day == null ? sc.get("day") : day.getDisplayName(TextStyle.FULL_STANDALONE, LANG));
            sch.put("hour", hour);
            sch.put("maxConcurrent", sc.get("maxConcurrent"));
            c.put("schedule", sch);
            if (day == null) checks.add(new Check("error", tr("В SiegeSchedule.xml день «{0}» не распознан — осада не будет назначена", sc.get("day"))));
            if (!enabled) checks.add(new Check("info", tr("Осада этого замка выключена в SiegeSchedule.xml (siegeEnabled=false)")));

            List<String> row = castleRows.get(cid);
            ZonedDateTime next = null;
            if (row != null) {
                Map<String, Object> st = new LinkedHashMap<>();
                double tax = num(row.get(2), 0), treasury = num(row.get(3), 0);
                long sd = (long) num(row.get(4), 0);
                boolean regOver = "true".equalsIgnoreCase(row.get(5)) || "1".equals(row.get(5));
                st.put("tax", tax);
                st.put("treasury", treasury);
                st.put("registrationClosed", regOver);
                st.put("owner", owners.get(cid));
                st.put("guards", guards.getOrDefault(cid, 0));
                st.put("functions", funcs.getOrDefault(cid, 0));
                st.put("doorUpgrades", doorUp.getOrDefault(cid, 0));
                st.put("trapUpgrades", trapUp.getOrDefault(cid, 0));
                int[] cl = clansBy.get(cid);
                st.put("clans", cl == null ? List.of(0, 0, 0) : List.of(cl[0], cl[1], cl[2]));
                if (sd > 0) {
                    next = Instant.ofEpochMilli(sd).atZone(zone);
                    st.put("siegeDate", WHEN.format(next));
                    st.put("siegeInDays", Duration.between(now, next).toHours() / 24.0);
                }
                c.put("state", st);
                if (tax < 0 || tax > 30) checks.add(new Check("warn", tr("Налог замка {0}% выглядит неправильно (ожидается 0–30)", fmt(tax))));
                if (treasury < 0) checks.add(new Check("error", tr("Казна замка отрицательная: {0}", fmt(treasury))));
                if (sd <= 0) {
                    checks.add(new Check("warn", tr("В БД не задана дата осады (siegeDate = 0): осада не начнётся, пока сервер её не назначит")));
                } else {
                    if (next.isBefore(now.minusDays(1)))
                        checks.add(new Check("warn", tr("Дата осады в БД в прошлом ({0}) — после запуска сервер должен назначить новую; проверьте, что это произошло", WHEN.format(next))));
                    if (day != null && (next.getDayOfWeek() != day || next.getHour() != hour))
                        checks.add(new Check("warn", tr("Дата осады в БД ({0} {1}) не совпадает с расписанием ({2} {3}:00). Сервер использует дату из БД, расписание применится при следующем пересчёте", next.getDayOfWeek().getDisplayName(TextStyle.SHORT, LANG), WHEN.format(next), day.getDisplayName(TextStyle.SHORT, LANG), hour)));
                }
                if (regOver && sd > 0 && Duration.between(now, next).toHours() > 24 * 7)
                    checks.add(new Check("warn", tr("Регистрация закрыта, а до осады больше недели — кланы не смогут подать заявку")));
                if (!regOver && sd > 0 && Duration.between(now, next).toHours() < 0)
                    checks.add(new Check("info", tr("Регистрация открыта, но осада уже прошла по времени")));
            } else if (dbUp) {
                checks.add(new Check("error", tr("Замка нет в таблице castle: осада и налоги для него работать не будут")));
            }

            // next sieges
            ZonedDateTime base = next != null && next.isAfter(now) ? next : (day == null ? null : now.with(TemporalAdjusters.nextOrSame(day)).withHour(hour).withMinute(0).withSecond(0).withNano(0));
            List<String> upcoming = new ArrayList<>();
            if (base != null && enabled) {
                if (base.isBefore(now) && day != null) base = base.plusWeeks(1);
                for (int i = 0; i < 5; i++) {
                    ZonedDateTime s = base.plusWeeks((long) i * cycle);
                    upcoming.add(WHEN.format(s));
                    if (s.isBefore(now.plusDays(35))) {
                        Map<String, Object> ev = new LinkedHashMap<>();
                        ev.put("castle", name);
                        ev.put("castleId", cid);
                        ev.put("start", WHEN.format(s));
                        ev.put("end", WHEN.format(s.plusMinutes(length)));
                        ev.put("sort", s.toEpochSecond());
                        calendar.add(ev);
                        slots.computeIfAbsent(WHEN.format(s), k -> new int[1])[0]++;
                    }
                }
            }
            c.put("upcoming", upcoming);

            // Siege.ini
            List<Map<String, Object>> towers = new ArrayList<>();
            List<Zone> battle = zonesOf(zones, cid, "SiegeZone");
            for (Map.Entry<String, String> e : ini.entrySet()) {
                String key = e.getKey();
                if (!key.startsWith(name) || !(key.contains("FlameTower") || key.contains("ControlTower"))) continue;
                String[] p = e.getValue().split(",");
                Map<String, Object> t = new LinkedHashMap<>();
                boolean flame = key.contains("FlameTower");
                t.put("key", key);
                t.put("kind", flame ? "flame" : "control");
                if (p.length < 4) {
                    checks.add(new Check("error", tr("Siege.ini: {0} — неверный формат (нужно x,y,z,npcId[,зоны])", key)));
                    continue;
                }
                long x = (long) num(p[0], 0), y = (long) num(p[1], 0), z = (long) num(p[2], 0);
                int npc = (int) num(p[3], 0);
                t.put("x", x);
                t.put("y", y);
                t.put("z", z);
                t.put("npcId", npc);
                t.put("npcName", npcs.npcName(npc));
                if (npcs.npcName(npc) == null) checks.add(new Check("error", tr("Siege.ini: {0} — NPC {1} не существует на сервере, башня не появится", key, npc)));
                boolean inside = battle.isEmpty() || battle.stream().anyMatch(b -> b.contains(x, y, z));
                t.put("inBattlefield", inside);
                if (!inside) checks.add(new Check("warn", tr("Башня {0} ({1}, {2}, {3}) лежит ВНЕ боевой зоны замка (SiegeZone) — защитники/атакующие не смогут с ней работать", key, x, y, z)));
                List<Map<String, Object>> tz = new ArrayList<>();
                for (int i = 4; i < p.length; i++) {
                    int zid = (int) num(p[i], 0);
                    Zone zz = zoneById.get(zid);
                    Map<String, Object> o = new LinkedHashMap<>();
                    o.put("id", zid);
                    o.put("name", zz == null ? null : zz.name);
                    o.put("type", zz == null ? null : zz.type);
                    tz.add(o);
                    if (zz == null) checks.add(new Check("warn", tr("{0}: зона ловушки {1} не описана в castle_trap.xml — при разрушении башни этот эффект не включится", key, zid)));
                    else if (zz.castleId != cid) checks.add(new Check("error", tr("{0}: зона ловушки {1} «{2}» принадлежит замку {3}, а не {4} — эффект сработает на чужом замке", key, zid, zz.name, zz.castleId, cid)));
                }
                t.put("trapZones", tz);
                if (flame && tz.isEmpty()) checks.add(new Check("warn", tr("{0}: у Flame Tower нет зон ловушек — разрушение башни ничего не изменит", key)));
                towers.add(t);
            }
            c.put("towers", towers);
            long flames = towers.stream().filter(t -> "flame".equals(t.get("kind"))).count(), controls = towers.size() - flames;
            if (towers.isEmpty()) checks.add(new Check("error", tr("В Siege.ini нет ни одной башни замка {0} (ключи {1}FlameTower1/ControlTower1…)", name, name)));
            else if (flames < 2 || controls < 3) checks.add(new Check("info", tr("Башен меньше стандартных: {0} огненных (обычно 2) и {1} контрольных (обычно 3)", flames, controls)));
            String mm = ini.get(name + "MaxMercenaries");
            c.put("maxMercenaries", mm);
            if (mm == null) checks.add(new Check("warn", tr("В Siege.ini нет {0}MaxMercenaries — лимит наёмников возьмётся по умолчанию", name)));
            int hired = guards.getOrDefault(cid, 0);
            if (mm != null && hired > num(mm, 0) && num(mm, 0) > 0) checks.add(new Check("warn", tr("В БД {0} нанятых наёмников замка, а лимит {1}", hired, mm)));

            // zones
            Map<String, Object> zs = new LinkedHashMap<>();
            for (Zone z : zones) {
                if (z.castleId != cid) continue;
                zs.merge(z.type, 1, (a, b) -> (Integer) a + (Integer) b);
            }
            c.put("zones", zs);
            if (battle.isEmpty()) checks.add(new Check("error", tr("Нет SiegeZone (castle_siege.xml) для замка {0} — осада не сможет определить поле боя", cid)));
            if (zonesOf(zones, cid, "CastleZone").isEmpty()) checks.add(new Check("error", tr("Нет CastleZone (castle_hall.xml) — у замка нет точек возрождения владельца")));
            else if (zonesOf(zones, cid, "CastleZone").get(0).spawns < 1) checks.add(new Check("warn", tr("У CastleZone нет точек возрождения владельцев (<spawn X Y Z>)")));
            if (zonesOf(zones, cid, "ResidenceTeleportZone").isEmpty())
                checks.add(new Check("warn", tr("Нет зоны возрождения/телепорта замка (ResidenceTeleportZone в castle_teleport.xml)")));

            // doors: assigned by position inside the battlefield (names are unreliable: Goddard is «godad_castle» in Doors.xml)
            List<Door> my = new ArrayList<>();
            for (Door d : doors) {
                if (d.name.contains("_agit_") || d.name.contains("station")) continue; // clan-hall and station doors are not castle doors
                if (!battle.isEmpty() && battle.stream().anyMatch(b -> b.contains(d.x, d.y, d.z))) my.add(d);
            }
            Map<String, Object> dj = new LinkedHashMap<>();
            long hpSum = 0;
            int noHp = 0, walls = 0;
            for (Door d : my) {
                hpSum += d.hp;
                if (d.hp <= 0) noHp++;
                if (d.wall) walls++;
            }
            dj.put("count", my.size());
            dj.put("walls", walls);
            dj.put("hpTotal", hpSum);
            c.put("doors", dj);
            if (my.isEmpty()) checks.add(new Check("error", tr("В боевой зоне замка нет ни одной двери из Doors.xml (castle_*): стены и ворота не будут разрушаемы")));
            if (noHp > 0) checks.add(new Check("error", tr("{0} дверей замка без baseHpMax: их нельзя сломать — осада станет невыигрываемой", noHp)));

            // castle NPCs
            Map<String, Object> np = castleNpcs(name, checks);
            c.put("npcs", np.get("rows"));
            c.put("npcTotal", np.get("total"));

            // summary
            c.put("checks", checksJson(checks));
            long err = checks.stream().filter(x -> x.sev.equals("error")).count(), warn = checks.stream().filter(x -> x.sev.equals("warn")).count();
            c.put("errors", err);
            c.put("warnings", warn);
            castles.add(c);
        }
        calendar.sort((a, b) -> Long.compare((long) a.get("sort"), (long) b.get("sort")));
        for (Map<String, Object> ev : calendar) {
            ev.put("concurrent", slots.getOrDefault((String) ev.get("start"), new int[1])[0]);
            ev.remove("sort");
        }
        out.put("calendar", calendar);
        out.put("castles", castles);
        out.put("settings", iniEntries.size());

        // overlaps for the whole server: one line per weekday+hour with the worst count
        Map<String, Integer> worst = new TreeMap<>();
        for (Map<String, Object> ev : calendar) {
            ZonedDateTime t = ZonedDateTime.of(java.time.LocalDateTime.parse((String) ev.get("start"), WHEN), zone);
            worst.merge(t.getDayOfWeek().getDisplayName(TextStyle.FULL_STANDALONE, LANG) + " " + t.getHour() + ":00", (int) ev.get("concurrent"), Math::max);
        }
        List<Check> gl = new ArrayList<>();
        for (Map.Entry<String, Integer> w : worst.entrySet())
            if (w.getValue() > 1) gl.add(new Check("info", tr("{0} — одновременно идёт до {1} осад: игроки не смогут быть на нескольких сразу", w.getKey(), w.getValue())));
        out.put("globalChecks", checksJson(gl));
        out.put("cycleWeeks", cycle);
        out.put("lengthMin", length);
        return out;
    }

    // ------------------------------------------------------------------ castle NPCs

    private Map<String, Object> castleNpcs(String name, List<Check> checks) throws Exception {
        Path f = data().resolve("spawns").resolve("Castles").resolve(name + ".xml");
        Map<String, Object> out = new LinkedHashMap<>();
        List<Map<String, Object>> rows = new ArrayList<>();
        out.put("rows", rows);
        out.put("total", 0);
        if (!Files.isRegularFile(f)) {
            checks.add(new Check("error", tr("Нет файла спауна spawns/Castles/{0}.xml: в замке не будет управляющих NPC (кастелян, привратники, торговцы)", name)));
            return out;
        }
        Map<Integer, Integer> cnt = new TreeMap<>();
        Matcher m = Pattern.compile("<npc\\b([^>]*)/?>").matcher(Files.readString(f, StandardCharsets.UTF_8));
        int total = 0;
        while (m.find()) {
            Map<String, String> a = attrs(m.group(1));
            if (a.get("id") == null) continue;
            cnt.merge((int) num(a.get("id"), 0), 1, Integer::sum);
            total++;
        }
        int artifacts = 0, doormen = 0;
        for (Map.Entry<Integer, Integer> e : cnt.entrySet()) {
            String[] lt = npcs.levelType(e.getKey());
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("id", e.getKey());
            r.put("count", e.getValue());
            r.put("name", lt == null ? null : lt[2]);
            r.put("type", lt == null ? null : lt[1]);
            rows.add(r);
            if (lt == null) checks.add(new Check("error", tr("Спаун замка ({0}.xml): NPC {1} не существует на сервере", name, e.getKey())));
            else if ("Artefact".equals(lt[1])) artifacts += e.getValue();
            else if ("CastleDoorman".equals(lt[1])) doormen += e.getValue();
        }
        out.put("total", total);
        out.put("artifacts", artifacts);
        if (artifacts == 0) checks.add(new Check("error", tr("В спауне замка нет Святого Артефакта (NPC типа Artefact): захватить замок будет невозможно — осада не закончится победой атакующих")));
        if (doormen == 0) checks.add(new Check("warn", tr("В спауне замка нет привратников (CastleDoorman) — владелец не сможет открывать/закрывать ворота и ставить улучшения дверей")));
        return out;
    }

    // ------------------------------------------------------------------ files

    private List<Zone> readZones(String file) throws IOException {
        Path p = data().resolve("zones").resolve(file);
        List<Zone> out = new ArrayList<>();
        if (!Files.isRegularFile(p)) return out;
        Matcher m = ZONE_BLOCK.matcher(Files.readString(p, StandardCharsets.UTF_8));
        while (m.find()) {
            Map<String, String> a = attrs(m.group(1));
            String body = m.group(2);
            int castle = -1;
            Matcher cs = Pattern.compile("<stat\\s+name=\"(?:castleId|residenceId)\"\\s+val=\"(\\d+)\"").matcher(body);
            if (cs.find()) castle = Integer.parseInt(cs.group(1));
            List<int[]> nodes = new ArrayList<>();
            Matcher nd = Pattern.compile("<node\\s+X=\"(-?\\d+)\"\\s+Y=\"(-?\\d+)\"").matcher(body);
            while (nd.find()) nodes.add(new int[]{Integer.parseInt(nd.group(1)), Integer.parseInt(nd.group(2))});
            int spawns = 0;
            Matcher sp = Pattern.compile("<spawn\\s+X=").matcher(body);
            while (sp.find()) spawns++;
            out.add(new Zone(file, a.getOrDefault("name", ""), (int) num(a.get("id"), 0), a.getOrDefault("type", ""),
                    (int) num(a.get("minZ"), Integer.MIN_VALUE / 2), (int) num(a.get("maxZ"), Integer.MAX_VALUE / 2), castle, nodes, spawns));
        }
        return out;
    }

    private static List<Zone> zonesOf(List<Zone> all, int castle, String type) {
        List<Zone> out = new ArrayList<>();
        for (Zone z : all) if (z.castleId == castle && z.type.equals(type)) out.add(z);
        return out;
    }

    private List<Door> readDoors() throws IOException {
        Path p = BossDossier.doorsFile(data());
        List<Door> out = new ArrayList<>();
        if (!Files.isRegularFile(p)) return out;
        Matcher m = Pattern.compile("<door\\b([^>]*?)(?:/>|>(.*?)</door>)", Pattern.DOTALL).matcher(Files.readString(p, StandardCharsets.UTF_8));
        while (m.find()) {
            Map<String, String> a = new HashMap<>(attrs(m.group(1)));
            if (a.get("name") == null || !a.get("name").toLowerCase(java.util.Locale.ROOT).contains("castle")) continue;
            if (m.group(2) != null) {
                // since 12.2026 the values are in child tags: <location x y z/>, <stats baseHpMax basePDef/>, <status isWall/>
                Matcher k = Pattern.compile("<(location|stats|status)\\b([^>]*)>").matcher(m.group(2));
                while (k.find()) {
                    Map<String, String> v = attrs(k.group(2));
                    if (k.group(1).equals("location")) a.put("pos", v.get("x") + "," + v.get("y") + "," + v.get("z"));
                    else a.putAll(v);
                }
                if (a.containsKey("isWall")) a.put("is_wall", a.get("isWall"));
            }
            Door d = new Door();
            d.id = (int) num(a.get("id"), 0);
            d.name = a.get("name");
            d.hp = (int) num(a.get("baseHpMax"), 0);
            d.pdef = (int) num(a.get("basePDef"), 0);
            d.mdef = (int) num(a.get("baseMDef"), 0);
            d.wall = "true".equals(a.get("is_wall"));
            String[] pos = a.getOrDefault("pos", "0,0,0").split(",");
            if (pos.length >= 3) {
                d.x = (long) num(pos[0], 0);
                d.y = (long) num(pos[1], 0);
                d.z = (long) num(pos[2], 0);
            }
            out.add(d);
        }
        return out;
    }

    // ------------------------------------------------------------------ helpers

    private Map<Integer, Integer> countBy(String table, String where) {
        Map<Integer, Integer> out = new HashMap<>();
        List<List<String>> col = sql("select column_name from information_schema.columns where table_schema=database() and table_name='" + table
                + "' and column_name in ('castle_id','castleId') limit 1");
        if (col == null || col.isEmpty()) return out;
        List<List<String>> r = sql("select " + col.get(0).get(0) + ", count(*) from " + table + (where == null ? "" : " where " + where) + " group by 1");
        if (r != null) for (List<String> x : r) out.put(Integer.parseInt(x.get(0)), Integer.parseInt(x.get(1)));
        return out;
    }

    @SuppressWarnings("unchecked")
    private List<List<String>> sql(String q) {
        try {
            return (List<List<String>>) db.run(q, 2000).get("rows");
        } catch (Exception e) {
            return null;
        }
    }

    private static Map<String, String> attrs(String s) {
        Map<String, String> m = new HashMap<>();
        Matcher a = ATTR.matcher(s);
        while (a.find()) m.put(a.group(1), a.group(2));
        return m;
    }

    private static DayOfWeek parseDay(String s) {
        if (s == null) return null;
        try {
            return DayOfWeek.valueOf(s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static double num(String s, double def) {
        if (s == null) return def;
        try {
            return Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(Math.round(v * 100) / 100.0);
    }

    private static List<Map<String, Object>> checksJson(List<Check> checks) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String sev : new String[]{"error", "warn", "info"})
            for (Check c : checks)
                if (c.sev.equals(sev)) {
                    Map<String, Object> o = new LinkedHashMap<>();
                    o.put("sev", c.sev);
                    o.put("text", c.text);
                    out.add(o);
                }
        return out;
    }
}

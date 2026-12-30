// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.Config;
import l2studio.server.DbCtl;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Server calendar for the next N days: sieges, epic and raid respawns from the DB, olympiad cycle and weekly points,
 * instance re-entry resets; overlapping events are reported (e.g. a siege while olympiad games run).
 */
public final class CalendarSim {

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private final Config config;
    private final NpcIndex npcs;
    private final ConfigStudio cfgs;
    private final DbCtl db;
    private final SiegeDossier sieges;

    public CalendarSim(Config config, NpcIndex npcs, ConfigStudio cfgs, DbCtl db, SiegeDossier sieges) {
        this.config = config;
        this.npcs = npcs;
        this.cfgs = cfgs;
        this.db = db;
        this.sieges = sieges;
    }

    @SuppressWarnings("unchecked")
    private List<List<String>> sql(String q) {
        try {
            return (List<List<String>>) db.run(q, 1000).get("rows");
        } catch (Exception e) {
            return null;
        }
    }

    private static Map<String, Object> ev(ZonedDateTime t, String kind, String title, String detail, ZonedDateTime end) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("epoch", t.toEpochSecond());
        m.put("when", WHEN.format(t));
        m.put("kind", kind);
        m.put("title", title);
        m.put("detail", detail);
        if (end != null) m.put("endEpoch", end.toEpochSecond());
        return m;
    }

    private static double num(String s, double def) {
        try {
            return s == null ? def : Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /** body: { days? (default 30, max 90) } */
    public Map<String, Object> run(Map<String, Object> body) throws Exception {
        int days = (int) Math.max(1, Math.min(90, num(String.valueOf(body.getOrDefault("days", 30)), 30)));
        ZoneId zone = ZoneId.systemDefault();
        ZonedDateTime now = ZonedDateTime.now(zone), until = now.plusDays(days);
        List<Map<String, Object>> events = new ArrayList<>();
        List<String> notes = new ArrayList<>();

        // ---- sieges
        int lengthMin = 120;
        Map<String, Object> sg = sieges.all();
        lengthMin = (int) num(String.valueOf(sg.get("lengthMin")), 120);
        for (Object eo : (List<?>) sg.get("calendar")) {
            Map<?, ?> e = (Map<?, ?>) eo;
            ZonedDateTime s = ZonedDateTime.of(java.time.LocalDateTime.parse((String) e.get("start"), WHEN), zone);
            if (s.isAfter(until)) continue;
            events.add(ev(s, "siege", tr("Осада {0}", e.get("castle")), tr("до {0}", String.valueOf(e.get("end")).substring(11)), s.plusMinutes(lengthMin)));
        }

        long wperiod = 604_800_000L, cperiod = 21_600_000L;
        int startHour = 18;
        try {
            for (Object eo : (List<?>) cfgs.read("game/Olympiad.ini").get("entries")) {
                Map<?, ?> e = (Map<?, ?>) eo;
                if ("OlympiadWPeriod".equals(e.get("key"))) wperiod = (long) num(String.valueOf(e.get("value")), wperiod);
                if ("OlympiadCPeriod".equals(e.get("key"))) cperiod = (long) num(String.valueOf(e.get("value")), cperiod);
                if ("OlympiadStartTime".equals(e.get("key"))) startHour = (int) num(String.valueOf(e.get("value")), 18);
            }
        } catch (Exception ignored) {
            // no Olympiad.ini: defaults
        }

        // ---- bosses from the DB
        boolean dbUp = true;
        List<List<String>> gb = sql("select boss_id, respawn_time, status from grandboss_data where respawn_time>0");
        if (gb == null) {
            dbUp = false;
            notes.add(tr("БД не запущена — респауны боссов и цикл олимпиады не показаны"));
        } else {
            for (List<String> r : gb) {
                ZonedDateTime t = Instant.ofEpochMilli((long) num(r.get(1), 0)).atZone(zone);
                if (t.isBefore(now) || t.isAfter(until)) continue;
                String n = npcs.npcName(Integer.parseInt(r.get(0)));
                events.add(ev(t, "boss", tr("Эпик возвращается: {0}", n == null ? r.get(0) : n), tr("статус в БД {0}", r.get(2)), null));
            }
            List<List<String>> rb = sql(SpawnFormat.isNew(config.serverDir().resolve("game").resolve("data"))
                    ? "select id, respawnTime from npc_respawns where respawnTime>0 order by respawnTime limit 400"
                    : "select boss_id, respawn_time from raidboss_spawnlist where respawn_time>0 order by respawn_time limit 400");
            int raids = 0;
            if (rb != null)
                for (List<String> r : rb) {
                    ZonedDateTime t = Instant.ofEpochMilli((long) num(r.get(1), 0)).atZone(zone);
                    if (t.isBefore(now) || t.isAfter(until)) continue;
                    if (++raids > 60) break;
                    String n = npcs.npcName(Integer.parseInt(r.get(0)));
                    events.add(ev(t, "raid", tr("Рейд возвращается: {0}", n == null ? r.get(0) : n), "", null));
                }
            if (raids > 60) notes.add(tr("Показаны первые 60 респаунов рейд-боссов"));
            // olympiad
            List<List<String>> ol = sql("select olympiad_end, next_weekly_change, period, current_cycle from olympiad_data limit 1");
            if (ol != null && !ol.isEmpty()) {
                List<String> r = ol.get(0);
                ZonedDateTime end = Instant.ofEpochMilli((long) num(r.get(0), 0)).atZone(zone);
                ZonedDateTime weekly = Instant.ofEpochMilli((long) num(r.get(1), 0)).atZone(zone);
                if (end.isAfter(now) && end.isBefore(until)) events.add(ev(end, "olympiad", tr("Конец олимпийского цикла {0}", r.get(3)), tr("подсчёт героев, сброс очков"), null));
                for (int k = 0; k < 20 && wperiod > 0; k++) {
                    ZonedDateTime t = weekly.plusSeconds(k * (wperiod / 1000));
                    if (t.isBefore(now)) continue;
                    if (t.isAfter(until)) break;
                    events.add(ev(t, "olympiad", tr("Олимпиада: недельные очки"), tr("+очки всем нобле"), null));
                }
            }
            notes.add(tr("Олимпиада: игры каждый день с {0}:00 (период из Olympiad.ini)", startHour));
        }

        // siege vs olympiad games (6h window from OlympiadStartTime by default)
        for (Map<String, Object> e : new ArrayList<>(events)) {
            if (!"siege".equals(e.get("kind"))) continue;
            ZonedDateTime s = Instant.ofEpochSecond((long) e.get("epoch")).atZone(zone), f = Instant.ofEpochSecond((long) e.get("endEpoch")).atZone(zone);
            ZonedDateTime gs = s.toLocalDate().atTime(startHour, 0).atZone(zone), ge = gs.plusSeconds(cperiod / 1000);
            if (s.isBefore(ge) && f.isAfter(gs)) e.put("conflict", tr("идёт одновременно с играми олимпиады ({0}:00–{1})", startHour, WHEN.format(ge).substring(11)));
        }

        // ---- instance resets
        Map<String, List<String>> resets = new HashMap<>();
        Path dir = config.serverDir().resolve("game").resolve("data").resolve("instances");
        Map<Integer, String> names = new HashMap<>();
        Path nf = config.serverDir().resolve("game").resolve("data").resolve("InstanceNames.xml");
        if (Files.isRegularFile(nf)) {
            Matcher m = Pattern.compile("<instance\\s+id=\"(\\d+)\"\\s+name=\"([^\"]*)\"").matcher(Files.readString(nf, StandardCharsets.UTF_8));
            while (m.find()) names.put(Integer.parseInt(m.group(1)), m.group(2));
        }
        if (Files.isDirectory(dir)) {
            try (Stream<Path> w = Files.walk(dir)) {
                for (Path p : (Iterable<Path>) w.filter(x -> x.toString().endsWith(".xml"))::iterator) {
                    String t = Files.readString(p, StandardCharsets.UTF_8).replaceAll("(?s)<!--.*?-->", "");
                    Matcher im = Pattern.compile("<instance\\s+id=\"(\\d+)\"").matcher(t);
                    if (!im.find()) continue;
                    String nm = names.getOrDefault(Integer.parseInt(im.group(1)), p.getFileName().toString().replace(".xml", ""));
                    Matcher rs = Pattern.compile("<reset\\s+([^/]*)/>").matcher(t);
                    while (rs.find()) {
                        Matcher d = Pattern.compile("day=\"(\\w+)\"").matcher(rs.group(1)), h = Pattern.compile("hour=\"(\\d+)\"").matcher(rs.group(1)), mi = Pattern.compile("minute=\"(\\d+)\"").matcher(rs.group(1));
                        if (!d.find() || !h.find()) continue;
                        String key = d.group(1) + "|" + h.group(1) + "|" + (mi.find() ? mi.group(1) : "0");
                        resets.computeIfAbsent(key, k -> new ArrayList<>()).add(nm);
                    }
                }
            }
        }
        for (Map.Entry<String, List<String>> r : resets.entrySet()) {
            String[] k = r.getKey().split("\\|");
            DayOfWeek day;
            try {
                day = DayOfWeek.valueOf(k[0].toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                continue;
            }
            LocalDate d0 = now.toLocalDate();
            for (LocalDate d = d0; !d.isAfter(until.toLocalDate()); d = d.plusDays(1)) {
                if (d.getDayOfWeek() != day) continue;
                ZonedDateTime t = d.atTime(Integer.parseInt(k[1]), Integer.parseInt(k[2])).atZone(zone);
                if (t.isBefore(now) || t.isAfter(until)) continue;
                List<String> l = r.getValue();
                events.add(ev(t, "reset", tr("Сброс входа в инстансы ({0})", l.size()), String.join(", ", l.subList(0, Math.min(6, l.size()))) + (l.size() > 6 ? "…" : ""), null));
            }
        }

        events.sort((a, b) -> Long.compare((long) a.get("epoch"), (long) b.get("epoch")));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("days", days);
        out.put("now", WHEN.format(now));
        out.put("dbUp", dbUp);
        out.put("events", events);
        out.put("notes", notes);
        return out;
    }
}

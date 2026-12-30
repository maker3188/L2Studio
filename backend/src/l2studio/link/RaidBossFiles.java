// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.http.WebServer.ApiError;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Raid bosses of a server built after 12.12.2026: place and respawn are entries of data/spawns with {@code dbSave="true"},
 * the database keeps only timers and HP (table npc_respawns). Same requests and answers as {@link RaidBossStudio}, which
 * serves the older servers; edits go through the spawn files, so each one has a backup and an undo in the journal.
 */
public final class RaidBossFiles {
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());
    private static final int MIN_X = -327680, MAX_X = 262144, MIN_Y = -262144, MAX_Y = 327680;
    private static final int MAX_DELAY = 10_000_000;

    private final NpcIndex npcs;
    private final SpawnStudio spawns;
    private final RaidBossStudio.Db db;
    private final java.util.function.BooleanSupplier gameOnline;

    public RaidBossFiles(NpcIndex npcs, SpawnStudio spawns, RaidBossStudio.Db db, java.util.function.BooleanSupplier gameOnline) {
        this.npcs = npcs;
        this.spawns = spawns;
        this.db = db;
        this.gameOnline = gameOnline;
    }

    /** Does this server ({@code data} = game/data) keep raid bosses in its spawn files? */
    public static boolean serves(java.nio.file.Path data) {
        return SpawnFormat.isNew(data);
    }

    /** NPC id → its boss entry (the server accepts one dbSave entry per NPC; the first is shown). */
    private Map<Integer, SpawnStudio.Entry> entries() throws Exception {
        Map<Integer, SpawnStudio.Entry> m = new LinkedHashMap<>();
        for (SpawnStudio.Entry e : spawns.entries()) if ("true".equalsIgnoreCase(e.attrs().get("dbSave"))) m.putIfAbsent(e.id(), e);
        return m;
    }

    public Map<String, Object> list() throws Exception {
        Map<String, Object> out = new LinkedHashMap<>();
        boolean up = db.up();
        out.put("dbUp", up);
        out.put("source", "files");
        out.put("gameOnline", gameOnline.getAsBoolean());
        Map<Integer, List<String>> state = new HashMap<>();
        if (up) for (List<String> r : db.select("SELECT id, respawnTime, currentHp FROM npc_respawns")) state.put(Integer.parseInt(r.get(0).trim()), r);
        Map<Integer, SpawnStudio.Entry> es = entries();
        long now = System.currentTimeMillis();
        List<Map<String, Object>> list = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (Map<String, Object> n : npcs.npcsOfType("RaidBoss")) {
            int id = (Integer) n.get("id");
            seen.add(id);
            list.add(row(id, String.valueOf(n.get("name")), String.valueOf(n.get("level")), es.get(id), state.get(id), now));
        }
        for (SpawnStudio.Entry e : es.values()) {
            if (seen.contains(e.id())) continue;
            list.add(row(e.id(), e.name().isEmpty() ? tr("NPC {0} (нет на сервере)", e.id()) : e.name(), "", e, state.get(e.id()), now));
        }
        list.sort((a, b) -> Integer.compare((int) a.get("id"), (int) b.get("id")));
        out.put("bosses", list);
        return out;
    }

    private static Map<String, Object> row(int id, String name, String level, SpawnStudio.Entry e, List<String> st, long now) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("name", name);
        m.put("level", level);
        m.put("hasSpawn", e != null);
        if (e == null) return m;
        Map<String, String> a = e.attrs();
        m.put("file", e.file());
        m.put("amount", num(a.getOrDefault("count", "1")));
        for (String k : List.of("x", "y", "z", "heading")) m.put(k, num(a.get(k)));
        m.put("delay", num(a.get("respawnDelay")));
        m.put("random", num(a.get("respawnRandom")));
        long rt = st == null ? 0 : (long) num(st.get(1));
        m.put("respawnTime", rt);
        m.put("state", rt <= now ? "alive" : "dead");
        m.put("respawnAt", rt <= 0 ? "" : WHEN.format(Instant.ofEpochMilli(rt)));
        m.put("hp", st == null || st.get(2) == null ? "" : st.get(2));
        return m;
    }

    private static double num(String s) {
        try {
            return Double.parseDouble(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    private SpawnStudio.Entry entry(int id) throws Exception {
        SpawnStudio.Entry e = entries().get(id);
        if (e == null) throw new ApiError(404, tr("У NPC {0} нет спауна босса в spawns/ — сначала добавьте его", id));
        return e;
    }

    /** body: {id, set: {amount?, delay?, random?, x?, y?, z?, heading?}}. */
    public synchronized Map<String, Object> edit(Map<String, Object> body) throws Exception {
        int id = (int) RaidBossStudio.integer(body.get("id"), "id", 1, 2_000_000);
        if (!(body.get("set") instanceof Map<?, ?> set) || set.isEmpty()) throw new ApiError(400, tr("Нечего менять"));
        Map<String, String> ch = new LinkedHashMap<>();
        for (Map.Entry<?, ?> e : set.entrySet()) {
            String k = String.valueOf(e.getKey());
            Object v = e.getValue();
            switch (k) {
                case "amount" -> ch.put("count", "" + RaidBossStudio.integer(v, tr("Количество"), 1, 255));
                case "delay" -> ch.put("respawnDelay", "" + RaidBossStudio.integer(v, tr("Респаун"), 1, MAX_DELAY));
                case "random" -> ch.put("respawnRandom", "" + RaidBossStudio.integer(v, tr("Разброс"), 0, MAX_DELAY));
                case "x" -> ch.put(k, "" + RaidBossStudio.integer(v, k, MIN_X, MAX_X));
                case "y" -> ch.put(k, "" + RaidBossStudio.integer(v, k, MIN_Y, MAX_Y));
                case "z" -> ch.put(k, "" + RaidBossStudio.integer(v, k, -20000, 20000));
                case "heading" -> ch.put(k, "" + RaidBossStudio.integer(v, k, 0, 65535));
                default -> throw new ApiError(400, tr("Поле {0} править нельзя", k));
            }
        }
        SpawnStudio.Entry e = entry(id);
        List<Object> h = spawns.apply(Map.of(e.file(), List.of(new SpawnStudio.Change(e.ord(), id, ch))),
                tr("Рейд-боссы: {0} «{1}» — {2}", id, e.name(), String.join(", ", set.keySet().stream().map(String::valueOf).toList())));
        return done(tr("Изменено: {0}", String.join(", ", set.keySet().stream().map(String::valueOf).toList())), h);
    }

    public synchronized Map<String, Object> add(Map<String, Object> body) throws Exception {
        int id = (int) RaidBossStudio.integer(body.get("id"), "id NPC", 1, 2_000_000);
        String[] lt = npcs.levelType(id);
        if (lt == null) throw new ApiError(400, tr("NPC {0} нет на сервере", id));
        if (!"RaidBoss".equals(lt[1])) throw new ApiError(400, tr("NPC {0} ({1}) имеет тип {2}, а не RaidBoss", id, lt[2], lt[1]));
        long x = RaidBossStudio.integer(body.get("x"), "x", MIN_X, MAX_X), y = RaidBossStudio.integer(body.get("y"), "y", MIN_Y, MAX_Y), z = RaidBossStudio.integer(body.get("z"), "z", -20000, 20000);
        long hd = RaidBossStudio.integer(body.getOrDefault("heading", 0), "heading", 0, 65535);
        long delay = RaidBossStudio.integer(body.getOrDefault("delay", 86400), tr("Респаун"), 1, MAX_DELAY), rnd = RaidBossStudio.integer(body.getOrDefault("random", 43200), tr("Разброс"), 0, MAX_DELAY);
        long amount = RaidBossStudio.integer(body.getOrDefault("amount", 1), tr("Количество"), 1, 255);
        if (entries().containsKey(id)) throw new ApiError(409, tr("У NPC {0} уже есть спаун", id));
        return done(tr("Добавлен спаун босса {0}", id), List.of(spawns.addBoss(id, lt[2], x, y, z, hd, delay, rnd, amount)));
    }

    public synchronized Map<String, Object> delete(Map<String, Object> body) throws Exception {
        int id = (int) RaidBossStudio.integer(body.get("id"), "id", 1, 2_000_000);
        SpawnStudio.Entry e = entry(id);
        Map<String, Object> r = spawns.delete(Map.of("file", e.file(), "ord", e.ord(), "id", id));
        return done(tr("Удалён спаун босса {0}", id), r.get("history"));
    }

    /** body: {op: mulRespawn | setRespawn, value, ids?, dryRun}, as in {@link RaidBossStudio#bulk}. */
    public synchronized Map<String, Object> bulk(Map<String, Object> body) throws Exception {
        String op = String.valueOf(body.get("op"));
        if (!op.equals("mulRespawn") && !op.equals("setRespawn")) throw new ApiError(400, "op: mulRespawn | setRespawn");
        double value;
        try {
            value = Double.parseDouble(String.valueOf(body.get("value")).trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            throw new ApiError(400, tr("value: нужно число"));
        }
        boolean mul = op.equals("mulRespawn");
        if (mul && !(value > 0 && value <= 1000)) throw new ApiError(400, tr("Множитель: от 0 (не включая) до 1000"));
        if (!mul && !(value >= 1 && value <= MAX_DELAY && value == Math.floor(value))) throw new ApiError(400, tr("Значение: целые секунды от 1 до {0}", MAX_DELAY));
        Set<Integer> only = null;
        if (body.get("ids") instanceof List<?> l) {
            only = new HashSet<>();
            for (Object o : l) only.add((int) RaidBossStudio.integer(o, "id", 1, 2_000_000));
        }
        List<Object> ex = new ArrayList<>();
        Map<String, List<SpawnStudio.Change>> perFile = new LinkedHashMap<>();
        int changed = 0;
        for (SpawnStudio.Entry e : entries().values()) {
            if (only != null && !only.contains(e.id())) continue;
            long d0 = (long) num(e.attrs().get("respawnDelay")), r0 = (long) num(e.attrs().get("respawnRandom"));
            long d1 = mul ? Math.clamp(Math.round(d0 * value), 1, MAX_DELAY) : (long) value;
            long r1 = mul ? Math.min(MAX_DELAY, Math.round(r0 * value)) : r0;
            if (d1 == d0 && r1 == r0) continue;
            changed++;
            Map<String, String> set = new LinkedHashMap<>();
            if (d1 != d0) set.put("respawnDelay", "" + d1);
            if (r1 != r0) set.put("respawnRandom", "" + r1);
            perFile.computeIfAbsent(e.file(), k -> new ArrayList<>()).add(new SpawnStudio.Change(e.ord(), e.id(), set));
            if (ex.size() < 12) {
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", e.id());
                m.put("name", e.name());
                m.put("delayFrom", d0);
                m.put("delayTo", d1);
                m.put("randomFrom", r0);
                m.put("randomTo", r1);
                ex.add(m);
            }
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("changed", changed);
        r.put("examples", ex);
        r.put("applied", false);
        if (Boolean.TRUE.equals(body.get("dryRun")) || changed == 0) return r;
        r.put("history", spawns.apply(perFile, tr("Рейд-боссы: респаун {0}{1}, боссов {2}", mul ? "×" : "= ", String.valueOf(body.get("value")), changed)));
        r.put("applied", true);
        r.put("next", nextNotes());
        return r;
    }

    /** body: {ids?}: the boss stands at the next start. Only while the game server is stopped: it writes its own timers on shutdown. */
    public synchronized Map<String, Object> resetTimers(Map<String, Object> body) throws Exception {
        if (!db.up()) throw new ApiError(409, tr("База не запущена — запустите её на вкладке «Сервер»"));
        if (gameOnline.getAsBoolean()) throw new ApiError(409, tr("Гейм-сервер запущен: при остановке он сам перезапишет таймеры. Остановите сервер и повторите"));
        String where = "";
        if (body.get("ids") instanceof List<?> l && !l.isEmpty()) {
            StringBuilder in = new StringBuilder();
            for (Object o : l) in.append(in.length() == 0 ? "" : ",").append(RaidBossStudio.integer(o, "id", 1, 2_000_000));
            where = " WHERE id IN (" + in + ")";
        }
        db.write("UPDATE npc_respawns SET respawnTime = 0" + where);
        return done(tr("Таймеры сброшены: боссы появятся при старте сервера"), List.of());
    }

    private Map<String, Object> done(String what, Object history) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        r.put("summary", what);
        r.put("history", history);
        r.put("next", nextNotes());
        return r;
    }

    private static List<String> nextNotes() {
        return List.of(tr("Спауны читаются при старте гейм-сервера — перезапустите его, чтобы правки заработали."));
    }
}

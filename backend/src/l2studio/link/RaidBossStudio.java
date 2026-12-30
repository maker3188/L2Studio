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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Raid bosses of the server: the NPCs of type RaidBoss with their row of {@code raidboss_spawnlist} (place, amount,
 * respawn delay and random part, state). The game server reads the table once at start and later writes only
 * respawn_time / currentHp / currentMp back, so place and delays edited here survive and apply after a restart.
 * Every number that reaches SQL is a validated integer, never free text.
 */
public final class RaidBossStudio {
    /** Database access seen by the editor: {@code select} returns rows, {@code write} runs one confirmed statement (backup is the caller's job). */
    public interface Db {
        boolean up();

        List<List<String>> select(String sql) throws Exception;

        void write(String sql) throws Exception;
    }

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm").withZone(ZoneId.systemDefault());
    private static final String COLS = "boss_id, amount, loc_x, loc_y, loc_z, heading, respawn_delay, respawn_random, respawn_time, currentHp, currentMp";
    private static final int MIN_X = -327680, MAX_X = 262144, MIN_Y = -262144, MAX_Y = 327680;
    private static final int MAX_DELAY = 16_777_215; // mediumint unsigned

    private final NpcIndex npcs;
    private final Db db;
    private final java.util.function.BooleanSupplier gameOnline;

    public RaidBossStudio(NpcIndex npcs, Db db, java.util.function.BooleanSupplier gameOnline) {
        this.npcs = npcs;
        this.db = db;
        this.gameOnline = gameOnline;
    }

    // ------------------------------------------------------------------ list

    public Map<String, Object> list() throws Exception {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("dbUp", db.up());
        boolean online = gameOnline.getAsBoolean();
        out.put("gameOnline", online);
        Map<Integer, List<String>> rows = new HashMap<>();
        if (db.up()) {
            for (List<String> r : db.select("SELECT " + COLS + " FROM raidboss_spawnlist")) rows.put(Integer.parseInt(r.get(0).trim()), r);
        }
        long now = System.currentTimeMillis();
        List<Map<String, Object>> list = new ArrayList<>();
        java.util.Set<Integer> seen = new java.util.HashSet<>();
        for (Map<String, Object> n : npcs.npcsOfType("RaidBoss")) {
            int id = (Integer) n.get("id");
            seen.add(id);
            list.add(row(id, String.valueOf(n.get("name")), String.valueOf(n.get("level")), rows.get(id), now));
        }
        // rows of the table whose NPC is not a RaidBoss (or not on the server) must not disappear from view
        for (Map.Entry<Integer, List<String>> e : rows.entrySet()) {
            if (seen.contains(e.getKey())) continue;
            String nm = npcs.npcName(e.getKey());
            list.add(row(e.getKey(), nm == null ? tr("NPC {0} (нет на сервере)", e.getKey()) : nm, "", e.getValue(), now));
        }
        list.sort((a, b) -> Integer.compare((int) a.get("id"), (int) b.get("id")));
        out.put("bosses", list);
        return out;
    }

    private static Map<String, Object> row(int id, String name, String level, List<String> r, long now) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("name", name);
        m.put("level", level);
        m.put("hasSpawn", r != null);
        if (r != null) {
            m.put("amount", num(r.get(1)));
            m.put("x", num(r.get(2)));
            m.put("y", num(r.get(3)));
            m.put("z", num(r.get(4)));
            m.put("heading", num(r.get(5)));
            m.put("delay", num(r.get(6)));
            m.put("random", num(r.get(7)));
            long rt = r.get(8) == null ? 0 : (long) num(r.get(8));
            m.put("respawnTime", rt);
            m.put("state", rt <= now ? "alive" : "dead");
            m.put("respawnAt", rt <= 0 ? "" : WHEN.format(Instant.ofEpochMilli(rt)));
            m.put("hp", r.get(9) == null ? "" : r.get(9));
        }
        return m;
    }

    private static double num(String s) {
        try {
            return Double.parseDouble(s.trim());
        } catch (Exception e) {
            return 0;
        }
    }

    // ------------------------------------------------------------------ edit

    private void needDb() {
        if (!db.up()) throw new ApiError(409, tr("База не запущена — запустите её на вкладке «Сервер»"));
    }

    static long integer(Object o, String what, long min, long max) {
        long v;
        try {
            double d = Double.parseDouble(String.valueOf(o).trim());
            if (d != Math.floor(d)) throw new NumberFormatException();
            v = (long) d;
        } catch (Exception e) {
            throw new ApiError(400, tr("{0}: ожидается целое число", what));
        }
        if (v < min || v > max) throw new ApiError(400, tr("{0}: от {1} до {2}", what, min, max));
        return v;
    }

    private boolean exists(int id) throws Exception {
        return !db.select("SELECT boss_id FROM raidboss_spawnlist WHERE boss_id = " + id).isEmpty();
    }

    /** body: {id, set: {amount?, delay?, random?, x?, y?, z?, heading?}}. */
    public synchronized Map<String, Object> edit(Map<String, Object> body) throws Exception {
        needDb();
        int id = (int) integer(body.get("id"), "id", 1, 2_000_000);
        if (!(body.get("set") instanceof Map<?, ?> set) || set.isEmpty()) throw new ApiError(400, tr("Нечего менять"));
        Map<String, String> col = Map.of("amount", "amount", "delay", "respawn_delay", "random", "respawn_random", "x", "loc_x", "y", "loc_y", "z", "loc_z", "heading", "heading");
        List<String> sets = new ArrayList<>();
        Integer nx = null, ny = null;
        for (Map.Entry<?, ?> e : set.entrySet()) {
            String k = String.valueOf(e.getKey());
            if (!col.containsKey(k)) throw new ApiError(400, tr("Поле {0} править нельзя", k));
            long v = switch (k) {
                case "amount" -> integer(e.getValue(), tr("Количество"), 1, 255);
                case "delay", "random" -> integer(e.getValue(), k.equals("delay") ? tr("Респаун") : tr("Разброс"), 0, MAX_DELAY);
                case "x" -> integer(e.getValue(), "x", MIN_X, MAX_X);
                case "y" -> integer(e.getValue(), "y", MIN_Y, MAX_Y);
                case "z" -> integer(e.getValue(), "z", -20000, 20000);
                default -> integer(e.getValue(), "heading", 0, 65535);
            };
            sets.add(col.get(k) + " = " + v);
        }
        if (!exists(id)) throw new ApiError(404, tr("У NPC {0} нет строки в raidboss_spawnlist — сначала добавьте спаун", id));
        db.write("UPDATE raidboss_spawnlist SET " + String.join(", ", sets) + " WHERE boss_id = " + id);
        return done(tr("Изменено: {0}", String.join(", ", set.keySet().stream().map(String::valueOf).toList())));
    }

    /** body: {id, x, y, z, heading?, delay?, random?, amount?} → a new row; the NPC must be a RaidBoss of this server. */
    public synchronized Map<String, Object> add(Map<String, Object> body) throws Exception {
        needDb();
        int id = (int) integer(body.get("id"), "id NPC", 1, 2_000_000);
        String[] lt = npcs.levelType(id);
        if (lt == null) throw new ApiError(400, tr("NPC {0} нет на сервере", id));
        if (!"RaidBoss".equals(lt[1])) throw new ApiError(400, tr("NPC {0} ({1}) имеет тип {2}, а не RaidBoss: таблицу читает только менеджер рейд-боссов", id, lt[2], lt[1]));
        long x = integer(body.get("x"), "x", MIN_X, MAX_X), y = integer(body.get("y"), "y", MIN_Y, MAX_Y), z = integer(body.get("z"), "z", -20000, 20000);
        long hd = integer(body.getOrDefault("heading", 0), "heading", 0, 65535);
        long delay = integer(body.getOrDefault("delay", 86400), tr("Респаун"), 0, MAX_DELAY), rnd = integer(body.getOrDefault("random", 43200), tr("Разброс"), 0, MAX_DELAY);
        long amount = integer(body.getOrDefault("amount", 1), tr("Количество"), 1, 255);
        if (exists(id)) throw new ApiError(409, tr("У NPC {0} уже есть спаун", id));
        db.write("INSERT INTO raidboss_spawnlist (boss_id, amount, loc_x, loc_y, loc_z, heading, respawn_delay, respawn_random, respawn_time) VALUES ("
                + id + ", " + amount + ", " + x + ", " + y + ", " + z + ", " + hd + ", " + delay + ", " + rnd + ", 0)");
        return done(tr("Добавлен спаун босса {0}", id));
    }

    public synchronized Map<String, Object> delete(Map<String, Object> body) throws Exception {
        needDb();
        int id = (int) integer(body.get("id"), "id", 1, 2_000_000);
        if (!exists(id)) throw new ApiError(404, tr("Нет строки для NPC {0}", id));
        db.write("DELETE FROM raidboss_spawnlist WHERE boss_id = " + id);
        return done(tr("Удалён спаун босса {0}", id));
    }

    /**
     * body: {op: mulRespawn | setRespawn, value, ids?: [..] (all when absent), dryRun}. Scales or sets respawn_delay and
     * respawn_random; the preview lists what would change.
     */
    public synchronized Map<String, Object> bulk(Map<String, Object> body) throws Exception {
        needDb();
        String op = String.valueOf(body.get("op"));
        if (!op.equals("mulRespawn") && !op.equals("setRespawn")) throw new ApiError(400, "op: mulRespawn | setRespawn");
        double value;
        try {
            value = Double.parseDouble(String.valueOf(body.get("value")).trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            throw new ApiError(400, tr("value: нужно число"));
        }
        boolean mul = op.equals("mulRespawn");
        if (mul && (value <= 0 || value > 1000)) throw new ApiError(400, tr("Множитель: от 0 (не включая) до 1000"));
        if (!mul && (value < 0 || value > MAX_DELAY || value != Math.floor(value))) throw new ApiError(400, tr("Значение: целые секунды от 0 до {0}", MAX_DELAY));
        Set<Integer> only = null;
        if (body.get("ids") instanceof List<?> l) {
            only = new java.util.HashSet<>();
            for (Object o : l) only.add((int) integer(o, "id", 1, 2_000_000));
            if (only.size() > 2000) throw new ApiError(400, tr("Слишком много боссов за раз"));
        }
        List<Object> ex = new ArrayList<>();
        List<Integer> ids = new ArrayList<>();
        for (List<String> r : db.select("SELECT boss_id, respawn_delay, respawn_random FROM raidboss_spawnlist")) {
            int id = Integer.parseInt(r.get(0).trim());
            if (only != null && !only.contains(id)) continue;
            long d0 = (long) num(r.get(1)), r0 = (long) num(r.get(2));
            long d1 = mul ? Math.min(MAX_DELAY, Math.round(d0 * value)) : (long) value;
            long r1 = mul ? Math.min(MAX_DELAY, Math.round(r0 * value)) : r0;
            if (d1 == d0 && r1 == r0) continue;
            ids.add(id);
            if (ex.size() < 12) {
                Map<String, Object> e = new LinkedHashMap<>();
                e.put("id", id);
                String nm = npcs.npcName(id);
                e.put("name", nm == null ? "" : nm);
                e.put("delayFrom", d0);
                e.put("delayTo", d1);
                e.put("randomFrom", r0);
                e.put("randomTo", r1);
                ex.add(e);
            }
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("changed", ids.size());
        r.put("examples", ex);
        boolean dry = Boolean.TRUE.equals(body.get("dryRun"));
        r.put("applied", false);
        if (dry || ids.isEmpty()) return r;
        StringBuilder in = new StringBuilder();
        for (int id : ids) in.append(in.length() == 0 ? "" : ",").append(id);
        String num = mul ? java.math.BigDecimal.valueOf(value).toPlainString() : String.valueOf((long) value);
        String sql = mul
                ? "UPDATE raidboss_spawnlist SET respawn_delay = LEAST(" + MAX_DELAY + ", ROUND(respawn_delay * " + num + ")), respawn_random = LEAST(" + MAX_DELAY + ", ROUND(respawn_random * " + num + ")) WHERE boss_id IN (" + in + ")"
                : "UPDATE raidboss_spawnlist SET respawn_delay = " + num + " WHERE boss_id IN (" + in + ")";
        db.write(sql);
        r.put("applied", true);
        r.put("next", nextNotes());
        return r;
    }

    /** body: {ids?: [..]}: respawn_time = 0, the boss stands at the next start. Only while the game server is stopped: it writes its own timers on shutdown. */
    public synchronized Map<String, Object> resetTimers(Map<String, Object> body) throws Exception {
        needDb();
        if (gameOnline.getAsBoolean()) throw new ApiError(409, tr("Гейм-сервер запущен: при остановке он сам перезапишет таймеры. Остановите сервер и повторите"));
        String where = "";
        if (body.get("ids") instanceof List<?> l && !l.isEmpty()) {
            StringBuilder in = new StringBuilder();
            for (Object o : l) in.append(in.length() == 0 ? "" : ",").append(integer(o, "id", 1, 2_000_000));
            where = " WHERE boss_id IN (" + in + ")";
        }
        db.write("UPDATE raidboss_spawnlist SET respawn_time = 0" + where);
        return done(tr("Таймеры сброшены: боссы появятся при старте сервера"));
    }

    private Map<String, Object> done(String what) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("ok", true);
        r.put("summary", what);
        r.put("next", nextNotes());
        return r;
    }

    private List<String> nextNotes() {
        List<String> n = new ArrayList<>();
        n.add(tr("Таблицу читает гейм-сервер при старте: перезапустите его, чтобы правка заработала. Перед записью студия сделала копию базы."));
        if (gameOnline.getAsBoolean()) n.add(tr("Сервер сейчас работает: при остановке он перезапишет в таблице только таймеры и HP, ваши место и респаун сохранятся."));
        return n;
    }

    static String hours(long sec) {
        return String.format(Locale.ROOT, tr("%.1f ч"), sec / 3600.0);
    }
}

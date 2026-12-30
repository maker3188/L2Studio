// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.http.WebServer.ApiError;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * mass drop operations. Select NPCs (by item, level range, type, name, ids), apply one operation
 * (scale chance, set chance, add item, remove item, set count), preview the diff, optionally write.
 * Writing goes through {@link NpcEditor#update}, so every NPC gets its own history entry (undoable).
 *
 * body: { select:{item?, q?, ids?[], levelMin?, levelMax?, types?[], spawnedOnly?, all?},
 *         op:{type:"scale|set|add|remove|count", item?, factor?, chance?, min?, max?, kind?:"drop|spoil|any"},
 *         apply?:bool, limit?:int }
 */
public final class DropBulk {
    static final int MAX_APPLY = 1000;
    private final NpcIndex npcs;
    private final NpcEditor editor;

    public DropBulk(NpcIndex npcs, NpcEditor editor) {
        this.npcs = npcs;
        this.editor = editor;
    }

    private static int intOf(Object o, int def) {
        if (o == null || String.valueOf(o).isBlank()) return def;
        try {
            return (int) Math.round(Double.parseDouble(String.valueOf(o).trim()));
        } catch (NumberFormatException e) {
            throw new ApiError(400, tr("Не число: {0}", o));
        }
    }

    private static double dbl(Object o, String what) {
        try {
            return Double.parseDouble(String.valueOf(o).trim());
        } catch (Exception e) {
            throw new ApiError(400, tr("{0}: ожидается число", what));
        }
    }

    static String fmt(double v) {
        String s = String.format(java.util.Locale.ROOT, "%.4f", v);
        s = s.contains(".") ? s.replaceAll("0+$", "").replaceAll("\\.$", "") : s;
        return s.isEmpty() ? "0" : s;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> deepCopy(Map<String, Object> d) {
        Map<String, Object> c = new LinkedHashMap<>();
        List<Object> groups = new ArrayList<>();
        for (Object go : (List<Object>) d.getOrDefault("groups", List.of())) {
            Map<String, Object> g = (Map<String, Object>) go;
            Map<String, Object> gc = new LinkedHashMap<>();
            gc.put("chance", g.get("chance"));
            List<Object> its = new ArrayList<>();
            for (Object it : (List<Object>) g.get("items")) its.add(new LinkedHashMap<>((Map<String, Object>) it));
            gc.put("items", its);
            groups.add(gc);
        }
        c.put("groups", groups);
        for (String k : new String[]{"items", "spoil"}) {
            List<Object> l = new ArrayList<>();
            for (Object it : (List<Object>) d.getOrDefault(k, List.of())) l.add(new LinkedHashMap<>((Map<String, Object>) it));
            c.put(k, l);
        }
        return c;
    }

    /** One slot of a drop list: the item map, its list kind and (for groups) its siblings. */
    private record Slot(Map<String, Object> item, boolean spoil, List<Object> siblings) {
    }

    @SuppressWarnings("unchecked")
    private static List<Slot> slots(Map<String, Object> d) {
        List<Slot> out = new ArrayList<>();
        for (Object go : (List<Object>) d.get("groups")) {
            List<Object> its = (List<Object>) ((Map<String, Object>) go).get("items");
            for (Object it : its) out.add(new Slot((Map<String, Object>) it, false, its));
        }
        List<Object> loose = (List<Object>) d.get("items");
        for (Object it : loose) out.add(new Slot((Map<String, Object>) it, false, null));
        for (Object it : (List<Object>) d.get("spoil")) out.add(new Slot((Map<String, Object>) it, true, null));
        return out;
    }

    private static String where(Slot s) {
        return s.spoil ? tr("спойл") : s.siblings != null ? tr("группа") : tr("дроп");
    }

    private static boolean kindOk(String kind, Slot s) {
        return kind.equals("any") || (kind.equals("spoil") == s.spoil);
    }

    public Map<String, Object> run(Map<String, Object> body) throws Exception {
        Map<?, ?> sel = body.get("select") instanceof Map<?, ?> m ? m : Map.of();
        Map<?, ?> op = body.get("op") instanceof Map<?, ?> m ? m : null;
        if (op == null) throw new ApiError(400, tr("Нет операции (op)"));
        boolean apply = Boolean.TRUE.equals(body.get("apply"));
        int rowLimit = Math.max(1, Math.min(1000, intOf(body.get("limit"), 300)));

        String type = String.valueOf(op.get("type"));
        Set<String> types = Set.of("scale", "set", "add", "remove", "count");
        if (!types.contains(type)) throw new ApiError(400, tr("Операция: scale / set / add / remove / count"));
        String kind = op.get("kind") == null ? "any" : String.valueOf(op.get("kind"));
        if (!Set.of("any", "drop", "spoil").contains(kind)) throw new ApiError(400, "kind: any / drop / spoil");
        if (type.equals("add") && kind.equals("any")) kind = "drop";
        int item = intOf(op.get("item"), 0);
        if (!type.equals("scale") && item <= 0) throw new ApiError(400, tr("Нужен id предмета (op.item)"));
        double factor = 1, chance = 0;
        if (type.equals("scale")) {
            factor = dbl(op.get("factor"), tr("Множитель"));
            if (factor <= 0 || factor > 1000) throw new ApiError(400, tr("Множитель: от 0 (не вкл.) до 1000"));
        }
        if (type.equals("set") || type.equals("add")) {
            chance = dbl(op.get("chance"), tr("Шанс"));
            if (chance <= 0 || chance > 100) throw new ApiError(400, tr("Шанс: от 0 (не вкл.) до 100"));
        }
        long min = 1, max = 1;
        if (type.equals("add") || type.equals("count")) {
            min = intOf(op.get("min"), 1);
            max = intOf(op.get("max"), (int) min);
            if (min < 1 || max < min) throw new ApiError(400, tr("Количество: min ≥ 1 и max ≥ min"));
        }

        // ---- selection
        int selItem = intOf(sel.get("item"), 0);
        String q = sel.get("q") == null ? "" : String.valueOf(sel.get("q")).trim().toLowerCase();
        int lmin = intOf(sel.get("levelMin"), 0), lmax = intOf(sel.get("levelMax"), 0);
        boolean spawnedOnly = Boolean.TRUE.equals(sel.get("spawnedOnly"));
        Set<Integer> ids = new java.util.HashSet<>();
        if (sel.get("ids") instanceof List<?> l) for (Object o : l) ids.add(intOf(o, 0));
        Set<String> tset = new java.util.HashSet<>();
        if (sel.get("types") instanceof List<?> l) for (Object o : l) tset.add(String.valueOf(o).toLowerCase());
        boolean all = Boolean.TRUE.equals(sel.get("all"));
        if (selItem == 0 && q.isEmpty() && lmin == 0 && lmax == 0 && ids.isEmpty() && tset.isEmpty() && !all)
            throw new ApiError(400, tr("Не выбрано ни одного фильтра. Чтобы взять всех мобов сервера — all:true"));

        Set<Integer> withItem = null;
        if (selItem > 0) {
            withItem = new java.util.HashSet<>();
            for (Map<String, Object> s : npcs.dropSources(selItem)) withItem.add((Integer) s.get("id"));
        }
        List<Map<String, Object>> picked = new ArrayList<>();
        for (Map<String, Object> n : npcs.serverNpcs()) {
            int id = (Integer) n.get("id");
            if (withItem != null && !withItem.contains(id)) continue;
            if (!ids.isEmpty() && !ids.contains(id)) continue;
            int lv = (Integer) n.get("level");
            if (lmin > 0 && lv < lmin) continue;
            if (lmax > 0 && lv > lmax) continue;
            if (!tset.isEmpty() && !tset.contains(String.valueOf(n.get("type")).toLowerCase())) continue;
            if (!q.isEmpty() && !String.valueOf(n.get("name")).toLowerCase().contains(q) && !String.valueOf(id).equals(q)) continue;
            if (spawnedOnly && (Integer) n.get("spawns") == 0) continue;
            picked.add(n);
        }
        if (apply && picked.size() > MAX_APPLY)
            throw new ApiError(400, tr("Выбрано {0} NPC — за раз можно записать не больше {1}. Сузьте фильтр.", picked.size(), MAX_APPLY));

        // ---- compute
        List<Map<String, Object>> rows = new ArrayList<>();
        int changed = 0, skipped = 0, warnings = 0, applied = 0, failed = 0, blocked = 0;
        List<String> errors = new ArrayList<>();
        List<Object> historyIds = new ArrayList<>();
        for (Map<String, Object> n : picked) {
            int id = (Integer) n.get("id");
            Map<String, Object> cur;
            try {
                cur = editor.read(id);
            } catch (ApiError e) {
                skipped++;
                if (errors.size() < 20) errors.add(id + ": " + e.getMessage());
                continue;
            }
            @SuppressWarnings("unchecked")
            Map<String, Object> drops = deepCopy((Map<String, Object>) cur.get("drops"));
            List<String> lines = new ArrayList<>();
            List<String> warns = new ArrayList<>();
            edit(drops, type, kind, item, factor, chance, min, max, lines, warns);
            if (lines.isEmpty()) {
                skipped++;
                if (!warns.isEmpty()) blocked++;
                continue;
            }
            changed++;
            warnings += warns.size();
            if (rows.size() < rowLimit) {
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("id", id);
                r.put("name", n.get("name"));
                r.put("level", n.get("level"));
                r.put("type", n.get("type"));
                r.put("changes", lines);
                if (!warns.isEmpty()) r.put("warnings", warns);
                rows.add(r);
            }
            if (apply) {
                try {
                    Map<String, Object> u = editor.update(id, Map.of("drops", drops));
                    applied++;
                    historyIds.add(u.get("history"));
                } catch (ApiError e) {
                    failed++;
                    if (errors.size() < 20) errors.add(id + ": " + e.getMessage());
                }
            }
        }
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("matched", picked.size());
        res.put("changed", changed);
        res.put("unchanged", skipped);
        res.put("blocked", blocked);
        res.put("warnings", warnings);
        res.put("applied", apply);
        res.put("written", applied);
        res.put("failed", failed);
        res.put("rows", rows);
        res.put("rowsShown", rows.size());
        res.put("errors", errors);
        if (apply) res.put("history", historyIds);
        if (apply && applied > 0)
            res.put("next", List.of(tr("Сервер: «Применить в игре» → NPC; уже стоящие мобы обновятся после респавна"),
                    tr("Откат: раздел «Журнал», по одной записи на каждого NPC")));
        return res;
    }

    /** Applies the operation to one NPC's copied drop lists; fills human-readable lines. */
    private void edit(Map<String, Object> drops, String type, String kind, int item, double factor, double chance,
                      long min, long max, List<String> lines, List<String> warns) throws Exception {
        List<Slot> all = slots(drops);
        switch (type) {
            case "scale", "set", "count" -> {
                for (Slot s : all) {
                    if (!kindOk(kind, s)) continue;
                    int id = intOf(s.item.get("id"), 0);
                    if (item > 0 && id != item) continue;
                    String label = id + " (" + where(s) + ")";
                    if (type.equals("count")) {
                        String was = s.item.get("min") + "–" + s.item.get("max");
                        if (was.equals(min + "–" + max)) continue;
                        s.item.put("min", String.valueOf(min));
                        s.item.put("max", String.valueOf(max));
                        lines.add(tr("{0}: кол-во {1} → {2}–{3}", label, was, min, max));
                        continue;
                    }
                    double old = dbl(s.item.get("chance"), "chance");
                    double nw = type.equals("scale") ? old * factor : chance;
                    double cap = 100;
                    if (s.siblings != null) {
                        double others = 0;
                        for (Object o : s.siblings) {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> m = (Map<String, Object>) o;
                            if (m != s.item) others += dbl(m.get("chance"), "chance");
                        }
                        cap = Math.max(0, 100 - others);
                    }
                    if (nw > cap) {
                        warns.add(tr("{0}: упёрлось в потолок {1}% ({2})", id, fmt(cap), s.siblings != null ? tr("в группе сумма шансов не больше 100") : tr("максимум 100")));
                        nw = cap;
                    }
                    if (nw <= 0) {
                        warns.add(tr("{0}: шанс стал бы 0 — пропущен", id));
                        continue;
                    }
                    if (fmt(nw).equals(fmt(old))) continue;
                    s.item.put("chance", fmt(nw));
                    lines.add(tr("{0}: шанс {1}% → {2}%", label, fmt(old), fmt(nw)));
                }
            }
            case "remove" -> {
                int removed = 0;
                for (Slot s : all) {
                    if (!kindOk(kind, s) || intOf(s.item.get("id"), 0) != item) continue;
                    String w = where(s);
                    boolean ok = false;
                    if (s.siblings != null) ok = s.siblings.remove(s.item);
                    else ok = removeLoose(drops, s);
                    if (ok) {
                        removed++;
                        lines.add(tr("{0} ({1}): удалён (был {2}%)", item, w, s.item.get("chance")));
                    }
                }
                if (removed == 0) return;
            }
            case "add" -> {
                for (Slot s : all) {
                    if (kindOk(kind, s) && intOf(s.item.get("id"), 0) == item) {
                        warns.add(tr("{0}: уже есть ({1}) — не добавлен", item, where(s)));
                        return;
                    }
                }
                ItemIndex.Entry e = npcs.itemIndex().entry(item);
                if (e == null) throw new ApiError(400, tr("Предмета {0} нет в данных сервера", item));
                Map<String, Object> it = new LinkedHashMap<>();
                it.put("id", String.valueOf(item));
                it.put("min", String.valueOf(min));
                it.put("max", String.valueOf(max));
                it.put("chance", fmt(chance));
                @SuppressWarnings("unchecked")
                List<Object> target = (List<Object>) drops.get(kind.equals("spoil") ? "spoil" : "items");
                target.add(it);
                lines.add(tr("{0} ({1}): добавлен {2}–{3} шт, {4}%", item, kind.equals("spoil") ? tr("спойл") : tr("дроп"), min, max, fmt(chance)));
            }
            default -> throw new ApiError(400, tr("Операция?"));
        }
    }

    @SuppressWarnings("unchecked")
    private static boolean removeLoose(Map<String, Object> drops, Slot s) {
        return ((List<Object>) drops.get(s.spoil ? "spoil" : "items")).remove(s.item);
    }
}

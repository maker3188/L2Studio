// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.Chronicles;
import l2studio.core.Config;
import l2studio.http.WebServer.ApiError;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * Drop / spoil simulator: a line-by-line port of L2J Mobius CT2.6
 * NpcTemplate.calculateDrops / calculateGroupDrops / calculateUngroupedDrops (+ NpcData drop parsing order),
 * driven by the server's own Rates.ini, ChampionMonsters.ini and PremiumSystem.ini.
 * Not modelled: player stat bonuses (buffs/items that raise drop), seeded (manor) monsters, quest and event drops.
 */
public final class DropSim {
    private static final int ADENA = 57;

    private final Config config;
    private final NpcIndex npcs;
    private final NpcEditor npcEditor;

    public DropSim(Config config, NpcIndex npcs, NpcEditor npcEditor) {
        this.config = config;
        this.npcs = npcs;
        this.npcEditor = npcEditor;
    }

    // ------------------------------------------------------------ server config

    static Map<String, String> ini(Path p) throws Exception {
        Map<String, String> m = new HashMap<>();
        if (!Files.isRegularFile(p)) return m;
        for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            int i = t.indexOf('=');
            if (i > 0) m.put(t.substring(0, i).trim(), t.substring(i + 1).trim());
        }
        return m;
    }

    /** Values exactly as Mobius ConfigReader would produce them (floats parsed as float). */
    static final class Rates {
        double deathAmount, spoilAmount, herbAmount, raidAmount, deathChance, spoilChance, herbChance, raidChance;
        final Map<Integer, Double> amountById = new HashMap<>(), chanceById = new HashMap<>();
        int maxOccNormal, maxOccRaid, adenaMinDiff, adenaMaxDiff, itemMinDiff, itemMaxDiff;
        double adenaMinGapChance, itemMinGapChance;
        /** Chronicles up to Interlude: raid bosses lose 15% of item drop per level once the killer is 3 levels above. */
        boolean raidGap;
        /** Title of a chronicle whose drop code differs from the one ported here; empty = the same code. */
        String other = "";

        double itemGap(int levelDifference, boolean raid) {
            return raid && raidGap ? Math.max(0, Math.min(100, 100 - (15 * (-levelDifference - 2)))) : scaleToRange(levelDifference, -itemMaxDiff, -itemMinDiff, itemMinGapChance, 100d);
        }
        boolean bossDrop;
        int bossMin, bossMax;
        final List<double[]> bossList = new ArrayList<>(); // id, min, max, chance
        // champion
        boolean champEnable;
        double champChance, champAmount, champAdenaChance, champAdenaAmount;
        int champLowerChance, champHigherChance;
        final List<long[]> champItems = new ArrayList<>();
        // premium
        boolean premEnable;
        double premDropChance, premDropAmount, premSpoilChance, premSpoilAmount;
        final Map<Integer, Double> premChanceById = new HashMap<>(), premAmountById = new HashMap<>();
    }

    private static double f(Map<String, String> m, String k, double def) {
        String v = m.get(k);
        if (v == null || v.isEmpty()) return def;
        try {
            return Float.parseFloat(v);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static double d(Map<String, String> m, String k, double def) {
        String v = m.get(k);
        if (v == null || v.isEmpty()) return def;
        try {
            return Double.parseDouble(v);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static int i(Map<String, String> m, String k, int def) {
        String v = m.get(k);
        if (v == null || v.isEmpty()) return def;
        try {
            return Integer.parseInt(v);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static boolean b(Map<String, String> m, String k, boolean def) {
        String v = m.get(k);
        return v == null || v.isEmpty() ? def : Boolean.parseBoolean(v);
    }

    private static void byId(String v, Map<Integer, Double> out) {
        if (v == null || v.isEmpty()) return;
        for (String item : v.split(";")) {
            String[] s = item.split(",");
            if (s.length != 2) continue;
            try {
                out.put(Integer.parseInt(s[0].trim()), (double) Float.parseFloat(s[1].trim()));
            } catch (NumberFormatException ignored) {
                // Mobius logs and skips
            }
        }
    }

    Rates rates() throws Exception {
        Path cfg = config.serverDir().resolve("game").resolve("config");
        Map<String, String> r = ini(cfg.resolve("Rates.ini"));
        Rates x = new Rates();
        Chronicles.Chronicle known = Chronicles.of(config.serverDir());
        if (known != null) {
            x.raidGap = List.of("C1_HarbingersOfWar", "C4_ScionsOfDestiny", "C5_OathOfBlood", "CT_0_Interlude").contains(known.id());
            if (!x.raidGap && !List.of("CT_2.4_Epilogue", "CT_2.6_HighFive").contains(known.id())) x.other = known.title();
        }
        x.deathAmount = f(r, "DeathDropAmountMultiplier", 1);
        x.spoilAmount = f(r, "SpoilDropAmountMultiplier", 1);
        x.herbAmount = f(r, "HerbDropAmountMultiplier", 1);
        x.raidAmount = f(r, "RaidDropAmountMultiplier", 1);
        x.deathChance = f(r, "DeathDropChanceMultiplier", 1);
        x.spoilChance = f(r, "SpoilDropChanceMultiplier", 1);
        x.herbChance = f(r, "HerbDropChanceMultiplier", 1);
        x.raidChance = f(r, "RaidDropChanceMultiplier", 1);
        byId(r.get("DropAmountMultiplierByItemId"), x.amountById);
        byId(r.get("DropChanceMultiplierByItemId"), x.chanceById);
        x.maxOccNormal = i(r, "DropMaxOccurrencesNormal", 2);
        x.maxOccRaid = i(r, "DropMaxOccurrencesRaidboss", 7);
        x.adenaMinDiff = i(r, "DropAdenaMinLevelDifference", 8);
        x.adenaMaxDiff = i(r, "DropAdenaMaxLevelDifference", 15);
        x.adenaMinGapChance = d(r, "DropAdenaMinLevelGapChance", 10);
        x.itemMinDiff = i(r, "DropItemMinLevelDifference", 5);
        x.itemMaxDiff = i(r, "DropItemMaxLevelDifference", 10);
        x.itemMinGapChance = d(r, "DropItemMinLevelGapChance", 10);
        x.bossDrop = b(r, "BossDropEnable", false);
        x.bossMin = i(r, "BossDropMinLevel", 40);
        x.bossMax = i(r, "BossDropMaxLevel", 999);
        for (String s : r.getOrDefault("BossDropList", "").trim().split(";")) {
            if (s.isEmpty()) continue;
            String[] p = s.split(",");
            try {
                x.bossList.add(new double[]{Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]), Double.parseDouble(p[3])});
            } catch (RuntimeException ignored) {
                // a broken entry would stop the server; here it is just skipped
            }
        }
        Map<String, String> c = ini(cfg.resolve("Custom").resolve("ChampionMonsters.ini"));
        x.champEnable = b(c, "ChampionEnable", false);
        x.champChance = f(c, "ChampionRewardsChance", 8);
        x.champAmount = f(c, "ChampionRewardsAmount", 1);
        x.champAdenaChance = f(c, "ChampionAdenasRewardsChance", 1);
        x.champAdenaAmount = f(c, "ChampionAdenasRewardsAmount", 1);
        x.champLowerChance = i(c, "ChampionRewardLowerLvlItemChance", 0);
        x.champHigherChance = i(c, "ChampionRewardHigherLvlItemChance", 0);
        for (String s : c.getOrDefault("ChampionRewardItems", "4356,10").split(";")) {
            if (s.isEmpty()) continue;
            String[] p = s.split(",");
            if (p.length < 2) continue;
            try {
                x.champItems.add(new long[]{Integer.parseInt(p[0].trim()), Long.parseLong(p[1].trim())});
            } catch (NumberFormatException ignored) {
                // skipped like a warning in Mobius
            }
        }
        Map<String, String> pr = ini(cfg.resolve("Custom").resolve("PremiumSystem.ini"));
        x.premEnable = b(pr, "EnablePremiumSystem", false);
        x.premDropChance = f(pr, "PremiumRateDropChance", 2);
        x.premDropAmount = f(pr, "PremiumRateDropAmount", 1);
        x.premSpoilChance = f(pr, "PremiumRateSpoilChance", 2);
        x.premSpoilAmount = f(pr, "PremiumRateSpoilAmount", 1);
        byId(pr.get("PremiumRateDropChanceByItemId"), x.premChanceById);
        byId(pr.get("PremiumRateDropAmountByItemId"), x.premAmountById);
        return x;
    }

    // ------------------------------------------------------------ model

    record Drop(int id, long min, long max, double chance, boolean herb) {
    }

    record Group(double chance, List<Drop> items) {
    }

    /** Victim / killer state of one simulation. */
    record Ctx(int victimLevel, int killerLevel, boolean raid, boolean champion, boolean premium) {
    }

    static double scaleToRange(double value, double sMin, double sMax, double tMin, double tMax) {
        double c = Math.max(sMin, Math.min(sMax, value));
        return (((c - sMin) * (tMax - tMin)) / (sMax - sMin)) + tMin;
    }

    /** Rnd.get(long origin, long bound): inclusive upper bound. */
    static long rndGet(SplittableRandom rnd, long origin, long bound) {
        return origin >= bound ? origin : rnd.nextLong(origin, bound == Long.MAX_VALUE ? bound : bound + 1);
    }

    private static double dropRateChance(Rates r, Ctx c, Drop d) {
        double rateChance = 1;
        Double byId = r.chanceById.get(d.id);
        if (byId != null) {
            rateChance *= byId;
            if (c.champion && d.id == ADENA) rateChance *= r.champAdenaChance;
            if (d.id == ADENA && rateChance > 100) rateChance = 100;
        } else if (d.herb) {
            rateChance *= r.herbChance;
        } else if (c.raid) {
            rateChance *= r.raidChance;
        } else {
            rateChance *= r.deathChance * (c.champion ? r.champChance : 1);
        }
        if (r.premEnable && c.premium) {
            Double p = r.premChanceById.get(d.id);
            if (p != null) rateChance *= p;
            else if (!d.herb && !c.raid) rateChance *= r.premDropChance;
        }
        return rateChance; // * player bonus drop rate (= 1, not modelled)
    }

    private static double dropRateAmount(Rates r, Ctx c, Drop d) {
        double rateAmount = 1;
        Double byId = r.amountById.get(d.id);
        if (byId != null) {
            rateAmount *= byId;
            if (c.champion && d.id == ADENA) rateAmount *= r.champAdenaAmount;
        } else if (d.herb) {
            rateAmount *= r.herbAmount;
        } else if (c.raid) {
            rateAmount *= r.raidAmount;
        } else {
            rateAmount *= r.deathAmount * (c.champion ? r.champAmount : 1);
        }
        if (r.premEnable && c.premium) {
            Double p = r.premAmountById.get(d.id);
            if (p != null) rateAmount *= p;
            else if (!d.herb && !c.raid) rateAmount *= r.premDropAmount;
        }
        return rateAmount;
    }

    private static void championExtra(Rates r, Ctx c, SplittableRandom rnd, List<long[]> out) {
        if (c.champion && rnd.nextInt(100) < (c.victimLevel < c.killerLevel ? r.champLowerChance : r.champHigherChance)) {
            out.addAll(r.champItems);
        }
    }

    static List<long[]> groupDrops(Rates r, Ctx c, List<Group> groups, SplittableRandom rnd) {
        int levelDifference = c.victimLevel - c.killerLevel;
        double gapAdena = scaleToRange(levelDifference, -r.adenaMaxDiff, -r.adenaMinDiff, r.adenaMinGapChance, 100d);
        double gapItem = r.itemGap(levelDifference, c.raid);
        List<long[]> calculated = null;
        int counter = c.raid ? r.maxOccRaid : r.maxOccNormal;
        if (counter > 0) {
            List<long[]> random = null;
            long[] cached = null;
            double totalChance;
            for (Group g : groups) {
                totalChance = 0;
                for (Drop d : g.items) {
                    double rateChance = dropRateChance(r, c, d);
                    if (rateChance == 1) totalChance += d.chance;
                    else totalChance = d.chance;
                    double groupItemChance = totalChance * (g.chance / 100) * rateChance;
                    if (counter == 0 && groupItemChance < 100 && random != null && calculated != null) {
                        if (rateChance == 1 && !random.isEmpty()) {
                            cached = random.remove(0);
                            calculated.remove(cached);
                        }
                        counter = 1;
                    }
                    if (rnd.nextDouble() * 100 > (d.id == ADENA ? gapAdena : gapItem)) continue;
                    long[] drop = null;
                    if (rnd.nextDouble() * 100 < groupItemChance) {
                        drop = new long[]{d.id, (long) (rndGet(rnd, d.min, d.max) * dropRateAmount(r, c, d))};
                    }
                    if (drop == null) continue;
                    if (random == null) random = new ArrayList<>();
                    if (calculated == null) calculated = new ArrayList<>();
                    Double itemChance = r.chanceById.get(d.id);
                    if (itemChance != null) {
                        if (groupItemChance * itemChance < 100) {
                            counter--;
                            if (rateChance == 1) random.add(drop);
                        }
                    } else if (groupItemChance < 100) {
                        counter--;
                        if (rateChance == 1) random.add(drop);
                    }
                    calculated.add(drop);
                    if (rateChance == 1) break;
                }
            }
            if (counter > 0 && cached != null && calculated != null) calculated.add(cached);
        }
        if (c.champion) {
            List<long[]> extra = new ArrayList<>();
            championExtra(r, c, rnd, extra);
            if (!extra.isEmpty()) {
                if (calculated == null) calculated = new ArrayList<>();
                calculated.addAll(extra);
            }
        }
        return calculated;
    }

    static List<long[]> ungroupedDrops(Rates r, Ctx c, List<Drop> list, boolean spoil, SplittableRandom rnd) {
        int levelDifference = c.victimLevel - c.killerLevel;
        double gapAdena = scaleToRange(levelDifference, -r.adenaMaxDiff, -r.adenaMinDiff, r.adenaMinGapChance, 100d);
        double gapItem = r.itemGap(levelDifference, c.raid);
        int counter = c.raid ? r.maxOccRaid : r.maxOccNormal;
        List<long[]> calculated = null, random = null;
        long[] cached = null;
        if (counter > 0) {
            for (Drop d : list) {
                if (counter == 0 && d.chance < 100 && random != null && calculated != null) {
                    cached = random.remove(0);
                    calculated.remove(cached);
                    counter = 1;
                }
                if (rnd.nextDouble() * 100 > (d.id == ADENA ? gapAdena : gapItem)) continue;
                long[] drop = null;
                if (spoil) {
                    double rateChance = r.spoilChance * (r.premEnable && c.premium ? r.premSpoilChance : 1);
                    if (rnd.nextDouble() * 100 < d.chance * rateChance) {
                        double rateAmount = r.spoilAmount * (r.premEnable && c.premium ? r.premSpoilAmount : 1);
                        drop = new long[]{d.id, (long) (rndGet(rnd, d.min, d.max) * rateAmount)};
                    }
                } else {
                    double rateChance = dropRateChance(r, c, d);
                    if (rnd.nextDouble() * 100 < d.chance * rateChance) {
                        drop = new long[]{d.id, (long) (rndGet(rnd, d.min, d.max) * dropRateAmount(r, c, d))};
                    }
                }
                if (drop == null) continue;
                if (random == null) random = new ArrayList<>();
                if (calculated == null) calculated = new ArrayList<>();
                Double itemChance = r.chanceById.get(d.id);
                if (itemChance != null) {
                    if (d.chance * itemChance < 100) {
                        counter--;
                        random.add(drop);
                    }
                } else if (d.chance < 100) {
                    counter--;
                    random.add(drop);
                }
                calculated.add(drop);
            }
        }
        if (counter > 0 && cached != null && calculated != null) calculated.add(cached);
        if (c.champion) {
            List<long[]> extra = new ArrayList<>();
            championExtra(r, c, rnd, extra);
            if (!extra.isEmpty()) {
                if (calculated == null) calculated = new ArrayList<>();
                calculated.addAll(extra);
            }
        }
        return calculated;
    }

    // ------------------------------------------------------------ run

    private static long lng(Object o) {
        try {
            return Long.parseLong(String.valueOf(o).trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(tr("Не число в дропе: «{0}»", o));
        }
    }

    private static double dbl(Object o) {
        try {
            return Double.parseDouble(String.valueOf(o).trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(tr("Не число в дропе: «{0}»", o));
        }
    }

    /**
     * body: { npcId, playerLevel?, kills?, champion?, premium?, spoil?, seed?, drops? (override: the editor's unsaved drop lists) }
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> run(Map<String, Object> body) throws Exception {
        int npcId = (int) num(body.get("npcId"), -1);
        String[] lt = npcs.levelType(npcId);
        if (lt == null) throw new ApiError(404, tr("NPC {0} нет на сервере", npcId));
        int victimLevel = lt[0] == null || lt[0].isEmpty() ? 1 : Integer.parseInt(lt[0].trim());
        int playerLevel = (int) num(body.get("playerLevel"), victimLevel);
        int kills = (int) Math.max(1, Math.min(1_000_000, num(body.get("kills"), 1000)));
        boolean raid = "RaidBoss".equals(lt[1]) || "GrandBoss".equals(lt[1]);
        Rates r = rates();
        boolean champion = Boolean.TRUE.equals(body.get("champion"));
        boolean premium = Boolean.TRUE.equals(body.get("premium"));
        boolean spoil = Boolean.TRUE.equals(body.get("spoil"));
        Ctx ctx = new Ctx(victimLevel, playerLevel, raid, champion, premium);

        Map<String, Object> dl = body.get("drops") instanceof Map<?, ?> m ? (Map<String, Object>) m
                : (Map<String, Object>) npcEditor.read(npcId).get("drops");
        // items that the server would skip ("Could not find drop with id")
        Set<Integer> ids = new HashSet<>();
        List<Object> all = new ArrayList<>();
        for (Object g : (List<?>) dl.getOrDefault("groups", List.of())) all.addAll((List<?>) ((Map<?, ?>) g).get("items"));
        all.addAll((List<?>) dl.getOrDefault("items", List.of()));
        all.addAll((List<?>) dl.getOrDefault("spoil", List.of()));
        for (Object o : all) ids.add((int) lng(((Map<?, ?>) o).get("id")));
        for (double[] bd : r.bossList) ids.add((int) bd[0]);
        Map<Integer, Boolean> srv = npcs.itemIndex().serverItems(ids);
        List<String> skipped = new ArrayList<>();

        List<Group> groups = new ArrayList<>();
        for (Object go : (List<?>) dl.getOrDefault("groups", List.of())) {
            Map<?, ?> g = (Map<?, ?>) go;
            List<Drop> items = new ArrayList<>();
            for (Object o : (List<?>) g.get("items")) {
                Drop d = drop(o, srv, skipped);
                if (d != null) items.add(d);
            }
            items.sort((a, b2) -> Double.compare(a.chance, b2.chance)); // DropGroupHolder.sortByChance: low → high
            groups.add(new Group(dbl(g.get("chance")), items));
        }
        List<Drop> death = new ArrayList<>(), spoilList = new ArrayList<>();
        for (Object o : (List<?>) dl.getOrDefault("items", List.of())) {
            Drop d = drop(o, srv, skipped);
            if (d != null) death.add(d);
        }
        if (r.bossDrop && "RaidBoss".equals(lt[1]) && victimLevel >= r.bossMin && victimLevel <= r.bossMax) {
            for (double[] bd : r.bossList) death.add(new Drop((int) bd[0], (long) bd[1], (long) bd[2], bd[3], Boolean.TRUE.equals(srv.get((int) bd[0]))));
        }
        for (Object o : (List<?>) dl.getOrDefault("spoil", List.of())) {
            Drop d = drop(o, srv, skipped);
            if (d != null) spoilList.add(d);
        }
        death.sort((a, b2) -> Double.compare(b2.chance, a.chance)); // NpcData: high → low
        spoilList.sort((a, b2) -> Double.compare(b2.chance, a.chance));

        SplittableRandom rnd = body.get("seed") != null ? new SplittableRandom(num(body.get("seed"), 1)) : new SplittableRandom();
        Map<String, long[]> stat = new LinkedHashMap<>(); // key kind:id -> {kills with it, total, min, max}
        long emptyKills = 0;
        int maxItems = 0;
        for (int k = 0; k < kills; k++) {
            boolean any = false;
            List<long[]> got = new ArrayList<>();
            if (!groups.isEmpty()) {
                List<long[]> g = groupDrops(r, ctx, groups, rnd);
                if (g != null) got.addAll(g);
            }
            if (!death.isEmpty()) {
                List<long[]> u = ungroupedDrops(r, ctx, death, false, rnd);
                if (u != null) got.addAll(u);
            }
            maxItems = Math.max(maxItems, (int) got.stream().mapToLong(g -> g[0]).distinct().count());
            any |= add(stat, "drop", got);
            if (spoil && !spoilList.isEmpty()) {
                List<long[]> s = ungroupedDrops(r, ctx, spoilList, true, rnd);
                if (s != null) any |= add(stat, "spoil", s);
            }
            if (!any) emptyKills++;
        }

        List<Integer> outIds = new ArrayList<>();
        for (String key : stat.keySet()) outIds.add(Integer.parseInt(key.substring(key.indexOf(':') + 1)));
        Map<Integer, String[]> names = npcs.itemIndex().nameIcons(outIds);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<String, long[]> e : stat.entrySet()) {
            int id = Integer.parseInt(e.getKey().substring(e.getKey().indexOf(':') + 1));
            long[] v = e.getValue();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("kind", e.getKey().substring(0, e.getKey().indexOf(':')));
            row.put("id", id);
            String[] ni = names.get(id);
            row.put("name", ni == null ? "" : ni[0]);
            row.put("icon", ni == null ? null : ni[1]);
            row.put("times", v[0]);
            row.put("perKill", (double) v[0] / kills);
            row.put("total", v[1]);
            row.put("avgPerKill", (double) v[1] / kills);
            row.put("min", v[2]);
            row.put("max", v[3]);
            rows.add(row);
        }
        rows.sort((a, b2) -> Double.compare((Double) b2.get("perKill"), (Double) a.get("perKill")));

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("npcId", npcId);
        res.put("npcName", lt[2]);
        res.put("npcLevel", victimLevel);
        res.put("npcType", lt[1]);
        res.put("raid", raid);
        res.put("playerLevel", playerLevel);
        res.put("kills", kills);
        res.put("emptyKills", emptyKills);
        res.put("maxItemsPerKill", maxItems);
        res.put("rows", rows);
        res.put("skipped", skipped);
        res.put("notes", notes(r, ctx, champion, premium));
        return res;
    }

    /**
     * «Where to farm an item»: every NPC that drops it, ranked by the real chance per kill at the server's rates.
     * The nominal chance only picks candidates; the top ones are simulated with the full formula.
     * body: { itemId, playerLevel? (default: same as the mob), spoil? (default true), kills? (default 20000), limit? (default 60) }
     */
    public Map<String, Object> where(Map<String, Object> body) throws Exception {
        int itemId = (int) num(body.get("itemId"), -1);
        if (itemId <= 0) throw new ApiError(400, tr("Нужен itemId"));
        int kills = (int) Math.max(1000, Math.min(200_000, num(body.get("kills"), 20000)));
        int limit = (int) Math.max(1, Math.min(300, num(body.get("limit"), 60)));
        boolean spoil = !Boolean.FALSE.equals(body.get("spoil"));
        long need = Math.max(1, Math.min(1_000_000, num(body.get("need"), 1)));
        List<Map<String, Object>> cand = npcs.dropSources(itemId);
        cand.removeIf(c -> "spoil".equals(c.get("kind")) && !spoil);
        cand.sort((a, b) -> Double.compare((double) b.get("expected"), (double) a.get("expected"))); // pieces per kill: for adena the amount matters more than the chance
        int total = cand.size();
        List<Map<String, Object>> rows = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        for (Map<String, Object> c : cand) {
            if (rows.size() >= limit) break;
            int id = (int) c.get("id");
            String kind = (String) c.get("kind");
            if (!seen.add(id * 2 + ("spoil".equals(kind) ? 1 : 0))) continue; // same NPC listing the item twice: one row
            Map<String, Object> req = new HashMap<>();
            req.put("npcId", id);
            req.put("kills", kills);
            req.put("spoil", spoil);
            req.put("seed", 1);
            if (body.get("playerLevel") != null) req.put("playerLevel", body.get("playerLevel"));
            Map<String, Object> r = run(req);
            for (Object ro : (List<?>) r.get("rows")) {
                Map<?, ?> row = (Map<?, ?>) ro;
                if (((Number) row.get("id")).intValue() != itemId || !kind.equals(row.get("kind"))) continue;
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("npcId", id);
                o.put("name", c.get("name"));
                o.put("level", c.get("level"));
                o.put("type", c.get("type"));
                o.put("kind", kind);
                o.put("spawns", c.get("spawns"));
                o.put("nominal", c.get("chance"));
                o.put("perKill", row.get("perKill"));
                o.put("avgPerKill", row.get("avgPerKill"));
                o.put("min", row.get("min"));
                o.put("max", row.get("max"));
                double pk = ((Number) row.get("perKill")).doubleValue(), avg = ((Number) row.get("avgPerKill")).doubleValue();
                double perHit = pk > 0 ? avg / pk : 0;
                o.put("kills50", killsFor(pk, perHit, need, 0.5));
                o.put("kills90", killsFor(pk, perHit, need, 0.9));
                o.put("kills99", killsFor(pk, perHit, need, 0.99));
                rows.add(o);
            }
        }
        rows.sort((a, b) -> Double.compare((double) b.get("avgPerKill"), (double) a.get("avgPerKill")));
        Map<String, Object> res = new LinkedHashMap<>();
        String[] ni = npcs.itemIndex().nameIcon(itemId);
        res.put("itemId", itemId);
        res.put("itemName", ni == null ? null : ni[0]);
        res.put("icon", ni == null ? null : ni[1]);
        res.put("sources", total);
        res.put("shown", rows.size());
        res.put("kills", kills);
        res.put("need", need);
        res.put("rows", rows);
        return res;
    }

    /**
     * How many kills until at least {@code need} items with probability {@code q}.
     * A kill gives the item with probability {@code p} and {@code perHit} pieces on average, so we need
     * m = ceil(need / perHit) successful kills; answer = the smallest k with P(Binomial(k, p) >= m) >= q.
     * Exact for small m, normal approximation (with continuity correction) for large m. -1 = never.
     */
    public static long killsFor(double p, double perHit, long need, double q) {
        if (!(p > 0) || !(perHit > 0)) return -1;
        long m = Math.max(1, (long) Math.ceil(need / perHit - 1e-9));
        if (p >= 1) return m;
        long lo = m, hi = Math.max(m, 1);
        while (!enough(hi, p, m, q)) {
            hi *= 2;
            if (hi > 4_000_000_000_000L) return -1;
        }
        while (lo < hi) {
            long mid = (lo + hi) >>> 1;
            if (enough(mid, p, m, q)) hi = mid;
            else lo = mid + 1;
        }
        return lo;
    }

    private static boolean enough(long k, double p, long m, double q) {
        if (k < m) return false;
        if (m <= 60) { // exact: 1 - P(X < m)
            double lq = Math.log1p(-p), lp = Math.log(p), below = 0, lc = 0;
            for (long i = 0; i < m; i++) {
                below += Math.exp(lc + i * lp + (k - i) * lq);
                lc += Math.log((double) (k - i) / (i + 1));
            }
            return 1 - below >= q - 1e-12;
        }
        double z = q <= 0.5 ? 0 : q <= 0.9 ? 1.2816 : 2.3263;
        double mean = k * p, sd = Math.sqrt(k * p * (1 - p));
        return mean - z * sd >= m - 0.5;
    }

    private static long num(Object o, long def) {
        if (o == null) return def;
        try {
            return (long) Double.parseDouble(String.valueOf(o).trim());
        } catch (NumberFormatException e) {
            throw new ApiError(400, tr("Ожидается число: {0}", o));
        }
    }

    private static Drop drop(Object o, Map<Integer, Boolean> srv, List<String> skipped) {
        Map<?, ?> m = (Map<?, ?>) o;
        int id = (int) lng(m.get("id"));
        if (!srv.containsKey(id)) {
            skipped.add(String.valueOf(id));
            return null;
        }
        return new Drop(id, lng(m.get("min")), lng(m.get("max")), dbl(m.get("chance")), srv.get(id));
    }

    private static boolean add(Map<String, long[]> stat, String kind, List<long[]> got) {
        Map<Integer, Long> perKill = new LinkedHashMap<>();
        for (long[] g : got) perKill.merge((int) g[0], g[1], Long::sum);
        for (Map.Entry<Integer, Long> e : perKill.entrySet()) {
            long[] v = stat.computeIfAbsent(kind + ":" + e.getKey(), k -> new long[]{0, 0, Long.MAX_VALUE, 0});
            v[0]++;
            v[1] += e.getValue();
            v[2] = Math.min(v[2], e.getValue());
            v[3] = Math.max(v[3], e.getValue());
        }
        return !perKill.isEmpty();
    }

    private static List<String> notes(Rates r, Ctx c, boolean champion, boolean premium) {
        List<String> n = new ArrayList<>();
        if (!r.other.isEmpty()) n.add(tr("Расчёт сделан по коду хроник до High Five. На сервере {0} дроп считается немного иначе: числа приблизительные", r.other));
        int diff = c.victimLevel - c.killerLevel;
        double gapItem = r.itemGap(diff, c.raid);
        double gapAdena = scaleToRange(diff, -r.adenaMaxDiff, -r.adenaMinDiff, r.adenaMinGapChance, 100d);
        if (gapItem < 100 || gapAdena < 100)
            n.add(String.format(tr("Игрок выше моба на %d ур.: предметы падают с вероятностью %.0f%% от обычной, адена — %.0f%%"), -diff, gapItem, gapAdena));
        int lim = c.raid ? r.maxOccRaid : r.maxOccNormal;
        if (r.deathChance != 1 || (c.raid && r.raidChance != 1))
            n.add(tr("Лимит выпадений DropMaxOccurrences{0} = {1} на деле НЕ работает: при рейте шанса ≠ 1 Mobius сбрасывает счётчик, и с моба может упасть больше предметов. Так ведёт себя сервер — симулятор повторяет его", c.raid ? "Raidboss" : "Normal", lim));
        else
            n.add(tr("Лимит выпадений за убийство: {0}{1} (предметы со 100% шансом не считаются)", lim, c.raid ? tr(" (рейд)") : ""));
        n.add(String.format(tr("Рейты: дроп ×%s, спойл ×%s, рейд ×%s, травы ×%s; количество: дроп ×%s, спойл ×%s"), fmt(r.deathChance), fmt(r.spoilChance),
                fmt(r.raidChance), fmt(r.herbChance), fmt(r.deathAmount), fmt(r.spoilAmount)));
        if (!r.chanceById.isEmpty() || !r.amountById.isEmpty())
            n.add(tr("Особые множители по предметам (ByItemId) из Rates.ini учтены — напр. адена: шанс ×{0}, количество ×{1}", fmt(r.chanceById.getOrDefault(ADENA, 0d)), fmt(r.amountById.getOrDefault(ADENA, 0d))));
        if (champion && !r.champEnable) n.add(tr("Чемпионы на сервере ВЫКЛЮЧЕНЫ (ChampionEnable = False) — расчёт «как если бы» моб был чемпионом"));
        if (premium && !r.premEnable) n.add(tr("Премиум на сервере ВЫКЛЮЧЕН (EnablePremiumSystem = False) — премиум-множители не применяются"));
        n.add(tr("Не учтено: бонусы игрока к дропу (баффы, предметы), посев (манор), квестовые и ивентовые дропы"));
        return n;
    }

    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.valueOf(v);
    }
}

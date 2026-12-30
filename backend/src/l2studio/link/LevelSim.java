// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.Config;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Levelling simulator: for every player level, which mobs give the most experience per kill at the server's
 * rates (Rates.ini RateXp or DynamicExpRates.xml), how many kills one level costs, and where the curve has holes or cliffs.
 * Formula = Attackable.calculateExpAndSp of Mobius (level gap window, the extra penalty for level 85 characters).
 */
public final class LevelSim {

    private static final double[] PENALTY_85 = {1, 1, 1, 0.97, 0.67, 0.42, 0.25, 0.15, 0.09, 0.05, 0.03}; // by -levelDiff 0..10

    private final Config config;
    private final NpcIndex npcs;
    private final ConfigStudio cfgs;
    private final DropSim drops;

    public LevelSim(Config config, NpcIndex npcs, ConfigStudio cfgs, DropSim drops) {
        this.config = config;
        this.npcs = npcs;
        this.cfgs = cfgs;
        this.drops = drops;
    }

    private static double num(Object o, double def) {
        if (o == null) return def;
        try {
            return Double.parseDouble(String.valueOf(o).trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    /** body: { above? (default 2: mob may be this many levels above the player), below? (default 5), minSpawns? (default 5: only mobs that stand in at least 5 places, so one-off outliers do not skew the curve) } */
    public Map<String, Object> run(Map<String, Object> body) throws Exception {
        int above = (int) num(body.get("above"), 2), below = (int) num(body.get("below"), 5), minSpawns = (int) num(body.get("minSpawns"), 5);
        Path cfgDir = config.serverDir().resolve("game").resolve("config");

        double rateXp = 1, maxDiff = 11;
        for (Object eo : (List<?>) cfgs.read("game/Rates.ini").get("entries")) {
            Map<?, ?> e = (Map<?, ?>) eo;
            String k = String.valueOf(e.get("key"));
            if (k.equals("RateXp")) rateXp = num(e.get("value"), 1);
            if (k.equals("MonsterExpMaxLevelDifference")) maxDiff = num(e.get("value"), 11);
        }
        double[] dyn = new double[120];
        java.util.Arrays.fill(dyn, 1);
        boolean dynamic = false;
        Path dx = cfgDir.resolve("DynamicExpRates.xml");
        if (Files.isRegularFile(dx)) {
            Matcher m = Pattern.compile("<dynamic\\s+level=\"(\\d+)\"\\s+exp=\"([0-9.]+)\"").matcher(Files.readString(dx, StandardCharsets.UTF_8));
            while (m.find()) {
                int lv = Integer.parseInt(m.group(1));
                double v = Double.parseDouble(m.group(2));
                if (lv < dyn.length && v != 1) {
                    dyn[lv] = v;
                    dynamic = true; // Mobius: enabled only when at least one level differs from 1
                }
            }
        }

        // experience table: exp needed to reach each level
        Path ex = config.serverDir().resolve("game").resolve("data").resolve("stats").resolve("players").resolve("experience.xml");
        long[] need = new long[130];
        int maxLevel = 85;
        String xt = Files.readString(ex, StandardCharsets.UTF_8);
        Matcher mm = Pattern.compile("maxLevel=\"(\\d+)\"").matcher(xt);
        if (mm.find()) maxLevel = Integer.parseInt(mm.group(1));
        Matcher em = Pattern.compile("<experience\\s+level=\"(\\d+)\"\\s+tolevel=\"(\\d+)\"").matcher(xt);
        while (em.find()) {
            int lv = Integer.parseInt(em.group(1));
            if (lv < need.length) need[lv] = Long.parseLong(em.group(2));
        }

        List<Map<String, Object>> mobs = new ArrayList<>();
        for (Map<String, Object> m : npcs.monsters()) if ((double) m.get("exp") > 0 && (int) m.get("spawns") >= minSpawns) mobs.add(m);

        List<Map<String, Object>> rows = new ArrayList<>();
        List<Map<String, Object>> checks = new ArrayList<>();
        double totalKills = 0, totalAdena = 0;
        boolean withAdena = !Boolean.FALSE.equals(body.get("adena"));
        double prevKills = 0;
        int holes = 0;
        for (int lv = 1; lv < maxLevel; lv++) {
            double toNext = need[lv + 1] - need[lv];
            double rate = dynamic ? dyn[lv] : rateXp;
            List<double[]> cand = new ArrayList<>(); // exp per kill, index
            for (int i = 0; i < mobs.size(); i++) {
                Map<String, Object> m = mobs.get(i);
                int ml = (int) m.get("level");
                int diff = lv - ml;
                if (diff >= maxDiff || diff <= -maxDiff) continue; // server gives no exp outside the window
                if (ml > lv + above || ml < lv - below) continue;
                double xp = Math.floor((double) m.get("exp") * rate);
                if (lv > 84 && diff <= -3 && diff >= -10) xp *= PENALTY_85[-diff];
                if (xp > 0) cand.add(new double[]{xp, i});
            }
            cand.sort(Comparator.comparingDouble((double[] a) -> -a[0]));
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("level", lv);
            row.put("toNext", toNext);
            if (cand.isEmpty()) {
                row.put("best", null);
                holes++;
                if (holes <= 6) checks.add(chk("error", tr("Уровень {0}: нет ни одного моба в spawns/ с опытом в окне уровней ({1}…{2}) — игроку здесь негде качаться", lv, lv - below, lv + above)));
                rows.add(row);
                continue;
            }
            List<Map<String, Object>> alts = new ArrayList<>();
            for (int k = 0; k < Math.min(3, cand.size()); k++) {
                Map<String, Object> m = mobs.get((int) cand.get(k)[1]);
                Map<String, Object> a = new LinkedHashMap<>();
                a.put("id", m.get("id"));
                a.put("name", m.get("name"));
                a.put("level", m.get("level"));
                a.put("spawns", m.get("spawns"));
                a.put("hp", m.get("hp"));
                a.put("expPerKill", cand.get(k)[0]);
                a.put("kills", Math.ceil(toNext / cand.get(k)[0]));
                alts.add(a);
            }
            double kills = Math.ceil(toNext / cand.get(0)[0]);
            if (withAdena && drops != null) {
                try {
                    Map<String, Object> req = new java.util.HashMap<>();
                    req.put("npcId", alts.get(0).get("id"));
                    req.put("kills", 2000);
                    req.put("playerLevel", lv);
                    req.put("spoil", false);
                    req.put("seed", 1);
                    double adena = 0;
                    for (Object ro : (List<?>) drops.run(req).get("rows")) {
                        Map<?, ?> r = (Map<?, ?>) ro;
                        if (((Number) r.get("id")).intValue() == 57 && "drop".equals(r.get("kind"))) adena += ((Number) r.get("avgPerKill")).doubleValue();
                    }
                    alts.get(0).put("adenaPerKill", adena);
                    totalAdena += adena * kills;
                } catch (Exception ignored) {
                    // a broken drop list of one mob must not kill the whole curve
                }
            }
            row.put("best", alts.get(0));
            row.put("alts", alts);
            row.put("kills", kills);
            totalKills += kills;
            if (prevKills >= 200 && kills > prevKills * 3 && kills > 1500)
                checks.add(chk("warn", tr("Уровень {0}: резкая ступень — нужно {1} убийств против {2} на предыдущем (×{3})", lv, (long) kills, (long) prevKills, Math.round(kills / prevKills * 10) / 10.0)));
            prevKills = kills;
            rows.add(row);
        }
        if (holes > 6) checks.add(chk("error", tr("…и ещё {0} уровней без подходящих мобов", holes - 6)));
        if (dynamic) checks.add(chk("info", tr("Включены динамические рейты опыта (DynamicExpRates.xml): RateXp из Rates.ini игнорируется")));
        else if (rateXp < 1) checks.add(chk("warn", tr("RateXp = {0} < 1 — опыт урезан", rateXp)));
        checks.add(chk("info", tr("Учтены мобы, стоящие в spawns/ не менее {0} раз. Опыт моба × рейт; вне окна ±{1} уровней опыта нет. На 85 уровне действует штраф за мобов ниже. Бонусы игрока (баффы, премиум, свиток опыта), пати и овер-хит не учтены.", minSpawns, (int) maxDiff)));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rateXp", rateXp);
        out.put("dynamic", dynamic);
        out.put("maxLevel", maxLevel);
        out.put("above", above);
        out.put("below", below);
        out.put("mobs", mobs.size());
        out.put("totalKills", totalKills);
        out.put("totalAdena", totalAdena);
        out.put("rows", rows);
        out.put("checks", checks);
        return out;
    }

    private static Map<String, Object> chk(String sev, String text) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sev", sev);
        m.put("text", text);
        return m;
    }
}

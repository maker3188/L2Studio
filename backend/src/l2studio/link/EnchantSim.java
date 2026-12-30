// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.Config;
import l2studio.http.WebServer.ApiError;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Enchant simulator: reads the success chances per current enchant level from EnchantItemGroups.xml and the scroll limits from
 * EnchantItemData.xml, then computes exactly (Markov chain) and by simulation how many scrolls and items a +N costs.
 * Modes: normal (a failure destroys the item), blessed (a failure drops it to +0, item kept), crystal (a failure changes nothing).
 */
public final class EnchantSim {

    private final Config config;

    public EnchantSim(Config config) {
        this.config = config;
    }

    private Path data() {
        return config.serverDir().resolve("game").resolve("data");
    }

    private record Range(int from, int to, double chance) {
    }

    private Map<String, List<Range>> groups() throws Exception {
        Path f = data().resolve("EnchantItemGroups.xml");
        if (!Files.isRegularFile(f)) throw new ApiError(404, tr("Нет data/EnchantItemGroups.xml"));
        String t = Files.readString(f, StandardCharsets.UTF_8).replaceAll("(?s)<!--.*?-->", "");
        Map<String, List<Range>> out = new LinkedHashMap<>();
        Matcher g = Pattern.compile("<enchantRateGroup\\s+name=\"([^\"]+)\">(.*?)</enchantRateGroup>", Pattern.DOTALL).matcher(t);
        while (g.find()) {
            List<Range> rs = new ArrayList<>();
            Matcher c = Pattern.compile("<current\\s+enchant=\"(\\d+)(?:-(\\d+))?\"\\s+chance=\"([0-9.]+)\"").matcher(g.group(2));
            while (c.find()) {
                int a = Integer.parseInt(c.group(1)), b = c.group(2) == null ? a : Integer.parseInt(c.group(2));
                rs.add(new Range(a, b, Double.parseDouble(c.group(3))));
            }
            out.put(g.group(1), rs);
        }
        return out;
    }

    private static double chanceAt(List<Range> rs, int e) {
        for (Range r : rs) if (e >= r.from && e <= r.to) return r.chance / 100.0;
        return 0; // the server finds no rule: such an enchant can never succeed
    }

    /** body: { group, mode: normal|blessed|crystal, maxLevel? (default 16), runs? (default 20000) } */
    public Map<String, Object> run(Map<String, Object> body) throws Exception {
        Map<String, List<Range>> groups = groups();
        Map<String, Object> out = new LinkedHashMap<>();
        List<Map<String, Object>> gl = new ArrayList<>();
        for (Map.Entry<String, List<Range>> e : groups.entrySet()) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("name", e.getKey());
            List<String> rs = new ArrayList<>();
            for (Range r : e.getValue()) rs.add((r.from == r.to ? r.from + "" : r.from + "–" + (r.to > 1000 ? "∞" : r.to)) + ": " + (int) r.chance + "%");
            o.put("ranges", rs);
            gl.add(o);
        }
        out.put("groups", gl);
        // scrolls: max enchant per scroll
        List<Map<String, Object>> scrolls = new ArrayList<>();
        Path sf = data().resolve("EnchantItemData.xml");
        int scrollMax = 16;
        if (Files.isRegularFile(sf)) {
            String t = Files.readString(sf, StandardCharsets.UTF_8).replaceAll("(?s)<!--.*?-->", "");
            Matcher m = Pattern.compile("<enchant\\s+id=\"(\\d+)\"\\s+targetGrade=\"(\\w+)\"([^/]*)/>").matcher(t);
            while (m.find()) {
                Map<String, Object> o = new LinkedHashMap<>();
                o.put("id", Integer.parseInt(m.group(1)));
                o.put("grade", m.group(2));
                Matcher mx = Pattern.compile("maxEnchant=\"(\\d+)\"").matcher(m.group(3));
                o.put("maxEnchant", mx.find() ? Integer.parseInt(mx.group(1)) : null);
                Matcher br = Pattern.compile("bonusRate=\"([0-9.]+)\"").matcher(m.group(3));
                o.put("bonusRate", br.find() ? Double.parseDouble(br.group(1)) : null);
                scrolls.add(o);
                if (o.get("maxEnchant") != null) scrollMax = Math.max(scrollMax, (int) o.get("maxEnchant"));
            }
        }
        out.put("scrolls", scrolls);

        String group = String.valueOf(body.getOrDefault("group", groups.isEmpty() ? "" : groups.keySet().iterator().next()));
        List<Range> rs = groups.get(group);
        if (rs == null) {
            out.put("rows", List.of());
            return out;
        }
        String mode = String.valueOf(body.getOrDefault("mode", "normal"));
        int maxLevel = (int) Math.max(1, Math.min(40, num(body.get("maxLevel"), scrollMax)));
        int runs = (int) Math.max(1000, Math.min(200_000, num(body.get("runs"), 20000)));
        out.put("group", group);
        out.put("mode", mode);

        List<Map<String, Object>> rows = new ArrayList<>();
        List<Map<String, Object>> checks = new ArrayList<>();
        int unreachable = -1;
        for (int target = 1; target <= maxLevel; target++) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("target", target);
            double pStep = chanceAt(rs, target - 1);
            row.put("stepChance", pStep);
            double[] a = new double[target + 1], b = new double[target + 1];
            double pAll = 1;
            boolean possible = true;
            for (int e = 0; e < target; e++) {
                double p = chanceAt(rs, e);
                pAll *= p;
                if (p <= 0) possible = false;
            }
            row.put("firstTry", pAll);
            if (!possible) {
                row.put("reachable", false);
                if (unreachable < 0) unreachable = target;
                rows.add(row);
                continue;
            }
            for (int e = target - 1; e >= 0; e--) {
                double p = chanceAt(rs, e);
                if ("crystal".equals(mode)) { // failure keeps the item and the level: geometric wait per step
                    a[e] = 1 / p + a[e + 1];
                    b[e] = 0;
                    continue;
                }
                a[e] = 1 + p * a[e + 1];
                b[e] = p * b[e + 1] + (1 - p);
            }
            double need, lost;
            if ("crystal".equals(mode)) {
                need = a[0];
                lost = 0;
            } else {
                need = a[0] / (1 - b[0]);
                // items destroyed before reaching the target (blessed keeps the item)
                if ("blessed".equals(mode)) lost = 0;
                else {
                    double[] d1 = new double[target + 1], d2 = new double[target + 1];
                    for (int e = target - 1; e >= 0; e--) {
                        double p = chanceAt(rs, e);
                        d1[e] = p * d1[e + 1] + (1 - p) * 1;
                        d2[e] = p * d2[e + 1] + (1 - p);
                    }
                    lost = d1[0] / (1 - d2[0]);
                }
            }
            row.put("reachable", true);
            row.put("scrolls", need);
            row.put("itemsLost", lost);
            // distribution by simulation
            SplittableRandom rnd = new SplittableRandom(7);
            int[] spent = new int[runs];
            for (int r = 0; r < runs; r++) {
                int e = 0, s = 0;
                while (e < target && s < 100_000) {
                    s++;
                    if (rnd.nextDouble() < chanceAt(rs, e)) e++;
                    else if ("normal".equals(mode) || "blessed".equals(mode)) e = 0;
                }
                spent[r] = s;
            }
            Arrays.sort(spent);
            row.put("p50", spent[runs / 2]);
            row.put("p90", spent[(int) (runs * 0.9)]);
            row.put("p99", spent[(int) (runs * 0.99)]);
            rows.add(row);
        }
        out.put("rows", rows);
        if (unreachable > 0)
            checks.add(chk("info", tr("Заточка выше +{0} невозможна в группе {1}: при текущем уровне {2} шанс 0%", unreachable - 1, group, unreachable - 1)));
        if (scrollMax > 0 && unreachable > 0 && unreachable - 1 < scrollMax)
            checks.add(chk("warn", tr("Свитки допускают заточку до +{0}, а правила группы {1} останавливают на +{2}: последние уровни свитков недостижимы", scrollMax, group, unreachable - 1)));
        boolean gap = false;
        int prevEnd = -1;
        List<Range> sorted = new ArrayList<>(rs);
        sorted.sort((x, y) -> Integer.compare(x.from, y.from));
        for (Range r : sorted) {
            if (r.from > prevEnd + 1) gap = true;
            prevEnd = Math.max(prevEnd, r.to);
        }
        if (gap) checks.add(chk("warn", tr("В группе {0} есть уровни заточки без правила (дыра между диапазонами): сервер считает там шанс 0%", group)));
        out.put("checks", checks);
        return out;
    }

    private static double num(Object o, double def) {
        try {
            return o == null ? def : Double.parseDouble(String.valueOf(o).trim());
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private static Map<String, Object> chk(String sev, String text) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sev", sev);
        m.put("text", text);
        return m;
    }
}

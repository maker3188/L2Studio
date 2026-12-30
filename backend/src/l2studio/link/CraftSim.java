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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Crafting analysis of data/Recipes.xml: cost of ingredients vs value of the product, whether the recipe scroll and every
 * ingredient can be obtained at all (drop, shop, exchange or another recipe), missing items, and NPC arbitrage
 * (selling the product to a shop pays more than buying the ingredients from shops costs).
 */
public final class CraftSim {

    private final Config config;
    private final NpcIndex npcs;

    public CraftSim(Config config, NpcIndex npcs) {
        this.config = config;
        this.npcs = npcs;
    }

    private record Line(int id, long count) {
    }

    private static final class Recipe {
        int id, recipeId, craftLevel;
        String name, type = "";
        double success = 100;
        final List<Line> in = new ArrayList<>();
        final List<Line> out = new ArrayList<>();
        String mp = "";
    }

    private List<Recipe> read() throws Exception {
        Path f = config.serverDir().resolve("game").resolve("data").resolve("Recipes.xml");
        if (!Files.isRegularFile(f)) throw new ApiError(404, tr("Нет data/Recipes.xml"));
        String t = Files.readString(f, StandardCharsets.UTF_8).replaceAll("(?s)<!--.*?-->", "");
        List<Recipe> out = new ArrayList<>();
        Matcher m = Pattern.compile("<item\\b([^>]*)>(.*?)</item>", Pattern.DOTALL).matcher(t);
        while (m.find()) {
            Recipe r = new Recipe();
            Map<String, String> a = attrs(m.group(1));
            r.id = (int) num(a.get("id"));
            r.recipeId = (int) num(a.get("recipeId"));
            r.name = a.getOrDefault("name", "");
            r.craftLevel = (int) num(a.get("craftLevel"));
            r.type = a.getOrDefault("type", "");
            r.success = a.containsKey("successRate") ? num(a.get("successRate")) : 100;
            Matcher l = Pattern.compile("<(ingredient|production|productionRare)\\s+id=\"(\\d+)\"\\s+count=\"(\\d+)\"").matcher(m.group(2));
            while (l.find()) {
                Line ln = new Line(Integer.parseInt(l.group(2)), Long.parseLong(l.group(3)));
                if (l.group(1).equals("ingredient")) r.in.add(ln);
                else if (l.group(1).equals("production")) r.out.add(ln);
            }
            Matcher sm = Pattern.compile("<statUse\\s+name=\"(\\w+)\"\\s+value=\"(\\d+)\"").matcher(m.group(2));
            StringBuilder mp = new StringBuilder();
            while (sm.find()) mp.append(mp.length() > 0 ? ", " : "").append(sm.group(1)).append(' ').append(sm.group(2));
            r.mp = mp.toString();
            out.add(r);
        }
        return out;
    }

    private static Map<String, String> attrs(String s) {
        Map<String, String> m = new LinkedHashMap<>();
        Matcher a = Pattern.compile("(\\w+)=\"([^\"]*)\"").matcher(s);
        while (a.find()) m.put(a.group(1), a.group(2));
        return m;
    }

    private static double num(String s) {
        try {
            return s == null ? 0 : Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static boolean has(Map<String, Object> info, String... kinds) {
        if (info == null) return false;
        Set<?> k = (Set<?>) info.get("kinds");
        for (String x : kinds) if (k.contains(x)) return true;
        return false;
    }

    /** body: { q? (name/id filter), problems? (only recipes with issues), limit? (default 300), sort? cost|profit|ratio } */
    public Map<String, Object> run(Map<String, Object> body) throws Exception {
        List<Recipe> all = read();
        Set<Integer> ids = new HashSet<>();
        Set<Integer> produced = new HashSet<>();
        for (Recipe r : all) {
            ids.add(r.recipeId);
            for (Line l : r.in) ids.add(l.id);
            for (Line l : r.out) {
                ids.add(l.id);
                produced.add(l.id);
            }
        }
        Map<Integer, Map<String, Object>> info = npcs.itemIndex().craftInfo(ids);
        String q = String.valueOf(body.getOrDefault("q", "")).trim().toLowerCase(Locale.ROOT);
        boolean onlyProblems = Boolean.TRUE.equals(body.get("problems"));
        int limit = (int) Math.max(1, Math.min(2000, num(String.valueOf(body.getOrDefault("limit", 300)))));
        String sort = String.valueOf(body.getOrDefault("sort", "ratio"));

        List<Map<String, Object>> rows = new ArrayList<>();
        int errors = 0, warns = 0, arbitrage = 0;
        for (Recipe r : all) {
            List<Map<String, Object>> flags = new ArrayList<>();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("id", r.id);
            row.put("recipeId", r.recipeId);
            row.put("name", r.name);
            row.put("type", r.type);
            row.put("craftLevel", r.craftLevel);
            row.put("success", r.success);
            row.put("mp", r.mp);
            Map<String, Object> ri = info.get(r.recipeId);
            row.put("recipeName", ri == null ? null : ri.get("name"));
            if (ri == null) flags.add(flag("error", tr("Свитка рецепта {0} нет на сервере", r.recipeId)));
            else if (!has(ri, "drop", "spoil", "buylist", "multisell-out"))
                flags.add(flag("warn", tr("Свиток рецепта «{0}» не добывается: нет ни в дропе, ни в магазинах, ни в обменах", ri.get("name"))));
            if (r.out.isEmpty()) flags.add(flag("error", tr("У рецепта нет результата (production)")));
            long cost = 0, value = 0;
            boolean allBuyable = !r.in.isEmpty();
            List<Map<String, Object>> ing = new ArrayList<>();
            for (Line l : r.in) {
                Map<String, Object> o = info.get(l.id);
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("id", l.id);
                x.put("count", l.count);
                x.put("name", o == null ? null : o.get("name"));
                long price = o == null ? 0 : (long) o.get("price");
                x.put("price", price);
                ing.add(x);
                cost += price * l.count;
                if (o == null) flags.add(flag("error", tr("Ингредиент {0} не существует на сервере", l.id)));
                else {
                    if (!has(o, "drop", "spoil", "buylist", "multisell-out") && !produced.contains(l.id))
                        flags.add(flag("warn", tr("Ингредиент «{0}» нигде не добывается (ни дроп, ни магазин, ни обмен, ни другой рецепт)", o.get("name"))));
                    if (!has(o, "buylist")) allBuyable = false;
                    if (price == 0) flags.add(flag("info", tr("У ингредиента «{0}» цена 0 — стоимость крафта занижена", o.get("name"))));
                }
            }
            row.put("ingredients", ing);
            List<Map<String, Object>> prod = new ArrayList<>();
            for (Line l : r.out) {
                Map<String, Object> o = info.get(l.id);
                Map<String, Object> x = new LinkedHashMap<>();
                x.put("id", l.id);
                x.put("count", l.count);
                x.put("name", o == null ? null : o.get("name"));
                long price = o == null ? 0 : (long) o.get("price");
                boolean sellable = o == null || Boolean.TRUE.equals(o.get("sellable"));
                x.put("price", price);
                x.put("sellable", sellable);
                prod.add(x);
                if (sellable) value += price * l.count;
                if (o == null) flags.add(flag("error", tr("Результат {0} не существует на сервере", l.id)));
            }
            row.put("products", prod);
            row.put("cost", cost);
            row.put("value", value);
            double ratio = cost > 0 ? (double) value / cost : 0;
            row.put("ratio", ratio);
            boolean npcProfit = allBuyable && value > 0 && value * 0.5 > cost;
            if (npcProfit)
                flags.add(flag("warn", tr("NPC-арбитраж: ингредиенты покупаются у NPC за {0}, а результат продаётся NPC за {1} — можно печатать аден (по ценам items/ и buylists/)", cost, value / 2)));
            if (r.success <= 0) flags.add(flag("error", tr("Шанс успеха крафта 0%")));
            long err = flags.stream().filter(f -> f.get("sev").equals("error")).count(), wn = flags.stream().filter(f -> f.get("sev").equals("warn")).count();
            if (npcProfit) arbitrage++;
            errors += err > 0 ? 1 : 0;
            warns += wn > 0 ? 1 : 0;
            row.put("flags", flags);
            boolean problem = flags.stream().anyMatch(f -> !f.get("sev").equals("info"));
            if (onlyProblems && !problem) continue;
            if (!q.isEmpty()) {
                String hay = (r.name + " " + r.id + " " + r.recipeId + " " + prod.stream().map(p -> p.get("name") + " " + p.get("id")).reduce("", String::concat)).toLowerCase(Locale.ROOT);
                if (!hay.contains(q)) continue;
            }
            rows.add(row);
        }
        rows.sort((a, b) -> switch (sort) {
            case "cost" -> Long.compare((long) b.get("cost"), (long) a.get("cost"));
            case "profit" -> Long.compare((long) b.get("value") - (long) b.get("cost"), (long) a.get("value") - (long) a.get("cost"));
            default -> Double.compare((double) b.get("ratio"), (double) a.get("ratio"));
        });
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", all.size());
        out.put("matched", rows.size());
        out.put("withErrors", errors);
        out.put("withWarnings", warns);
        out.put("arbitrage", arbitrage);
        out.put("rows", rows.size() > limit ? rows.subList(0, limit) : rows);
        return out;
    }

    private static Map<String, Object> flag(String sev, String text) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("sev", sev);
        m.put("text", text);
        return m;
    }
}

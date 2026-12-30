// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.server.AutoBackup;
import l2studio.server.DbCtl;
import l2studio.server.ServerCtl;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * "Launch readiness": one traffic light over every check the studio already has. Nothing new is invented here;
 * a section that cannot run (DB down, no server) is marked "skip" and never counts as green.
 */
public final class Readiness {
    private final NpcIndex npcs;
    private final ItemIndex items;
    private final SkillIndex skills;
    private final HtmlStudio html;
    private final BossDossier bosses;
    private final SiegeDossier sieges;
    private final DialogClicker clicker;
    private final QuestDossier quests;
    private final CraftSim craft;
    private final ServerCtl srv;
    private final AutoBackup auto;
    private final DbCtl db;

    public Readiness(NpcIndex npcs, ItemIndex items, SkillIndex skills, HtmlStudio html, BossDossier bosses, SiegeDossier sieges,
                     DialogClicker clicker, QuestDossier quests, CraftSim craft, ServerCtl srv, AutoBackup auto, DbCtl db) {
        this.npcs = npcs;
        this.items = items;
        this.skills = skills;
        this.html = html;
        this.bosses = bosses;
        this.sieges = sieges;
        this.clicker = clicker;
        this.quests = quests;
        this.craft = craft;
        this.srv = srv;
        this.auto = auto;
        this.db = db;
    }

    private static final class Sec {
        final String id, title, where;
        long t0 = System.currentTimeMillis();
        long ms;
        String status = "ok";
        String summary = "";
        final List<String> details = new ArrayList<>();

        Sec(String id, String title, String where) {
            this.id = id;
            this.title = title;
            this.where = where;
        }

        void raise(String s) {
            if (rank(s) > rank(status)) status = s;
        }

        void add(String text) {
            if (details.size() < 8) details.add(text);
        }
    }

    private static int rank(String s) {
        return switch (s) {
            case "error" -> 3;
            case "warn" -> 2;
            case "skip" -> 1;
            default -> 0;
        };
    }

    private static int[] sevCounts(Map<String, Object> check) {
        int err = 0, warn = 0;
        if (check.get("summary") instanceof List<?> l) {
            for (Object o : l) {
                if (!(o instanceof Map<?, ?> m)) continue;
                int n = m.get("count") instanceof Number c ? c.intValue() : 0;
                String sev = String.valueOf(m.get("sev")).toLowerCase(Locale.ROOT);
                if (sev.equals("error")) err += n;
                else if (sev.equals("warn") || sev.equals("warning")) warn += n;
            }
        }
        return new int[] {err, warn};
    }

    private static void fromCheck(Sec s, Map<String, Object> check, String what) {
        int[] c = sevCounts(check);
        s.summary = tr("{0} ошибок, {1} предупреждений", c[0], c[1]);
        if (c[0] > 0) {
            s.raise("error");
            s.add(tr("Ошибки в {0}: {1}", what, c[0]));
        } else if (c[1] > 0) {
            s.raise("warn");
        }
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> run() {
        List<Sec> secs = new ArrayList<>();

        Sec s = new Sec("backup", tr("Резервные копии базы"), tr("Сервер → База → Копии"));
        try {
            Map<String, Object> st = auto.status();
            Object last = st.get("last");
            boolean on = Boolean.TRUE.equals(st.get("enabled"));
            if (!on) {
                s.raise("warn");
                s.summary = tr("автокопии выключены");
            } else if (last == null) {
                s.raise("warn");
                s.summary = tr("автокопий ещё не было (запустите базу и подождите минуту)");
            } else {
                long age = System.currentTimeMillis() - ((Number) ((Map<String, Object>) last).get("mtime")).longValue();
                int interval = ((Number) st.get("intervalHours")).intValue();
                s.summary = tr("последняя {0} ч назад, всего {1} шт.", age / 3_600_000L, st.get("count"));
                if (age > 3L * interval * 3_600_000L) {
                    s.raise("warn");
                    s.add(tr("Копия старше трёх интервалов — студия давно не работала?"));
                }
            }
            if (!on || last == null) s.add(tr("Без свежей копии любая ошибка в базе необратима."));
            if (!Boolean.TRUE.equals(st.get("dbUp"))) s.add(tr("База не запущена."));
        } catch (Exception e) {
            skip(s, e);
        }
        secs.add(done(s));

        s = new Sec("logs", tr("Логи гейм-сервера"), tr("Сервер → Проблемы"));
        try {
            Map<String, Object> p = srv.problems("game");
            int severe = 0, warn = 0;
            for (Object o : (List<?>) p.get("items")) {
                Map<String, Object> m = (Map<String, Object>) o;
                if ("SEVERE".equals(m.get("level"))) {
                    severe++;
                    s.add("SEVERE: " + m.get("message"));
                } else {
                    warn++;
                }
            }
            s.summary = tr("{0} SEVERE, {1} WARNING (групп сообщений)", severe, warn);
            if (severe > 0) s.raise("error");
            else if (warn > 0) s.raise("warn");
            if (((List<?>) p.get("scanned")).isEmpty()) {
                s.status = "skip";
                s.summary = tr("логов ещё нет — сервер не запускался");
            }
        } catch (Exception e) {
            skip(s, e);
        }
        secs.add(done(s));

        s = new Sec("npcs", "NPC", tr("NPC → проверка"));
        try {
            fromCheck(s, npcs.check("", 0, 0), "NPC");
        } catch (Exception e) {
            skip(s, e);
        }
        secs.add(done(s));
        s = new Sec("items", tr("Предметы"), tr("Предметы → проверка"));
        try {
            fromCheck(s, items.check("", 0, 0), tr("предметах"));
        } catch (Exception e) {
            skip(s, e);
        }
        secs.add(done(s));
        s = new Sec("skills", tr("Скиллы"), tr("Скиллы → проверка"));
        try {
            fromCheck(s, skills.check("", 0, 0), tr("скиллах"));
        } catch (Exception e) {
            skip(s, e);
        }
        secs.add(done(s));
        s = new Sec("html", tr("Диалоги (HTML)"), tr("HTML → проверка"));
        try {
            fromCheck(s, html.check("", 0, 0), "HTML");
        } catch (Exception e) {
            skip(s, e);
        }
        secs.add(done(s));

        s = new Sec("click", tr("Кнопки в диалогах NPC"), tr("Лаборатория → Игрок-кликер"));
        try {
            Map<String, Object> r = clicker.run(Map.of("problems", true, "limit", 6));
            Map<String, Object> sm = (Map<String, Object>) r.get("summary");
            int e = ((Number) sm.get("npcsWithErrors")).intValue(), w = ((Number) sm.get("npcsWithWarnings")).intValue();
            s.summary = tr("{0} NPC с ошибками, {1} с предупреждениями из {2}", e, w, sm.get("npcs"));
            if (e > 0) s.raise("error");
            else if (w > 0) s.raise("warn");
            for (Object o : (List<?>) r.get("items")) {
                Map<String, Object> n = (Map<String, Object>) o;
                List<?> iss = (List<?>) n.get("issues");
                if (!iss.isEmpty()) s.add(n.get("name") + " #" + n.get("id") + ": " + ((Map<String, Object>) iss.get(0)).get("text"));
            }
        } catch (Exception e) {
            skip(s, e);
        }
        secs.add(done(s));

        s = new Sec("quests", tr("Квесты"), tr("Лаборатория → Квесты"));
        try {
            Map<String, Object> r = quests.run(Map.of("problems", true, "limit", 6));
            Map<String, Object> sm = (Map<String, Object>) r.get("summary");
            int e = ((Number) sm.get("withErrors")).intValue(), w = ((Number) sm.get("withWarnings")).intValue();
            s.summary = tr("{0} квестов: {1} с ошибками, {2} с предупреждениями, отключено {3}", sm.get("quests"), e, w, sm.get("disabled"));
            if (e > 0) s.raise("error");
            else if (w > 0) s.raise("warn");
            for (Object o : (List<?>) r.get("rows")) {
                Map<String, Object> qr = (Map<String, Object>) o;
                for (Object io : (List<?>) qr.get("issues")) {
                    Map<String, Object> im = (Map<String, Object>) io;
                    if (!"info".equals(im.get("sev"))) {
                        s.add(qr.get("name") + ": " + im.get("text"));
                        break;
                    }
                }
            }
        } catch (Exception e) {
            skip(s, e);
        }
        secs.add(done(s));

        s = new Sec("bosses", tr("Эпик-боссы"), tr("Лаборатория → Эпики и боссы"));
        try {
            int errs = 0, warns = 0, nb = 0;
            Map<String, Object> list = bosses.list();
            for (Object o : (List<?>) list.get("bosses")) {
                Map<String, Object> b = (Map<String, Object>) o;
                nb++;
                Map<String, Object> d = bosses.dossier(((Number) b.get("id")).intValue());
                int be = 0, bw = 0;
                for (Object c : (List<?>) d.get("checks")) {
                    String sev = String.valueOf(((Map<String, Object>) c).get("sev"));
                    if (sev.equals("error")) be++;
                    else if (sev.equals("warn")) bw++;
                }
                errs += be;
                warns += bw;
                if (be > 0) s.add(tr("{0}: {1} ошибок", b.get("name"), be));
            }
            s.summary = tr("{0} боссов: {1} ошибок, {2} предупреждений", nb, errs, warns);
            if (errs > 0) s.raise("error");
            else if (warns > 0) s.raise("warn");
            if (!Boolean.TRUE.equals(list.get("dbUp"))) {
                s.raise("warn");
                s.add(tr("База не запущена — статусы и респауны боссов не проверены."));
            }
        } catch (Exception e) {
            skip(s, e);
        }
        secs.add(done(s));

        s = new Sec("sieges", tr("Замки и осады"), tr("Лаборатория → Замки и осады"));
        try {
            Map<String, Object> all = sieges.all();
            int errs = 0, warns = 0;
            for (Object o : (List<?>) all.get("globalChecks")) {
                String sev = String.valueOf(((Map<String, Object>) o).get("sev"));
                if (sev.equals("error")) errs++;
                else if (sev.equals("warn")) warns++;
            }
            for (Object o : (List<?>) all.get("castles")) {
                Map<String, Object> c = (Map<String, Object>) o;
                int ce = ((Number) c.get("errors")).intValue();
                errs += ce;
                warns += ((Number) c.get("warnings")).intValue();
                if (ce > 0) s.add(tr("{0}: {1} ошибок", c.get("name"), ce));
            }
            s.summary = tr("{0} замков: {1} ошибок, {2} предупреждений", ((List<?>) all.get("castles")).size(), errs, warns);
            if (errs > 0) s.raise("error");
            else if (warns > 0) s.raise("warn");
        } catch (Exception e) {
            skip(s, e);
        }
        secs.add(done(s));

        s = new Sec("craft", tr("Крафт и экономика"), tr("Лаборатория → Крафт"));
        try {
            Map<String, Object> r = craft.run(Map.of("problems", true, "limit", 1));
            int e = ((Number) r.get("withErrors")).intValue(), w = ((Number) r.get("withWarnings")).intValue(), a = ((Number) r.get("arbitrage")).intValue();
            s.summary = tr("{0} рецептов с ошибками, {1} с предупреждениями, {2} арбитражных (NPC-цикл дающий адену)", e, w, a);
            if (e > 0) s.raise("warn");
            if (a > 0) {
                s.raise("warn");
                s.add(tr("Арбитраж: игроки смогут печатать адену рецептами — проверьте вкладку «Крафт»."));
            }
        } catch (Exception e) {
            skip(s, e);
        }
        secs.add(done(s));

        String overall = "ok";
        int ok = 0, warn = 0, err = 0, skip = 0;
        List<Map<String, Object>> out = new ArrayList<>();
        for (Sec x : secs) {
            switch (x.status) {
                case "ok" -> ok++;
                case "warn" -> warn++;
                case "error" -> err++;
                default -> skip++;
            }
            if (rank(x.status) > rank(overall) && !x.status.equals("skip")) overall = x.status;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", x.id);
            m.put("title", x.title);
            m.put("status", x.status);
            m.put("summary", x.summary);
            m.put("details", x.details);
            m.put("where", x.where);
            m.put("ms", x.ms);
            out.add(m);
        }
        if (skip > 0 && overall.equals("ok")) overall = "warn";
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("overall", overall);
        res.put("at", java.time.LocalDateTime.now().withNano(0).toString());
        res.put("counts", Map.of("ok", ok, "warn", warn, "error", err, "skip", skip));
        res.put("sections", out);
        res.put("dbUp", srv.dbUp());
        return res;
    }

    private static Sec done(Sec s) {
        s.ms = System.currentTimeMillis() - s.t0;
        return s;
    }

    private static void skip(Sec s, Exception e) {
        s.status = "skip";
        String m = e.getMessage() == null ? e.toString() : e.getMessage();
        s.summary = tr("не удалось проверить: {0}", m.length() > 160 ? m.substring(0, 160) : m);
    }
}

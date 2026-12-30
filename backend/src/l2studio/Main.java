// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio;

import static l2studio.core.I18n.tr;

import l2studio.core.Config;
import l2studio.core.Env;
import l2studio.core.History;
import l2studio.core.Projects;
import l2studio.dat.DatStore;
import l2studio.http.WebServer;
import l2studio.link.ItemEditor;
import l2studio.link.ConfigStudio;
import l2studio.link.HtmlStudio;
import l2studio.link.ItemIndex;
import l2studio.link.NpcIndex;
import l2studio.link.SkillIndex;
import l2studio.server.DbCtl;
import l2studio.server.AutoBackup;
import l2studio.server.Sandbox;
import l2studio.server.Secrets;
import l2studio.server.ServerCtl;
import l2studio.http.WebServer.ApiError;
import l2studio.tex.TexCodec;
import l2studio.tex.TexStore;

import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.net.BindException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Main {
    public static final String VERSION = "0.10.0";
    public static final String APP_ID = "L2Studio";

    /** The project this process works on (switching a project restarts the service, so it never changes). */
    static volatile Projects.Project activeProject;

    /** -Dl2studio.home, else the folder above the one studio.jar lies in (…\backend\studio.jar → …). */
    static Path homeDir() {
        String prop = System.getProperty("l2studio.home");
        if (prop != null && !prop.isBlank()) return Path.of(prop).toAbsolutePath().normalize();
        try {
            Path jar = Path.of(Main.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toAbsolutePath();
            Path dir = Files.isRegularFile(jar) ? jar.getParent() : jar;
            if (dir.getParent() != null && Files.isDirectory(dir.getParent().resolve("web"))) return dir.getParent().normalize();
            return dir.normalize();
        } catch (Exception e) {
            return Path.of(".").toAbsolutePath().normalize();
        }
    }

    public static void main(String[] args) throws Exception {
        Path home = homeDir();
        boolean open = List.of(args).contains("--open");
        boolean logToFile = List.of(args).contains("--log");

        // data/ holds what belongs to the studio itself (log, project list, window profile);
        // everything that belongs to one server + client pair lives in that project's own folder
        Path globalData = home.resolve("data");
        Files.createDirectories(globalData);
        if (logToFile) {
            PrintStream ps = new PrintStream(new FileOutputStream(globalData.resolve("studio.log").toFile(), true), true, "UTF-8");
            System.setOut(ps);
            System.setErr(ps);
        }
        l2studio.core.I18n.init(globalData); // before any other class: their constants hold texts
        Projects projects = Projects.open(globalData, home.resolve("cache"));
        Projects.Project project = projects.active();
        activeProject = project;
        Path data = projects.dirOf(project);
        Files.createDirectories(data);
        Path cacheDir = projects.cacheOf(project);

        Config config = new Config(data.resolve("config.json"), home);
        config.load();

        // started by a project switch: the old process still holds its port for a moment
        for (String a : args) {
            if (!a.startsWith("--relaunch=")) continue;
            try {
                int old = Integer.parseInt(a.substring("--relaunch=".length()));
                for (int i = 0; i < 80 && pingOwn(old); i++) Thread.sleep(250);
            } catch (NumberFormatException ignored) {
                // no port to wait for
            }
        }

        // single instance: if our app already answers on the port, just open a window
        if (pingOwn(config.port())) {
            System.out.println("Already running on " + config.port());
            if (open) openWindow(config.port(), globalData);
            return;
        }

        History history = new History(data);
        history.load();
        TexStore tex = new TexStore(config, history, cacheDir);
        if (config.clientProblem() == null) {
            tex.scan();
            tex.indexAllAsync();
        }

        DatStore dat = new DatStore(config, history, home, cacheDir);
        ItemIndex items = new ItemIndex(config, dat, tex);
        ItemEditor itemEditor = new ItemEditor(items, dat, history);
        NpcIndex npcs = new NpcIndex(config, dat, items);

        WebServer web = new WebServer(home.resolve("web").resolve("dist"));
        routes(web, config, history, tex, dat, items, itemEditor);
        web.route("GET", "/api/npcs", (q, r) -> r.json(npcs.list(q.q("q", ""), q.q("group", ""), q.q("issues", ""), q.qi("offset", 0), q.qi("limit", 200))));
        web.route("GET", "/api/npcs/card", (q, r) -> r.json(npcs.card(q.qi("id", -1))));
        l2studio.link.WorldMap worldMap = new l2studio.link.WorldMap(config.serverDir().resolve("game").resolve("data"), tex, npcs, cacheDir, history);
        l2studio.link.SpawnStudio spawnStudio = new l2studio.link.SpawnStudio(config.serverDir().resolve("game").resolve("data"), npcs, history);
        web.route("GET", "/api/spawns/list", (q, r) -> {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("q", q.q("q", ""));
            f.put("folder", q.q("folder", ""));
            f.put("kind", q.q("kind", ""));
            r.json(spawnStudio.list(f, q.qi("offset", 0), q.qi("limit", 100)));
        });
        web.route("POST", "/api/spawns/edit", (q, r) -> r.json(spawnStudio.edit(q.jsonBody())));
        web.route("POST", "/api/spawns/bulk", (q, r) -> r.json(spawnStudio.bulk(q.jsonBody())));
        web.route("POST", "/api/spawns/delete", (q, r) -> r.json(spawnStudio.delete(q.jsonBody())));
        web.route("POST", "/api/spawns/add", (q, r) -> r.json(spawnStudio.add(q.jsonBody())));
        web.route("POST", "/api/spawns/toggle", (q, r) -> r.json(spawnStudio.toggle(q.jsonBody())));
        l2studio.link.QuestEditor questEditor = new l2studio.link.QuestEditor(config, npcs, history);
        web.route("GET", "/api/quests/list", (q, r) -> r.json(questEditor.list(q.q("q", ""), q.qi("offset", 0), q.qi("limit", 100))));
        web.route("GET", "/api/quests/card", (q, r) -> r.json(questEditor.card(q.q("file", ""))));
        web.route("POST", "/api/quests/edit", (q, r) -> r.json(questEditor.edit(q.jsonBody())));
        l2studio.link.ZoneStudio zoneStudio = new l2studio.link.ZoneStudio(config.serverDir().resolve("game").resolve("data"), history);
        web.route("GET", "/api/zones/list", (q, r) -> {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("q", q.q("q", ""));
            f.put("type", q.q("type", ""));
            f.put("file", q.q("file", ""));
            f.put("kind", q.q("kind", ""));
            r.json(zoneStudio.list(f, q.qi("offset", 0), q.qi("limit", 100)));
        });
        web.route("GET", "/api/zones/zone", (q, r) -> r.json(zoneStudio.zone(q.q("file", ""), q.qi("ord", -1), q.q("name", null))));
        web.route("POST", "/api/zones/edit", (q, r) -> r.json(zoneStudio.edit(q.jsonBody())));
        web.route("POST", "/api/zones/bulk", (q, r) -> r.json(zoneStudio.bulk(q.jsonBody())));
        web.route("POST", "/api/zones/delete", (q, r) -> r.json(zoneStudio.delete(q.jsonBody())));
        web.route("POST", "/api/zones/add", (q, r) -> r.json(zoneStudio.add(q.jsonBody())));
        web.route("POST", "/api/zones/toggle", (q, r) -> r.json(zoneStudio.toggle(q.jsonBody())));
        web.route("GET", "/api/map/zones", (q, r) -> r.json(worldMap.zones()));
        web.route("POST", "/api/map/point/move", (q, r) -> r.json(worldMap.movePoint(q.jsonBody())));
        web.route("POST", "/api/map/point/delete", (q, r) -> r.json(worldMap.deletePoint(q.jsonBody())));
        web.route("POST", "/api/map/point/add", (q, r) -> r.json(worldMap.addPoint(q.jsonBody())));
        web.route("POST", "/api/map/territory", (q, r) -> r.json(worldMap.saveTerritory(q.jsonBody())));
        web.route("GET", "/api/map/regions", (q, r) -> r.json(worldMap.regions()));
        web.route("GET", "/api/map/tile", (q, r) -> r.png(worldMap.tile(q.qi("x", -1), q.qi("y", -1)), true));
        web.route("GET", "/api/map/layers", (q, r) -> r.json(worldMap.layers()));
        web.route("GET", "/api/check/npcs", (q, r) -> r.json(npcs.check(q.q("code", ""), q.qi("offset", 0), q.qi("limit", 300))));
        l2studio.link.NpcEditor npcEd = new l2studio.link.NpcEditor(npcs, history);
        web.route("GET", "/api/npcs/xml", (q, r) -> r.json(npcEd.read(q.qi("id", -1))));
        web.route("GET", "/api/npcs/names", (q, r) -> r.json(npcEd.names(ids(q.q("items", "")), ids(q.q("skills", "")))));
        l2studio.link.DropSim dropSim = new l2studio.link.DropSim(config, npcs, npcEd);
        web.route("POST", "/api/sim/drop", (q, r) -> r.json(dropSim.run(q.jsonBody())));
        web.route("POST", "/api/sim/where", (q, r) -> r.json(dropSim.where(q.jsonBody())));
        web.route("POST", "/api/npcs/update", (q, r) -> r.json(npcEd.update(q.qi("id", -1), q.jsonBody())));
        l2studio.link.DropBulk dropBulk = new l2studio.link.DropBulk(npcs, npcEd);
        l2studio.link.NpcCreator npcNew = new l2studio.link.NpcCreator(npcs, history);
        web.route("POST", "/api/npcs/copy", (q, r) -> r.json(npcNew.copy(q.qi("id", -1), q.jsonBody())));
        web.route("GET", "/api/npcs/freeid", (q, r) -> r.json(npcNew.freeId(q.qi("from", 1))));
        web.route("POST", "/api/lab/dropbulk", (q, r) -> r.json(dropBulk.run(q.jsonBody())));
        l2studio.link.ShopStudio shops = new l2studio.link.ShopStudio(npcs, history);
        web.route("GET", "/api/shops", (q, r) -> r.json(shops.list(q.q("kind", ""), q.q("q", ""))));
        web.route("GET", "/api/shops/file", (q, r) -> r.json(shops.read(q.q("kind", ""), q.q("file", ""))));
        web.route("POST", "/api/shops/save", (q, r) -> {
            Map<String, Object> body = q.jsonBody();
            r.json(shops.save(q.q("kind", ""), q.q("file", ""), body, body.get("hash") instanceof String h ? h : ""));
        });
        HtmlStudio html = new HtmlStudio(config, history, tex);
        web.route("GET", "/api/html/files", (q, r) -> r.json(html.list(q.q("q", ""), q.qi("offset", 0), q.qi("limit", 200))));
        web.route("GET", "/api/html/file", (q, r) -> r.json(html.read(q.q("path", ""), q.qi("id", -1))));
        web.route("POST", "/api/html/lint", (q, r) -> {
            Map<String, Object> body = q.jsonBody();
            r.json(html.lint(String.valueOf(body.getOrDefault("text", "")), String.valueOf(body.getOrDefault("path", ""))));
        });
        web.route("POST", "/api/html/save", (q, r) -> {
            Map<String, Object> body = q.jsonBody();
            if (!(body.get("text") instanceof String text)) throw new ApiError(400, tr("Нет text"));
            r.json(html.save(q.q("path", ""), text, body.get("hash") instanceof String h ? h : ""));
        });
        web.route("GET", "/api/check/html", (q, r) -> r.json(html.check(q.q("code", ""), q.qi("offset", 0), q.qi("limit", 300))));
        web.route("GET", "/api/tex/ref-image", (q, r) -> r.png(html.textureByRef(q.q("ref", "")), false));
        ConfigStudio cfgs = new ConfigStudio(config, history);
        web.route("GET", "/api/cfg/files", (q, r) -> r.json(cfgs.list()));
        web.route("GET", "/api/cfg/file", (q, r) -> r.json(cfgs.read(q.q("path", ""))));
        web.route("POST", "/api/cfg/set", (q, r) -> {
            Map<String, Object> body = q.jsonBody();
            if (!(body.get("changes") instanceof Map<?, ?> ch)) throw new ApiError(400, tr("Нет changes"));
            Map<String, Object> changes = new LinkedHashMap<>();
            for (Map.Entry<?, ?> en : ch.entrySet()) changes.put(String.valueOf(en.getKey()), en.getValue());
            r.json(cfgs.set(q.q("path", ""), changes, body.get("hash") instanceof String h ? h : ""));
        });
        Secrets secrets = new Secrets(config);
        ServerCtl srv = new ServerCtl(config, data, secrets);
        DbCtl db = new DbCtl(secrets, srv, data);
        web.route("GET", "/api/map/bosses", (q, r) -> r.json(worldMap.bosses(db)));
        l2studio.link.BossDossier bosses = new l2studio.link.BossDossier(config, npcs, cfgs, shops, db);
        l2studio.link.RaidBossStudio.Db raidDb = new l2studio.link.RaidBossStudio.Db() {
            @Override
            public boolean up() {
                return db.dbUp();
            }

            @Override
            @SuppressWarnings("unchecked")
            public List<List<String>> select(String sql) throws Exception {
                return (List<List<String>>) db.run(sql, 5000).get("rows");
            }

            @Override
            public void write(String sql) throws Exception {
                db.query(sql, true, true);
            }
        };
        l2studio.link.RaidBossStudio raid = new l2studio.link.RaidBossStudio(npcs, raidDb, () -> Env.portOpen(config.gamePort()));
        l2studio.link.RaidBossFiles raidFiles = new l2studio.link.RaidBossFiles(npcs, spawnStudio, raidDb, () -> Env.portOpen(config.gamePort()));
        // servers built after 12.12.2026 keep raid bosses in data/spawns, older ones in the table raidboss_spawnlist
        java.util.function.BooleanSupplier bossFiles = () -> l2studio.link.RaidBossFiles.serves(config.serverDir().resolve("game").resolve("data"));
        web.route("GET", "/api/raid/list", (q, r) -> r.json(bossFiles.getAsBoolean() ? raidFiles.list() : raid.list()));
        web.route("POST", "/api/raid/edit", (q, r) -> r.json(bossFiles.getAsBoolean() ? raidFiles.edit(q.jsonBody()) : raid.edit(q.jsonBody())));
        web.route("POST", "/api/raid/add", (q, r) -> r.json(bossFiles.getAsBoolean() ? raidFiles.add(q.jsonBody()) : raid.add(q.jsonBody())));
        web.route("POST", "/api/raid/delete", (q, r) -> r.json(bossFiles.getAsBoolean() ? raidFiles.delete(q.jsonBody()) : raid.delete(q.jsonBody())));
        web.route("POST", "/api/raid/bulk", (q, r) -> r.json(bossFiles.getAsBoolean() ? raidFiles.bulk(q.jsonBody()) : raid.bulk(q.jsonBody())));
        web.route("POST", "/api/raid/reset", (q, r) -> r.json(bossFiles.getAsBoolean() ? raidFiles.resetTimers(q.jsonBody()) : raid.resetTimers(q.jsonBody())));
        web.route("GET", "/api/lab/bosses", (q, r) -> r.json(bosses.list()));
        web.route("GET", "/api/lab/boss", (q, r) -> r.json(bosses.dossier(q.qi("id", -1))));
        l2studio.link.SiegeDossier sieges = new l2studio.link.SiegeDossier(config, npcs, cfgs, db);
        web.route("GET", "/api/lab/sieges", (q, r) -> r.json(sieges.all()));
        l2studio.link.LevelSim levels = new l2studio.link.LevelSim(config, npcs, cfgs, dropSim);
        l2studio.link.EnchantSim enchant = new l2studio.link.EnchantSim(config);
        web.route("POST", "/api/sim/enchant", (q, r) -> r.json(enchant.run(q.jsonBody())));
        l2studio.link.CraftSim craft = new l2studio.link.CraftSim(config, npcs);
        web.route("POST", "/api/sim/craft", (q, r) -> r.json(craft.run(q.jsonBody())));
        l2studio.link.CalendarSim calendar = new l2studio.link.CalendarSim(config, npcs, cfgs, db, sieges);
        web.route("POST", "/api/sim/calendar", (q, r) -> r.json(calendar.run(q.jsonBody())));
        l2studio.link.QuestDossier quests = new l2studio.link.QuestDossier(config, npcs);
        web.route("POST", "/api/lab/quests", (q, r) -> r.json(quests.run(q.jsonBody())));
        web.route("GET", "/api/quests/links", (q, r) -> r.json(quests.links(q.qi("npc", 0), q.qi("item", 0), q.q("file", ""), questEditor.names())));
        l2studio.link.DialogClicker clicker = new l2studio.link.DialogClicker(config, npcs);
        web.route("POST", "/api/sim/clicker", (q, r) -> r.json(clicker.run(q.jsonBody())));
        web.route("POST", "/api/sim/levels", (q, r) -> r.json(levels.run(q.jsonBody())));
        AutoBackup auto = new AutoBackup(db, data);
        auto.start();
        web.route("GET", "/api/db/autobackup", (q, r) -> r.json(auto.status()));
        web.route("POST", "/api/db/autobackup", (q, r) -> r.json(auto.set(q.jsonBody())));
        Sandbox sandbox = new Sandbox(config, data, secrets, srv);
        web.route("GET", "/api/sandbox", (q, r) -> r.json(sandbox.status()));
        web.route("POST", "/api/sandbox/create", (q, r) -> r.json(sandbox.create()));
        web.route("POST", "/api/sandbox/start", (q, r) -> r.json(sandbox.start(q.q("name", ""))));
        web.route("POST", "/api/sandbox/stop", (q, r) -> r.json(sandbox.stop(q.q("name", ""), "1".equals(q.q("force", "")))));
        web.route("GET", "/api/sandbox/log", (q, r) -> r.json(sandbox.tail(q.q("name", ""), q.qi("kb", 64))));
        web.route("GET", "/api/server/status", (q, r) -> r.json(srv.status()));
        web.route("POST", "/api/server/start", (q, r) -> r.json(srv.start(q.q("name", ""))));
        web.route("POST", "/api/server/stop", (q, r) -> r.json(srv.stop(q.q("name", ""), "1".equals(q.q("force", "")))));
        web.route("POST", "/api/server/restart", (q, r) -> r.json(srv.restart(q.q("name", ""))));
        web.route("POST", "/api/server/reload", (q, r) -> r.json(srv.reload(q.q("kind", ""), q.q("arg", ""))));
        web.route("GET", "/api/server/problems", (q, r) -> r.json(srv.problems(q.q("name", "game"))));
        web.route("GET", "/api/server/logs", (q, r) -> r.json(srv.logs(q.q("name", ""))));
        web.route("GET", "/api/server/log", (q, r) -> r.json(srv.tail(q.q("name", ""), q.q("file", ""), q.qi("kb", 64))));
        web.route("GET", "/api/db/status", (q, r) -> r.json(db.status()));
        web.route("GET", "/api/db/tables", (q, r) -> r.json(db.tables()));
        web.route("GET", "/api/db/table", (q, r) -> r.json(db.table(q.q("name", ""), q.q("q", ""), q.qi("offset", 0), q.qi("limit", 100))));
        web.route("POST", "/api/db/query", (q, r) -> {
            Map<String, Object> body = q.jsonBody();
            r.json(db.query(String.valueOf(body.getOrDefault("sql", "")), Boolean.TRUE.equals(body.get("write")), Boolean.TRUE.equals(body.get("confirm"))));
        });
        web.route("GET", "/api/db/characters", (q, r) -> r.json(db.characters(q.q("q", ""))));
        web.route("POST", "/api/db/access", (q, r) -> r.json(db.setAccess(q.qi("charId", -1), q.qi("level", -1))));
        web.route("GET", "/api/db/backups", (q, r) -> r.json(db.backups()));
        web.route("POST", "/api/db/backup", (q, r) -> r.json(Map.of("file", db.backup(q.q("label", "")))));
        web.route("POST", "/api/db/restore", (q, r) -> r.json(db.restore(q.q("file", ""))));
        web.route("GET", "/api/db/actions", (q, r) -> r.json(db.actions()));
        SkillIndex skills = new SkillIndex(config, dat, tex, items, npcs);
        web.route("GET", "/api/skills", (q, r) -> r.json(skills.list(q.q("q", ""), q.q("kind", ""), q.q("issues", ""), q.qi("offset", 0), q.qi("limit", 200))));
        web.route("GET", "/api/skills/card", (q, r) -> r.json(skills.card(q.qi("id", -1), q.qi("level", 1))));
        l2studio.link.SkillEditor skillEd = new l2studio.link.SkillEditor(skills, history);
        web.route("GET", "/api/skills/xml", (q, r) -> r.json(skillEd.read(q.qi("id", -1))));
        web.route("POST", "/api/skills/update", (q, r) -> r.json(skillEd.update(q.qi("id", -1), q.jsonBody())));
        web.route("POST", "/api/skills/batch", (q, r) -> r.json(skillEd.batch(q.jsonBody())));
        web.route("POST", "/api/skills/copy", (q, r) -> r.json(skillEd.copy(q.qi("id", -1), q.jsonBody())));
        web.route("GET", "/api/skills/freeid", (q, r) -> r.json(skillEd.freeId(q.qi("from", 1))));
        l2studio.link.ArmorSets armorSets = new l2studio.link.ArmorSets(config.serverDir().resolve("game").resolve("data"), items, skills, history);
        web.route("POST", "/api/armorsets", (q, r) -> r.json(armorSets.list(q.jsonBody())));
        web.route("GET", "/api/armorsets/get", (q, r) -> r.json(armorSets.get(q.q("file", ""), q.qi("ord", -1))));
        web.route("POST", "/api/armorsets/update", (q, r) -> r.json(armorSets.update(q.q("file", ""), q.qi("ord", -1), q.jsonBody())));
        web.route("POST", "/api/armorsets/create", (q, r) -> r.json(armorSets.create(q.jsonBody())));
        l2studio.link.ClassStudio classes = new l2studio.link.ClassStudio(config.serverDir().resolve("game").resolve("data"), items, skills, history);
        web.route("GET", "/api/classes", (q, r) -> r.json(classes.list()));
        web.route("GET", "/api/classes/card", (q, r) -> r.json(classes.card(q.qi("id", -1))));
        web.route("POST", "/api/classes/equipment", (q, r) -> r.json(classes.saveEquipment(q.qi("id", -1), q.jsonBody())));
        web.route("POST", "/api/classes/points", (q, r) -> r.json(classes.savePoints(q.qi("id", -1), q.jsonBody())));
        web.route("POST", "/api/classes/tree", (q, r) -> r.json(classes.saveTreeSkill(q.qi("id", -1), q.jsonBody())));
        l2studio.link.RecipeEditor recipes = new l2studio.link.RecipeEditor(config.serverDir().resolve("game").resolve("data"), items, skills, dat, history);
        web.route("POST", "/api/recipes", (q, r) -> r.json(recipes.list(q.jsonBody())));
        web.route("GET", "/api/recipes/get", (q, r) -> r.json(recipes.get(q.qi("ord", -1))));
        web.route("GET", "/api/recipes/freeid", (q, r) -> r.json(recipes.freeId()));
        web.route("POST", "/api/recipes/update", (q, r) -> r.json(recipes.update(q.qi("ord", -1), q.jsonBody())));
        web.route("POST", "/api/recipes/create", (q, r) -> r.json(recipes.create(q.jsonBody())));
        web.route("POST", "/api/recipes/delete", (q, r) -> r.json(recipes.delete(q.qi("ord", -1), q.qi("id", -1))));
        web.route("POST", "/api/recipes/client", (q, r) -> r.json(recipes.toClient(q.qi("ord", -1), q.qi("id", -1))));
        web.route("POST", "/api/armorsets/delete", (q, r) -> r.json(armorSets.delete(q.q("file", ""), q.qi("ord", -1), q.qi("chest", -1))));
        l2studio.link.Readiness readiness = new l2studio.link.Readiness(npcs, items, skills, html, bosses, sieges, clicker, quests, craft, srv, auto, db);
        web.route("GET", "/api/lab/readiness", (q, r) -> r.json(readiness.run()));
        web.route("GET", "/api/check/skills", (q, r) -> r.json(skills.check(q.q("code", ""), q.qi("offset", 0), q.qi("limit", 300))));

        // ---- the local assistant (Ollama on this PC)
        l2studio.ai.Tools aiTools = new l2studio.ai.Tools(config, history, new l2studio.ai.Tools.Studio() {
            @Override
            public Map<String, Object> list(String kind, String s, int limit) throws Exception {
                return switch (kind) {
                    case "item" -> items.list(s, "", "", 0, limit);
                    case "npc" -> npcs.list(s, "", "", 0, limit);
                    default -> skills.list(s, "", "", 0, limit);
                };
            }

            @Override
            public Map<String, Object> card(String kind, int id, int level) throws Exception {
                return switch (kind) {
                    case "item" -> items.card(id);
                    case "npc" -> npcs.card(id);
                    default -> skills.card(id, level);
                };
            }

            @Override
            public Map<String, Object> where(int itemId) throws Exception {
                return dropSim.where(new LinkedHashMap<>(Map.of("itemId", itemId, "kills", 1000, "limit", 300)));
            }

            @Override
            public Map<String, Object> cfgFiles() throws Exception {
                return cfgs.list();
            }

            @Override
            public Map<String, Object> cfgRead(String file) throws Exception {
                return cfgs.read(file);
            }

            @Override
            public Map<String, Object> cfgSet(String file, Map<String, Object> changes, String hash) throws Exception {
                return cfgs.set(file, changes, hash);
            }

            @Override
            public Map<String, Object> respawn(String kind, Map<String, Object> body) throws Exception {
                if (kind.equals("spawns")) return spawnStudio.bulk(body);
                return bossFiles.getAsBoolean() ? raidFiles.bulk(body) : raid.bulk(body);
            }

            @Override
            public List<String> status() throws Exception {
                List<String> out = new ArrayList<>();
                for (Object o : (List<?>) srv.status().get("services")) if (o instanceof Map<?, ?> s) out.add(s.get("title") + ": " + s.get("state") + ", port " + s.get("port") + (s.get("uptimeSec") == null ? "" : ", up " + s.get("uptimeSec") + " s"));
                Map<String, Object> p = srv.problems("game");
                out.add("Problems in the game log: " + p.get("total"));
                int n = 0;
                for (Object o : (List<?>) p.get("items")) if (o instanceof Map<?, ?> s && n++ < 6) out.add("- " + s.get("level") + " " + s.get("source") + ": " + s.get("message") + " (x" + s.get("count") + ")");
                return out;
            }
        }, home.resolve("docs"));
        l2studio.ai.Assistant ai = new l2studio.ai.Assistant(new l2studio.ai.Ollama(l2studio.ai.Ollama.LOCAL), aiTools, data, serverName(config.serverDir()));
        web.route("GET", "/api/ai/status", (q, r) -> r.json(ai.status()));
        web.route("POST", "/api/ai/start", (q, r) -> r.json(ai.start()));
        web.route("POST", "/api/ai/settings", (q, r) -> r.json(ai.set(q.jsonBody())));
        web.route("POST", "/api/ai/unload", (q, r) -> r.json(ai.unload()));
        web.route("POST", "/api/ai/ask", (q, r) -> r.json(ai.ask(q.jsonBody())));
        web.route("GET", "/api/ai/job", (q, r) -> r.json(ai.job(q.qi("id", -1))));
        web.route("POST", "/api/ai/stop", (q, r) -> r.json(ai.stop()));
        web.route("POST", "/api/ai/apply", (q, r) -> r.json(ai.apply(q.jsonBody())));

        projectRoutes(web, projects, config);

        int port = config.port();
        for (int i = 0; ; i++) {
            try {
                web.start(port + i);
                break;
            } catch (BindException be) {
                if (i >= 10) throw be;
            }
        }
        System.out.println("L2 Studio " + VERSION + " on http://127.0.0.1:" + web.port() + "/");
        if (open) openWindow(web.port(), globalData);
    }

    /** Projects: the list, create / rename / remove, and switching (which restarts the service). */
    private static void projectRoutes(WebServer web, Projects projects, Config config) {
        web.route("GET", "/api/projects", (q, r) -> r.json(projects.describe()));
        web.route("GET", "/api/projects/scan", (q, r) -> r.json(l2studio.core.ProjectWizard.scan(config, projects)));
        web.route("GET", "/api/projects/inspect", (q, r) -> r.json(l2studio.core.ProjectWizard.inspect(config, projects, q.q("kind", ""), q.q("path", ""))));
        web.route("POST", "/api/projects/create", (q, r) -> {
            Map<String, Object> b = q.jsonBody();
            String server = String.valueOf(b.getOrDefault("serverDir", ""));
            String client = String.valueOf(b.getOrDefault("clientDir", ""));
            Map<String, String> initial = l2studio.core.ProjectWizard.initial(config, server, client);
            l2studio.core.ProjectWizard.requireSeparate(config, initial);
            String name = String.valueOf(b.getOrDefault("name", "")).strip();
            if (name.isEmpty()) name = l2studio.core.ProjectWizard.suggestName(projects, server, client);
            Projects.Project p = projects.create(name, config.port(), initial);
            boolean sw = Boolean.TRUE.equals(b.get("switch"));
            if (sw) projects.setActive(p.id());
            r.json(Map.of("id", p.id(), "name", p.name(), "restart", sw));
            if (sw) l2studio.core.Relaunch.soon(config.port());
        });
        web.route("POST", "/api/projects/rename", (q, r) -> {
            Map<String, Object> b = q.jsonBody();
            projects.rename(String.valueOf(b.getOrDefault("id", "")), String.valueOf(b.getOrDefault("name", "")));
            r.json(projects.describe());
        });
        web.route("POST", "/api/projects/remove", (q, r) -> {
            Path left = projects.remove(String.valueOf(q.jsonBody().getOrDefault("id", "")));
            Map<String, Object> m = new LinkedHashMap<>(projects.describe());
            m.put("leftOnDisk", left.toString());
            r.json(m);
        });
        web.route("POST", "/api/projects/switch", (q, r) -> {
            String id = String.valueOf(q.jsonBody().getOrDefault("id", ""));
            if (activeProject != null && activeProject.id().equals(id)) throw new ApiError(409, tr("Этот проект уже открыт"));
            projects.setActive(id);
            r.json(Map.of("restart", true));
            l2studio.core.Relaunch.soon(config.port());
        });
    }

    private static void routes(WebServer web, Config config, History history, TexStore tex, DatStore dat, ItemIndex items, ItemEditor itemEditor) {
        web.route("GET", "/api/ping", (q, r) -> r.json(Map.of("app", APP_ID, "version", VERSION,
                "pid", ProcessHandle.current().pid(), "project", activeProject == null ? "" : activeProject.id())));

        web.route("POST", "/api/language", (q, r) -> {
            String l = String.valueOf(q.jsonBody().getOrDefault("lang", ""));
            if (!l2studio.core.I18n.LANGS.contains(l)) throw new ApiError(400, "lang: " + String.join(", ", l2studio.core.I18n.LANGS));
            l2studio.core.I18n.save(homeDir().resolve("data"), l);
            r.json(Map.of("restart", true));
            l2studio.core.Relaunch.soon(config.port());
        });

        web.route("GET", "/api/config", (q, r) -> r.json(config.describe()));
        web.route("POST", "/api/config", (q, r) -> {
            config.update(q.jsonBody());
            if (config.clientProblem() == null) {
                tex.scan();
                tex.indexAllAsync();
            }
            r.json(config.describe());
        });

        web.route("GET", "/api/config/candidates", (q, r) -> {
            String key = q.q("key", "");
            if (!Config.PATHS.contains(key)) throw new ApiError(400, tr("Неизвестная настройка: {0}", key));
            r.json(Map.of("key", key, "candidates", config.candidates(key)));
        });
        web.route("POST", "/api/config/detect", (q, r) -> {
            Map<String, String> changed = config.detectAll(Boolean.TRUE.equals(q.jsonBody().get("force")));
            if (!changed.isEmpty()) config.save();
            Map<String, Object> m = new LinkedHashMap<>(config.describe());
            m.put("changed", changed);
            r.json(m);
        });
        web.route("GET", "/api/fs/list", (q, r) -> r.json(l2studio.core.FsBrowse.list(q.q("path", ""), q.q("ext", ""), config.home())));

        web.route("GET", "/api/status", (q, r) -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("clientRunning", Env.clientRunning());
            m.put("loginOnline", Env.portOpen(config.loginPort()));
            m.put("gameOnline", Env.portOpen(config.gamePort()));
            m.put("changes", history.activeCount());
            m.put("index", tex.indexStatus());
            m.put("clientUnread", dat.unread());
            List<Map<String, Object>> h = history.list();
            m.put("last", h.isEmpty() ? null : h.get(0));
            r.json(m);
        });

        // ---- Alt+B designer: the model is kept next to the project's journal (the html files are written through /api/html/save)
        java.nio.file.Path boardFile = history.dir().resolve("altb-board.json");
        web.route("GET", "/api/altb/model", (q, r) -> {
            Map<String, Object> m = new java.util.LinkedHashMap<>();
            m.put("model", java.nio.file.Files.isRegularFile(boardFile)
                    ? l2studio.http.Json.parseObject(java.nio.file.Files.readString(boardFile, java.nio.charset.StandardCharsets.UTF_8)) : null);
            r.json(m);
        });
        web.route("POST", "/api/altb/model", (q, r) -> {
            Map<String, Object> b = q.jsonBody();
            if (!(b.get("model") instanceof Map<?, ?>)) throw new ApiError(400, tr("Нет model"));
            String text = l2studio.http.Json.write(b.get("model"));
            if (text.length() > 200_000) throw new ApiError(400, tr("Модель слишком велика"));
            java.nio.file.Files.writeString(boardFile, text, java.nio.charset.StandardCharsets.UTF_8);
            r.json(Map.of("ok", true));
        });

        // ---- change packs (.l2pack)
        l2studio.link.Packs packs = new l2studio.link.Packs(config, history, tex, dat);
        java.util.Map<String, byte[]> packCache = new java.util.LinkedHashMap<>();
        web.route("GET", "/api/packs/candidates", (q, r) -> r.json(packs.candidates()));
        web.route("POST", "/api/packs/build", (q, r) -> {
            Map<String, Object> b = q.jsonBody();
            List<String> ids = new ArrayList<>();
            if (b.get("ids") instanceof List<?> l) for (Object o : l) if (o instanceof String t) ids.add(t);
            byte[] zip = packs.build(b, ids);
            String nm = String.valueOf(b.getOrDefault("name", "pack")).replaceAll("[^A-Za-z0-9._-]+", "_");
            r.header("Content-Disposition", "attachment; filename=\"" + (nm.isBlank() ? "pack" : nm) + ".l2pack\"");
            r.bytes(200, "application/zip", zip);
        });
        web.route("POST", "/api/packs/preview", (q, r) -> {
            byte[] zip = q.body(l2studio.link.Packs.MAX_BYTES);
            Map<String, Object> m = new java.util.LinkedHashMap<>(packs.preview(zip));
            String token = java.util.UUID.randomUUID().toString();
            synchronized (packCache) {
                packCache.put(token, zip);
                while (packCache.size() > 3) packCache.remove(packCache.keySet().iterator().next());
            }
            m.put("token", token);
            r.json(m);
        });
        web.route("POST", "/api/packs/apply", (q, r) -> {
            Map<String, Object> b = q.jsonBody();
            byte[] zip;
            synchronized (packCache) {
                zip = packCache.get(String.valueOf(b.get("token")));
            }
            if (zip == null) throw new WebServer.ApiError(410, tr("Пакет устарел — откройте файл ещё раз"));
            List<String> ids = new ArrayList<>();
            if (b.get("ids") instanceof List<?> l) for (Object o : l) if (o instanceof String t) ids.add(t);
            r.json(packs.apply(zip, ids, Boolean.TRUE.equals(b.get("overwrite"))));
        });
        web.route("GET", "/api/tex/packages", (q, r) -> r.json(tex.packages()));
        web.route("GET", "/api/tex/list", (q, r) -> r.json(tex.list(q.q("pkg"))));
        web.route("GET", "/api/tex/search", (q, r) -> {
            String s = q.q("q");
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("total", tex.searchCount(s));
            m.put("items", tex.search(s, Math.min(q.qi("limit", 300), 2000)));
            r.json(m);
        });
        web.route("GET", "/api/tex/resolve", (q, r) -> {
            Map<String, Object> m = tex.resolve(q.q("ref"));
            if (m == null) throw new ApiError(404, tr("Текстура не найдена: {0}", q.q("ref")));
            r.json(m);
        });
        web.route("GET", "/api/tex/image", (q, r) -> {
            TexCodec.Mode mode;
            try {
                mode = TexCodec.Mode.valueOf(q.q("mode", "rgba").toUpperCase());
            } catch (IllegalArgumentException e) {
                throw new ApiError(400, "mode: rgba | rgb | alpha");
            }
            r.png(tex.image(q.q("pkg"), q.q("name"), q.qi("mip", 0), mode), q.q("v", null) != null);
        });
        web.route("GET", "/api/tex/thumb", (q, r) -> r.png(tex.thumb(q.q("pkg"), q.q("name")), q.q("v", null) != null));
        web.route("POST", "/api/tex/replace", (q, r) -> r.json(tex.replace(q.q("pkg"), q.q("name"), q.body(32 << 20))));
        web.route("POST", "/api/index/rebuild", (q, r) -> {
            tex.scan();
            tex.indexAllAsync();
            r.json(tex.indexStatus());
        });

        l2studio.dat.ClientLearner learner = new l2studio.dat.ClientLearner(config, dat, history);
        web.route("GET", "/api/learn", (q, r) -> r.json(learner.status("1".equals(q.q("full", "")))));
        web.route("GET", "/api/learn/diff", (q, r) -> r.json(learner.diff(q.q("file"))));
        web.route("GET", "/api/learn/structure", (q, r) -> r.json(learner.structure(q.q("file"))));
        web.route("GET", "/api/learn/addons", (q, r) -> r.json(learner.addons()));
        web.route("GET", "/api/learn/chronicles", (q, r) -> r.json(learner.chronicles()));
        web.route("POST", "/api/learn/start", (q, r) -> r.json(learner.start()));
        web.route("POST", "/api/learn/stop", (q, r) -> r.json(learner.stop()));
        web.route("POST", "/api/learn/watch", (q, r) -> r.json(learner.watch("1".equals(q.q("on", "")))));
        web.route("POST", "/api/learn/accept", (q, r) -> r.json(learner.accept(q.q("file"))));
        web.route("POST", "/api/learn/revoke", (q, r) -> r.json(learner.revoke(q.q("file"))));
        web.route("POST", "/api/learn/rename", (q, r) -> r.json(learner.rename(q.q("file"), q.q("field"), q.q("name"))));
        web.route("POST", "/api/learn/rebase", (q, r) -> r.json(learner.rebase()));
        web.route("POST", "/api/learn/clean", (q, r) -> r.json(learner.clean(q.q("dir", ""))));
        web.route("POST", "/api/learn/chronicle", (q, r) -> r.json(learner.chronicle(q.q("name", ""))));
        l2studio.mobius.MobiusUpdates mobius = new l2studio.mobius.MobiusUpdates(config, history);
        web.route("GET", "/api/mobius", (q, r) -> r.json(mobius.status()));
        web.route("GET", "/api/mobius/builds", (q, r) -> r.json(mobius.builds()));
        web.route("POST", "/api/mobius/check", (q, r) -> r.json(mobius.check()));
        web.route("POST", "/api/mobius/base", (q, r) -> r.json(mobius.base(q.q("date", ""))));
        web.route("POST", "/api/mobius/settings", (q, r) -> r.json(mobius.settings(q.jsonBody())));
        web.route("POST", "/api/mobius/prepare", (q, r) -> r.json(mobius.prepare()));
        web.route("POST", "/api/mobius/apply", (q, r) -> r.json(mobius.apply(q.jsonBody())));
        web.route("POST", "/api/mobius/rollback", (q, r) -> r.json(mobius.rollback()));
        web.route("POST", "/api/mobius/stop", (q, r) -> r.json(mobius.stop()));
        web.route("POST", "/api/mobius/clean", (q, r) -> {
            Map<String, Object> b = q.jsonBody();
            r.json(mobius.clean(String.valueOf(b.getOrDefault("id", "")), String.valueOf(b.getOrDefault("dir", ""))));
        });
        web.route("GET", "/api/dat/files", (q, r) -> r.json(dat.files()));
        web.route("GET", "/api/dat/open", (q, r) -> r.json(dat.open(q.q("file"))));
        web.route("GET", "/api/dat/rows", (q, r) -> r.json(dat.rows(q.q("file"), q.q("q", ""), q.q("sort", null),
                "1".equals(q.q("desc", "0")), "1".equals(q.q("changed", "0")), q.qi("offset", 0), q.qi("limit", 200))));
        web.route("GET", "/api/dat/row", (q, r) -> r.json(dat.row(q.q("file"), q.qi("i", -1))));
        web.route("POST", "/api/dat/edit", (q, r) -> {
            Map<String, Object> b = q.jsonBody();
            if (!(b.get("ops") instanceof List<?> ops)) throw new ApiError(400, tr("ops: список"));
            r.json(dat.edit(String.valueOf(b.get("file")), new java.util.ArrayList<Object>(ops)));
        });
        web.route("POST", "/api/dat/discard", (q, r) -> r.json(dat.discard(q.q("file"))));
        web.route("POST", "/api/dat/save", (q, r) -> r.json(dat.save(q.q("file"))));

        web.route("GET", "/api/items", (q, r) -> r.json(items.list(q.q("q", ""), q.q("type", ""), q.q("issues", ""),
                q.qi("offset", 0), q.qi("limit", 200))));
        web.route("GET", "/api/items/card", (q, r) -> r.json(items.card(q.qi("id", -1))));
        web.route("GET", "/api/items/freeid", (q, r) -> r.json(Map.of("id", items.suggestId())));
        web.route("POST", "/api/items/update", (q, r) -> r.json(itemEditor.update(q.qi("id", -1), q.jsonBody())));
        web.route("POST", "/api/items/create", (q, r) -> r.json(itemEditor.create(q.jsonBody())));
        web.route("GET", "/api/check/items", (q, r) -> r.json(items.check(q.q("code", ""), q.qi("offset", 0), q.qi("limit", 300))));

        web.route("GET", "/api/history", (q, r) -> r.json(history.list()));
        web.route("POST", "/api/history/undo", (q, r) -> {
            long id = q.qi("id", -1);
            Map<String, Object> e;
            try {
                e = history.undo(id, f -> !(tex.isClientFile(f) && Env.clientRunning()), tex::release);
            } catch (IllegalArgumentException | IllegalStateException ex) {
                throw new ApiError(409, ex.getMessage());
            }
            tex.fileChanged(Path.of((String) e.get("file")));
            dat.fileChanged(Path.of((String) e.get("file")));
            r.json(e);
        });
    }

    static boolean pingOwn(int port) {
        try {
            HttpURLConnection c = (HttpURLConnection) URI.create("http://127.0.0.1:" + port + "/api/ping").toURL().openConnection();
            c.setConnectTimeout(300);
            c.setReadTimeout(800);
            if (c.getResponseCode() != 200) return false;
            String body = new String(c.getInputStream().readAllBytes());
            return body.contains("\"" + APP_ID + "\"");
        } catch (IOException e) {
            return false;
        }
    }

    static List<Integer> ids(String csv) {
        List<Integer> out = new java.util.ArrayList<>();
        for (String t : csv.split(",")) {
            t = t.trim();
            if (t.matches("\\d{1,9}") && out.size() < 500) out.add(Integer.parseInt(t));
        }
        return out;
    }

    static void openWindow(int port, Path data) {
        String url = "http://127.0.0.1:" + port + "/";
        // Chromium browsers that support --app windows. On this PC Edge exits at once with 0x80070002,
        // so a browser counts as working only if it is still alive (or exited with 0) after a few seconds.
        String local = System.getenv("LOCALAPPDATA");
        String[][] browsers = {
                {"C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe", "chrome-profile"},
                {"C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe", "chrome-profile"},
                {local + "\\Google\\Chrome\\Application\\chrome.exe", "chrome-profile"},
                {"C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe", "edge-profile"},
                {"C:\\Program Files\\Microsoft\\Edge\\Application\\msedge.exe", "edge-profile"}};
        for (String[] b : browsers) {
            if (!Files.isRegularFile(Path.of(b[0]))) continue;
            try {
                Process p = new ProcessBuilder(b[0], "--app=" + url, "--window-size=1600,960",
                        "--user-data-dir=" + data.resolve(b[1]), "--no-first-run", "--no-default-browser-check",
                        "--disable-features=Translate").start();
                if (!p.waitFor(3, java.util.concurrent.TimeUnit.SECONDS) || p.exitValue() == 0) return;
                System.out.println("Browser failed: " + b[0] + " exit 0x" + Integer.toHexString(p.exitValue()));
            } catch (IOException ex) {
                ex.printStackTrace();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        try {
            new ProcessBuilder("cmd", "/c", "start", "", url).start();
        } catch (IOException ex) {
            ex.printStackTrace();
        }
    }

    /** "L2J Mobius Interlude" — what the assistant is told about the server. */
    private static String serverName(Path server) {
        l2studio.core.Chronicles.Chronicle c = l2studio.core.Chronicles.of(server);
        return c == null ? "L2J" : "L2J Mobius, chronicle " + c.title();
    }
}

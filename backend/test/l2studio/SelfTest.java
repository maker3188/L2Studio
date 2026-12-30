// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio;

import acmi.l2.clientmod.io.UnrealPackage;
import l2studio.core.Config;
import l2studio.core.History;
import l2studio.dat.DatStore;
import l2studio.http.Json;
import l2studio.http.WebServer.ApiError;
import l2studio.tex.TexCodec;
import l2studio.tex.TexStore;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Self test on COPIES of real client packages (never touches the client).
 * Usage: java -cp ... l2studio.SelfTest <clientDir> <workDir>
 */
public final class SelfTest {
    static int passed, failed;
    /** A real server folder, used only as a read-only source of the stock schema files (args[3]). */
    static Path testServer;

    public static void main(String[] args) throws Exception {
        l2studio.core.Env.onlyCopies();
        if (args.length > 3) testServer = Path.of(args[3]);
        Path client = Path.of(args[0]);
        Path work = Path.of(args[1]);
        if (Files.exists(work)) deleteTree(work);
        Path fake = work.resolve("client");
        Files.createDirectories(fake.resolve("system"));
        Files.createDirectories(fake.resolve("SysTextures"));
        Files.createDirectories(fake.resolve("Textures"));
        for (String n : List.of("Icon.utx", "L2UI_CT1.utx"))
            Files.copy(client.resolve("SysTextures").resolve(n), fake.resolve("SysTextures").resolve(n));
        Path data = work.resolve("data");

        // --- json
        String js = Json.write(Map.of("a", List.of(1, "x\"y\n", true), "b", Map.of()));
        check("json roundtrip", Json.write(Json.parse(js)).equals(js));
        languages();
        l2studio.mobius.MobiusTest.run(work, SelfTest::check);
        if (args.length > 2) l2studio.dat.LearnTest.run(client, work, Path.of(args[2]), SelfTest::check);

        Files.createDirectories(data);
        Files.writeString(data.resolve("config.json"), Json.write(Map.of("clientDir", fake.toString(), "serverDir", work.toString(), "port", 7788,
                "datEngineDir", (args.length > 2 ? Path.of(args[2]).resolve("tools").resolve("L2ClientDat").resolve("dist").toString() : ""), "sandboxDir", work.resolve("sandbox-none").toString())));
        Config cfg = new Config(data.resolve("config.json"));
        cfg.load();
        History hist = new History(data);
        hist.load();
        TexStore tex = new TexStore(cfg, hist, work.resolve("cache"));
        tex.scan();

        // --- index
        Map<String, Object> icon = tex.list("SysTextures/Icon");
        Map<String, Object> ui = tex.list("SysTextures/L2UI_CT1");
        check("index Icon 5691", ((List<?>) icon.get("textures")).size() == 5691);
        check("index L2UI_CT1 1281", ((List<?>) ui.get("textures")).size() == 1281);
        check("search skill1068", tex.search("skill1068", 10).size() == 1);

        // --- decode everything
        int bad = 0, total = 0;
        for (Map<String, Object> pk : List.of(icon, ui)) {
            for (Object o : (List<?>) pk.get("textures")) {
                @SuppressWarnings("unchecked") Map<String, Object> t = (Map<String, Object>) o;
                if ("?".equals(t.get("format"))) continue;
                total++;
                try {
                    BufferedImage[] m = tex.decode((String) pk.get("key"), (String) t.get("name"));
                    if (m[0].getWidth() != (Integer) t.get("w")) bad++;
                } catch (Exception e) {
                    bad++;
                }
            }
        }
        check("decode all " + total + " textures", bad == 0);

        Path iconFile = fake.resolve("SysTextures").resolve("Icon.utx");
        Path uiFile = fake.resolve("SysTextures").resolve("L2UI_CT1.utx");
        String iconSha0 = sha(iconFile), uiSha0 = sha(uiFile);
        List<byte[]> iconRaw0 = rawAll(iconFile);

        // --- replace DXT1 icon with another icon
        BufferedImage src = tex.decode("SysTextures/Icon", "Icon.skill_i.skill1068")[0];
        Map<String, Object> e1 = tex.replace("SysTextures/Icon", "Icon.skill_i.skill1561", TexCodec.png(src));
        BufferedImage after = tex.decode("SysTextures/Icon", "Icon.skill_i.skill1561")[0];
        check("DXT1 replace looks like source (mean diff " + meanDiff(src, after) + ")", meanDiff(src, after) < 4.0);
        check("header still Lineage2Ver121", new String(Files.readAllBytes(iconFile), 0, 28, java.nio.charset.StandardCharsets.UTF_16LE).startsWith("Lineage2Ver121"));
        check("size unchanged", Files.size(iconFile) == Files.size(Path.of((String) e1.get("backup"))));
        List<byte[]> iconRaw1 = rawAll(iconFile);
        int changed = 0;
        for (int i = 0; i < iconRaw0.size(); i++) if (!java.util.Arrays.equals(iconRaw0.get(i), iconRaw1.get(i))) changed++;
        check("exactly 1 export changed (got " + changed + ")", changed == 1);

        // --- scaled (2x) accepted, wrong ratio rejected
        Map<String, Object> e2 = tex.replace("SysTextures/Icon", "Icon.skill_i.skill1561", TexCodec.png(TexCodec.scale(src, 64, 64)));
        check("2x image scaled", Boolean.TRUE.equals(e2.get("scaled")));
        boolean rejected = false;
        try {
            tex.replace("SysTextures/Icon", "Icon.skill_i.skill1561", TexCodec.png(TexCodec.scale(src, 64, 32)));
        } catch (ApiError ae) {
            rejected = ae.status == 422;
        }
        check("wrong ratio rejected 422", rejected);

        // --- RGBA8 exact
        String rgbaName = "L2UI_CT1.Misc.Misc_DF_ClanWnd_ClanTree";
        BufferedImage orig = tex.decode("SysTextures/L2UI_CT1", rgbaName)[0];
        BufferedImage gen = new BufferedImage(orig.getWidth(), orig.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < gen.getHeight(); y++)
            for (int x = 0; x < gen.getWidth(); x++) gen.setRGB(x, y, ((x * 7 & 255) << 24) | ((x & 255) << 16) | ((y * 3 & 255) << 8) | 0x40);
        tex.replace("SysTextures/L2UI_CT1", rgbaName, TexCodec.png(gen));
        BufferedImage back = tex.decode("SysTextures/L2UI_CT1", rgbaName)[0];
        check("RGBA8 replace exact", meanDiff(gen, back) == 0.0);

        // --- history + undo
        History h2 = new History(data);
        h2.load();
        check("history persisted (3 entries)", h2.list().size() == 3);
        long firstIcon = ((Number) e1.get("id")).longValue();
        hist.undo(firstIcon, f -> true, tex::release);
        tex.fileChanged(iconFile);
        check("undo Icon → original bytes", sha(iconFile).equals(iconSha0));
        long uiId = ((Number) hist.list().stream().filter(x -> String.valueOf(x.get("target")).contains("ClanTree")).findFirst().orElseThrow().get("id")).longValue();
        hist.undo(uiId, f -> true, tex::release);
        tex.fileChanged(uiFile);
        check("undo L2UI_CT1 → original bytes", sha(uiFile).equals(uiSha0));
        boolean twice = false;
        try {
            hist.undo(firstIcon, f -> true, tex::release);
        } catch (IllegalStateException ise) {
            twice = true;
        }
        check("second undo refused", twice);
        check("decode after undo works", tex.decode("SysTextures/Icon", "Icon.skill_i.skill1561")[0].getWidth() == 32);

        configTests(work);
        projectTests(work);
        packTests(work, client);

        // --- DAT (bridge process + patched L2ClientDat engine), on copies
        if (args.length > 2) datTests(client, fake, work, Path.of(args[2]), cfg, hist, tex);
        else System.out.println("  skip DAT (no studio root argument)");

        System.out.println();
        System.out.println("PASSED " + passed + ", FAILED " + failed);
        deleteTree(work);
        System.exit(failed == 0 ? 0 : 1);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> firstRow(DatStore dat, String file, String q) throws Exception {
        Map<String, Object> r = dat.rows(file, q, null, false, false, 0, 5);
        List<Map<String, Object>> rows = (List<Map<String, Object>>) r.get("rows");
        return rows.isEmpty() ? null : rows.get(0);
    }

    @SuppressWarnings("unchecked")
    static String val(DatStore dat, String file, String q, String field) throws Exception {
        List<String> cols = (List<String>) dat.open(file).get("columns");
        Map<String, Object> row = firstRow(dat, file, q);
        return row == null ? null : ((List<String>) row.get("vals")).get(cols.indexOf(field));
    }

    @SuppressWarnings("unchecked")
    static void datTests(Path client, Path fake, Path work, Path studioRoot, Config cfg, History hist, TexStore tex) throws Exception {
        Path sys = fake.resolve("system");
        for (String n : List.of("weapongrp.dat", "itemname-e.dat", "mobskillanimgrp.dat", "npcname-e.dat", "npcgrp.dat", "skillname-e.dat", "skillgrp.dat", "Recipe-c.dat"))
            Files.copy(client.resolve("system").resolve(n), sys.resolve(n));
        Files.createDirectories(work.resolve("dat-bridge"));
        Files.copy(studioRoot.resolve("dat-bridge").resolve("dat-bridge.jar"), work.resolve("dat-bridge").resolve("dat-bridge.jar"));
        DatStore dat = new DatStore(cfg, hist, work);
        String wSha = sha(sys.resolve("weapongrp.dat")), iSha = sha(sys.resolve("itemname-e.dat")), mSha = sha(sys.resolve("mobskillanimgrp.dat"));

        check("dat files listed", ((List<?>) dat.files().get("files")).size() == 8);
        Map<String, Object> w = dat.open("weapongrp.dat");
        check("weapongrp 4060 records", ((Integer) w.get("total")) == 4060);

        // weapongrp: two-mesh weapon keeps its B block (engine <if> fix)
        Map<String, Object> vesper = firstRow(dat, "weapongrp.dat", "object_id=52");
        int vi = (Integer) vesper.get("i");
        dat.edit("weapongrp.dat", List.of(
                Map.of("op", "set", "row", vi, "field", "patt", "value", "777"),
                Map.of("op", "set", "row", vi, "field", "effB", "value", "[LineageEffect.c_u006]")));
        long wh = (Long) ((Map<String, Object>) ((List<?>) dat.save("weapongrp.dat").get("history")).get(0)).get("id");
        check("weapongrp saved: patt=777", "777".equals(val(dat, "weapongrp.dat", "object_id=52", "patt")));
        check("weapongrp saved: effB kept", "[LineageEffect.c_u006]".equals(val(dat, "weapongrp.dat", "object_id=52", "effB")));

        // mobskillanimgrp: a value equal to the record marker (engine regex fix) + duplicate row
        check("mobskill has seq_name=[skill_end]", firstRow(dat, "mobskillanimgrp.dat", "seq_name=skill_end") != null);
        int total0 = (Integer) dat.open("mobskillanimgrp.dat").get("total");
        dat.edit("mobskillanimgrp.dat", List.of(Map.of("op", "dup", "row", 0)));
        long mh = (Long) ((Map<String, Object>) ((List<?>) dat.save("mobskillanimgrp.dat").get("history")).get(0)).get("id");
        check("mobskill dup saved (+1 record)", ((Integer) dat.open("mobskillanimgrp.dat").get("total")) == total0 + 1);

        // itemname: Cyrillic in a UTF-16 field + validation
        Map<String, Object> adena = firstRow(dat, "itemname-e.dat", "id=57");
        int ai = (Integer) adena.get("i");
        boolean numRejected = false;
        try {
            dat.edit("itemname-e.dat", List.of(Map.of("op", "set", "row", ai, "field", "id", "value", "abc")));
        } catch (ApiError e) {
            numRejected = e.status == 400;
        }
        check("non-number for numeric field rejected", numRejected);
        dat.edit("itemname-e.dat", List.of(Map.of("op", "set", "row", ai, "field", "name", "value", "[Адена тест]")));
        long ih = (Long) ((Map<String, Object>) ((List<?>) dat.save("itemname-e.dat").get("history")).get(0)).get("id");
        check("itemname Cyrillic round-trip", "[Адена тест]".equals(val(dat, "itemname-e.dat", "id=57", "name")));

        // undo all -> original bytes
        for (long id : new long[]{wh, mh, ih}) {
            Map<String, Object> e = hist.undo(id, f -> true, f -> { });
            dat.fileChanged(Path.of((String) e.get("file")));
        }
        check("undo weapongrp → original bytes", sha(sys.resolve("weapongrp.dat")).equals(wSha));
        check("undo mobskillanimgrp → original bytes", sha(sys.resolve("mobskillanimgrp.dat")).equals(mSha));
        check("undo itemname → original bytes", sha(sys.resolve("itemname-e.dat")).equals(iSha));
        datPackTests(client, work, cfg);
        check("after undo: Adena back", "[Adena]".equals(val(dat, "itemname-e.dat", "id=57", "name")));

        // --- link: synthetic server (serverDir = work) + client copies above
        Path gd = work.resolve("game").resolve("data");
        Path items = gd.resolve("stats").resolve("items");
        Files.createDirectories(items.resolve("custom"));
        Files.createDirectories(gd.resolve("multisell"));
        Files.createDirectories(gd.resolve("stats").resolve("npcs"));
        Files.writeString(items.resolve("00000-00099.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <list>
                	<item id="1" type="Weapon" name="Short Sword">
                		<set name="icon" val="icon.weapon_small_sword_i00" />
                		<stats><stat type="pAtk">8</stat></stats>
                	</item>
                	<item id="57" type="EtcItem" name="Adena">
                		<set name="icon" val="icon.etc_adena_i00" />
                		<skills><skill id="28" level="2" /><skill id="777" level="1" /></skills>
                	</item>
                	<item id="999999" type="Weapon" name="Studio Test Blade">
                		<set name="icon" val="icon.weapon_small_sword_i00" />
                	</item>
                </list>
                """);
        Files.writeString(items.resolve("custom").resolve("my.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <list>
                	<!-- keep me -->
                	<item id="1" type="Weapon" name="Short Sword">
                		<set name="icon" val="icon.weapon_small_sword_i00" />
                		<stats>
                			<stat type="pAtk">8</stat>
                		</stats>
                	</item>
                </list>
                """);
        Files.writeString(gd.resolve("multisell").resolve("900.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <list><item><ingredient id="57" count="100" /><production id="888888" count="1" /></item>
                <item><ingredient id="57" count="5" /><production id="1" count="1" /></item></list>
                """);
        Files.writeString(gd.resolve("stats").resolve("npcs").resolve("t.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <list><npc id="20001" level="5" type="Monster" name="Test Wolf">
                <parameters><minions name="Privates"><npc id="20002" count="2" /><npc id="777777" count="1" /></minions>
                <skill name="DDMagic" id="4416" level="2" /></parameters>
                <stats><vitals hp="100.123456" mp="50" /></stats>
                <skillList><skill id="4416" level="2" /><skill id="9999" level="1" /><skill id="4416" level="5" /></skillList>
                <dropLists><drop>
                <group chance="50"><item id="1" min="1" max="1" chance="10" /></group></drop></dropLists></npc>
                <npc id="20002" level="3" type="Monster" name="Test Pup" />
                <npc id="900002" level="1" type="Folk" name="Looks Like Wolf" displayId="20001" />
                <npc id="900003" level="80" type="Folk" name="Fake Guy"><fakePlayer classId="1" /></npc>
                </list>
                """);
        Files.createDirectories(gd.resolve("stats").resolve("npcs").resolve("custom"));
        Files.writeString(gd.resolve("stats").resolve("npcs").resolve("custom").resolve("c.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <list><npc id="900001" level="1" type="Folk" name="My Custom Npc" /></list>
                """);
        Files.createDirectories(gd.resolve("stats").resolve("skills"));
        Files.writeString(gd.resolve("stats").resolve("skills").resolve("s.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <list><skill id="4416" levels="2" name="Race"><!-- x --></skill>
                <skill id="28" levels="3" name="Aggression" enchantGroup1="1" enchantGroup4="1">
                	<table name="#castRange">400 500 600</table>
                	<table name="#e1">900 901 902 903 904</table>
                	<icon>icon.skill0028</icon>
                	<operateType>A2</operateType>
                	<castRange>#castRange</castRange>
                	<hitTime>700</hitTime>
                	<enchant1 name="castRange">#e1</enchant1>
                	<effects><effect name="TargetMe" /></effects>
                </skill>
                <skill id="999001" levels="1" name="Studio Only Skill"><operateType>P</operateType></skill></list>
                """);
        Files.writeString(gd.resolve("EnchantSkillGroups.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <list><group id="1"><enchant level="1" /><enchant level="2" /><enchant level="3" /><enchant level="4" /><enchant level="5" />
                <enchant level="6" /><enchant level="7" /><enchant level="8" /><enchant level="9" /><enchant level="10" />
                <enchant level="11" /><enchant level="12" /><enchant level="13" /><enchant level="14" /><enchant level="15" />
                <enchant level="16" /><enchant level="17" /><enchant level="18" /><enchant level="19" /><enchant level="20" />
                <enchant level="21" /><enchant level="22" /><enchant level="23" /><enchant level="24" /><enchant level="25" />
                <enchant level="26" /><enchant level="27" /><enchant level="28" /><enchant level="29" /><enchant level="30" /></group></list>
                """);
        Path players = gd.resolve("stats").resolve("players");
        Files.createDirectories(players.resolve("skillTrees"));
        Files.writeString(players.resolve("classList.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <list><class classId="4" name="Human Knight" parentClassId="0" /></list>
                """);
        Files.writeString(players.resolve("skillTrees").resolve("k.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <list><skillTree type="classSkillTree" classId="4" parentClassId="0">
                <skill skillName="Aggression" skillId="28" skillLevel="1" getLevel="24" learnedByNpc="true" />
                <skill skillName="Aggression" skillId="28" skillLevel="5" getLevel="28" learnedByNpc="true" />
                </skillTree></list>
                """);
        Files.createDirectories(gd.resolve("spawns"));
        Files.writeString(gd.resolve("spawns").resolve("s.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <list><spawn zone="z1"><npc id="20001" count="3" respawnDelay="60" /><npc id="888888" count="1" /></spawn>
                <spawn name="Fixed"><npc id="20002" x="1" y="2" z="3" /></spawn></list>
                """);
        l2studio.link.ItemIndex idx = new l2studio.link.ItemIndex(cfg, dat, tex);
        Map<String, Object> sum = idx.check("", 0, 0);
        Map<String, Integer> counts = new java.util.HashMap<>();
        for (Map<String, Object> s : (List<Map<String, Object>>) sum.get("summary")) counts.put((String) s.get("code"), (Integer) s.get("count"));
        check("link: server-only item → no client name", counts.get("NO_CLIENT_NAME") == 1);
        // 999999 (nowhere) + 57 (etcitemgrp.dat is not copied into the fake client)
        check("link: missing client graphics found", counts.get("NO_CLIENT_GRP") == 2);
        check("link: multisell → missing item id", counts.get("REF_MISSING") == 1);
        Map<String, Object> card = idx.card(1);
        check("link: icons checked, Short Sword icon found", Boolean.TRUE.equals(sum.get("iconsChecked"))
                && ((List<Map<String, Object>>) card.get("problems")).stream().noneMatch(p -> "ICON_MISSING".equals(p.get("code"))));
        Map<String, Object> srv = (Map<String, Object>) card.get("srv");
        check("link: custom overrides base", Boolean.TRUE.equals(srv.get("custom")) && "stats/items/00000-00099.xml".equals(srv.get("overrides")));
        check("link: client side joined (weapongrp)", "weapongrp.dat".equals(((Map<String, Object>) card.get("cli")).get("grpFile")));
        List<Map<String, Object>> used = (List<Map<String, Object>>) card.get("used");
        check("link: usage = multisell + drop", used.size() == 2);
        check("link: drop chance group×item = 5%", used.stream().anyMatch(u -> String.valueOf(u.get("detail")).contains("шанс 5%")));
        Map<String, Object> lst = idx.list("Studio Test", "", "", 0, 10);
        check("link: search by server name", ((Integer) lst.get("total")) == 1);
        check("link: minion <npc> does not hide the drop owner name",
                ((List<Map<String, Object>>) idx.card(1).get("used")).stream().anyMatch(u -> String.valueOf(u.get("owner")).contains("Test Wolf")));

        // --- NPC index
        l2studio.link.NpcIndex npcIdx = new l2studio.link.NpcIndex(cfg, dat, idx);
        Map<String, Integer> npcC = new java.util.HashMap<>();
        for (Map<String, Object> s : (List<Map<String, Object>>) npcIdx.check("", 0, 0).get("summary")) npcC.put((String) s.get("code"), (Integer) s.get("count"));
        check("npc: custom NPC without client model/name found", npcC.get("NO_CLIENT_GRP") == 1 && npcC.get("NO_CLIENT_NAME") == 1);
        // 900002 shows client 20001 (another name there -> only the info NAME_DIFF), 900003 is drawn as a player
        check("npc: fake player and displayId → no errors/warnings", ((List<?>) npcIdx.card(900003).get("problems")).isEmpty()
                && ((List<Map<String, Object>>) npcIdx.card(900002).get("problems")).stream().allMatch(p -> "info".equals(p.get("sev"))));
        check("npc: missing minion", npcC.get("MINION_MISSING") == 1);
        check("npc: missing skill + bad level", npcC.get("SKILL_MISSING") == 2);
        check("npc: spawn of unknown NPC", npcC.get("SPAWN_MISSING") == 1);
        Map<String, Object> wolf = npcIdx.card(20001);
        check("npc card: 3 in world, minions 2, skills 3+1 AI, drop 5%", ((Integer) wolf.get("spawnCount")) == 3
                && ((List<?>) wolf.get("minions")).size() == 2 && ((List<?>) wolf.get("skills")).size() == 4
                && ((List<Map<String, Object>>) wolf.get("drops")).get(0).get("chance").equals("5%"));
        check("npc card: client model joined", ((Map<String, Object>) wolf.get("cli")).get("className") != null
                && ((List<List<String>>) ((Map<String, Object>) wolf.get("srv")).get("stats")).get(0).get(1).equals("100.12"));
        check("npc card: displayId → client row of 20001", Integer.valueOf(20001).equals(((Map<String, Object>) npcIdx.card(900002).get("cli")).get("clientId")));
        check("npc: search by name + group filter", ((Integer) npcIdx.list("test", "monster", "", 0, 10).get("total")) == 2);
        l2studio.link.NpcEditor npcEd = new l2studio.link.NpcEditor(npcIdx, hist);
        Path tXml = gd.resolve("stats").resolve("npcs").resolve("t.xml");
        String tSha = sha(tXml);
        Map<String, Object> nx = npcEd.read(20001);
        List<Map<String, Object>> nxa = (List<Map<String, Object>>) nx.get("attrs");
        check("npc xml: attrs by path, drops, skills", nxa.stream().anyMatch(x -> "@level".equals(x.get("path")) && "5".equals(x.get("value")))
                && nxa.stream().anyMatch(x -> "stats/vitals@hp".equals(x.get("path")))
                && nxa.stream().anyMatch(x -> "parameters/minions/npc[1]@id".equals(x.get("path")) && "777777".equals(x.get("value")))
                && ((List<?>) ((Map<String, Object>) nx.get("drops")).get("groups")).size() == 1 && ((List<?>) nx.get("skills")).size() == 3);
        Map<String, Object> nup = npcEd.update(20001, Map.of(
                "attrs", Map.of("@level", "7", "stats/vitals@hp", "200"),
                "drops", Map.of("groups", List.of(Map.of("chance", "60", "items", List.of(Map.of("id", "1", "min", "1", "max", "2", "chance", "50")))),
                        "spoil", List.of(Map.of("id", "1", "min", "1", "max", "1", "chance", "5"))),
                "skills", List.of(Map.of("id", "4416", "level", "2"))));
        String tx1 = Files.readString(tXml);
        Map<String, Object> nx2 = npcEd.read(20001);
        check("npc edit: level, hp, drop group, spoil, skills; other NPCs untouched", tx1.contains("<npc id=\"20001\" level=\"7\"")
                && tx1.contains("hp=\"200\"") && tx1.contains("<group chance=\"60\">") && tx1.contains("<spoil>")
                && ((List<?>) nx2.get("skills")).size() == 1 && tx1.contains("<npc id=\"20002\" level=\"3\" type=\"Monster\" name=\"Test Pup\" />"));
        int npcRefused = 0;
        for (Map<String, Object> badBody : List.<Map<String, Object>>of(Map.of("attrs", Map.of("@id", "5")),
                Map.of("drops", Map.of("spoil", List.of(Map.of("id", "1", "min", "1", "max", "1", "chance", "150")))),
                Map.of("drops", Map.of("spoil", List.of(Map.of("id", "1", "min", "3", "max", "1", "chance", "1")))),
                Map.of("skills", List.of(Map.of("id", "4416", "level", "x"))))) {
            try {
                npcEd.update(20001, badBody);
            } catch (ApiError e) {
                if (e.status == 400) npcRefused++;
            }
        }
        check("npc edit: id change, chance>100, min>max, bad level refused", npcRefused == 4);
        hist.undo(((Number) ((Map<String, Object>) nup.get("history")).get("id")).longValue(), f -> true, f -> { });
        check("npc edit: undo → original bytes", sha(tXml).equals(tSha));
        // --- shops
        Files.createDirectories(gd.resolve("buylists"));
        Files.writeString(gd.resolve("buylists").resolve("1.xml"), "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\r\n<list>\r\n\t<npcs>\r\n\t\t<npc>20002</npc>\r\n\t</npcs>\r\n\t<item id=\"1\" price=\"5\" />\r\n</list>\r\n");
        Files.writeString(gd.resolve("multisell").resolve("901.xml"), "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<list><item><ingredient id=\"57\" count=\"1\" /><production id=\"1\" count=\"1\" /><Str val=\"1\" /></item></list>\n");
        l2studio.link.ShopStudio shops = new l2studio.link.ShopStudio(npcIdx, hist);
        check("shops: list by item and npc", ((Integer) shops.list("", "item:57").get("total")) == 2 && ((Integer) shops.list("buylist", "npc:20002").get("total")) == 1);
        Path ms = gd.resolve("multisell").resolve("900.xml");
        String msSha = sha(ms);
        Map<String, Object> msr = shops.read("multisell", "900.xml");
        List<Map<String, Object>> mse = (List<Map<String, Object>>) msr.get("entries");
        check("shops: multisell read", mse.size() == 2 && Boolean.TRUE.equals(msr.get("editable")));
        Map<String, Object> msSaved = shops.save("multisell", "900.xml", Map.of("npcs", List.of(20001),
                "entries", List.of(Map.of("ingredients", List.of(Map.of("id", "57", "count", "200")), "productions", List.of(Map.of("id", "1", "count", "1"))))), (String) msr.get("hash"));
        String ms1 = Files.readString(ms);
        check("shops: multisell saved (npc bound, count changed, names as comments)", ms1.contains("<npc>20001</npc>") && ms1.contains("<ingredient count=\"200\" id=\"57\" />")
                && ((List<?>) shops.read("multisell", "900.xml").get("entries")).size() == 1);
        Path bl = gd.resolve("buylists").resolve("1.xml");
        String blSha = sha(bl);
        Map<String, Object> blr = shops.read("buylist", "1.xml");
        Map<String, Object> blSaved = shops.save("buylist", "1.xml", Map.of("npcs", List.of(20002),
                "entries", List.of(Map.of("id", "1", "price", "7"), Map.of("id", "57"))), (String) blr.get("hash"));
        String bl1 = Files.readString(bl);
        check("shops: buylist saved, CRLF kept, price optional", bl1.contains("<item id=\"1\" price=\"7\" />") && bl1.contains("<item id=\"57\" />") && bl1.contains("\r\n"));
        int shopBad = 0;
        for (Object[] t : new Object[][] {{"buylist", "1.xml", Map.of("entries", List.of(Map.of("id", "1", "price", "x")))},
                {"multisell", "900.xml", Map.of("entries", List.of(Map.of("ingredients", List.of(Map.of("id", "57", "count", "1")))))},
                {"multisell", "../x.xml", Map.of()}}) {
            try {
                shops.save((String) t[0], (String) t[1], (Map<String, Object>) t[2], "");
            } catch (ApiError e) {
                if (e.status == 400) shopBad++;
            }
        }
        boolean roShop = !Boolean.TRUE.equals(shops.read("multisell", "901.xml").get("editable"));
        try {
            shops.save("multisell", "901.xml", Map.of("entries", List.of()), "");
            roShop = false;
        } catch (ApiError e) {
            roShop = roShop && e.status == 409;
        }
        check("shops: bad price, no production, bad path refused; unknown tags → read-only", shopBad == 3 && roShop);
        hist.undo(((Number) ((Map<String, Object>) msSaved.get("history")).get("id")).longValue(), f -> true, f -> { });
        hist.undo(((Number) ((Map<String, Object>) blSaved.get("history")).get("id")).longValue(), f -> true, f -> { });
        Files.delete(gd.resolve("multisell").resolve("901.xml"));
        check("shops: undo → original bytes", sha(ms).equals(msSha) && sha(bl).equals(blSha));
        // --- drop simulator (port of Mobius NpcTemplate.calculateDrops), fixture NPC 20001 is level 5
        Path ratesIni = work.resolve("game").resolve("config").resolve("Rates.ini");
        String rates0 = Files.isRegularFile(ratesIni) ? Files.readString(ratesIni) : null;
        Files.createDirectories(ratesIni.getParent());
        l2studio.link.DropSim sim = new l2studio.link.DropSim(cfg, npcIdx, npcEd);
        Map<String, Object> three = Map.of("groups", List.of(Map.of("chance", "100", "items", List.of(
                Map.of("id", "1", "min", "1", "max", "1", "chance", "10"),
                Map.of("id", "999999", "min", "1", "max", "1", "chance", "10"),
                Map.of("id", "57", "min", "1", "max", "1", "chance", "10")))), "items", List.of(),
                "spoil", List.of(Map.of("id", "1", "min", "2", "max", "4", "chance", "10")));
        java.util.function.BiFunction<Map<String, Object>, String, Double> per = (res, key) -> ((List<Map<String, Object>>) res.get("rows")).stream()
                .filter(x -> key.equals(x.get("kind") + ":" + x.get("id"))).map(x -> (Double) x.get("perKill")).findFirst().orElse(0d);
        Files.writeString(ratesIni, "DeathDropChanceMultiplier = 1\nDropMaxOccurrencesNormal = 2\n");
        Map<String, Object> x1 = sim.run(Map.of("npcId", 20001, "kills", 40000, "seed", 7, "drops", three));
        check("drop sim x1: one item per group, cumulative chances 10% / 18% / 21.6%", ((Integer) x1.get("maxItemsPerKill")) == 1
                && Math.abs(per.apply(x1, "drop:1") - 0.10) < 0.01 && Math.abs(per.apply(x1, "drop:999999") - 0.18) < 0.012
                && Math.abs(per.apply(x1, "drop:57") - 0.216) < 0.012);
        Files.writeString(ratesIni, "DeathDropChanceMultiplier = 5\nSpoilDropChanceMultiplier = 3\nDropMaxOccurrencesNormal = 2\n");
        Map<String, Object> x5 = sim.run(Map.of("npcId", 20001, "kills", 40000, "seed", 7, "drops", three, "spoil", true));
        check("drop sim x5: each item rolls 50%, Mobius occurrence limit does not cap at custom rates (3 items seen)",
                Math.abs(per.apply(x5, "drop:1") - 0.5) < 0.015 && ((Integer) x5.get("maxItemsPerKill")) == 3);
        check("drop sim: spoil ×3 → 30%, amount 2–4", Math.abs(per.apply(x5, "spoil:1") - 0.30) < 0.012
                && ((List<Map<String, Object>>) x5.get("rows")).stream().filter(x -> "spoil".equals(x.get("kind"))).allMatch(x -> ((Long) x.get("min")) >= 2 && ((Long) x.get("max")) <= 4));
        Map<String, Object> gap = sim.run(Map.of("npcId", 20001, "kills", 40000, "seed", 7, "drops", three, "playerLevel", 25));
        check("drop sim: player 20 levels above → items and adena at 10% of normal", Math.abs(per.apply(gap, "drop:1") - 0.05) < 0.01
                && Math.abs(per.apply(gap, "drop:57") - 0.05) < 0.01);
        Map<String, Object> missing = sim.run(Map.of("npcId", 20001, "kills", 10, "drops", Map.of("groups", List.of(), "items",
                List.of(Map.of("id", "424242", "min", "1", "max", "1", "chance", "100")), "spoil", List.of())));
        check("drop sim: item missing on server is skipped like the server does", ((List<?>) missing.get("skipped")).contains("424242"));
        Map<String, Object> whereRes = sim.where(Map.of("itemId", 1, "kills", 5000));
        List<?> whRows = (List<?>) whereRes.get("rows");
        check("where to farm: item 1 is found on the wolf with its nominal chance", whRows.size() == 1
                && ((Number) ((Map<?, ?>) whRows.get(0)).get("npcId")).intValue() == 20001
                && Math.abs(((Number) ((Map<?, ?>) whRows.get(0)).get("nominal")).doubleValue() - 5) < 0.001
                && ((Number) ((Map<?, ?>) whRows.get(0)).get("spawns")).intValue() == 3);
        check("farm calc: p=1% one item → 69 / 230 / 459 kills (geometric)", l2studio.link.DropSim.killsFor(0.01, 1, 1, 0.5) == 69
                && l2studio.link.DropSim.killsFor(0.01, 1, 1, 0.9) == 230 && l2studio.link.DropSim.killsFor(0.01, 1, 1, 0.99) == 459);
        check("farm calc: 100% drop of 3 pieces per kill, need 10 → 4 kills; never-drop → -1",
                l2studio.link.DropSim.killsFor(1, 3, 10, 0.5) == 4 && l2studio.link.DropSim.killsFor(0, 1, 1, 0.5) == -1);
        long big = l2studio.link.DropSim.killsFor(0.1, 1, 200, 0.5);
        check("farm calc: 200 pieces at 10% (normal branch) ≈ 2000 kills", big > 1950 && big < 2060);
        Map<String, Object> whereNeed = sim.where(Map.of("itemId", 1, "kills", 5000, "need", 3));
        check("where to farm: rows carry kills for 50/90/99%", ((Map<?, ?>) ((List<?>) whereNeed.get("rows")).get(0)).get("kills90") instanceof Long);
        if (rates0 == null) Files.delete(ratesIni);
        else Files.writeString(ratesIni, rates0);

        // --- skill index
        l2studio.link.SkillIndex skIdx = new l2studio.link.SkillIndex(cfg, dat, tex, idx, npcIdx);
        Map<String, Integer> skC = new java.util.HashMap<>();
        for (Map<String, Object> s : (List<Map<String, Object>>) skIdx.check("", 0, 0).get("summary")) skC.put((String) s.get("code"), (Integer) s.get("count"));
        check("skill: server-only skill → not in client", skC.get("NO_CLIENT") == 1);
        check("skill: enchant route 4 missing in client (route 1 present)", skC.get("ENCHANT_MISSING") == 1);
        check("skill: tree level 5 of a 3-level skill + item → unknown skill", skC.get("REF_MISSING") == 2);
        check("skill: no missing levels for 28 / 4416", skC.get("LEVELS_MISSING") == 0);
        Map<String, Object> agg = skIdx.card(28, 2);
        List<List<String>> props2 = (List<List<String>>) ((Map<String, Object>) agg.get("srv")).get("props");
        check("skill card: #table value at level 2", props2.stream().anyMatch(p -> p.get(0).equals("castRange") && p.get(1).equals("500") && p.get(2).equals("#castRange")));
        List<List<String>> props105 = (List<List<String>>) ((Map<String, Object>) skIdx.card(28, 105).get("srv")).get("props");
        check("skill card: enchant 105 → enchant1 table, entry 5", props105.stream().anyMatch(p -> p.get(0).equals("castRange") && p.get(1).equals("904") && p.get(3).equals("1")));
        List<Map<String, Object>> skUsed = (List<Map<String, Object>>) agg.get("used");
        check("skill card: learned by Human Knight, used by Adena", skUsed.stream().anyMatch(u -> "Human Knight".equals(u.get("owner")))
                && skUsed.stream().anyMatch(u -> "item".equals(u.get("kind")) && Integer.valueOf(57).equals(u.get("linkId"))));
        check("skill card: levels 1-3 + route 1 (30) + route 4 (30)", ((List<?>) agg.get("levelList")).size() >= 63);
        // --- html studio
        Path hd = gd.resolve("html");
        Files.createDirectories(hd.resolve("merchant"));
        Files.createDirectories(hd.resolve("common"));
        String page = "<html><body>Hi<br>\r\n<a action=\"bypass npc_%objectId%_Chat 1\">x</a>"
                + "<a action=\"bypass -h npc_%objectId%_multisell 900\">m</a><a action=\"bypass -h npc_%objectId%_multisell 4242\">bad</a>"
                + "<a action=\"bypass npc_%objectId%_Link common/x.htm\">l</a><a action=\"bypass npc_%objectId%_Link common/nope.htm\">l2</a>"
                + "<img src=\"icon.etc_adena_i00\" width=32 height=32><img src=\"Nope.Nothing\" width=1 height=1>"
                + "<button value=\"B\" action=\"bypass Script X\" width=40 height=20 back=\"\" fore=\"\">"
                + "<table><tr><td>a</table></body></html>\r\n";
        Files.writeString(hd.resolve("merchant").resolve("30001.htm"), page);
        Files.writeString(hd.resolve("merchant").resolve("30001-1.htm"), "<html><body>one</body></html>");
        Files.writeString(hd.resolve("common").resolve("x.htm"), "<html><body>x</body></html>");
        l2studio.link.HtmlStudio hs = new l2studio.link.HtmlStudio(cfg, hist, tex);
        check("html: list", ((Integer) hs.list("", 0, 10).get("total")) == 3 && ((Integer) hs.list("30001", 0, 10).get("total")) == 2);
        Map<String, Object> hf = hs.read("merchant/30001.htm", -1);
        List<Map<String, Object>> hi = (List<Map<String, Object>>) hf.get("issues");
        java.util.function.Function<String, Long> hc = code -> hi.stream().filter(i -> code.equals(i.get("code"))).count();
        check("html lint: missing multisell + missing html link", hc.apply("LINK_MISSING") == 2);
        check("html lint: Chat 1 → 30001-1.htm found, link opens it", ((List<Map<String, Object>>) hf.get("links")).stream()
                .anyMatch(l -> "chat".equals(l.get("kind")) && Boolean.TRUE.equals(l.get("ok")) && "merchant/30001-1.htm".equals(l.get("path"))));
        check("html lint: texture missing in client (1), real icon fine", hc.apply("TEXTURE_MISSING") == 1);
        check("html lint: unclosed tr + td", hc.apply("UNCLOSED") == 2 && Boolean.TRUE.equals(hf.get("crlf")) && Integer.valueOf(30001).equals(hf.get("npcId")));
        check("html lint: over 17200 chars", ((List<?>) hs.lint("<html>" + "x".repeat(17300) + "</html>", "a.htm").get("issues")).stream()
                .anyMatch(i -> "TOO_LONG".equals(((Map<String, Object>) i).get("code"))));
        String h0 = sha(hd.resolve("merchant").resolve("30001.htm"));
        Map<String, Object> hsv = hs.save("merchant/30001.htm", ((String) hf.get("text")).replace("Hi", "Hello"), (String) hf.get("hash"));
        byte[] hb = Files.readAllBytes(hd.resolve("merchant").resolve("30001.htm"));
        String hbs = new String(hb, java.nio.charset.StandardCharsets.UTF_8);
        check("html save: edited, CRLF kept", hbs.contains("Hello") && hbs.contains("\r\n") && !hbs.replace("\r\n", "").contains("\n"));
        boolean stale = false;
        try {
            hs.save("merchant/30001.htm", "<html></html>", (String) hf.get("hash"));
        } catch (l2studio.http.WebServer.ApiError e) {
            stale = e.getMessage().contains("изменён");
        }
        check("html save: stale hash refused (file changed after open)", stale);
        boolean badPath = false;
        try {
            hs.read("../../../outside.txt", -1);
        } catch (l2studio.http.WebServer.ApiError e) {
            badPath = true;
        }
        check("html: path outside html/ refused", badPath);
        hist.undo(((Number) ((Map<String, Object>) hsv.get("history")).get("id")).longValue(), f -> true, f -> { });
        check("html undo → original bytes", sha(hd.resolve("merchant").resolve("30001.htm")).equals(h0));
        // --- server / db guards
        l2studio.server.Secrets sec5 = new l2studio.server.Secrets(cfg);
        l2studio.server.ServerCtl ctl5 = new l2studio.server.ServerCtl(cfg, work.resolve("data"), sec5);
        l2studio.server.DbCtl db5 = new l2studio.server.DbCtl(sec5, ctl5, work.resolve("data"));
        try (java.net.ServerSocket fakeDb = new java.net.ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))) {
            Path dbt = work.resolve("dbt"), dbIni = dbt.resolve("server").resolve("game").resolve("config");
            Files.createDirectories(dbIni);
            Files.writeString(dbIni.resolve("Database.ini"), "URL = jdbc:mysql://127.0.0.1:" + fakeDb.getLocalPort() + "/x\n");
            Files.writeString(dbt.resolve("config.json"), Json.write(Map.of("serverDir", dbt.resolve("server").toString(), "autoDetect", false)));
            Config cfgDb = new Config(dbt.resolve("config.json"));
            cfgDb.load();
            l2studio.server.ServerCtl ctlDb = new l2studio.server.ServerCtl(cfgDb, dbt, new l2studio.server.Secrets(cfgDb));
            boolean up = true;
            for (int i = 0; i < 5; i++) up &= ctlDb.dbUp();
            fakeDb.setSoTimeout(300);
            int seen = 0;
            try {
                while (true) {
                    fakeDb.accept().close();
                    seen++;
                }
            } catch (java.net.SocketTimeoutException done) {
                // no more connections
            }
            check("database status: five questions make one connection (no \"Aborted connection\" in its log)", up && seen == 1);
        }
        String[] badSql = {"DROP TABLE characters", "select 1; select 2", "select 1 -- x", "select * from t into outfile 'x'",
                "update characters set level=1", "delete from characters", "truncate characters"};
        int refused = 0;
        for (String q5 : badSql) {
            try {
                db5.query(q5, false, false);
            } catch (ApiError e) {
                if (e.status == 400) refused++;
            }
        }
        check("db console: DDL / two statements / comments / files / unconfirmed writes refused (7)", refused == 7);
        Path bdir = work.resolve("data").resolve("db-backups");
        Files.createDirectories(bdir);
        for (String f : new String[] {"d-1-auto.sql", "d-2-auto.sql", "d-3-auto.sql", "d-4-manual.sql", "d-5-до-восстановления.sql"}) {
            Files.writeString(bdir.resolve(f), "x");
        }
        long t0 = System.currentTimeMillis();
        for (int i = 1; i <= 3; i++) bdir.resolve("d-" + i + "-auto.sql").toFile().setLastModified(t0 - (4 - i) * 60_000L);
        l2studio.server.AutoBackup ab5 = new l2studio.server.AutoBackup(db5, work.resolve("data"));
        Map<String, Object> abSt = ab5.set(Map.of("keep", 2, "intervalHours", 500));
        ab5.rotate();
        check("autobackup: interval clamped, only the oldest *-auto.sql beyond keep deleted, manual copies untouched",
                ((Number) abSt.get("intervalHours")).intValue() == 168 && !Files.exists(bdir.resolve("d-1-auto.sql"))
                        && Files.exists(bdir.resolve("d-2-auto.sql")) && Files.exists(bdir.resolve("d-3-auto.sql"))
                        && Files.exists(bdir.resolve("d-4-manual.sql")) && Files.exists(bdir.resolve("d-5-до-восстановления.sql")));
        Files.delete(work.resolve("data").resolve("auto-backup.json"));
        for (String f : new String[] {"d-2-auto.sql", "d-3-auto.sql", "d-4-manual.sql", "d-5-до-восстановления.sql"}) Files.delete(bdir.resolve(f));
        Map<String, Object> rd = new l2studio.link.Readiness(null, null, null, null, null, null, null, null, null, ctl5, ab5, null).run();
        List<Map<String, Object>> rdSec = (List<Map<String, Object>>) rd.get("sections");
        check("readiness: sections that cannot run are skipped (never green), no copies → warning, overall not ok",
                rdSec.size() == 11 && !"ok".equals(rd.get("overall")) && "warn".equals(rdSec.get(0).get("status"))
                        && rdSec.stream().filter(x -> "skip".equals(x.get("status"))).count() >= 8);
        boolean noName = false;
        try {
            ctl5.start("nope");
        } catch (ApiError e) {
            noName = e.status == 400;
        }
        check("server: unknown service refused", noName);
        Path cfgDir = work.resolve("game").resolve("config");
        Files.createDirectories(cfgDir);
        String ini0 = "# Experience multiplier\r\nRateXp = 55\r\n\r\n# Drop\r\n# second line\r\nRateDrop=1\r\n";
        Files.writeString(cfgDir.resolve("Rates.ini"), ini0);
        Files.writeString(cfgDir.resolve("Database.ini"), "Password = secret\r\n");
        l2studio.link.ConfigStudio cs = new l2studio.link.ConfigStudio(cfg, hist);

        // --- lab dossiers: boss + siege on the tiny test data
        Files.createDirectories(gd.resolve("instances"));
        Files.writeString(gd.resolve("instances").resolve("t.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <instance id="900"><activityTime val="30" /><exitPoint x="1" y="2" z="3" />
                <reenter additionStyle="NONE"><reset day="Wednesday" hour="6" minute="30" /></reenter>
                <spawnlist><group name="g"><npc id="20001" x="1" y="1" z="1" heading="0" /><npc id="888999" x="1" y="1" z="1" heading="0" /></group></spawnlist></instance>
                """);
        l2studio.link.BossDossier bd = new l2studio.link.BossDossier(cfg, npcIdx, cs, shops, null);
        Map<String, Object> dos = bd.dossier(20001);
        String dosChecks = String.valueOf(dos.get("checks"));
        check("boss dossier: non-boss noted, instance found, unknown NPC in the instance spawnlist is an error, DB down is tolerated",
                dosChecks.contains("Это не босс") && dosChecks.contains("видов NPC из spawnlist нет на сервере")
                        && ((List<?>) dos.get("instances")).size() == 1 && dosChecks.contains("База данных не запущена"));
        Files.writeString(cfg.serverDir().resolve("game").resolve("config").resolve("Siege.ini"),
                "SiegeCycle = 2\nSiegeLength = 120\nTestcFlameTower1=0,0,0,20001,555\nTestcMaxMercenaries = 100\n");
        Files.writeString(cfg.serverDir().resolve("game").resolve("config").resolve("SiegeSchedule.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <list><schedule castleId="1" castleName="Testc" siegeEnabled="true" day="SUNDAY" hour="16" maxConcurrent="5" /></list>
                """);
        l2studio.link.SiegeDossier sd = new l2studio.link.SiegeDossier(cfg, npcIdx, cs, null);
        Map<String, Object> sg = sd.all();
        List<?> castles = (List<?>) sg.get("castles");
        String sgChecks = castles.isEmpty() ? "" : String.valueOf(((Map<?, ?>) castles.get(0)).get("checks"));
        check("siege dossier: tower resolved, missing trap zone / battlefield / castle NPC spawn file are reported, calendar built",
                castles.size() == 1 && sgChecks.contains("зона ловушки 555") && sgChecks.contains("Нет SiegeZone") && sgChecks.contains("Нет файла спауна")
                        && !((List<?>) sg.get("calendar")).isEmpty()
                        && "Test Wolf".equals(((Map<?, ?>) ((List<?>) ((Map<?, ?>) castles.get(0)).get("towers")).get(0)).get("npcName")));

        Map<String, Object> cal = new l2studio.link.CalendarSim(cfg, npcIdx, cs, null, sd).run(Map.of("days", 30));
        check("calendar: sieges of the next 30 days listed, DB-less run is tolerated",
                String.valueOf(cal.get("events")).contains("kind=siege") && String.valueOf(cal.get("notes")).contains("БД не запущена"));

        Path sbIni = work.resolve("sb-Server.ini");
        Files.writeString(sbIni, "# c\r\nLoginPort = 9014\r\nGameserverPort = 7779\r\nLoginPortX = 1\r\n");
        l2studio.server.Sandbox.setKey(sbIni, "LoginPort", "19014");
        check("sandbox: setKey changes only the exact key and keeps line endings",
                Files.readString(sbIni).equals("# c\r\nLoginPort = 19014\r\nGameserverPort = 7779\r\nLoginPortX = 1\r\n"));

        Path sbDb = work.resolve("sb-Database.ini");
        Files.writeString(sbDb, "# Default: jdbc:mysql://localhost/l2sandbox\nURL = jdbc:mysql://localhost/liveworld?useSSL=false\n");
        l2studio.server.Sandbox.setDb(sbDb);
        check("sandbox: setDb rewrites the URL line, not the comment",
                Files.readString(sbDb).equals("# Default: jdbc:mysql://localhost/l2sandbox\nURL = jdbc:mysql://localhost/l2sandbox?useSSL=false\n"));

        Files.writeString(gd.resolve("stats").resolve("npcs").resolve("clk.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <list><npc id="910001" level="1" type="Merchant" name="Clk Shop" /><npc id="910002" level="1" type="Teleporter" name="Clk Gate" /></list>
                """);
        Files.writeString(gd.resolve("spawns").resolve("clk.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <list><spawn name="clk"><npc id="910001" x="1" y="2" z="3" /><npc id="910002" x="1" y="2" z="3" /></spawn></list>
                """);
        Files.createDirectories(gd.resolve("html").resolve("merchant"));
        Files.writeString(gd.resolve("html").resolve("merchant").resolve("910001.htm"),
                "<html><body><a action=\"bypass -h npc_%objectId%_Chat 1\">x</a><a action=\"bypass -h npc_%objectId%_multisell 777\">y</a></body></html>");
        l2studio.link.NpcIndex npcClk = new l2studio.link.NpcIndex(cfg, dat, new l2studio.link.ItemIndex(cfg, dat, tex));
        String clk = String.valueOf(new l2studio.link.DialogClicker(cfg, npcClk).run(Map.of("q", "clk")).get("items"));
        check("clicker: dead Chat page, missing multisell and a gatekeeper without a page are reported",
                clk.contains("Chat 1 → нет страницы merchant/910001-1.htm") && clk.contains("Мультиселл 777 не найден") && clk.contains("Нет стартовой страницы"));

        Path qd = gd.resolve("scripts").resolve("quests").resolve("Q00777_TestQuest");
        Files.createDirectories(qd);
        Files.writeString(qd.resolve("Q00777_TestQuest.java"), """
                package quests.Q00777_TestQuest;
                public class Q00777_TestQuest extends Quest {
                    private static final int GHOST = 987654;
                    private static final int SHOP = 910001;
                    private static final int NOITEM = 888777;
                    public Q00777_TestQuest() { super(777); addStartNpc(GHOST); addTalkId(SHOP); }
                    public String onEvent(String e, Npc n, Player p) { giveItems(p, NOITEM, 1); return "910001-01.html"; }
                }
                """);
        String qr = String.valueOf(new l2studio.link.QuestDossier(cfg, npcClk).run(Map.of("q", "Q00777")).get("rows"));
        check("quests: missing start NPC, missing item and a missing html page are reported",
                qr.contains("987654 отсутствует на сервере") && qr.contains("Предмет 888777 отсутствует") && qr.contains("910001-01.html упомянута"));
        l2studio.link.QuestDossier qLinks = new l2studio.link.QuestDossier(cfg, npcClk);
        Map<String, String> qNames = Map.of("Q00777_TestQuest/Q00777_TestQuest.java", "Test Quest");
        String byNpc = String.valueOf(qLinks.links(910001, 0, "", qNames).get("quests"));
        String byItem = String.valueOf(qLinks.links(0, 888777, "", qNames).get("quests"));
        Map<String, Object> byFile = qLinks.links(0, 0, "Q00777_TestQuest/Q00777_TestQuest.java", qNames);
        check("quest links: an NPC and an item lead to the quest, the quest leads back to both",
                byNpc.contains("Test Quest") && byNpc.contains("talk") && byItem.contains("Test Quest")
                        && String.valueOf(byFile.get("npcs")).contains("id=910001, name=Clk Shop") && String.valueOf(byFile.get("npcs")).contains("id=987654, name=null")
                        && String.valueOf(byFile.get("items")).contains("888777")
                        && String.valueOf(qLinks.links(910002, 0, "", qNames).get("quests")).equals("[]"));

        Files.writeString(gd.resolve("stats").resolve("npcs").resolve("blk.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <list>
                	<npc id="910101" level="20" type="Monster" name="Blk A">
                		<dropLists>
                			<drop>
                				<group chance="50">
                					<item id="57" min="1" max="1" chance="60" />
                					<item id="1060" min="1" max="1" chance="30" />
                				</group>
                				<item id="57" min="5" max="9" chance="10" />
                			</drop>
                		</dropLists>
                	</npc>
                	<npc id="910102" level="30" type="Monster" name="Blk B">
                		<dropLists>
                			<drop>
                				<item id="57" min="1" max="1" chance="40" />
                			</drop>
                		</dropLists>
                	</npc>
                </list>
                """.replace("\n", System.lineSeparator()));
        l2studio.link.NpcIndex npcBlk = new l2studio.link.NpcIndex(cfg, dat, new l2studio.link.ItemIndex(cfg, dat, tex));
        l2studio.link.DropBulk bulk = new l2studio.link.DropBulk(npcBlk, new l2studio.link.NpcEditor(npcBlk, new l2studio.core.History(work.resolve("blk-hist"))));
        Map<String, Object> bp = bulk.run(Map.of("select", Map.of("item", 57, "levelMin", 20, "levelMax", 30, "types", List.of("Monster")),
                "op", Map.of("type", "scale", "item", 57, "factor", 3)));
        String bpr = String.valueOf(bp.get("rows"));
        check("dropbulk: preview scales loose chance, caps a group item at 100 minus the others, writes nothing",
                bp.get("matched").equals(2) && bp.get("written").equals(0) && bpr.contains("40% → 100%") && bpr.contains("10% → 30%")
                        && bpr.contains("потолок 70%") && Files.readString(gd.resolve("stats").resolve("npcs").resolve("blk.xml")).contains("chance=\"40\""));
        Map<String, Object> bw = bulk.run(Map.of("select", Map.of("ids", List.of(910102)),
                "op", Map.of("type", "add", "item", 57, "chance", 5, "min", 2, "max", 3, "kind", "spoil"), "apply", true));
        Map<String, Object> bw2 = bulk.run(Map.of("select", Map.of("ids", List.of(910101)), "op", Map.of("type", "remove", "item", 1060), "apply", true));
        String blkXml = Files.readString(gd.resolve("stats").resolve("npcs").resolve("blk.xml"));
        check("dropbulk: apply writes added spoil and removes a group item, keeps the other NPC intact",
                bw.get("written").equals(1) && bw2.get("written").equals(1) && blkXml.contains("<spoil>") && blkXml.contains("min=\"2\" max=\"3\" chance=\"5\"")
                        && !blkXml.contains("id=\"1060\"") && blkXml.contains("name=\"Blk B\""));
        check("dropbulk: no filter is refused, item add of an unknown item is refused",
                throwsApi(() -> bulk.run(Map.of("select", Map.of(), "op", Map.of("type", "scale", "factor", 2))))
                        && throwsApi(() -> bulk.run(Map.of("select", Map.of("ids", List.of(910102)), "op", Map.of("type", "add", "item", 99999999, "chance", 1)))));
        Path skFile = gd.resolve("stats").resolve("skills").resolve("s.xml");
        String skOrig = Files.readString(skFile);
        l2studio.link.SkillIndex skEdIdx = new l2studio.link.SkillIndex(cfg, dat, tex, idx, npcIdx);
        l2studio.link.SkillEditor skEd = new l2studio.link.SkillEditor(skEdIdx, new l2studio.core.History(work.resolve("sk-hist")));
        String skRead = String.valueOf(skEd.read(28));
        check("skill editor: reads per-level and enchant tables and simple props",
                skRead.contains("name=#castRange, values=[400, 500, 600], perLevel=true") && skRead.contains("name=#e1, values=[900, 901, 902, 903, 904], perLevel=false")
                        && skRead.contains("tag=hitTime, value=700") && !skRead.contains("tag=icon"));
        check("skill editor: more levels without extending the per-level table is refused",
                throwsApi(() -> skEd.update(28, Map.of("levels", 4))));
        skEd.update(28, Map.of("levels", 4, "tables", Map.of("#castRange", List.of("400", "500", "600", "700")), "props", Map.of("hitTime", "650")));
        String skNow = Files.readString(skFile);
        check("skill editor: levels 3→4, table extended, prop changed, other bytes kept",
                skNow.contains("levels=\"4\" name=\"Aggression\"") && skNow.contains("<table name=\"#castRange\">400 500 600 700</table>")
                        && skNow.contains("<hitTime>650</hitTime>") && skNow.contains("<!-- x -->") && skNow.contains("900 901 902 903 904"));
        Map<String, Object> skB = skEd.batch(Map.of("table", "#castRange", "op", "scale", "value", 1.5, "from", 2, "select", Map.of("ids", List.of(28))));
        check("skill batch: preview scales levels 2+ and keeps integers, writes nothing",
                String.valueOf(skB.get("rows")).contains("after=[400, 750, 900, 1050]") && Files.readString(skFile).equals(skNow));
        Path skCustom = gd.resolve("stats").resolve("skills").resolve("custom").resolve("studio-skills.xml");
        Files.deleteIfExists(skCustom);
        check("skill copy: an id that is taken is refused", throwsApi(() -> skEd.copy(28, Map.of("newId", 4416, "name", "X"))));
        skEd.copy(28, Map.of("newId", 950001, "name", "My <Aggr>"));
        String skCp = Files.readString(skCustom);
        String skSrc = Files.readString(skFile);
        check("skill copy: new file with the whole block under the new id and escaped name, source untouched",
                skCp.contains("<skill id=\"950001\" levels=\"4\" name=\"My &lt;Aggr&gt;\"") && skCp.contains("<table name=\"#castRange\">400 500 600 700</table>")
                        && skCp.contains("enchantGroup1=\"1\"") && skCp.trim().endsWith("</list>") && skSrc.contains("<skill id=\"28\" levels=\"4\" name=\"Aggression\""));
        check("skill copy: free id skips taken ones", skEd.freeId(28).get("id").equals(29));
        Files.deleteIfExists(skCustom);
        Files.writeString(skFile, skOrig);
        // --- NPC copy (source 910001 «Clk Shop», Merchant, has html/merchant/910001.htm)
        Path npBl = gd.resolve("buylists");
        Files.createDirectories(npBl);
        Files.writeString(npBl.resolve("9100010.xml"), "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<list>\n\t<npcs>\n\t\t<npc>910001</npc> <!-- Clk Shop -->\n\t</npcs>\n\t<item id=\"57\" />\n</list>\n");
        l2studio.core.History npcHist = new l2studio.core.History(work.resolve("npc-hist"));
        npcHist.load();
        l2studio.link.NpcCreator npcNew = new l2studio.link.NpcCreator(npcClk, npcHist);
        Map<String, Object> np = npcNew.copy(910001, Map.of("newId", 910009, "name", "Copy Shop", "title", "Test"));
        String npPlan = String.valueOf(np.get("plan"));
        Path npCustom = gd.resolve("stats").resolve("npcs").resolve("custom").resolve("studio-npcs.xml");
        check("npc copy: preview plans the NPC, its html page and the shop allow-list, writes nothing",
                npPlan.contains("studio-npcs.xml") && npPlan.contains("html/merchant/910009.htm") && npPlan.contains("buylists/9100010.xml") && !Files.exists(npCustom));
        check("npc copy: a taken id is refused", throwsApi(() -> npcNew.copy(910001, Map.of("newId", 910002, "name", "X"))));
        Map<String, Object> na = npcNew.copy(910001, Map.of("newId", 910009, "name", "Copy Shop", "title", "Test", "apply", true));
        String npXml = Files.readString(npCustom);
        check("npc copy: apply writes the NPC with displayId of the source and server-side name/title, html and allow-list",
                ((List<?>) na.get("errors")).isEmpty() && npXml.contains("<npc id=\"910009\" displayId=\"910001\"") && npXml.contains("name=\"Copy Shop\"")
                        && npXml.contains("usingServerSideName=\"true\"") && npXml.contains("title=\"Test\"") && npXml.contains("usingServerSideTitle=\"true\"")
                        && Files.exists(gd.resolve("html").resolve("merchant").resolve("910009.htm"))
                        && Files.readString(npBl.resolve("9100010.xml")).contains("<npc>910009</npc>"));
        long npHtmlId = 0;
        for (Object o : (List<?>) na.get("history")) if (String.valueOf(((Map<?, ?>) o).get("target")).contains("910009.htm")) npHtmlId = ((Number) ((Map<?, ?>) o).get("id")).longValue();
        npcHist.undo(npHtmlId, x -> true, x -> { });
        check("history: undo of a created file deletes it", !Files.exists(gd.resolve("html").resolve("merchant").resolve("910009.htm")));
        Files.deleteIfExists(npCustom);
        Files.delete(npBl.resolve("9100010.xml"));
        // --- armor sets
        Path asItems = items.resolve("09000-09099.xml");
        Files.writeString(asItems, """
                <?xml version="1.0" encoding="UTF-8"?>
                <list>
                	<item id="9001" type="Armor" name="Test Robe"><set name="bodypart" val="onepiece" /></item>
                	<item id="9002" type="Armor" name="Test Legs"><set name="bodypart" val="legs" /></item>
                	<item id="9003" type="Armor" name="Test Plate"><set name="bodypart" val="chest" /></item>
                	<item id="9004" type="Armor" name="Test Helm"><set name="bodypart" val="head" /></item>
                </list>
                """);
        Path asDir = gd.resolve("stats").resolve("armorsets");
        Files.createDirectories(asDir);
        Files.writeString(asDir.resolve("a.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <list>
                	<!-- keep -->
                	<set id="1">
                		<chest id="9001" />
                		<legs id="9002" />
                		<skill id="28" level="2" />
                	</set>
                	<set id="2">
                		<chest id="9003" />
                		<head id="9004" />
                		<skill id="28" level="9" />
                	</set>
                	<set id="3">
                		<head id="9004" />
                		<str val="1" />
                	</set>
                </list>
                """);
        Files.writeString(asDir.resolve("b.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <list><set id="4"><chest id="9003" /><head id="4242" /><dex val="1" /></set></list>
                """);
        l2studio.link.ItemIndex asIdx = new l2studio.link.ItemIndex(cfg, dat, tex);
        l2studio.link.ArmorSets aSets = new l2studio.link.ArmorSets(gd, asIdx, new l2studio.link.SkillIndex(cfg, dat, tex, asIdx, npcIdx),
                new l2studio.core.History(work.resolve("as-hist")));
        String asList = String.valueOf(aSets.list(Map.of()).get("rows"));
        check("armor sets: one-piece chest + legs, skill level too high, chest shared by two sets, no chest, unknown item are reported",
                asList.contains("цельный доспех (onepiece)") && asList.contains("ур. 9: у скилла уровней 3") && asList.contains("заменяет этот сет целиком")
                        && asList.contains("Нет <chest>") && asList.contains("4242: такого предмета нет"));
        aSets.update("stats/armorsets/a.xml", 1, Map.of("expectChest", 9003, "idAttr", "2",
                "parts", Map.of("chest", List.of(9003), "head", List.of(9004)), "skills", Map.of("skill", List.of(Map.of("id", 28, "level", 1))), "stats", Map.of("str", 1, "dex", 0)));
        String asA = Files.readString(asDir.resolve("a.xml"));
        check("armor sets: edit rewrites only that set (names in comments, zero stats dropped), the rest kept",
                asA.contains("<skill id=\"28\" level=\"1\" />") && asA.contains("<chest id=\"9003\" /> <!-- ") && asA.contains("<str val=\"1\" />")
                        && !asA.contains("dex") && asA.contains("<!-- keep -->") && asA.contains("<legs id=\"9002\" />"));
        check("armor sets: stale edit and two chests are refused",
                throwsApi(() -> aSets.update("stats/armorsets/a.xml", 1, Map.of("expectChest", 1, "parts", Map.of("chest", List.of(9003)))))
                        && throwsApi(() -> aSets.create(Map.of("parts", Map.of("chest", List.of(9003, 9001))))));
        Map<String, Object> asNew = aSets.create(Map.of("parts", Map.of("chest", List.of(9001)), "stats", Map.of("men", 2)));
        aSets.delete("stats/armorsets/studio.xml", (Integer) asNew.get("ordinal"), 9001);
        check("armor sets: create in studio.xml, then delete it", !Files.readString(asDir.resolve("studio.xml")).contains("<set"));
        for (String f : new String[]{"a.xml", "b.xml", "studio.xml"}) Files.deleteIfExists(asDir.resolve(f));
        Files.delete(asItems);
        // --- recipes (server Recipes.xml + its xsd, client Recipe-c.dat copy)
        Path rcItems = items.resolve("09100-09199.xml");
        Files.writeString(rcItems, """
                <?xml version="1.0" encoding="UTF-8"?>
                <list>
                	<item id="9101" type="EtcItem" name="Recipe: Test"><set name="handler" val="Recipes" /></item>
                	<item id="9102" type="EtcItem" name="Recipe: Orphan"><set name="handler" val="Recipes" /></item>
                	<item id="9103" type="EtcItem" name="Recipe: No Handler" />
                	<item id="9104" type="EtcItem" name="Mat A" />
                	<item id="9105" type="EtcItem" name="Mat B" />
                	<item id="9106" type="EtcItem" name="Product" />
                	<item id="9107" type="EtcItem" name="Product MW" />
                </list>
                """);
        Path rcFile = gd.resolve("Recipes.xml");
        String rc0 = Files.exists(rcFile) ? Files.readString(rcFile) : null;
        Files.createDirectories(gd.resolve("xsd"));
        Path rcXsd = gd.resolve("xsd").resolve("Recipes.xsd");
        boolean rcXsdNew = !Files.exists(rcXsd);
        if (rcXsdNew) Files.copy(testServer.resolve("game").resolve("data").resolve("xsd").resolve("Recipes.xsd"), rcXsd);
        Files.writeString(rcFile, """
                <?xml version="1.0" encoding="UTF-8"?>
                <!-- keep me -->
                <list xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xsi:noNamespaceSchemaLocation="xsd/Recipes.xsd">
                	<item id="1" recipeId="9101" name="mk_test" craftLevel="1" type="dwarven" successRate="100">
                		<ingredient id="9104" count="2" />
                		<production id="9106" count="1" />
                		<statUse name="MP" value="30" />
                	</item>
                	<item id="2" recipeId="9103" name="mk_bad" craftLevel="1" type="common" successRate="50">
                		<production id="9106" count="1" />
                		<ingredient id="4242" count="1" />
                		<statUse name="MP" value="30" />
                	</item>
                	<item id="2" recipeId="9101" name="mk_dup" craftLevel="1" type="dwarven" successRate="100">
                		<ingredient id="9105" count="1" />
                		<production id="9106" count="1" />
                		<statUse name="MP" value="10" />
                	</item>
                </list>
                """);
        l2studio.link.ItemIndex rcIdx = new l2studio.link.ItemIndex(cfg, dat, tex);
        l2studio.core.History rcHist = new l2studio.core.History(work.resolve("rc-hist"));
        rcHist.load();
        l2studio.link.RecipeEditor rcEd = new l2studio.link.RecipeEditor(gd, rcIdx, new l2studio.link.SkillIndex(cfg, dat, tex, rcIdx, npcIdx), dat, rcHist);
        Map<String, Object> rcl = rcEd.list(Map.of());
        String rcRows = String.valueOf(rcl.get("rows"));
        check("recipes: unknown ingredient, scroll without handler, duplicate id and scroll, schema errors (rate, order), orphan scroll are reported",
                rcRows.contains("Ингредиента 4242 нет") && rcRows.contains("нет handler") && rcRows.contains("сервер берёт последний")
                        && rcRows.contains("Свиток 9101 уже у рецепта") && rcRows.contains("не из списка схемы") && rcRows.contains("не на своём месте")
                        && String.valueOf(rcl.get("orphanScrolls")).contains("9102"));
        Map<String, Object> rcBody = new java.util.LinkedHashMap<>(Map.of("expectId", 1, "recipeId", 9101, "name", "mk_test", "type", "dwarven", "level", 2, "success", 70,
                "ingredients", List.of(Map.of("id", 9104, "count", 3), Map.of("id", 9105, "count", 1)), "product", Map.of("id", 9106, "count", 5),
                "rare", Map.of("id", 9107, "count", 1, "rarity", 3)));
        rcBody.put("mp", 40);
        rcEd.update(0, rcBody);
        String rcT = Files.readString(rcFile);
        check("recipes: edit rewrites only that item, in schema order, the rest and the comment kept",
                rcT.contains("<item id=\"1\" recipeId=\"9101\" name=\"mk_test\" craftLevel=\"2\" type=\"dwarven\" successRate=\"70\">")
                        && rcT.indexOf("<ingredient id=\"9105\"") < rcT.indexOf("<production id=\"9106\" count=\"5\"")
                        && rcT.indexOf("<productionRare id=\"9107\"") < rcT.indexOf("<statUse name=\"MP\" value=\"40\"")
                        && rcT.contains("<!-- keep me -->") && rcT.contains("name=\"mk_bad\""));
        rcBody.put("ingredients", List.of(Map.of("id", 4242, "count", 1)));
        boolean rcBad1 = throwsApi(() -> rcEd.update(0, rcBody));
        rcBody.put("ingredients", List.of(Map.of("id", 9104, "count", 1)));
        rcBody.put("expectId", 7);
        check("recipes: unknown item and stale edit are refused, file unchanged", rcBad1 && throwsApi(() -> rcEd.update(0, rcBody)) && Files.readString(rcFile).equals(rcT));
        Map<String, Object> rcNew = new java.util.LinkedHashMap<>(rcBody);
        rcNew.remove("expectId");
        rcNew.put("name", "mk_new");
        rcNew.remove("rare");
        Map<String, Object> rcc = rcEd.create(rcNew);
        check("recipes: create takes max id + 1", Integer.valueOf(3).equals(rcc.get("id")) && Files.readString(rcFile).contains("<item id=\"3\" recipeId=\"9101\" name=\"mk_new\""));
        rcNew.put("id", 1);
        check("recipes: create with a taken id refused", throwsApi(() -> rcEd.create(rcNew)));
        if (dat.exists("Recipe-c.dat")) {
            Path rcSys = cfg.clientDir().resolve("system").resolve("Recipe-c.dat");
            String rcSha = sha(rcSys);
            int rcTot = (Integer) dat.open("Recipe-c.dat").get("total");
            Map<String, Object> tc = rcEd.toClient((Integer) rcc.get("ord"), 3);
            Map<String, Object> rcRow = firstRow(dat, "Recipe-c.dat", "id=3");
            Map<String, Object> g3 = rcEd.get((Integer) rcc.get("ord"));
            check("recipes: write to client updates the row with that id (book now matches the server)", Boolean.FALSE.equals(tc.get("added"))
                    && (Integer) dat.open("Recipe-c.dat").get("total") == rcTot && rcRow != null && String.valueOf(rcRow.get("vals")).contains("{{9104;1}}")
                    && g3.get("client") instanceof Map<?, ?> gc && Boolean.TRUE.equals(gc.get("same")));
            hist.undo(((Number) ((Map<?, ?>) tc.get("history")).get("id")).longValue(), x -> true, dat::fileChanged);
            check("recipes: client write undone → original bytes", sha(rcSys).equals(rcSha));
        } else System.out.println("  skip recipes client (no Recipe-c.dat)");
        rcEd.delete((Integer) rcc.get("ord"), 3);
        check("recipes: delete removes that item only", !Files.readString(rcFile).contains("mk_new") && Files.readString(rcFile).contains("mk_dup"));
        if (rc0 == null) Files.delete(rcFile);
        else Files.writeString(rcFile, rc0);
        if (rcXsdNew) Files.delete(rcXsd);
        Files.delete(rcItems);
        // --- classes (classList, templates, skill trees, initial equipment) on the copy
        Path clItems = items.resolve("09200-09299.xml");
        Files.writeString(clItems, """
                <?xml version="1.0" encoding="UTF-8"?>
                <list>
                	<item id="9201" type="Weapon" name="Cl Sword"><set name="bodypart" val="rhand" /></item>
                	<item id="9202" type="Armor" name="Cl Shirt"><set name="bodypart" val="chest" /></item>
                	<item id="9203" type="Armor" name="Cl Shirt 2"><set name="bodypart" val="chest" /></item>
                	<item id="9204" type="EtcItem" name="Cl Potion"><set name="is_stackable" val="true" /></item>
                </list>
                """);
        Path pl = gd.resolve("stats").resolve("players");
        Path clTpl = pl.resolve("templates"), clTrees = pl.resolve("skillTrees");
        boolean clDirsNew = !Files.exists(clTpl) && !Files.exists(clTrees.resolve("StartingClass")) && !Files.exists(clTrees.resolve("1stClass"))
                && !Files.exists(pl.resolve("initialEquipment.xml"));
        String clList0 = Files.exists(pl.resolve("classList.xml")) ? Files.readString(pl.resolve("classList.xml")) : null;
        check("classes: test dirs are fresh on the copy", clDirsNew);
        Files.createDirectories(clTpl.resolve("StartingClass"));
        Files.createDirectories(clTpl.resolve("1stClass"));
        Files.createDirectories(clTrees.resolve("StartingClass"));
        Files.createDirectories(clTrees.resolve("1stClass"));
        Files.writeString(pl.resolve("classList.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <list>
                	<class classId="0" name="Cl Fighter" />
                	<class classId="1" name="Cl Knight" parentClassId="0" />
                	<class classId="2" name="Cl Rogue" parentClassId="0" />
                	<class classId="3" name="Cl Mystic" />
                </list>
                """);
        String cl_tpl0 = """
                <?xml version="1.0" encoding="UTF-8"?>
                <list>
                	<classId>%d</classId>
                	<staticData>
                		<baseINT>21</baseINT>
                		<baseSTR>40</baseSTR>
                		%s
                	</staticData>
                </list>
                """;
        Path clTplA = clTpl.resolve("StartingClass").resolve("ClFighter.xml");
        Files.writeString(clTplA, cl_tpl0.formatted(0, "<creationPoints>\n\t\t\t<node x=\"1\" y=\"2\" z=\"3\" />\n\t\t\t<node x=\"4\" y=\"5\" z=\"6\" />\n\t\t</creationPoints>"));
        Files.writeString(clTpl.resolve("StartingClass").resolve("ClMystic.xml"), cl_tpl0.formatted(3, "<!-- no points -->"));
        Files.writeString(clTpl.resolve("1stClass").resolve("ClKnight.xml"), cl_tpl0.formatted(1, "<creationPoints><node x=\"1\" y=\"2\" z=\"3\" /></creationPoints>"));
        Files.writeString(clTpl.resolve("1stClass").resolve("ClRogue.xml"), cl_tpl0.formatted(2, "<creationPoints><node x=\"1\" y=\"2\" z=\"3\" /></creationPoints>"));
        Files.writeString(clTrees.resolve("StartingClass").resolve("ClFighter.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <list>
                	<skillTree type="classSkillTree" classId="0">
                		<skill skillName="Aggression" skillId="28" skillLevel="1" getLevel="1" autoGet="true" />
                		<skill skillName="Aggression" skillId="28" skillLevel="2" getLevel="5" levelUpSp="50" learnedByNpc="true"><item id="9204" count="1" /></skill>
                		<skill skillName="Aggression" skillId="28" skillLevel="4" getLevel="20" learnedByNpc="true" />
                		<skill skillName="Ghost" skillId="777777" skillLevel="1" getLevel="1" autoGet="true" />
                		<skill skillName="Race" skillId="4416" skillLevel="1" getLevel="1" />
                		<skill skillName="Race" skillId="4416" skillLevel="2" getLevel="1" learnedByNpc="true"><item id="88888888" count="1" /></skill>
                	</skillTree>
                </list>
                """);
        Files.writeString(clTrees.resolve("1stClass").resolve("ClKnight.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <list>
                	<skillTree type="classSkillTree" classId="1" parentClassId="0">
                		<skill skillName="Aggression" skillId="28" skillLevel="1" getLevel="20" learnedByNpc="true" />
                		<skill skillName="Aggression" skillId="28" skillLevel="3" getLevel="20" learnedByNpc="true" residenceSkill="false"><race>HUMAN</race></skill>
                	</skillTree>
                	<skillTree type="classSkillTree" classId="2" parentClassId="1">
                		<skill skillName="Race" skillId="4416" skillLevel="1" getLevel="20" autoGet="true" />
                	</skillTree>
                </list>
                """);
        Path clEq = pl.resolve("initialEquipment.xml");
        Files.writeString(clEq, """
                <?xml version="1.0" encoding="UTF-8"?>
                <list>
                	<!-- keep eq -->
                	<equipment classId="0">
                		<item id="9201" count="1" equipped="true" />
                		<item id="9202" count="1" equipped="true" />
                		<item id="9203" count="1" equipped="true" />
                		<item id="99999" count="1" />
                		<item id="9204" count="5" />
                	</equipment>
                </list>
                """);
        Path clCustom = cfg.serverDir().resolve("game").resolve("config").resolve("Custom");
        boolean clCustomNew = !Files.exists(clCustom);
        Files.createDirectories(clCustom);
        Path clStart = clCustom.resolve("StartingLocation.ini");
        boolean clStartNew = !Files.exists(clStart);
        if (clStartNew) Files.writeString(clStart, "CustomStartingLocation = True\nCustomStartingLocX = 10\nCustomStartingLocY = 20\nCustomStartingLocZ = 30\n");
        l2studio.link.ItemIndex clIdx = new l2studio.link.ItemIndex(cfg, dat, tex);
        l2studio.core.History clHist = new l2studio.core.History(work.resolve("cl-hist"));
        clHist.load();
        l2studio.link.ClassStudio cls = new l2studio.link.ClassStudio(gd, clIdx, new l2studio.link.SkillIndex(cfg, dat, tex, clIdx, npcIdx), clHist);
        Map<String, Object> clList = cls.list();
        Map<String, Object> cl_c0 = cls.card(0), cl_c1 = cls.card(1), cl_c2 = cls.card(2), cl_c3 = cls.card(3);
        String cl_i0 = String.valueOf(cl_c0.get("issues")), cl_i2 = String.valueOf(cl_c2.get("issues")), cl_i3 = String.valueOf(cl_c3.get("issues"));
        check("classes: list has 4 classes, StartingLocation override reported",
                Integer.valueOf(4).equals(clList.get("total")) && String.valueOf(clList.get("overrides")).contains("CustomStartingLocation"));
        check("classes: chain follows skillTree parentClassId (2 → 1 → 0), not classList",
                String.valueOf(cl_c2.get("chain")).matches("(?s)\\[\\{id=0.*\\{id=1.*\\{id=2.*") && cl_i2.contains("в дереве скиллов 1"));
        String cl_t1 = String.valueOf(cl_c1.get("tree"));
        check("classes: complete tree = parent + own, later class overrides the same skill level",
                ((List<?>) cl_c1.get("tree")).size() == 7 && cl_t1.contains("skillId=28, level=1") && cl_t1.contains("from=1, file=stats/players/skillTrees/1stClass/ClKnight.xml, items=[], pre=[], extra=[], overrides=0"));
        check("classes: unknown skill, level gap, no way to learn, missing required item are reported",
                cl_i0.contains("777777 ур. 1: такого скилла нет") && cl_i0.contains("скилл 28 ур. 4: нет ур. 3") && cl_i0.contains("скилл 4416 ур. 1: ни autoGet")
                        && cl_i0.contains("нужен предмет 88888888") && !String.valueOf(cl_c1.get("issues")).contains("нет ур. 2"));
        check("classes: initial equipment — unknown item, two items in one slot; base class without points and without tree",
                cl_i0.contains("Стартовый предмет 99999 не существует") && cl_i0.contains("Слот «chest»") && cl_i3.contains("Нет точек появления") && cl_i3.contains("Нет своего дерева"));
        String cl_eq0 = Files.readString(clEq);
        String cl_eqRev = String.valueOf(cl_c0.get("equipRev"));
        boolean clBad = throwsApi(() -> cls.saveEquipment(0, Map.of("rev", cl_eqRev, "items", List.of(Map.of("id", 99999, "count", 1)))))
                && throwsApi(() -> cls.saveEquipment(0, Map.of("rev", "1_1", "items", List.of(Map.of("id", 9201, "count", 1)))))
                && throwsApi(() -> cls.saveEquipment(1, Map.of("rev", cl_eqRev, "items", List.of(Map.of("id", 9201, "count", 1)))))
                && throwsApi(() -> cls.saveEquipment(0, Map.of("rev", cl_eqRev, "items", List.of())));
        check("classes: equipment with unknown item, stale rev, non-base class, empty list refused; file unchanged", clBad && Files.readString(clEq).equals(cl_eq0));
        Map<String, Object> clW = cls.saveEquipment(0, Map.of("rev", cl_eqRev, "items", List.of(Map.of("id", 9201, "count", 1, "equipped", true), Map.of("id", 9204, "count", 3))));
        String cl_eq1 = Files.readString(clEq);
        check("classes: equipment block rewritten, comment kept",
                cl_eq1.contains("<item id=\"9201\" count=\"1\" equipped=\"true\" /> <!-- ") && cl_eq1.contains("<item id=\"9204\" count=\"3\" />")
                        && !cl_eq1.contains("99999") && cl_eq1.contains("<!-- keep eq -->") && cl_eq1.split("<equipment ").length == 2);
        cls.saveEquipment(3, Map.of("rev", String.valueOf(cls.card(3).get("equipRev")), "items", List.of(Map.of("id", 9204, "count", 2))));
        String cl_eq2 = Files.readString(clEq);
        check("classes: equipment block created for a class without one, before </list>",
                cl_eq2.contains("<equipment classId=\"3\">") && cl_eq2.indexOf("classId=\"3\"") < cl_eq2.indexOf("</list>") && cl_eq2.contains("<equipment classId=\"0\">"));
        clHist.undo(((Number) ((Map<?, ?>) clW.get("history")).get("id")).longValue(), x -> true, x -> { });
        check("classes: equipment write undone → original text", Files.readString(clEq).equals(cl_eq0));
        @SuppressWarnings("unchecked")
        String cl_pRev = String.valueOf(((Map<String, Object>) cl_c0.get("template")).get("rev"));
        boolean cl_ptBad = throwsApi(() -> cls.savePoints(0, Map.of("rev", cl_pRev, "points", List.of())))
                && throwsApi(() -> cls.savePoints(0, Map.of("rev", cl_pRev, "points", List.of(Map.of("x", 900000, "y", 0, "z", 0)))))
                && throwsApi(() -> cls.savePoints(3, Map.of("rev", "x", "points", List.of(Map.of("x", 1, "y", 1, "z", 1)))));
        cls.savePoints(0, Map.of("rev", cl_pRev, "points", List.of(Map.of("x", -71338, "y", 258271, "z", -3104), Map.of("x", 7, "y", 8, "z", 9), Map.of("x", 10, "y", 11, "z", 12))));
        String cl_tA = Files.readString(clTplA);
        check("classes: points — empty, off-world and a template without creationPoints refused; write replaces nodes, keeps stats",
                cl_ptBad && cl_tA.contains("<node x=\"-71338\" y=\"258271\" z=\"-3104\" />") && cl_tA.split("<node ").length == 4 && cl_tA.contains("<baseSTR>40</baseSTR>")
                        && !cl_tA.contains("x=\"4\" y=\"5\""));
        // skill tree rows (L6 part 2)
        Path clKn = clTrees.resolve("1stClass").resolve("ClKnight.xml");
        String kn0 = Files.readString(clKn);
        java.util.function.Function<Integer, String> knRev = id -> {
            try {
                @SuppressWarnings("unchecked")
                Map<String, String> rv = (Map<String, String>) cls.card(id).get("treeRevs");
                return rv.get("stats/players/skillTrees/1stClass/ClKnight.xml");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        };
        Map<String, Object> knE = new java.util.LinkedHashMap<>(Map.of("rev", knRev.apply(1), "orig", Map.of("skillId", 28, "level", 3), "skillId", 28, "level", 3,
                "getLevel", 30, "sp", 100, "learnedByNpc", true, "items", List.of(Map.of("id", 9204, "count", 2))));
        Map<String, Object> knW = cls.saveTreeSkill(1, knE);
        String kn1 = Files.readString(clKn);
        check("tree: edit rewrites that row (attrs in order, unknown attr and <race> kept, item added), other class block untouched",
                kn1.contains("<skill skillName=\"Aggression\" skillId=\"28\" skillLevel=\"3\" getLevel=\"30\" levelUpSp=\"100\" learnedByNpc=\"true\" residenceSkill=\"false\">")
                        && kn1.indexOf("<race>HUMAN</race>") < kn1.indexOf("<item id=\"9204\" count=\"2\" />")
                        && kn1.contains("<skill skillName=\"Race\" skillId=\"4416\" skillLevel=\"1\" getLevel=\"20\" autoGet=\"true\" />"));
        cls.saveTreeSkill(1, Map.of("rev", knRev.apply(1), "skillId", 28, "level", 2, "getLevel", 10, "learnedByNpc", true));
        cls.saveTreeSkill(1, Map.of("rev", knRev.apply(1), "skillId", 4416, "level", 2, "getLevel", 40, "autoGet", true));
        String kn2 = Files.readString(clKn);
        check("tree: new rows go in getLevel order inside the class block (zero SP omitted)",
                kn2.indexOf("skillId=\"28\" skillLevel=\"2\" getLevel=\"10\" learnedByNpc=\"true\" />") < kn2.indexOf("skillId=\"28\" skillLevel=\"1\"")
                        && kn2.indexOf("skillId=\"4416\" skillLevel=\"2\"") < kn2.indexOf("classId=\"2\"")
                        && kn2.indexOf("skillId=\"4416\" skillLevel=\"2\"") > kn2.indexOf("skillId=\"28\" skillLevel=\"3\""));
        String knR = knRev.apply(1);
        boolean knBad = throwsApi(() -> cls.saveTreeSkill(1, Map.of("rev", knR, "skillId", 28, "level", 1, "getLevel", 5, "autoGet", true)))
                && throwsApi(() -> cls.saveTreeSkill(1, Map.of("rev", knR, "skillId", 28, "level", 9, "getLevel", 5)))
                && throwsApi(() -> cls.saveTreeSkill(1, Map.of("rev", knR, "skillId", 950777, "level", 1, "getLevel", 5)))
                && throwsApi(() -> cls.saveTreeSkill(1, Map.of("rev", knR, "skillId", 4416, "level", 1, "getLevel", 90)))
                && throwsApi(() -> cls.saveTreeSkill(1, Map.of("rev", knR, "skillId", 4416, "level", 1, "getLevel", 5, "items", List.of(Map.of("id", 88888888, "count", 1)))))
                && throwsApi(() -> cls.saveTreeSkill(1, Map.of("rev", "1_1", "skillId", 4416, "level", 1, "getLevel", 5)))
                && throwsApi(() -> cls.saveTreeSkill(3, Map.of("rev", "x", "skillId", 4416, "level", 1, "getLevel", 5)))
                && throwsApi(() -> cls.saveTreeSkill(2, Map.of("rev", knRev.apply(2), "orig", Map.of("skillId", 4416, "level", 1), "delete", true)));
        check("tree: duplicate, level over max, unknown skill/item, getLevel > 85, stale rev, class without tree, last row of a block refused; file unchanged",
                knBad && Files.readString(clKn).equals(kn2));
        cls.saveTreeSkill(1, Map.of("rev", knRev.apply(1), "orig", Map.of("skillId", 4416, "level", 2), "delete", true));
        String kn3 = Files.readString(clKn);
        check("tree: delete removes only that row and its line", !kn3.contains("skillId=\"4416\" skillLevel=\"2\"") && kn3.contains("skillId=\"4416\" skillLevel=\"1\"")
                && !kn3.contains("\n\t\t\n"));
        check("tree: card sees the edit (28 lvl 3 now at character level 30, needs the item)",
                String.valueOf(cls.card(1).get("tree")).contains("skillId=28, level=3") && String.valueOf(cls.card(1).get("tree")).contains("getLevel=30, sp=100"));
        clHist.undo(((Number) ((Map<?, ?>) knW.get("history")).get("id")).longValue(), x -> true, x -> { });
        check("tree: undo of the first edit → original file", Files.readString(clKn).equals(kn0));
        try (java.util.stream.Stream<Path> cw = Files.walk(clTpl)) {
            for (Path x : cw.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(x);
        }
        for (String d : new String[]{"StartingClass", "1stClass"}) {
            try (java.util.stream.Stream<Path> cw = Files.walk(clTrees.resolve(d))) {
                for (Path x : cw.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(x);
            }
        }
        Files.delete(clEq);
        if (clList0 == null) Files.delete(pl.resolve("classList.xml"));
        else Files.writeString(pl.resolve("classList.xml"), clList0);
        if (clStartNew) Files.delete(clStart);
        if (clCustomNew) Files.delete(clCustom);
        Files.delete(clItems);
        // --- world map layers (spawns/, teleporters/) and relief shading
        Path mpDir = gd.resolve("spawns").resolve("mapt");
        Files.createDirectories(mpDir);
        Files.writeString(mpDir.resolve("a.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <list enabled="true">
                	<spawn zone="mt_zone">
                		<territory minZ="-100" maxZ="100"><node x="0" y="0" /><node x="1000" y="0" /><node x="1000" y="1000" /><node x="0" y="1000" /></territory>
                		<banned_territory minZ="-100" maxZ="100"><node x="10" y="10" /><node x="20" y="10" /><node x="20" y="20" /></banned_territory>
                		<npc id="20001" count="4" respawnDelay="60" />
                	</spawn>
                	<spawn zones="mt_zone;mt_missing" selection="random"><npc id="20002" count="1" /></spawn>
                	<spawn name="mt_fixed"><npc id="20002" x="500" y="-600" z="7" respawnDelay="30" /></spawn>
                	<spawn><npc id="20001" count="2" /></spawn>
                </list>
                """);
        Files.writeString(mpDir.resolve("b.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <list enabled="false"><spawn name="mt_off"><npc id="20001" x="1" y="2" z="3" /></spawn></list>
                """);
        Path mpTele = gd.resolve("teleporters").resolve("mapt.xml");
        Files.createDirectories(mpTele.getParent());
        Files.writeString(mpTele, "<list><npc id=\"1\"><teleport type=\"NORMAL\"><location name=\"Mt &amp; Town\" x=\"100\" y=\"200\" z=\"-5\" feeCount=\"1\" /></teleport></npc></list>");
        l2studio.link.WorldMap wm = new l2studio.link.WorldMap(gd, tex, npcIdx, work.resolve("cache"), new l2studio.core.History(work.resolve("map-hist")));
        Map<String, Object> wl = wm.layers();
        String wlS = String.valueOf(wl);
        List<?> wlPts = (List<?>) wl.get("points");
        List<?> wlFiles = (List<?>) wl.get("files");
        int aIdx = wlFiles.indexOf("spawns/mapt/a.xml"), bIdx = wlFiles.indexOf("spawns/mapt/b.xml");
        check("map: fixed point with coords, respawn and file; disabled list's point marked",
                wlPts.contains(List.of(20002, 500, -600, 7, aIdx, 30, 0, 0)) && wlPts.contains(List.of(20001, 1, 2, 3, bIdx, 0, 1, 0)));
        check("map: territory gets npcs of its block and of a zones= block; banned territory kept separately",
                wlS.contains("name=mt_zone, file=" + aIdx + ", minZ=-100, maxZ=100, pts=[0, 0, 1000, 0, 1000, 1000, 0, 1000], banned=false, disabled=false, ord=0, npcs=[[20001, 4], [20002, 1]]")
                        && wlS.contains("banned=true"));
        check("map: undefined territory and npcs without coords or territory reported; teleport name unescaped",
                wlS.contains("«mt_missing» не описана") && wlS.contains("NPC без координат и без территории") && wlS.contains("[Mt & Town, 100, 200, -5]")
                        && String.valueOf(wl.get("npcs")).contains("20002=[Test Pup, 3, Monster]"));
        byte[] flat = new byte[4 * 4 * 2], slope = new byte[4 * 4 * 2];
        for (int i = 0; i < 16; i++) {
            flat[i * 2] = 0;
            flat[i * 2 + 1] = 64; // 16384: the client's filler level
            int v = 30000 - (i % 4) * 2000; // falls to the east: faces away from the light
            slope[i * 2] = (byte) v;
            slope[i * 2 + 1] = (byte) (v >> 8);
        }
        java.awt.image.BufferedImage shFlat = l2studio.link.WorldMap.shade(new l2studio.tex.TexStore.RawMip(flat, 4, 4, "G16", "x"));
        java.awt.image.BufferedImage shSlope = l2studio.link.WorldMap.shade(new l2studio.tex.TexStore.RawMip(slope, 4, 4, "G16", "x"));
        int sea = shFlat.getRGB(1, 1);
        check("map: filler level drawn as sea (blue dominant), a slope facing away from the north-west light is darker than flat land",
                (sea & 0xFF) > ((sea >> 16) & 0xFF) && (shSlope.getRGB(1, 1) & 0xFF) < (l2studio.link.WorldMap.shade(new l2studio.tex.TexStore.RawMip(
                        new byte[] {(byte) 0x60, (byte) 0x6D, (byte) 0x60, (byte) 0x6D, (byte) 0x60, (byte) 0x6D, (byte) 0x60, (byte) 0x6D}, 2, 2, "G16", "x")).getRGB(0, 0) & 0xFF));
        // --- L8 part 2: map edits (spawns/) and zones
        l2studio.core.History mpHist = new l2studio.core.History(work.resolve("map-hist"));
        mpHist.load();
        l2studio.link.WorldMap wme = new l2studio.link.WorldMap(gd, tex, npcIdx, work.resolve("cache"), mpHist);
        Path mpA = mpDir.resolve("a.xml");
        String mpA0 = Files.readString(mpA);
        Map<String, Object> mv = wme.movePoint(new java.util.HashMap<>(Map.of("file", "spawns/mapt/a.xml", "ord", 0, "id", 20002, "x0", 500, "y0", -600, "x", 1500, "y", -1600, "z", -42)));
        String mpA1 = Files.readString(mpA);
        check("map edit: point moved in place, other attributes kept",
                mpA1.contains("<npc id=\"20002\" x=\"1500\" y=\"-1600\" z=\"-42\" respawnDelay=\"30\" />") && mpA1.replace("x=\"1500\" y=\"-1600\" z=\"-42\"", "x=\"500\" y=\"-600\" z=\"7\"").equals(mpA0)
                        && String.valueOf(mv.get("next")).contains("перезапустите"));
        int mpRef = 0;
        for (Map<String, Object> bad : List.<Map<String, Object>>of(
                Map.of("file", "spawns/mapt/a.xml", "ord", 0, "id", 20002, "x0", 500, "y0", -600, "x", 1, "y", 1, "z", 1),
                Map.of("file", "spawns/mapt/a.xml", "ord", 5, "id", 20002, "x0", 1500, "y0", -1600, "x", 1, "y", 1, "z", 1),
                Map.of("file", "../config/x.xml", "ord", 0, "id", 20002, "x0", 1500, "y0", -1600, "x", 1, "y", 1, "z", 1),
                Map.of("file", "spawns/mapt/a.xml", "ord", 0, "id", 20002, "x0", 1500, "y0", -1600, "x", 9_000_000, "y", 1, "z", 1))) {
            try {
                wme.movePoint(new java.util.HashMap<>(bad));
            } catch (ApiError e) {
                mpRef += e.status == 409 ? 1 : e.status == 400 ? 10 : 0;
            }
        }
        check("map edit: stale point / missing ord → 409, foreign file and out-of-world → 400", mpRef == 22);
        Map<String, Object> mpDel = wme.deletePoint(new java.util.HashMap<>(Map.of("file", "spawns/mapt/a.xml", "ord", 0, "id", 20002, "x0", 1500, "y0", -1600)));
        String mpA2 = Files.readString(mpA);
        check("map edit: deleting the only npc of a spawn removes the whole block, rest untouched",
                !mpA2.contains("mt_fixed") && mpA2.contains("<spawn><npc id=\"20001\" count=\"2\" /></spawn>") && mpA2.contains("selection=\"random\"") && mpDel.containsKey("history"));
        mpHist.undo(((Number) ((Map<?, ?>) mpDel.get("history")).get("id")).longValue(), f -> true, f -> { });
        mpHist.undo(((Number) ((Map<?, ?>) mv.get("history")).get("id")).longValue(), f -> true, f -> { });
        check("map edit: undo of delete and move restores the file", Files.readString(mpA).equals(mpA0));
        int trRef = 0;
        for (Map<String, Object> bad : List.<Map<String, Object>>of(
                Map.of("file", "spawns/mapt/a.xml", "ord", 0, "pts0", List.of(0, 0, 1, 1, 2, 2), "pts", List.of(0, 0, 5, 0, 5, 5)),
                Map.of("file", "spawns/mapt/a.xml", "ord", 0, "pts0", List.of(0, 0, 1000, 0, 1000, 1000, 0, 1000), "pts", List.of(0, 0, 5, 0)))) {
            try {
                wme.saveTerritory(new java.util.HashMap<>(bad));
            } catch (ApiError e) {
                trRef += e.status == 409 ? 1 : e.status == 400 ? 10 : 0;
            }
        }
        check("map edit: territory with stale vertices → 409, fewer than 3 vertices → 400", trRef == 11);
        wme.saveTerritory(new java.util.HashMap<>(Map.of("file", "spawns/mapt/a.xml", "ord", 1, "pts0", List.of(10, 10, 20, 10, 20, 20), "pts", List.of(10, 10, 30, 10, 30, 30, 10, 30))));
        String mpA3 = Files.readString(mpA);
        check("map edit: banned territory vertices rewritten (ord counts territory + banned_territory), the other untouched",
                mpA3.contains("<banned_territory minZ=\"-100\" maxZ=\"100\"><node x=\"10\" y=\"10\" /><node x=\"30\" y=\"10\" /><node x=\"30\" y=\"30\" /><node x=\"10\" y=\"30\" /></banned_territory>")
                        && mpA3.contains("<node x=\"1000\" y=\"1000\" />"));
        Files.writeString(mpA, mpA0);
        Path mpStudio = gd.resolve(l2studio.link.WorldMap.STUDIO_SPAWNS);
        int addRef = 0;
        try {
            wme.addPoint(new java.util.HashMap<>(Map.of("id", 999_999_1, "x", 0, "y", 0, "z", 0)));
        } catch (ApiError e) {
            if (e.status == 400) addRef++;
        }
        Map<String, Object> ad1 = wme.addPoint(new java.util.HashMap<>(Map.of("id", 20002, "x", 100, "y", 200, "z", -300, "respawn", 45)));
        wme.addPoint(new java.util.HashMap<>(Map.of("id", 20001, "x", 101, "y", 201, "z", -301)));
        String mpS = Files.readString(mpStudio);
        Map<String, Object> wl2 = wme.layers();
        int sIdx = ((List<?>) wl2.get("files")).indexOf(l2studio.link.WorldMap.STUDIO_SPAWNS);
        check("map edit: new points go to one <spawn name=l2studio> block of studio.xml, unknown NPC refused, layers see them",
                addRef == 1 && Boolean.TRUE.equals(((Map<?, ?>) ad1.get("history")).get("created")) && mpS.split("<spawn name=\"l2studio\">", -1).length == 2
                        && mpS.contains("<npc id=\"20002\" x=\"100\" y=\"200\" z=\"-300\" heading=\"0\" respawnDelay=\"45\" /> <!-- Test Pup -->")
                        && ((List<?>) wl2.get("points")).contains(List.of(20001, 101, 201, -301, sIdx, 60, 0, 1)));
        Files.delete(mpStudio);
        Files.delete(mpStudio.getParent());
        Path zDir = gd.resolve("zones");
        boolean zNewDir = !Files.isDirectory(zDir);
        Files.createDirectories(zDir);
        Path zf = zDir.resolve("mapt_zones.xml");
        Files.writeString(zf, """
                <?xml version="1.0" encoding="UTF-8"?>
                <list enabled="true">
                	<zone name="mt_water" id="99001" type="WaterZone" shape="NPoly" minZ="-500" maxZ="0"><node X="0" Y="0" /><node X="10" Y="0" /><node X="10" Y="10" /></zone>
                	<zone name="mt_box" type="PeaceZone" shape="Cuboid" minZ="0" maxZ="10"><node X="0" Y="0" /><node X="5" Y="5" /></zone>
                	<zone name="mt_cyl" type="SwampZone" shape="Cylinder" minZ="0" maxZ="10" rad="300"><node X="7" Y="8" /></zone>
                	<zone name="mt_bad" type="PeaceZone" shape="NPoly"><node X="0" Y="0" /></zone>
                </list>
                """);
        Files.writeString(zDir.resolve("mapt_off.xml"), "<list enabled=\"false\"><zone name=\"mt_off\" type=\"WaterZone\" shape=\"Cylinder\" rad=\"1\"><node X=\"1\" Y=\"1\" /></zone></list>");
        Map<String, Object> zr = wme.zones();
        String zS = String.valueOf(zr);
        check("map zones: NPoly / Cuboid / Cylinder read with uppercase X/Y, short polygon reported, disabled list skipped",
                zS.contains("name=mt_water, id=99001, type=WaterZone, shape=NPoly, minZ=-500, maxZ=0, rad=0, pts=[0, 0, 10, 0, 10, 10]")
                        && zS.contains("shape=Cuboid") && zS.contains("rad=300, pts=[7, 8]") && zS.contains("«mt_bad» (NPoly) — мало точек") && !zS.contains("mt_off"));
        Files.delete(zf);
        Files.delete(zDir.resolve("mapt_off.xml"));
        if (zNewDir) Files.delete(zDir);
        Files.delete(mpDir.resolve("a.xml"));
        Files.delete(mpDir.resolve("b.xml"));
        Files.delete(mpDir);
        Files.delete(mpTele);
        Path ratesLv = cfg.serverDir().resolve("game").resolve("config").resolve("Rates.ini");
        String ratesLv0 = Files.exists(ratesLv) ? Files.readString(ratesLv) : null;
        Files.writeString(ratesLv, "RateXp = 7\nMonsterExpMaxLevelDifference = 11\n");
        Files.createDirectories(gd.resolve("stats").resolve("players"));
        Files.writeString(gd.resolve("stats").resolve("players").resolve("experience.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <table maxLevel="3"><experience level="1" tolevel="0" /><experience level="2" tolevel="100" /><experience level="3" tolevel="400" /><experience level="4" tolevel="900" /></table>
                """);
        Map<String, Object> lvl = new l2studio.link.LevelSim(cfg, npcIdx, cs, sim).run(Map.of());
        check("levelling sim: reads RateXp and the exp table, reports levels without mobs",
                ((Number) lvl.get("rateXp")).doubleValue() == 7 && ((List<?>) lvl.get("rows")).size() == 2 && Boolean.FALSE.equals(lvl.get("dynamic"))
                        && String.valueOf(lvl.get("checks")).contains("нет ни одного моба"));
        Files.writeString(gd.resolve("EnchantItemGroups.xml"), """
                <list><enchantRateGroup name="G"><current enchant="0-1" chance="100" /><current enchant="2-3" chance="50" /><current enchant="4-65535" chance="0" /></enchantRateGroup></list>
                """);
        Map<String, Object> en = new l2studio.link.EnchantSim(cfg).run(Map.of("group", "G", "mode", "normal", "maxLevel", 5, "runs", 5000));
        List<?> enRows = (List<?>) en.get("rows");
        Map<?, ?> en3 = (Map<?, ?>) enRows.get(2), en5 = (Map<?, ?>) enRows.get(4);
        // +3 = 100%,100%,50% in a row; a failure restarts: 3 scrolls per cycle, 50% to finish -> 6 scrolls expected
        check("enchant sim: exact scrolls for +3 (100/100/50), +5 unreachable past a 0% step",
                Math.abs(((Number) en3.get("scrolls")).doubleValue() - 6.0) < 1e-9 && Boolean.FALSE.equals(en5.get("reachable"))
                        && Math.abs(((Number) en3.get("firstTry")).doubleValue() - 0.5) < 1e-9);
        Files.writeString(gd.resolve("Recipes.xml"), """
                <list><item id="1" recipeId="99999" name="mk_test" craftLevel="1" type="dwarven" successRate="100">
                <ingredient id="1" count="2" /><ingredient id="424243" count="1" /><production id="57" count="1" /><statUse name="MP" value="30" /></item></list>
                """);
        Map<String, Object> craftRes = new l2studio.link.CraftSim(cfg, npcIdx).run(Map.of());
        String crFlags = String.valueOf(craftRes.get("rows"));
        check("craft sim: missing recipe scroll and missing ingredient reported",
                ((Number) craftRes.get("total")).intValue() == 1 && crFlags.contains("Свитка рецепта 99999 нет на сервере") && crFlags.contains("Ингредиент 424243 не существует"));
        if (ratesLv0 == null) Files.delete(ratesLv);
        else Files.writeString(ratesLv, ratesLv0);
        Map<String, Object> cfgR = cs.read("game/Rates.ini");
        List<Map<String, Object>> ce = (List<Map<String, Object>>) cfgR.get("entries");
        check("cfg: keys and comments parsed", ce.size() == 2 && "Experience multiplier".equals(ce.get(0).get("comment")) && "Drop\nsecond line".equals(ce.get(1).get("comment")));
        Map<String, Object> cset = cs.set("game/Rates.ini", Map.of("RateXp", "1"), (String) cfgR.get("hash"));
        String ini1 = Files.readString(cfgDir.resolve("Rates.ini"));
        check("cfg: only the value changed, CRLF and layout kept", ini1.equals(ini0.replace("RateXp = 55", "RateXp = 1")));
        boolean cfgStale = false;
        try {
            cs.set("game/Rates.ini", Map.of("RateXp", "2"), (String) cfgR.get("hash"));
        } catch (ApiError e) {
            cfgStale = e.status == 409;
        }
        boolean cfgBad = false;
        try {
            cs.set("game/Rates.ini", Map.of("Nope", "2"), (String) cset.get("hash"));
        } catch (ApiError e) {
            cfgBad = e.status == 400;
        }
        boolean cfgSecret = false;
        try {
            cs.read("game/Database.ini");
        } catch (ApiError e) {
            cfgSecret = true;
        }
        check("cfg: stale hash 409, unknown key refused, Database.ini hidden", cfgStale && cfgBad && cfgSecret);
        hist.undo(((Number) ((Map<String, Object>) cset.get("history")).get("id")).longValue(), f -> true, f -> { });
        check("cfg: undo restores file", Files.readString(cfgDir.resolve("Rates.ini")).equals(ini0));
        int badReload = 0;
        for (String[] rl : new String[][] {{"nope", ""}, {"html", "../x.htm"}, {"html", "C:\\x.htm"}}) {
            try {
                ctl5.reload(rl[0], rl[1]);
            } catch (ApiError e) {
                if (e.status == 400) badReload++;
            }
        }
        check("server: reload refuses unknown kind and unsafe paths", badReload == 3);
        // graceful exit through Attach runs shutdown hooks (a dummy JVM with a hook that writes a marker)
        Path dummy = work.resolve("dummy");
        Files.createDirectories(dummy);
        Path marker = dummy.resolve("hook.txt");
        Files.writeString(dummy.resolve("Dummy.java"), "public class Dummy { public static void main(String[] a) throws Exception {"
                + " Runtime.getRuntime().addShutdownHook(new Thread(() -> { try { java.nio.file.Files.writeString(java.nio.file.Path.of(a[0]), \"saved\"); } catch (Exception e) { } }));"
                + " Thread.sleep(600000); } }");
        Process dp = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java.exe").toString(), dummy.resolve("Dummy.java").toString(), marker.toString())
                .redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        Thread.sleep(2500);
        ctl5.graceful(dp.pid());
        boolean exited = dp.waitFor(20, java.util.concurrent.TimeUnit.SECONDS);
        if (!exited) dp.destroyForcibly();
        check("server: graceful stop via Attach ends the process and runs shutdown hook", exited && Files.isRegularFile(marker));
        check("skill: NPC uses 4416 (card)", ((List<Map<String, Object>>) skIdx.card(4416, 2).get("used")).stream().anyMatch(u -> "npc".equals(u.get("kind"))));

        // --- editor: update both sides, then undo
        l2studio.link.ItemEditor ed = new l2studio.link.ItemEditor(idx, dat, hist);
        Path myXml = items.resolve("custom").resolve("my.xml");
        String my0 = Files.readString(myXml);
        String names0 = sha(sys.resolve("itemname-e.dat")), grp0 = sha(sys.resolve("weapongrp.dat"));
        Map<String, Object> up = ed.update(1, Map.of(
                "server", Map.of("sets", Map.of("price", "123"), "stats", Map.of("pAtk", "9", "mAtk", "7")),
                "client", Map.of("name", "Short Sword X")));
        String my1 = Files.readString(myXml);
        check("editor: set added, stat changed, stat added", my1.contains("<set name=\"price\" val=\"123\" />")
                && my1.contains("<stat type=\"pAtk\">9</stat>") && my1.contains("<stat type=\"mAtk\">7</stat>"));
        check("editor: rest of the file untouched (comment kept)", my1.contains("<!-- keep me -->") && my1.startsWith(my0.substring(0, my0.indexOf("<item"))));
        check("editor: client name saved", "[Short Sword X]".equals(val(dat, "itemname-e.dat", "id=1", "name")));
        Map<String, Object> c1 = idx.card(1);
        check("editor: index sees the change", ((List<List<String>>) ((Map<String, Object>) c1.get("srv")).get("sets")).stream().anyMatch(s -> s.get(0).equals("price") && s.get(1).equals("123")));
        List<Map<String, Object>> upH = (List<Map<String, Object>>) up.get("history");
        for (int i = upH.size() - 1; i >= 0; i--) {
            Map<String, Object> u = hist.undo(((Number) upH.get(i).get("id")).longValue(), f -> true, f -> { });
            dat.fileChanged(Path.of((String) u.get("file")));
        }
        check("editor: undo → server XML original", Files.readString(myXml).equals(my0));
        check("editor: undo → itemname original", sha(sys.resolve("itemname-e.dat")).equals(names0));

        // --- editor: create a new item based on id 1
        Map<String, Object> cr = ed.create(Map.of("source", 1, "id", 999990, "name", "Studio Sword", "add", "Test"));
        Map<String, Object> nc = idx.card(999990);
        check("create: on server (custom/l2studio.xml)", nc.get("srv") != null
                && "stats/items/custom/l2studio.xml".equals(((Map<String, Object>) nc.get("srv")).get("file")));
        check("create: in itemname + weapongrp", nc.get("cli") != null && "weapongrp.dat".equals(((Map<String, Object>) nc.get("cli")).get("grpFile"))
                && "Studio Sword".equals(((Map<String, Object>) nc.get("cli")).get("name")));
        check("create: no missing-client problems", ((List<Map<String, Object>>) nc.get("problems")).stream()
                .noneMatch(p -> String.valueOf(p.get("code")).startsWith("NO_CLIENT")));
        boolean busy = false;
        try {
            ed.create(Map.of("source", 1, "id", 999990, "name", "Again"));
        } catch (ApiError ex) {
            busy = ex.status == 409;
        }
        check("create: taken id refused", busy);
        List<Map<String, Object>> crH = (List<Map<String, Object>>) cr.get("history");
        for (int i = crH.size() - 1; i >= 0; i--) {
            Map<String, Object> u = hist.undo(((Number) crH.get(i).get("id")).longValue(), f -> true, f -> { });
            dat.fileChanged(Path.of((String) u.get("file")));
        }
        check("create: undo → itemname + weapongrp original", sha(sys.resolve("itemname-e.dat")).equals(names0) && sha(sys.resolve("weapongrp.dat")).equals(grp0));
        check("create: undo → custom file is an empty valid list", !Files.readString(items.resolve("custom").resolve("l2studio.xml")).contains("999990")
                && ((Integer) idx.list("999990", "", "", 0, 5).get("total")) == 0);
        spawnTests(gd, npcIdx, work);
        raidTests(gd, npcIdx);
        newSpawnTests(gd, npcIdx, tex, work);
        newSkillTests(tex, work);
        aiTests(work);
        zoneTests(gd, work);
        questTests(cfg, npcIdx, work);
    }

    interface Call {
        Object run() throws Exception;
    }

    static boolean throwsApi(Call c) {
        try {
            c.run();
            return false;
        } catch (ApiError e) {
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Quest numbers: constants and literals of reward calls change by digits only; stale card, bad values, other files refused; undo. */
    @SuppressWarnings("unchecked")
    static void questTests(Config cfg, l2studio.link.NpcIndex npcIdx, Path work) throws Exception {
        Path dir = cfg.serverDir().resolve("game").resolve("data").resolve("scripts").resolve("quests").resolve("Q99999_TestQuest");
        Files.createDirectories(dir);
        String a0 = """
                /**
                 * Test Quest (99999)
                 * @author nobody
                 */
                public class Q99999_TestQuest extends Quest
                {
                	private static final int NPC = 30048;
                	private static final int MIN_LEVEL = 5;
                	private static final int ITEM_COUNT = 10;
                	private static final long ADENA_BONUS = 1000L;
                	private static final double DROP_CHANCE = 0.25;
                	public Q99999_TestQuest()
                	{
                		super(99999);
                	}
                	void done(Player player)
                	{
                		giveAdena(player, 3000, true);
                		addExpAndSp(player, 5000, 300);
                		rewardItems(player, 57, 5); giveItems(player, NPC, 2);
                		giveItems(player, 57, ITEM_COUNT);
                	}
                }
                """.replace("\n", "\r\n");
        Path f = dir.resolve("Q99999_TestQuest.java");
        Files.writeString(f, a0);
        l2studio.core.History h = new l2studio.core.History(work.resolve("qt-hist"));
        h.load();
        l2studio.link.QuestEditor qe = new l2studio.link.QuestEditor(cfg, npcIdx, h);
        Map<String, Object> ls = qe.list("99999", 0, 10);
        List<Map<String, Object>> rows = (List<Map<String, Object>>) ls.get("rows");
        check("quests: listed by id with its name from the header and MIN_LEVEL", rows.size() == 1 && "Test Quest (99999)".equals(rows.get(0).get("name")) && ((Number) rows.get(0).get("minLevel")).intValue() == 5
                && ((Number) rows.get(0).get("rewards")).intValue() == 5);
        String file = "Q99999_TestQuest/Q99999_TestQuest.java";
        Map<String, Object> card = qe.card(file);
        List<Map<String, Object>> params = (List<Map<String, Object>>) card.get("params"), calls = (List<Map<String, Object>>) card.get("calls"), others = (List<Map<String, Object>>) card.get("others");
        check("quests card: numbers (level, count, long, chance) apart from ids, 4 reward calls with a literal count", params.size() == 4 && others.size() == 1 && calls.size() == 4
                && params.stream().anyMatch(p -> "ADENA_BONUS".equals(p.get("name")) && "1000L".equals(p.get("value"))) && params.stream().anyMatch(p -> "DROP_CHANCE".equals(p.get("name")) && "0.25".equals(p.get("value"))));
        Map<String, Object> adena = calls.stream().filter(c -> "giveAdena".equals(c.get("call"))).findFirst().orElseThrow();
        Map<String, Object> exp = calls.stream().filter(c -> "addExpAndSp".equals(c.get("call"))).findFirst().orElseThrow();
        check("quests card: addExpAndSp has two editable numbers, the call with a constant as count has none editable",
                ((List<?>) exp.get("editable")).size() == 2 && calls.stream().noneMatch(c -> c.get("text").toString().contains("ITEM_COUNT")));
        int lnMin = ((Number) params.stream().filter(p -> "MIN_LEVEL".equals(p.get("name"))).findFirst().orElseThrow().get("line")).intValue();
        int lnAd = ((Number) params.stream().filter(p -> "ADENA_BONUS".equals(p.get("name"))).findFirst().orElseThrow().get("line")).intValue();
        int lnCh = ((Number) params.stream().filter(p -> "DROP_CHANCE".equals(p.get("name"))).findFirst().orElseThrow().get("line")).intValue();
        qe.edit(Map.of("file", file, "changes", List.of(
                Map.of("line", lnMin, "name", "MIN_LEVEL", "old", "5", "value", "20"),
                Map.of("line", lnAd, "name", "ADENA_BONUS", "old", "1000L", "value", "9000"),
                Map.of("line", lnCh, "name", "DROP_CHANCE", "old", "0.25", "value", "0.9"),
                Map.of("line", adena.get("line"), "call", "giveAdena", "k", 0, "arg", 1, "old", "3000", "value", "30000"),
                Map.of("line", exp.get("line"), "call", "addExpAndSp", "k", 0, "arg", 2, "old", "300", "value", "999"))));
        String a1 = Files.readString(f);
        check("quests edit: only the digits change (suffix kept), CRLF kept, the rest identical",
                a1.contains("MIN_LEVEL = 20;") && a1.contains("ADENA_BONUS = 9000L;") && a1.contains("DROP_CHANCE = 0.9;") && a1.contains("giveAdena(player, 30000, true);")
                        && a1.contains("addExpAndSp(player, 5000, 999);") && !a1.replace("\r\n", "").contains("\n")
                        && a1.replace("MIN_LEVEL = 20", "MIN_LEVEL = 5").replace("9000L", "1000L").replace("= 0.9;", "= 0.25;").replace("30000", "3000").replace("5000, 999", "5000, 300").equals(a0));
        Map<String, Object> two = calls.stream().filter(c -> "giveItems".equals(c.get("call")) && c.get("text").toString().contains("rewardItems")).findFirst().orElseThrow();
        check("quests card: the second call of a line has order 1", ((Number) two.get("k")).intValue() == 1);
        qe.edit(Map.of("file", file, "changes", List.of(Map.of("line", two.get("line"), "call", "giveItems", "k", two.get("k"), "arg", 2, "old", "2", "value", "7"))));
        check("quests edit: second call on the same line is addressed by its order", Files.readString(f).contains("rewardItems(player, 57, 5); giveItems(player, NPC, 7);"));
        check("quests edit: stale old value → 409, bad number → 400, double into int → 400, argument not allowed → 400, foreign path → 400",
                apiStatus(() -> qe.edit(Map.of("file", file, "changes", List.of(Map.of("line", lnMin, "name", "MIN_LEVEL", "old", "5", "value", "9"))))) == 409
                        && apiStatus(() -> qe.edit(Map.of("file", file, "changes", List.of(Map.of("line", lnMin, "name", "MIN_LEVEL", "old", "20", "value", "9;System.exit(0)"))))) == 400
                        && apiStatus(() -> qe.edit(Map.of("file", file, "changes", List.of(Map.of("line", lnMin, "name", "MIN_LEVEL", "old", "20", "value", "9.5"))))) == 400
                        && apiStatus(() -> qe.edit(Map.of("file", file, "changes", List.of(Map.of("line", adena.get("line"), "call", "giveAdena", "k", 0, "arg", 0, "old", "player", "value", "1"))))) == 400
                        && apiStatus(() -> qe.edit(Map.of("file", "../x.java", "changes", List.of(Map.of("line", 1, "name", "A", "old", "1", "value", "2"))))) == 400);
        List<Map<String, Object>> hs = h.list();
        for (int i = 0; i < hs.size(); i++) h.undo(((Number) hs.get(i).get("id")).longValue(), f2 -> true, f2 -> { });
        check("quests: undo restores the script byte for byte", Files.readString(f).equals(a0));
        Files.delete(f);
        Files.delete(dir);
    }

    /** Zone table: list/filter, edits of attributes/parameters/vertices, bulk, add, delete, toggle; text-level, journal, undo. */
    @SuppressWarnings("unchecked")
    static void zoneTests(Path gd, Path work) throws Exception {
        Path dir = gd.resolve("zones");
        Files.createDirectories(dir);
        String a0 = """
                <?xml version="1.0" encoding="UTF-8"?>
                <list enabled="true">
                	<!-- Damage -->
                	<zone name="dmg_one" type="DamageZone" shape="NPoly" minZ="-100" maxZ="200"> <!-- [20_21] -->
                		<stat name="dmgHPSec" val="18" />
                		<stat name="reuse" val="5000" />
                		<node X="0" Y="0" />
                		<node X="100" Y="0" />
                		<node X="100" Y="100" />
                	</zone>
                	<zone name="dmg_two" id="77" type="DamageZone" shape="NPoly" minZ="0" maxZ="10">
                		<stat name="dmgHPSec" val="2000" />
                		<node X="0" Y="0" />
                		<node X="5" Y="0" />
                		<node X="5" Y="5" />
                	</zone>
                	<zone name="round" type="PeaceZone" shape="Cylinder" minZ="0" maxZ="10" rad="500">
                		<node X="10" Y="10" />
                	</zone>
                	<zone name="boxy" type="PeaceZone" shape="Cuboid" minZ="0" maxZ="10">
                		<node X="0" Y="0" />
                		<!-- middle comment -->
                		<node X="9" Y="9" />
                	</zone>
                </list>
                """;
        String b0 = """
                <?xml version="1.0" encoding="UTF-8"?>
                <list enabled="true">
                	<zone name="water_b" type="WaterZone" shape="Cuboid" minZ="0" maxZ="10">
                		<node X="0" Y="0" />
                		<node X="9" Y="9" />
                	</zone>
                </list>
                """.replace("\n", "\r\n");
        Path fa = dir.resolve("zt_a.xml"), fb = dir.resolve("zt_b.xml");
        Files.writeString(fa, a0);
        Files.writeString(fb, b0);
        l2studio.core.History h = new l2studio.core.History(work.resolve("zt-hist"));
        h.load();
        l2studio.link.ZoneStudio zs = new l2studio.link.ZoneStudio(gd, h);
        Map<String, Object> only = new java.util.HashMap<>(Map.of("q", "zt_"));
        Map<String, Object> ls = zs.list(only, 0, 100);
        List<Map<String, Object>> rows = (List<Map<String, Object>>) ls.get("rows");
        check("zones: list finds the 5 zones with type, shape, nodes and parameters", ((Number) ls.get("total")).intValue() == 5
                && rows.stream().anyMatch(r -> "dmg_two".equals(r.get("name")) && "77".equals(r.get("id")) && "DamageZone".equals(r.get("type")) && ((Number) r.get("nodes")).intValue() == 3
                && "2000".equals(((Map<String, String>) r.get("stats")).get("dmgHPSec")))
                && rows.stream().anyMatch(r -> "round".equals(r.get("name")) && "500".equals(r.get("rad"))));
        check("zones: filter by type and by name", ((Number) zs.list(new java.util.HashMap<>(Map.of("q", "zt_", "type", "PeaceZone")), 0, 10).get("total")).intValue() == 2
                && ((Number) zs.list(new java.util.HashMap<>(Map.of("q", "dmg_one")), 0, 10).get("total")).intValue() == 1);
        Map<String, Object> card = zs.zone("zones/zt_a.xml", 0, "dmg_one");
        check("zones: card has parameters and vertices", ((List<?>) card.get("stats")).size() == 2 && ((List<?>) card.get("nodes")).size() == 3);
        // --- single edit
        Map<String, Object> st = new java.util.HashMap<>();
        st.put("dmgHPSec", "36");
        st.put("reuse", null);
        st.put("default_enabled", "false");
        zs.edit(Map.of("file", "zones/zt_a.xml", "ord", 0, "name", "dmg_one", "set", Map.of("maxZ", "300"), "stats", st));
        String a1 = Files.readString(fa);
        check("zones edit: attribute and parameter changed, parameter removed with its line, new one added, comment kept",
                a1.contains("maxZ=\"300\"> <!-- [20_21] -->") && a1.contains("<stat name=\"dmgHPSec\" val=\"36\" />") && !a1.contains("reuse")
                        && a1.contains("\t\t<stat name=\"default_enabled\" val=\"false\" />\n\t\t<node X=\"0\" Y=\"0\" />") && a1.contains("<!-- Damage -->")
                        && a1.contains("name=\"dmg_two\" id=\"77\""));
        check("zones edit: stale name → 409, bad values → 400, name/type not editable, radius only on cylinders, foreign path → 400",
                apiStatus(() -> zs.edit(Map.of("file", "zones/zt_a.xml", "ord", 0, "name", "other", "set", Map.of("maxZ", "1")))) == 409
                        && apiStatus(() -> zs.edit(Map.of("file", "zones/zt_a.xml", "ord", 0, "name", "dmg_one", "set", Map.of("maxZ", "x")))) == 400
                        && apiStatus(() -> zs.edit(Map.of("file", "zones/zt_a.xml", "ord", 0, "name", "dmg_one", "set", Map.of("name", "y")))) == 400
                        && apiStatus(() -> zs.edit(Map.of("file", "zones/zt_a.xml", "ord", 0, "name", "dmg_one", "set", Map.of("rad", "5")))) == 400
                        && apiStatus(() -> zs.edit(Map.of("file", "zones/zt_a.xml", "ord", 0, "name", "dmg_one", "stats", Map.of("a", "b\"c")))) == 400
                        && apiStatus(() -> zs.edit(Map.of("file", "spawns/x.xml", "ord", 0, "name", "dmg_one", "set", Map.of("maxZ", "1")))) == 400);
        // --- vertices
        zs.edit(Map.of("file", "zones/zt_a.xml", "ord", 0, "name", "dmg_one", "nodes", List.of(List.of(0, 0), List.of(200, 0), List.of(200, 200), List.of(0, 200))));
        String a2 = Files.readString(fa);
        check("zones nodes: 4 vertices replace 3, indentation kept", a2.contains("\t\t<node X=\"200\" Y=\"200\" />\n\t\t<node X=\"0\" Y=\"200\" />\n\t</zone>"));
        check("zones nodes: wrong count for the shape → 400, comment between vertices → 400",
                apiStatus(() -> zs.edit(Map.of("file", "zones/zt_a.xml", "ord", 0, "name", "dmg_one", "nodes", List.of(List.of(0, 0), List.of(1, 1))))) == 400
                        && apiStatus(() -> zs.edit(Map.of("file", "zones/zt_a.xml", "ord", 3, "name", "boxy", "nodes", List.of(List.of(0, 0), List.of(5, 5))))) == 400);
        zs.edit(Map.of("file", "zones/zt_a.xml", "ord", 2, "name", "round", "set", Map.of("rad", "900")));
        check("zones edit: cylinder radius", Files.readString(fa).contains("rad=\"900\""));
        // --- bulk
        Map<String, Object> bf = new java.util.HashMap<>(Map.of("q", "zt_", "type", "DamageZone"));
        Map<String, Object> dry = zs.bulk(Map.of("filter", bf, "op", "mulStat", "stat", "dmgHPSec", "value", "0.5", "dryRun", true));
        check("zones bulk: preview counts and writes nothing", ((Number) dry.get("changed")).intValue() == 2 && Boolean.FALSE.equals(dry.get("applied")) && Files.readString(fa).contains("val=\"2000\""));
        Map<String, Object> done = zs.bulk(Map.of("filter", bf, "op", "mulStat", "stat", "dmgHPSec", "value", "0.5"));
        String a3 = Files.readString(fa);
        check("zones bulk: ×0.5 on the parameter of both zones, one journal entry per file", Boolean.TRUE.equals(done.get("applied")) && a3.contains("val=\"18\"") && a3.contains("val=\"1000\"")
                && ((List<?>) done.get("history")).size() == 1);
        Map<String, Object> setZ = zs.bulk(Map.of("filter", Map.of("q", "zt_", "type", "WaterZone"), "op", "setZ", "stat", "maxZ", "value", "99"));
        String b1 = Files.readString(fb);
        check("zones bulk: setZ on a CRLF file keeps CRLF", ((Number) setZ.get("changed")).intValue() == 1 && b1.contains("maxZ=\"99\"") && b1.contains("\r\n") && !b1.replace("\r\n", "").contains("\n"));
        Map<String, Object> missing = zs.bulk(Map.of("filter", Map.of("q", "zt_", "type", "PeaceZone"), "op", "setStat", "stat", "NoBookmark", "value", "true", "addMissing", true));
        check("zones bulk: setStat with addMissing adds the parameter to both peace zones", ((Number) missing.get("changed")).intValue() == 2 && Files.readString(fa).split("NoBookmark", -1).length == 3);
        check("zones bulk: bad op / factor → 400",
                apiStatus(() -> zs.bulk(Map.of("filter", bf, "op", "zap", "stat", "x", "value", "1"))) == 400
                        && apiStatus(() -> zs.bulk(Map.of("filter", bf, "op", "mulStat", "stat", "dmgHPSec", "value", "0"))) == 400);
        String before = Files.readString(fa), beforeB = Files.readString(fb);
        check("zones: minZ above maxZ refused, a bulk refusal leaves every file untouched",
                apiStatus(() -> zs.edit(Map.of("file", "zones/zt_a.xml", "ord", 0, "name", "dmg_one", "set", Map.of("minZ", "5000")))) == 400
                        && apiStatus(() -> zs.bulk(Map.of("filter", Map.of("q", "zt_"), "op", "setZ", "stat", "minZ", "value", "50"))) == 400
                        && Files.readString(fa).equals(before) && Files.readString(fb).equals(beforeB));
        // --- add / delete / toggle
        zs.add(Map.of("file", "zones/zt_a.xml", "name", "new_peace", "type", "PeaceZone", "shape", "Cuboid", "minZ", "-50", "maxZ", "50", "nodes", List.of(List.of(1, 2), List.of(3, 4)), "stats", Map.of("NoBookmark", "true")));
        String a4 = Files.readString(fa);
        check("zones add: new zone at the end of the list, well-formed", a4.contains("<zone name=\"new_peace\" type=\"PeaceZone\" shape=\"Cuboid\" minZ=\"-50\" maxZ=\"50\">") && a4.trim().endsWith("</zone>\n</list>"));
        check("zones add: unknown type / bad shape / 1 vertex for a cuboid → 400",
                apiStatus(() -> zs.add(Map.of("file", "zones/zt_a.xml", "name", "n", "type", "NoSuchZone", "shape", "Cuboid", "minZ", "0", "maxZ", "1", "nodes", List.of(List.of(1, 2), List.of(3, 4))))) == 400
                        && apiStatus(() -> zs.add(Map.of("file", "zones/zt_a.xml", "name", "n", "type", "PeaceZone", "shape", "Oval", "minZ", "0", "maxZ", "1", "nodes", List.of(List.of(1, 2))))) == 400
                        && apiStatus(() -> zs.add(Map.of("file", "zones/zt_a.xml", "name", "n", "type", "PeaceZone", "shape", "Cuboid", "minZ", "0", "maxZ", "1", "nodes", List.of(List.of(1, 2))))) == 400);
        zs.delete(Map.of("file", "zones/zt_a.xml", "ord", 4, "name", "new_peace"));
        zs.delete(Map.of("file", "zones/zt_a.xml", "ord", 1, "name", "dmg_two"));
        String a5 = Files.readString(fa);
        check("zones delete: zone with its lines removed, neighbours kept, stale name → 409", !a5.contains("dmg_two") && !a5.contains("new_peace") && a5.contains("name=\"round\"")
                && apiStatus(() -> zs.delete(Map.of("file", "zones/zt_a.xml", "ord", 0, "name", "dmg_two"))) == 409);
        zs.toggle(Map.of("file", "zones/zt_b.xml", "enabled", false));
        check("zones toggle: list enabled=\"false\"", Files.readString(fb).contains("<list enabled=\"false\">")
                && ((Number) zs.list(new java.util.HashMap<>(Map.of("kind", "disabled", "q", "zt_b")), 0, 10).get("total")).intValue() == 1);
        // --- undo of everything restores the original text
        List<Map<String, Object>> hs = h.list();
        for (int i = 0; i < hs.size(); i++) h.undo(((Number) hs.get(i).get("id")).longValue(), f -> true, f -> { });
        check("zones: undoing the journal newest-first restores both files byte for byte", Files.readString(fa).equals(a0) && Files.readString(fb).equals(b0));
        Files.delete(fa);
        Files.delete(fb);
    }

    /** Spawn table: list/filter, single and bulk edits, add, delete, toggle; text-level (comments, EOL), journal, undo. */
    @SuppressWarnings("unchecked")
    static void spawnTests(Path gd, l2studio.link.NpcIndex npcIdx, Path work) throws Exception {
        Path dir = gd.resolve("spawns").resolve("spt");
        Files.createDirectories(dir);
        String a0 = """
                <?xml version="1.0" encoding="UTF-8"?>
                <list enabled="true">
                	<spawn zone="z_a">
                		<territory minZ="-100" maxZ="100"><node x="0" y="0" /><node x="1000" y="0" /><node x="1000" y="1000" /></territory>
                		<npc id="20001" count="4" respawnDelay="60" /> <!-- Test Wolf -->
                		<npc id="20002" count="2" respawnDelay="30" respawnRandom="5" />
                	</spawn>
                	<spawn name="fixed">
                		<npc id="20002" x="1" y="2" z="3" respawnDelay="30" />
                	</spawn>
                	<spawn zone="z_b"><group><npc id="20001" count="1" /></group></spawn>
                </list>
                """;
        String b0 = """
                <?xml version="1.0" encoding="UTF-8"?>
                <list enabled="true">
                	<spawn zone="z_c">
                		<territory minZ="0" maxZ="10"><node x="0" y="0" /><node x="9" y="0" /><node x="9" y="9" /></territory>
                		<npc id="20001" count="10" respawnDelay="100" />
                	</spawn>
                </list>
                """.replace("\n", "\r\n");
        Path fa = dir.resolve("a.xml"), fb = dir.resolve("b.xml");
        Files.writeString(fa, a0);
        Files.writeString(fb, b0);
        l2studio.core.History h = new l2studio.core.History(work.resolve("spt-hist"));
        h.load();
        l2studio.link.SpawnStudio sp = new l2studio.link.SpawnStudio(gd, npcIdx, h);
        Map<String, Object> f = new java.util.HashMap<>(Map.of("folder", "spt"));
        Map<String, Object> ls = sp.list(f, 0, 100);
        List<Map<String, Object>> rows = (List<Map<String, Object>>) ls.get("rows");
        check("spawns: list finds the 5 entries (group entered), names and kinds", ((Number) ls.get("total")).intValue() == 5
                && rows.stream().anyMatch(r -> r.get("id").equals(20001) && "Test Wolf".equals(r.get("name")) && Boolean.TRUE.equals(r.get("territory")))
                && rows.stream().anyMatch(r -> "fixed".equals(r.get("where")) && Boolean.FALSE.equals(r.get("territory")) && "1".equals(r.get("x"))));
        check("spawns: filter by id and by kind", ((Number) sp.list(new java.util.HashMap<>(Map.of("folder", "spt", "q", "20002")), 0, 10).get("total")).intValue() == 2
                && ((Number) sp.list(new java.util.HashMap<>(Map.of("folder", "spt", "kind", "point")), 0, 10).get("total")).intValue() == 1);
        // --- single edit: only the tag changes, comment and neighbours stay
        sp.edit(Map.of("file", "spawns/spt/a.xml", "ord", 0, "id", 20001, "set", Map.of("count", "8", "chaseRange", "700")));
        String a1 = Files.readString(fa);
        check("spawns edit: count changed, chaseRange added, comment and the rest kept", a1.contains("<npc id=\"20001\" count=\"8\" respawnDelay=\"60\" chaseRange=\"700\" /> <!-- Test Wolf -->")
                && a1.replace("count=\"8\"", "count=\"4\"").replace(" chaseRange=\"700\"", "").equals(a0));
        Map<String, String> rm = new java.util.HashMap<>();
        rm.put("respawnRandom", "");
        sp.edit(Map.of("file", "spawns/spt/a.xml", "ord", 1, "id", 20002, "set", rm));
        check("spawns edit: empty optional value removes the attribute", !Files.readString(fa).contains("respawnRandom"));
        check("spawns edit: stale id → 409, bad values → 400, unknown field → 400, foreign path → 400",
                apiStatus(() -> sp.edit(Map.of("file", "spawns/spt/a.xml", "ord", 0, "id", 20002, "set", Map.of("count", "1")))) == 409
                        && apiStatus(() -> sp.edit(Map.of("file", "spawns/spt/a.xml", "ord", 0, "id", 20001, "set", Map.of("count", "0")))) == 400
                        && apiStatus(() -> sp.edit(Map.of("file", "spawns/spt/a.xml", "ord", 0, "id", 20001, "set", Map.of("count", "x")))) == 400
                        && apiStatus(() -> sp.edit(Map.of("file", "spawns/spt/a.xml", "ord", 0, "id", 20001, "set", Map.of("x", "5")))) == 400
                        && apiStatus(() -> sp.edit(Map.of("file", "stats/npcs/t.xml", "ord", 0, "id", 1, "set", Map.of("count", "1")))) == 400
                        && apiStatus(() -> sp.edit(Map.of("file", "spawns/../x.xml", "ord", 0, "id", 1, "set", Map.of("count", "1")))) == 400);
        // --- bulk: preview writes nothing, apply is one journal entry per file, CRLF kept
        String aBefore = Files.readString(fa), bBefore = Files.readString(fb);
        Map<String, Object> dry = sp.bulk(new java.util.HashMap<>(Map.of("filter", Map.of("folder", "spt"), "op", "mulRespawn", "value", 0.5, "dryRun", true)));
        check("spawns bulk: preview counts (4 with respawn, 1 group entry without is skipped), nothing written",
                ((Number) dry.get("changed")).intValue() == 4 && ((Number) dry.get("skipped")).intValue() == 1 && ((Number) dry.get("files")).intValue() == 2
                        && Boolean.FALSE.equals(dry.get("applied")) && Files.readString(fa).equals(aBefore) && Files.readString(fb).equals(bBefore));
        Map<String, Object> done = sp.bulk(new java.util.HashMap<>(Map.of("filter", Map.of("folder", "spt"), "op", "mulRespawn", "value", 0.5)));
        String a2 = Files.readString(fa), b2 = Files.readString(fb);
        check("spawns bulk: respawn halved in both files, 2 journal entries, CRLF kept", Boolean.TRUE.equals(done.get("applied")) && ((List<?>) done.get("history")).size() == 2
                && a2.contains("count=\"8\" respawnDelay=\"30\"") && a2.contains("id=\"20002\" count=\"2\" respawnDelay=\"15\"") && a2.contains("x=\"1\" y=\"2\" z=\"3\" respawnDelay=\"15\"")
                && b2.contains("respawnDelay=\"50\"") && !b2.replace("\r\n", "").contains("\n"));
        Map<String, Object> cnt = sp.bulk(new java.util.HashMap<>(Map.of("filter", Map.of("folder", "spt", "kind", "territory"), "op", "mulCount", "value", 2)));
        check("spawns bulk: counts doubled only for territory entries", ((Number) cnt.get("changed")).intValue() == 4 && Files.readString(fa).contains("count=\"16\"")
                && Files.readString(fa).contains("id=\"20001\" count=\"2\"") && Files.readString(fb).contains("count=\"20\""));
        check("spawns bulk: bad operation or factor refused", apiStatus(() -> sp.bulk(new java.util.HashMap<>(Map.of("filter", Map.of(), "op", "mulCount", "value", 0)))) == 400
                && apiStatus(() -> sp.bulk(new java.util.HashMap<>(Map.of("filter", Map.of(), "op", "explode", "value", 2)))) == 400);
        // --- add / delete / toggle
        sp.add(Map.of("file", "spawns/spt/a.xml", "spawnOrd", 0, "id", 20002, "count", 3, "respawnDelay", 40));
        String a3 = Files.readString(fa);
        check("spawns add: new line after the block's last npc, same indent, name comment", a3.contains("\t\t<npc id=\"20002\" count=\"3\" respawnDelay=\"40\" /> <!-- Test Pup -->\n\t</spawn>"));
        check("spawns add: block without territory or unknown NPC refused", apiStatus(() -> sp.add(Map.of("file", "spawns/spt/a.xml", "spawnOrd", 1, "id", 20002))) == 400
                && apiStatus(() -> sp.add(Map.of("file", "spawns/spt/a.xml", "spawnOrd", 0, "id", 424242))) == 400);
        sp.delete(Map.of("file", "spawns/spt/a.xml", "ord", 0, "id", 20001));
        String a4 = Files.readString(fa);
        check("spawns delete: the entry and its trailing comment are gone, the block stays", !a4.contains("Test Wolf") && a4.contains("<spawn zone=\"z_a\">") && a4.contains("id=\"20002\" count=\"4\""));
        sp.delete(Map.of("file", "spawns/spt/a.xml", "ord", 2, "id", 20002));
        check("spawns delete: last npc of a block removes the empty block", !Files.readString(fa).contains("name=\"fixed\""));
        sp.toggle(Map.of("file", "spawns/spt/b.xml", "enabled", false));
        check("spawns toggle: list disabled", Files.readString(fb).contains("<list enabled=\"false\">") && ((Number) sp.list(new java.util.HashMap<>(Map.of("folder", "spt", "kind", "disabled")), 0, 10).get("total")).intValue() == 1);
        // --- everything undoes to the original bytes
        for (Map<String, Object> e : new ArrayList<>(h.list())) {
            if (Boolean.TRUE.equals(e.get("undone")) || "undo".equals(e.get("action"))) continue;
            h.undo(((Number) e.get("id")).longValue(), x -> true, x -> { });
        }
        check("spawns undo: both files back to the original bytes", Files.readString(fa).equals(a0) && Files.readString(fb).equals(b0));
        deleteTree(dir);
    }

    /** Spawn files of servers built after 12.12.2026: territories, respawnTime="45sec", raid bosses with dbSave; then every real file of the server, on a copy. */
    @SuppressWarnings("unchecked")
    static void newSpawnTests(Path mainData, l2studio.link.NpcIndex npcIdx, TexStore tex, Path work) throws Exception {
        Path gd = work.resolve("newfmt").resolve("data");
        Path dir = gd.resolve("spawns").resolve("nf");
        Files.createDirectories(dir);
        Files.createDirectories(gd.resolve("teleporters"));
        String a0 = """
                <?xml version="1.0" encoding="UTF-8"?>
                <list>
                	<spawn name="n_a">
                		<territories>
                			<territory name="n_a" minZ="-100" maxZ="100">
                				<node x="0" y="0" />
                				<node x="1000" y="0" />
                				<node x="1000" y="1000" />
                			</territory>
                		</territories>
                		<npc id="20001" count="4" respawnTime="60sec" respawnRandom="1min" /> <!-- Test Wolf -->
                		<group selection="random" spawnByDefault="false">
                			<npc id="20002" count="2" respawnTime="30sec" />
                		</group>
                	</spawn>
                	<spawn name="n_a">
                		<territories>
                			<territory name="n_a" minZ="0" maxZ="50">
                				<node x="5" y="5" />
                				<node x="50" y="5" />
                				<node x="50" y="50" />
                			</territory>
                		</territories>
                		<npc id="20002" count="1" respawnTime="10sec" />
                	</spawn>
                	<spawn name="bosses">
                		<npc id="25001" x="100" y="200" z="-300" respawnTime="24hour" respawnRandom="12hour" dbSave="true" /> <!-- Test Raid -->
                	</spawn>
                </list>
                """;
        Path fa = dir.resolve("a.xml");
        Files.writeString(fa, a0);
        l2studio.core.History h = new l2studio.core.History(work.resolve("newfmt").resolve("hist"));
        h.load();
        l2studio.link.SpawnStudio sp = new l2studio.link.SpawnStudio(gd, npcIdx, h);
        Map<String, Object> ls = sp.list(new java.util.HashMap<>(), 0, 100);
        List<Map<String, Object>> rows = (List<Map<String, Object>>) ls.get("rows");
        check("new spawns: respawn shown in seconds, group entry off by default, file toggle not offered", rows.size() == 4 && Boolean.FALSE.equals(ls.get("canToggle"))
                && "60".equals(rows.get(0).get("respawnDelay")) && "60".equals(rows.get(0).get("respawnRandom")) && Boolean.TRUE.equals(rows.get(1).get("disabled"))
                && Boolean.FALSE.equals(rows.get(0).get("disabled")) && "86400".equals(rows.get(3).get("respawnDelay")));
        sp.edit(Map.of("file", "spawns/nf/a.xml", "ord", 0, "id", 20001, "set", Map.of("respawnDelay", "90", "respawnRandom", "120")));
        String a1 = Files.readString(fa);
        check("new spawns edit: respawnTime written with a unit, minutes kept, no respawnDelay", a1.contains("<npc id=\"20001\" count=\"4\" respawnTime=\"90sec\" respawnRandom=\"2min\" /> <!-- Test Wolf -->")
                && !a1.contains("respawnDelay"));
        sp.add(Map.of("file", "spawns/nf/a.xml", "spawnOrd", 0, "id", 20002, "count", 3, "respawnDelay", 40));
        String a2 = Files.readString(fa);
        check("new spawns add: line in the new format, before the group", a2.contains("\t\t<npc id=\"20002\" count=\"3\" respawnTime=\"40sec\" /> <!-- ") && a2.indexOf("40sec") < a2.indexOf("<group"));
        check("new spawns: file toggle refused", apiStatus(() -> sp.toggle(Map.of("file", "spawns/nf/a.xml", "enabled", false))) == 409);

        // ---- map
        l2studio.link.WorldMap wm = new l2studio.link.WorldMap(gd, tex, npcIdx, work.resolve("cache"), h);
        Map<String, Object> l = wm.layers();
        List<Map<String, Object>> tr = (List<Map<String, Object>>) l.get("territories");
        List<List<Object>> pts = (List<List<Object>>) l.get("points");
        check("new map: two territories of one name are both drawn, each with its own NPCs", tr.size() == 2 && "n_a".equals(tr.get(0).get("name")) && "n_a".equals(tr.get(1).get("name"))
                && ((List<?>) tr.get(0).get("npcs")).size() == 3 && ((List<?>) tr.get(1).get("npcs")).size() == 1);
        check("new map: boss point with respawn in seconds, enabled", pts.size() == 1 && pts.get(0).get(0).equals(25001) && pts.get(0).get(5).equals(86400) && pts.get(0).get(6).equals(0));
        wm.saveTerritory(new java.util.HashMap<>(Map.of("file", "spawns/nf/a.xml", "ord", 1, "pts0", List.of(5, 5, 50, 5, 50, 50), "pts", List.of(5, 5, 70, 5, 70, 70))));
        String a3 = Files.readString(fa);
        check("new map edit: only the second territory changed", a3.contains("<node x=\"70\" y=\"70\" />") && a3.contains("<node x=\"1000\" y=\"1000\" />") && !a3.contains("x=\"50\" y=\"50\""));
        wm.addPoint(new java.util.HashMap<>(Map.of("id", 20002, "x", 100, "y", 200, "z", -300, "respawn", 45)));
        String st = Files.readString(gd.resolve("spawns").resolve("l2studio").resolve("studio.xml"));
        check("new map edit: a new point is written in the new format", st.contains("respawnTime=\"45sec\"") && !st.contains("enabled=") && !st.contains("respawnDelay"));

        // ---- raid bosses
        Path bossNpcs = mainData.resolve("stats").resolve("npcs").resolve("rb_test2.xml");
        Files.writeString(bossNpcs, BOSS_NPCS);
        l2studio.core.History.version++;
        List<String> sql = new ArrayList<>();
        boolean[] up = {true}, game = {false};
        long soon = System.currentTimeMillis() + 3_600_000;
        l2studio.link.RaidBossFiles rb = new l2studio.link.RaidBossFiles(npcIdx, sp, new l2studio.link.RaidBossStudio.Db() {
            public boolean up() {
                return up[0];
            }

            public List<List<String>> select(String q) {
                return List.of(List.of("25001", String.valueOf(soon), "9000"));
            }

            public void write(String q) {
                sql.add(q);
            }
        }, () -> game[0]);
        java.util.function.Function<Integer, Map<String, Object>> boss = id -> {
            try {
                return ((List<Map<String, Object>>) rb.list().get("bosses")).stream().filter(b -> b.get("id").equals(id)).findFirst().orElseThrow();
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
        check("new raid list: place and respawn from the file, timer from npc_respawns", ((Number) boss.apply(25001).get("delay")).longValue() == 86400 && "dead".equals(boss.apply(25001).get("state"))
                && Boolean.FALSE.equals(boss.apply(25002).get("hasSpawn")));
        rb.edit(Map.of("id", 25001, "set", Map.of("delay", "43200", "x", "111")));
        check("new raid edit: hours kept, place moved, nothing written to the database", Files.readString(fa).contains("<npc id=\"25001\" x=\"111\" y=\"200\" z=\"-300\" respawnTime=\"12hour\" respawnRandom=\"12hour\" dbSave=\"true\" />") && sql.isEmpty());
        rb.add(Map.of("id", 25002, "x", 1, "y", 2, "z", 3));
        check("new raid add: line next to the other bosses", Files.readString(fa).contains("\t\t<npc id=\"25002\" x=\"1\" y=\"2\" z=\"3\" respawnTime=\"24hour\" respawnRandom=\"12hour\" dbSave=\"true\" /> <!-- "));
        Map<String, Object> bk = rb.bulk(new java.util.HashMap<>(Map.of("op", "mulRespawn", "value", 0.5)));
        check("new raid bulk: both bosses twice as fast", ((Number) bk.get("changed")).intValue() == 2 && Files.readString(fa).contains("respawnTime=\"6hour\" respawnRandom=\"6hour\"") && Files.readString(fa).contains("respawnTime=\"12hour\" respawnRandom=\"6hour\""));
        check("new raid: respawn 0, an epic, a second spawn and a running server are refused", apiStatus(() -> rb.edit(Map.of("id", 25001, "set", Map.of("delay", "0")))) == 400
                && apiStatus(() -> sp.edit(Map.of("file", "spawns/nf/a.xml", "ord", 4, "id", 25001, "set", Map.of("respawnDelay", "0")))) == 400
                && apiStatus(() -> rb.add(Map.of("id", 25009, "x", 1, "y", 2, "z", 3))) == 400 && apiStatus(() -> rb.add(Map.of("id", 25001, "x", 1, "y", 2, "z", 3))) == 409);
        rb.delete(Map.of("id", 25002));
        rb.resetTimers(Map.of());
        game[0] = true;
        check("new raid: delete, timers reset in npc_respawns only while the game server is stopped", !Files.readString(fa).contains("25002") && sql.equals(List.of("UPDATE npc_respawns SET respawnTime = 0"))
                && apiStatus(() -> rb.resetTimers(Map.of())) == 409);
        undoAll(h);
        check("new spawns undo: the file is back to the original bytes", Files.readString(fa).equals(a0));

        Files.deleteIfExists(bossNpcs);

        // ---- every spawn file of the real server, on a copy
        Path real = testServer == null ? null : testServer.resolve("game").resolve("data");
        if (real == null || !l2studio.link.RaidBossFiles.serves(real)) return;
        Path cp = work.resolve("realspawns").resolve("data");
        Files.createDirectories(cp.resolve("teleporters"));
        Map<Path, byte[]> before = new java.util.LinkedHashMap<>();
        try (java.util.stream.Stream<Path> s = Files.walk(real.resolve("spawns"))) {
            for (Path p : (Iterable<Path>) s.filter(Files::isRegularFile)::iterator) {
                Path to = cp.resolve(real.relativize(p).toString());
                Files.createDirectories(to.getParent());
                Files.copy(p, to);
                before.put(to, Files.readAllBytes(p));
            }
        }
        l2studio.core.History h2 = new l2studio.core.History(work.resolve("realspawns").resolve("hist"));
        h2.load();
        l2studio.link.SpawnStudio rs = new l2studio.link.SpawnStudio(cp, npcIdx, h2);
        Map<String, Object> l2 = new l2studio.link.WorldMap(cp, tex, npcIdx, work.resolve("cache"), h2).layers();
        long lost = ((List<String>) l2.get("issues")).stream().filter(x -> x.contains("без координат")).count();
        int terr = 0;
        for (Path p : before.keySet()) terr += Files.readString(p).split("<(banned_)?territory ", -1).length - 1;
        check("real spawns: every territory of the files is on the map (" + terr + "), entries without a place: " + lost, ((List<?>) l2.get("territories")).size() == terr && lost == 0);
        Map<String, Object> done = rs.bulk(new java.util.HashMap<>(Map.of("filter", Map.of(), "op", "mulRespawn", "value", 3)));
        int badTime = 0, times = 0;
        for (Path p : before.keySet()) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("respawn(?:Time|Random|Delay)=\"([^\"]*)\"").matcher(Files.readString(p));
            while (m.find()) {
                times++;
                if (!m.group(1).matches("\\d+(sec|min|hour|day)s?")) badTime++;
            }
        }
        check("real spawns bulk: " + done.get("changed") + " entries ×3, all " + times + " times stay readable for the server", Boolean.TRUE.equals(done.get("applied")) && ((Number) done.get("changed")).intValue() > 15000 && badTime == 0);
        undoAll(h2);
        int differ = 0;
        for (Map.Entry<Path, byte[]> e : before.entrySet()) if (!java.util.Arrays.equals(e.getValue(), Files.readAllBytes(e.getKey()))) differ++;
        check("real spawns undo: all " + before.size() + " files byte for byte as before", differ == 0);
    }

    /** Skills since 12.2026: values per level instead of tables. Reads, edits and undoes a sample, then reads every skill of the real server. */
    @SuppressWarnings("unchecked")
    static void newSkillTests(TexStore tex, Path work) throws Exception {
        Path srv = work.resolve("newskill");
        Path dir = srv.resolve("game").resolve("data").resolve("stats").resolve("skills");
        Files.createDirectories(dir);
        Files.createDirectories(dir.resolveSibling("items"));
        Files.createDirectories(dir.resolveSibling("npcs"));
        Files.writeString(srv.resolve("game").resolve("data").resolve("EnchantSkillGroups.xml"), "<list><group id=\"1\">" + "<enchant level=\"1\" />".repeat(4) + "</group></list>");
        String s0 = """
                <?xml version="1.0" encoding="UTF-8"?>
                <list>
                	<skill id="1068" toLevel="3" name="Might" enchantGroup1="1">
                		<icon>icon.skill1068</icon>
                		<operateType>A2</operateType>
                		<abnormalTime>1200</abnormalTime>
                		<mpConsume>
                			<value level="1">8</value>
                			<value level="2">16</value>
                			<value level="3">28</value>
                		</mpConsume>
                		<mpConsume>
                			<value fromLevel="3" toLevel="3" fromSubLevel="101" toSubLevel="102">27</value>
                			<value fromLevel="3" toLevel="3" fromSubLevel="103" toSubLevel="104">26</value>
                		</mpConsume>
                		<effects>
                			<effect name="StatModify" fromLevel="1" toLevel="3">
                				<stat>pAtk</stat>
                				<amount>
                					<value level="1">8</value>
                					<value level="2">12</value>
                					<value level="3">15</value>
                				</amount>
                			</effect>
                		</effects>
                	</skill>
                </list>
                """;
        Path f = dir.resolve("s.xml");
        Files.writeString(f, s0);
        java.util.function.Function<Path, l2studio.link.SkillIndex> open = server -> {
            try {
                Path d = Files.createDirectories(work.resolve("newskill-data-" + server.getFileName()));
                Files.writeString(d.resolve("config.json"), Json.write(Map.of("clientDir", work.resolve("client").toString(), "serverDir", server.toString(), "autoDetect", false)));
                Config c = new Config(d.resolve("config.json"));
                c.load();
                l2studio.core.History h = new l2studio.core.History(d);
                h.load();
                l2studio.dat.DatStore ds = new l2studio.dat.DatStore(c, h, work, work.resolve("cache"));
                l2studio.link.ItemIndex it = new l2studio.link.ItemIndex(c, ds, tex);
                return new l2studio.link.SkillIndex(c, ds, tex, it, new l2studio.link.NpcIndex(c, ds, it));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
        l2studio.core.History h = new l2studio.core.History(work.resolve("newskill-hist"));
        h.load();
        l2studio.link.SkillIndex idx = open.apply(srv);
        l2studio.link.SkillEditor ed = new l2studio.link.SkillEditor(idx, h);
        Map<String, Object> x = ed.read(1068);
        List<Map<String, Object>> tb = (List<Map<String, Object>>) x.get("tables");
        check("new skills: 3 levels, level values shown as tables, enchant values kept apart", x.get("levels").equals(3) && tb.size() == 2
                && "#mpConsume".equals(tb.get(0).get("name")) && tb.get(0).get("values").equals(List.of("8", "16", "28")) && "#StatModify.amount".equals(tb.get(1).get("name")));
        String card = Json.write(idx.card(1068, 2)), ench = Json.write(idx.card(1068, 103));
        check("new skills card: value of the level and of the enchant level", card.contains("[\"mpConsume\",\"16\",\"#mpConsume\",\"\"]") && ench.contains("[\"mpConsume\",\"26\",\"#mpConsume@1\",\"1\"]"));
        ed.update(1068, Map.of("tables", Map.of("#StatModify.amount", List.of("10", "12", "20")), "props", Map.of("abnormalTime", "3600")));
        String s1 = Files.readString(f);
        check("new skills edit: only the changed values are rewritten", s1.equals(s0.replace("<value level=\"1\">8</value>\n\t\t\t\t\t<value level=\"2\">12", "<value level=\"1\">10</value>\n\t\t\t\t\t<value level=\"2\">12").replace(">15<", ">20<").replace(">1200<", ">3600<")));
        Map<String, Object> bt = ed.batch(Map.of("table", "#mpConsume", "op", "scale", "value", 0.5, "select", Map.of("all", true), "apply", true));
        check("new skills batch: MP halved, enchant values untouched", bt.get("written").equals(1) && Files.readString(f).contains("<value level=\"3\">14</value>") && Files.readString(f).contains("toSubLevel=\"102\">27<"));
        check("new skills: another number of levels is refused", apiStatus(() -> ed.update(1068, Map.of("levels", 4, "tables", Map.of()))) == 400);
        undoAll(h);
        check("new skills undo: original bytes", Files.readString(f).equals(s0));
        if (testServer == null || !l2studio.link.RaidBossFiles.serves(testServer.resolve("game").resolve("data"))) return;
        l2studio.link.SkillIndex ri = open.apply(testServer);
        l2studio.link.SkillEditor re = new l2studio.link.SkillEditor(ri, h);
        Map<String, Object> might = re.read(1068);
        check("real skills: Might has 3 levels and editable values", might.get("levels").equals(3) && Json.write(might).contains("\"#StatModify.amount\""));
    }

    /** The assistant with a pretended Ollama: tools, suggestions that write nothing by themselves, closed files, the whole question loop. */
    @SuppressWarnings("unchecked")
    static void aiTests(Path work) throws Exception {
        java.util.Set<String> running = java.util.Set.of();
        try {
            running = l2studio.core.Env.processNames();
        } catch (Throwable e) {
            System.out.println("  " + e);
        }
        check("client check: programs whose path Windows hides (started as administrator) are seen too", running.contains("csrss.exe") && running.contains("java.exe") && !running.contains("no-such.exe"));

        Path srv = work.resolve("ai").resolve("server"), gd = srv.resolve("game").resolve("data"), cf = srv.resolve("game").resolve("config");
        Files.createDirectories(gd.resolve("html"));
        Files.createDirectories(gd.resolve("stats").resolve("items"));
        Files.createDirectories(cf);
        Files.createDirectories(srv.resolve("login").resolve("config"));
        Files.writeString(cf.resolve("Rates.ini"), "# Experience multiplier\r\nRateXp = 1\r\n\r\n# Drop of adena\r\nRateAdena = 2.5\r\nUseIt = True\r\n");
        Files.writeString(cf.resolve("Database.ini"), "Password = TOPSECRET\n");
        Files.writeString(cf.resolve("Mail.ini"), "MailPassword = TOPSECRET\nPort = 25\n");
        Files.writeString(srv.resolve("outside.xml"), "<a/>");
        Path xml = gd.resolve("stats").resolve("items").resolve("a.xml");
        Files.writeString(xml, "<list>\r\n\t<item id=\"57\" name=\"Adena\">\r\n\t\t<set name=\"price\" val=\"1\" />\r\n\t</item>\r\n</list>\r\n");
        Path docs = work.resolve("ai").resolve("docs");
        Files.createDirectories(docs.resolve(l2studio.core.I18n.lang()));
        Files.writeString(docs.resolve(l2studio.core.I18n.lang()).resolve("a.md"), "# T\n\n## Backup copies\n\nPress the button.\n\n## Other\n\nText.\n");
        Files.writeString(work.resolve("ai").resolve("config.json"), Json.write(Map.of("serverDir", srv.toString(), "autoDetect", false)));
        Config c = new Config(work.resolve("ai").resolve("config.json"));
        c.load();
        l2studio.core.History h = new l2studio.core.History(work.resolve("ai").resolve("hist"));
        h.load();
        l2studio.link.ConfigStudio cs = new l2studio.link.ConfigStudio(c, h);
        List<Map<String, Object>> bulk = new ArrayList<>();
        l2studio.ai.Tools tools = new l2studio.ai.Tools(c, h, new l2studio.ai.Tools.Studio() {
            public Map<String, Object> list(String kind, String q, int limit) {
                List<Map<String, Object>> all = List.of(Map.of("id", 57, "name", "Adena", "type", "EtcItem"), Map.of("id", 58, "name", "Adena Bag", "type", "EtcItem"));
                List<Map<String, Object>> l = all.stream().filter(m -> String.valueOf(m.get("name")).toLowerCase().contains(q.toLowerCase())).toList();
                return Map.of("rows", l, "total", l.size());
            }

            public Map<String, Object> card(String kind, int id, int level) {
                return Map.of("name", "Adena", "type", "EtcItem", "srv", Map.of("file", "stats/items/a.xml", "sets", List.of(List.of("price", "1"))));
            }

            public Map<String, Object> where(int id) {
                return Map.of("itemName", "Adena", "sources", 1, "rows", List.of(Map.of("npcId", 29068, "name", "Antharas", "level", "85", "type", "GrandBoss", "kind", "drop", "perKill", 1.0, "min", 900, "max", 999, "spawns", 0), Map.of("npcId", 20120, "name", "Wolf", "level", "4", "type", "Monster", "kind", "drop", "perKill", 0.7, "min", 1, "max", 2, "spawns", 3)));
            }

            public Map<String, Object> cfgFiles() throws Exception {
                return cs.list();
            }

            public Map<String, Object> cfgRead(String f) throws Exception {
                return cs.read(f);
            }

            public Map<String, Object> cfgSet(String f, Map<String, Object> ch, String hash) throws Exception {
                return cs.set(f, ch, hash);
            }

            public Map<String, Object> respawn(String kind, Map<String, Object> body) {
                bulk.add(body);
                return Map.of("changed", 2, "examples", List.of(Map.of("id", 1, "name", "Wolf", "from", "60", "to", 30)), "history", List.of(Map.of("id", 9)));
            }

            public List<String> status() {
                return List.of("game: running");
            }
        }, docs);

        // ---- Ollama: every request takes the next answer of the script
        java.util.ArrayDeque<String> script = new java.util.ArrayDeque<>();
        List<Map<String, Object>> asked = java.util.Collections.synchronizedList(new ArrayList<>());
        com.sun.net.httpserver.HttpServer fake = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        fake.setExecutor(java.util.concurrent.Executors.newCachedThreadPool(r -> Thread.ofPlatform().daemon().unstarted(r)));
        fake.createContext("/", ex -> {
            String p = ex.getRequestURI().getPath(), out;
            byte[] in = ex.getRequestBody().readAllBytes();
            if (p.equals("/api/version")) out = "{\"version\":\"9.9\"}";
            else if (p.equals("/api/ps")) out = "{\"models\":[]}";
            else if (p.equals("/api/tags")) out = "{\"models\":[{\"name\":\"big:cloud\",\"capabilities\":[\"completion\",\"tools\"]},{\"name\":\"far\",\"remote_host\":\"https://x\",\"capabilities\":[\"completion\",\"tools\"]},"
                    + "{\"name\":\"plain\",\"capabilities\":[\"completion\"]},{\"name\":\"emb\",\"capabilities\":[\"embedding\"]},{\"name\":\"llama\",\"size\":5,\"capabilities\":[\"completion\",\"tools\"]}]}";
            else {
                asked.add(Json.parseObject(new String(in, java.nio.charset.StandardCharsets.UTF_8)));
                out = script.poll();
                if ("SLOW".equals(out)) {
                    try {
                        Thread.sleep(20_000);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
            byte[] b = String.valueOf(out).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, b.length);
            ex.getResponseBody().write(b);
            ex.close();
        });
        fake.start();
        l2studio.ai.Assistant ai = new l2studio.ai.Assistant(new l2studio.ai.Ollama("http://127.0.0.1:" + fake.getAddress().getPort()), tools, work.resolve("ai"), "test");
        java.util.function.BiFunction<String, List<String>, Map<String, Object>> ask = (q, answers) -> {
            try {
                script.clear();
                script.addAll(answers);
                asked.clear();
                Map<String, Object> j = ai.ask(Map.of("messages", List.of(Map.of("role", "user", "text", q))));
                for (int i = 0; i < 400 && !List.of("done", "error", "stopped").contains(j.get("state")); i++) {
                    Thread.sleep(25);
                    j = ai.job(((Number) j.get("id")).longValue());
                }
                return j;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        };
        String end = "{\"message\":{\"content\":\"Go\"}}\n{\"message\":{\"content\":\"tovo\"},\"done\":true}\n";
        java.util.function.BiFunction<String, Map<String, Object>, String> use = (n, a) -> Json.write(Map.of("message", Map.of("content", "", "tool_calls", List.of(Map.of("function", Map.of("name", n, "arguments", a)))), "done", true)) + "\n";
        java.util.function.BiFunction<String, Map<String, Object>, Map<String, Object>> one = (n, a) -> ask.apply("q", List.of(use.apply(n, a), end));
        java.util.function.Function<Map<String, Object>, String> out = j -> String.valueOf(((List<Map<String, Object>>) j.get("steps")).getFirst().get("output"));

        Map<String, Object> st = ai.status();
        List<Map<String, Object>> ms = (List<Map<String, Object>>) st.get("models");
        check("ai status: cloud and embedding models left out, a model with tools is chosen", ms.size() == 2 && "llama".equals(st.get("model")) && Boolean.TRUE.equals(st.get("running")));
        boolean refused = false;
        try {
            new l2studio.ai.Ollama("http://example.com:11434");
        } catch (IllegalArgumentException e) {
            refused = true;
        }
        check("ai: only an address of this PC", refused);
        Map<String, Object> j = ask.apply("Where is it?", List.of(end));
        check("ai chat: streamed answer without tools", "Gotovo".equals(j.get("text")) && "done".equals(j.get("state")) && asked.size() == 1 && ((List<?>) asked.getFirst().get("tools")).size() == 10);
        j = one.apply("find", Map.of("kind", "item", "query", "adena"));
        check("ai find: exact name gives the card, the rest is listed, a link for the window", out.apply(j).contains("price=1") && out.apply(j).contains("Adena Bag") && Json.write(j.get("refs")).contains("57")
                && Json.write(asked.get(1).get("messages")).contains("price=1") && "Gotovo".equals(j.get("text")));
        ask.apply("\u041f\u0440\u0438\u0432\u0435\u0442, \u0447\u0442\u043e \u0442\u044b \u0443\u043c\u0435\u0435\u0448\u044c?", List.of(end));
        boolean noTools = asked.getFirst().get("tools") == null;
        ask.apply("Hello, where does Adena drop?", List.of(end));
        check("ai chat: no tools for a greeting, tools for a greeting with a question", noTools && asked.getFirst().get("tools") != null);
        j = one.apply("where_drops", Map.of("item", "Adena"));
        check("ai drops: chance per kill, monsters of the map instead of epics", out.apply(j).contains("Wolf (id 20120") && out.apply(j).contains("70.00%") && !out.apply(j).contains("Antharas"));
        j = ask.apply("q", List.of("{\"message\":{\"content\":\"{\\\"name\\\": \\\"server_status\\\", \\\"parameters\\\": {}}\"},\"done\":true}\n", end));
        check("ai: a tool call written as text is run too", "game: running".equals(out.apply(j)) && "Gotovo".equals(j.get("text")));
        j = one.apply("config_search", Map.of("query", "experience rate"));
        check("ai settings: found by meaning, Database.ini never read, passwords hidden", out.apply(j).startsWith("game/Rates.ini: RateXp = 1") && !out.apply(one.apply("config_search", Map.of("query", "password"))).contains("TOPSECRET"));

        String rates = Files.readString(cf.resolve("Rates.ini"));
        j = one.apply("propose_config", Map.of("key", "ratexp", "value", 5));
        List<Map<String, Object>> pr = (List<Map<String, Object>>) j.get("proposals");
        check("ai suggestion: shown, nothing written", pr.size() == 1 && Json.write(pr).contains("\"from\":\"1\",\"to\":\"5\"") && Files.readString(cf.resolve("Rates.ini")).equals(rates));
        check("ai suggestion: the words are ours, not of the model", !String.valueOf(j.get("text")).isBlank() && !String.valueOf(j.get("text")).contains("Gotovo"));
        j = ask.apply("see https://known.example/a", List.of(Json.write(Map.of("message", Map.of("content", "Go to [the page](https://made.up/x) or https://made.up/y. Known: https://known.example/a."), "done", true)) + "\n"));
        check("ai chat: made-up links are removed, the known one stays", "Go to the page or . Known: https://known.example/a.".equals(j.get("text")) || "Go to the page or  Known: https://known.example/a.".equals(j.get("text")));
        Map<String, Object> ap = ai.apply(Map.of("id", pr.getFirst().get("id")));
        String id1 = String.valueOf(pr.getFirst().get("id"));
        check("ai apply: only the value changes, in the journal, once", Files.readString(cf.resolve("Rates.ini")).equals(rates.replace("RateXp = 1", "RateXp = 5")) && ((List<?>) ap.get("history")).size() == 1
                && apiStatus(() -> ai.apply(Map.of("id", id1))) == 410);
        undoAll(h);
        check("ai apply: undo", Files.readString(cf.resolve("Rates.ini")).equals(rates));
        check("ai suggestion: xp_rate is understood as RateXp", Json.write(one.apply("propose_config", Map.of("key", "xp_rate", "value", "3")).get("proposals")).contains("RateXp"));
        check("ai suggestion: wrong kind of value or unknown key refused", ((List<?>) one.apply("propose_config", Map.of("key", "RateXp", "value", "lots")).get("proposals")).isEmpty()
                && ((List<?>) one.apply("propose_config", Map.of("key", "UseIt", "value", "7")).get("proposals")).isEmpty() && ((List<?>) one.apply("propose_config", Map.of("key", "Nope", "value", "7")).get("proposals")).isEmpty()
                && ((List<?>) one.apply("propose_config", Map.of("key", "Password", "value", "x")).get("proposals")).isEmpty());
        j = one.apply("propose_respawn", Map.of("kind", "monsters", "factor", "0.5"));
        check("ai respawn: counted without writing, bosses left alone", bulk.size() == 1 && Boolean.TRUE.equals(bulk.getFirst().get("dryRun")) && Json.write(bulk.getFirst().get("filter")).contains("noBoss") && ((List<?>) j.get("proposals")).size() == 1);

        check("ai files: read and search", out.apply(one.apply("read_file", Map.of("file", "stats/items/a.xml"))).contains("val=\"1\"") && out.apply(one.apply("search_files", Map.of("text", "name=\"adena\""))).contains("a.xml:2:"));
        boolean closed = true;
        for (String f : List.of("game/config/Database.ini", "config/Database.ini", "../../config.json", "../outside.xml", "outside.xml", "game/../../config.json", srv.resolve("outside.xml").toString()))
            closed &= out.apply(one.apply("read_file", Map.of("file", f))).startsWith("ERROR");
        String mail = out.apply(one.apply("read_file", Map.of("file", "game/config/Mail.ini")));
        check("ai files: passwords and everything outside the server are closed", closed && !mail.contains("TOPSECRET") && mail.contains("Port = 25"));
        String x0 = Files.readString(xml);
        check("ai text: broken XML, missing text and scripts refused", ((List<?>) one.apply("propose_text", Map.of("file", "stats/items/a.xml", "old", "</item>", "new", "<item>")).get("proposals")).isEmpty()
                && ((List<?>) one.apply("propose_text", Map.of("file", "stats/items/a.xml", "old", "nothing", "new", "x")).get("proposals")).isEmpty()
                && ((List<?>) one.apply("propose_text", Map.of("file", "game/config/Rates.ini", "old", "RateXp = 1", "new", "RateXp = 9")).get("proposals")).isEmpty());
        j = one.apply("propose_text", Map.of("file", "stats/items/a.xml", "old", "<item id=\"57\" name=\"Adena\">\n\t\t<set name=\"price\" val=\"1\" />", "new", "<item id=\"57\" name=\"Adena\">\n\t\t<set name=\"price\" val=\"2\" />"));
        String id2 = String.valueOf(((List<Map<String, Object>>) j.get("proposals")).getFirst().get("id"));
        ai.apply(Map.of("id", id2));
        boolean written = Files.readString(xml).equals(x0.replace("val=\"1\"", "val=\"2\""));
        undoAll(h);
        check("ai text: applied with the line ends of the file, undone byte for byte", written && Files.readString(xml).equals(x0));
        j = one.apply("propose_text", Map.of("file", "stats/items/a.xml", "old", "val=\"1\"", "new", "val=\"3\""));
        String id3 = String.valueOf(((List<Map<String, Object>>) j.get("proposals")).getFirst().get("id"));
        Files.writeString(xml, x0 + "<!-- edited -->");
        check("ai text: a file changed in the meantime is not overwritten", apiStatus(() -> ai.apply(Map.of("id", id3))) == 409);
        check("ai help: the fitting chapter of the manual", out.apply(one.apply("studio_help", Map.of("query", "backup"))).startsWith("## Backup copies"));

        String same = use.apply("server_status", Map.of());
        j = ask.apply("q", List.of(same, same, same, same, end));
        check("ai loop: a repeated call runs once, after four rounds the model must answer", ((List<?>) j.get("steps")).size() == 1 && asked.size() == 5 && asked.getLast().get("tools") == null && "Gotovo".equals(j.get("text")));
        j = ask.apply("q", List.of("{\"error\":\"out of memory\"}\n"));
        check("ai: an error of Ollama reaches the window", "error".equals(j.get("state")) && String.valueOf(j.get("error")).contains("out of memory"));
        script.clear();
        script.add("SLOW");
        long t0 = System.currentTimeMillis();
        long slow = ((Number) ai.ask(Map.of("messages", List.of(Map.of("role", "user", "text", "q")))).get("id")).longValue();
        boolean second = apiStatus(() -> ai.ask(Map.of("messages", List.of(Map.of("role", "user", "text", "q"))))) == 409;
        Thread.sleep(300);
        ai.stop();
        for (int i = 0; i < 100 && !"stopped".equals(ai.job(slow).get("state")); i++) Thread.sleep(25);
        check("ai: one question at a time, stop works while the model is silent", second && "stopped".equals(ai.job(slow).get("state")) && System.currentTimeMillis() - t0 < 5000);
        fake.stop(0);
    }

    static void undoAll(l2studio.core.History h) throws Exception {
        for (Map<String, Object> e : h.list()) if (!"undo".equals(e.get("action")) && !Boolean.TRUE.equals(e.get("undone"))) h.undo(((Number) e.get("id")).longValue(), f -> true, f -> { });
    }

    static final String BOSS_NPCS = """
            <?xml version="1.0" encoding="UTF-8"?>
            <list>
            	<npc id="25001" level="23" type="RaidBoss" name="Test Raid" />
            	<npc id="25002" level="40" type="RaidBoss" name="Test Raid Two" />
            	<npc id="25009" level="80" type="GrandBoss" name="Test Epic" />
            </list>
            """;

    /** Raid boss editor on a fake database: list, validated edits, add/delete, bulk respawn, timers; only integers reach SQL. */
    @SuppressWarnings("unchecked")
    static void raidTests(Path gd, l2studio.link.NpcIndex npcIdx) throws Exception {
        Path f = gd.resolve("stats").resolve("npcs").resolve("rb_test.xml");
        Files.writeString(f, BOSS_NPCS);
        java.util.Map<Integer, String[]> table = new java.util.LinkedHashMap<>();
        table.put(25001, new String[]{"25001", "1", "100", "200", "-300", "0", "86400", "43200", "0", "9000", "500"});
        table.put(77777, new String[]{"77777", "1", "1", "2", "3", "0", "10", "0", "0", null, null}); // not a RaidBoss on this server
        List<String> sql = new ArrayList<>();
        boolean[] up = {true}, game = {false};
        l2studio.link.RaidBossStudio rb = new l2studio.link.RaidBossStudio(npcIdx, new l2studio.link.RaidBossStudio.Db() {
            public boolean up() {
                return up[0];
            }

            public List<List<String>> select(String q) {
                List<List<String>> out = new ArrayList<>();
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("WHERE boss_id = (\\d+)").matcher(q);
                for (Map.Entry<Integer, String[]> e : table.entrySet()) {
                    if (m.find(0) && e.getKey() != Integer.parseInt(m.group(1))) continue;
                    String[] r = e.getValue();
                    out.add(q.startsWith("SELECT boss_id, respawn_delay") ? java.util.Arrays.asList(r[0], r[6], r[7]) : java.util.Arrays.asList(r));
                }
                return out;
            }

            public void write(String q) {
                sql.add(q);
            }
        }, () -> game[0]);
        Map<String, Object> ls = rb.list();
        List<Map<String, Object>> bs = (List<Map<String, Object>>) ls.get("bosses");
        check("raid list: both RaidBosses (one without a spawn row), the stray table row kept, the epic not listed",
                bs.size() == 3 && bs.stream().anyMatch(b -> b.get("id").equals(25001) && Boolean.TRUE.equals(b.get("hasSpawn")) && ((Number) b.get("delay")).intValue() == 86400)
                        && bs.stream().anyMatch(b -> b.get("id").equals(25002) && Boolean.FALSE.equals(b.get("hasSpawn")))
                        && bs.stream().anyMatch(b -> b.get("id").equals(77777)) && bs.stream().noneMatch(b -> b.get("id").equals(25009)));
        rb.edit(Map.of("id", 25001, "set", Map.of("delay", 3600)));
        check("raid edit: one UPDATE with integers only", sql.getLast().equals("UPDATE raidboss_spawnlist SET respawn_delay = 3600 WHERE boss_id = 25001"));
        check("raid edit: bad input refused (negative, text/SQL, unknown field, out of world, no row)",
                apiStatus(() -> rb.edit(Map.of("id", 25001, "set", Map.of("delay", -1)))) == 400
                        && apiStatus(() -> rb.edit(Map.of("id", 25001, "set", Map.of("delay", "1; DROP TABLE x")))) == 400
                        && apiStatus(() -> rb.edit(Map.of("id", 25001, "set", Map.of("boss_id", 5)))) == 400
                        && apiStatus(() -> rb.edit(Map.of("id", 25001, "set", Map.of("x", 99_999_999)))) == 400
                        && apiStatus(() -> rb.edit(Map.of("id", 25002, "set", Map.of("delay", 5)))) == 404
                        && sql.size() == 1);
        rb.add(Map.of("id", 25002, "x", 10, "y", -20, "z", 30, "delay", 7200, "random", 600));
        check("raid add: INSERT with every value", sql.getLast().equals("INSERT INTO raidboss_spawnlist (boss_id, amount, loc_x, loc_y, loc_z, heading, respawn_delay, respawn_random, respawn_time) VALUES (25002, 1, 10, -20, 30, 0, 7200, 600, 0)"));
        check("raid add: epic (wrong type), unknown NPC and existing spawn refused",
                apiStatus(() -> rb.add(Map.of("id", 25009, "x", 1, "y", 1, "z", 1))) == 400 && apiStatus(() -> rb.add(Map.of("id", 424242, "x", 1, "y", 1, "z", 1))) == 400
                        && apiStatus(() -> rb.add(Map.of("id", 25001, "x", 1, "y", 1, "z", 1))) == 409);
        rb.delete(Map.of("id", 25001));
        check("raid delete: DELETE by id, missing row 404", sql.getLast().equals("DELETE FROM raidboss_spawnlist WHERE boss_id = 25001") && apiStatus(() -> rb.delete(Map.of("id", 25002))) == 404);
        int before = sql.size();
        Map<String, Object> dry = rb.bulk(new java.util.HashMap<>(Map.of("op", "mulRespawn", "value", 0.5, "dryRun", true)));
        check("raid bulk: preview lists changes and writes nothing", ((Number) dry.get("changed")).intValue() == 2 && Boolean.FALSE.equals(dry.get("applied")) && sql.size() == before);
        Map<String, Object> ap = rb.bulk(new java.util.HashMap<>(Map.of("op", "mulRespawn", "value", 0.5, "ids", List.of(25001))));
        check("raid bulk: one UPDATE for the chosen ids, scaled with a rounded, capped formula", Boolean.TRUE.equals(ap.get("applied"))
                && sql.getLast().equals("UPDATE raidboss_spawnlist SET respawn_delay = LEAST(16777215, ROUND(respawn_delay * 0.5)), respawn_random = LEAST(16777215, ROUND(respawn_random * 0.5)) WHERE boss_id IN (25001)"));
        rb.bulk(new java.util.HashMap<>(Map.of("op", "setRespawn", "value", 1800)));
        check("raid bulk: set value", sql.getLast().startsWith("UPDATE raidboss_spawnlist SET respawn_delay = 1800 WHERE boss_id IN ("));
        check("raid bulk: bad factor / op refused", apiStatus(() -> rb.bulk(new java.util.HashMap<>(Map.of("op", "mulRespawn", "value", 0)))) == 400
                && apiStatus(() -> rb.bulk(new java.util.HashMap<>(Map.of("op", "drop", "value", 1)))) == 400
                && apiStatus(() -> rb.bulk(new java.util.HashMap<>(Map.of("op", "setRespawn", "value", 99_999_999)))) == 400);
        game[0] = true;
        check("raid timers: refused while the game server runs", apiStatus(() -> rb.resetTimers(new java.util.HashMap<>())) == 409);
        game[0] = false;
        rb.resetTimers(new java.util.HashMap<>(Map.of("ids", List.of(25001, 25002))));
        check("raid timers: respawn_time = 0 for the given ids", sql.getLast().equals("UPDATE raidboss_spawnlist SET respawn_time = 0 WHERE boss_id IN (25001,25002)"));
        up[0] = false;
        check("raid: database down → 409 for every write", apiStatus(() -> rb.edit(Map.of("id", 25001, "set", Map.of("delay", 1)))) == 409
                && apiStatus(() -> rb.bulk(new java.util.HashMap<>(Map.of("op", "setRespawn", "value", 1)))) == 409);
        Files.deleteIfExists(f);
    }

    static int apiStatus(Call c) {
        try {
            c.run();
            return 0;
        } catch (ApiError e) {
            return e.status;
        } catch (Exception e) {
            return -1;
        }
    }

    /** .dat records in change packs: author edits two files, the pack is applied to an untouched second client. */
    @SuppressWarnings("unchecked")
    static void datPackTests(Path client, Path work, Config mainCfg) throws Exception {
        Path[] roots = {work.resolve("dp1"), work.resolve("dp2")};
        DatStore[] ds = new DatStore[2];
        History[] hs = new History[2];
        l2studio.link.Packs[] ps = new l2studio.link.Packs[2];
        for (int i = 0; i < 2; i++) {
            Path cl = roots[i].resolve("cl"), data = roots[i].resolve("data");
            Files.createDirectories(cl.resolve("system"));
            Files.createDirectories(cl.resolve("SysTextures"));
            Files.createDirectories(cl.resolve("Textures"));
            Files.createDirectories(data);
            for (String n : List.of("itemname-e.dat", "weapongrp.dat")) Files.copy(client.resolve("system").resolve(n), cl.resolve("system").resolve(n));
            Files.writeString(data.resolve("config.json"), Json.write(Map.of("clientDir", cl.toString(), "serverDir", roots[i].resolve("srv").toString(), "port", 7788,
                    "autoDetect", false, "datEngineDir", mainCfg.datEngineDir().toString(), "sandboxDir", roots[i].resolve("sb").toString())));
            Config c = new Config(data.resolve("config.json"));
            c.load();
            hs[i] = new History(data);
            hs[i].load();
            TexStore t = new TexStore(c, hs[i], roots[i].resolve("cache"));
            t.scan();
            ds[i] = new DatStore(c, hs[i], work);
            ps[i] = new l2studio.link.Packs(c, hs[i], t, ds[i]);
        }
        Path sys2 = roots[1].resolve("cl").resolve("system");
        String item0 = sha(sys2.resolve("itemname-e.dat")), grp0 = sha(sys2.resolve("weapongrp.dat"));
        // --- author: change an item name, add a new item (copy of Adena), change a weapon
        DatStore a = ds[0];
        int ai = (Integer) firstRow(a, "itemname-e.dat", "id=57").get("i");
        a.edit("itemname-e.dat", List.of(Map.of("op", "set", "row", ai, "field", "name", "value", "[Адена пакет]"),
                Map.of("op", "dup", "row", ai)));
        a.edit("itemname-e.dat", List.of(Map.of("op", "set", "row", ai + 1, "field", "id", "value", "999990"),
                Map.of("op", "set", "row", ai + 1, "field", "name", "value", "[Pack Blade]")));
        a.save("itemname-e.dat");
        int wi = (Integer) firstRow(a, "weapongrp.dat", "object_id=52").get("i");
        a.edit("weapongrp.dat", List.of(Map.of("op", "set", "row", wi, "field", "patt", "value", "777")));
        a.save("weapongrp.dat");
        List<Map<String, Object>> units = (List<Map<String, Object>>) ps[0].candidates().get("units");
        List<String> ids = new ArrayList<>();
        for (Map<String, Object> u : units) if (Boolean.TRUE.equals(u.get("supported"))) ids.add((String) u.get("id"));
        check("dat pack: candidates are the 3 changed records", ids.size() == 3 && ids.contains("dat|itemname-e.dat|57") && ids.contains("dat|itemname-e.dat|999990")
                && ids.contains("dat|weapongrp.dat|52"));
        byte[] zip = ps[0].build(Map.of("name", "dat pack"), ids);
        // --- recipient
        Map<String, Object> pv = ps[1].preview(zip);
        Map<String, String> st = new LinkedHashMap<>();
        for (Map<String, Object> o : (List<Map<String, Object>>) pv.get("ops")) st.put((String) o.get("id"), (String) o.get("status"));
        check("dat pack preview: changed item ok, new item new, weapon ok", "ok".equals(st.get("dat|itemname-e.dat|57")) && "new".equals(st.get("dat|itemname-e.dat|999990"))
                && "ok".equals(st.get("dat|weapongrp.dat|52")));
        Map<String, Object> ap = ps[1].apply(zip, null, false);
        check("dat pack apply: 3 records applied", ((Number) ap.get("applied")).intValue() == 3);
        DatStore b = ds[1];
        check("dat pack: item 57 renamed (Cyrillic)", "[Адена пакет]".equals(val(b, "itemname-e.dat", "id=57", "name")));
        check("dat pack: new item 999990 present", "[Pack Blade]".equals(val(b, "itemname-e.dat", "id=999990", "name")));
        check("dat pack: weapon patt=777, effB kept", "777".equals(val(b, "weapongrp.dat", "object_id=52", "patt")));
        Map<String, String> recAfter = b.records("itemname-e.dat", b.liveText("itemname-e.dat"));
        Map<String, String> recOrig = a.records("itemname-e.dat", a.backupText("itemname-e.dat", Path.of((String) hs[0].list().stream().filter(x -> "itemname-e.dat".equals(Path.of((String) x.get("file")).getFileName().toString())).reduce((x, y) -> y).orElseThrow().get("backup"))));
        int diff = 0;
        for (Map.Entry<String, String> e : recAfter.entrySet()) if (!e.getValue().equals(recOrig.get(e.getKey()))) diff++;
        check("dat pack: only the two itemname records differ from the original", diff == 2 && recAfter.size() == recOrig.size() + 1);
        Map<String, Object> again = ps[1].apply(zip, null, false);
        check("dat pack: second apply does nothing", ((Number) again.get("applied")).intValue() == 0);
        // --- conflict: the recipient changes item 57 differently
        int bi = (Integer) firstRow(b, "itemname-e.dat", "id=57").get("i");
        b.edit("itemname-e.dat", List.of(Map.of("op", "set", "row", bi, "field", "name", "value", "[Мой вариант]")));
        b.save("itemname-e.dat");
        Map<String, String> st2 = new LinkedHashMap<>();
        for (Map<String, Object> o : (List<Map<String, Object>>) ps[1].preview(zip).get("ops")) st2.put((String) o.get("id"), (String) o.get("status"));
        check("dat pack: edited record = conflict", "conflict".equals(st2.get("dat|itemname-e.dat|57")));
        // --- undo everything on the recipient
        for (Map<String, Object> e : new ArrayList<>(hs[1].list())) {
            if (Boolean.TRUE.equals(e.get("undone")) || "undo".equals(e.get("action"))) continue;
            hs[1].undo(((Number) e.get("id")).longValue(), f -> true, f -> { });
            b.fileChanged(Path.of((String) e.get("file")));
        }
        check("dat pack undo: recipient back to original bytes", sha(sys2.resolve("itemname-e.dat")).equals(item0) && sha(sys2.resolve("weapongrp.dat")).equals(grp0));
        // --- not packable files are reported, not dropped
        check("dat pack: other files are not packable", !a.packable("mobskillanimgrp.dat") && a.packable("skillgrp.dat"));
    }

    /** Change packs: build from the journal on server 1, preview and apply on server 2 (conflicts, EOL, undo), hostile packs. */
    @SuppressWarnings("unchecked")
    static void packTests(Path work, Path clientSrc) throws Exception {
        Path[] roots = {work.resolve("pk1"), work.resolve("pk2")};
        Config[] cf = new Config[2];
        History[] hs = new History[2];
        TexStore[] ts = new TexStore[2];
        l2studio.link.Packs[] ps = new l2studio.link.Packs[2];
        String baseItems = """
                <?xml version="1.0" encoding="UTF-8"?>
                <list>
                	<item id="1" type="Weapon" name="Short Sword">
                		<set name="icon" val="a" />
                		<stats><stat type="pAtk">8</stat></stats>
                	</item>
                	<item id="57" type="EtcItem" name="Adena">
                		<set name="icon" val="b" />
                		<skills>
                			<skill id="28" level="2" />
                		</skills>
                	</item>
                </list>
                """;
        for (int i = 0; i < 2; i++) {
            Path srv = roots[i].resolve("srv"), cl = roots[i].resolve("cl"), data = roots[i].resolve("data");
            Files.createDirectories(srv.resolve("game/data/stats/items/custom"));
            Files.createDirectories(srv.resolve("game/data/html/test"));
            Files.createDirectories(cl.resolve("SysTextures"));
            Files.createDirectories(cl.resolve("Textures"));
            Files.createDirectories(cl.resolve("system"));
            Files.copy(clientSrc.resolve("SysTextures").resolve("Icon.utx"), cl.resolve("SysTextures").resolve("Icon.utx"));
            Files.writeString(srv.resolve("game/data/stats/items/00000-00099.xml"), i == 0 ? baseItems : baseItems.replace("\n", "\r\n"));
            Files.writeString(srv.resolve("game/data/html/test/a.htm"), i == 0 ? "<html>base</html>" : "<html>mine</html>");
            Files.createDirectories(data);
            Files.writeString(data.resolve("config.json"), Json.write(Map.of("serverDir", srv.toString(), "clientDir", cl.toString(), "port", 7788,
                    "autoDetect", false, "datEngineDir", "", "sandboxDir", roots[i].resolve("sb").toString())));
            cf[i] = new Config(data.resolve("config.json"));
            cf[i].load();
            hs[i] = new History(data);
            hs[i].load();
            ts[i] = new TexStore(cf[i], hs[i], roots[i].resolve("cache"));
            ts[i].scan();
            ps[i] = new l2studio.link.Packs(cf[i], hs[i], ts[i], null);
        }
        // --- the admin's edits on server 1 (as the editors do: through the journal)
        Path s1 = roots[0].resolve("srv");
        Path items1 = s1.resolve("game/data/stats/items/00000-00099.xml");
        hs[0].write(items1, "server", "edit", "Предмет 1", f -> Files.writeString(f, Files.readString(f).replace("pAtk\">8", "pAtk\">9")));
        hs[0].write(s1.resolve("game/data/stats/items/custom/l2studio.xml"), "server", "create", "Новый предмет 999", f -> Files.writeString(f, """
                <?xml version="1.0" encoding="UTF-8"?>
                <list>
                	<item id="999" type="Weapon" name="Pack Blade">
                		<set name="icon" val="c" />
                	</item>
                </list>
                """));
        hs[0].write(s1.resolve("game/data/html/test/a.htm"), "server", "edit", "HTML test/a.htm", f -> Files.writeString(f, "<html>edited</html>"));
        BufferedImage red = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++) red.setRGB(x, y, 0xFFFF0000);
        ByteArrayOutputStream pngOut = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(red, "png", pngOut);
        ts[0].replace("SysTextures/Icon", "Icon.skill_i.skill1561", pngOut.toByteArray());
        // a datfile entry must be listed as unsupported, not silently dropped
        Map<String, Object> cand = ps[0].candidates();
        List<Map<String, Object>> units = (List<Map<String, Object>>) cand.get("units");
        List<String> uid = new ArrayList<>();
        for (Map<String, Object> u : units) uid.add((String) u.get("id"));
        check("pack: candidates = 2 items + html + texture", units.size() == 4 && uid.stream().anyMatch(x -> x.equals("xml|game/data/stats/items/00000-00099.xml|item:1"))
                && uid.stream().anyMatch(x -> x.equals("xml|game/data/stats/items/custom/l2studio.xml|item:999"))
                && uid.stream().anyMatch(x -> x.equals("file|game/data/html/test/a.htm")) && uid.stream().anyMatch(x -> x.startsWith("tex|")));
        check("pack: untouched item 57 is not a candidate", uid.stream().noneMatch(x -> x.endsWith("item:57")));
        byte[] zip = ps[0].build(Map.of("name", "Test pack", "author", "tester", "description", "d"), uid);
        // --- server 2: preview
        Map<String, Object> pv = ps[1].preview(zip);
        Map<String, String> st = new LinkedHashMap<>();
        for (Map<String, Object> o : (List<Map<String, Object>>) pv.get("ops")) st.put((String) o.get("id"), (String) o.get("status"));
        check("pack preview: item 1 ok despite CRLF", "ok".equals(st.get("xml|game/data/stats/items/00000-00099.xml|item:1")));
        check("pack preview: new item", "new".equals(st.get("xml|game/data/stats/items/custom/l2studio.xml|item:999")));
        check("pack preview: changed html = conflict", "conflict".equals(st.get("file|game/data/html/test/a.htm")));
        check("pack preview: texture ok", st.entrySet().stream().anyMatch(e -> e.getKey().startsWith("tex|") && e.getValue().equals("ok")));
        // --- apply (no overwrite)
        Path s2 = roots[1].resolve("srv");
        Path items2 = s2.resolve("game/data/stats/items/00000-00099.xml");
        String items2Before = Files.readString(items2);
        String icon2Sha = sha(roots[1].resolve("cl/SysTextures/Icon.utx"));
        Map<String, Object> ap = ps[1].apply(zip, null, false);
        String t2 = Files.readString(items2);
        check("pack apply: 3 applied, conflict skipped", ((Number) ap.get("applied")).intValue() == 3
                && Files.readString(s2.resolve("game/data/html/test/a.htm")).equals("<html>mine</html>"));
        check("pack apply: item 1 changed, item 57 byte-identical, CRLF kept", t2.contains("pAtk\">9") && !t2.replace("\r\n", "").contains("\n")
                && t2.replace("pAtk\">9", "pAtk\">8").equals(items2Before));
        check("pack apply: new item in a created custom file", Files.readString(s2.resolve("game/data/stats/items/custom/l2studio.xml")).contains("id=\"999\""));
        check("pack apply: texture replaced", !sha(roots[1].resolve("cl/SysTextures/Icon.utx")).equals(icon2Sha));
        Map<String, Object> again = ps[1].apply(zip, null, false);
        check("pack apply: second time applies nothing", ((Number) again.get("applied")).intValue() == 0);
        Map<String, Object> ow = ps[1].apply(zip, List.of("file|game/data/html/test/a.htm"), true);
        check("pack apply: overwrite replaces the conflicting file", ((Number) ow.get("applied")).intValue() == 1
                && Files.readString(s2.resolve("game/data/html/test/a.htm")).equals("<html>edited</html>"));
        // --- everything is in the journal and undoable
        List<Map<String, Object>> j = new ArrayList<>(hs[1].list());
        for (Map<String, Object> e : j) {
            if (Boolean.TRUE.equals(e.get("undone")) || "undo".equals(e.get("action"))) continue;
            hs[1].undo(((Number) e.get("id")).longValue(), f -> true, ts[1]::release);
            ts[1].fileChanged(Path.of((String) e.get("file")));
        }
        check("pack undo: server 2 back to its own state", Files.readString(items2).equals(items2Before)
                && !Files.exists(s2.resolve("game/data/stats/items/custom/l2studio.xml"))
                && Files.readString(s2.resolve("game/data/html/test/a.htm")).equals("<html>mine</html>")
                && sha(roots[1].resolve("cl/SysTextures/Icon.utx")).equals(icon2Sha));
        // --- hostile packs: nothing is written, everything is blocked
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(bo)) {
            List<Object> ops = new ArrayList<>();
            String[][] bad = {{"../evil.xml", "xml"}, {"game/data/scripts/Evil.java", "txt"}, {"game/data/html/x.exe", "txt"},
                    {"game/config/Server.ini", "txt"}, {"/etc/passwd", "txt"}, {"game/data/html/ok.htm", "sum"}};
            int n = 0;
            for (String[] b : bad) {
                Map<String, Object> op = new LinkedHashMap<>();
                op.put("id", "f" + n);
                op.put("type", "file");
                op.put("file", b[0]);
                op.put("data", "files/" + n);
                op.put("after", b[1].equals("sum") ? "00" : "11");
                ops.add(op);
                z.putNextEntry(new java.util.zip.ZipEntry("files/" + n));
                z.write("x".getBytes());
                z.closeEntry();
                n++;
            }
            Map<String, Object> xmlOp = new LinkedHashMap<>();
            xmlOp.put("id", "x1");
            xmlOp.put("type", "xml");
            xmlOp.put("file", "game/data/scripts/a.xml");
            xmlOp.put("tag", "item");
            xmlOp.put("num", 1);
            xmlOp.put("after", "<item id=\"1\"/>");
            ops.add(xmlOp);
            z.putNextEntry(new java.util.zip.ZipEntry("manifest.json"));
            z.write(Json.write(Map.of("format", 1, "name", "evil", "ops", ops)).getBytes());
            z.closeEntry();
        }
        Map<String, Object> pe = ps[1].preview(bo.toByteArray());
        boolean allBlocked = ((List<Map<String, Object>>) pe.get("ops")).stream().allMatch(o -> "blocked".equals(o.get("status")));
        Map<String, Object> pa = ps[1].apply(bo.toByteArray(), null, true);
        check("pack hostile: scripts, .exe, configs, ../, absolute and bad checksum are all blocked", allBlocked && ((Number) pa.get("applied")).intValue() == 0
                && !Files.exists(roots[1].resolve("evil.xml")) && !Files.exists(s2.resolve("game/data/html/ok.htm")));
        ByteArrayOutputStream slip = new ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(slip)) {
            z.putNextEntry(new java.util.zip.ZipEntry("../evil"));
            z.write(1);
            z.closeEntry();
        }
        check("pack hostile: zip-slip name rejected", throwsApi(() -> ps[1].preview(slip.toByteArray())));
        check("pack hostile: not a zip rejected", throwsApi(() -> ps[1].preview("hello".getBytes())));
        ByteArrayOutputStream future = new ByteArrayOutputStream();
        try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(future)) {
            z.putNextEntry(new java.util.zip.ZipEntry("manifest.json"));
            z.write(Json.write(Map.of("format", 99, "ops", List.of())).getBytes());
            z.closeEntry();
        }
        check("pack: newer format refused", throwsApi(() -> ps[1].preview(future.toByteArray())));
    }

    /** P1: every path in config.json, ports and build read from the server's own configs, the sandbox folder guard. */
    static void configTests(Path work) throws Exception {
        Path root = work.resolve("cfgt");
        Path home = root.resolve("studio");
        Path srv = root.resolve("srv");
        Files.createDirectories(home.resolve("web"));
        Files.createDirectories(srv.resolve("game").resolve("data"));
        Files.createDirectories(srv.resolve("game").resolve("config"));
        Files.createDirectories(srv.resolve("login").resolve("config"));
        Files.createDirectories(srv.resolve("libs"));
        Files.writeString(srv.resolve("login/config/Server.ini"), "# x\nLoginserverPort = 12345\nLoginPort = 9015\n");
        Files.writeString(srv.resolve("game/config/Server.ini"), "GameserverPort = 17000\nAllowedProtocolRevisions = 267;273\n");
        Files.writeString(srv.resolve("game/config/Database.ini"), "URL = jdbc:mysql://localhost:3307/l2db?useUnicode=true\nLogin = u\nPassword = p\n");
        java.util.jar.Manifest mf = new java.util.jar.Manifest();
        mf.getMainAttributes().put(java.util.jar.Attributes.Name.MANIFEST_VERSION, "1.0");
        mf.getMainAttributes().put(java.util.jar.Attributes.Name.MAIN_CLASS, "org.l2jmobius.gameserver.GameServer");
        try (java.util.jar.JarOutputStream jo = new java.util.jar.JarOutputStream(Files.newOutputStream(srv.resolve("libs/GameServer.jar")), mf)) {
            jo.putNextEntry(new java.util.zip.ZipEntry("x.txt"));
            jo.write(1);
        }
        Path file = home.resolve("data").resolve("config.json");
        Files.createDirectories(file.getParent());
        Map<String, Object> init = new java.util.LinkedHashMap<>();
        for (String k : Config.PATHS) init.put(k, root.resolve("none-" + k).toString());
        init.put("serverDir", srv.toString());
        Files.writeString(file, Json.write(init));
        Config c = new Config(file, home);
        c.load();
        check("config: no personal default, home kept", c.home().equals(home.toAbsolutePath().normalize()) && !c.firstRun());
        check("config: ports from server configs (db 3307, login 12345, game 17000, link 9015)",
                c.dbPort() == 3307 && c.loginPort() == 12345 && c.gamePort() == 17000 && c.linkPort() == 9015);
        Map<String, Object> d = c.describe();
        @SuppressWarnings("unchecked") Map<String, Object> b = (Map<String, Object>) d.get("build");
        check("config: build recognised as L2J Mobius High Five", "L2J Mobius".equals(b.get("server")) && Boolean.TRUE.equals(b.get("serverSupported")));
        check("config: bad mariadb folder reported, not ready without client", c.problem("mariadbDir") != null && Boolean.FALSE.equals(d.get("ready")));
        // studio / server / client live in separate folders
        check("layout: server beside the studio, no warning", c.layoutWarnings().isEmpty());
        Path inside = home.resolve("inner-server");
        Files.createDirectories(inside.resolve("game").resolve("data"));
        Map<String, Object> init2 = new java.util.LinkedHashMap<>(init);
        init2.put("serverDir", inside.toString());
        init2.put("clientDir", root.toString());
        Path file2 = root.resolve("layout").resolve("config.json");
        Files.createDirectories(file2.getParent());
        Files.writeString(file2, Json.write(init2));
        Config cLay = new Config(file2, home);
        cLay.load();
        List<String> lw = cLay.layoutWarnings();
        check("layout: server inside the studio folder and studio inside the client folder are both reported", lw.size() == 2
                && lw.get(0).contains("внутри папки студии") && lw.get(1).contains("внутри папки клиента"));
        // sandbox guard
        Path sb = root.resolve("sb");
        check("sandbox: new folder ok", sandboxProblem(c, sb) == null);
        Files.createDirectories(sb);
        Files.writeString(sb.resolve("foreign.txt"), "x");
        check("sandbox: foreign non-empty folder refused", sandboxProblem(c, sb) != null);
        Files.writeString(sb.resolve(".l2studio-sandbox"), "x");
        check("sandbox: marked folder ok", sandboxProblem(c, sb) == null);
        check("sandbox: inside the server refused", sandboxProblem(c, srv.resolve("sandbox")) != null);
        check("sandbox: drive root refused", sandboxProblem(c, srv.getRoot()) != null);
        check("sandbox: containing the studio refused", sandboxProblem(c, root) != null);
        check("config: relative path refused", throwsApi(() -> {
            c.update(Map.of("mariadbDir", "tools\\bin"));
            return null;
        }));
        check("sandbox: detect suggests a folder inside the studio", c.candidates("sandboxDir").contains(home.resolve("sandbox").toString()));
        // round trip
        c.update(Map.of("sandboxDir", sb.toString(), "secretsFile", ""));
        Config c2 = new Config(file, home);
        c2.load();
        check("config: saved and read back", sb.toString().equals(c2.toMap().get("sandboxDir")) && c2.secretsFile() == null
                && srv.toString().equals(c2.toMap().get("serverDir")) && c2.problem("sandboxDir") == null);
        // folder picker
        Map<String, Object> ls = l2studio.core.FsBrowse.list(srv.resolve("libs").toString(), "jar", home);
        check("fs list: files by extension", List.of("GameServer.jar").equals(ls.get("files")) && srv.toString().equals(ls.get("parent")));
        Map<String, Object> top = l2studio.core.FsBrowse.list("", "", home);
        check("fs list: drives and places", !((List<?>) top.get("places")).isEmpty());
    }

    static String sandboxProblem(Config c, Path p) throws Exception {
        c.update(Map.of("sandboxDir", p.toString()));
        return c.problem("sandboxDir");
    }

    static int status(Runnable r) {
        try {
            r.run();
            return 0;
        } catch (ApiError e) {
            return e.status;
        }
    }

    static void projectTests(Path work) throws Exception {
        Path root = work.resolve("projt");
        Path data = root.resolve("data");
        Path cache = root.resolve("cache");
        Files.createDirectories(data);
        // the project that existed before projects did keeps its files where they are: nothing moved, nothing rewritten
        String old = "{\"serverDir\":\"X:\\\\srv\",\"port\":7788}";
        Files.writeString(data.resolve("config.json"), old);
        l2studio.core.Projects ps = l2studio.core.Projects.open(data, cache);
        l2studio.core.Projects.Project main = ps.active();
        check("projects: first start makes the one existing project, its folder is data/ itself",
                main.id().equals("main") && ps.dirOf(main).equals(data.toAbsolutePath().normalize()) && ps.cacheOf(main).equals(cache.toAbsolutePath().normalize()));
        check("projects: the old settings file is left as it was", Files.readString(data.resolve("config.json")).equals(old));

        l2studio.core.Projects.Project p2 = ps.create("  Второй   сервер ", 7788);
        check("projects: new project gets its own folders under projects/<id>",
                p2.id().equals("p2") && ps.dirOf(p2).equals(data.resolve("projects").resolve("p2").toAbsolutePath().normalize())
                        && ps.cacheOf(p2).equals(cache.resolve("projects").resolve("p2").toAbsolutePath().normalize()) && p2.name().equals("Второй сервер"));
        check("projects: duplicate name refused (409), empty name refused (400)",
                status(() -> {
                    try {
                        ps.create("второй сервер", 7788);
                    } catch (java.io.IOException e) {
                        throw new RuntimeException(e);
                    }
                }) == 409
                        && status(() -> {
                            try {
                                ps.create("   ", 7788);
                            } catch (java.io.IOException e) {
                                throw new RuntimeException(e);
                            }
                        }) == 400);

        // a new project starts empty and is never silently filled with a path found on the disk
        Config c2 = new Config(ps.dirOf(p2).resolve("config.json"), root);
        c2.load();
        check("projects: new project has no server/client chosen and no auto-fill, port kept",
                c2.serverProblem() != null && c2.clientProblem() != null && c2.port() == 7788 && Files.readString(ps.dirOf(p2).resolve("config.json")).contains("\"autoDetect\":false"));
        c2.save();
        check("projects: saving the settings keeps the no-auto-fill mark", Files.readString(ps.dirOf(p2).resolve("config.json")).contains("\"autoDetect\":false"));

        // journals and backups are separate, so an undo can never reach another project
        History h1 = new History(ps.dirOf(main));
        History h2 = new History(ps.dirOf(p2));
        h1.load();
        h2.load();
        Path f1 = root.resolve("f1.txt");
        Files.writeString(f1, "one");
        h1.write(f1, "test", "edit", "f1", p -> Files.writeString(p, "two"));
        check("projects: a change in one project is not in the journal of the other", h1.list().size() == 1 && h2.list().isEmpty()
                && Files.isDirectory(ps.dirOf(p2).resolve("backups")) && !Files.exists(ps.dirOf(p2).resolve("history.jsonl")));

        // list, switching survives a restart
        ps.setActive("p2");
        l2studio.core.Projects again = l2studio.core.Projects.open(data, cache);
        check("projects: the chosen project is remembered after a restart", again.active().id().equals("p2") && again.all().size() == 2);
        check("projects: describe shows the server of every project, read from its own settings",
                String.valueOf(((Map<?, ?>) ((List<?>) again.describe().get("projects")).get(0)).get("serverDir")).equals("X:\\srv"));
        check("projects: the open project cannot be removed (409), an unknown one is 404",
                status(() -> {
                    try {
                        again.remove("p2");
                    } catch (java.io.IOException e) {
                        throw new RuntimeException(e);
                    }
                }) == 409
                        && status(() -> {
                            try {
                                again.setActive("nope");
                            } catch (java.io.IOException e) {
                                throw new RuntimeException(e);
                            }
                        }) == 404);
        Path left = again.remove("main");
        check("projects: removing only takes it off the list, its files stay", again.all().size() == 1 && Files.isRegularFile(left.resolve("config.json")));
        check("projects: the last project cannot be removed", status(() -> {
            try {
                again.remove("p2");
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
        }) == 409);

        // the "add project" dialog
        Path studioHome = root.resolve("studio");
        Path srvA = root.resolve("srvA");
        Path cliA = root.resolve("cliA");
        Files.createDirectories(srvA.resolve("game").resolve("data"));
        Files.createDirectories(srvA.resolve("login"));
        Files.createDirectories(srvA.resolve("libs"));
        Files.createDirectories(cliA.resolve("system"));
        Files.createDirectories(cliA.resolve("SysTextures"));
        Files.writeString(cliA.resolve("system").resolve("l2.exe"), "x");
        Path curCfg = root.resolve("cur").resolve("config.json");
        Files.createDirectories(curCfg.getParent());
        Files.writeString(curCfg, Json.write(Map.of("mariadbDir", "M:\\db\\bin", "myIni", "M:\\db\\my.ini", "sandboxDir", "S:\\shared-sandbox", "serverDir", "O:\\other", "autoDetect", false)));
        Config cur = new Config(curCfg, studioHome);
        cur.load();
        Map<String, String> ini = l2studio.core.ProjectWizard.initial(cur, srvA.toString(), cliA.toString());
        check("wizard: chosen folders and the computer-level paths of the open project are taken, its server and sandbox are not",
                ini.get("serverDir").equals(srvA.toAbsolutePath().normalize().toString()) && ini.get("clientDir").equals(cliA.toAbsolutePath().normalize().toString())
                        && ini.get("mariadbDir").equals("M:\\db\\bin") && ini.get("myIni").equals("M:\\db\\my.ini") && !ini.containsKey("sandboxDir"));
        check("wizard: a folder that is not a server / not a client is refused with the reason (400)",
                status(() -> l2studio.core.ProjectWizard.initial(cur, root.toString(), "")) == 400 && status(() -> l2studio.core.ProjectWizard.initial(cur, "", srvA.toString())) == 400);
        Path inner = studioHome.resolve("srv-inside");
        Files.createDirectories(inner.resolve("game").resolve("data"));
        Files.createDirectories(inner.resolve("login"));
        Files.createDirectories(inner.resolve("libs"));
        check("wizard: a server inside the studio folder is refused (400)",
                status(() -> l2studio.core.ProjectWizard.requireSeparate(cur, l2studio.core.ProjectWizard.initial(cur, inner.toString(), ""))) == 400);
        String nm = l2studio.core.ProjectWizard.suggestName(again, srvA.toString(), cliA.toString());
        l2studio.core.Projects.Project p3 = again.create(nm, 7788, ini);
        check("wizard: name comes from the server folder, the second one with the same name is numbered",
                nm.equals("srvA") && l2studio.core.ProjectWizard.suggestName(again, srvA.toString(), "").equals("srvA 2"));
        Config c3 = new Config(again.dirOf(p3).resolve("config.json"), studioHome);
        c3.load();
        check("wizard: the new project opens with both folders valid, the inherited paths, and its own sandbox inside its folder",
                c3.serverProblem() == null && c3.clientProblem() == null && c3.problem("mariadbDir") != null /* M: does not exist here, but is carried over */
                        && c3.toMap().get("mariadbDir").equals("M:\\db\\bin") && String.valueOf(c3.toMap().get("sandboxDir")).startsWith(again.dirOf(p3).toString()));
        Map<String, Object> insp = l2studio.core.ProjectWizard.inspect(cur, again, "server", srvA.toString());
        check("wizard: inspecting a folder tells it is usable and which project already uses it",
                insp.get("problem") == null && insp.get("usedBy").toString().contains("srvA"));
        check("wizard: inspecting a bad folder gives a reason, a bad kind is 400",
                l2studio.core.ProjectWizard.inspect(cur, again, "client", root.toString()).get("problem") != null
                        && status(() -> l2studio.core.ProjectWizard.inspect(cur, again, "x", "")) == 400);
        Map<String, Object> cl = l2studio.core.ProjectWizard.inspect(cur, again, "client", cliA.toString());
        check("wizard: a client with l2.exe is recognised", cl.get("problem") == null && Boolean.TRUE.equals(cl.get("supported")));

        // a tampered list cannot point a project at an arbitrary folder
        Files.writeString(data.resolve("projects.json"),
                "{\"active\":\"evil\",\"projects\":[{\"id\":\"evil\",\"name\":\"x\",\"dir\":\"../../outside\"},{\"id\":\"p9\",\"name\":\"ok\",\"dir\":\"projects/p9\"},{\"id\":\"p8\",\"name\":\"y\",\"dir\":\"projects/p9\"}]}");
        l2studio.core.Projects t2 = l2studio.core.Projects.open(data, cache);
        check("projects: a project whose folder is not projects/<its id> is ignored", t2.all().size() == 1 && t2.active().id().equals("p9"));
    }

    /** Languages: saved choice, Windows default, translation and placeholders. The other tests run in Russian. */
    static void languages() throws Exception {
        Path d = Files.createTempDirectory("l2studio-lang");
        try {
            for (String l : l2studio.core.I18n.LANGS) {
                l2studio.core.I18n.save(d, l);
                l2studio.core.I18n.init(d);
                check("language saved and read: " + l, l2studio.core.I18n.lang().equals(l));
            }
            l2studio.core.I18n.use("en");
            check("en translation", l2studio.core.I18n.tr("Сначала запустите базу (MariaDB, порт {0})", 3306).equals("Start the database first (MariaDB, port 3306)"));
            check("unknown text stays as it is, filled in", l2studio.core.I18n.tr("Нет связи {0}", "x").equals("Нет связи x"));
            l2studio.core.I18n.use("pt-BR");
            check("pt-BR translation", l2studio.core.I18n.tr("Сначала запустите базу (MariaDB, порт {0})", 3306).equals("Inicie primeiro o banco (MariaDB, porta 3306)"));
            Files.writeString(d.resolve("language.txt"), "\uFEFFpt-BR\r\n");
            l2studio.core.I18n.init(d);
            check("language.txt of the installer (BOM, newline)", l2studio.core.I18n.lang().equals("pt-BR"));
        } finally {
            l2studio.core.I18n.use("ru");
            Files.deleteIfExists(d.resolve("language.txt"));
            Files.deleteIfExists(d);
        }
    }

    static void check(String name, boolean ok) {
        System.out.println((ok ? "  ok   " : "  FAIL ") + name);
        if (ok) passed++;
        else failed++;
    }

    static double meanDiff(BufferedImage a, BufferedImage b) {
        long s = 0;
        int n = 0;
        for (int y = 0; y < a.getHeight(); y++)
            for (int x = 0; x < a.getWidth(); x++) {
                int p = a.getRGB(x, y), q = b.getRGB(x, y);
                for (int sh = 0; sh < 32; sh += 8) {
                    s += Math.abs(((p >>> sh) & 255) - ((q >>> sh) & 255));
                    n++;
                }
            }
        return Math.round(s * 100.0 / n) / 100.0;
    }

    static List<byte[]> rawAll(Path f) {
        List<byte[]> out = new ArrayList<>();
        try (UnrealPackage up = new UnrealPackage(f.toFile(), true)) {
            for (UnrealPackage.ExportEntry e : up.getExportTable()) out.add(e.getObjectRawData());
        }
        return out;
    }

    static String sha(Path f) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(f)));
    }

    static void deleteTree(Path p) throws Exception {
        if (!Files.exists(p)) return;
        try (var s = Files.walk(p)) {
            s.sorted(java.util.Comparator.reverseOrder()).forEach(x -> x.toFile().delete());
        }
    }
}

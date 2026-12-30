// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.server;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;

/**
 * Agent loaded into the running GameServer JVM through Attach: does what the GM command //reload does, without the game client.
 * args = "resultFile\nkind\narg". The outcome ("OK ..." / "ERR ...") is written to resultFile.
 * Only plain reflection on the server's own classes; no dependency on studio code.
 */
public final class ReloadAgent {
    private static final String XML = "org.l2jmobius.gameserver.data.xml.";
    /** kind -> class and method (static getInstance() then the method, no arguments). */
    private static final Map<String, String[]> TABLE = Map.ofEntries(
            Map.entry("item", new String[] {XML + "ItemData", "reload"}),
            Map.entry("npc", new String[] {XML + "NpcData", "load"}),
            Map.entry("skill", new String[] {XML + "SkillData", "reload"}),
            Map.entry("multisell", new String[] {XML + "MultisellData", "load"}),
            Map.entry("buylist", new String[] {XML + "BuyListData", "load"}),
            Map.entry("teleport", new String[] {XML + "TeleporterData", "load"}),
            Map.entry("skilltree", new String[] {XML + "SkillTreeData", "load"}),
            Map.entry("classlist", new String[] {XML + "ClassListData", "load"}),
            Map.entry("armorset", new String[] {XML + "ArmorSetData", "load"}),
            Map.entry("recipe", new String[] {XML + "RecipeData", "load"}),
            Map.entry("initequip", new String[] {XML + "InitialEquipmentData", "load"}),
            Map.entry("templates", new String[] {XML + "PlayerTemplateData", "load"}));

    private ReloadAgent() {
    }

    public static void agentmain(String args) {
        String[] a = args.split("\n", -1);
        File result = new File(a[0]);
        String kind = a.length > 1 ? a[1] : "";
        String arg = a.length > 2 ? a[2] : "";
        String out;
        long t0 = System.currentTimeMillis();
        try {
            if (kind.equals("html")) {
                Class<?> cache = Class.forName("org.l2jmobius.gameserver.cache.HtmCache");
                Object inst = cache.getMethod("getInstance").invoke(null);
                if (arg.isEmpty()) {
                    cache.getMethod("reload").invoke(inst);
                } else {
                    Class<?> cfg = Class.forName("org.l2jmobius.gameserver.config.ServerConfig");
                    Object root = cfg.getField("DATAPACK_ROOT").get(null);
                    File f = new File(root.toString(), "data/html/" + arg);
                    if (!f.isFile()) throw new IllegalStateException("no file " + f);
                    cache.getMethod("reload", File.class).invoke(inst, f);
                }
            } else if (kind.equals("config")) {
                Class.forName("org.l2jmobius.gameserver.config.ConfigLoader").getMethod("init").invoke(null);
            } else {
                String[] t = TABLE.get(kind);
                if (t == null) throw new IllegalArgumentException("unknown kind: " + kind);
                Class<?> c = Class.forName(t[0]);
                Object inst = c.getMethod("getInstance").invoke(null);
                Method m = c.getMethod(t[1]);
                m.invoke(inst);
            }
            out = "OK " + (System.currentTimeMillis() - t0) + " ms";
        } catch (Throwable e) {
            Throwable r = e instanceof java.lang.reflect.InvocationTargetException && e.getCause() != null ? e.getCause() : e;
            out = "ERR " + r;
        }
        try {
            Files.writeString(result.toPath(), out, StandardCharsets.UTF_8);
        } catch (Exception ignored) {
            // the studio reports a missing result
        }
    }
}

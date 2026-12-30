// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.mobius;

import l2studio.core.Config;
import l2studio.core.History;
import l2studio.http.Json;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/** Updates of the server build on a toy repository: no network, but the real compiler. */
public final class MobiusTest {
    private MobiusTest() {
    }

    private static final String FOLDER = "L2J_Mobius_CT_0_Interlude";
    private static final String OLD = "a".repeat(40), NEW = "b".repeat(40);

    public static void run(Path work, BiConsumer<String, Boolean> check) throws Exception {
        // ---- merge
        Merge3.Result r = Merge3.merge("a\nb\nc\nd\ne\nf", "a\nB\nc\nd\ne\nf", "a\nb\nc\nd\nE\nf\ng");
        check.accept("merge: edits of both sides", r.text().equals("a\nB\nc\nd\nE\nf\ng") && r.conflicts().isEmpty());
        r = Merge3.merge("a\nb\nc", "a\nmine\nc", "a\ntheirs\nc");
        check.accept("merge: a conflict keeps the owner's line", r.text().equals("a\nmine\nc") && r.conflicts().size() == 1 && r.conflicts().getFirst().line() == 1);
        r = Merge3.merge("a\nb\nc", "a\nx\nc", "a\nx\nc");
        check.accept("merge: the same edit twice is no conflict", r.text().equals("a\nx\nc") && r.conflicts().isEmpty());
        r = Merge3.merge("a\nb\nc\nd", "a\nd", "a\nb\nc\nd\ne");
        check.accept("merge: owner's deletion + new line", r.text().equals("a\nd\ne") && r.conflicts().isEmpty());
        java.util.Random rnd = new java.util.Random(7);
        boolean fine = true;
        for (int t = 0; t < 400 && fine; t++) {
            StringBuilder o = new StringBuilder("0"), n = new StringBuilder("0");
            for (int i = 1; i < 60; i++) {
                String line = "\n" + rnd.nextInt(12);
                o.append(line);
                if (rnd.nextInt(6) > 0) n.append(line);
                if (rnd.nextInt(6) == 0) n.append("\nnew").append(i);
            }
            fine = n.toString().equals(Merge3.merge(o.toString(), o.toString(), n.toString()).text()) && n.toString().equals(Merge3.merge(o.toString(), n.toString(), o.toString()).text());
        }
        check.accept("merge: an untouched side gives the other one exactly (400 random texts)", fine);
        check.accept("ant patterns", MobiusBuild.glob("**/gameserver/**").matcher("org/x/gameserver/A.class").matches() && !MobiusBuild.glob("**/gameserver/**").matcher("org/x/gameserverz/A.class").matches()
                && MobiusBuild.glob("**/tools/Search**").matcher("org/tools/SearchFrame$1.class").matches() && !MobiusBuild.glob("a/*").matcher("a/b/c").matches());

        // ---- a toy build: two versions
        Path root = work.resolve("mobius"), server = root.resolve("server"), data = root.resolve("data"), src = root.resolve("src");
        String xml = "<project><javac source=\"" + Runtime.version().feature() + "\"/><jar destfile=\"${x}/GameServer.jar\"><fileset dir=\"${build.bin}\"><exclude name=\"**/login/**\"/></fileset>"
                + "<manifest><attribute name=\"Build-Date\" value=\"${time.stamp}\"/><attribute name=\"Main-Class\" value=\"org.l2jmobius.gameserver.GameServer\"/></manifest></jar></project>";
        Map<String, String> old = new TreeMap<>(), now;
        old.put("build.xml", xml);
        old.put("readme.txt", "L2J Mobius Interlude\n");
        old.put("java/org/l2jmobius/G.java", "package org.l2jmobius;\npublic class G {\n\tint a() { return 1; }\n\n\n\tint z() { return 9; }\n}\n");
        old.put("java/org/l2jmobius/login/L.java", "package org.l2jmobius.login;\npublic class L { }\n");
        old.put("dist/game/config/Rates.ini", "Xp = 1\n\n# sp\nSp = 1\n");
        old.put("dist/game/config/Same.ini", "A = 1\n");
        old.put("dist/game/data/plain.xml", "<a/>\n");
        old.put("dist/game/data/gone.xml", "<g/>\n");
        old.put("dist/game/data/both.xml", "<x v='1'/>\n");
        old.put("dist/game/data/deleted.xml", "<d/>\n");
        old.put("dist/libs/lib.txt", "1");
        now = new TreeMap<>(old);
        now.put("java/org/l2jmobius/G.java", old.get("java/org/l2jmobius/G.java").replace("return 9", "return 10"));
        now.put("dist/game/config/Rates.ini", "Xp = 1\n\n# sp\nSp = 1\n\n# adena\nAdena = 1\n");
        now.put("dist/game/data/plain.xml", "<a n='2'/>\n");
        now.put("dist/game/data/both.xml", "<x v='2'/>\n");
        now.put("dist/game/data/deleted.xml", "<d n='2'/>\n");
        now.put("dist/game/data/fresh.xml", "<f/>\n");
        now.remove("dist/game/data/gone.xml");
        Path oz = data.resolve("mobius/archives").resolve(FOLDER + "-" + OLD.substring(0, 12) + ".zip"), nz = data.resolve("mobius/archives").resolve(FOLDER + "-" + NEW.substring(0, 12) + ".zip");
        zip(oz, old);
        zip(nz, now);
        // ---- the owner's server: made of the old version, with edits
        for (Map.Entry<String, String> e : old.entrySet()) if (e.getKey().startsWith("dist/")) put(server.resolve(e.getKey().substring(5)), e.getValue());
        put(server.resolve("readme.txt"), old.get("readme.txt"));
        put(server.resolve("game/config/Rates.ini"), "Xp = 55\r\n\r\n# sp\r\nSp = 1\r\n");
        put(server.resolve("game/config/Same.ini"), "A = 2\n");
        put(server.resolve("game/data/both.xml"), "<x v='mine'/>\n");
        put(server.resolve("game/data/my.xml"), "<my/>\n");
        Files.delete(server.resolve("game/data/deleted.xml"));
        Map<String, Path> jars = new MobiusBuild(oz, FOLDER, Map.of(), root.resolve("jar0")).run(() -> false);
        Files.copy(jars.get("GameServer.jar"), server.resolve("libs/GameServer.jar"));
        try (ZipFile z = new ZipFile(server.resolve("libs/GameServer.jar").toFile())) {
            check.accept("jar as build.xml says", z.getEntry("org/l2jmobius/G.class") != null && z.getEntry("org/l2jmobius/login/L.class") == null);
        }
        Files.writeString(data.resolve("config.json"), Json.write(Map.of("serverDir", server.toString(), "clientDir", work.toString(), "autoDetect", false)));
        Files.writeString(data.resolve("mobius/state.json"), Json.write(Map.of("folder", FOLDER, "base", OLD, "baseDate", "2026-01-01T00:00:00Z", "baseBy", "jar",
                "checkedAt", "2026-01-02T00:00:00", "commits", List.of(Map.of("id", NEW, "date", "2026-01-02T00:00:00Z", "title", "t")))));
        Config cfg = new Config(data.resolve("config.json"));
        cfg.load();
        History hist = new History(data);
        hist.load();
        MobiusUpdates u = new MobiusUpdates(cfg, hist);
        Map<String, String> before = snapshot(server);

        u.prepare();
        Map<String, Object> st = done(u);
        Map<?, ?> plan = (Map<?, ?>) st.get("plan");
        check.accept("plan: every file by its kind", plan != null && String.valueOf(plan.get("count")).equals("{conflict=1, delete=1, kept=1, merge=1, new=1, update=1}"));
        check.accept("plan: nothing is written yet", snapshot(server).equals(before));
        check.accept("plan: no foreign code in an untouched jar", List.of().equals(plan == null ? null : plan.get("ownCode")) && Integer.valueOf(1).equals(plan.get("mine")));
        u.apply(Map.of("choice", Map.of()));
        st = done(u);
        check.accept("update applied", st.get("error") == null && NEW.equals(st.get("base")));
        check.accept("owner's rate stays, the new key is added, CRLF kept", Files.readString(server.resolve("game/config/Rates.ini")).equals("Xp = 55\r\n\r\n# sp\r\nSp = 1\r\n\r\n# adena\r\nAdena = 1\r\n"));
        check.accept("conflict keeps the owner's file, own files stay", Files.readString(server.resolve("game/data/both.xml")).contains("mine") && Files.exists(server.resolve("game/data/my.xml")) && Files.readString(server.resolve("game/config/Same.ini")).equals("A = 2\n"));
        check.accept("new, updated, removed and earlier deleted files", Files.exists(server.resolve("game/data/fresh.xml")) && Files.readString(server.resolve("game/data/plain.xml")).contains("n='2'")
                && !Files.exists(server.resolve("game/data/gone.xml")) && !Files.exists(server.resolve("game/data/deleted.xml")));
        check.accept("jar replaced", !Files.readString(server.resolve("libs/GameServer.jar"), StandardCharsets.ISO_8859_1).equals(before.get("libs/GameServer.jar")));
        u.rollback();
        st = done(u);
        check.accept("undo returns every byte", st.get("error") == null && OLD.equals(st.get("base")) && snapshot(server).equals(before));

        // ---- a file held by another program: for a moment (a virus scanner) and for good
        Path busy = server.resolve("game/data/plain.xml");
        for (boolean brief : new boolean[]{true, false}) {
            u.prepare();
            done(u);
            java.nio.channels.FileChannel held = java.nio.channels.FileChannel.open(busy, java.util.Set.of(java.nio.file.StandardOpenOption.READ, com.sun.nio.file.ExtendedOpenOption.NOSHARE_DELETE, com.sun.nio.file.ExtendedOpenOption.NOSHARE_WRITE));
            try {
                u.apply(Map.of("choice", Map.of()));
                if (brief) {
                    Thread.sleep(700);
                    held.close();
                }
                st = done(u);
            } finally {
                held.close();
            }
            if (brief) {
                check.accept("a file busy for a moment does not break the update", st.get("error") == null && NEW.equals(st.get("base")));
                u.rollback();
                done(u);
            } else check.accept("a file busy for good: an error, every byte as before", st.get("error") != null && snapshot(server).equals(before));
        }

        // ---- the owner changed the core too: sources are merged and built
        for (Map.Entry<String, String> e : old.entrySet()) if (e.getKey().startsWith("java/")) put(src.resolve(e.getKey()), e.getValue());
        put(src.resolve("java/org/l2jmobius/G.java"), old.get("java/org/l2jmobius/G.java").replace("return 1;", "return My.B;"));
        put(src.resolve("java/org/l2jmobius/My.java"), "package org.l2jmobius;\nclass My { static final int B = 7; }\n");
        u.settings(Map.of("sourceDir", src.toString()));
        u.prepare();
        st = done(u);
        check.accept("plan with the owner's sources: " + st.get("error"), st.get("plan") != null);
        u.apply(Map.of("choice", Map.of("server/game/data/both.xml", "theirs")));
        st = done(u);
        String g = Files.readString(src.resolve("java/org/l2jmobius/G.java"));
        try (ZipFile z = new ZipFile(server.resolve("libs/GameServer.jar").toFile())) {
            check.accept("own code merged with the new one and built" + (st.get("error") == null ? "" : ": " + st.get("error")), st.get("error") == null && g.contains("return My.B;") && g.contains("return 10") && z.getEntry("org/l2jmobius/My.class") != null);
        }
        check.accept("the team's version taken by choice", Files.readString(server.resolve("game/data/both.xml")).contains("v='2'"));
        u.rollback();
        done(u);
        check.accept("undo returns the sources too", snapshot(server).equals(before) && !Files.readString(src.resolve("java/org/l2jmobius/G.java")).contains("return 10"));

        // ---- first an update that leaves the jars alone, the sources (still of the old version) are shown only later
        Map<String, String> sources = snapshot(src);
        u.settings(Map.of("sourceDir", ""));
        u.prepare();
        done(u);
        u.apply(Map.of("choice", Map.of(), "jars", false));
        st = done(u);
        check.accept("update without the jars is remembered", st.get("error") == null && NEW.equals(st.get("base")) && OLD.equals(st.get("jarBase")));
        Map<String, String> between = snapshot(server);
        u.settings(Map.of("sourceDir", src.toString()));
        u.prepare();
        st = done(u);
        check.accept("old sources are recognised as old: " + st.get("error"), st.get("plan") instanceof Map<?, ?> p && OLD.equals(p.get("srcFrom")));
        u.apply(Map.of("choice", Map.of()));
        st = done(u);
        g = Files.readString(src.resolve("java/org/l2jmobius/G.java"));
        check.accept("the new code is not lost", st.get("error") == null && st.get("jarBase") == null && g.contains("return My.B;") && g.contains("return 10"));
        u.rollback();
        done(u);
        check.accept("undo of the second step", snapshot(server).equals(between) && snapshot(src).equals(sources));
        put(src.resolve("java/org/l2jmobius/My.java"), "package org.l2jmobius;\nclass My { static final int B = x; }\n");
        before = snapshot(server);
        u.prepare();
        st = done(u);
        check.accept("a broken source is told with its line: " + st.get("error"), String.valueOf(st.get("error")).contains("My.java:2") && st.get("plan") == null && snapshot(server).equals(before));
    }

    private static Map<String, Object> done(MobiusUpdates u) throws InterruptedException {
        for (int i = 0; i < 1200; i++) {
            Map<String, Object> s = u.status();
            if (!Boolean.TRUE.equals(s.get("running"))) return s;
            Thread.sleep(50);
        }
        throw new IllegalStateException("the job hangs");
    }

    private static void put(Path f, String s) throws Exception {
        Files.createDirectories(f.getParent());
        Files.writeString(f, s, StandardCharsets.ISO_8859_1);
    }

    private static void zip(Path f, Map<String, String> files) throws Exception {
        Files.createDirectories(f.getParent());
        try (OutputStream o = Files.newOutputStream(f); ZipOutputStream z = new ZipOutputStream(o)) {
            for (Map.Entry<String, String> e : files.entrySet()) {
                z.putNextEntry(new ZipEntry("L2J_Mobius-x/" + FOLDER + "/" + e.getKey()));
                z.write(e.getValue().getBytes(StandardCharsets.ISO_8859_1));
                z.closeEntry();
            }
        }
    }

    private static Map<String, String> snapshot(Path root) throws Exception {
        Map<String, String> m = new TreeMap<>();
        try (var s = Files.walk(root)) {
            for (Path p : s.filter(Files::isRegularFile).toList()) m.put(root.relativize(p).toString().replace('\\', '/'), Files.readString(p, StandardCharsets.ISO_8859_1));
        }
        return m;
    }
}

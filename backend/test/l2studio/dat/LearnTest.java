// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.dat;

import l2studio.core.Chronicles;
import l2studio.core.Config;
import l2studio.core.History;
import l2studio.http.Json;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;

/** Studying the client on copies of small real files; RideData.dat has no ready structure for High Five. */
public final class LearnTest {
    private LearnTest() {
    }

    public static void run(Path client, Path work, Path root, BiConsumer<String, Boolean> check) throws Exception {
        // ---- chronicles
        Set<String> ids = new HashSet<>();
        for (Chronicles.Chronicle c : Chronicles.all()) ids.add(c.id());
        Path s = work.resolve("learn-server");
        Files.createDirectories(s.resolve("game/config"));
        Files.writeString(s.resolve("readme.txt"), "L2J Mobius - Lineage 2 Classic - Saviors 2.9.5\nx");
        boolean longest = "Classic_2.9.5_Saviors".equals(Chronicles.of(s).id());
        Files.delete(s.resolve("readme.txt"));
        Files.writeString(s.resolve("game/config/Server.ini"), "AllowedProtocolRevisions = 746\n");
        check.accept("chronicles: 42 builds, by readme and by protocol", ids.size() == 42 && longest && "CT_0_Interlude".equals(Chronicles.of(s).id()));

        // ---- a small client
        Path c = work.resolve("learn-client"), sys = c.resolve("system"), data = work.resolve("learn-data");
        Files.createDirectories(sys);
        Files.createDirectories(c.resolve("SysTextures"));
        Files.createDirectories(data);
        int n = 0;
        try (var l = Files.list(client.resolve("system"))) {
            for (Path p : l.filter(x -> x.toString().toLowerCase().endsWith(".dat")).sorted().toList()) {
                boolean ride = p.getFileName().toString().equalsIgnoreCase("RideData.dat");
                if (!ride && (Files.size(p) > 12_000 || n++ > 12)) continue;
                Files.copy(p, sys.resolve(p.getFileName().toString()));
            }
        }
        Files.writeString(data.resolve("config.json"), Json.write(Map.of("clientDir", c.toString(), "serverDir", s.toString(), "autoDetect", false,
                "datEngineDir", root.resolve("tools").resolve("L2ClientDat").resolve("dist").toString())));
        Config cfg = new Config(data.resolve("config.json"));
        cfg.load();
        check.accept("client chronicle follows the server until it is studied", cfg.chronicle().equals("CT0 Interlude"));
        History hist = new History(data);
        hist.load();
        DatStore dat = new DatStore(cfg, hist, root, data.resolve("cache"));
        ClientLearner learner = new ClientLearner(cfg, dat, hist);
        learner.start();
        Map<String, Object> st = wait(learner);
        Map<String, Object> ride = file(st, "RideData.dat");
        check.accept("study: the client is High Five though the server is not", "CT2.6 HighFive".equals(st.get("voted")) && cfg.chronicle().equals("CT2.6 HighFive"));
        check.accept("study: a file without a structure is worked out and rebuilt byte for byte", "learned".equals(ride.get("status")) && "same".equals(ride.get("verified")));
        check.accept("study: a doubtful structure waits for the user", Boolean.FALSE.equals(ride.get("accepted")) && dat.unsupported("RideData.dat") != null);
        Path f = sys.resolve("RideData.dat");
        byte[] original = Files.readAllBytes(f);
        ride = file(learner.accept("RideData.dat"), "RideData.dat");
        String field = "";
        for (Object o : (List<?>) ride.get("fields")) if (o instanceof Map<?, ?> x && "new".equals(x.get("origin"))) field = String.valueOf(x.get("name"));
        learner.rename("RideData.dat", field, "speed_bonus");
        Map<String, Object> open = dat.open("RideData.dat");
        check.accept("accepted structure: the table opens, the field has its new name", String.valueOf(open.get("columns")).contains("speed_bonus"));

        // ---- live: the studio's own write is seen, the structure still works, undo returns the bytes
        learner.watch(true);
        dat.edit("RideData.dat", List.of(Map.of("op", "dup", "row", 0)));
        Map<String, Object> saved = dat.save("RideData.dat");
        check.accept("a learned file is written", Boolean.TRUE.equals(saved.get("saved")) && !java.util.Arrays.equals(original, Files.readAllBytes(f)));
        boolean seen = false;
        for (int i = 0; i < 300 && !seen; i++) {
            Thread.sleep(100);
            for (Object o : (List<?>) learner.status(false).get("events"))
                if (o instanceof Map<?, ?> e && "RideData.dat".equals(e.get("file")) && "changed".equals(e.get("kind")) && Boolean.TRUE.equals(e.get("ready")) && Boolean.TRUE.equals(e.get("own")) && e.get("rowsAdded") instanceof Integer k && k == 1) seen = true;
        }
        check.accept("live: the change is seen, marked as the studio's own, one record added " + (seen ? "" : learner.status(false).get("events")), seen);
        hist.undo(((Number) hist.list().getFirst().get("id")).longValue(), p -> true, p -> { });
        check.accept("undo returns the bytes of a learned file", java.util.Arrays.equals(original, Files.readAllBytes(f)));
        learner.watch(false);
        learner.revoke("RideData.dat");
        check.accept("the structure can be forgotten", dat.unsupported("RideData.dat") != null);
    }

    private static Map<String, Object> wait(ClientLearner l) throws InterruptedException {
        for (int i = 0; i < 1200; i++) {
            Thread.sleep(100);
            Map<String, Object> s = l.status(true);
            if (!Boolean.TRUE.equals(s.get("running"))) return s;
        }
        throw new IllegalStateException("the study hangs");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> file(Map<String, Object> st, String name) {
        for (Object o : (List<?>) st.get("files")) if (o instanceof Map<?, ?> m && name.equals(m.get("file"))) return (Map<String, Object>) m;
        return Map.of();
    }
}

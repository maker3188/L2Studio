/*
 * L2 Studio — DAT bridge.
 * Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * Goes through the .dat files of a client and says for each one how it is built: by the chronicle's own structure, by
 * the structure of another chronicle, by a changed one, or by one worked out from nothing. Every structure that is not
 * the chronicle's own is checked with the engine: the file is read into text, packed again and compared.
 */
package l2studio.datbridge;

import org.l2jmobius.actions.OpenDat;
import org.l2jmobius.clientcryptor.crypt.DatCrypter;

import java.io.File;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class LearnRun {

    private static final long BUDGET_MS = Long.getLong("l2studio.learn.ms", 25_000);

    private static final class Item {
        File file;
        String status;          // known | other | learned | drafted | unknown | locked | protected | text | plain | names | empty
        Learner.Data data;
        Map<String, Schema> variants = Map.of();
        Map<String, Double> fits = Map.of();
        Learner.Result found;
        String chronicle = "";
        String verified = "";   // same | equal | readonly
        String problem = "";
        Learner.Nearest nearest;
        long ms;
    }

    static String run(String prefer, File what, Path outDir, File refDir, PrintStream out) throws Exception {
        Files.createDirectories(outDir);
        Schema.Library lib = Schema.library(Path.of("data"));
        Learner.definitions = lib.definitions;
        File dir = what.isDirectory() ? what : what.getParentFile();
        File[] files = what.isDirectory() ? dir.listFiles((d, n) -> n.toLowerCase(Locale.ROOT).endsWith(".dat")) : new File[]{what};
        if (files == null) throw new IllegalArgumentException("No folder " + dir);
        java.util.Arrays.sort(files);
        List<String> names = names(new File(dir, "L2GameDataName.dat"));

        List<Item> items = new ArrayList<>();
        Map<String, Integer> votes = new LinkedHashMap<>();
        int asked = 0;
        for (int i = 0; i < files.length; i++) {
            Item it = open(files[i]);
            items.add(it);
            if (it.data != null) {
                it.variants = lib.forFile(files[i].getName());
                Schema mine = accepted(files[i].getName());
                if (mine != null) {
                    if (new Learner(it.data, names.size(), null, BUDGET_MS).fit(mine).ok) it.status = "accepted";
                    it.variants = new LinkedHashMap<>(it.variants);
                    it.variants.put(MINE, mine);
                }
                it.fits = new Learner(it.data, names.size(), null, BUDGET_MS).known(it.variants);
                if (!it.variants.isEmpty()) asked++;
                it.fits.keySet().stream().filter(c -> !c.equals(MINE)).forEach(c -> votes.merge(c, 1, Integer::sum));
            }
            if (i % 10 == 9 || i == files.length - 1) out.println("{\"stage\":\"read\",\"done\":" + (i + 1) + ",\"of\":" + files.length + "}");
        }
        // the whole client tells its chronicle better than any single file
        String voted = votes.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(prefer);
        String main = prefer.isEmpty() || prefer.equals("?") ? voted : prefer;

        int done = 0;
        for (Item it : items) {
            long t0 = System.nanoTime();
            if (it.data != null && it.status == null) decide(it, main, voted, names, lib, refDir);
            if (it.found != null) verify(it, main, outDir);
            it.ms = (System.nanoTime() - t0) / 1_000_000;
            out.println("{\"stage\":\"learn\",\"done\":" + ++done + ",\"of\":" + items.size() + ",\"file\":" + Bridge.q(it.file.getName()) + ",\"status\":" + Bridge.q(it.status) + "}");
        }

        StringBuilder sb = new StringBuilder("{\"ok\":true,\"chronicle\":").append(Bridge.q(main)).append(",\"voted\":").append(Bridge.q(voted)).append(",\"asked\":").append(asked).append(",\"votes\":{");
        boolean first = true;
        for (Map.Entry<String, Integer> v : votes.entrySet()) {
            sb.append(first ? "" : ",").append(Bridge.q(v.getKey())).append(':').append(v.getValue());
            first = false;
        }
        sb.append("},\"files\":[");
        for (int i = 0; i < items.size(); i++) {
            sb.append(i == 0 ? "\n" : ",\n");
            json(items.get(i), names, sb);
        }
        sb.append("]}");
        Files.writeString(outDir.resolve("report.json"), sb.toString(), StandardCharsets.UTF_8);
        return "{\"ok\":true,\"files\":" + items.size() + ",\"voted\":" + Bridge.q(voted) + "}";
    }

    /** Name of the structure already learned and accepted for a file: it takes part next to the chronicles. */
    private static final String MINE = "learned";

    private static Schema accepted(String name) {
        try {
            Path x = Bridge.learnedFile(name);
            if (x == null || !Files.isRegularFile(x)) return null;
            Schema.Library l = new Schema.Library();
            l.definitions.putAll(Learner.definitions);
            Schema.load(x.toFile(), l);
            return l.files.values().iterator().next().values().iterator().next();
        } catch (Exception e) {
            if (Boolean.getBoolean("l2studio.learn.trace")) e.printStackTrace();
            return null;
        }
    }

    // ---- opening ----

    private static Item open(File f) {
        Item it = new Item();
        it.file = f;
        try {
            byte[] raw = Files.readAllBytes(f.toPath());
            if (raw.length == 0) {
                it.status = "empty";
                return it;
            }
            String head = new String(raw, 0, Math.min(28, raw.length), StandardCharsets.UTF_16LE);
            if (!head.matches("Lineage2Ver\\d{3}")) {
                it.status = printable(raw) ? "text" : raw.length >= 512 && entropy(raw) > 7.6 ? "protected" : "plain";
                return it;
            }
            ByteBuffer b = OpenDat.decrypt(f, true);
            DatCrypter c = OpenDat.getLastDatCrypter(f);
            if (b == null || c == null) {
                it.status = "locked";
                return it;
            }
            byte[] plain = new byte[b.limit()];
            b.position(0);
            b.get(plain);
            if (f.getName().equalsIgnoreCase("L2GameDataName.dat")) {
                it.status = "names";
                return it;
            }
            if (!c.isUseStructure()) {
                it.status = "plain";
                return it;
            }
            it.data = Learner.strip(plain);
        } catch (Exception e) {
            it.status = "locked";
            it.problem = String.valueOf(e.getMessage());
        }
        return it;
    }

    private static boolean printable(byte[] b) {
        int bad = 0;
        int n = Math.min(b.length, 4096);
        boolean wide = n > 2 && (b[0] & 255) == 255 && (b[1] & 255) == 254;
        for (int i = 0; i < n; i++) if (b[i] >= 0 && b[i] < 32 && b[i] != 9 && b[i] != 10 && b[i] != 13 && !(wide && b[i] == 0)) bad++;
        return bad * 100 <= n;
    }

    private static double entropy(byte[] b) {
        int[] c = new int[256];
        for (byte x : b) c[x & 255]++;
        double h = 0;
        for (int n : c) if (n > 0) h -= (double) n / b.length * Math.log((double) n / b.length) / Math.log(2);
        // short files cannot reach 8 bits: compare with what random bytes of this length would give
        return h + 255 / (2.0 * b.length * Math.log(2));
    }

    static List<String> names(File f) {
        List<String> out = new ArrayList<>();
        try {
            if (!f.isFile()) return out;
            ByteBuffer b = OpenDat.decrypt(f, true);
            if (b == null) return out;
            byte[] d = new byte[b.limit()];
            b.position(0);
            b.get(d);
            int n = Fit.i32(d, 0);
            int p = 4;
            for (int i = 0; i < n; i++) {
                int len = Fit.i32(d, p);
                if (len < 0 || p + 4 + len > d.length) return new ArrayList<>();
                out.add(new String(d, p + 4, len, StandardCharsets.UTF_16LE));
                p += 4 + len;
            }
        } catch (Exception e) {
            return new ArrayList<>();
        }
        return out;
    }

    // ---- deciding ----

    private static void decide(Item it, String main, String voted, List<String> names, Schema.Library lib, File refDir) {
        Schema own = it.variants.get(main);
        if (own != null && it.fits.containsKey(main)) {
            it.status = "known";
            it.chronicle = main;
            return;
        }
        Learner.Reference ref = reference(it, main, lib, refDir);
        Learner l = new Learner(it.data, names.size(), ref, BUDGET_MS);
        double best = it.fits.values().stream().mapToDouble(x -> x).max().orElse(-1);
        if (best >= 0) {
            // the chronicle most files of this client agree on goes first, then the nearest one in time
            List<String> order = new ArrayList<>(it.fits.keySet());
            List<String> time = new ArrayList<>(lib.chronicles.keySet());
            int at = time.indexOf(it.fits.containsKey(voted) ? voted : main);
            String c = it.fits.containsKey(voted) ? voted : order.stream().filter(x -> it.fits.get(x) > best - 0.02)
                    .min(java.util.Comparator.comparingInt(x -> Math.abs(time.indexOf(x) - at))).orElse(order.getFirst());
            Learner.Result r = new Learner.Result();
            r.schema = it.variants.get(c).copy();
            r.how = "other";
            r.chronicle = c;
            Fit f = l.fit(r.schema.link());
            r.records = f.records;
            r.strings = f.strings;
            r.explained = Learner.explained(f);
            r.confidence = r.explained > 0.22 && (f.records >= 5 || it.data.end() < 64) ? "high" : "medium";
            it.found = r;
            it.status = "other";
            it.chronicle = c;
            return;
        }
        Learner.Result r = it.variants.isEmpty() ? null : l.edited(nearestFirst(it.variants, voted, lib));
        if (r == null) r = new Learner(it.data, names.size(), ref, BUDGET_MS).drafted(it.file.getName());
        if (r == null) {
            it.status = "unknown";
            it.nearest = l.nearest(it.variants);
            return;
        }
        it.found = r;
        it.status = r.how;
        it.chronicle = r.chronicle;
    }

    /** The structures of the neighbouring chronicles go first: with equal results the nearest one is the base. */
    private static Map<String, Schema> nearestFirst(Map<String, Schema> v, String voted, Schema.Library lib) {
        List<String> time = new ArrayList<>(lib.chronicles.keySet());
        int at = time.indexOf(voted);
        List<String> order = new ArrayList<>(v.keySet());
        order.sort(java.util.Comparator.comparingInt(x -> x.equals(MINE) ? -1 : Math.abs(time.indexOf(x) - at)));
        Map<String, Schema> out = new LinkedHashMap<>();
        for (String c : order) out.put(c, v.get(c));
        return out;
    }

    /** The same file from a standard client, or the copy the studio kept before the change. */
    private static Learner.Reference reference(Item it, String main, Schema.Library lib, File refDir) {
        if (refDir == null) return null;
        File f = new File(refDir, it.file.getName());
        if (!f.isFile()) return null;
        Item r = open(f);
        if (r.data == null) return null;
        int n = names(new File(refDir, "L2GameDataName.dat")).size();
        Map<String, Schema> v = new LinkedHashMap<>(lib.forFile(f.getName()));
        Schema mine = accepted(f.getName());
        if (mine != null) v.put(MINE, mine);
        Map<String, Double> fits = new Learner(r.data, n, null, BUDGET_MS).known(v);
        String c = fits.containsKey(main) ? main : fits.keySet().stream().findFirst().orElse(null);
        return c == null ? null : new Learner.Reference(v.get(c), r.data, n);
    }

    // ---- checking with the engine ----

    private static void verify(Item it, String main, Path outDir) {
        Path xml = outDir.resolve(it.file.getName().toLowerCase(Locale.ROOT) + ".xml");
        Path before = Bridge.learnedDir;
        Bridge.learnedDir = outDir;
        try {
            for (int attempt = 0; attempt < 2; attempt++) {
                Files.writeString(xml, it.found.schema.toXml("learned"), StandardCharsets.UTF_8);
                Bridge.forget(xml);
                try {
                    String r = Bridge.roundtrip(main, it.file);
                    it.verified = r.contains("\"equal\":true") ? "same" : r.contains("\"sameText\":true") ? "equal" : "readonly";
                    it.problem = "";
                } catch (Throwable e) {
                    it.verified = "readonly";
                    it.problem = String.valueOf(e.getMessage()).replaceAll("\\s+", " ");
                }
                if (!it.verified.equals("readonly") || it.found.schema.format == null) break;
                it.found.schema.format = null; // the text formatter of the base may not know the new fields
            }
            Bridge.forget(xml);
        } catch (Exception e) {
            it.verified = "readonly";
            it.problem = String.valueOf(e.getMessage());
        } finally {
            Bridge.learnedDir = before;
        }
    }

    // ---- report ----

    private static void json(Item it, List<String> names, StringBuilder sb) {
        sb.append("{\"file\":").append(Bridge.q(it.file.getName())).append(",\"size\":").append(it.file.length()).append(",\"modified\":").append(it.file.lastModified())
                .append(",\"status\":").append(Bridge.q(it.status)).append(",\"chronicle\":").append(Bridge.q(it.chronicle)).append(",\"ms\":").append(it.ms);
        if (!it.problem.isEmpty()) sb.append(",\"problem\":").append(Bridge.q(it.problem.length() > 300 ? it.problem.substring(0, 300) : it.problem));
        if (it.data != null) sb.append(",\"plain\":").append(it.data.end());
        if (it.nearest != null) {
            sb.append(",\"nearest\":{\"chronicle\":").append(Bridge.q(it.nearest.chronicle())).append(",\"records\":").append(it.nearest.fit().records)
                    .append(",\"field\":").append(Bridge.q(it.nearest.fit().failed)).append(",\"at\":").append(it.nearest.fit().pos).append('}');
        }
        if (it.status.equals("unknown")) strings(it, sb);
        if (it.found != null) {
            Learner.Result r = it.found;
            sb.append(",\"verified\":").append(Bridge.q(it.verified)).append(",\"confidence\":").append(Bridge.q(r.confidence)).append(",\"records\":").append(r.records)
                    .append(",\"strings\":").append(r.strings).append(",\"rivals\":").append(r.rivals)
                    .append(String.format(Locale.ROOT, ",\"explained\":%.3f,\"same\":%.4f", r.explained, r.same)).append(",\"edits\":[");
            for (int i = 0; i < r.edits.size(); i++) sb.append(i > 0 ? "," : "").append(Bridge.q(r.edits.get(i)));
            sb.append("],\"fields\":[");
            Collection<Learner.Field> fields = Learner.fields(r.schema, it.data, names);
            boolean first = true;
            for (Learner.Field f : fields) {
                sb.append(first ? "" : ",").append("{\"name\":").append(Bridge.q(f.name)).append(",\"type\":").append(Bridge.q(f.type)).append(",\"guess\":").append(Bridge.q(f.guess));
                if (f.origin != null) sb.append(",\"origin\":").append(Bridge.q(f.origin));
                if (f.was != null) sb.append(",\"was\":").append(Bridge.q(f.was));
                sb.append(",\"total\":").append(f.total).append(",\"zero\":").append(f.zero).append(",\"distinct\":").append(f.distinct);
                if (f.max >= f.min) sb.append(",\"min\":").append(num(f.min)).append(",\"max\":").append(num(f.max));
                sb.append(",\"samples\":[");
                for (int i = 0; i < f.samples.size(); i++) sb.append(i > 0 ? "," : "").append(Bridge.q(f.samples.get(i)));
                sb.append("]}");
                first = false;
            }
            sb.append(']');
        }
        sb.append('}');
    }

    private static String num(double v) {
        return v == Math.rint(v) && Math.abs(v) < 1e15 ? String.valueOf((long) v) : Double.isFinite(v) ? String.valueOf(v) : "0";
    }

    /** What can be said about a file nothing fits: the texts seen in it. */
    private static void strings(Item it, StringBuilder sb) {
        byte[] d = it.data.d();
        List<String> seen = new ArrayList<>();
        int count = 0;
        for (int p = 0; p + 6 < it.data.end(); ) {
            int len = Fit.i32(d, p);
            if (len >= 6 && len < 4000 && Fit.unicode(d, p, it.data.end()) > 0) {
                count++;
                if (seen.size() < 8) seen.add(new String(d, p + 4, Math.min(len, 160), StandardCharsets.UTF_16LE));
                p += 4 + len;
            } else p++;
        }
        sb.append(",\"first\":").append(it.data.end() >= 4 ? Fit.i32(d, 0) : 0).append(",\"strings\":").append(count).append(",\"samples\":[");
        for (int i = 0; i < seen.size(); i++) sb.append(i > 0 ? "," : "").append(Bridge.q(seen.get(i)));
        sb.append(']');
    }
}

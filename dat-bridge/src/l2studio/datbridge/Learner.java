/*
 * L2 Studio — DAT bridge.
 * Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * Works out how a changed .dat is built. Three steps, each one only when the previous one failed:
 *   1. the structures of every chronicle the engine knows for this file name;
 *   2. the closest of them with fields added, removed or changed (a beam search over small edits);
 *   3. from nothing: a counter and equal records, found from the bytes themselves.
 * A structure is accepted only when it reads the file exactly to the last byte.
 */
package l2studio.datbridge;

import l2studio.datbridge.Schema.Kind;
import l2studio.datbridge.Schema.N;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

final class Learner {

    static final int END_LEN = 13;                 // packed length 12 + "SafePackage" + zero
    private static final boolean TRACE = Boolean.getBoolean("l2studio.learn.trace");
    private static final int BEAM = 48;
    private static final int FIRST = 150;          // records to try a candidate on before reading the whole file
    private static final int MAX_EDITS = 7;
    private static final double EDIT_PRICE = 40;   // bits: an edit must explain more than it costs
    private static final double MIN_EXPLAINED = 0.22;

    /** The decrypted file without the closing mark. */
    record Data(byte[] d, int end, boolean safe) {
    }

    record Column(String name, Map<Long, Integer> cells) {
    }

    static final class Result {
        Schema schema;
        String how;                  // other | learned | drafted
        String chronicle = "";       // whose structure it is or was based on
        double explained;            // share of the file explained by the structure, 0..1
        double same = -1;            // share of cells equal to the reference file, -1 = no reference
        int records, strings;
        int rivals;                  // other places where the same edit fits as well
        String confidence = "low";
        List<String> edits = new ArrayList<>();
    }

    static Data strip(byte[] b) {
        int n = b.length;
        // some tools leave the padding of the cipher after the mark
        if (n >= END_LEN && b[n - END_LEN] == 12 && b[n - END_LEN + 1] == 'S' && b[n - 2] == 'e' && b[n - 1] == 0) return new Data(b, n - END_LEN, true);
        return new Data(b, n, false);
    }

    private final Data data;
    private final int names;
    private final Reference ref;
    private final long deadline;

    Learner(Data data, int names, Reference ref, long budgetMs) {
        this.data = data;
        this.names = names;
        this.ref = ref;
        this.deadline = System.nanoTime() + budgetMs * 1_000_000;
    }

    Fit fit(Schema s) {
        return Fit.run(s, data.d, data.end, names, null);
    }

    // ---- 1. known structures ----

    /** Chronicles whose structure reads the file completely, with the share of the file it explains. */
    Map<String, Double> known(Map<String, Schema> byChronicle) {
        Map<String, Double> out = new LinkedHashMap<>();
        Map<String, Double> seen = new HashMap<>();
        byChronicle.forEach((c, s) -> {
            double e = seen.computeIfAbsent(s.signature(), k -> {
                Fit f = fit(s);
                return f.ok ? explained(f) : -1;
            });
            if (e >= 0) out.put(c, e);
        });
        return out;
    }

    static double explained(Fit f) {
        return f.pos <= 8 ? 1 : f.gain / (8.0 * f.pos);
    }

    // ---- 2. small edits ----

    private record Cand(Schema s, Fit f, double score) {
    }

    /** The structure that got furthest, for a file nobody could read. */
    record Nearest(String chronicle, Fit fit) {
    }

    Nearest nearest(Map<String, Schema> byChronicle) {
        Nearest best = null;
        for (Map.Entry<String, Schema> e : byChronicle.entrySet()) {
            Fit f = fit(e.getValue());
            if (best == null || f.progress() > best.fit.progress()) best = new Nearest(e.getKey(), f);
        }
        return best;
    }

    Result edited(Map<String, Schema> byChronicle) {
        Map<String, Cand> seeds = new LinkedHashMap<>();
        Map<String, String> owner = new LinkedHashMap<>();
        byChronicle.forEach((c, s) -> {
            if (s.raw || s.root.kids.isEmpty()) return;
            String sig = s.signature();
            if (seeds.containsKey(sig)) return;
            owner.put(s.file + '|' + s.version, c);
            Fit f = fit(s);
            seeds.put(sig, new Cand(s, f, f.progress()));
        });
        if (seeds.isEmpty()) return null;
        Set<String> seen = ConcurrentHashMap.newKeySet();
        for (Cand c : seeds.values()) seen.add(c.s.fullSignature());
        List<Cand> beam = new ArrayList<>(seeds.values());
        List<Cand> fits = new ArrayList<>();
        for (int depth = 1; depth <= MAX_EDITS && fits.isEmpty() && !beam.isEmpty() && System.nanoTime() < deadline; depth++) {
            List<Cand> next = beam.parallelStream().flatMap(c -> edits(c.s).stream()).map(s -> {
                if (System.nanoTime() > deadline || !seen.add(s.fullSignature())) return null;
                Fit f = Fit.run(s.link(), data.d, data.end, names, null, FIRST);
                return new Cand(s, f, f.progress() - EDIT_PRICE * s.edits.size());
            }).filter(java.util.Objects::nonNull).toList();
            // most candidates break off at once; only the best of those that did not are tried on the whole file
            List<Cand> whole = next.stream().filter(c -> c.f.stopped).sorted(Comparator.comparingDouble((Cand c) -> -c.score)).limit(300).toList();
            List<Cand> tried = whole.parallelStream().map(c -> {
                Fit f = fit(c.s);
                return new Cand(c.s, f, f.progress() - EDIT_PRICE * c.s.edits.size());
            }).toList();
            next = java.util.stream.Stream.concat(next.stream().filter(c -> !c.f.stopped), tried.stream()).toList();
            for (Cand c : next) if (c.f.ok && explained(c.f) >= MIN_EXPLAINED) fits.add(c);
            beam = best(next);
            if (TRACE) for (Cand c : beam.subList(0, Math.min(5, beam.size()))) System.err.printf("depth %d of %d: pos %d/%d records %d gain %.0f fail %s %s%n", depth, next.size(), c.f.pos, data.end, c.f.records, c.f.gain, c.f.failed, c.s.edits);
        }
        return fits.isEmpty() ? null : choose(fits, "learned", owner);
    }

    /** The best candidates; those that stopped at the same byte with the same gain are the same edit moved around. */
    private static List<Cand> best(List<Cand> all) {
        List<Cand> sorted = all.stream().sorted(Comparator.comparingDouble((Cand c) -> -c.score)).toList();
        Map<Long, Integer> at = new HashMap<>();
        List<Cand> out = new ArrayList<>();
        for (Cand c : sorted) {
            if (at.merge((long) c.f.pos << 24 ^ Math.round(c.f.gain / 8), 1, Integer::sum) > 2) continue;
            out.add(c);
            if (out.size() >= BEAM) break;
        }
        return out;
    }

    /**
     * The bytes only say where one value ends and the next begins. Which of the values are the old fields and which are
     * new has to be chosen: every way to lay the old fields, in their order, over places of the same length is listed.
     * The choice is then made by the reference or by the look of the values, or is honestly called a guess.
     */
    private List<Cand> layouts(Cand c) {
        List<N> parents = new ArrayList<>();
        flat(c.s.root, parents, new ArrayList<>());
        List<Cand> out = new ArrayList<>();
        for (int p = 0; p < parents.size(); p++) {
            List<N> kids = parents.get(p).kids;
            for (int from = 0; from < kids.size(); from++) {
                if (kids.get(from).kind != Kind.VAR) continue;
                int to = from;
                while (to < kids.size() && kids.get(to).kind == Kind.VAR) to++;
                List<N> run = kids.subList(from, to);
                if (run.stream().anyMatch(k -> "new".equals(k.origin) && k.name.endsWith("_count"))) {
                    from = to;
                    continue;
                }
                List<N> old = run.stream().filter(k -> !"new".equals(k.origin)).toList();
                if (old.size() == run.size() || old.isEmpty()) {
                    from = to;
                    continue;
                }
                List<int[]> ways = new ArrayList<>();
                lay(run, old, 0, 0, new int[old.size()], ways);
                for (int[] w : ways) {
                    int pi = p, at = from, size = run.size();
                    Schema x = with(c.s, "", (ps, ks) -> {
                        List<N> place = ps.get(pi).kids.subList(at, at + size);
                        List<N> was = place.stream().filter(k -> !"new".equals(k.origin)).toList();
                        List<N> fresh = new ArrayList<>(place.stream().filter(k -> "new".equals(k.origin)).toList());
                        List<N> now = new ArrayList<>();
                        for (int i = 0, o = 0; i < size; i++) {
                            if (o < w.length && w[o] == i) now.add(was.get(o++));
                            else {
                                N n = fresh.removeFirst();
                                n.type = plainType(place.get(i).type);
                                now.add(n);
                            }
                        }
                        for (int i = 0; i < size; i++) place.set(i, now.get(i));
                    });
                    x.edits.removeLast();
                    Fit f = fit(x.link());
                    if (f.ok) out.add(new Cand(x, f, f.gain - EDIT_PRICE * x.edits.size()));
                }
                from = to;
            }
        }
        return out;
    }

    private static void lay(List<N> run, List<N> old, int place, int next, int[] way, List<int[]> out) {
        if (out.size() >= 300) return;
        if (next == old.size()) {
            out.add(way.clone());
            return;
        }
        for (int i = place; i <= run.size() - (old.size() - next); i++) {
            if (width(run.get(i).type) != width(old.get(next).type)) continue;
            way[next] = i;
            lay(run, old, i + 1, next + 1, way, out);
        }
    }

    private static String plainType(String type) {
        return switch (width(type)) {
            case 4 -> "UINT";
            case 2 -> "USHORT";
            case 1 -> "UBYTE";
            default -> type;
        };
    }

    /** Types that read the same bytes; 0 = the length depends on the value. */
    private static int width(String type) {
        return switch (type) {
            case "UINT", "INT", "FLOAT", "MAP_INT", "RGBA" -> 4;
            case "SHORT", "USHORT" -> 2;
            case "UCHAR", "UBYTE", "HEX" -> 1;
            case "UNICODE" -> -1;
            case "ASCF" -> -2;
            default -> -type.hashCode() - 10;
        };
    }

    /** How late in the records the new fields stand: additions usually go to the end of a group. */
    private static int lateness(Schema s) {
        List<N[]> kids = new ArrayList<>();
        flat(s.root, new ArrayList<>(), kids);
        int sum = 0;
        for (int i = 0; i < kids.size(); i++) if ("new".equals(kids.get(i)[1].origin)) sum += i;
        return sum;
    }

    private Result choose(List<Cand> some, String how, Map<String, String> owner) {
        List<String> nearest = new ArrayList<>(owner.keySet());
        List<Cand> fits = new ArrayList<>(some);
        if (how.equals("learned")) {
            Set<String> have = new HashSet<>();
            for (Cand c : some) have.add(c.s.fullSignature());
            some.stream().sorted(Comparator.comparingDouble((Cand c) -> -c.score)).limit(12).forEach(c -> {
                for (Cand x : layouts(c)) if (have.add(x.s.fullSignature())) fits.add(x);
            });
        }
        double top = fits.stream().mapToDouble(Cand::score).max().orElse(0);
        // the slower checks are only for the candidates that explain the file nearly as well as the best one
        record Rated(Cand c, double fine, double same) {
        }
        int most = data.end > 2_000_000 ? 24 : 120;
        List<Rated> rated = fits.stream().filter(c -> ref != null || c.score > top - Math.max(200, Math.abs(top) * 0.06))
                .sorted(Comparator.comparingDouble((Cand c) -> -c.score)).limit(most).toList().parallelStream()
                .map(c -> new Rated(c, fine(c.s) - EDIT_PRICE * c.s.edits.size(), ref == null ? -1 : ref.same(c.s, data, names))).toList();
        Rated win = rated.stream().max(Comparator.comparingDouble((Rated r) -> Math.round(r.same * 2000)).thenComparingDouble(r -> Math.round(r.fine))
                .thenComparingInt(r -> -nearest.indexOf(r.c.s.file + '|' + r.c.s.version)).thenComparingInt(r -> lateness(r.c.s))).orElseThrow();
        Result r = new Result();
        r.schema = win.c.s.copy();
        r.how = how;
        r.chronicle = owner.getOrDefault(win.c.s.file + '|' + win.c.s.version, "");
        r.same = win.same;
        r.rivals = (int) rated.stream().filter(x -> x != win && Math.abs(x.same - win.same) < 0.0005 && win.fine - x.fine < 30 + win.c.f.records * 0.25).count();
        return finish(r);
    }

    /**
     * A closer look at whole columns: numbers that grow from record to record and values that repeat are cheap.
     * It tells an id from an id cut in the middle, which the price of single values cannot do.
     */
    private double fine(Schema s) {
        final class Col {
            double plain, delta;
            int last, n;
            final Map<Integer, Integer> seen = new HashMap<>();
        }
        Map<N, Col> cols = new java.util.IdentityHashMap<>();
        double[] total = new double[1];
        Fit f = Fit.run(s, data.d, data.end, names, new Fit.Sink() {
            @Override
            public void value(N n, int from, int to, double cost) {
                Col c = cols.computeIfAbsent(n, k -> new Col());
                c.n++;
                c.plain += cost;
                int v;
                if (to - from == 4 && !n.type.equals("UNICODE") && !n.type.equals("ASCF")) {
                    v = Fit.i32(data.d, from);
                    c.delta += Math.min(cost, 2 + Fit.intCost(v - c.last));
                    c.last = v;
                } else {
                    c.delta += cost;
                    v = to - from;
                    for (int i = from; i < to; i++) v = 31 * v + data.d[i];
                }
                if (c.seen.size() < 20_000) c.seen.merge(v, 1, Integer::sum);
            }
        });
        for (Col c : cols.values()) {
            double h = 0;
            int counted = 0;
            for (int k : c.seen.values()) {
                h += k * Math.log((double) c.n / k) / Math.log(2);
                counted += k;
            }
            double dictionary = counted < c.n ? Double.MAX_VALUE : h + c.plain / c.n * c.seen.size();
            total[0] += Math.min(Math.min(c.plain, c.delta), dictionary);
        }
        return 8.0 * f.pos - total[0];
    }

    private Result finish(Result r) {
        r.schema.safe = data.safe;
        r.schema.link();
        settleTypes(r.schema);
        rename(r.schema);
        if (r.schema.edits.contains("addList")) shareCounters(r.schema.root);
        Fit f = fit(r.schema.link());
        r.explained = explained(f);
        r.records = f.records;
        r.strings = f.strings;
        r.edits = r.schema.edits;
        boolean much = f.records >= 20;
        if (r.same >= 0.9 || (r.rivals == 0 && much && f.strings >= 20 && r.explained > 0.3)) r.confidence = "high";
        else if (much && (r.rivals <= 3 || f.strings >= 20)) r.confidence = "medium";
        return r;
    }

    // ---- the edits themselves ----

    private static void flat(N n, List<N> parents, List<N[]> kids) {
        if (n.kind == null || n.kind == Kind.FOR || n.kind == Kind.WRAP || n.kind == Kind.IF || n.kind == Kind.ELSE || n.kind == Kind.MASK) {
            parents.add(n);
            for (N k : n.kids) {
                kids.add(new N[]{n, k});
                flat(k, parents, kids);
            }
        }
    }

    private static final List<String> SIMPLE = List.of("UINT", "USHORT", "UBYTE", "UNICODE", "ASCF");
    private static final Map<String, List<String>> RETYPE = Map.ofEntries(
            Map.entry("UINT", List.of("USHORT", "UBYTE", "UNICODE", "ASCF", "LONG")), Map.entry("INT", List.of("USHORT", "UBYTE", "UNICODE", "ASCF")),
            Map.entry("FLOAT", List.of("USHORT", "UBYTE", "UINT")), Map.entry("MAP_INT", List.of("UNICODE", "ASCF", "USHORT", "UBYTE")),
            Map.entry("SHORT", List.of("UINT", "UBYTE")), Map.entry("USHORT", List.of("UINT", "UBYTE")),
            Map.entry("UCHAR", List.of("UINT", "USHORT", "CNTR")), Map.entry("UBYTE", List.of("UINT", "USHORT", "CNTR")),
            Map.entry("UNICODE", List.of("ASCF", "MAP_INT", "UBYTE")), Map.entry("ASCF", List.of("UNICODE", "MAP_INT")),
            Map.entry("CNTR", List.of("UINT", "UBYTE", "USHORT")), Map.entry("LONG", List.of("UINT")), Map.entry("RGBA", List.of("RGB")));
    private static final List<List<String>> FAMILIES = List.of(List.of("MTX", "MTX_NEW", "MTX_NEW2", "MTX_NEW3"), List.of("MTX3", "MTX3_NEW", "MTX3_NEW2"));

    static Map<String, List<N>> definitions = Map.of();

    private interface Change {
        void apply(List<N> parents, List<N[]> kids);
    }

    private static Schema with(Schema s, String edit, Change c) {
        Schema x = s.copy();
        List<N> parents = new ArrayList<>();
        List<N[]> kids = new ArrayList<>();
        flat(x.root, parents, kids);
        c.apply(parents, kids);
        x.edits.add(edit);
        return x;
    }

    private static String fresh(Schema s) {
        Set<String> used = s.names();
        int i = 1;
        while (used.contains("new_" + i) || used.contains("new_" + i + "_count")) i++;
        return "new_" + i;
    }

    static List<Schema> edits(Schema s) {
        List<Schema> out = new ArrayList<>();
        List<N> parents = new ArrayList<>();
        List<N[]> kids = new ArrayList<>();
        flat(s.root, parents, kids);
        Set<String> counters = new HashSet<>();
        for (N[] k : kids) if (k[1].ref != null) counters.add(k[1].ref);
        for (N[] k : kids) if (k[1].kind == Kind.MACRO) for (N in : k[1].kids) if (in.ref != null) counters.add(in.ref);
        String nm = fresh(s);

        for (int p = 0; p < parents.size(); p++) {
            N parent = parents.get(p);
            int pi = p;
            // the head of the file (the number of records) stays as it is; something new may only follow the records
            boolean headed = parent.kind == null && parent.kids.size() > 1 && parent.kids.get(1).kind == Kind.FOR;
            for (int i = headed ? 2 : 0; i <= parent.kids.size(); i++) {
                int at = i;
                // inside a wrapper only between its fields: at its edges it is the same as outside
                if (parent.kind == Kind.WRAP && (i == 0 || i == parent.kids.size())) continue;
                for (String t : SIMPLE) {
                    out.add(with(s, "add", (ps, ks) -> ps.get(pi).kids.add(at, N.var(nm, t))));
                }
                // one more list with the length of a list that is already there
                for (int c = 0; c < i; c++) {
                    N counter = parent.kids.get(c);
                    if (counter.kind != Kind.VAR || !counters.contains(counter.name)) continue;
                    for (String t : List.of("UINT", "UNICODE")) {
                        out.add(with(s, "addList", (ps, ks) -> ps.get(pi).kids.add(at, N.loop(nm, counter.name, N.var(nm + "_value", t)))));
                    }
                }
                if (parent.kind == null || parent.kind == Kind.FOR) {
                    for (String ct : List.of("UINT", "UBYTE")) {
                        for (String t : List.of("UNICODE", "UINT")) {
                            out.add(with(s, "addList", (ps, ks) -> {
                                ps.get(pi).kids.add(at, N.loop(nm, nm + "_count", N.var(nm + "_value", t)));
                                ps.get(pi).kids.add(at, N.var(nm + "_count", ct));
                            }));
                        }
                    }
                }
            }
        }
        for (int k = 0; k < kids.size(); k++) {
            N parent = kids.get(k)[0];
            N n = kids.get(k)[1];
            int ki = k;
            if (parent.kind == null && n.kind == Kind.VAR && counters.contains(n.name)) continue;
            if (n.kind == Kind.VAR || n.kind == Kind.MACRO) {
                if (!counters.contains(n.name) && n.origin == null) {
                    out.add(with(s, "remove:" + n.name, (ps, ks) -> ks.get(ki)[0].kids.remove(ks.get(ki)[1])));
                }
                if (n.origin == null) {
                    for (String t : n.kind == Kind.VAR ? RETYPE.getOrDefault(n.type, List.of()) : List.<String>of()) {
                        if (counters.contains(n.name) && !Set.of("UINT", "USHORT", "UBYTE", "CNTR").contains(t)) continue;
                        out.add(with(s, "type:" + n.name, (ps, ks) -> retype(ks.get(ki)[1], t)));
                    }
                    for (List<String> fam : FAMILIES) {
                        if (n.kind != Kind.MACRO || !fam.contains(n.type)) continue;
                        for (String t : fam) {
                            if (t.equals(n.type) || !definitions.containsKey(t)) continue;
                            out.add(with(s, "type:" + n.name, (ps, ks) -> {
                                N m = ks.get(ki)[1];
                                m.was = m.type;
                                m.type = t;
                                m.origin = "type";
                                m.kids = new ArrayList<>(definitions.get(t).stream().map(N::copy).toList());
                            }));
                        }
                    }
                }
            }
            if (n.kind == Kind.FOR) {
                if (n.size > 0) {
                    for (int by : new int[]{-2, -1, 1, 2, 3}) {
                        if (n.size + by < 1) continue;
                        out.add(with(s, "size:" + n.name, (ps, ks) -> ks.get(ki)[1].size += by));
                    }
                }
                if (parent.kind != null) {
                    long users = kids.stream().filter(x -> n.ref != null && n.ref.equals(x[1].ref)).count();
                    out.add(with(s, "remove:" + n.name, (ps, ks) -> {
                        N par = ks.get(ki)[0];
                        par.kids.remove(ks.get(ki)[1]);
                        if (users == 1) par.kids.removeIf(x -> x.kind == Kind.VAR && x.name.equals(n.ref));
                    }));
                }
            }
        }
        // names moved from the file itself to the common table, or back, everywhere at once
        for (String[] t : new String[][]{{"UNICODE", "MAP_INT"}, {"MAP_INT", "UNICODE"}, {"ASCF", "UNICODE"}, {"UNICODE", "ASCF"}}) {
            if (kids.stream().filter(x -> x[1].kind == Kind.VAR && x[1].type.equals(t[0])).count() < 2) continue;
            out.add(with(s, "typeAll:" + t[0], (ps, ks) -> {
                for (N[] x : ks) if (x[1].kind == Kind.VAR && x[1].type.equals(t[0])) retype(x[1], t[1]);
            }));
        }
        return out;
    }

    private static void retype(N n, String t) {
        n.was = n.type;
        n.type = t;
        n.origin = "type";
    }

    /** A new 4-byte field is a whole number or a fraction: decided by all its values together. */
    private void settleTypes(Schema s) {
        Map<N, double[]> cost = new java.util.IdentityHashMap<>();
        Fit.run(s, data.d, data.end, names, new Fit.Sink() {
            @Override
            public void value(N n, int from, int to, double price) {
                if (n.origin == null || !n.type.equals("UINT")) return;
                double[] c = cost.computeIfAbsent(n, k -> new double[2]);
                int v = Fit.i32(data.d, from);
                c[0] += Fit.intCost(v);
                c[1] += Fit.floatCost(v);
            }
        });
        Set<String> counters = new HashSet<>();
        List<N[]> kids = new ArrayList<>();
        flat(s.root, new ArrayList<>(), kids);
        for (N[] k : kids) if (k[1].ref != null) counters.add(k[1].ref);
        cost.forEach((n, c) -> {
            if (c[1] < c[0] && !counters.contains(n.name)) n.type = "FLOAT";
        });
    }

    /** new_3, new_1 … → new_1, new_2 … in the order they stand in the file. */
    private static void rename(Schema s) {
        List<N[]> kids = new ArrayList<>();
        flat(s.root, new ArrayList<>(), kids);
        Map<String, String> m = new HashMap<>();
        for (N[] k : kids) {
            java.util.regex.Matcher x = java.util.regex.Pattern.compile("(new_\\d+)(_count|_value)?").matcher(k[1].name);
            if ("new".equals(k[1].origin) && x.matches()) m.computeIfAbsent(x.group(1), y -> "new_" + (m.size() + 1));
        }
        for (N[] k : kids) {
            N n = k[1];
            java.util.regex.Matcher x = java.util.regex.Pattern.compile("(new_\\d+)(_count|_value)?").matcher(n.name);
            if ("new".equals(n.origin) && x.matches()) {
                String suffix = x.group(2) == null ? "" : x.group(2);
                n.name = m.get(x.group(1)) + suffix;
                if (n.ref != null && n.ref.matches("new_\\d+_count")) n.ref = n.name + "_count";
            }
        }
    }

    /** Lists that share a counter: the engine writes the counter once, with the first of them. */
    private static void shareCounters(N parent) {
        Set<String> seen = new HashSet<>();
        for (N k : parent.kids) {
            if (k.kind == Kind.FOR && k.ref != null) {
                Map<String, String> a = new LinkedHashMap<>(k.attrs);
                if (seen.add(k.ref)) a.remove("skipWriteSize");
                else a.put("skipWriteSize", "true");
                k.attrs = a;
            }
            if (k.kind != Kind.MACRO) shareCounters(k);
        }
    }

    // ---- 3. from nothing ----

    /** T: a field of the record that is being worked out. Zeroes do not tell a number from an empty string, so it stays open. */
    private enum T { W4, W2, W1, U, A, Z4, Z1, LU, LW, BW }

    private record Draft(List<T> t, int pos, double gain) {
    }

    Result drafted(String name) {
        byte[] d = data.d;
        int end = data.end;
        if (end < 8) return null;
        int count = Fit.i32(d, 0);
        if (count < 1 || count > 1_000_000 || count > end - 4) return null;
        List<List<T>> found = new ArrayList<>();
        if ((end - 4) % count == 0 && (end - 4) / count <= 4096) {
            List<T> fixed = fixed(d, count, (end - 4) / count);
            if (fixed != null) found.add(fixed);
        }
        for (int pass = 0; pass < 2 && found.isEmpty(); pass++) search(found, count, pass == 1);
        List<Cand> fits = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (List<T> t : found) {
            Schema s = draft(name, t);
            if (!seen.add(s.signature())) continue;
            Fit f = fit(s.link());
            if (f.ok && explained(f) >= MIN_EXPLAINED) fits.add(new Cand(s, f, f.gain - 6.0 * t.size()));
        }
        if (fits.isEmpty()) return null;
        Result r = choose(fits, "drafted", Map.of());
        // field borders between numbers are a guess when nothing but the total length speaks for them
        if (r.confidence.equals("high") && r.same < 0) r.confidence = "medium";
        return r;
    }

    /** Guesses the first record field by field; after each step tries to read all records with what is known so far. */
    private void search(List<List<T>> found, int count, boolean lists) {
        byte[] d = data.d;
        int end = data.end;
        List<Draft> beam = List.of(new Draft(List.of(), 4, 0));
        int extra = -1;
        for (int step = 0; step < 120 && !beam.isEmpty() && System.nanoTime() < deadline && extra != 0; step++) {
            List<Draft> next = beam.parallelStream().flatMap(b -> grow(b, d, end, lists).stream()).toList();
            List<List<T>> closed = next.parallelStream().map(x -> close(x.t, d, end, count)).filter(java.util.Objects::nonNull).toList();
            found.addAll(closed);
            if (extra > 0) extra--;
            else if (!closed.isEmpty()) extra = 1;
            Map<Integer, Integer> at = new HashMap<>();
            beam = next.stream().sorted(Comparator.comparingDouble((Draft x) -> -x.gain)).filter(x -> at.merge(x.pos, 1, Integer::sum) <= 24).limit(500).toList();
        }
    }

    private static List<Draft> grow(Draft b, byte[] d, int end, boolean lists) {
        List<Draft> out = new ArrayList<>(5);
        int p = b.pos;
        if (p + 4 <= end) {
            int v = Fit.i32(d, p);
            if (v == 0) out.add(add(b, T.Z4, 4, 30));
            else {
                for (T t : new T[]{T.LU, T.LW}) {
                    int to = list(t, d, p, end);
                    if (lists && v <= 64 && to > 0) out.add(add(b, t, to - p, gainOf(t, d, p, v)));
                }
                double c = v > 0 ? Fit.unicode(d, p, end) : -1;
                if (c > 0) out.add(add(b, T.U, 4 + v, 8.0 * (4 + v) - c));
                out.add(add(b, T.W4, 4, 32 - Math.min(Fit.intCost(v), Fit.floatCost(v) + 1)));
            }
        }
        if (p + 1 <= end) {
            if (d[p] == 0) out.add(add(b, T.Z1, 1, 5));
            else {
                int to = list(T.BW, d, p, end);
                if (lists && to > 0 && d[p] <= 32) out.add(add(b, T.BW, to - p, gainOf(T.BW, d, p, d[p])));
                double c = Fit.ascf(d, p, end);
                int k = Fit.compactLen(d, p, end);
                int n = k == 0 ? 0 : Fit.compact(d, p);
                if (c > 0 && (n > 1 || n < -1)) {
                    int len = k + (n > 0 ? n : -2 * n);
                    out.add(add(b, T.A, len, 8.0 * len - c));
                }
                out.add(add(b, T.W1, 1, d[p] == 1 ? 4 : 0));
            }
        }
        if (p + 2 <= end && (d[p] != 0 || d[p + 1] != 0)) {
            int v = (d[p] & 255) | (d[p + 1] & 255) << 8;
            out.add(add(b, T.W2, 2, v < 256 ? 6 : 0));
        }
        return out;
    }

    /** End of a list (counter + strings or numbers) at p, -1 = there is none. */
    private static int list(T t, byte[] d, int p, int end) {
        int n;
        if (t == T.BW) {
            if (p >= end || d[p] < 0) return -1;
            n = d[p++];
        } else {
            if (p + 4 > end) return -1;
            n = Fit.i32(d, p);
            p += 4;
        }
        if (n < 0 || n > 4096) return -1;
        if (t != T.LU) return p + 4L * n <= end ? p + 4 * n : -1;
        for (int i = 0; i < n; i++) {
            if (Fit.unicode(d, p, end) < 0) return -1;
            p += 4 + Fit.i32(d, p);
        }
        return p;
    }

    private static double gainOf(T t, byte[] d, int p, int n) {
        double g = t == T.BW ? 1 : 20;
        p += t == T.BW ? 1 : 4;
        for (int i = 0; i < n; i++) {
            if (t == T.LU) {
                int len = Fit.i32(d, p);
                g += 8.0 * (4 + len) - Fit.unicode(d, p, d.length);
                p += 4 + len;
            } else {
                int v = Fit.i32(d, p);
                g += 32 - Math.min(Fit.intCost(v), Fit.floatCost(v) + 1);
                p += 4;
            }
        }
        return g - 6; // a list says more than separate fields do, so it must be a little better than they are
    }

    private static Draft add(Draft b, T t, int len, double gain) {
        List<T> l = new ArrayList<>(b.t.size() + 1);
        l.addAll(b.t);
        l.add(t);
        return new Draft(l, b.pos + len, b.gain + gain);
    }

    /** Reads every record with the same fields; open fields are settled by the first record that says something. */
    private static List<T> close(List<T> t, byte[] d, int end, int count) {
        T[] x = t.toArray(new T[0]);
        int p = 4;
        for (int r = 0; r < count; r++) {
            for (int i = 0; i < x.length; i++) {
                if (x[i] == T.Z4) {
                    if (p + 4 > end) return null;
                    int v = Fit.i32(d, p);
                    if (v != 0) x[i] = v > 3 && Fit.unicode(d, p, end) > 0 ? T.U : T.W4;
                } else if (x[i] == T.Z1) {
                    if (p + 1 > end) return null;
                    if (d[p] != 0) x[i] = Fit.ascf(d, p, end) > 0 && Fit.compact(d, p) != 1 ? T.A : T.W1;
                }
                switch (x[i]) {
                    case W4, Z4 -> p += 4;
                    case W2 -> p += 2;
                    case W1, Z1 -> p++;
                    case LU, LW, BW -> {
                        p = list(x[i], d, p, end);
                        if (p < 0) return null;
                    }
                    case U -> {
                        if (Fit.unicode(d, p, end) < 0) return null;
                        p += 4 + Fit.i32(d, p);
                    }
                    case A -> {
                        if (Fit.ascf(d, p, end) < 0) return null;
                        int c = Fit.compact(d, p);
                        p += Fit.compactLen(d, p, end) + (c > 0 ? c : -2 * c);
                    }
                }
                if (p > end) return null;
            }
        }
        return p == end ? List.of(x) : null;
    }

    /** All records have the same length: the cheapest way to cut it into numbers, by the values of all records. */
    private static List<T> fixed(byte[] d, int count, int len) {
        double[] best = new double[len + 1];
        T[] by = new T[len + 1];
        int step = Math.max(1, count / 3000);
        for (int o = 1; o <= len; o++) {
            best[o] = Double.MAX_VALUE;
            for (T t : new T[]{T.W4, T.W2, T.W1}) {
                int w = t == T.W4 ? 4 : t == T.W2 ? 2 : 1;
                if (o < w) continue;
                double asInt = 0, asFloat = 0;
                for (int r = 0; r < count; r += step) {
                    int p = 4 + r * len + o - w;
                    if (w == 4) {
                        int v = Fit.i32(d, p);
                        asInt += Fit.intCost(v);
                        asFloat += Fit.floatCost(v);
                    } else if (w == 2) {
                        int v = (d[p] & 255) | (d[p + 1] & 255) << 8;
                        asInt += v == 0 ? 2 : v < 256 ? 9 : (v & 255) == 0 ? 20 : 15;
                    } else asInt += d[p] == 0 ? 2 : d[p] == 1 ? 3 : 8;
                }
                double c = best[o - w] + (w == 4 ? Math.min(asInt, asFloat) : asInt) + 6;
                if (c < best[o]) {
                    best[o] = c;
                    by[o] = t;
                }
            }
        }
        List<T> out = new ArrayList<>();
        for (int o = len; o > 0; o -= by[o] == T.W4 ? 4 : by[o] == T.W2 ? 2 : 1) out.addFirst(by[o]);
        return out;
    }

    private static Schema draft(String name, List<T> t) {
        Schema s = new Schema();
        s.file = "";
        s.version = "";
        String base = name.toLowerCase().replaceFirst("\\.dat$", "").replaceFirst("-[a-z]{1,3}$", "").replaceAll("\\W+", "_");
        N loop = new N();
        loop.kind = Kind.FOR;
        loop.name = base.isEmpty() ? "record" : base;
        loop.ref = "count";
        loop.attrs = Map.of("hidden", "false");
        int i = 1;
        for (T x : t) {
            if (x == T.LU || x == T.LW || x == T.BW) {
                String nm = "list_" + i++;
                loop.kids.add(N.var(nm + "_count", x == T.BW ? "UBYTE" : "UINT"));
                loop.kids.add(N.loop(nm, nm + "_count", N.var(nm + "_value", x == T.LU ? "UNICODE" : "UINT")));
                continue;
            }
            N n = N.var((x == T.U || x == T.A ? "text_" : "value_") + i++, switch (x) {
                case W4, Z4 -> "UINT";
                case W2 -> "USHORT";
                case W1, Z1 -> "UBYTE";
                case U -> "UNICODE";
                default -> "ASCF";
            });
            loop.kids.add(n);
        }
        N c = N.var("count", "UINT");
        c.origin = null;
        s.root.kids.add(c);
        s.root.kids.add(loop);
        s.edits.add("draft");
        return s;
    }

    // ---- comparison with a known file ----

    /** Values of a file whose structure is known: the same game file before the change or from a standard client. */
    static final class Reference {
        private final Map<String, Map<Long, Integer>> cols;

        Reference(Schema s, Data data, int names) {
            cols = columns(s, data, names);
        }

        double same(Schema s, Data data, int names) {
            Map<String, Map<Long, Integer>> mine = columns(s, data, names);
            long equal = 0, all = 0;
            for (Map.Entry<String, Map<Long, Integer>> e : mine.entrySet()) {
                Map<Long, Integer> other = cols.get(e.getKey());
                if (other == null) continue;
                for (Map.Entry<Long, Integer> c : e.getValue().entrySet()) {
                    Integer v = other.get(c.getKey());
                    if (v == null) continue;
                    all++;
                    if (v.equals(c.getValue())) equal++;
                }
            }
            return all == 0 ? -1 : (double) equal / all;
        }

        private static Map<String, Map<Long, Integer>> columns(Schema s, Data data, int names) {
            Map<String, Map<Long, Integer>> out = new HashMap<>();
            Map<Integer, Integer> repeat = new HashMap<>();
            long[] key = new long[1];
            Fit.run(s, data.d, data.end, names, new Fit.Sink() {
                @Override
                public void cell(N loop, int record, int child, int from, int to) {
                    int h = 1;
                    for (int i = from; i < to; i++) h = 31 * h + data.d[i];
                    if (child == 0) key[0] = (long) h << 20 ^ repeat.merge(h, 1, Integer::sum);
                    N n = loop.kids.get(child);
                    if (!"new".equals(n.origin)) out.computeIfAbsent(loop.name + '/' + n.name, k -> new HashMap<>()).put(key[0], h);
                }
            });
            return out;
        }
    }

    // ---- what the fields hold ----

    /** One field for the report. */
    static final class Field {
        String name, type, was, origin;
        int total, zero, distinct;
        double min = Double.MAX_VALUE, max = -Double.MAX_VALUE;
        final List<String> samples = new ArrayList<>();
        String guess = "";
        private final Map<String, Integer> seen = new HashMap<>();
        private int colours, inNames, resources, keys;
    }

    static Collection<Field> fields(Schema s, Data data, List<String> nameTable) {
        Map<N, Field> out = new java.util.IdentityHashMap<>();
        Map<Integer, Field> order = new TreeMap<>();
        List<N[]> kids = new ArrayList<>();
        flat(s.root, new ArrayList<>(), kids);
        Set<String> counters = new HashSet<>();
        for (N[] k : kids) if (k[1].ref != null) counters.add(k[1].ref);
        for (N[] k : kids) {
            if (k[1].kind != Kind.VAR && k[1].kind != Kind.MACRO) continue;
            Field f = new Field();
            f.name = k[1].name;
            f.type = k[1].type;
            f.was = k[1].was;
            f.origin = k[1].origin;
            out.put(k[1], f);
            order.put(order.size(), f);
            if (counters.contains(f.name)) f.guess = "counter";
        }
        Set<Integer> firsts = new HashSet<>();
        Fit.run(s, data.d, data.end, nameTable.size(), new Fit.Sink() {
            @Override
            public void cell(N loop, int record, int child, int from, int to) {
                if (child == 0 && to - from == 4) firsts.add(Fit.i32(data.d, from));
            }
        });
        Fit.run(s, data.d, data.end, nameTable.size(), new Fit.Sink() {
            @Override
            public void value(N n, int from, int to, double price) {
                Field f = out.get(n);
                if (f == null) return;
                f.total++;
                String v = text(n.type, data.d, from, to, nameTable);
                boolean zero = v.isEmpty() || v.equals("0") || v.equals("0.0");
                if (zero) f.zero++;
                if (f.seen.size() < 5000 && f.seen.merge(v, 1, Integer::sum) == 1 && !zero && f.samples.size() < 6) f.samples.add(v.length() > 80 ? v.substring(0, 80) + "…" : v);
                switch (n.type) {
                    case "UINT", "INT" -> {
                        int x = Fit.i32(data.d, from);
                        f.min = Math.min(f.min, x);
                        f.max = Math.max(f.max, x);
                        if (x != 0 && (x >>> 24) == 255) f.colours++;
                        if (x > 1000 && x < nameTable.size()) f.inNames++;
                        if (x != 0 && firsts.contains(x)) f.keys++;
                    }
                    case "FLOAT" -> {
                        float x = Float.intBitsToFloat(Fit.i32(data.d, from));
                        f.min = Math.min(f.min, x);
                        f.max = Math.max(f.max, x);
                    }
                    case "USHORT", "UBYTE", "SHORT", "UCHAR" -> {
                        double x = Double.parseDouble(v);
                        f.min = Math.min(f.min, x);
                        f.max = Math.max(f.max, x);
                    }
                    case "UNICODE", "ASCF" -> {
                        if (v.matches("[\\w\\-]+(\\.[\\w\\- ]+)+")) f.resources++;
                    }
                    default -> { }
                }
            }
        });
        for (Field f : order.values()) {
            f.distinct = f.seen.size();
            if (!f.guess.isEmpty()) continue;
            int some = f.total - f.zero;
            boolean text = f.type.equals("UNICODE") || f.type.equals("ASCF");
            if (f.total == 0) f.guess = "empty";
            else if (some == 0) f.guess = "zero";
            else if (f.distinct == 1) f.guess = "constant";
            else if (text) f.guess = f.resources > some * 0.8 ? "resource" : "text";
            else if (f.type.equals("FLOAT")) f.guess = f.min >= 0 && f.max <= 1.5 ? "ratio" : "fraction";
            else if (f.max == 1 && f.min == 0) f.guess = "flag";
            else if (f.colours > some * 0.9) f.guess = "colour";
            else if (f.inNames > some * 0.95 && f.distinct > 5) f.guess = "name";
            else if (f.distinct > 20 && f.distinct == f.total) f.guess = "id";
            else if (some > 5 && f.keys == some && f.distinct > 5) f.guess = "link";
            else f.guess = "number";
        }
        return order.values();
    }

    static String text(String type, byte[] d, int from, int to, List<String> nameTable) {
        return switch (type) {
            case "UINT", "INT" -> String.valueOf(Fit.i32(d, from));
            case "FLOAT" -> String.valueOf(Float.intBitsToFloat(Fit.i32(d, from)));
            case "USHORT" -> String.valueOf((d[from] & 255) | (d[from + 1] & 255) << 8);
            case "SHORT" -> String.valueOf((short) ((d[from] & 255) | (d[from + 1] & 255) << 8));
            case "UBYTE" -> String.valueOf(d[from] & 255);
            case "UCHAR" -> String.valueOf(d[from]);
            case "CNTR" -> String.valueOf(Fit.compact(d, from));
            case "MAP_INT" -> {
                int i = Fit.i32(d, from);
                yield i >= 0 && i < nameTable.size() ? nameTable.get(i) : "#" + i;
            }
            case "UNICODE" -> new String(d, from + 4, to - from - 4, java.nio.charset.StandardCharsets.UTF_16LE);
            case "ASCF" -> {
                int c = Fit.compact(d, from);
                int n = Fit.compactLen(d, from, to);
                yield c == 0 ? "" : c > 0 ? new String(d, from + n, c - 1, java.nio.charset.Charset.forName("windows-1252"))
                        : new String(d, from + n, -2 * c - 2, java.nio.charset.StandardCharsets.UTF_16LE);
            }
            default -> java.util.HexFormat.of().withUpperCase().formatHex(d, from, to);
        };
    }
}

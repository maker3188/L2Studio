// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.mobius;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Three-way merge by lines: what the author of the build changed is put into a file the owner of the server changed too.
 * Places both touched differently are conflicts; they are reported and never guessed.
 */
public final class Merge3 {
    private static final int MAX_STEPS = 2500; // more differences than this is another file, not an edit

    /** One place both sides changed: line number in "mine" (from 0) and the three versions of it. */
    public record Conflict(int line, List<String> base, List<String> mine, List<String> theirs) {
    }

    /** {@code text} has the owner's version at every conflict; null = the files are too different to be merged. */
    public record Result(String text, List<Conflict> conflicts, int taken) {
    }

    private Merge3() {
    }

    public static Result merge(String base, String mine, String theirs) {
        String[] o = base.split("\n", -1), a = mine.split("\n", -1), b = theirs.split("\n", -1);
        int[] ma = match(o, a), mb = match(o, b);
        if (ma == null || mb == null) return new Result(null, List.of(), 0);
        List<String> out = new ArrayList<>(a.length + 16);
        List<Conflict> conflicts = new ArrayList<>();
        int i = 0, j = 0, k = 0, taken = 0;
        while (true) {
            int s = i;
            while (s < o.length && (ma[s] < 0 || mb[s] < 0)) s++;
            int ja = s < o.length ? ma[s] : a.length, kb = s < o.length ? mb[s] : b.length;
            List<String> co = List.of(o).subList(i, s), ca = List.of(a).subList(j, ja), cb = List.of(b).subList(k, kb);
            if (ca.equals(cb) || cb.equals(co)) out.addAll(ca);
            else if (ca.equals(co)) {
                out.addAll(cb);
                taken++;
            } else {
                conflicts.add(new Conflict(out.size(), List.copyOf(co), List.copyOf(ca), List.copyOf(cb)));
                out.addAll(ca);
            }
            if (s >= o.length) break;
            out.add(o[s]);
            i = s + 1;
            j = ja + 1;
            k = kb + 1;
        }
        return new Result(String.join("\n", out), conflicts, taken);
    }

    /** For every line of x its line in y (-1 = gone), by the shortest edit script (Myers); null = too different. */
    static int[] match(String[] x, String[] y) {
        Map<String, Integer> ids = new HashMap<>();
        int[] p = number(x, ids), q = number(y, ids);
        int[] m = new int[p.length];
        java.util.Arrays.fill(m, -1);
        int from = 0, ex = p.length, ey = q.length;
        while (from < ex && from < ey && p[from] == q[from]) m[from] = from++;
        while (ex > from && ey > from && p[ex - 1] == q[ey - 1]) m[--ex] = --ey;
        int n = ex - from, l = ey - from;
        if (n == 0 || l == 0) return m;
        int max = Math.min(n + l, MAX_STEPS);
        int[] v = new int[2 * max + 3];
        List<int[]> trace = new ArrayList<>();
        for (int d = 0; d <= max; d++) {
            trace.add(java.util.Arrays.copyOfRange(v, max + 1 - d - 1, max + 1 + d + 2));
            for (int k = -d; k <= d; k += 2) {
                int c = max + 1 + k;
                int i = k == -d || (k != d && v[c - 1] < v[c + 1]) ? v[c + 1] : v[c - 1] + 1;
                int j = i - k;
                while (i < n && j < l && p[from + i] == q[from + j]) {
                    i++;
                    j++;
                }
                v[c] = i;
                if (i < n || j < l) continue;
                back(trace, d, n, l, from, m);
                return m;
            }
        }
        return null;
    }

    private static void back(List<int[]> trace, int d, int i, int j, int from, int[] m) {
        for (; d > 0; d--) {
            int[] v = trace.get(d);          // state before step d, index of diagonal k is k + d + 1
            int k = i - j;
            int pk = k == -d || (k != d && v[k + d] < v[k + d + 2]) ? k + 1 : k - 1;
            int pi = v[pk + d + 1], pj = pi - pk;
            while (i > pi && j > pj) m[from + --i] = from + --j;
            i = pi;
            j = pj;
        }
        while (i > 0 && j > 0) m[from + --i] = from + --j;
    }

    private static int[] number(String[] s, Map<String, Integer> ids) {
        int[] r = new int[s.length];
        for (int i = 0; i < s.length; i++) {
            Integer id = ids.putIfAbsent(s[i], ids.size());
            r[i] = id == null ? ids.size() - 1 : id;
        }
        return r;
    }
}

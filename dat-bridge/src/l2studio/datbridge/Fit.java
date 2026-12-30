/*
 * L2 Studio — DAT bridge.
 * Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * Tries a structure on the decrypted bytes of a file. It does not build text, so thousands of structures can be tried
 * in a second. Every value also gets a price in bits: a value that looks like real data (a small number, a readable
 * string, a sane fraction) is cheap, a value made of pieces of two neighbours is expensive. The difference between
 * the bytes read and their price is the "gain": the right structure explains the file with the largest gain.
 */
package l2studio.datbridge;

import l2studio.datbridge.Schema.Kind;
import l2studio.datbridge.Schema.N;

final class Fit {

    interface Sink {
        /** A simple value was read. */
        default void value(N n, int start, int end, double cost) {
        }

        /** A direct child of a record of the root loop was read. */
        default void cell(N loop, int record, int child, int start, int end) {
        }
    }

    private static final int MAX_COUNT = 1_000_000;
    private static final int MAX_STRING = 200_000;

    final byte[] d;
    final int end;
    final int names;              // entries of L2GameDataName, 0 = the client has none
    private int[] slots;
    private final Sink sink;

    int pos;
    double gain;
    int records;                  // complete records of root loops
    int boundary;                 // position after the last complete record
    private double boundaryGain;
    private double fair;          // gain of the complete records, each one only up to a few average records
    int strings;                  // non-empty readable strings
    int expected = 1;             // records the root loop being read should have
    boolean ok;                   // read exactly to the end
    String failed = "";

    private Fit(byte[] d, int end, int names, Sink sink) {
        this.d = d;
        this.end = end;
        this.names = names;
        this.sink = sink;
    }

    private int limit = Integer.MAX_VALUE;
    boolean stopped;              // enough records were read, the rest was not looked at

    static Fit run(Schema s, byte[] d, int end, int names, Sink sink) {
        return run(s, d, end, names, sink, Integer.MAX_VALUE);
    }

    static Fit run(Schema s, byte[] d, int end, int names, Sink sink, int limit) {
        Fit f = new Fit(d, end, names, sink);
        f.limit = limit;
        f.slots = new int[s.slots];
        boolean read = s.raw ? f.raw(s) : f.kids(s.root, true);
        f.ok = read && f.pos == end;
        if (read && !f.ok) f.failed = "tail";
        return f;
    }

    /**
     * How well the structure did before it stopped. A record counts only up to the size of a few average ones:
     * a wrong list inside it can swallow the rest of the file and look like a success.
     */
    double progress() {
        if (ok) return gain;
        double p = fair + Math.min(gain - boundaryGain, cap());
        // all records were read and most of the file is left: the records are too short, however well they looked
        return failed.equals("tail") ? p * pos / end : p;
    }

    private double cap() {
        return 400 + 32.0 * end / expected;
    }

    /** Files that are one big text. */
    private boolean raw(Schema s) {
        N n = s.root.kids.isEmpty() ? null : s.root.kids.getFirst();
        return n != null && n.kind == Kind.VAR && value(n);
    }

    private boolean kids(N parent, boolean root) {
        for (N n : parent.kids) if (!node(n, root)) return false;
        return true;
    }

    private boolean node(N n, boolean root) {
        switch (n.kind) {
            case VAR -> {
                if (value(n)) return true;
                failed = n.name;
                return false;
            }
            case WRITE -> {
                return true;
            }
            case WRAP, MACRO -> {
                return kids(n, false);
            }
            case IF -> {
                return !test(n) || kids(n, false);
            }
            case ELSE -> {
                return test(n) || kids(n, false);
            }
            case MASK -> {
                int v = Integer.parseInt(n.val);
                return (slots[n.refSlot] & v) != v || kids(n, false);
            }
            case FOR -> {
                int count = n.size >= 0 ? n.size : slots[n.refSlot];
                if (count < 0 || count > MAX_COUNT || (n.size < 0 && count > end - pos)) {
                    failed = n.name;
                    return false;
                }
                if (root) expected = Math.max(1, count);
                for (int i = 0; i < count; i++) {
                    if (root && sink != null) {
                        for (int c = 0; c < n.kids.size(); c++) {
                            int from = pos;
                            if (!node(n.kids.get(c), false)) return false;
                            sink.cell(n, i, c, from, pos);
                        }
                    } else if (!kids(n, false)) return false;
                    if (root) {
                        records++;
                        fair += Math.min(gain - boundaryGain, cap());
                        boundary = pos;
                        boundaryGain = gain;
                        if (records >= limit) {
                            stopped = true;
                            return false;
                        }
                    }
                }
                return true;
            }
        }
        return false;
    }

    private boolean test(N n) {
        try {
            return slots[n.refSlot] == Integer.parseInt(n.val);
        } catch (NumberFormatException e) {
            return false;
        }
    }

    private boolean value(N n) {
        int from = pos;
        int v = 0;
        double cost;
        switch (n.type) {
            case "UINT", "INT" -> {
                if (pos + 4 > end) return false;
                v = i32(d, pos);
                pos += 4;
                // a new field of 4 bytes may turn out to be a fraction: its type is chosen later from all its values
                cost = n.origin != null ? Math.min(intCost(v), floatCost(v) + 1) : intCost(v);
            }
            case "FLOAT" -> {
                if (pos + 4 > end) return false;
                cost = floatCost(i32(d, pos));
                pos += 4;
            }
            case "MAP_INT" -> {
                if (pos + 4 > end) return false;
                v = i32(d, pos);
                pos += 4;
                cost = v == 0 ? 3 : names > 0 && v > 0 && v < names ? 14 : v == -1 ? 4 : 40;
            }
            case "RGBA" -> {
                if (pos + 4 > end) return false;
                v = i32(d, pos);
                pos += 4;
                cost = v == 0 ? 6 : (v >>> 24) == 255 || (v & 255) == 255 ? 16 : 22;
            }
            case "RGB" -> {
                if (pos + 3 > end) return false;
                pos += 3;
                cost = 16;
            }
            case "LONG" -> {
                if (pos + 8 > end) return false;
                int lo = i32(d, pos);
                int hi = i32(d, pos + 4);
                pos += 8;
                v = lo;
                cost = hi == 0 || hi == -1 ? 6 + intCost(lo) : 50 + (hi > 0xFFFF || hi < -0xFFFF ? 20 : 0);
            }
            case "DOUBLE" -> {
                if (pos + 8 > end) return false;
                double x = Double.longBitsToDouble((i32(d, pos + 4) & 0xFFFFFFFFL) << 32 | (i32(d, pos) & 0xFFFFFFFFL));
                pos += 8;
                cost = x == 0 ? 4 : Math.abs(x) > 1e-6 && Math.abs(x) < 1e12 ? 26 : 90;
            }
            case "SHORT", "USHORT" -> {
                if (pos + 2 > end) return false;
                v = (d[pos] & 255) | (d[pos + 1] & 255) << 8;
                if (n.type.equals("SHORT")) v = (short) v;
                pos += 2;
                cost = v == 0 ? 2 : v == -1 || v == 0xFFFF ? 4 : v > 0 && v < 256 ? 9 : (v & 255) == 0 ? 20 : 15;
            }
            case "UCHAR", "UBYTE", "HEX" -> {
                if (pos + 1 > end) return false;
                v = n.type.equals("UCHAR") ? d[pos] : d[pos] & 255;
                pos++;
                cost = v == 0 ? 2 : v == 1 ? 3 : 8;
            }
            case "CNTR" -> {
                int len = compactLen(d, pos, end);
                if (len == 0) return false;
                v = compact(d, pos);
                pos += len;
                cost = v == 0 ? 2 : v == 1 ? 3 : len == 1 ? 7 : 8 * len;
            }
            case "UNICODE" -> {
                cost = unicode(d, pos, end);
                if (cost < 0) return false;
                int len = Math.max(0, i32(d, pos));
                pos += 4 + len;
                if (len > 0) strings++;
            }
            case "ASCF" -> {
                cost = ascf(d, pos, end);
                if (cost < 0) return false;
                int c = compact(d, pos);
                pos += compactLen(d, pos, end) + (c >= 0 ? c : -2 * c);
                if (c != 0) strings++;
            }
            default -> {
                return false;
            }
        }
        if (n.slot >= 0) slots[n.slot] = v;
        gain += 8.0 * (pos - from) - cost;
        if (sink != null) sink.value(n, from, pos, cost);
        return true;
    }

    // ---- prices ----

    static double intCost(int v) {
        if (v == 0) return 2;
        if (v == -1) return 4;
        long a = Math.abs((long) v);
        double c = a < 256 ? 11 : a < 65536 ? 18 : a < 1 << 24 ? 26 : 34;
        if ((v & 0xFFFF) == 0) c += 10;       // looks like a fraction or like a value shifted by two bytes
        else if ((v & 0xFF) == 0 && a > 65535) c += 6;
        return c;
    }

    static double floatCost(int bits) {
        if (bits == 0) return 3;
        float f = Float.intBitsToFloat(bits);
        double a = Math.abs(f);
        if (!(a > 1e-4 && a < 1e7)) return 46;
        if ((bits & 0xFFFF) == 0) return 12;  // 0.5, 1, 20 …
        double r = Math.rint(a * 1000) / 1000;
        return Math.abs(r - a) <= a * 1e-6 ? 18 : 27;
    }

    /** Price of a UNICODE string at p (4 bytes of length + UTF-16), -1 when it cannot be one. */
    static double unicode(byte[] d, int p, int end) {
        if (p + 4 > end) return -1;
        int len = i32(d, p);
        if (len == 0) return 3;
        if (len < 0 || (len & 1) != 0 || len > MAX_STRING || p + 4 + len > end) return -1;
        return chars(d, p + 4, len, 8);
    }

    /** Price of an ASCF string at p (packed length, one or two bytes per char, zero at the end), -1 when it cannot be one. */
    static double ascf(byte[] d, int p, int end) {
        int n = compactLen(d, p, end);
        if (n == 0) return -1;
        int c = compact(d, p);
        if (c == 0) return 2;
        int from = p + n;
        if (c < 0) {
            long len = -2L * c;
            if (len > MAX_STRING || from + len > end || d[(int) (from + len - 1)] != 0 || d[(int) (from + len - 2)] != 0) return -1;
            return chars(d, from, (int) len - 2, 14);
        }
        if (c > MAX_STRING || from + c > end || d[from + c - 1] != 0) return -1;
        double cost = 8;
        int odd = 0;
        for (int i = from; i < from + c - 1; i++) {
            int b = d[i] & 255;
            if (b < 32 && b != 9 && b != 10 && b != 13) odd++;
            cost += b < 127 ? 5 : 8;
        }
        return odd * 10 > c ? -1 : cost + odd * ODD;
    }

    /** Translators leave stray characters in texts: a few of them make a string expensive, not impossible. */
    private static final double ODD = 60;

    private static double chars(byte[] d, int from, int len, double start) {
        double cost = start;
        int odd = 0;
        for (int i = from; i < from + len; i += 2) {
            int c = (d[i] & 255) | (d[i + 1] & 255) << 8;
            if (c < 32) {
                if (c != 9 && c != 10 && c != 13) odd++;
                cost += 9;
            } else if (c < 127) cost += 6;
            else if (!Character.isDefined(c) || (c >= 0xE000 && c <= 0xF8FF) || (c >= 0xD800 && c <= 0xDFFF)) odd++;
            else cost += c < 0x600 || (c >= 0x2010 && c < 0x2040) ? 8 : 15;
        }
        return odd * 20 > len ? -1 : cost + odd * ODD;
    }

    static int i32(byte[] d, int p) {
        return (d[p] & 255) | (d[p + 1] & 255) << 8 | (d[p + 2] & 255) << 16 | d[p + 3] << 24;
    }

    /** Length in bytes of a packed number, 0 = does not fit. */
    static int compactLen(byte[] d, int p, int end) {
        if (p >= end) return 0;
        if ((d[p] & 0x40) == 0) return 1;
        for (int i = 1; i < 5; i++) {
            if (p + i >= end) return 0;
            if (i == 4 || (d[p + i] & 0x80) == 0) return i + 1;
        }
        return 0;
    }

    static int compact(byte[] d, int p) {
        int x = d[p] & 255;
        boolean neg = (x & 0x80) != 0;
        int out = x & 0x3F;
        if ((x & 0x40) != 0) {
            for (int i = 1; i < 5; i++) {
                int y = d[p + i] & 255;
                if (i == 4) out |= (y & 0x1F) << 27;
                else {
                    out |= (y & 0x7F) << (6 + (i - 1) * 7);
                    if ((y & 0x80) == 0) break;
                }
            }
        }
        return neg ? -out : out;
    }
}

// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.History;
import l2studio.http.WebServer.ApiError;
import l2studio.tex.TexCodec;
import l2studio.tex.TexStore;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * world map. The base is drawn from the client's terrain heightmaps: every region XX_YY has T_XX_YY.Height.XX_YY (G16,
 * 256×256), which covers exactly x = (XX−20)·32768 … +32768, y = (YY−18)·32768 … +32768 (128 units per pixel). Layers come
 * from the server: spawns/ (fixed NPC points, NPoly territories, banned territories; disabled lists marked) and teleporters.
 */
public final class WorldMap {
    public static final int REGION = 32768;
    private static final Pattern REG = Pattern.compile("(?i)T_(\\d{2})_(\\d{2})");

    private final Path data;
    private final TexStore tex;
    private final NpcIndex npcs;
    private final Path cache;
    private final History history;
    /** World bounds of L2J (World.MAP_MIN_X … MAP_MAX_Y for HF: regions 11..26 × 10..26). */
    static final int MIN_X = -327680, MAX_X = 229375, MIN_Y = -262144, MAX_Y = 294911;
    public static final String STUDIO_SPAWNS = "spawns/l2studio/studio.xml";

    public WorldMap(Path data, TexStore tex, NpcIndex npcs, Path cacheDir, History history) {
        this.data = data;
        this.tex = tex;
        this.npcs = npcs;
        this.cache = cacheDir.resolve("map");
        this.history = history;
    }

    // ------------------------------------------------------------- base tiles

    public Map<String, Object> regions() {
        List<int[]> rs = new ArrayList<>();
        for (String b : tex.packageBases("Textures")) {
            Matcher m = REG.matcher(b);
            if (m.matches()) rs.add(new int[] {Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))});
        }
        rs.sort((a, b) -> a[1] != b[1] ? Integer.compare(a[1], b[1]) : Integer.compare(a[0], b[0]));
        List<List<Integer>> out = new ArrayList<>();
        for (int[] r : rs) out.add(List.of(r[0], r[1]));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("region", REGION);
        m.put("originX", 20);
        m.put("originY", 18);
        m.put("regions", out);
        return m;
    }

    /** PNG 256×256 of one region: hill shading of the heightmap with a height tint. Cached on disk by package stamp. */
    public byte[] tile(int rx, int ry) throws Exception {
        if (rx < 0 || rx > 99 || ry < 0 || ry > 99) throw new ApiError(400, tr("Регион вне диапазона"));
        String base = String.format("T_%02d_%02d", rx, ry);
        TexStore.RawMip raw;
        try {
            raw = tex.rawMip("Textures/" + base, base + ".Height." + String.format("%02d_%02d", rx, ry));
        } catch (ApiError e) {
            throw new ApiError(404, tr("Нет карты высот региона {0}_{1}", rx, ry));
        }
        if (!"G16".equals(raw.format())) throw new ApiError(415, tr("{0}: карта высот не G16 ({1})", base, raw.format()));
        Path f = cache.resolve(rx + "_" + ry + "_" + raw.stamp().hashCode() + "_v2.png");
        if (Files.isRegularFile(f)) return Files.readAllBytes(f);
        byte[] png = TexCodec.png(shade(raw));
        Files.createDirectories(cache);
        try (Stream<Path> s = Files.list(cache)) {
            for (Path old : s.filter(p -> p.getFileName().toString().startsWith(rx + "_" + ry + "_")).toList()) Files.deleteIfExists(old);
        }
        Files.write(f, png);
        return png;
    }

    public static BufferedImage shade(TexStore.RawMip raw) {
        int w = raw.w(), h = raw.h();
        byte[] d = raw.data();
        int[] z = new int[w * h];
        for (int i = 0; i < z.length && i * 2 + 1 < d.length; i++) z[i] = (d[i * 2] & 0xFF) | ((d[i * 2 + 1] & 0xFF) << 8);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        // light from the north-west; raw units are treated as 1/4 world unit, 128 world units per pixel (vertical exaggeration ×4)
        double lx = -0.6, ly = -0.6, lz = 0.53;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int xa = Math.max(0, x - 1), xb = Math.min(w - 1, x + 1), ya = Math.max(0, y - 1), yb = Math.min(h - 1, y + 1);
                double dx = (z[y * w + xb] - z[y * w + xa]) / (double) (xb - xa) / 128.0;
                double dy = (z[yb * w + x] - z[ya * w + x]) / (double) (yb - ya) / 128.0;
                double nx = -dx, ny = -dy, nz = 1, nl = Math.sqrt(nx * nx + ny * ny + 1);
                double sh = Math.max(0, (nx * lx + ny * ly + nz * lz) / nl / Math.sqrt(lx * lx + ly * ly + lz * lz));
                // tint by height: low green-grey → high sand/white
                double t = Math.max(0, Math.min(1, (z[y * w + x] - 24000) / 26000.0));
                double r = 96 + 120 * t, g = 116 + 92 * t, b = 84 + 96 * t;
                double k = 0.35 + 0.75 * sh;
                if (z[y * w + x] >= 16128 && z[y * w + x] <= 16700) { // the client's filler level: open sea / nothing
                    r = 38;
                    g = 66;
                    b = 92;
                    k = 0.85 + 0.2 * sh;
                }
                img.setRGB(x, y, 0xFF000000 | (clamp(r * k) << 16) | (clamp(g * k) << 8) | clamp(b * k));
            }
        }
        return img;
    }

    private static int clamp(double v) {
        return (int) Math.max(0, Math.min(255, Math.round(v)));
    }

    // ------------------------------------------------------------- layers

    private Map<String, Object> cacheData;
    private String cacheKey = "";

    private static DocumentBuilder builder() throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setIgnoringComments(true);
        return f.newDocumentBuilder();
    }

    private List<Path> xmls(String dir) throws Exception {
        Path d = data.resolve(dir);
        if (!Files.isDirectory(d)) return List.of();
        try (Stream<Path> s = Files.walk(d)) {
            return s.filter(p -> Files.isRegularFile(p) && p.toString().toLowerCase().endsWith(".xml")).sorted().toList();
        }
    }

    private String rel(Path p) {
        return data.relativize(p).toString().replace('\\', '/');
    }

    private static int intOr(Element e, String a, int def) {
        int v = NpcData.intAttr(e, a);
        return v == Integer.MIN_VALUE ? def : v;
    }

    /**
     * Everything the map draws, compact: files[], npcs{id:[name, level, type]}, points[[npcId, x, y, z, fileIdx, respawnSec,
     * disabled]], territories[{name, file, minZ, maxZ, pts[x,y,…], banned, disabled, npcs[[id,count]]}], teleports[[name,x,y,z]].
     */
    public synchronized Map<String, Object> layers() throws Exception {
        StringBuilder k = new StringBuilder().append(History.version);
        List<Path> sp = xmls("spawns"), tp = xmls("teleporters");
        for (Path p : sp) k.append('|').append(Files.size(p)).append('_').append(Files.getLastModifiedTime(p).toMillis());
        for (Path p : tp) k.append('|').append(Files.size(p)).append('_').append(Files.getLastModifiedTime(p).toMillis());
        if (cacheData != null && k.toString().equals(cacheKey)) return cacheData;
        DocumentBuilder b = builder();
        List<String> files = new ArrayList<>();
        List<List<Object>> points = new ArrayList<>();
        List<Map<String, Object>> terr = new ArrayList<>();
        Map<String, Map<String, Object>> byName = new HashMap<>();
        List<Object[]> pending = new ArrayList<>(); // [territoryNames[], npc list] for npcs bound to named territories
        List<String> issues = new ArrayList<>();
        java.util.Set<Integer> used = new java.util.HashSet<>();
        int anon = 0;
        for (Path p : sp) {
            Document d;
            try {
                d = b.parse(p.toFile());
            } catch (Exception ex) {
                issues.add(tr("{0}: XML не читается — {1}", rel(p), ex.getMessage()));
                continue;
            }
            Element list = d.getDocumentElement();
            boolean isNew = list.hasAttribute("enabled") ? false : SpawnFormat.isNew(data, Files.readString(p));
            boolean listOff = !isNew && !"true".equalsIgnoreCase(list.getAttribute("enabled"));
            int fi = files.size();
            files.add(rel(p));
            int ptOrd = 0, trOrd = 0;
            for (Element s : NpcData.children(list)) {
                if (!s.getTagName().equals("spawn")) continue;
                String zone = s.getAttribute("zone");
                List<String> names = new ArrayList<>();
                if (!zone.isBlank()) names.add(zone);
                else if (!s.getAttribute("zones").isBlank()) for (String z : s.getAttribute("zones").split(";")) if (!z.isBlank()) names.add(z.trim());
                List<String> blockNames = names;
                List<int[]> blockNpcs = new ArrayList<>();
                boolean spawnOff = listOff || "false".equalsIgnoreCase(s.getAttribute("spawnByDefault"));
                Map<Element, List<String>> groupNames = new HashMap<>();
                Map<Element, List<int[]>> groupNpcs = new LinkedHashMap<>();
                for (Element c : flat(s)) {
                    String tag = c.getTagName();
                    // an entry of a <group> uses the territories of the group when it has its own, else those of the block
                    Element g = groupOf(c, s);
                    names = g == null ? blockNames : groupNames.computeIfAbsent(g, k2 -> new ArrayList<>());
                    boolean disabled = spawnOff || (g != null && "false".equalsIgnoreCase(g.getAttribute("spawnByDefault")));
                    if (tag.equals("territory") || tag.equals("banned_territory")) {
                        int ord = trOrd++;
                        String nm = c.getAttribute("name");
                        if (nm.isBlank()) nm = tag.equals("territory") && !zone.isBlank() ? zone : null;
                        if (nm == null) nm = "#" + (++anon);
                        // new format: territories belong to their block, equal names elsewhere are other places
                        String id2 = isNew ? nm + "\0" + fi + ":" + ord : nm;
                        if (tag.equals("territory") && !names.contains(id2)) names.add(id2);
                        List<Integer> pts = new ArrayList<>();
                        for (Element n : NpcData.children(c))
                            if (n.getTagName().equals("node")) {
                                pts.add(intOr(n, "x", 0));
                                pts.add(intOr(n, "y", 0));
                            }
                        if (pts.size() < 6) {
                            issues.add(tr("{0}: территория «{1}» — меньше 3 точек", rel(p), nm));
                            continue;
                        }
                        String key = (tag.equals("banned_territory") ? "!" : "") + id2;
                        if (byName.containsKey(key)) continue; // the server keeps the first one with this name
                        Map<String, Object> t = new LinkedHashMap<>();
                        t.put("name", nm);
                        t.put("file", fi);
                        t.put("minZ", intOr(c, "minZ", 0));
                        t.put("maxZ", intOr(c, "maxZ", 0));
                        t.put("pts", pts);
                        t.put("banned", tag.equals("banned_territory"));
                        t.put("disabled", disabled);
                        t.put("ord", ord);
                        t.put("npcs", new ArrayList<List<Integer>>());
                        terr.add(t);
                        byName.put(key, t);
                    } else if (tag.equals("npc")) {
                        int id = intOr(c, "id", -1);
                        if (id < 0) continue;
                        used.add(id);
                        int x = NpcData.intAttr(c, "x");
                        int rsp = c.hasAttribute("respawnTime") ? Math.clamp(SpawnFormat.seconds(c.getAttribute("respawnTime")), 0, Integer.MAX_VALUE) : intOr(c, "respawnDelay", 0);
                        if (x != Integer.MIN_VALUE) points.add(List.of(id, x, intOr(c, "y", 0), intOr(c, "z", 0), fi, rsp, disabled ? 1 : 0, ptOrd++));
                        else if (NpcData.children(c).stream().anyMatch(k2 -> k2.getTagName().equals("locations"))) continue; // places listed inside the entry
                        else (g == null ? blockNpcs : groupNpcs.computeIfAbsent(g, k2 -> new ArrayList<>())).add(new int[] {id, intOr(c, "count", 1)});
                    }
                }
                if (!blockNpcs.isEmpty()) pending.add(new Object[] {blockNames, blockNpcs, rel(p)});
                for (Map.Entry<Element, List<int[]>> ge : groupNpcs.entrySet()) {
                    List<String> gn = groupNames.getOrDefault(ge.getKey(), List.of());
                    pending.add(new Object[] {gn.isEmpty() ? blockNames : gn, ge.getValue(), rel(p)});
                }
            }
        }
        for (Object[] pd : pending) {
            @SuppressWarnings("unchecked")
            List<String> names = (List<String>) pd[0];
            @SuppressWarnings("unchecked")
            List<int[]> ns = (List<int[]>) pd[1];
            if (names.isEmpty()) {
                issues.add(tr("{0}: NPC без координат и без территории — {1} шт. не появятся", pd[2], ns.size()));
                continue;
            }
            for (String nm : names) {
                Map<String, Object> t = byName.get(nm);
                if (t == null) {
                    if (nm.indexOf('\0') < 0) issues.add(tr("{0}: территория «{1}» не описана в spawns/ (может быть в zones/)", pd[2], nm));
                    continue;
                }
                @SuppressWarnings("unchecked")
                List<List<Integer>> tn = (List<List<Integer>>) t.get("npcs");
                for (int[] n : ns) tn.add(List.of(n[0], n[1]));
            }
        }
        Map<String, List<Object>> npcInfo = new HashMap<>();
        for (Map<String, Object> n : npcs.serverNpcs())
            if (used.contains((Integer) n.get("id"))) npcInfo.put(String.valueOf(n.get("id")), List.of(n.get("name"), n.get("level"), String.valueOf(n.get("type"))));
        for (int id : used) if (!npcInfo.containsKey(String.valueOf(id))) issues.add(tr("NPC {0} есть в spawns/, но нет на сервере", id));
        // teleports
        List<List<Object>> tele = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        Pattern loc = Pattern.compile("<location\\s[^>]*>");
        for (Path p : tp) {
            Matcher m = loc.matcher(Files.readString(p));
            while (m.find()) {
                String tag = m.group();
                String nm = attr(tag, "name"), xs = attr(tag, "x"), ys = attr(tag, "y"), zs = attr(tag, "z");
                if (nm == null || xs == null || ys == null) continue;
                try {
                    int x = Integer.parseInt(xs.trim()), y = Integer.parseInt(ys.trim()), z = zs == null ? 0 : Integer.parseInt(zs.trim());
                    if (seen.add(nm + "|" + x / 200 + "|" + y / 200)) tele.add(List.of(NpcEditor.unesc(nm), x, y, z));
                } catch (NumberFormatException ignored) {
                    // not a plain coordinate
                }
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("files", files);
        out.put("npcs", npcInfo);
        out.put("points", points);
        out.put("territories", terr);
        out.put("teleports", tele);
        out.put("issues", issues.size() > 300 ? issues.subList(0, 300) : issues);
        out.put("issuesTotal", issues.size());
        cacheData = out;
        cacheKey = k.toString();
        return out;
    }

    /** Children of a {@code <spawn>} in document order with {@code <territories>} and {@code <group>} opened: the numbering of points and territories. */
    private static List<Element> flat(Element e) {
        List<Element> out = new ArrayList<>();
        for (Element c : NpcData.children(e)) {
            if (c.getTagName().equals("territories") || c.getTagName().equals("group")) out.addAll(flat(c));
            else out.add(c);
        }
        return out;
    }

    private static Element groupOf(Element e, Element spawn) {
        for (org.w3c.dom.Node n = e.getParentNode(); n instanceof Element p && p != spawn; n = n.getParentNode()) if (p.getTagName().equals("group")) return p;
        return null;
    }

    private static void flat(NpcEditor.El e, java.util.function.Predicate<NpcEditor.El> f, List<NpcEditor.El> out) {
        for (NpcEditor.El c : e.kids) {
            if (c.name.equals("territories") || c.name.equals("group")) flat(c, f, out);
            else if (f.test(c)) out.add(c);
        }
    }

    /** Raid and grand bosses from the DB (raidboss_spawnlist, grandboss_data): the server spawns them from there, not from spawns/. */
    @SuppressWarnings("unchecked")
    public Map<String, Object> bosses(l2studio.server.DbCtl db) throws Exception {
        Map<String, Object> out = new LinkedHashMap<>();
        List<List<Object>> rows = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        Map<Integer, Map<String, Object>> info = new HashMap<>();
        for (Map<String, Object> n : npcs.serverNpcs()) info.put((Integer) n.get("id"), n);
        boolean isNew = SpawnFormat.isNew(data);
        if (isNew) {
            // since 12.2026 raid bosses are ordinary entries of spawns/ with dbSave="true"
            Map<String, Object> l = layers();
            for (List<Object> pt : (List<List<Object>>) l.get("points")) {
                Map<String, Object> n = info.get((Integer) pt.get(0));
                if (n == null || !"RaidBoss".equals(String.valueOf(n.get("type")))) continue;
                rows.add(List.of(pt.get(0), pt.get(1), pt.get(2), pt.get(3), "raid", String.valueOf(n.get("name")), n.get("level")));
            }
        }
        for (String[] q : isNew ? new String[][] {{"grand", "SELECT boss_id, loc_x, loc_y, loc_z FROM grandboss_data"}} : new String[][] {{"raid", "SELECT boss_id, loc_x, loc_y, loc_z FROM raidboss_spawnlist"},
                {"grand", "SELECT boss_id, loc_x, loc_y, loc_z FROM grandboss_data"}}) {
            List<List<String>> r;
            try {
                r = (List<List<String>>) db.run(q[1], 5000).get("rows");
            } catch (Exception e) {
                notes.add((q[0].equals("raid") ? "raidboss_spawnlist" : "grandboss_data") + ": " + e.getMessage());
                continue;
            }
            for (List<String> row : r) {
                try {
                    int id = Integer.parseInt(row.get(0).trim());
                    Map<String, Object> n = info.get(id);
                    rows.add(List.of(id, Integer.parseInt(row.get(1).trim()), Integer.parseInt(row.get(2).trim()), Integer.parseInt(row.get(3).trim()), q[0],
                            n == null ? tr("NPC {0} (нет на сервере)", id) : String.valueOf(n.get("name")), n == null ? 0 : n.get("level")));
                } catch (Exception ignored) {
                    // a row without numbers
                }
            }
        }
        out.put("bosses", rows);
        out.put("notes", notes);
        return out;
    }

    // ------------------------------------------------------------- zones (read only)

    private Map<String, Object> zonesCache;
    private String zonesKey = "";

    /** zones/*.xml: [{name, id, type, shape, minZ, maxZ, rad, pts[x,y,…], file}] — NPoly, Cuboid (two corners), Cylinder (centre + rad). */
    public synchronized Map<String, Object> zones() throws Exception {
        List<Path> zs = xmls("zones");
        StringBuilder k = new StringBuilder().append(History.version);
        for (Path p : zs) k.append('|').append(Files.size(p)).append('_').append(Files.getLastModifiedTime(p).toMillis());
        if (zonesCache != null && k.toString().equals(zonesKey)) return zonesCache;
        DocumentBuilder b = builder();
        List<Map<String, Object>> out = new ArrayList<>();
        List<String> issues = new ArrayList<>();
        for (Path p : zs) {
            Document d;
            try {
                d = b.parse(p.toFile());
            } catch (Exception ex) {
                issues.add(tr("{0}: XML не читается — {1}", rel(p), ex.getMessage()));
                continue;
            }
            if (!"true".equalsIgnoreCase(d.getDocumentElement().getAttribute("enabled"))) continue;
            for (Element z : NpcData.children(d.getDocumentElement())) {
                if (!z.getTagName().equals("zone")) continue;
                List<Integer> pts = new ArrayList<>();
                for (Element n : NpcData.children(z))
                    if (n.getTagName().equals("node")) {
                        pts.add(intOr(n, "X", intOr(n, "x", 0)));
                        pts.add(intOr(n, "Y", intOr(n, "y", 0)));
                    }
                String shape = z.getAttribute("shape");
                int need = shape.equalsIgnoreCase("Cylinder") ? 2 : shape.equalsIgnoreCase("Cuboid") ? 4 : 6;
                if (pts.size() < need) {
                    issues.add(tr("{0}: зона «{1}» ({2}) — мало точек", rel(p), z.getAttribute("name"), shape));
                    continue;
                }
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("name", z.getAttribute("name"));
                m.put("id", intOr(z, "id", 0));
                m.put("type", z.getAttribute("type"));
                m.put("shape", shape);
                m.put("minZ", intOr(z, "minZ", 0));
                m.put("maxZ", intOr(z, "maxZ", 0));
                m.put("rad", intOr(z, "rad", 0));
                m.put("pts", pts);
                m.put("file", rel(p));
                out.add(m);
            }
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("zones", out);
        r.put("issues", issues);
        zonesCache = r;
        zonesKey = k.toString();
        return r;
    }

    // ------------------------------------------------------------- writes (spawns/)

    private Path spawnFile(String file) {
        if (file == null || !file.startsWith("spawns/") || file.contains("..") || !file.endsWith(".xml")) throw new ApiError(400, tr("Файл: только spawns/*.xml"));
        Path p = data.resolve(file).normalize();
        if (!p.startsWith(data.resolve("spawns")) || !Files.isRegularFile(p)) throw new ApiError(404, tr("Нет файла {0}", file));
        return p;
    }

    private static int num(Object o, String what) {
        try {
            double d = Double.parseDouble(String.valueOf(o).trim());
            if (d != Math.floor(d) || Math.abs(d) > 2_000_000_000) throw new NumberFormatException();
            return (int) d;
        } catch (Exception e) {
            throw new ApiError(400, tr("{0}: ожидается целое число", what));
        }
    }

    private static void inWorld(int x, int y, int z) {
        if (x < MIN_X || x > MAX_X || y < MIN_Y || y > MAX_Y) throw new ApiError(400, tr("Точка {0}, {1} вне мира", x, y));
        if (z < -20000 || z > 20000) throw new ApiError(400, tr("Z {0}: вне разумных пределов (±20000)", z));
    }

    private static final Pattern ATTR = Pattern.compile("([\\w.:-]+)\\s*=\\s*\"([^\"]*)\"");

    private static Map<String, String> attrs(String text, NpcEditor.El e) {
        Map<String, String> m = new LinkedHashMap<>();
        Matcher a = ATTR.matcher(text);
        a.region(e.start, e.openEnd);
        while (a.find()) m.put(a.group(1), a.group(2));
        return m;
    }

    /** Spawn-level children of {@code <list>} in document order, filtered by tag, as the reader numbers them. */
    private static List<NpcEditor.El> spawnKids(String text, java.util.function.Predicate<NpcEditor.El> f) {
        int root = text.indexOf("<list");
        if (root < 0) throw new ApiError(500, tr("Нет <list>"));
        List<NpcEditor.El> out = new ArrayList<>();
        for (NpcEditor.El s : NpcEditor.tree(text, root, text.length()).kids)
            if (s.name.equals("spawn")) flat(s, f, out);
        return out;
    }

    private static int[] lineSpan(String text, int start, int end) {
        int ls = text.lastIndexOf('\n', start - 1) + 1;
        int s = text.substring(ls, start).isBlank() ? ls : start;
        int nl = text.indexOf('\n', end);
        int e = nl < 0 ? text.length() : nl + 1;
        if (!text.substring(end, e).isBlank()) e = end;
        return new int[] {s, e};
    }

    private Map<String, Object> write(Path p, String text, String out, String what) throws Exception {
        if (out.equals(text)) throw new ApiError(400, tr("Нет изменений"));
        ServerXml.validate(out, rel(p));
        Map<String, Object> h = history.write(p, "server", Files.exists(p) ? "edit" : "create", what, f -> Files.writeString(f, out));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("history", h);
        r.put("next", List.of(tr("Спауны читаются при старте гейм-сервера — перезапустите его. //reload spawn студия не предлагает: для обычных точек он, судя по коду Mobius, добавит NPC повторно (не проверялось)")));
        return r;
    }

    /** The fixed {@code <npc x y z>} number ord of the file, checked against the id and the coordinates the client saw. */
    private NpcEditor.El findPoint(String text, Map<String, Object> body) {
        int ord = num(body.get("ord"), "ord");
        List<NpcEditor.El> pts = spawnKids(text, c -> c.name.equals("npc") && attrs(text, c).containsKey("x"));
        if (ord < 0 || ord >= pts.size()) throw new ApiError(409, tr("Точка не найдена — обновите карту"));
        NpcEditor.El e = pts.get(ord);
        Map<String, String> a = attrs(text, e);
        if (!String.valueOf(num(body.get("id"), "id")).equals(a.get("id")) || !String.valueOf(num(body.get("x0"), "x0")).equals(a.get("x"))
                || !String.valueOf(num(body.get("y0"), "y0")).equals(a.get("y")))
            throw new ApiError(409, tr("Точка в файле уже другая (файл менялся) — обновите карту"));
        return e;
    }

    /** body: {file, ord, id, x0, y0, x, y, z} → new x, y, z of one fixed spawn point. */
    public synchronized Map<String, Object> movePoint(Map<String, Object> body) throws Exception {
        Path p = spawnFile(String.valueOf(body.get("file")));
        String text = Files.readString(p);
        NpcEditor.El e = findPoint(text, body);
        int x = num(body.get("x"), "x"), y = num(body.get("y"), "y"), z = num(body.get("z"), "z");
        inWorld(x, y, z);
        String open = text.substring(e.start, e.openEnd);
        for (String[] kv : new String[][] {{"x", String.valueOf(x)}, {"y", String.valueOf(y)}, {"z", String.valueOf(z)}}) {
            Matcher m = Pattern.compile("(\\s" + kv[0] + "\\s*=\\s*\")[^\"]*(\")").matcher(open);
            if (m.find()) open = open.substring(0, m.start()) + m.group(1) + kv[1] + m.group(2) + open.substring(m.end());
            else open = open.replaceFirst("(\\s*/?>)$", " " + kv[0] + "=\"" + kv[1] + "\"$1");
        }
        String out = text.substring(0, e.start) + open + text.substring(e.openEnd);
        return write(p, text, out, tr("Спаун: NPC {0} перенесён в {1}, {2}, {3} ({4})", body.get("id"), x, y, z, rel(p)));
    }

    /** body: {file, ord, id, x0, y0} → the point removed; its {@code <spawn>} too when nothing else is left in it. */
    public synchronized Map<String, Object> deletePoint(Map<String, Object> body) throws Exception {
        Path p = spawnFile(String.valueOf(body.get("file")));
        String text = Files.readString(p);
        NpcEditor.El e = findPoint(text, body);
        NpcEditor.El sp = e.parent;
        NpcEditor.El target = sp != null && sp.name.equals("spawn") && sp.kids.size() == 1 ? sp : e;
        int[] r = lineSpan(text, target.start, target.end);
        String out = text.substring(0, r[0]) + text.substring(r[1]);
        return write(p, text, out, tr("Спаун: удалена точка NPC {0} ({1})", body.get("id"), rel(p)));
    }

    /** body: {file, ord, pts0[x,y,…], pts[x,y,…]} → the {@code <node>} list of territory number ord in the file. */
    @SuppressWarnings("unchecked")
    public synchronized Map<String, Object> saveTerritory(Map<String, Object> body) throws Exception {
        Path p = spawnFile(String.valueOf(body.get("file")));
        String text = Files.readString(p);
        int ord = num(body.get("ord"), "ord");
        List<NpcEditor.El> ts = spawnKids(text, c -> c.name.equals("territory") || c.name.equals("banned_territory"));
        if (ord < 0 || ord >= ts.size()) throw new ApiError(409, tr("Территория не найдена — обновите карту"));
        NpcEditor.El t = ts.get(ord);
        List<NpcEditor.El> nodes = t.kids.stream().filter(k -> k.name.equals("node")).toList();
        List<Integer> cur = new ArrayList<>();
        for (NpcEditor.El n : nodes) {
            Map<String, String> a = attrs(text, n);
            cur.add(Integer.parseInt(a.getOrDefault("x", "0").trim()));
            cur.add(Integer.parseInt(a.getOrDefault("y", "0").trim()));
        }
        List<Integer> was = new ArrayList<>();
        for (Object o : body.get("pts0") instanceof List<?> l ? l : List.of()) was.add(num(o, "pts0"));
        if (!was.equals(cur)) throw new ApiError(409, tr("Территория в файле уже другая (файл менялся) — обновите карту"));
        List<?> np = body.get("pts") instanceof List<?> l ? l : List.of();
        if (np.size() % 2 != 0 || np.size() < 6) throw new ApiError(400, tr("Нужно хотя бы 3 вершины"));
        if (np.size() > 400) throw new ApiError(400, tr("Слишком много вершин"));
        if (nodes.isEmpty()) throw new ApiError(409, tr("У территории нет <node> — правьте файл вручную"));
        Map<String, String> ta = attrs(text, t);
        int minZ = Integer.parseInt(ta.getOrDefault("minZ", "0").trim());
        String eol = text.contains("\r\n") ? "\r\n" : "\n";
        int first = nodes.getFirst().start;
        int ls = text.lastIndexOf('\n', first - 1) + 1;
        String ind = text.substring(ls, first).isBlank() ? text.substring(ls, first) : "";
        boolean multiline = !ind.isEmpty();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < np.size(); i += 2) {
            int x = num(np.get(i), "x"), y = num(np.get(i + 1), "y");
            inWorld(x, y, minZ);
            if (multiline) sb.append(ind);
            sb.append("<node x=\"").append(x).append("\" y=\"").append(y).append("\" />");
            if (multiline) sb.append(eol);
        }
        int[] a = multiline ? lineSpan(text, first, nodes.getLast().end) : new int[] {first, nodes.getLast().end};
        String out = text.substring(0, a[0]) + sb + text.substring(a[1]);
        String nm = ta.getOrDefault("name", "");
        return write(p, text, out, tr("Спаун: территория {0} — {1} вершин ({2})", nm.isBlank() ? "#" + (ord + 1) : nm, np.size() / 2, rel(p)));
    }

    /** body: {id, x, y, z, respawn, heading?} → a new fixed point in spawns/l2studio/studio.xml. */
    public synchronized Map<String, Object> addPoint(Map<String, Object> body) throws Exception {
        int id = num(body.get("id"), "id NPC"), x = num(body.get("x"), "x"), y = num(body.get("y"), "y"), z = num(body.get("z"), "z");
        int rsp = num(body.getOrDefault("respawn", 60), tr("Возрождение")), hd = num(body.getOrDefault("heading", 0), "heading");
        inWorld(x, y, z);
        if (rsp < 0) throw new ApiError(400, tr("Возрождение не меньше 0"));
        if (hd < 0 || hd > 65535) throw new ApiError(400, "heading: 0–65535");
        String name = npcs.npcName(id);
        if (name == null) throw new ApiError(400, tr("NPC {0} нет на сервере", id));
        Path p = data.resolve(STUDIO_SPAWNS);
        boolean isNew = SpawnFormat.isNew(data);
        String text = Files.isRegularFile(p) ? Files.readString(p)
                : "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<list " + (isNew ? "" : "enabled=\"true\" ") + "xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" xsi:noNamespaceSchemaLocation=\"../../xsd/spawns.xsd\">\n</list>\n";
        String eol = text.contains("\r\n") ? "\r\n" : "\n";
        String line = "\t\t<npc id=\"" + id + "\" x=\"" + x + "\" y=\"" + y + "\" z=\"" + z + "\" heading=\"" + hd + "\" " + (isNew ? "respawnTime=\"" + SpawnFormat.duration(rsp, null) : "respawnDelay=\"" + rsp) + "\" /> <!-- "
                + name.replace("--", "-") + " -->" + eol;
        NpcEditor.El block = null;
        int root = text.indexOf("<list");
        for (NpcEditor.El s : NpcEditor.tree(text, root, text.length()).kids)
            if (s.name.equals("spawn") && "l2studio".equals(attrs(text, s).get("name")) && !s.self) block = s;
        String out;
        if (block != null) {
            int at = text.lastIndexOf('\n', block.closeStart - 1) + 1;
            if (!text.substring(at, block.closeStart).isBlank()) at = block.closeStart;
            out = text.substring(0, at) + line + text.substring(at);
        } else {
            int close = text.lastIndexOf("</list>");
            int at = text.lastIndexOf('\n', close - 1) + 1;
            if (!text.substring(at, close).isBlank()) at = close;
            out = text.substring(0, at) + "\t<spawn name=\"l2studio\">" + eol + line + "\t</spawn>" + eol + text.substring(at);
        }
        if (!Files.exists(p)) Files.createDirectories(p.getParent());
        return write(p, text, out, tr("Спаун: новая точка NPC {0} ({1}) в {2}, {3}, {4}", id, name, x, y, z));
    }

    private static String attr(String tag, String a) {
        Matcher m = Pattern.compile("\\s" + a + "\\s*=\\s*\"([^\"]*)\"").matcher(tag);
        return m.find() ? m.group(1) : null;
    }
}

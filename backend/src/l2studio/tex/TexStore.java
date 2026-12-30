// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.tex;

import static l2studio.core.I18n.tr;

import acmi.l2.clientmod.io.UnrealPackage;
import acmi.l2.clientmod.l2tool.img.MipMapInfo;
import l2studio.core.Config;
import l2studio.core.Env;
import l2studio.core.History;
import l2studio.http.Json;
import l2studio.http.WebServer.ApiError;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

/**
 * Texture packages of the client: background index (cached on disk), open-package pool,
 * decoding, thumbnails, replace through History.
 */
public final class TexStore {
    public static final List<String> FOLDERS = List.of("SysTextures", "Textures");
    private static final int INDEX_VERSION = 1;
    private static final int POOL_SIZE = 6;

    public record TexInfo(String name, String format, int w, int h, int mips, int export) {
        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", name);
            m.put("format", format);
            m.put("w", w);
            m.put("h", h);
            m.put("mips", mips);
            return m;
        }
    }

    public static final class Pkg {
        final String key;          // "SysTextures/Icon"
        final String folder;
        final String base;
        final Path file;
        volatile long size;
        volatile long mtime;
        volatile List<TexInfo> textures; // null = not indexed yet
        volatile String error;

        Pkg(String folder, String base, Path file) {
            this.key = folder + "/" + base;
            this.folder = folder;
            this.base = base;
            this.file = file;
        }

        Map<String, Object> toMap() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("key", key);
            m.put("folder", folder);
            m.put("name", base);
            m.put("size", size);
            m.put("version", mtime);
            m.put("count", textures == null ? null : textures.size());
            m.put("error", error);
            return m;
        }
    }

    private final Config config;
    private final History history;
    private final Path indexDir;
    private final Path thumbDir;
    private final Map<String, Pkg> pkgs = new ConcurrentHashMap<>();
    private final LinkedHashMap<String, UnrealPackage> pool = new LinkedHashMap<>(16, 0.75f, true);
    private final AtomicInteger indexed = new AtomicInteger();
    private volatile int total;
    private volatile boolean indexing;

    public TexStore(Config config, History history, Path cacheDir) {
        this.config = config;
        this.history = history;
        this.indexDir = cacheDir.resolve("index");
        this.thumbDir = cacheDir.resolve("thumbs");
    }

    // ---------------------------------------------------------------- index

    public synchronized void scan() throws IOException {
        closePool();
        pkgs.clear();
        for (String folder : FOLDERS) {
            Path dir = config.clientDir().resolve(folder);
            if (!Files.isDirectory(dir)) continue;
            try (Stream<Path> s = Files.list(dir)) {
                s.filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".utx"))
                        .forEach(p -> {
                            String n = p.getFileName().toString();
                            Pkg pk = new Pkg(folder, n.substring(0, n.length() - 4), p);
                            pkgs.put(pk.key.toLowerCase(Locale.ROOT), pk);
                        });
            }
        }
        total = pkgs.size();
    }

    /** Index all packages in a background thread (only changed ones are parsed again). */
    public void indexAllAsync() {
        if (indexing) return;
        indexing = true;
        indexed.set(0);
        Thread t = new Thread(() -> {
            try {
                Files.createDirectories(indexDir);
                List<Pkg> list = new ArrayList<>(pkgs.values());
                list.sort(Comparator.comparing(p -> p.key));
                list.parallelStream().forEach(p -> {
                    try {
                        ensureIndexed(p);
                    } catch (Exception ignored) {
                        // error stored on pkg
                    } finally {
                        indexed.incrementAndGet();
                    }
                });
            } catch (IOException e) {
                e.printStackTrace();
            } finally {
                indexing = false;
            }
        }, "tex-index");
        t.setDaemon(true);
        t.start();
    }

    public Map<String, Object> indexStatus() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("running", indexing);
        m.put("done", indexed.get());
        m.put("total", total);
        long tex = 0;
        for (Pkg p : pkgs.values()) if (p.textures != null) tex += p.textures.size();
        m.put("textures", tex);
        return m;
    }

    private Path indexFile(Pkg p) {
        return indexDir.resolve(p.folder + "__" + p.base + ".json");
    }

    private void ensureIndexed(Pkg p) throws IOException {
        synchronized (p) { // background indexer and UI requests may hit the same package
            ensureIndexedLocked(p);
        }
    }

    private void ensureIndexedLocked(Pkg p) throws IOException {
        long size = Files.size(p.file);
        long mtime = Files.getLastModifiedTime(p.file).toMillis();
        if (p.textures != null && p.size == size && p.mtime == mtime) return;
        p.size = size;
        p.mtime = mtime;
        Path f = indexFile(p);
        if (Files.isRegularFile(f)) {
            try {
                Map<String, Object> m = Json.parseObject(Files.readString(f, StandardCharsets.UTF_8));
                if (Integer.valueOf(INDEX_VERSION).equals(m.get("v")) && toLong(m.get("size")) == size
                        && toLong(m.get("mtime")) == mtime) {
                    p.error = (String) m.get("error");
                    p.textures = fromJson(m.get("textures"));
                    return;
                }
            } catch (Exception ignored) {
                // rebuild
            }
        }
        List<TexInfo> list = new ArrayList<>();
        String error = null;
        try (UnrealPackage up = new UnrealPackage(p.file.toFile(), true)) {
            for (UnrealPackage.ExportEntry e : up.getExportTable()) {
                if (!TexCodec.isTexture(e)) continue;
                try {
                    MipMapInfo info = MipMapInfo.getInfo(e);
                    list.add(new TexInfo(e.getObjectFullName(), String.valueOf(info.format), info.width, info.height,
                            info.offsets.length, e.getIndex()));
                } catch (Exception ex) {
                    list.add(new TexInfo(e.getObjectFullName(), "?", 0, 0, 0, e.getIndex()));
                }
            }
        } catch (Exception ex) {
            error = ex.getClass().getSimpleName() + ": " + ex.getMessage();
        }
        p.error = error;
        p.textures = list;
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("v", INDEX_VERSION);
        m.put("size", size);
        m.put("mtime", mtime);
        m.put("error", error);
        List<Object> arr = new ArrayList<>();
        for (TexInfo t : list) arr.add(List.of(t.name, t.format, t.w, t.h, t.mips, t.export));
        m.put("textures", arr);
        Files.createDirectories(indexDir);
        Path tmp = indexFile(p).resolveSibling(indexFile(p).getFileName() + ".tmp");
        Files.writeString(tmp, Json.write(m), StandardCharsets.UTF_8);
        l2studio.core.Fs.replace(tmp, indexFile(p));
    }

    private static long toLong(Object o) {
        return o instanceof Number n ? n.longValue() : -1;
    }

    @SuppressWarnings("unchecked")
    private static List<TexInfo> fromJson(Object o) {
        List<TexInfo> out = new ArrayList<>();
        for (Object x : (List<Object>) o) {
            List<Object> a = (List<Object>) x;
            out.add(new TexInfo((String) a.get(0), (String) a.get(1), ((Number) a.get(2)).intValue(),
                    ((Number) a.get(3)).intValue(), ((Number) a.get(4)).intValue(), ((Number) a.get(5)).intValue()));
        }
        return out;
    }

    // ---------------------------------------------------------------- queries

    public Pkg pkg(String key) {
        Pkg p = pkgs.get(key.toLowerCase(Locale.ROOT));
        if (p == null) throw new ApiError(404, tr("Пакет не найден: {0}", key));
        return p;
    }

    public List<Map<String, Object>> packages() {
        List<Map<String, Object>> out = new ArrayList<>();
        pkgs.values().stream().sorted(Comparator.comparing((Pkg p) -> p.folder).thenComparing(p -> p.base.toLowerCase(Locale.ROOT)))
                .forEach(p -> out.add(p.toMap()));
        return out;
    }

    public Map<String, Object> list(String key) throws IOException {
        Pkg p = pkg(key);
        ensureIndexed(p);
        Map<String, Object> m = p.toMap();
        List<Object> arr = new ArrayList<>();
        for (TexInfo t : p.textures) arr.add(t.toMap());
        m.put("textures", arr);
        return m;
    }

    public List<Map<String, Object>> search(String q, int limit) {
        String[] words = q.toLowerCase(Locale.ROOT).trim().split("\\s+");
        List<Object[]> hits = new ArrayList<>();
        for (Pkg p : pkgs.values()) {
            List<TexInfo> ts = p.textures;
            if (ts == null) continue;
            for (TexInfo t : ts) {
                String n = t.name.toLowerCase(Locale.ROOT);
                boolean all = true;
                for (String w : words) if (!n.contains(w)) { all = false; break; }
                if (!all) continue;
                String last = n.substring(n.lastIndexOf('.') + 1);
                int score = last.equals(words[0]) ? 0 : last.startsWith(words[0]) ? 1 : 2;
                hits.add(new Object[]{score, p, t});
            }
        }
        hits.sort(Comparator.comparingInt((Object[] h) -> (Integer) h[0]).thenComparing(h -> ((TexInfo) h[2]).name));
        List<Map<String, Object>> out = new ArrayList<>();
        for (int i = 0; i < Math.min(limit, hits.size()); i++) {
            Pkg p = (Pkg) hits.get(i)[1];
            Map<String, Object> m = ((TexInfo) hits.get(i)[2]).toMap();
            m.put("pkg", p.key);
            m.put("version", p.mtime);
            out.add(m);
        }
        return out;
    }

    /**
     * Client reference "Package.Name" or "Package.Group.Name" (as written in dat files, e.g. icon.weapon_small_sword_i00)
     * -> texture, or null. Package name match is case-insensitive, as in the engine.
     */
    public Map<String, Object> resolve(String ref) {
        String r = ref.trim();
        if (r.startsWith("[") && r.endsWith("]")) r = r.substring(1, r.length() - 1);
        int dot = r.indexOf('.');
        if (dot <= 0 || dot == r.length() - 1) return null;
        String pkgName = r.substring(0, dot);
        String rest = r.substring(dot + 1);
        String last = rest.substring(rest.lastIndexOf('.') + 1);
        for (Pkg p : pkgs.values()) {
            if (!p.base.equalsIgnoreCase(pkgName)) continue;
            List<TexInfo> ts = p.textures;
            if (ts == null) continue;
            TexInfo best = null;
            for (TexInfo t : ts) {
                if (t.name.equalsIgnoreCase(rest)) {
                    best = t;
                    break;
                }
                String tl = t.name.substring(t.name.lastIndexOf('.') + 1);
                if (best == null && tl.equalsIgnoreCase(last)) best = t;
            }
            if (best != null) {
                Map<String, Object> m = best.toMap();
                m.put("pkg", p.key);
                m.put("version", p.mtime);
                return m;
            }
        }
        return null;
    }

    /** Lower-case keys "package.name" (last segment) and full names of every indexed texture; null while indexing. */
    public java.util.Set<String> refKeys() {
        java.util.Set<String> keys = new java.util.HashSet<>(200_000);
        for (Pkg p : pkgs.values()) {
            List<TexInfo> ts = p.textures;
            if (ts == null) {
                if (p.error == null) return null;
                continue;
            }
            String base = p.base.toLowerCase(Locale.ROOT);
            for (TexInfo t : ts) {
                String n = t.name.toLowerCase(Locale.ROOT);
                keys.add(n);
                keys.add(base + "." + n.substring(n.lastIndexOf('.') + 1));
            }
        }
        return keys;
    }

    public int searchCount(String q) {
        String[] words = q.toLowerCase(Locale.ROOT).trim().split("\\s+");
        int c = 0;
        for (Pkg p : pkgs.values()) {
            List<TexInfo> ts = p.textures;
            if (ts == null) continue;
            outer:
            for (TexInfo t : ts) {
                String n = t.name.toLowerCase(Locale.ROOT);
                for (String w : words) if (!n.contains(w)) continue outer;
                c++;
            }
        }
        return c;
    }

    private TexInfo find(Pkg p, String name) throws IOException {
        ensureIndexed(p);
        for (TexInfo t : p.textures) if (t.name.equalsIgnoreCase(name)) return t;
        throw new ApiError(404, tr("Текстура не найдена: {0}", name));
    }

    // ---------------------------------------------------------------- package pool

    private UnrealPackage open(Pkg p) {
        synchronized (pool) {
            String k = p.key + "@" + p.mtime;
            UnrealPackage up = pool.get(k);
            if (up == null) {
                up = new UnrealPackage(p.file.toFile(), true);
                pool.put(k, up);
                while (pool.size() > POOL_SIZE) {
                    String eldest = pool.keySet().iterator().next();
                    closeQuietly(pool.remove(eldest));
                }
            }
            return up;
        }
    }

    private void evict(Pkg p) {
        synchronized (pool) {
            pool.entrySet().removeIf(e -> {
                if (e.getKey().startsWith(p.key + "@")) {
                    closeQuietly(e.getValue());
                    return true;
                }
                return false;
            });
        }
    }

    private void closePool() {
        synchronized (pool) {
            pool.values().forEach(TexStore::closeQuietly);
            pool.clear();
        }
    }

    private static void closeQuietly(UnrealPackage up) {
        try {
            if (up != null) up.close();
        } catch (Exception ignored) {
        }
    }

    // ---------------------------------------------------------------- images

    public BufferedImage[] decode(String key, String name) throws IOException {
        Pkg p = pkg(key);
        TexInfo t = find(p, name);
        UnrealPackage up = open(p);
        synchronized (up) {
            UnrealPackage.ExportEntry e = up.getExportTable().get(t.export);
            MipMapInfo info = MipMapInfo.getInfo(e);
            if (!TexCodec.canDecode(info.format))
                throw new ApiError(415, tr("Формат {0} пока не показывается", info.format));
            return TexCodec.decode(e, info);
        }
    }

    /** Raw bytes of mip 0 as stored (e.g. G16 heights, little-endian), with the package stamp for caching. */
    public record RawMip(byte[] data, int w, int h, String format, String stamp) {
    }

    /** Base names of the packages in a folder ("Textures" → T_22_22, …). */
    public List<String> packageBases(String folder) {
        List<String> out = new ArrayList<>();
        for (Pkg p : pkgs.values()) if (p.folder.equalsIgnoreCase(folder)) out.add(p.base);
        return out;
    }

    public RawMip rawMip(String key, String name) throws IOException {
        Pkg p = pkg(key);
        TexInfo t = find(p, name);
        UnrealPackage up = open(p);
        synchronized (up) {
            UnrealPackage.ExportEntry e = up.getExportTable().get(t.export);
            MipMapInfo info = MipMapInfo.getInfo(e);
            byte[] raw = e.getObjectRawData();
            int off = info.offsets[0], len = info.sizes[0];
            if (off < 0 || off + len > raw.length) throw new IOException(tr("{0}: повреждённые данные текстуры", name));
            return new RawMip(java.util.Arrays.copyOfRange(raw, off, off + len), info.width, info.height, String.valueOf(info.format), p.size + "_" + p.mtime);
        }
    }

    public byte[] image(String key, String name, int mip, TexCodec.Mode mode) throws IOException {
        BufferedImage[] mips = decode(key, name);
        BufferedImage img = mips[Math.max(0, Math.min(mip, mips.length - 1))];
        return TexCodec.png(mode == TexCodec.Mode.RGBA ? img : TexCodec.applyMode(img, mode));
    }

    public byte[] thumb(String key, String name) throws IOException {
        Pkg p = pkg(key);
        ensureIndexed(p);
        Path dir = thumbDir.resolve(p.folder + "__" + p.base + "__" + p.mtime);
        Path f = dir.resolve(Integer.toHexString(name.toLowerCase(Locale.ROOT).hashCode()) + "_"
                + name.replaceAll("[^A-Za-z0-9_.-]", "_") + ".png");
        if (Files.isRegularFile(f)) return Files.readAllBytes(f);
        BufferedImage[] mips = decode(key, name);
        BufferedImage best = mips[0];
        for (BufferedImage m : mips) if (m.getWidth() >= 96 || m.getHeight() >= 96) best = m; // smallest mip still ≥96
        byte[] png = TexCodec.png(TexCodec.fit(best, 96));
        Files.createDirectories(dir);
        Files.write(f, png);
        return png;
    }

    // ---------------------------------------------------------------- replace

    public Map<String, Object> replace(String key, String name, byte[] imageBytes) throws Exception {
        if (Env.clientRunning())
            throw new ApiError(409, tr("Клиент L2 запущен. Закройте игру — иначе файл может испортиться."));
        Pkg p = pkg(key);
        TexInfo t = find(p, name);
        BufferedImage src = ImageIO.read(new ByteArrayInputStream(imageBytes));
        if (src == null) throw new ApiError(400, tr("Не удалось прочитать картинку (нужен PNG/JPG/BMP)"));

        MipMapInfo info;
        UnrealPackage up = open(p);
        synchronized (up) {
            info = MipMapInfo.getInfo(up.getExportTable().get(t.export));
        }
        if (!TexCodec.canEncode(info.format))
            throw new ApiError(415, tr("Замена для формата {0} пока не поддерживается", info.format));
        final byte[][] mips;
        try {
            mips = TexCodec.buildMips(src, info);
        } catch (IOException e) {
            throw new ApiError(422, e.getMessage());
        }

        evict(p);
        Map<String, Object> entry;
        synchronized (this) {
            entry = history.write(p.file, "textures", "replace", p.key + " · " + name, file -> {
                try (UnrealPackage w = new UnrealPackage(file.toFile(), false)) {
                    UnrealPackage.ExportEntry e = w.getExportTable().get(info.exportIndex);
                    byte[] buffer = e.getObjectRawData();
                    for (int i = 0; i < mips.length; i++)
                        System.arraycopy(mips[i], 0, buffer, info.offsets[i], info.sizes[i]);
                    e.setObjectRawData(buffer);
                }
            });
        }
        afterWrite(p);
        Map<String, Object> m = new LinkedHashMap<>(entry);
        m.put("version", p.mtime);
        m.put("scaled", src.getWidth() != info.width || src.getHeight() != info.height);
        return m;
    }

    /** Called after any write to a package file (replace or undo). */
    public void afterWrite(Pkg p) throws IOException {
        evict(p);
        p.textures = null;
        ensureIndexed(p);
    }

    /** Close pooled handles of a package file before someone else writes it. */
    public void release(Path file) {
        for (Pkg p : pkgs.values()) if (p.file.equals(file)) evict(p);
    }

    /** History undo hook: find package by file path and refresh it. */
    public void fileChanged(Path file) throws IOException {
        for (Pkg p : pkgs.values()) if (p.file.equals(file)) afterWrite(p);
    }

    public boolean isClientFile(Path file) {
        return file.normalize().startsWith(config.clientDir().normalize());
    }
}

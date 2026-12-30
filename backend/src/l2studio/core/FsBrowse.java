// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.core;

import static l2studio.core.I18n.tr;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Read-only folder listing for the path picker in Settings (the studio is reachable from this PC only). */
public final class FsBrowse {
    private FsBrowse() {
    }

    private static final int MAX = 2000;

    /**
     * Lists a folder: subfolders, and files whose extension is in exts (e.g. "exe,ini,txt"; empty = no files).
     * An empty path lists the drives plus a few handy places.
     */
    public static Map<String, Object> list(String path, String exts, Path home) {
        Map<String, Object> m = new LinkedHashMap<>();
        List<String> want = new ArrayList<>();
        for (String e : exts.split(",")) if (!e.isBlank()) want.add("." + e.trim().toLowerCase(Locale.ROOT).replaceFirst("^\\.", ""));
        if (path == null || path.isBlank()) {
            List<Map<String, Object>> places = new ArrayList<>();
            for (Path r : FileSystems.getDefault().getRootDirectories()) {
                if (Files.isDirectory(r)) places.add(entry(r.toString(), r.toString()));
            }
            places.add(entry(tr("Папка студии"), home.toString()));
            String uh = System.getProperty("user.home");
            if (uh != null) {
                places.add(entry(tr("Загрузки"), Path.of(uh, "Downloads").toString()));
                places.add(entry(tr("Рабочий стол"), Path.of(uh, "Desktop").toString()));
            }
            m.put("path", "");
            m.put("parent", null);
            m.put("places", places);
            m.put("dirs", List.of());
            m.put("files", List.of());
            return m;
        }
        Path p = Path.of(path.trim()).toAbsolutePath().normalize();
        if (Files.isRegularFile(p)) p = p.getParent();
        while (p != null && !Files.isDirectory(p)) p = p.getParent();
        if (p == null) return list("", exts, home);
        List<String> dirs = new ArrayList<>();
        List<String> files = new ArrayList<>();
        boolean cut = false;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(p)) {
            for (Path c : ds) {
                if (dirs.size() + files.size() >= MAX) {
                    cut = true;
                    break;
                }
                String n = c.getFileName().toString();
                if (Files.isDirectory(c)) {
                    if (!n.startsWith("$")) dirs.add(n);
                } else if (!want.isEmpty()) {
                    String l = n.toLowerCase(Locale.ROOT);
                    if (want.stream().anyMatch(l::endsWith)) files.add(n);
                }
            }
        } catch (IOException e) {
            m.put("error", tr("Нет доступа к папке"));
        }
        dirs.sort(String.CASE_INSENSITIVE_ORDER);
        files.sort(String.CASE_INSENSITIVE_ORDER);
        m.put("path", p.toString());
        m.put("parent", p.getParent() == null ? "" : p.getParent().toString());
        m.put("dirs", dirs);
        m.put("files", files);
        m.put("cut", cut);
        return m;
    }

    private static Map<String, Object> entry(String name, String path) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("name", name);
        e.put("path", path);
        return e;
    }
}

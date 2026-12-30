// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.Config;
import l2studio.core.History;
import l2studio.http.WebServer.ApiError;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** Server *.ini settings: list with "changed from default" counts, key/value view with comments, safe value edits. */
public final class ConfigStudio {
    private static final Pattern KV = Pattern.compile("^(\\s*)([A-Za-z0-9_.]+)(\\s*=\\s*)(.*?)\\s*$");

    private final Config config;
    private final History history;

    public ConfigStudio(Config config, History history) {
        this.config = config;
        this.history = history;
    }

    private Path server() {
        return config.serverDir();
    }

    private Path root(String side) {
        return server().resolve(side).resolve("config");
    }

    private static boolean hidden(Path p) {
        return p.getFileName().toString().equalsIgnoreCase("Database.ini");
    }

    private Path resolve(String rel) {
        String r = rel.replace('\\', '/');
        int i = r.indexOf('/');
        if (i < 0 || r.contains("..") || !r.toLowerCase().endsWith(".ini")) throw new ApiError(400, tr("Плохой путь"));
        String side = r.substring(0, i);
        if (!side.equals("game") && !side.equals("login")) throw new ApiError(400, tr("Плохой путь"));
        Path base = root(side).normalize();
        Path p = base.resolve(r.substring(i + 1)).normalize();
        if (!p.startsWith(base) || hidden(p)) throw new ApiError(400, tr("Этот файл недоступен"));
        if (!Files.isRegularFile(p)) throw new ApiError(404, tr("Нет файла {0}", rel));
        return p;
    }

    private Path defaultOf(String rel) {
        String r = rel.replace('\\', '/');
        int i = r.indexOf('/');
        Path dist = config.mobiusDistDir();
        if (dist == null) return null;
        Path base = dist.resolve(r.startsWith("login/") ? "login" : "game").resolve("config");
        return base.resolve(r.substring(i + 1));
    }

    private static String decode(byte[] b, String rel) {
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(b)).toString();
        } catch (CharacterCodingException e) {
            throw new ApiError(422, tr("{0}: файл не в UTF-8 — студия его не открывает", rel));
        }
    }

    /** key -> value (last wins), in file order. */
    private static Map<String, String> values(String text) {
        Map<String, String> m = new LinkedHashMap<>();
        for (String line : text.split("\\R", -1)) {
            if (line.trim().startsWith("#")) continue;
            Matcher k = KV.matcher(line);
            if (k.matches()) m.put(k.group(2), k.group(4));
        }
        return m;
    }

    private Map<String, String> defaults(String rel) throws IOException {
        Path d = defaultOf(rel);
        if (d == null || !Files.isRegularFile(d)) return null;
        return values(new String(Files.readAllBytes(d), StandardCharsets.UTF_8));
    }

    public Map<String, Object> list() throws Exception {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String side : new String[] {"game", "login"}) {
            Path base = root(side);
            if (!Files.isDirectory(base)) continue;
            try (Stream<Path> w = Files.walk(base)) {
                for (Path p : (Iterable<Path>) w.filter(Files::isRegularFile).filter(x -> x.getFileName().toString().toLowerCase().endsWith(".ini")).sorted()::iterator) {
                    if (hidden(p)) continue;
                    String rel = side + "/" + base.relativize(p).toString().replace('\\', '/');
                    Map<String, String> cur = values(new String(Files.readAllBytes(p), StandardCharsets.UTF_8));
                    Map<String, String> def = defaults(rel);
                    int changed = 0;
                    if (def != null) for (Map.Entry<String, String> e : cur.entrySet()) if (!e.getValue().equals(def.get(e.getKey()))) changed++;
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("path", rel);
                    m.put("keys", cur.size());
                    m.put("changed", changed);
                    m.put("hasDefault", def != null);
                    out.add(m);
                }
            }
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("files", out);
        return r;
    }

    public Map<String, Object> read(String rel) throws Exception {
        Path p = resolve(rel);
        byte[] bytes = Files.readAllBytes(p);
        String text = decode(bytes, rel);
        Map<String, String> def = defaults(rel);
        List<Map<String, Object>> entries = new ArrayList<>();
        List<String> comment = new ArrayList<>();
        String[] lines = text.split("\\R", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String t = line.trim();
            if (t.startsWith("#")) {
                comment.add(t.replaceFirst("^#+\\s?", ""));
                continue;
            }
            Matcher k = KV.matcher(line);
            if (k.matches()) {
                Map<String, Object> e = new LinkedHashMap<>();
                e.put("key", k.group(2));
                e.put("value", k.group(4));
                e.put("default", def == null ? null : def.get(k.group(2)));
                e.put("comment", String.join("\n", comment));
                e.put("line", i + 1);
                entries.add(e);
            }
            comment.clear();
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("path", rel);
        r.put("hash", HtmlStudio.sha(bytes));
        r.put("hasDefault", def != null);
        r.put("entries", entries);
        return r;
    }

    /** Replaces the values of existing keys only; everything else in the file stays byte-identical. */
    public synchronized Map<String, Object> set(String rel, Map<String, Object> changes, String hash) throws Exception {
        Path p = resolve(rel);
        byte[] cur = Files.readAllBytes(p);
        if (hash != null && !hash.isEmpty() && !hash.equals(HtmlStudio.sha(cur)))
            throw new ApiError(409, tr("Файл изменён снаружи после того, как вы его открыли. Откройте его заново."));
        String old = decode(cur, rel);
        Map<String, String> want = new LinkedHashMap<>();
        for (Map.Entry<String, Object> e : changes.entrySet()) {
            String v = String.valueOf(e.getValue());
            if (v.contains("\n") || v.contains("\r")) throw new ApiError(400, tr("Значение не может содержать перевод строки: {0}", e.getKey()));
            want.put(e.getKey(), v.trim());
        }
        String[] lines = old.split("(?<=\\n)", -1);
        int done = 0;
        StringBuilder sb = new StringBuilder();
        for (String raw : lines) {
            String eol = raw.endsWith("\r\n") ? "\r\n" : raw.endsWith("\n") ? "\n" : "";
            String line = raw.substring(0, raw.length() - eol.length());
            Matcher k = KV.matcher(line);
            if (!line.trim().startsWith("#") && k.matches() && want.containsKey(k.group(2))) {
                String nv = want.get(k.group(2));
                if (!nv.equals(k.group(4))) done++;
                line = k.group(1) + k.group(2) + k.group(3) + nv;
            }
            sb.append(line).append(eol);
        }
        for (String k : want.keySet()) {
            if (!values(old).containsKey(k)) throw new ApiError(400, tr("В файле нет параметра {0} — студия меняет только существующие", k));
        }
        if (done == 0) throw new ApiError(400, tr("Нет изменений"));
        final byte[] out = sb.toString().getBytes(StandardCharsets.UTF_8);
        Map<String, Object> e = history.write(p, "server", "edit", "Config " + rel, f -> Files.write(f, out));
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("history", e);
        r.put("hash", HtmlStudio.sha(out));
        r.put("changed", done);
        r.put("next", List.of(tr("Применится при перезапуске гейма; часть значений — «Применить в игре» → Конфиги (как //reload config)")));
        return r;
    }
}

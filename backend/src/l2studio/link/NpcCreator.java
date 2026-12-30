// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.History;
import l2studio.http.WebServer.ApiError;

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

/**
 * «create NPC based on another». The copy borrows the client model through displayId and shows its own name and
 * title from the server (usingServerSideName / usingServerSideTitle), so no client edits are needed. Things bound to the
 * NPC id are carried over on request: html pages (html/**&#47;SRC*.htm), shop / multisell allow-lists ({@code <npc>SRC</npc>}),
 * the teleport table (teleporters/**&#47;SRC.xml). Scripts bound to the id cannot be copied — they are listed as warnings.
 * Preview first (plan of files), then apply: one history entry per file, new files are deleted on undo.
 */
public final class NpcCreator {
    static final String CUSTOM_FILE = "stats/npcs/custom/studio-npcs.xml";
    private final NpcIndex npcs;
    private final History history;

    public NpcCreator(NpcIndex npcs, History history) {
        this.npcs = npcs;
        this.history = history;
    }

    private record Change(String action, Path file, String rel, String text) {
    }

    private static String eol(String t) {
        return t.contains("\r\n") ? "\r\n" : "\n";
    }

    private static List<Path> walk(Path dir, String... exts) throws Exception {
        if (!Files.isDirectory(dir)) return List.of();
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(Files::isRegularFile).filter(p -> {
                String n = p.getFileName().toString().toLowerCase();
                for (String e : exts) if (n.endsWith(e)) return true;
                return false;
            }).sorted().toList();
        }
    }

    /** Sets an attribute in an opening tag; a new one goes right after the first present of {@code after} (else after id). */
    static String setAttr(String open, String name, String value, String... after) {
        Matcher m = Pattern.compile("(\\s" + Pattern.quote(name) + "\\s*=\\s*\")[^\"]*(\")").matcher(open);
        if (m.find()) return open.substring(0, m.start()) + m.group(1) + ServerXml.esc(value) + m.group(2) + open.substring(m.end());
        for (String a : after) {
            Matcher x = Pattern.compile("\\s" + Pattern.quote(a) + "\\s*=\\s*\"[^\"]*\"").matcher(open);
            if (x.find()) return open.substring(0, x.end()) + " " + name + "=\"" + ServerXml.esc(value) + "\"" + open.substring(x.end());
        }
        Matcher id = Pattern.compile("\\sid\\s*=\\s*\"\\d+\"").matcher(open);
        if (!id.find()) throw new ApiError(500, tr("У NPC нет id в открывающем теге"));
        return open.substring(0, id.end()) + " " + name + "=\"" + ServerXml.esc(value) + "\"" + open.substring(id.end());
    }

    public synchronized Map<String, Object> copy(int srcId, Map<String, Object> body) throws Exception {
        String nid = String.valueOf(body.getOrDefault("newId", "")).trim();
        if (!nid.matches("\\d{1,7}") || Integer.parseInt(nid) < 1) throw new ApiError(400, tr("Новый id: целое от 1 до 9999999"));
        int newId = Integer.parseInt(nid);
        if (newId == srcId) throw new ApiError(400, tr("Новый id совпадает с исходным"));
        if (npcs.fileOf(newId) != null) throw new ApiError(400, tr("NPC {0} уже есть на сервере ({1})", newId, npcs.fileOf(newId)));
        String name = String.valueOf(body.getOrDefault("name", "")).trim();
        if (name.isEmpty() || name.length() > 60 || name.contains("\n")) throw new ApiError(400, tr("Имя: от 1 до 60 символов, одной строкой"));
        String title = body.get("title") == null ? null : String.valueOf(body.get("title")).trim();
        if (title != null && (title.length() > 60 || title.contains("\n"))) throw new ApiError(400, tr("Титул: до 60 символов, одной строкой"));
        boolean doHtml = !Boolean.FALSE.equals(body.get("html"));
        boolean doLists = !Boolean.FALSE.equals(body.get("lists"));
        boolean doTele = !Boolean.FALSE.equals(body.get("teleports"));
        boolean apply = Boolean.TRUE.equals(body.get("apply"));

        String srcRel = npcs.fileOf(srcId);
        if (srcRel == null) throw new ApiError(404, tr("NPC {0} нет на сервере", srcId));
        Path data = npcs.dataPath();
        String srcText = Files.readString(data.resolve(srcRel), StandardCharsets.UTF_8);
        Matcher sm = Pattern.compile("<npc\\s+id=\"" + srcId + "\"[\\s>/]").matcher(srcText);
        if (!sm.find()) throw new ApiError(404, tr("{0}: нет <npc id=\"{1}\">", srcRel, srcId));
        NpcEditor.El root = NpcEditor.tree(srcText, sm.start(), srcText.length());
        String block = srcText.substring(root.start, root.end);
        String open = block.substring(0, root.openEnd - root.start);
        String open2 = open.replaceFirst("(\\sid\\s*=\\s*\")\\d+(\")", "$1" + newId + "$2");
        if (!Pattern.compile("\\sdisplayId\\s*=").matcher(open2).find()) open2 = setAttr(open2, "displayId", String.valueOf(srcId));
        open2 = setAttr(open2, "name", name, "level", "displayId");
        open2 = setAttr(open2, "usingServerSideName", "true", "name");
        if (title != null && !title.isEmpty()) {
            open2 = setAttr(open2, "title", title, "usingServerSideName", "name");
            open2 = setAttr(open2, "usingServerSideTitle", "true", "title");
        } else if (title != null) {
            open2 = open2.replaceFirst("\\stitle\\s*=\\s*\"[^\"]*\"", "").replaceFirst("\\susingServerSideTitle\\s*=\\s*\"[^\"]*\"", "");
        }
        String copy = open2 + block.substring(open.length());
        int ls = srcText.lastIndexOf('\n', root.start - 1) + 1;
        String indent = srcText.substring(ls, root.start).isBlank() ? srcText.substring(ls, root.start) : "\t";

        List<Change> plan = new ArrayList<>();
        List<String> warnings = new ArrayList<>();

        // 1. the NPC itself
        Path cf = data.resolve(CUSTOM_FILE);
        String cur = Files.exists(cf) ? Files.readString(cf, StandardCharsets.UTF_8)
                : "<?xml version=\"1.0\" encoding=\"UTF-8\"?>" + eol(srcText)
                + "<list xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" xsi:noNamespaceSchemaLocation=\"../../../xsd/npcs.xsd\">" + eol(srcText)
                + "</list>" + eol(srcText);
        int close = cur.lastIndexOf("</list>");
        if (close < 0) throw new ApiError(500, tr("{0}: нет </list>", CUSTOM_FILE));
        int at = cur.lastIndexOf('\n', close - 1) + 1;
        if (!cur.substring(at, close).isBlank()) at = close;
        String e = eol(cur);
        String npcOut = cur.substring(0, at) + indent + "<!-- " + tr("studio: копия NPC {0} ({1})", srcId, srcRel) + " -->" + e
                + indent + copy.replace("\r\n", "\n").replace("\n", e) + e + cur.substring(at);
        ServerXml.validate(npcOut, CUSTOM_FILE);
        plan.add(new Change(Files.exists(cf) ? tr("дописать NPC") : tr("создать файл с NPC"), cf, CUSTOM_FILE, npcOut));

        // 2. html pages named by the NPC id
        if (doHtml) {
            Pattern pg = Pattern.compile("^" + srcId + "(-[^.]*)?\\.html?$", Pattern.CASE_INSENSITIVE);
            for (Path p : walk(data.resolve("html"), ".htm", ".html")) {
                String fn = p.getFileName().toString();
                if (!pg.matcher(fn).matches()) continue;
                Path to = p.resolveSibling(newId + fn.substring(String.valueOf(srcId).length()));
                String rel = data.relativize(to).toString().replace('\\', '/');
                if (Files.exists(to)) {
                    warnings.add(tr("Страница {0} уже есть — не трогаю", rel));
                    continue;
                }
                plan.add(new Change(tr("скопировать страницу"), to, rel, Files.readString(p, StandardCharsets.UTF_8)));
            }
        }

        // 3. shop / multisell allow-lists
        if (doLists) {
            Pattern np = Pattern.compile("(?m)^([ \\t]*)<npc>\\s*" + srcId + "\\s*</npc>[^\\r\\n]*(\\r?\\n)");
            List<Path> lists = new ArrayList<>(walk(data.resolve("buylists"), ".xml"));
            lists.addAll(walk(data.resolve("multisell"), ".xml"));
            for (Path p : lists) {
                String t = Files.readString(p, StandardCharsets.UTF_8);
                Matcher m = np.matcher(t);
                if (!m.find()) continue;
                if (t.matches("(?s).*<npc>\\s*" + newId + "\\s*</npc>.*")) continue;
                String line = m.group(1) + "<npc>" + newId + "</npc> <!-- " + name.replace("--", "-") + " -->" + m.group(2);
                String out = t.substring(0, m.end()) + line + t.substring(m.end());
                String rel = data.relativize(p).toString().replace('\\', '/');
                ServerXml.validate(out, rel);
                plan.add(new Change(tr("разрешить магазин"), p, rel, out));
            }
        }

        // 4. teleport table
        if (doTele) {
            for (Path p : walk(data.resolve("teleporters"), ".xml")) {
                if (!p.getFileName().toString().equals(srcId + ".xml")) continue;
                Path to = p.resolveSibling(newId + ".xml");
                String rel = data.relativize(to).toString().replace('\\', '/');
                if (Files.exists(to)) {
                    warnings.add(tr("Таблица телепортов {0} уже есть — не трогаю", rel));
                    continue;
                }
                String t = Files.readString(p, StandardCharsets.UTF_8)
                        .replaceFirst("<npc\\s+id=\"" + srcId + "\"", "<npc id=\"" + newId + "\"");
                ServerXml.validate(t, rel);
                plan.add(new Change(tr("скопировать таблицу телепортов"), to, rel, t));
            }
        }

        // 5. scripts bound to the source id (cannot be copied)
        Pattern tok = Pattern.compile("(?<![\\w.])" + srcId + "(?![\\w.])");
        List<String> scripts = new ArrayList<>();
        for (Path p : walk(data.resolve("scripts"), ".java")) {
            if (tok.matcher(Files.readString(p, StandardCharsets.UTF_8)).find()) scripts.add(data.relativize(p).toString().replace('\\', '/'));
        }
        if (!scripts.isEmpty())
            warnings.add(tr("Id {0} упоминается в скриптах ({1}): {2}{3} — поведение из скриптов (диалоги квестов, AI, события) копия не получит", srcId, scripts.size(), String.join(", ", scripts.subList(0, Math.min(6, scripts.size()))), scripts.size() > 6 ? " …" : ""));

        List<Map<String, Object>> planOut = new ArrayList<>();
        for (Change c : plan) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("action", c.action);
            m.put("file", c.rel);
            planOut.add(m);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("id", newId);
        r.put("plan", planOut);
        r.put("warnings", warnings);
        r.put("applied", apply);
        if (!apply) return r;

        List<Object> hist = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        for (Change c : plan) {
            try {
                Files.createDirectories(c.file.getParent());
                hist.add(history.write(c.file, "server", "create", tr("NPC {0} «{1}» (копия {2}): {3} {4}", newId, name, srcId, c.action, c.rel),
                        f -> Files.writeString(f, c.text, StandardCharsets.UTF_8)));
            } catch (Exception ex) {
                errors.add(c.rel + ": " + ex.getMessage());
                if (c.rel.equals(CUSTOM_FILE)) break; // without the NPC the rest makes no sense
            }
        }
        r.put("history", hist);
        r.put("errors", errors);
        List<String> next = new ArrayList<>();
        if (!customOn(data)) next.add(tr("ВНИМАНИЕ: в config/General.ini CustomNpcData не True — сервер не прочитает stats/npcs/custom"));
        next.add(tr("Сервер: «Применить в игре» → NPC (как //reload npc)"));
        next.add(tr("Поставить в мир: //spawn {0} в игре (временно) или запись в data/spawns", newId));
        r.put("next", next);
        return r;
    }

    private static boolean customOn(Path data) {
        try {
            Matcher m = Pattern.compile("(?m)^\\s*CustomNpcData\\s*=\\s*(\\S+)")
                    .matcher(Files.readString(data.getParent().resolve("config").resolve("General.ini"), StandardCharsets.UTF_8));
            return m.find() && m.group(1).equalsIgnoreCase("true");
        } catch (Exception e) {
            return false;
        }
    }

    /** Lowest free server NPC id ≥ from. */
    public Map<String, Object> freeId(int from) throws Exception {
        java.util.Set<Integer> used = new java.util.HashSet<>();
        for (Map<String, Object> n : npcs.serverNpcs()) used.add((Integer) n.get("id"));
        int id = Math.max(1, from);
        while (used.contains(id)) id++;
        return Map.of("id", id);
    }
}

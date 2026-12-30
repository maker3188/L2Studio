// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.core.Env;
import l2studio.core.History;
import l2studio.dat.DatStore;
import l2studio.http.WebServer.ApiError;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes an item to both sides. Every file change goes through {@link History} (backup + undo).
 * Multi-file operations are all-or-nothing: if a later write fails, earlier ones are undone.
 */
public final class ItemEditor {

    public static final String CUSTOM_FILE = "stats/items/custom/l2studio.xml";

    private final ItemIndex index;
    private final DatStore dat;
    private final History history;

    public ItemEditor(ItemIndex index, DatStore dat, History history) {
        this.index = index;
        this.dat = dat;
        this.history = history;
    }

    private void clientFree(String... files) {
        if (Env.clientRunning()) throw new ApiError(409, tr("Клиент L2 запущен — закройте его, файлы клиента заняты игрой"));
        for (String f : files)
            if (f != null && dat.isDirty(f))
                throw new ApiError(409, tr("В {0} есть несохранённый черновик (раздел «Данные»). Запишите или сбросьте его, чтобы правки не смешались", f));
    }

    static String str(String v) {
        if (v.indexOf('\t') >= 0 || v.indexOf('\n') >= 0 || v.indexOf('\r') >= 0) throw new ApiError(400, tr("Табуляция и перенос строки недопустимы: {0}", v));
        return "[" + v + "]";
    }

    /** Save a DAT draft; on failure drop the draft so nothing half-done stays behind. */
    private Map<String, Object> saveDat(String file, List<Object> ops) throws Exception {
        try {
            dat.edit(file, ops);
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> h = (List<Map<String, Object>>) dat.save(file).get("history");
            return h.get(h.size() - 1);
        } catch (Exception e) {
            if (dat.isDirty(file)) dat.discard(file);
            throw e;
        }
    }

    private void rollback(List<Map<String, Object>> done) {
        for (int i = done.size() - 1; i >= 0; i--) {
            Map<String, Object> e = done.get(i);
            try {
                Map<String, Object> u = history.undo(((Number) e.get("id")).longValue(), f -> true, f -> { });
                dat.fileChanged(Path.of((String) u.get("file")));
            } catch (Exception ex) {
                System.out.println("rollback failed for " + e.get("file") + ": " + ex);
            }
        }
    }

    private static Map<String, Object> op(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    // ---------------------------------------------------------------- update

    /**
     * body: { server: { name?, sets?: {k: v|null}, stats?: {k: v|null} }, client: { name?, add?, desc? } }
     */
    @SuppressWarnings("unchecked")
    public synchronized Map<String, Object> update(int id, Map<String, Object> body) throws Exception {
        ItemIndex.Entry e = index.entry(id);
        if (e == null) throw new ApiError(404, tr("Нет предмета {0}", id));
        Map<String, Object> srvCh = body.get("server") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
        Map<String, Object> cliCh = body.get("client") instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();

        // ---- prepare the server text (nothing written yet)
        Path srvFile = null;
        String newText = null;
        List<String> what = new ArrayList<>();
        if (!srvCh.isEmpty()) {
            if (e.srv == null) throw new ApiError(409, tr("Предмета {0} нет на сервере", id));
            srvFile = index.dataDirPath().resolve(e.srv.file);
            String text = Files.readString(srvFile, StandardCharsets.UTF_8);
            String eol = ServerXml.nl(text);
            int[] b = ServerXml.itemBlock(text, id);
            String block = text.substring(b[0], b[1]);
            if (srvCh.get("name") instanceof String n && !n.equals(e.srv.name)) {
                block = ServerXml.setAttr(block, "name", n);
                what.add("name");
            }
            if (srvCh.get("sets") instanceof Map<?, ?> sets) {
                for (Map.Entry<?, ?> s : sets.entrySet()) {
                    String k = String.valueOf(s.getKey());
                    if (!k.matches("[A-Za-z_][\\w]*")) throw new ApiError(400, tr("Имя set недопустимо: {0}", k));
                    String v = s.getValue() == null ? null : String.valueOf(s.getValue());
                    block = ServerXml.setSet(block, k, v, eol);
                    what.add(k);
                }
            }
            if (srvCh.get("stats") instanceof Map<?, ?> stats) {
                for (Map.Entry<?, ?> s : stats.entrySet()) {
                    String k = String.valueOf(s.getKey());
                    if (!k.matches("[A-Za-z_][\\w]*")) throw new ApiError(400, tr("Имя stat недопустимо: {0}", k));
                    String v = s.getValue() == null ? null : String.valueOf(s.getValue());
                    if (v != null && !v.matches("-?\\d+(\\.\\d+)?"))
                        throw new ApiError(400, tr("stat {0}: ожидается число", k));
                    block = ServerXml.setStat(block, k, v, eol);
                    what.add(k);
                }
            }
            newText = text.substring(0, b[0]) + block + text.substring(b[1]);
            if (newText.equals(text)) newText = null;
            else ServerXml.validate(newText, e.srv.file);
        }

        // ---- client ops
        List<Object> ops = new ArrayList<>();
        for (String[] f : new String[][]{{"name", "name"}, {"add", "additionalname"}, {"desc", "description"}}) {
            if (cliCh.get(f[0]) instanceof String v) ops.add(op("op", "set", "row", e.nameRow, "field", f[1], "value", str(v)));
        }
        if (!ops.isEmpty() && e.nameRow < 0) throw new ApiError(409, tr("Предмета {0} нет в itemname-e.dat — сначала создайте его в клиенте", id));
        if (!ops.isEmpty()) clientFree(ItemIndex.NAMES);
        if (newText == null && ops.isEmpty()) throw new ApiError(400, tr("Нет изменений"));

        List<Map<String, Object>> done = new ArrayList<>();
        try {
            if (!ops.isEmpty()) done.add(saveDat(ItemIndex.NAMES, ops));
            if (newText != null) {
                final String t = newText;
                done.add(history.write(srvFile, "server", "edit", tr("Предмет {0}: {1} ({2})", id, String.join(", ", what), e.srv.file),
                        f -> Files.writeString(f, t, StandardCharsets.UTF_8)));
            }
        } catch (Exception ex) {
            rollback(done);
            throw ex;
        }
        return result(id, done, newText != null, !ops.isEmpty());
    }

    private static Map<String, Object> result(int id, List<Map<String, Object>> done, boolean server, boolean client) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("history", done);
        List<String> next = new ArrayList<>();
        if (server) next.add(tr("Сервер: в игре GM-командой //reload item (или перезапуск гейм-сервера)"));
        if (client) next.add(tr("Клиент: перезапустите игру, чтобы увидеть новые названия и иконки"));
        m.put("next", next);
        return m;
    }

    // ---------------------------------------------------------------- create

    /** Position after the last record whose id is below newId (keeps sorted files sorted). */
    private int insertPos(String file, String idField, int newId) throws Exception {
        DatStore.Projection p = dat.project(file, idField);
        int pos = 0;
        for (int r = 0; r < p.rows().size(); r++) {
            Integer v = ItemIndex.num(p.rows().get(r)[0]);
            if (v != null && v < newId) pos = r + 1;
        }
        return pos;
    }

    public synchronized Map<String, Object> create(Map<String, Object> body) throws Exception {
        int src = body.get("source") instanceof Integer i ? i : -1;
        int newId = body.get("id") instanceof Integer i ? i : -1;
        String name = body.get("name") instanceof String s ? s.trim() : "";
        if (newId <= 0) throw new ApiError(400, tr("Новый id: положительное число"));
        if (name.isEmpty()) throw new ApiError(400, tr("Укажите название нового предмета"));
        ItemIndex.Entry e = index.entry(src);
        if (e == null) throw new ApiError(404, tr("Нет предмета-образца {0}", src));
        if (e.srv == null || e.nameRow < 0 || e.grpFile == null)
            throw new ApiError(422, tr("Образец должен быть и на сервере, и в клиенте (itemname + графика)"));
        if (index.entry(newId) != null) throw new ApiError(409, tr("id {0} уже занят (на сервере или в клиенте)", newId));
        clientFree(ItemIndex.NAMES, e.grpFile);

        // server block: copy of the effective definition with the new id and name
        Path srcFile = index.dataDirPath().resolve(e.srv.file);
        String srcText = Files.readString(srcFile, StandardCharsets.UTF_8);
        String eol = ServerXml.nl(srcText);
        int[] b = ServerXml.itemBlock(srcText, src);
        String block = ServerXml.setAttr(ServerXml.withId(srcText.substring(b[0], b[1]), newId), "name", name);
        if (!block.endsWith("\n")) block += eol;
        Path custom = index.dataDirPath().resolve(CUSTOM_FILE);
        String old = Files.isRegularFile(custom) ? Files.readString(custom, StandardCharsets.UTF_8) : null;
        String newCustom = ServerXml.appendItem(old, block, eol);
        ServerXml.validate(newCustom, CUSTOM_FILE);

        // client ops
        int np = insertPos(ItemIndex.NAMES, "id", newId);
        List<Object> nameOps = new ArrayList<>(List.of(
                op("op", "copy", "row", e.nameRow, "to", np),
                op("op", "set", "row", np, "field", "id", "value", String.valueOf(newId)),
                op("op", "set", "row", np, "field", "name", "value", str(name))));
        if (body.get("add") instanceof String a) nameOps.add(op("op", "set", "row", np, "field", "additionalname", "value", str(a)));
        if (body.get("desc") instanceof String d) nameOps.add(op("op", "set", "row", np, "field", "description", "value", str(d)));
        int gp = insertPos(e.grpFile, "object_id", newId);
        List<Object> grpOps = List.of(
                op("op", "copy", "row", e.grpRow, "to", gp),
                op("op", "set", "row", gp, "field", "object_id", "value", String.valueOf(newId)));

        List<Map<String, Object>> done = new ArrayList<>();
        try {
            done.add(saveDat(ItemIndex.NAMES, nameOps));
            done.add(saveDat(e.grpFile, grpOps));
            if (old == null) {
                Files.createDirectories(custom.getParent());
                // an empty but valid <list>: History backs it up, and undo restores a file the server can still load
                Files.writeString(custom, ServerXml.appendItem(null, "", eol), StandardCharsets.UTF_8);
            }
            final String t = newCustom;
            done.add(history.write(custom, "server", "create", tr("Новый предмет {0} «{1}» на основе {2}", newId, name, src),
                    f -> Files.writeString(f, t, StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            rollback(done);
            throw ex;
        }
        return result(newId, done, true, true);
    }
}

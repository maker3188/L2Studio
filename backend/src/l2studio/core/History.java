// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.core;

import static l2studio.core.I18n.tr;

import l2studio.http.Json;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Change journal (data/history.jsonl) + file backups (data/backups/).
 * Every write goes through {@link #write}: backup first, then the change, then a journal line.
 * Undo restores the backup and backs up the current state too, so undo is itself undoable.
 */
public final class History {
    /** Bumped on every write and undo: indexes skip their (slow) file-stamp walk while it is unchanged. */
    public static volatile long version;


    public interface FileChange {
        void apply(Path file) throws Exception;
    }

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

    private final Path journal;
    private final Path backups;
    private final List<Map<String, Object>> entries = new ArrayList<>();
    private final AtomicLong seq = new AtomicLong();

    public History(Path dataDir) {
        this.journal = dataDir.resolve("history.jsonl");
        this.backups = dataDir.resolve("backups");
    }

    /** The project's data folder (journal, backups and the studio's own small files live here). */
    public Path dir() {
        return journal.toAbsolutePath().getParent();
    }

    public synchronized void load() throws IOException {
        Files.createDirectories(backups);
        entries.clear();
        if (Files.isRegularFile(journal)) {
            for (String line : Files.readAllLines(journal, StandardCharsets.UTF_8)) {
                if (line.isBlank()) continue;
                Map<String, Object> e = Json.parseObject(line);
                entries.add(e);
                if (e.get("id") instanceof Number n) seq.set(Math.max(seq.get(), n.longValue()));
            }
        }
    }

    /** Backup → apply → journal. If apply fails, the file is restored from the backup. */
    public synchronized Map<String, Object> write(Path file, String module, String action, String target,
                                                  FileChange change) throws Exception {
        version++;
        try {
            return write0(file, module, action, target, change);
        } finally {
            version++;
        }
    }

    private Map<String, Object> write0(Path file, String module, String action, String target,
                                       FileChange change) throws Exception {
        boolean existed = Files.exists(file);
        Path backup = existed ? backup(file) : absentMarker(file);
        try {
            change.apply(file);
        } catch (Exception e) {
            if (existed) restoreInPlace(backup, file);
            else Files.deleteIfExists(file);
            Files.deleteIfExists(backup);
            throw e;
        }
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("id", seq.incrementAndGet());
        e.put("time", LocalDateTime.now().withNano(0).toString());
        e.put("module", module);
        e.put("action", action);
        e.put("target", target);
        e.put("file", file.toString());
        e.put("backup", backup.toString());
        e.put("undone", false);
        if (!existed) e.put("created", true);
        append(e);
        return e;
    }

    /**
     * Overwrite the file's content in place (truncate + write) instead of delete/replace:
     * Windows refuses to replace a file that another handle (e.g. a reader) still has open.
     */
    public static void restoreInPlace(Path from, Path to) throws IOException {
        byte[] data = Files.readAllBytes(from);
        Files.write(to, data, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
    }

    /** A new file has no previous content: an empty marker stands in for the backup; undo deletes the file. */
    private Path absentMarker(Path file) throws IOException {
        Files.createDirectories(backups);
        Path b = backups.resolve(file.getFileName() + "." + LocalDateTime.now().format(STAMP) + ".absent");
        Files.writeString(b, "");
        return b;
    }

    private Path backup(Path file) throws IOException {
        Files.createDirectories(backups);
        Path b = backups.resolve(file.getFileName() + "." + LocalDateTime.now().format(STAMP));
        Files.copy(file, b, StandardCopyOption.COPY_ATTRIBUTES);
        return b;
    }

    private void append(Map<String, Object> e) throws IOException {
        entries.add(e);
        Files.writeString(journal, Json.write(e) + "\n", StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private void rewrite() throws IOException {
        StringBuilder sb = new StringBuilder();
        for (Map<String, Object> e : entries) sb.append(Json.write(e)).append('\n');
        Path tmp = journal.resolveSibling("history.jsonl.tmp");
        Files.writeString(tmp, sb.toString(), StandardCharsets.UTF_8);
        Fs.replace(tmp, journal);
    }

    public synchronized List<Map<String, Object>> list() {
        List<Map<String, Object>> out = new ArrayList<>(entries);
        java.util.Collections.reverse(out);
        return out;
    }

    public synchronized long activeCount() {
        return entries.stream().filter(e -> !Boolean.TRUE.equals(e.get("undone")) && !"undo".equals(e.get("action"))).count();
    }

    /** Restores the file to the state before entry {@code id}. Later changes of the same file are lost (warned in UI). */
    public synchronized Map<String, Object> undo(long id, java.util.function.Predicate<Path> canWrite,
                                                 java.util.function.Consumer<Path> release) throws Exception {
        version++;
        try {
            return undo0(id, canWrite, release);
        } finally {
            version++;
        }
    }

    private Map<String, Object> undo0(long id, java.util.function.Predicate<Path> canWrite,
                                      java.util.function.Consumer<Path> release) throws Exception {
        Map<String, Object> target = null;
        for (Map<String, Object> e : entries)
            if (e.get("id") instanceof Number n && n.longValue() == id) target = e;
        if (target == null) throw new IllegalArgumentException(tr("Нет записи {0}", id));
        if (Boolean.TRUE.equals(target.get("undone"))) throw new IllegalStateException(tr("Уже отменено"));
        if ("undo".equals(target.get("action"))) throw new IllegalStateException(tr("Это запись отмены — откатите исходную правку заново"));
        Path file = Path.of((String) target.get("file"));
        Path backup = Path.of((String) target.get("backup"));
        if (!Files.isRegularFile(backup)) throw new IllegalStateException(tr("Бэкап не найден: {0}", backup));
        if (!canWrite.test(file)) throw new IllegalStateException(tr("Файл сейчас нельзя менять (клиент запущен?)"));
        release.accept(file); // let the owning module close open handles first
        final boolean created = Boolean.TRUE.equals(target.get("created"));
        Map<String, Object> undoEntry = write(file, (String) target.get("module"), "undo",
                tr("Отмена #{0}: {1}", id, target.get("target")),
                f -> {
                    if (created) Files.deleteIfExists(f);
                    else restoreInPlace(backup, f);
                });
        // mark this and all later active changes of the same file as undone: the file is back before them
        for (Map<String, Object> e : entries) {
            if (e == undoEntry) continue;
            if (e.get("id") instanceof Number n && n.longValue() >= id && file.toString().equals(e.get("file"))
                    && !"undo".equals(e.get("action"))) {
                e.put("undone", true);
            }
        }
        rewrite();
        return undoEntry;
    }
}

// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.dat;

import static l2studio.core.I18n.tr;

import l2studio.core.Config;
import l2studio.http.Json;
import l2studio.http.WebServer.ApiError;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Runs the GPL-3.0 dat-bridge as a separate process (cwd = L2ClientDat dist).
 * The studio never links the engine: only command line + files + one JSON line on stdout.
 */
final class DatBridge {
    private static final long TIMEOUT_MIN = 10;

    private final Config config;
    private final Path bridgeJar;
    private final Path logFile;
    /** Structures the studio has learned for this client: they go before the engine's own. */
    final Path structures;

    DatBridge(Config config, Path home, Path logFile, Path structures) {
        this.config = config;
        this.structures = structures;
        this.bridgeJar = home.resolve("dat-bridge").resolve("dat-bridge.jar");
        this.logFile = logFile;
    }

    private volatile Process current; // the long one with progress: the only one that can be stopped

    void stop() {
        Process p = current;
        if (p != null) p.destroy();
    }

    String problem() {
        String p = config.datProblem();
        if (p != null) return tr("Движок DAT: {0}", p);
        if (!Files.isRegularFile(bridgeJar)) return tr("Нет {0} — соберите build.ps1", bridgeJar);
        return null;
    }

    Map<String, Object> run(String... args) throws IOException, InterruptedException {
        return run(true, null, args);
    }

    /** {@code learned} = with the learned structures; {@code progress} gets every line but the last one while the bridge works. */
    Map<String, Object> run(boolean learned, java.util.function.Consumer<String> progress, String... args) throws IOException, InterruptedException {
        String p = problem();
        if (p != null) throw new ApiError(503, p);
        Path engine = config.datEngineDir();
        Path java = Path.of(System.getProperty("java.home"), "bin", "java.exe");
        List<String> cmd = new ArrayList<>(List.of(java.toString(), "-Djava.awt.headless=true"));
        if (learned) cmd.add("-Dl2studio.structures=" + structures);
        cmd.addAll(List.of("-cp", bridgeJar + ";" + engine.resolve("libs").resolve("L2ClientDat.jar"),
                "l2studio.datbridge.Bridge"));
        cmd.addAll(List.of(args));
        Files.createDirectories(logFile.getParent());
        Process pr = new ProcessBuilder(cmd).directory(engine.toFile())
                .redirectError(ProcessBuilder.Redirect.appendTo(logFile.toFile()))
                .start();
        pr.getOutputStream().close();
        if (progress != null) current = pr;
        StringBuilder out = new StringBuilder();
        try (var r = new java.io.BufferedReader(new java.io.InputStreamReader(pr.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                if (progress != null) progress.accept(line);
                out.append(line).append('\n');
            }
        } finally {
            if (progress != null) current = null;
        }
        if (!pr.waitFor(TIMEOUT_MIN, TimeUnit.MINUTES)) {
            pr.destroyForcibly();
            throw new ApiError(504, tr("dat-bridge не ответил за {0} мин", TIMEOUT_MIN));
        }
        String text = out.toString().trim();
        String last = text.contains("\n") ? text.substring(text.lastIndexOf('\n') + 1) : text;
        Map<String, Object> m;
        try {
            m = Json.parseObject(last);
        } catch (RuntimeException e) {
            throw new ApiError(500, tr("dat-bridge: непонятный ответ (код {0}), см. {1}", pr.exitValue(), logFile));
        }
        if (!Boolean.TRUE.equals(m.get("ok"))) {
            throw new ApiError(422, friendly(String.valueOf(m.get("error"))));
        }
        return m;
    }

    private static final java.util.regex.Pattern NODE_ERR = java.util.regex.Pattern.compile(
            "Node value is null\\.\\s*-node: (\\w+)\\[[^\\]]*\\]\\[[^\\]]*\\]\\[(\\w+)\\]\\s*param: (.*)", java.util.regex.Pattern.DOTALL);

    /** Engine messages -> something a person can act on; the raw text stays in the log. */
    static String friendly(String err) {
        java.util.regex.Matcher m = NODE_ERR.matcher(err);
        if (m.find()) {
            return tr("Поле {0} (тип {1}): значение «{2}» не подходит. Файл НЕ изменён", m.group(1), m.group(2), m.group(3).trim());
        }
        if (err.contains("To much data") || err.contains("does not fit") || err.contains("BufferUnderflow"))
            return tr("Структура выбранной хроники не подходит к этому файлу. Откройте раздел «Изучение клиента»: студия попробует разобраться сама");
        return err;
    }
}

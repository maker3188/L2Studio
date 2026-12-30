// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.core;

import static l2studio.core.I18n.tr;

import l2studio.http.WebServer.ApiError;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Switching a project restarts the service (it is simpler and safer than swapping a dozen indexes in place).
 * The new process is started first and waits for the old one to let go of the port; then the old one exits.
 * The open window notices the new pid and reloads itself.
 */
public final class Relaunch {
    private Relaunch() {
    }

    /** The command that starts this very studio again (null when it was not started from studio.jar). */
    static List<String> command(int oldPort) {
        Path java = Path.of(System.getProperty("java.home"), "bin", "javaw.exe");
        if (!Files.isRegularFile(java)) java = Path.of(System.getProperty("java.home"), "bin", "java.exe");
        Path jar;
        try {
            jar = Path.of(Relaunch.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toAbsolutePath();
        } catch (Exception e) {
            return null;
        }
        if (!Files.isRegularFile(jar) || !Files.isRegularFile(java)) return null;
        List<String> c = new ArrayList<>();
        c.add(java.toString());
        String home = System.getProperty("l2studio.home");
        if (home != null && !home.isBlank()) c.add("-Dl2studio.home=" + home);
        c.add("-jar");
        c.add(jar.toString());
        c.add("--log");
        c.add("--relaunch=" + oldPort);
        return c;
    }

    /** Starts the new process now and ends this one a moment later (after the HTTP answer is out). */
    public static void soon(int oldPort) {
        List<String> cmd = command(oldPort);
        if (cmd == null) throw new ApiError(409, tr("Студия запущена не из studio.jar — перезапустите её вручную"));
        try {
            new ProcessBuilder(cmd)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
        } catch (IOException e) {
            throw new ApiError(500, tr("Не удалось перезапустить студию: {0}", e.getMessage()));
        }
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(600);
            } catch (InterruptedException ignored) {
                // exit anyway
            }
            System.exit(0);
        }, "relaunch-exit");
        t.setDaemon(true);
        t.start();
    }
}

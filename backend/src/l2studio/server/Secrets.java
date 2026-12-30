// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.server;

import static l2studio.core.I18n.tr;

import l2studio.core.Config;
import l2studio.http.WebServer.ApiError;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads DB credentials from the server's own files. Values stay in memory, never logged or sent to the UI. */
public final class Secrets {
    private final Config config;

    public Secrets(Config config) {
        this.config = config;
    }

    /** "root password: …" from the optional secrets file of the settings; null when no file is set. */
    private String rootFromFile() throws IOException {
        Path f = config.secretsFile();
        if (f == null) return null;
        if (!Files.isRegularFile(f)) throw new ApiError(500, tr("Файл с паролем root из настроек не найден"));
        for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
            if (line.toLowerCase().contains("root password")) {
                int i = line.indexOf(':');
                if (i >= 0) return line.substring(i + 1).trim();
            }
        }
        throw new ApiError(500, tr("В файле с паролем root нет строки «root password: …»"));
    }

    /** Account for admin work (create/drop the sandbox database, shutdown): root from the secrets file, else the server's own account. */
    public String adminUser() throws IOException {
        return rootFromFile() != null ? "root" : user();
    }

    public String adminPassword() throws IOException {
        String r = rootFromFile();
        return r != null ? r : password();
    }

    private Path dbIni() {
        return config.serverDir().resolve("game").resolve("config").resolve("Database.ini");
    }

    private String ini(String key) throws IOException {
        Path p = dbIni();
        if (!Files.isRegularFile(p)) throw new ApiError(500, tr("Нет Database.ini сервера"));
        for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
            String t = line.trim();
            if (t.startsWith(key) && t.substring(key.length()).trim().startsWith("=")) {
                return t.substring(t.indexOf('=') + 1).trim();
            }
        }
        throw new ApiError(500, tr("В Database.ini нет {0}", key));
    }

    public String user() throws IOException {
        return ini("Login");
    }

    public String password() throws IOException {
        return ini("Password");
    }

    public String database() throws IOException {
        Matcher m = Pattern.compile("jdbc:mysql://[^/]+/([A-Za-z0-9_]+)").matcher(ini("URL"));
        if (!m.find()) throw new ApiError(500, tr("Не разобрать имя базы из Database.ini"));
        return m.group(1);
    }
}

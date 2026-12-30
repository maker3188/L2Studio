// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.core;

import static l2studio.core.I18n.tr;

import l2studio.http.WebServer.ApiError;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The "add project" dialog: finds servers and clients on the disks, says what each one is (read-only), and starts a project
 * from the pair the user chose. Nothing is written until the project is created.
 */
public final class ProjectWizard {
    private ProjectWizard() {
    }

    /** PC-level settings a new project starts with: they are the same for every project on this computer. */
    private static final List<String> INHERITED = List.of("mariadbDir", "myIni", "datEngineDir", "secretsFile", "mobiusDistDir", "serverJava");

    /** Servers and clients found on the disks, each with what the studio recognised and which projects already use it. */
    public static Map<String, Object> scan(Config config, Projects projects) {
        List<Object> servers = new ArrayList<>();
        for (String p : config.candidates("serverDir")) servers.add(inspect(config, projects, "server", p));
        List<Object> clients = new ArrayList<>();
        for (String p : config.candidates("clientDir")) clients.add(inspect(config, projects, "client", p));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("servers", servers);
        m.put("clients", clients);
        return m;
    }

    /** One folder: is it a usable server / client, what is it, who uses it. Never throws for a bad folder: says why instead. */
    public static Map<String, Object> inspect(Config config, Projects projects, String kind, String path) {
        boolean server = kind.equals("server");
        if (!server && !kind.equals("client")) throw new ApiError(400, tr("Неизвестный вид папки: {0}", kind));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("path", path);
        Path p;
        try {
            p = Path.of(path == null ? "" : path.trim()).toAbsolutePath().normalize();
        } catch (RuntimeException e) {
            m.put("problem", tr("Неверный путь"));
            return m;
        }
        m.put("path", p.toString());
        m.put("name", p.getFileName() == null ? p.toString() : p.getFileName().toString());
        String problem = server ? Config.serverProblemOf(p.toString()) : Config.clientProblemOf(p.toString());
        m.put("problem", problem);
        if (problem == null) {
            Path none = config.home().resolve("no-" + (server ? "client" : "server"));
            Map<String, Object> b = server ? BuildInfo.detect(p, none) : BuildInfo.detect(none, p);
            if (server) {
                m.put("what", b.get("server"));
                m.put("chronicle", b.get("serverChronicle"));
                m.put("supported", b.get("serverSupported"));
            } else {
                m.put("what", b.get("client"));
                m.put("chronicle", "");
                // a client is recognised by its l2.exe; which chronicle it is can only be told from the server it serves
                m.put("supported", Files.isRegularFile(p.resolve("system").resolve("l2.exe")));
            }
        }
        List<String> usedBy = new ArrayList<>();
        String key = server ? "serverDir" : "clientDir";
        @SuppressWarnings("unchecked") List<Object> list = (List<Object>) projects.describe().get("projects");
        for (Object o : list) {
            Map<?, ?> e = (Map<?, ?>) o;
            String other = String.valueOf(e.get(key));
            if (other.isBlank()) continue;
            try {
                if (Path.of(other).toAbsolutePath().normalize().toString().equalsIgnoreCase(p.toString())) usedBy.add(String.valueOf(e.get("name")));
            } catch (RuntimeException ignored) {
                // unreadable path of another project
            }
        }
        m.put("usedBy", usedBy);
        return m;
    }

    /**
     * The settings a new project starts with: the chosen folders, the computer-level settings of the open project
     * (database engine, DAT engine …) and nothing else. Throws 400 with a reason when a chosen folder does not fit.
     */
    public static Map<String, String> initial(Config current, String serverDir, String clientDir) {
        Map<String, String> m = new LinkedHashMap<>();
        String s = serverDir == null ? "" : serverDir.trim();
        String c = clientDir == null ? "" : clientDir.trim();
        if (!s.isEmpty()) {
            String pr = Config.serverProblemOf(s);
            if (pr != null) throw new ApiError(400, tr("Сервер: {0}", pr));
            m.put("serverDir", Path.of(s).toAbsolutePath().normalize().toString());
        }
        if (!c.isEmpty()) {
            String pr = Config.clientProblemOf(c);
            if (pr != null) throw new ApiError(400, tr("Клиент: {0}", pr));
            m.put("clientDir", Path.of(c).toAbsolutePath().normalize().toString());
        }
        Map<String, Object> cur = current.toMap();
        for (String k : INHERITED) if (cur.get(k) instanceof String v && !v.isBlank()) m.put(k, v);
        return m;
    }

    /** A readable project name from the chosen server folder, made unique among the existing projects. */
    public static String suggestName(Projects projects, String serverDir, String clientDir) {
        String base = "";
        for (String d : new String[] {serverDir, clientDir}) {
            if (d == null || d.isBlank()) continue;
            Path f = Path.of(d.trim()).getFileName();
            if (f != null) {
                base = f.toString();
                break;
            }
        }
        if (base.isBlank()) base = tr("Новый проект");
        String name = base;
        for (int k = 2; taken(projects, name); k++) name = base + " " + k;
        return name;
    }

    private static boolean taken(Projects projects, String name) {
        for (Projects.Project p : projects.all()) if (p.name().toLowerCase(Locale.ROOT).equals(name.toLowerCase(Locale.ROOT))) return true;
        return false;
    }

    /** Throws when a folder of the new project would sit inside the studio (or the studio inside it). Used before creating. */
    public static void requireSeparate(Config current, Map<String, String> initial) {
        Path h = current.home().toAbsolutePath().normalize();
        for (String k : List.of("serverDir", "clientDir")) {
            String v = initial.get(k);
            if (v == null) continue;
            Path n = Path.of(v).toAbsolutePath().normalize();
            if (n.startsWith(h) || h.startsWith(n)) {
                throw new ApiError(400, tr("{0} и студия лежат одна внутри другой ({1}). Студия, сервер и клиент должны быть в разных папках", k.equals("serverDir") ? tr("Сервер") : tr("Клиент"), n));
            }
        }
    }
}

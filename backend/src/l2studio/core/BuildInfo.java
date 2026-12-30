// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.core;

import static l2studio.core.I18n.tr;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Recognises which server build and which client the studio is pointed at. Every L2J Mobius chronicle is recognised;
 * how far the studio was checked with it is said separately and honestly.
 */
public final class BuildInfo {
    private BuildInfo() {
    }

    /** Chronicles whose server and client were both tried with the studio, and those whose server only was. */
    private static final List<String> FULL = List.of("CT_2.6_HighFive");
    private static final List<String> SERVER_ONLY = List.of("CT_0_Interlude");

    public static Map<String, Object> detect(Path server, Path client) {
        Map<String, Object> m = new LinkedHashMap<>();
        // ---- server
        String family = "";
        Path jar = server.resolve("libs").resolve("GameServer.jar");
        if (Files.isRegularFile(jar)) {
            try (JarFile jf = new JarFile(jar.toFile())) {
                String main = jf.getManifest() == null ? "" : String.valueOf(jf.getManifest().getMainAttributes().getValue("Main-Class"));
                if (main.startsWith("org.l2jmobius")) family = "L2J Mobius";
                else if (main.startsWith("com.l2jserver")) family = "L2J Server";
                else if (main.startsWith("net.sf.l2j")) family = "aCis / L2J";
                else if (main.startsWith("l2.") || main.startsWith("ru.")) family = tr("L2 (другая сборка)");
                else if (!main.isEmpty() && !main.equals("null")) family = "L2J (" + main + ")";
            } catch (Exception ignored) {
                // unknown jar
            }
        }
        List<Integer> revs = Chronicles.protocols(server);
        Chronicles.Chronicle known = Chronicles.of(server);
        String chronicle = known != null ? known.title() : revs.isEmpty() ? "" : tr("неизвестная (протокол {0})", revs.get(0));
        m.put("server", family.isEmpty() ? (Files.isRegularFile(jar) ? tr("Неизвестная сборка") : "") : family);
        m.put("serverChronicle", chronicle);
        m.put("protocols", revs);
        m.put("chronicleId", known == null ? "" : known.id());
        boolean mobius = family.equals("L2J Mobius") && known != null;
        boolean full = mobius && FULL.contains(known.id());
        boolean serverSupported = full || (mobius && SERVER_ONLY.contains(known.id()));
        m.put("serverSupported", serverSupported);
        // ---- client
        Path sys = client.resolve("system");
        boolean exe = Files.isRegularFile(sys.resolve("l2.exe"));
        int dats = 0;
        try (var s = Files.list(sys)) {
            dats = (int) s.filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".dat")).count();
        } catch (Exception ignored) {
            // no system folder
        }
        m.put("client", exe ? tr("Клиент Lineage II (l2.exe, {0} .dat)", dats) : (Files.isDirectory(sys) ? tr("Папка system без l2.exe") : ""));
        // the client's own protocol lives inside its binaries; the studio assumes the chronicle of the server it serves
        m.put("clientChronicle", exe ? (chronicle.isEmpty() ? tr("не определена") : tr("{0} (по серверу)", chronicle)) : "");
        m.put("clientSupported", exe && full);
        String note;
        if (full) note = tr("Проверено: L2J Mobius {0}, сервер и клиент", chronicle);
        else if (serverSupported) note = tr("Проверено: сервер L2J Mobius {0}. Файлы клиента студия изучит сама в разделе «Изучение клиента»", chronicle);
        else if (mobius) note = tr("Сборка L2J Mobius {0} узнана, но на ней студию не проверяли: перед первой записью сделайте копию", chronicle);
        else if (family.isEmpty()) note = tr("Сборка сервера не распознана");
        else note = tr("Не проверялось: {0}{1}. Чтение данных может работать, запись — на свой риск, сначала бэкап", family, chronicle.isEmpty() ? "" : " " + chronicle);
        m.put("note", note);
        return m;
    }
}

// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.link;

import static l2studio.core.I18n.tr;

import l2studio.http.WebServer.ApiError;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The two dialects of data/spawns/*.xml. L2J Mobius changed the files on 12.12.2026:
 * <ul>
 * <li>before: {@code <list enabled>}, {@code <spawn zone>}, {@code <territory>} directly in the block, {@code respawnDelay="45"} (seconds);
 * raid bosses in the table raidboss_spawnlist;</li>
 * <li>after: {@code <territories><territory/></territories>}, {@code respawnTime="45sec"} (sec, min, hour, day), {@code spawnByDefault};
 * raid bosses in the same files with {@code dbSave="true"}, their timers in the table npc_respawns.</li>
 * </ul>
 * The studio works with seconds and the old names (respawnDelay, respawnRandom); this class translates at the file border.
 */
final class SpawnFormat {
    private static final Pattern NEW = Pattern.compile("\\srespawnTime\\s*=|<territories[\\s>]|\\sdbSave\\s*=");
    private static final Pattern OLD = Pattern.compile("\\srespawnDelay\\s*=|<list[^>]*\\senabled\\s*=|<spawn[^>]*\\szones?\\s*=");
    private static final Pattern DURATION = Pattern.compile("(\\d{1,9})\\s*([A-Za-z]*)");
    private static final Map<Path, Boolean> KNOWN = new ConcurrentHashMap<>();

    private SpawnFormat() {
    }

    /** true / false when the text itself tells the dialect, null when nothing in it does. */
    static Boolean ofText(String text) {
        if (NEW.matcher(text).find()) return true;
        if (OLD.matcher(text).find()) return false;
        return null;
    }

    /** Dialect of the whole datapack ({@code data} = game/data): the first file that tells. Remembered only once it is known. */
    static boolean isNew(Path data) {
        Path key = data.toAbsolutePath().normalize();
        Boolean k = KNOWN.get(key);
        if (k != null) return k;
        Path dir = data.resolve("spawns");
        if (!Files.isDirectory(dir)) return false;
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : (Iterable<Path>) s.filter(f -> f.toString().toLowerCase(Locale.ROOT).endsWith(".xml") && Files.isRegularFile(f)).sorted()::iterator) {
                Boolean b = ofText(Files.readString(p));
                if (b == null) continue;
                KNOWN.put(key, b);
                return b;
            }
        } catch (IOException | RuntimeException e) {
            return false;
        }
        return false;
    }

    static boolean isNew(Path data, String text) {
        Boolean b = ofText(text);
        return b != null ? b : isNew(data);
    }

    /** "45sec" → 45, "12hour" → 43200, "60" → 60; -1 when it is not a duration. */
    static long seconds(String v) {
        if (v == null) return -1;
        Matcher m = DURATION.matcher(v.trim());
        if (!m.matches()) return -1;
        long mul = switch (m.group(2).toLowerCase(Locale.ROOT)) {
            case "", "sec", "secs" -> 1;
            case "min", "mins" -> 60;
            case "hour", "hours" -> 3600;
            case "day", "days" -> 86_400;
            case "week", "weeks" -> 604_800;
            case "month", "months" -> 2_592_000;
            case "year", "years" -> 31_536_000;
            default -> -1;
        };
        return mul < 0 ? -1 : Long.parseLong(m.group(1)) * mul;
    }

    /** Seconds as the server reads them; the unit of the old value is kept when the number stays whole. */
    static String duration(long sec, String was) {
        String unit = was == null ? "" : was.trim().replaceFirst("^\\d+\\s*", "").toLowerCase(Locale.ROOT);
        long mul = seconds("1" + unit);
        return sec > 0 && mul > 1 && sec % mul == 0 ? sec / mul + unit : sec + "sec";
    }

    /** Attributes of an {@code <npc>} with respawnDelay / respawnRandom in plain seconds, whatever the dialect. */
    static Map<String, String> read(Map<String, String> attrs) {
        if (!attrs.containsKey("respawnTime") && !attrs.containsKey("respawnRandom")) return attrs;
        Map<String, String> m = new LinkedHashMap<>(attrs);
        String t = m.remove("respawnTime");
        if (t != null) m.put("respawnDelay", plain(t));
        if (m.containsKey("respawnRandom")) m.put("respawnRandom", plain(m.get("respawnRandom")));
        return m;
    }

    private static String plain(String v) {
        long s = seconds(v);
        return s < 0 ? v : String.valueOf(s);
    }

    /** The reverse of {@link #read}: field changes in seconds → attributes of the file. {@code was} = the current attributes. */
    static Map<String, String> write(boolean isNew, Map<String, String> set, Map<String, String> was) {
        if (!isNew) return set;
        Map<String, String> m = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : set.entrySet()) {
            String k = e.getKey().equals("respawnDelay") ? "respawnTime" : e.getKey(), v = e.getValue();
            if (v != null && (k.equals("respawnTime") || k.equals("respawnRandom"))) {
                long s = seconds(v);
                if (s < 0) throw new ApiError(400, tr("{0}: ожидается целое число", e.getKey()));
                if (s == 0 && k.equals("respawnTime") && "true".equalsIgnoreCase(was.get("dbSave")))
                    throw new ApiError(400, tr("Респаун босса должен быть больше 0: иначе сервер его не поставит"));
                v = duration(s, was.get(k));
            }
            m.put(k, v);
        }
        return m;
    }
}

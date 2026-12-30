// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.core;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The chronicles the L2J Mobius team keeps builds for. One line says how a server of that chronicle is recognised,
 * where its sources live and which set of .dat structures its client is read with.
 */
public final class Chronicles {
    private Chronicles() {
    }

    /**
     * id     — folder of the build in the L2J_Mobius repository without the "L2J_Mobius_" prefix
     * title  — what the studio shows
     * readme — text in the first line of the build's readme.txt (every build has its own)
     * dat    — name of the structure set in the DAT engine; empty = the engine has none, the client is learned
     */
    public record Chronicle(String id, String title, String readme, String dat, List<Integer> protocols) {
        public String folder() {
            return "L2J_Mobius_" + id;
        }
    }

    private static final List<Chronicle> ALL = List.of(
            c("C1_HarbingersOfWar", "C1 Harbingers of War", "harbringers of war", "", 419),
            c("C4_ScionsOfDestiny", "C4 Scions of Destiny", "chronicle 4", "C4 Scions of Destiny", 660),
            c("C5_OathOfBlood", "C5 Oath of Blood", "chronicle 5", "", 709),
            c("CT_0_Interlude", "Interlude", "interlude", "CT0 Interlude", 746),
            c("CT_2.4_Epilogue", "Gracia Epilogue", "gracia epilogue", "CT2.4 Epilogue", 152),
            c("CT_2.6_HighFive", "High Five", "high five", "CT2.6 HighFive", 267, 268, 271, 273),
            c("GD_1.0_Awakening", "Goddess of Destruction: Awakening", "destruction - awakening", "Awakening", 415),
            c("GD_3.0_Lindvior", "Goddess of Destruction: Lindvior", "destruction - lindvior", "Lindvior", 531),
            c("01.0_Ertheia", "Ertheia", "ertheia", "Ertheia - Classic 1.0", 603, 606, 607, 610),
            c("02.5_Underground", "Underground", "lineage 2 - underground", "Underground - Classic Age Of Splendor", 28),
            c("03.0_Helios", "Helios", "lineage 2 - helios", "Helios - Classic Saviors", 64),
            c("04.0_GrandCrusade", "Grand Crusade", "lineage 2 - grand crusade", "Grand Crusade - Classic Zaken", 110),
            c("05.0_Salvation", "Salvation", "lineage 2 - salvation", "Salvation - Classic Antharas", 140),
            c("06.0_Fafurion", "Fafurion", "lineage 2 - fafurion", "Fafurion - Classic Secret of Empire", 166),
            c("07.0_PreludeOfWar", "Prelude of War", "lineage 2 - prelude of war", "Prelude of War Part 2 - Classic The Kamael", 228),
            c("08.2_Homunculus", "Homunculus", "lineage 2 - homunculus", "Homunculus Ch. 2 - Essence Dwelling of Spirits", 286),
            c("09.2_ReturnOfTheQueenAnt", "Return of the Queen Ant", "lineage 2 - return of the queen ant", "Return of the Queen Ant Ch. 2 - Essence Frost Lord", 311),
            c("10.3_MasterClass", "Master Class", "lineage 2 - master class", "Master Class Ch. 3 - Essence Crusader", 388),
            c("11.3_Shinemaker", "Shinemaker", "lineage 2 - shinemaker", "Shinemaker - Seven Signs", 447),
            c("12.3_Superion", "Superion", "lineage 2 - superion", "Superion - Guardians", 502),
            c("13.1_OrcVillage", "Orc Village", "lineage 2 - orc village", "Orc Village - Warg", 507),
            c("13.2_WolfWaker", "Wolf Waker", "lineage 2 - wolf waker", "", 520),
            c("14.1_SamuraiCrow", "Samurai Crow", "lineage 2 - samurai crow", "", 542),
            c("14.2_SakuraIsle", "Sakura Isle", "lineage 2 - sakura isle", "", 557),
            c("Classic_1.0", "Classic 1.0", "classic - 1.0", "Ertheia - Classic 1.0", 19),
            c("Classic_1.5_AgeOfSplendor", "Classic: Age of Splendor", "classic - age of splendor", "Underground - Classic Age Of Splendor", 28),
            c("Classic_2.9.5_Saviors", "Classic: Saviors 2.9.5", "classic - saviors 2.9.5", "Prelude of War - Classic Saviors 2.9.5", 196),
            c("Classic_2.0_Saviors", "Classic: Saviors", "classic - saviors", "Helios - Classic Saviors", 64),
            c("Classic_2.5_Zaken", "Classic: Zaken", "classic - zaken", "Grand Crusade - Classic Zaken", 110),
            c("Classic_2.7_Antharas", "Classic: Antharas", "classic - antharas", "Salvation - Classic Antharas", 140),
            c("Classic_2.9_SecretOfEmpire", "Classic: Secret of Empire", "classic - secret of empire", "Fafurion - Classic Secret of Empire", 166),
            c("Classic_3.0_TheKamael", "Classic: The Kamael", "classic - the kamael", "Prelude of War Part 2 - Classic The Kamael", 228),
            c("Classic_3.5_TalesUntold", "Classic: Tales Untold", "classic - tales untold", "Homunculus Ch. 2 - Essence Dwelling of Spirits", 286),
            c("Essence_04.2_DwellingOfSpirits", "Essence: Dwelling of Spirits", "essence - dwelling of spirits", "Homunculus Ch. 2 - Essence Dwelling of Spirits", 286),
            c("Essence_05.2_FrostLord", "Essence: Frost Lord", "essence - frost lord", "Return of the Queen Ant Ch. 2 - Essence Frost Lord", 311),
            c("Essence_06.3_Crusader", "Essence: Crusader", "essence - crusader", "Master Class Ch. 3 - Essence Crusader", 388),
            c("Essence_07.3_SevenSigns", "Essence: Seven Signs", "essence - seven signs", "Shinemaker - Seven Signs", 447),
            c("Essence_08.3_Guardians", "Essence: Guardians", "essence - guardians", "Superion - Guardians", 502),
            c("Essence_09.1_Warg", "Essence: Warg", "essence - warg", "Orc Village - Warg", 507),
            c("Essence_09.2_RoseVain", "Essence: Rose Vain", "essence - rosevain", "", 520),
            c("Essence_10.1_SamuraiCrow", "Essence: Samurai Crow", "essence - samurai crow", "", 542),
            c("Essence_10.2_EchoOfElements", "Essence: Echo of Elements", "essence - echo of elements", "", 557));

    private static Chronicle c(String id, String title, String readme, String dat, Integer... protocols) {
        return new Chronicle(id, title, readme, dat, List.of(protocols));
    }

    public static List<Chronicle> all() {
        return ALL;
    }

    public static Chronicle byId(String id) {
        return ALL.stream().filter(c -> c.id.equals(id)).findFirst().orElse(null);
    }

    /** The build of a server folder: by its readme.txt, else by a protocol only one chronicle has; null = not recognised. */
    public static Chronicle of(Path server) {
        return of(readme(server), protocols(server));
    }

    static Chronicle of(String readmeLine, List<Integer> protocols) {
        String line = readmeLine.toLowerCase(Locale.ROOT);
        // the longest text wins: "classic - saviors 2.9.5" before "classic - saviors"
        Chronicle best = null;
        for (Chronicle c : ALL) if (line.contains(c.readme) && (best == null || c.readme.length() > best.readme.length())) best = c;
        if (best != null) return best;
        List<Chronicle> by = new ArrayList<>();
        for (Chronicle c : ALL) if (protocols.stream().anyMatch(c.protocols::contains)) by.add(c);
        return by.size() == 1 ? by.getFirst() : null;
    }

    private static String readme(Path server) {
        try {
            Path f = server.resolve("readme.txt");
            if (!Files.isRegularFile(f)) return "";
            String all = Files.readString(f, StandardCharsets.ISO_8859_1);
            int nl = all.indexOf('\n');
            return nl < 0 ? all : all.substring(0, nl);
        } catch (Exception e) {
            return "";
        }
    }

    /** AllowedProtocolRevisions of the game server. */
    public static List<Integer> protocols(Path server) {
        List<Integer> out = new ArrayList<>();
        Path ini = server.resolve("game").resolve("config").resolve("Server.ini");
        try {
            if (!Files.isRegularFile(ini)) return out;
            var m = java.util.regex.Pattern.compile("(?m)^\\s*AllowedProtocolRevisions\\s*=\\s*([0-9;,\\s]+)").matcher(Files.readString(ini, StandardCharsets.ISO_8859_1));
            if (m.find()) for (String t : m.group(1).split("[;,\\s]+")) if (!t.isBlank()) out.add(Integer.parseInt(t.trim()));
        } catch (Exception ignored) {
            // no revisions
        }
        return out;
    }
}

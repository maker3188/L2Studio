// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.core;

import l2studio.http.Json;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Language of everything the service says. The source language is Russian: the Russian text is the key,
 * en.json and pt-BR.json (next to this class in studio.jar) hold the translations.
 * The choice is stored in data/language.txt; changing it restarts the service, because many texts are cached.
 */
public final class I18n {
    public static final List<String> LANGS = List.of("ru", "en", "pt-BR");

    private static volatile String lang = "ru";
    private static volatile Map<String, String> dict = Map.of();

    private I18n() {
    }

    public static String lang() {
        return lang;
    }

    /** Reads the saved language; on the first run takes the one of the installer or of Windows. */
    public static void init(Path dataDir) {
        String l = null;
        try {
            Path f = dataDir.resolve("language.txt");
            if (Files.isRegularFile(f)) l = Files.readString(f, StandardCharsets.UTF_8).replace("\uFEFF", "").strip();
        } catch (IOException e) {
            System.err.println("language.txt: " + e.getMessage());
        }
        use(l != null && LANGS.contains(l) ? l : systemDefault(Locale.getDefault(Locale.Category.DISPLAY).getLanguage()));
    }

    static String systemDefault(String language) {
        return switch (language) {
            case "ru", "uk", "be", "kk" -> "ru";
            case "pt" -> "pt-BR";
            default -> "en";
        };
    }

    public static void save(Path dataDir, String l) throws IOException {
        Files.writeString(dataDir.resolve("language.txt"), l, StandardCharsets.UTF_8);
    }

    public static void use(String l) {
        Map<String, String> d = new HashMap<>();
        if (!l.equals("ru")) {
            try (InputStream in = I18n.class.getResourceAsStream(l + ".json")) {
                if (in == null) throw new IOException("no " + l + ".json");
                for (Map.Entry<String, Object> e : Json.parseObject(new String(in.readAllBytes(), StandardCharsets.UTF_8)).entrySet())
                    d.put(e.getKey(), String.valueOf(e.getValue()));
            } catch (IOException e) {
                System.err.println("language " + l + ": " + e.getMessage());
            }
        }
        dict = d;
        lang = l;
    }

    /** Text with {0}, {1}… filled in; without arguments the text is returned as it is. */
    public static String tr(String text, Object... args) {
        String s = dict.getOrDefault(text, text);
        if (args.length == 0) return s;
        StringBuilder b = new StringBuilder(s.length() + 32);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            int end = c == '{' ? s.indexOf('}', i) : -1;
            int n = end > i + 1 && end <= i + 3 ? number(s, i + 1, end) : -1;
            if (n < 0 || n >= args.length) {
                b.append(c);
                continue;
            }
            b.append(args[n]);
            i = end;
        }
        return b.toString();
    }

    private static int number(String s, int from, int to) {
        int n = 0;
        for (int i = from; i < to; i++) {
            char c = s.charAt(i);
            if (c < '0' || c > '9') return -1;
            n = n * 10 + c - '0';
        }
        return n;
    }
}

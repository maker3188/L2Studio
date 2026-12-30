// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.mobius;

import static l2studio.core.I18n.tr;

import l2studio.http.Json;
import l2studio.http.WebServer.ApiError;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/** The public repository of the L2J Mobius team on GitLab: read only, without an account; nothing about the server is sent. */
final class MobiusRepo {
    static final String WEB = "https://gitlab.com/MobiusDevelopment/L2J_Mobius";
    private static final String API = "https://gitlab.com/api/v4/projects/MobiusDevelopment%2FL2J_Mobius/repository/";

    record Commit(String id, String date, String title) {
        Map<String, Object> map() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("date", date);
            m.put("title", title);
            return m;
        }
    }

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NORMAL).build();

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private HttpRequest get(String path) {
        return HttpRequest.newBuilder(URI.create(API + path)).timeout(Duration.ofMinutes(10)).header("User-Agent", "L2Studio").build();
    }

    private static ApiError offline(IOException e) {
        return new ApiError(502, tr("Нет связи с GitLab команды Mobius: {0}", e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
    }

    private static void ok(HttpResponse<?> r) {
        int code = r.statusCode();
        if (code == 429) {
            long wait = r.headers().firstValue("Retry-After").filter(v -> v.matches("\\d{1,6}")).map(Long::parseLong).orElse(60L);
            throw new ApiError(502, tr("GitLab просит подождать: слишком много запросов с вашего адреса. Повторите после {0}",
                    java.time.LocalTime.now().plusSeconds(wait + 59).format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))));
        }
        if (code != 200) throw new ApiError(502, tr("GitLab ответил кодом {0}", code));
    }

    /** Newest first. {@code since}/{@code until}: ISO time or null. */
    List<Commit> commits(String folder, String since, String until, int max) throws InterruptedException {
        List<Commit> out = new ArrayList<>();
        for (int page = 1; out.size() < max && page <= 10; page++) {
            int per = Math.min(100, max);
            HttpResponse<String> r;
            try {
                r = http.send(get("commits?ref_name=master&path=" + enc(folder) + "&per_page=" + per + "&page=" + page
                        + (since == null ? "" : "&since=" + enc(since)) + (until == null ? "" : "&until=" + enc(until))), HttpResponse.BodyHandlers.ofString());
            } catch (IOException e) {
                throw offline(e);
            }
            ok(r);
            List<?> l = Json.parse(r.body()) instanceof List<?> x ? x : List.of();
            for (Object o : l) if (o instanceof Map<?, ?> m) out.add(new Commit(String.valueOf(m.get("id")), String.valueOf(m.get("committed_date")), String.valueOf(m.get("title"))));
            if (l.size() < per) break;
        }
        return out.size() > max ? out.subList(0, max) : out;
    }

    /** Sources and data of one build at one commit. */
    void archive(String folder, String sha, Path to, LongConsumer progress, BooleanSupplier stopped) throws InterruptedException {
        try {
            Files.createDirectories(to.getParent());
            Path tmp = to.resolveSibling(to.getFileName() + ".part");
            HttpResponse<InputStream> r = http.send(get("archive.zip?path=" + enc(folder) + "&sha=" + enc(sha)), HttpResponse.BodyHandlers.ofInputStream());
            try (InputStream in = r.body(); OutputStream out = Files.newOutputStream(tmp)) {
                ok(r);
                byte[] b = new byte[1 << 16];
                long all = 0;
                for (int n; (n = in.read(b)) > 0; ) {
                    if (stopped.getAsBoolean()) throw new ApiError(409, tr("Остановлено"));
                    out.write(b, 0, n);
                    progress.accept(all += n);
                }
            }
            l2studio.core.Fs.replace(tmp, to);
        } catch (IOException e) {
            throw offline(e);
        }
    }
}

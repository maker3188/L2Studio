// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.ai;

import static l2studio.core.I18n.tr;

import l2studio.core.I18n;
import l2studio.http.Json;
import l2studio.http.WebServer.ApiError;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The assistant of the studio: a local model (Ollama) with the tools of {@link Tools}. One question runs at a time,
 * as a job the window polls, because a small PC needs all its memory for one answer.
 */
public final class Assistant {
    private static final int ROUNDS = 4, MAX_TOKENS = 800, HISTORY_CHARS = 5000;
    private static final List<Integer> CTX = List.of(4096, 6144, 8192, 16384);

    /** "Hello", "what can you do?", "thanks": small models call a tool even then, so none is offered. */
    private static final java.util.regex.Pattern SMALL_TALK = java.util.regex.Pattern.compile("(?iuU)\\s*(("
            + "\u043f\u0440\u0438\u0432\u0435\u0442|\u0437\u0434\u0440\u0430\u0432\u0441\u0442\u0432\u0443\u0439(\u0442\u0435)?|\u0441\u043f\u0430\u0441\u0438\u0431\u043e|"
            + "\u0447\u0442\u043e \u0442\u044b \u0443\u043c\u0435\u0435\u0448\u044c|\u043a\u0442\u043e \u0442\u044b|\u043a\u0430\u043a \u0434\u0435\u043b\u0430|"
            + "hi|hello|hey|thanks|thank you|what can you do|who are you|ol\u00e1|oi|obrigad[oa]|o que voc\u00ea (sabe|pode) fazer)[\\s,.!?)]*)+");

    /** Everything about one question. Written by the worker, read by the polling requests. */
    private static final class Job {
        final long id;
        final long started = System.currentTimeMillis();
        final List<Map<String, Object>> steps = new ArrayList<>();
        final Tools.Trace trace = new Tools.Trace();
        String state = "loading", text = "", error;
        long ended;
        volatile boolean stop;
        Thread thread;

        Job(long id) {
            this.id = id;
        }

        synchronized Map<String, Object> view() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("state", state);
            m.put("text", text);
            m.put("error", error);
            m.put("steps", new ArrayList<>(steps));
            m.put("refs", new ArrayList<>(trace.refs));
            m.put("proposals", new ArrayList<>(trace.proposals));
            m.put("ms", (ended == 0 ? System.currentTimeMillis() : ended) - started);
            return m;
        }

        boolean running() {
            return ended == 0;
        }
    }

    private final Ollama ollama;
    private final Tools tools;
    private final Path settings;
    private final Path log;
    private final String server;
    private final AtomicLong seq = new AtomicLong();
    private String model = "";
    private int ctx = 6144; // fits a 4 GB graphics card better than 8192
    private Job job;

    public Assistant(Ollama ollama, Tools tools, Path dataDir, String server) {
        this.ollama = ollama;
        this.tools = tools;
        this.settings = dataDir.resolve("ai.json");
        this.log = dataDir.resolve("logs").resolve("ollama.log");
        this.server = server;
        try {
            if (Files.isRegularFile(settings)) {
                Map<String, Object> m = Json.parseObject(Files.readString(settings, StandardCharsets.UTF_8));
                if (m.get("model") instanceof String s) model = s;
                if (m.get("ctx") instanceof Integer n && CTX.contains(n)) ctx = n;
            }
        } catch (IOException | IllegalArgumentException e) {
            System.err.println("ai.json: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------ state

    public Map<String, Object> status() throws IOException {
        Map<String, Object> m = new LinkedHashMap<>();
        String v = ollama.version();
        m.put("running", v != null);
        m.put("version", v);
        m.put("installed", v != null || Ollama.exe() != null);
        List<Map<String, Object>> list = new ArrayList<>();
        List<Ollama.Model> ms = v == null ? List.of() : ollama.models();
        List<String> inMemory = v == null ? List.of() : ollama.loaded();
        for (Ollama.Model x : ms) {
            Map<String, Object> o = new LinkedHashMap<>();
            o.put("name", x.name());
            o.put("bytes", x.bytes());
            o.put("params", x.params());
            o.put("tools", x.tools());
            o.put("loaded", inMemory.contains(x.name()));
            list.add(o);
        }
        m.put("models", list);
        Ollama.Model cur = pick(ms);
        m.put("model", cur == null ? "" : cur.name());
        m.put("ctx", ctx);
        m.put("ctxOptions", CTX);
        synchronized (this) {
            m.put("job", job == null ? null : job.id);
            m.put("busy", job != null && job.running());
        }
        return m;
    }

    /** The chosen model; when it is gone (or none was chosen), the first one that can use tools. */
    private synchronized Ollama.Model pick(List<Ollama.Model> ms) {
        for (Ollama.Model x : ms) if (x.name().equals(model)) return x;
        for (Ollama.Model x : ms) if (x.tools()) return x;
        return ms.isEmpty() ? null : ms.getFirst();
    }

    public Map<String, Object> start() throws IOException, InterruptedException {
        ollama.start(log);
        return status();
    }

    public Map<String, Object> set(Map<String, Object> b) throws IOException {
        synchronized (this) {
            if (b.get("model") instanceof String s) {
                if (ollama.models().stream().noneMatch(x -> x.name().equals(s))) throw new ApiError(400, tr("Нет такой модели: {0}", s));
                model = s;
            }
            if (b.get("ctx") instanceof Integer n) {
                if (!CTX.contains(n)) throw new ApiError(400, "ctx: " + CTX);
                ctx = n;
            }
            Files.createDirectories(settings.getParent());
            Files.writeString(settings, Json.write(Map.of("model", model, "ctx", ctx)), StandardCharsets.UTF_8);
        }
        return status();
    }

    public Map<String, Object> unload() throws IOException {
        synchronized (this) {
            if (job != null && job.running()) throw new ApiError(409, tr("Помощник сейчас отвечает"));
        }
        for (String n : ollama.loaded()) if (ollama.models().stream().anyMatch(x -> x.name().equals(n))) ollama.unload(n);
        return status();
    }

    // ------------------------------------------------------------ questions

    /** body: {messages: [{role: user | assistant, text}]}, the last one is the question. */
    public Map<String, Object> ask(Map<String, Object> body) throws IOException {
        List<Map<String, Object>> chat = new ArrayList<>();
        if (body.get("messages") instanceof List<?> l) for (Object o : l) {
            if (!(o instanceof Map<?, ?> m) || !(m.get("text") instanceof String t) || t.isBlank()) continue;
            chat.add(message("assistant".equals(m.get("role")) ? "assistant" : "user", t.length() > 4000 ? t.substring(0, 4000) : t));
        }
        if (chat.isEmpty() || !"user".equals(chat.getLast().get("role"))) throw new ApiError(400, tr("Напишите вопрос"));
        if (ollama.version() == null) throw new ApiError(503, tr("Ollama не запущена"));
        Ollama.Model m = pick(ollama.models());
        if (m == null) throw new ApiError(503, tr("В Ollama нет ни одной модели"));
        Job j;
        synchronized (this) {
            if (job != null && job.running()) throw new ApiError(409, tr("Помощник ещё отвечает на прошлый вопрос"));
            j = new Job(seq.incrementAndGet());
            job = j;
        }
        j.thread = Thread.ofPlatform().daemon().name("assistant").start(() -> work(j, m, trim(chat)));
        return j.view();
    }

    public synchronized Map<String, Object> job(long id) {
        if (job == null || job.id != id) throw new ApiError(404, tr("Этот ответ уже недоступен"));
        return job.view();
    }

    public Map<String, Object> stop() {
        Job j;
        synchronized (this) {
            j = job;
        }
        if (j == null) throw new ApiError(404, tr("Нечего останавливать"));
        if (j.running()) {
            j.stop = true;
            if (j.thread != null) j.thread.interrupt();
        }
        return j.view();
    }

    public Map<String, Object> apply(Map<String, Object> body) throws Exception {
        return tools.apply(String.valueOf(body.get("id")));
    }

    private static Map<String, Object> message(String role, String text) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("role", role);
        m.put("content", text);
        return m;
    }

    /** The newest messages that fit; the first kept one is always a question. */
    private static List<Map<String, Object>> trim(List<Map<String, Object>> chat) {
        int from = chat.size() - 1, n = ((String) chat.getLast().get("content")).length();
        while (from > 0 && n + ((String) chat.get(from - 1).get("content")).length() <= HISTORY_CHARS) n += ((String) chat.get(--from).get("content")).length();
        while (!"user".equals(chat.get(from).get("role"))) from++;
        return chat.subList(from, chat.size());
    }

    /** The language of the question; one that cannot be told by its letters is the language of the studio. */
    private static String language(String question) {
        if (question.codePoints().anyMatch(c -> Character.UnicodeScript.of(c) == Character.UnicodeScript.CYRILLIC))
            return question.codePoints().anyMatch(c -> "\u0456\u0457\u0454\u0491".indexOf(c) >= 0) ? "Ukrainian" : "Russian";
        return I18n.lang().equals("pt-BR") ? "Brazilian Portuguese" : "English";
    }

    private String system(String lang) {
        return "You are the assistant inside L2 Studio, a program for the owner of a Lineage II server (" + server + "). You run on their PC without internet.\n"
                + "Rules:\n"
                + "- Answer in " + lang + ". Be short and concrete.\n"
                + "- Facts about this server (ids, stats, drop, rates, settings, files) come only from the tools. Never invent an id, number, key or file name. If the tools give nothing, say so.\n"
                + "- Names on the server are English: translate the name before searching (\u0432\u043e\u043b\u043a = Wolf, \u0430\u0434\u0435\u043d\u0430 = Adena).\n"
                + "- In the answer write names of items, NPCs, skills and settings exactly as the tools give them, in English. Never list more than 8 entries: give the main ones and say how many more there are.\n"
                + "- To change something, first look up the present value, then call a propose_ tool. It only shows a suggestion; the user applies it with the button. Never say that something is already changed and never ask the user to edit a file by hand when a propose_ tool can do it.\n"
                + "- Stats of items, NPCs and skills are edited by the user in the sections Items, NPC and Skills: give the id, a link to the card is shown under your answer.\n"
                + "- What you can do: find items, monsters and skills and their stats, tell where an item drops, find and explain server settings, look into server files and the log, "
                + "suggest changes of settings, respawn times and texts in files, explain how to use L2 Studio. You cannot create items, NPCs or projects.\n"
                + "- For a greeting or a general question answer directly, without tools.";
    }

    private void work(Job j, Ollama.Model m, List<Map<String, Object>> chat) {
        try {
            List<Map<String, Object>> msgs = new ArrayList<>();
            String lang = language((String) chat.getLast().get("content"));
            msgs.add(message("system", system(lang)));
            msgs.addAll(chat);
            int size;
            synchronized (this) {
                size = ctx;
            }
            List<String> done = new ArrayList<>();
            StringBuilder seen = new StringBuilder((String) chat.getLast().get("content"));
            boolean smallTalk = SMALL_TALK.matcher((String) chat.getLast().get("content")).matches();
            for (int round = 0; ; round++) {
                boolean last = round >= ROUNDS || !m.tools() || smallTalk;
                Ollama.Reply r = ollama.chat(m.name(), msgs, last ? List.of() : Tools.DEFS, size, MAX_TOKENS, t -> partial(j, t), () -> j.stop);
                if (r.stopped()) break;
                List<Ollama.Call> calls = r.calls().isEmpty() && !last ? written(r.text()) : r.calls();
                if (calls.isEmpty() || last) {
                    synchronized (j) {
                        // the card says everything: a small model describes it with made-up pages and buttons
                        j.text = j.trace.proposals.isEmpty() ? withoutInventedLinks(r.text(), seen.toString()) : ready();
                        if (j.text.isEmpty()) j.error = tr("Модель ничего не ответила. Задайте вопрос иначе.");
                    }
                    break;
                }
                synchronized (j) {
                    j.text = "";
                    j.state = "tools";
                }
                Map<String, Object> am = message("assistant", "");
                List<Object> tc = new ArrayList<>();
                for (Ollama.Call c : calls) tc.add(Map.of("function", Map.of("name", c.name(), "arguments", c.args())));
                am.put("tool_calls", tc);
                msgs.add(am);
                for (Ollama.Call c : calls) {
                    if (j.stop) break;
                    String key = c.name() + Json.write(c.args());
                    String out;
                    if (done.contains(key)) {
                        out = "You already called this tool with the same arguments. Answer now with what you know.";
                    } else {
                        done.add(key);
                        Map<String, Object> step = new LinkedHashMap<>();
                        step.put("tool", c.name());
                        step.put("title", Tools.title(c));
                        step.put("output", null);
                        synchronized (j) {
                            j.steps.add(step);
                        }
                        out = tools.run(c, j.trace, () -> j.stop);
                        synchronized (j) {
                            Map<String, Object> full = new LinkedHashMap<>(step);
                            full.put("output", out);
                            j.steps.set(j.steps.size() - 1, full);
                        }
                    }
                    seen.append('\n').append(out);
                    Map<String, Object> tm = message("tool", out + "\n(Answer in " + lang + ". Keep the names above in English, do not translate them.)");
                    tm.put("tool_name", c.name());
                    msgs.add(tm);
                }
                shrink(msgs, size);
                synchronized (j) {
                    j.state = "thinking";
                }
            }
        } catch (Exception e) {
            if (!j.stop) {
                if (!(e instanceof ApiError)) e.printStackTrace();
                synchronized (j) {
                    j.error = e instanceof ApiError ? e.getMessage() : tr("Ошибка помощника: {0}", String.valueOf(e.getMessage()));
                }
            }
        } finally {
            synchronized (j) {
                j.state = j.stop ? "stopped" : j.error != null ? "error" : "done";
                j.ended = System.currentTimeMillis();
            }
        }
    }

    /** Old tool answers are cut first, so the rules and the question stay inside the context of the model. */
    private static void shrink(List<Map<String, Object>> msgs, int ctx) {
        int max = (ctx - MAX_TOKENS - 1900) * 2; // about 2 characters per token in mixed text; 1900 = rules and tool descriptions
        for (int i = 0; i < msgs.size() - 1; i++) {
            int n = 0;
            for (Map<String, Object> m : msgs) n += String.valueOf(m.get("content")).length();
            if (n <= max) return;
            String c = String.valueOf(msgs.get(i).get("content"));
            if ("tool".equals(msgs.get(i).get("role")) && c.length() > 400) msgs.get(i).put("content", c.substring(0, 400) + "… (cut)");
        }
    }

    private static String ready() {
        return tr("Правка готова. Проверьте список ниже и нажмите «Применить». Пока вы не нажали, на сервере ничего не изменилось.");
    }

    private static final java.util.regex.Pattern LINK = java.util.regex.Pattern.compile("\\[([^\\]\\n]*)]\\((https?://[^)\\s]+)\\)|https?://[^\\s)\\]>\"'`*]+");

    /** Small models make up web addresses. Only those that came from the tools or from the question are kept. */
    static String withoutInventedLinks(String text, String seen) {
        String t = LINK.matcher(text).replaceAll(m -> {
            String url = (m.group(2) == null ? m.group() : m.group(2)).replaceAll("[.,;:!?]+$", "");
            return java.util.regex.Matcher.quoteReplacement(seen.contains(url) ? m.group() : m.group(1) == null ? "" : m.group(1));
        });
        return t.replaceAll("\n{3,}", "\n\n").strip();
    }

    private static void partial(Job j, String text) {
        synchronized (j) {
            j.state = "answering";
            String t = text.strip();
            j.text = !j.trace.proposals.isEmpty() || t.startsWith("{") || t.startsWith("<|python_tag|>") ? "" : t; // a tool call written as text
        }
    }

    /** Small models sometimes write a tool call into the answer: {"name": "find", "parameters": {…}}. */
    static List<Ollama.Call> written(String text) {
        String t = text.strip();
        if (t.startsWith("<|python_tag|>")) t = t.substring(14).strip();
        if (!t.startsWith("{") || !t.endsWith("}")) return List.of();
        try {
            Map<String, Object> m = Json.parseObject(t);
            if (!(m.get("name") instanceof String n) || Tools.DEFS.stream().noneMatch(d -> n.equals(((Map<?, ?>) d.get("function")).get("name")))) return List.of();
            return List.of(Ollama.call(m));
        } catch (RuntimeException e) {
            return List.of();
        }
    }
}

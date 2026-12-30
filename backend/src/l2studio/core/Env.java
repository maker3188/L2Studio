// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.core;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.foreign.ValueLayout;
import java.lang.invoke.MethodHandle;

/** Environment probes: is the game client running, are server ports open. */
public final class Env {
    private Env() {
    }

    private static volatile long clientCheckedAt;
    private static volatile boolean clientRunning;
    private static volatile boolean onlyCopies;

    /** For the self test: it writes only to copies of client files, so a running client does not matter. */
    public static void onlyCopies() {
        onlyCopies = true;
    }

    /** l2.exe running? Cached for 1.5 s. */
    public static boolean clientRunning() {
        if (onlyCopies) return false;
        long now = System.currentTimeMillis();
        if (now - clientCheckedAt > 1500) {
            clientRunning = programRunning("l2.exe");
            clientCheckedAt = now;
        }
        return clientRunning;
    }

    /**
     * Is a program of this file name running? Windows hides the path of a program that was started as administrator
     * (the game client asks for it), so the names come from the process list of the system, where all of them are.
     */
    static boolean programRunning(String exe) {
        try {
            return processNames().contains(exe.toLowerCase(Locale.ROOT));
        } catch (Throwable e) {
            return ProcessHandle.allProcesses().anyMatch(p -> p.info().command()
                    .map(c -> c.toLowerCase(Locale.ROOT).endsWith("\\" + exe)).orElse(false));
        }
    }

    private static final int ENTRY_SIZE = 568, NAME_AT = 44; // PROCESSENTRY32W on x64

    /** File names (lower case) of all processes: CreateToolhelp32Snapshot, Process32FirstW, Process32NextW. */
    @SuppressWarnings("restricted")
    public static Set<String> processNames() throws Throwable {
        Linker linker = Linker.nativeLinker();
        SymbolLookup k = SymbolLookup.libraryLookup("kernel32", Arena.global());
        MethodHandle snapshot = linker.downcallHandle(k.find("CreateToolhelp32Snapshot").orElseThrow(), FunctionDescriptor.of(ValueLayout.JAVA_LONG, ValueLayout.JAVA_INT, ValueLayout.JAVA_INT));
        FunctionDescriptor step = FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG, ValueLayout.ADDRESS);
        MethodHandle first = linker.downcallHandle(k.find("Process32FirstW").orElseThrow(), step), next = linker.downcallHandle(k.find("Process32NextW").orElseThrow(), step);
        MethodHandle close = linker.downcallHandle(k.find("CloseHandle").orElseThrow(), FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.JAVA_LONG));
        long h = (long) snapshot.invokeExact(2, 0); // TH32CS_SNAPPROCESS
        if (h == -1) throw new IllegalStateException("no process list");
        Set<String> names = new HashSet<>();
        try (Arena a = Arena.ofConfined()) {
            MemorySegment e = a.allocate(ENTRY_SIZE, 8);
            e.set(ValueLayout.JAVA_INT, 0, ENTRY_SIZE);
            for (int ok = (int) first.invokeExact(h, e); ok != 0; ok = (int) next.invokeExact(h, e))
                names.add(e.getString(NAME_AT, StandardCharsets.UTF_16LE).toLowerCase(Locale.ROOT));
        } finally {
            int closed = (int) close.invokeExact(h);
        }
        if (names.isEmpty()) throw new IllegalStateException("empty process list");
        return names;
    }

    public static boolean portOpen(int port) {
        try (Socket s = new Socket()) {
            s.connect(new InetSocketAddress("127.0.0.1", port), 150);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}

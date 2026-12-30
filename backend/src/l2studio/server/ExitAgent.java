// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.server;

/**
 * Java agent that is loaded into a running server JVM through the Attach API and calls System.exit(0):
 * unlike TerminateProcess this runs the server's shutdown hooks (character save, DB flush).
 */
public final class ExitAgent {
    private ExitAgent() {
    }

    public static void agentmain(String args) {
        Thread t = new Thread(() -> System.exit(0), "l2studio-exit");
        t.setDaemon(true);
        t.start();
    }
}

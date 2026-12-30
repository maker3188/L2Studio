// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later
package l2studio.core;

import java.io.IOException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Replacing and deleting files on Windows. A virus scanner or the search index opens a fresh file for a
 * moment, and the write is refused although nothing is wrong: so it is tried again for a short time.
 */
public final class Fs {
    private static final int TRIES = 8; // 1.75 seconds of waiting in all

    private Fs() {}

    private interface Op {
        void run() throws IOException;
    }

    /** Puts the ready file {@code tmp} in place of {@code target}. */
    public static void replace(Path tmp, Path target) throws IOException {
        again(() -> Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING));
    }

    public static void write(Path f, byte[] b) throws IOException {
        again(() -> Files.write(f, b));
    }

    public static void delete(Path f) throws IOException {
        again(() -> Files.deleteIfExists(f));
    }

    private static void again(Op op) throws IOException {
        for (int i = 1; ; i++) {
            try {
                op.run();
                return;
            } catch (NoSuchFileException | DirectoryNotEmptyException e) {
                throw e;
            } catch (FileSystemException e) {
                if (i == TRIES) throw e;
                try {
                    Thread.sleep(250);
                } catch (InterruptedException x) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }
}

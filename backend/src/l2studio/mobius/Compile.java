// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.mobius;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import javax.tools.FileObject;
import javax.tools.ForwardingJavaFileManager;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileManager;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;

/**
 * The compiler of a server build, a process of its own: it needs more memory than the studio has. Sources are read
 * straight from the archive and classes are kept in memory, so thousands of small files never touch the disk.
 * Arguments: archive, folder in it, archive with the owner's files ("-" = none), result, class path, release (0 = own).
 */
public final class Compile {
    private Compile() {
    }

    static final String GONE = "/deleted";

    private static final class Source extends SimpleJavaFileObject {
        private final String text;

        Source(String path, String text) {
            super(URI.create("src:///" + path), Kind.SOURCE);
            this.text = text;
        }

        @Override
        public CharSequence getCharContent(boolean ignore) {
            return text;
        }
    }

    private static final class Output extends SimpleJavaFileObject {
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream(4096);

        Output(String name) {
            super(URI.create("out:///" + name), Kind.CLASS);
        }

        @Override
        public OutputStream openOutputStream() {
            return bytes;
        }
    }

    public static void main(String[] a) throws Exception {
        Map<String, String> sources = new TreeMap<>();
        String mark = "/" + a[1] + "/java/";
        try (ZipFile z = new ZipFile(a[0])) {
            for (ZipEntry e : z.stream().filter(e -> !e.isDirectory() && e.getName().endsWith(".java") && e.getName().contains(mark)).toList()) {
                String n = e.getName();
                sources.put(n.substring(n.indexOf(mark) + mark.length()), text(z, e));
            }
        }
        if (!a[2].equals("-")) {
            try (ZipFile z = new ZipFile(a[2])) {
                for (ZipEntry e : z.stream().toList()) {
                    String n = e.getName();
                    if (n.endsWith(GONE)) sources.remove(n.substring(0, n.length() - GONE.length()));
                    else sources.put(n, text(z, e));
                }
            }
        }
        List<Source> units = new ArrayList<>();
        sources.forEach((k, v) -> units.add(new Source(k, v)));
        List<String> opt = new ArrayList<>(List.of("-g", "-nowarn", "-proc:none", "-cp", a[4]));
        if (!a[5].equals("0")) opt.addAll(List.of("-source", a[5], "-target", a[5]));
        Map<String, Output> classes = new ConcurrentSkipListMap<>();
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        StringBuilder errors = new StringBuilder();
        try (JavaFileManager files = new ForwardingJavaFileManager<JavaFileManager>(javac.getStandardFileManager(null, null, StandardCharsets.UTF_8)) {
            @Override
            public JavaFileObject getJavaFileForOutput(Location l, String name, JavaFileObject.Kind kind, FileObject sibling) {
                return classes.computeIfAbsent(name.replace('.', '/') + kind.extension, Output::new);
            }
        }) {
            boolean ok = javac.getTask(null, files, d -> {
                if (d.getKind() == javax.tools.Diagnostic.Kind.ERROR && errors.length() < 2000)
                    errors.append(d.getSource() == null ? "" : d.getSource().getName().replaceFirst("^/", "") + ":" + d.getLineNumber() + ": ").append(d.getMessage(java.util.Locale.ENGLISH).lines().findFirst().orElse("")).append('\n');
            }, opt, null, units).call();
            if (!ok) {
                System.out.println(errors);
                System.exit(1);
            }
        }
        try (OutputStream o = Files.newOutputStream(Path.of(a[3])); ZipOutputStream z = new ZipOutputStream(o)) {
            z.setLevel(1);
            for (Map.Entry<String, Output> c : classes.entrySet()) {
                z.putNextEntry(new ZipEntry(c.getKey()));
                c.getValue().bytes.writeTo(z);
                z.closeEntry();
            }
        }
    }

    private static String text(ZipFile z, ZipEntry e) throws IOException {
        try (InputStream in = z.getInputStream(e)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}

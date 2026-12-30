// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.mobius;

import static l2studio.core.I18n.tr;

import l2studio.http.WebServer.ApiError;

import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Builds the jars of a Mobius server from its sources the way its own build.xml says (same lists of classes, same
 * manifests), with the compiler of the studio's Java: neither Ant nor a JDK has to be installed.
 */
final class MobiusBuild {
    private final Path zip;
    private final String folder;
    private final Map<String, byte[]> own;
    private final Path work;

    /** {@code own}: the owner's sources that go over those of the archive ("org/…/X.java" → text, null = no such file). */
    MobiusBuild(Path zip, String folder, Map<String, byte[]> own, Path work) {
        this.zip = zip;
        this.folder = folder;
        this.own = own;
        this.work = work;
    }

    /** The Java version the sources ask for (build.xml: source="27"); 0 = not said. */
    static int release(String buildXml) {
        var m = Pattern.compile("<javac[^>]*\\bsource=\"(\\d+)\"").matcher(buildXml);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    /** jar name → built file. */
    Map<String, Path> run(BooleanSupplier stopped) throws Exception {
        Path libDir = work.resolve("libs"), jars = work.resolve("jars"), classes = work.resolve("classes.zip");
        Files.createDirectories(libDir);
        Files.createDirectories(jars);
        Map<String, Path> out = new TreeMap<>();
        try (ZipFile z = new ZipFile(zip.toFile())) {
            Map<String, ZipEntry> in = MobiusUpdates.entries(z, folder);
            List<Path> libs = new ArrayList<>();
            for (Map.Entry<String, ZipEntry> e : in.entrySet()) {
                String n = e.getKey();
                if (!n.startsWith("dist/libs/") || !n.endsWith(".jar") || n.endsWith("-sources.jar") || n.indexOf('/', 10) > 0) continue;
                Path f = libDir.resolve(n.substring(10));
                Files.write(f, MobiusUpdates.read(z, e.getValue()));
                libs.add(f);
            }
            byte[] xml = MobiusUpdates.read(z, in.get("build.xml"));
            if (xml == null) throw new ApiError(422, tr("build.xml этой сборки описывает jar непривычно: собрать не получилось"));
            compile(classes, libs, release(new String(xml, StandardCharsets.UTF_8)), stopped);
            var f = javax.xml.parsers.DocumentBuilderFactory.newInstance();
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            NodeList l = f.newDocumentBuilder().parse(new java.io.ByteArrayInputStream(xml)).getElementsByTagName("jar");
            try (ZipFile c = new ZipFile(classes.toFile())) {
                for (int i = 0; i < l.getLength(); i++) {
                    if (stopped.getAsBoolean()) throw new ApiError(409, tr("Остановлено"));
                    Element e = (Element) l.item(i);
                    String name = e.getAttribute("destfile");
                    if (!name.endsWith(".jar")) continue;
                    name = name.substring(name.lastIndexOf('/') + 1);
                    Path to = jars.resolve(name);
                    jar(e, z, in, c, libs, to);
                    out.put(name, to);
                }
            }
        }
        if (!out.containsKey("GameServer.jar")) throw new ApiError(422, tr("build.xml этой сборки описывает jar непривычно: собрать не получилось"));
        return out;
    }

    private void compile(Path classes, List<Path> libs, int release, BooleanSupplier stopped) throws Exception {
        if (release > Runtime.version().feature()) throw new ApiError(422, tr("Этой сборке нужна Java {0}, а у студии Java {1}: нужна более новая версия студии", release, Runtime.version().feature()));
        Path mine = work.resolve("own.zip"), log = work.resolve("compile.log");
        if (!own.isEmpty()) {
            try (OutputStream o = Files.newOutputStream(mine); ZipOutputStream z = new ZipOutputStream(o)) {
                for (Map.Entry<String, byte[]> e : own.entrySet()) {
                    z.putNextEntry(new ZipEntry(e.getValue() == null ? e.getKey() + Compile.GONE : e.getKey()));
                    if (e.getValue() != null) z.write(e.getValue());
                    z.closeEntry();
                }
            }
        }
        StringBuilder cp = new StringBuilder();
        for (Path p : libs) cp.append(cp.isEmpty() ? "" : File.pathSeparator).append(p);
        Path self = Path.of(MobiusBuild.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        Process p = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java.exe").toString(), "-Xmx1500m", "-Dstdout.encoding=UTF-8", "-cp", self.toString(),
                "l2studio.mobius.Compile", zip.toString(), folder, own.isEmpty() ? "-" : mine.toString(), classes.toString(), cp.toString(), String.valueOf(release))
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        p.getOutputStream().close();
        while (!p.waitFor(300, java.util.concurrent.TimeUnit.MILLISECONDS)) {
            if (!stopped.getAsBoolean()) continue;
            p.destroyForcibly();
            throw new ApiError(409, tr("Остановлено"));
        }
        if (p.exitValue() == 0) return;
        String why = new String(Files.readAllBytes(log), StandardCharsets.UTF_8).lines().limit(6).reduce((a, b) -> a + "\n" + b).orElse("");
        throw new ApiError(422, tr("Исходники не собираются: {0}", why));
    }

    /** Where the bytes of a file of the jar are. */
    private record Part(ZipFile zip, ZipEntry entry) {
    }

    private static void jar(Element e, ZipFile src, Map<String, ZipEntry> in, ZipFile classes, List<Path> libs, Path to) throws IOException {
        Manifest mf = new Manifest();
        mf.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        StringBuilder cp = new StringBuilder();
        for (Path p : libs) cp.append(cp.isEmpty() ? "" : " ").append("../libs/").append(p.getFileName());
        NodeList a = e.getElementsByTagName("attribute");
        for (int i = 0; i < a.getLength(); i++) {
            Element x = (Element) a.item(i);
            String v = x.getAttribute("value").replace("${user.name}", "L2 Studio").replace("${manifest.libs}", cp)
                    .replace("${time.stamp}", ZonedDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z", Locale.ENGLISH)));
            mf.getMainAttributes().putValue(x.getAttribute("name"), v);
        }
        TreeMap<String, Part> files = new TreeMap<>();
        NodeList fs = e.getElementsByTagName("fileset");
        for (int i = 0; i < fs.getLength(); i++) {
            Element x = (Element) fs.item(i);
            List<Pattern> yes = globs(x, "include"), no = globs(x, "exclude");
            for (ZipEntry c : classes.stream().toList()) if ((yes.isEmpty() || any(yes, c.getName())) && !any(no, c.getName())) files.put(c.getName(), new Part(classes, c));
        }
        NodeList zs = e.getElementsByTagName("zipfileset");
        for (int i = 0; i < zs.getLength(); i++) {
            Element x = (Element) zs.item(i);
            String dir = x.getAttribute("dir").replace("${datapack}", "dist") + "/", prefix = x.getAttribute("prefix").isEmpty() ? "" : x.getAttribute("prefix") + "/";
            List<Pattern> yes = globs(x, "include"), no = globs(x, "exclude");
            for (Map.Entry<String, ZipEntry> f : in.entrySet()) {
                if (!f.getKey().startsWith(dir)) continue;
                String n = f.getKey().substring(dir.length());
                if ((yes.isEmpty() || any(yes, n)) && !any(no, n)) files.put(prefix + n, new Part(src, f.getValue()));
            }
        }
        try (OutputStream o = Files.newOutputStream(to); JarOutputStream z = new JarOutputStream(o, mf)) {
            z.setLevel(9);
            TreeSet<String> dirs = new TreeSet<>();
            for (Map.Entry<String, Part> f : files.entrySet()) {
                for (int s = f.getKey().indexOf('/'); s > 0; s = f.getKey().indexOf('/', s + 1)) {
                    String d = f.getKey().substring(0, s + 1);
                    if (!dirs.add(d)) continue;
                    z.putNextEntry(new ZipEntry(d));
                    z.closeEntry();
                }
                z.putNextEntry(new ZipEntry(f.getKey()));
                z.write(MobiusUpdates.read(f.getValue().zip, f.getValue().entry));
                z.closeEntry();
            }
        }
    }

    private static boolean any(List<Pattern> l, String s) {
        for (Pattern p : l) if (p.matcher(s).matches()) return true;
        return false;
    }

    private static List<Pattern> globs(Element e, String tag) {
        List<Pattern> out = new ArrayList<>();
        NodeList l = e.getElementsByTagName(tag);
        for (int i = 0; i < l.getLength(); i++) out.add(glob(((Element) l.item(i)).getAttribute("name")));
        return out;
    }

    /** Ant pattern: "**" as a whole folder name is any number of folders, any other run of stars stays inside one name. */
    static Pattern glob(String g) {
        StringBuilder r = new StringBuilder();
        String[] parts = g.split("/");
        for (int i = 0; i < parts.length; i++) {
            boolean last = i == parts.length - 1;
            if (parts[i].equals("**")) {
                r.append(last ? ".*" : "(?:[^/]+/)*");
                continue;
            }
            for (String t : parts[i].split("(?<=\\*)|(?=\\*)")) r.append(t.equals("*") ? "[^/]*" : t.isEmpty() ? "" : Pattern.quote(t));
            if (!last) r.append('/');
        }
        return Pattern.compile(r.toString());
    }
}

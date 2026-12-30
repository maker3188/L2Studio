/*
 * L2 Studio — DAT bridge.
 * Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * Headless driver for the L2ClientDat engine (MobiusDevelopment/L2ClientDat, GPL-3.0).
 * Runs as a SEPARATE PROCESS with working directory = L2ClientDat "dist" folder
 * (the engine reads ./config and ./data relative to it). L2 Studio talks to it only
 * through command line + files.
 *
 * Commands (all paths absolute):
 *   chronicles
 *   decode   <chronicle> <file.dat> <out.txt>
 *   encode   <chronicle> <in.txt> <file.dat> <out.dat> [encryptor]
 *            (file.dat = original, used to detect the cipher and as base dir for L2GameDataName.dat)
 *   build    <chronicle> <in.txt> <file.dat> <outDir>
 *            writes outDir/<file>.dat, outDir/L2GameDataName.dat only if names changed, outDir/check.txt (read-back)
 *   roundtrip <chronicle> <file.dat>      decode -> encode (plain) -> compare with decrypted bytes
 *   learn    <chronicle> <file.dat|dir> <outDir> [referenceDir]
 *            finds out how the files are built (see Learner), writes outDir/<file>.xml for every structure that is not
 *            the chronicle's own and outDir/report.json; progress goes to stdout line by line
 * System property l2studio.structures = folder with structures the studio has learned: they go before the engine's own.
 * Output: one JSON line on stdout. Exit code 0 = ok.
 */
package l2studio.datbridge;

import org.l2jmobius.actions.ActionTask;
import org.l2jmobius.actions.OpenDat;
import org.l2jmobius.clientcryptor.DatFile;
import org.l2jmobius.clientcryptor.crypt.DatCrypter;
import org.l2jmobius.config.ConfigDebug;
import org.l2jmobius.config.ConfigWindow;
import org.l2jmobius.data.GameDataName;
import org.l2jmobius.xml.CryptVersionParser;
import org.l2jmobius.xml.Descriptor;
import org.l2jmobius.xml.DescriptorParser;
import org.l2jmobius.xml.DescriptorReader;
import org.l2jmobius.xml.DescriptorWriter;

import java.beans.PropertyChangeEvent;
import java.io.File;
import java.io.PrintStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class Bridge {

    /** Progress sink without Swing UI. */
    static final class HeadlessTask extends ActionTask {
        HeadlessTask() {
            super(null);
        }

        @Override
        protected void action() {
        }

        @Override
        public void propertyChange(PropertyChangeEvent evt) {
        }
    }

    public static void main(String[] args) {
        PrintStream out = new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, StandardCharsets.UTF_8);
        // engine logs to the UI console via the EDT; without UI those calls fail harmlessly — silence them
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> { });
        Logger.getLogger("").setLevel(Level.SEVERE);
        System.setOut(new PrintStream(System.err, true, StandardCharsets.UTF_8));
        try {
            main0();
            ConfigDebug.load();
            ConfigWindow.CURRENT_FORMATTER = "Enabled";
            ConfigDebug.ENCRYPT = true;
            ConfigDebug.DAT_ADD_END_BYTES = true;
            CryptVersionParser.getInstance().parse();
            DescriptorParser.getInstance().parse();

            String result = switch (args.length == 0 ? "" : args[0]) {
                case "chronicles" -> chronicles();
                case "decode" -> decode(args[1], new File(args[2]), Path.of(args[3]));
                case "encode" -> encode(args[1], Path.of(args[2]), new File(args[3]), Path.of(args[4]), args.length > 5 ? args[5] : null);
                case "build" -> build(args[1], Path.of(args[2]), new File(args[3]), Path.of(args[4]));
                case "roundtrip" -> roundtrip(args[1], new File(args[2]));
                case "roundtrip-all" -> roundtripAll(args[1], new File(args[2]));
                case "learn" -> LearnRun.run(args[1], new File(args[2]), Path.of(args[3]), args.length > 4 ? new File(args[4]) : null, out);
                default -> throw new IllegalArgumentException("usage: chronicles | decode | encode | build | roundtrip | learn");
            };
            out.println(result);
            out.flush();
            System.exit(0);
        } catch (Throwable e) {
            out.println("{\"ok\":false,\"error\":" + q(e.getClass().getSimpleName() + ": " + e.getMessage()) + "}");
            out.flush();
            e.printStackTrace();
            System.exit(1);
        }
    }

    /** Engine init (config + keys + structures). */
    static void main0() {
        ConfigWindow.load();
        ConfigDebug.load();
        ConfigWindow.CURRENT_FORMATTER = "Enabled";
        ConfigDebug.ENCRYPT = true;
        ConfigDebug.DAT_ADD_END_BYTES = true;
        CryptVersionParser.getInstance().parse();
        DescriptorParser.getInstance().parse();
    }

    static String chronicles() {
        List<String> names = new ArrayList<>(DescriptorParser.getInstance().getChronicleNames());
        StringBuilder sb = new StringBuilder("{\"ok\":true,\"chronicles\":[");
        for (int i = 0; i < names.size(); i++) sb.append(i > 0 ? "," : "").append(q(names.get(i)));
        return sb.append("]}").toString();
    }

    /** Structures learned by the studio, by file name in lower case. */
    static Path learnedDir = System.getProperty("l2studio.structures") == null ? null : Path.of(System.getProperty("l2studio.structures"));
    private static final java.util.Map<Path, Descriptor> LEARNED = new java.util.HashMap<>();

    static Path learnedFile(String name) {
        return learnedDir == null ? null : learnedDir.resolve(name.toLowerCase() + ".xml");
    }

    static void forget(Path xml) {
        LEARNED.remove(xml);
    }

    /** The engine has no public way to add one structure, so its own reader of structure files is called directly. */
    @SuppressWarnings("unchecked")
    private static Descriptor learned(Path xml) {
        return LEARNED.computeIfAbsent(xml, k -> {
            try {
                DescriptorParser p = DescriptorParser.getInstance();
                var parse = DescriptorParser.class.getDeclaredMethod("parseDescriptor", File.class);
                parse.setAccessible(true);
                parse.invoke(p, xml.toFile());
                var f = DescriptorParser.class.getDeclaredField("_descriptors");
                f.setAccessible(true);
                String key = xml.getFileName().toString();
                var versions = ((java.util.Map<String, java.util.Map<String, Descriptor>>) f.get(p)).get(key.substring(0, key.length() - 4));
                if (versions == null || versions.isEmpty()) throw new IllegalStateException("The learned structure is damaged: " + xml.getFileName());
                return versions.values().iterator().next();
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Could not load the learned structure " + xml.getFileName(), e);
            }
        });
    }

    static Descriptor descriptor(String chronicle, File file) {
        Path own = learnedFile(file.getName());
        if (own != null && Files.isRegularFile(own)) return learned(own);
        Descriptor d = DescriptorParser.getInstance().findDescriptorForFile(chronicle, file.getName());
        if (d == null) throw new IllegalStateException("No structure description for " + file.getName() + " (" + chronicle + ")");
        return d;
    }

    record Decoded(ByteBuffer plain, DatCrypter crypter, String text) {
    }

    static Decoded decodeRaw(String chronicle, File file) throws Exception {
        ByteBuffer buf = OpenDat.decrypt(file, true);
        if (buf == null) throw new IllegalStateException("Could not decrypt " + file.getName());
        DatCrypter crypter = OpenDat.getLastDatCrypter(file);
        if (crypter == null || !crypter.isUseStructure())
            throw new IllegalStateException("File " + file.getName() + " is not a structured dat (cipher " + (crypter == null ? "?" : crypter.getName()) + ")");
        Descriptor desc = descriptor(chronicle, file);
        byte[] plainCopy = new byte[buf.limit()];
        buf.position(0);
        buf.get(plainCopy);
        buf.position(0);
        GameDataName.getInstance().clear();
        String text = DescriptorReader.getInstance().parseData(new HeadlessTask(), 100.0, file, crypter, desc, buf, true);
        if (text == null) throw new IllegalStateException("The structure does not fit " + file.getName() + " (" + chronicle + ") — the file was not read completely");
        return new Decoded(ByteBuffer.wrap(plainCopy), crypter, text);
    }

    static String decode(String chronicle, File file, Path outTxt) throws Exception {
        Decoded d = decodeRaw(chronicle, file);
        Files.writeString(outTxt, d.text, StandardCharsets.UTF_8);
        return "{\"ok\":true,\"cipher\":" + q(d.crypter.getName()) + ",\"code\":" + d.crypter.getCode()
                + ",\"plainBytes\":" + d.plain.limit() + ",\"chars\":" + d.text.length() + "}";
    }

    static byte[] pack(String chronicle, File original, DatCrypter crypter, String text) throws Exception {
        byte[] b = DescriptorWriter.parseData(new HeadlessTask(), 100.0, original, crypter, descriptor(chronicle, original), text, true);
        if (b == null) throw new IllegalStateException("Could not build " + original.getName() + " from text (an error in the data?)");
        return b;
    }

    static String encode(String chronicle, Path inTxt, File original, Path outDat, String encryptorName) throws Exception {
        String text = Files.readString(inTxt, StandardCharsets.UTF_8);
        Decoded base = decodeRaw(chronicle, original); // detect cipher, load names table
        DatCrypter enc;
        if (encryptorName != null) {
            enc = CryptVersionParser.getInstance().getEncryptKey(encryptorName);
        } else {
            enc = CryptVersionParser.getInstance().getEncryptKey(base.crypter.getName());
            if (enc == null && base.crypter.getCode() == 413) enc = CryptVersionParser.getInstance().getEncryptKey("v413_encdec");
        }
        if (enc == null) throw new IllegalStateException("No encryption key for " + base.crypter.getName());
        byte[] plain = pack(chronicle, original, base.crypter, text);
        DatFile.encrypt(plain, outDat.toString(), enc);
        return "{\"ok\":true,\"cipher\":" + q(enc.getName()) + ",\"plainBytes\":" + plain.length + "}";
    }

    /**
     * Safe build for the studio: text -> outDir/&lt;name&gt;.dat (+ outDir/L2GameDataName.dat only if the
     * names table really changed), then reads the result back into outDir/check.txt so the caller can
     * compare it with what it asked for. The original files are never touched.
     */
    static String build(String chronicle, Path inTxt, File original, Path outDir) throws Exception {
        String text = Files.readString(inTxt, StandardCharsets.UTF_8);
        Files.createDirectories(outDir);
        Decoded base = decodeRaw(chronicle, original); // detects cipher, loads the names table of the original dir
        DatCrypter enc = CryptVersionParser.getInstance().getEncryptKey(base.crypter.getName());
        if (enc == null && base.crypter.getCode() == 413) enc = CryptVersionParser.getInstance().getEncryptKey("v413_encdec");
        if (enc == null) throw new IllegalStateException("No encryption key for " + base.crypter.getName());
        byte[] plain = pack(chronicle, original, base.crypter, text);
        File outDat = outDir.resolve(original.getName()).toFile();
        DatFile.encrypt(plain, outDat.getPath(), enc);

        // names table: let the engine write it to a side folder, keep it only if its content differs
        File origNames = new File(original.getParentFile(), "L2GameDataName.dat");
        Path namesDir = outDir.resolve("names");
        Files.createDirectories(namesDir);
        GameDataName.getInstance().checkAndUpdate(namesDir.toString(), enc);
        File newNames = namesDir.resolve("L2GameDataName.dat").toFile();
        boolean namesChanged = false;
        if (newNames.isFile()) {
            namesChanged = !origNames.isFile() || !samePlain(origNames, newNames);
        }
        File finalNames = outDir.resolve("L2GameDataName.dat").toFile();
        if (namesChanged) Files.copy(newNames.toPath(), finalNames.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        else if (origNames.isFile()) Files.copy(origNames.toPath(), finalNames.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Files.deleteIfExists(newNames.toPath());
        Files.deleteIfExists(namesDir);

        // read back what we produced (with the names table that will be live)
        Decoded back = decodeRaw(chronicle, outDat);
        Files.writeString(outDir.resolve("check.txt"), back.text, StandardCharsets.UTF_8);
        if (!namesChanged) Files.deleteIfExists(finalNames.toPath());
        return "{\"ok\":true,\"cipher\":" + q(enc.getName()) + ",\"plainBytes\":" + plain.length
                + ",\"namesChanged\":" + namesChanged + ",\"sameText\":" + back.text.equals(text) + "}";
    }

    static boolean samePlain(File a, File b) throws Exception {
        ByteBuffer x = OpenDat.decrypt(a, true);
        ByteBuffer y = OpenDat.decrypt(b, true);
        if (x == null || y == null) return false;
        x.position(0);
        y.position(0);
        return x.limit() == y.limit() && x.equals(y);
    }

    static String roundtrip(String chronicle, File file) throws Exception {
        long t0 = System.currentTimeMillis();
        Decoded d = decodeRaw(chronicle, file);
        byte[] again = pack(chronicle, file, d.crypter, d.text);
        byte[] orig = new byte[d.plain.limit()];
        d.plain.get(0, orig);
        // strict: every byte, including the SafePackage tail the writer appends itself
        int n = Math.min(orig.length, again.length);
        int diff = -1;
        for (int i = 0; i < n; i++) if (orig[i] != again[i]) { diff = i; break; }
        if (diff < 0 && orig.length != again.length) diff = n;
        boolean equal = diff < 0;
        // semantic: encrypt the repacked bytes, read them back, compare text (proves no data loss)
        Boolean sameText = equal ? Boolean.TRUE : null;
        if (!equal) sameText = semanticEqual(chronicle, file, d, again);
        return "{\"ok\":true,\"equal\":" + equal + ",\"sameText\":" + sameText + ",\"origBytes\":" + orig.length + ",\"packedBytes\":" + again.length
                + ",\"firstDiff\":" + diff + ",\"cipher\":" + q(d.crypter.getName()) + ",\"ms\":" + (System.currentTimeMillis() - t0) + "}";
    }

    static boolean semanticEqual(String chronicle, File file, Decoded d, byte[] repacked) throws Exception {
        Path dir = Files.createTempDirectory("l2dat-rt");
        try {
            File names = new File(file.getParentFile(), "L2GameDataName.dat");
            if (names.isFile()) Files.copy(names.toPath(), dir.resolve(names.getName()));
            File copy = dir.resolve(file.getName()).toFile();
            DatCrypter enc = CryptVersionParser.getInstance().getEncryptKey(d.crypter.getName());
            if (enc == null) enc = CryptVersionParser.getInstance().getEncryptKey("v413_encdec");
            DatFile.encrypt(repacked, copy.getPath(), enc);
            Decoded back = decodeRaw(chronicle, copy);
            return back.text.equals(d.text);
        } finally {
            try (var s = Files.walk(dir)) {
                s.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    /** Every *.dat in a folder: JSON array of per-file results (errors included, never aborts). */
    static String roundtripAll(String chronicle, File dir) {
        File[] files = dir.listFiles((d, n) -> n.toLowerCase().endsWith(".dat"));
        if (files == null) throw new IllegalArgumentException("No folder " + dir);
        java.util.Arrays.sort(files);
        StringBuilder sb = new StringBuilder("{\"ok\":true,\"files\":[");
        for (int i = 0; i < files.length; i++) {
            String r;
            try {
                r = roundtrip(chronicle, files[i]);
            } catch (Throwable e) {
                r = "{\"ok\":false,\"error\":" + q(e.getClass().getSimpleName() + ": " + e.getMessage()) + "}";
            }
            sb.append(i > 0 ? "," : "").append("{\"file\":").append(q(files[i].getName())).append(",\"r\":").append(r).append('}');
        }
        return sb.append("]}").toString();
    }

    static String q(String s) {
        if (s == null) return "null";
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> sb.append(c < 0x20 ? String.format("\\u%04x", (int) c) : String.valueOf(c));
            }
        }
        return sb.append('"').toString();
    }
}

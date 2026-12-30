// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import javax.imageio.ImageIO;

/** Generates assets/l2studio.ico (PNG-in-ICO, 16..256). Run: java assets/MakeIcon.java */
public class MakeIcon {
    public static void main(String[] a) throws Exception {
        int[] sizes = {16, 24, 32, 48, 64, 128, 256};
        byte[][] pngs = new byte[sizes.length][];
        for (int i = 0; i < sizes.length; i++) pngs[i] = png(draw(sizes[i]));
        try (DataOutputStream o = new DataOutputStream(new FileOutputStream("assets/l2studio.ico"))) {
            o.write(le16(0)); o.write(le16(1)); o.write(le16(sizes.length));
            int off = 6 + 16 * sizes.length;
            for (int i = 0; i < sizes.length; i++) {
                o.write(sizes[i] >= 256 ? 0 : sizes[i]); o.write(sizes[i] >= 256 ? 0 : sizes[i]);
                o.write(0); o.write(0); o.write(le16(1)); o.write(le16(32));
                o.write(le32(pngs[i].length)); o.write(le32(off)); off += pngs[i].length;
            }
            for (byte[] p : pngs) o.write(p);
        }
        ImageIO.write(draw(256), "png", new File("assets/l2studio-256.png"));
    }
    static BufferedImage draw(int s) {
        BufferedImage b = new BufferedImage(s, s, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = b.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        float r = s * 0.22f;
        g.setPaint(new GradientPaint(0, 0, new Color(0xF2D38A), s, s, new Color(0xB8924A)));
        g.fill(new java.awt.geom.RoundRectangle2D.Float(0, 0, s, s, r * 2, r * 2));
        g.setColor(new Color(0x101014));
        Font f = new Font("Segoe UI", Font.BOLD, Math.round(s * 0.5f));
        g.setFont(f);
        FontMetrics fm = g.getFontMetrics();
        String t = "L2";
        g.drawString(t, (s - fm.stringWidth(t)) / 2f, (s - fm.getHeight()) / 2f + fm.getAscent());
        g.dispose();
        return b;
    }
    static byte[] png(BufferedImage i) throws IOException { ByteArrayOutputStream b = new ByteArrayOutputStream(); ImageIO.write(i, "png", b); return b.toByteArray(); }
    static byte[] le16(int v) { return new byte[]{(byte) v, (byte) (v >> 8)}; }
    static byte[] le32(int v) { return new byte[]{(byte) v, (byte) (v >> 8), (byte) (v >> 16), (byte) (v >> 24)}; }
}

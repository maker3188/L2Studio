// Copyright (C) 2026 MakerKlaus <MakerKlausDev@proton.me>
// SPDX-License-Identifier: GPL-3.0-or-later

package l2studio.tex;

import static l2studio.core.I18n.tr;

import acmi.l2.clientmod.io.UnrealPackage;
import acmi.l2.clientmod.l2tool.img.DDS;
import acmi.l2.clientmod.l2tool.img.G16;
import acmi.l2.clientmod.l2tool.img.Img;
import acmi.l2.clientmod.l2tool.img.MipMapInfo;
import acmi.l2.clientmod.l2tool.img.P8;
import acmi.l2.clientmod.l2tool.img.TGA;
import acmi.l2.clientmod.texconv.ConvertTool;
import gr.zdimensions.jsquish.Squish;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Decode/encode Unreal (L2) textures. Wraps acmi l2tool image classes + jsquish (MIT). */
public final class TexCodec {
    private TexCodec() {
    }

    public static boolean isTexture(UnrealPackage.ExportEntry e) {
        UnrealPackage.Entry<?> c = e.getObjectClass();
        return c != null && ConvertTool.isTexture(c.getObjectFullName());
    }

    public static boolean canDecode(Img.Format f) {
        return f == Img.Format.DXT1 || f == Img.Format.DXT3 || f == Img.Format.DXT5
                || f == Img.Format.RGBA8 || f == Img.Format.P8 || f == Img.Format.G16;
    }

    public static boolean canEncode(Img.Format f) {
        return f == Img.Format.DXT1 || f == Img.Format.DXT3 || f == Img.Format.DXT5 || f == Img.Format.RGBA8;
    }

    /** All mip levels as ARGB images. */
    public static BufferedImage[] decode(UnrealPackage.ExportEntry e, MipMapInfo info) throws IOException {
        byte[] raw = e.getObjectRawData();
        Img img = switch (info.format) {
            case DXT1, DXT3, DXT5 -> DDS.createFromData(raw, info);
            case RGBA8 -> TGA.createFromData(raw, info);
            case P8 -> P8.createFromData(raw, info);
            case G16 -> G16.createFromData(raw, info);
            default -> throw new IOException(tr("Формат {0} не поддерживается", info.format));
        };
        return img.getMipMaps();
    }

    public enum Mode { RGBA, RGB, ALPHA }

    public static BufferedImage applyMode(BufferedImage src, Mode mode) {
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < src.getHeight(); y++)
            for (int x = 0; x < src.getWidth(); x++) {
                int p = src.getRGB(x, y);
                out.setRGB(x, y, switch (mode) {
                    case RGBA -> p;
                    case RGB -> p | 0xFF000000;
                    case ALPHA -> {
                        int a = p >>> 24;
                        yield 0xFF000000 | (a << 16) | (a << 8) | a;
                    }
                });
            }
        return out;
    }

    public static BufferedImage scale(BufferedImage src, int w, int h) {
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setComposite(java.awt.AlphaComposite.Src); // no blending with the empty target: keeps alpha/colour exact
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.setRenderingHint(RenderingHints.KEY_ALPHA_INTERPOLATION, RenderingHints.VALUE_ALPHA_INTERPOLATION_QUALITY);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    /** Fit into box keeping proportions; never upscale. */
    public static BufferedImage fit(BufferedImage src, int box) {
        int w = src.getWidth(), h = src.getHeight();
        if (w <= box && h <= box) return src;
        double k = Math.min((double) box / w, (double) box / h);
        return scale(src, Math.max(1, (int) Math.round(w * k)), Math.max(1, (int) Math.round(h * k)));
    }

    public static byte[] png(BufferedImage img) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        ImageIO.write(img, "png", bos);
        return bos.toByteArray();
    }

    static byte[] rgba(BufferedImage argb) {
        int w = argb.getWidth(), h = argb.getHeight();
        byte[] out = new byte[w * h * 4];
        int k = 0;
        for (int y = 0; y < h; y++)
            for (int x = 0; x < w; x++) {
                int p = argb.getRGB(x, y);
                out[k++] = (byte) (p >> 16);
                out[k++] = (byte) (p >> 8);
                out[k++] = (byte) p;
                out[k++] = (byte) (p >>> 24);
            }
        return out;
    }

    /** Encode one mip level in the texture's own storage format. */
    public static byte[] encodeMip(BufferedImage argb, Img.Format format) throws IOException {
        int w = argb.getWidth(), h = argb.getHeight();
        return switch (format) {
            case DXT1, DXT3, DXT5 -> Squish.compressImage(rgba(argb), w, h, null,
                    Squish.CompressionType.valueOf(format.name()), Squish.CompressionMethod.CLUSTER_FIT);
            case RGBA8 -> {
                ByteBuffer bb = ByteBuffer.allocate(w * h * 4).order(ByteOrder.LITTLE_ENDIAN);
                for (int y = 0; y < h; y++)
                    for (int x = 0; x < w; x++)
                        bb.putInt(argb.getRGB(x, y));
                yield bb.array();
            }
            default -> throw new IOException(tr("Замена для формата {0} не поддерживается (только DXT1/DXT3/DXT5/RGBA8)", format));
        };
    }

    /** Build all mip payloads for a replacement image; checks proportions and exact sizes. */
    public static byte[][] buildMips(BufferedImage src, MipMapInfo info) throws IOException {
        if (src.getWidth() != info.width || src.getHeight() != info.height) {
            double ra = (double) src.getWidth() / src.getHeight(), rb = (double) info.width / info.height;
            if (Math.abs(ra - rb) > 0.01)
                throw new IOException(tr("Картинка {0}×{1}, а текстура {2}×{3} — другие пропорции. Подгоните картинку.", src.getWidth(), src.getHeight(), info.width, info.height));
        }
        byte[][] mips = new byte[info.offsets.length][];
        for (int i = 0; i < mips.length; i++) {
            int w = Math.max(info.width >> i, 1), h = Math.max(info.height >> i, 1);
            BufferedImage level = (src.getWidth() == w && src.getHeight() == h) ? toArgb(src) : scale(src, w, h);
            mips[i] = encodeMip(level, info.format);
            if (mips[i].length != info.sizes[i])
                throw new IOException(tr("Mip {0}: размер {1} ≠ {2}", i, mips[i].length, info.sizes[i]));
        }
        return mips;
    }

    /** Exact pixel copy into non-premultiplied ARGB (no Graphics2D rounding). */
    static BufferedImage toArgb(BufferedImage src) {
        if (src.getType() == BufferedImage.TYPE_INT_ARGB) return src;
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        int[] row = new int[src.getWidth()];
        for (int y = 0; y < src.getHeight(); y++) {
            src.getRGB(0, y, row.length, 1, row, 0, row.length);
            out.setRGB(0, y, row.length, 1, row, 0, row.length);
        }
        return out;
    }
}

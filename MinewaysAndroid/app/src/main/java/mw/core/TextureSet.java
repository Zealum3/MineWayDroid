package mw.core;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/**
 * Block textures read from a resource pack or a Minecraft client .jar (assets/minecraft/textures/block/*.png).
 * Keys: "name" = the plain texture; "name#RRGGBB" = multiplied by a tint; "grass_block_side%RRGGBB" = side + tinted overlay.
 */
public final class TextureSet {
    private final Map<String, byte[]> raw = new HashMap<>();
    private final Map<String, Png.Image> cache = new HashMap<>();

    public int size() { return raw.size(); }
    public boolean has(String name) { return raw.containsKey(name); }
    public void putRaw(String name, byte[] png) { raw.put(name, png); }

    public static TextureSet fromZip(InputStream in) throws IOException {
        TextureSet ts = new TextureSet();
        try (ZipInputStream z = new ZipInputStream(in)) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                String n = e.getName().replace('\\', '/');
                if (e.isDirectory() || !n.endsWith(".png")) continue;
                int i = n.indexOf("textures/block/");
                if (i < 0 || !(i == 0 || n.startsWith("assets/minecraft/"))) continue;
                String rest = n.substring(i + 15);
                if (rest.indexOf('/') >= 0) continue;
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] t = new byte[8192]; int k;
                while ((k = z.read(t)) > 0) b.write(t, 0, k);
                ts.raw.put(rest.substring(0, rest.length() - 4), b.toByteArray());
            }
        }
        return ts;
    }

    /** Decoded image for a key (see class doc); null if unavailable. Animated strips are cut to the first frame. */
    public synchronized Png.Image get(String key) {
        Png.Image im = cache.get(key);
        if (im != null) return im;
        try {
            int pc = key.indexOf('%'), ph = key.indexOf('#');
            if (pc > 0) {
                Png.Image side = get(key.substring(0, pc)), ov = get(key.substring(0, pc) + "_overlay");
                if (side == null) return null;
                int[] px = side.argb.clone();
                if (ov != null && ov.w == side.w) {
                    int tint = (int) Long.parseLong(key.substring(pc + 1), 16);
                    for (int i = 0; i < px.length && i < ov.argb.length; i++) {
                        int o = multiply(ov.argb[i], tint);
                        int a = o >>> 24;
                        if (a == 0) continue;
                        px[i] = blend(px[i], o);
                    }
                }
                im = new Png.Image(side.w, side.h, px);
            } else if (ph > 0) {
                Png.Image base = get(key.substring(0, ph));
                if (base == null) return null;
                int tint = (int) Long.parseLong(key.substring(ph + 1), 16);
                int[] px = new int[base.argb.length];
                for (int i = 0; i < px.length; i++) px[i] = multiply(base.argb[i], tint);
                im = new Png.Image(base.w, base.h, px);
            } else {
                byte[] b = raw.get(key);
                if (b == null) return null;
                im = Png.decode(b);
                if (im.h > im.w && im.h % im.w == 0) im = new Png.Image(im.w, im.w, Arrays.copyOf(im.argb, im.w * im.w));
            }
        } catch (Exception ex) { return null; }
        cache.put(key, im);
        return im;
    }

    private static int multiply(int argb, int rgb) {
        int a = argb >>> 24;
        int r = ((argb >> 16) & 255) * ((rgb >> 16) & 255) / 255, g = ((argb >> 8) & 255) * ((rgb >> 8) & 255) / 255, b = (argb & 255) * (rgb & 255) / 255;
        return a << 24 | r << 16 | g << 8 | b;
    }

    private static int blend(int dst, int src) {
        int a = src >>> 24;
        int r = (((src >> 16) & 255) * a + ((dst >> 16) & 255) * (255 - a)) / 255;
        int g = (((src >> 8) & 255) * a + ((dst >> 8) & 255) * (255 - a)) / 255;
        int b = ((src & 255) * a + (dst & 255) * (255 - a)) / 255;
        return 0xFF000000 | r << 16 | g << 8 | b;
    }
}

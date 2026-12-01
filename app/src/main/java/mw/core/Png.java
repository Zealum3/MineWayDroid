package mw.core;

import java.io.*;
import java.util.zip.*;

/** Small dependency-free PNG decoder (non-interlaced) and encoder (RGBA8). */
public final class Png {
    private Png() {}

    public static final class Image {
        public final int w, h;
        public final int[] argb;
        public Image(int w, int h, int[] argb) { this.w = w; this.h = h; this.argb = argb; }
        public boolean hasAlpha() { for (int p : argb) if ((p >>> 24) < 250) return true; return false; }
    }

    public static Image decode(byte[] d) throws IOException {
        if (d.length < 33 || (d[1] & 255) != 'P') throw new IOException("not a PNG");
        int pos = 8, w = 0, h = 0, depth = 8, ctype = 6, interlace = 0;
        byte[] plte = null, trns = null;
        ByteArrayOutputStream idat = new ByteArrayOutputStream();
        while (pos + 8 <= d.length) {
            int len = ((d[pos] & 255) << 24) | ((d[pos + 1] & 255) << 16) | ((d[pos + 2] & 255) << 8) | (d[pos + 3] & 255);
            String type = new String(d, pos + 4, 4, "US-ASCII");
            int off = pos + 8;
            if (type.equals("IHDR")) {
                w = i32(d, off); h = i32(d, off + 4); depth = d[off + 8] & 255; ctype = d[off + 9] & 255; interlace = d[off + 12] & 255;
            } else if (type.equals("PLTE")) { plte = java.util.Arrays.copyOfRange(d, off, off + len); }
            else if (type.equals("tRNS")) { trns = java.util.Arrays.copyOfRange(d, off, off + len); }
            else if (type.equals("IDAT")) idat.write(d, off, len);
            else if (type.equals("IEND")) break;
            pos = off + len + 4;
        }
        if (interlace != 0) throw new IOException("interlaced PNG not supported");
        if (w <= 0 || h <= 0 || w * (long) h > 64_000_000L) throw new IOException("bad PNG size");
        int ch = ctype == 0 ? 1 : ctype == 2 ? 3 : ctype == 3 ? 1 : ctype == 4 ? 2 : 4;
        int bitsPP = ch * depth, bpp = Math.max(1, bitsPP / 8);
        int stride = (w * bitsPP + 7) / 8;
        byte[] raw = Nbt.inflate(idat.toByteArray(), 0, idat.size(), false);
        byte[] cur = new byte[stride], prev = new byte[stride];
        int[] out = new int[w * h];
        int rp = 0;
        for (int y = 0; y < h; y++) {
            int f = raw[rp++] & 255;
            System.arraycopy(raw, rp, cur, 0, stride); rp += stride;
            for (int i = 0; i < stride; i++) {
                int a = i >= bpp ? cur[i - bpp] & 255 : 0, b = prev[i] & 255, c = i >= bpp ? prev[i - bpp] & 255 : 0;
                int x = cur[i] & 255;
                switch (f) {
                    case 1: x += a; break;
                    case 2: x += b; break;
                    case 3: x += (a + b) >> 1; break;
                    case 4: { int p = a + b - c, pa = Math.abs(p - a), pb = Math.abs(p - b), pc = Math.abs(p - c);
                        x += (pa <= pb && pa <= pc) ? a : (pb <= pc ? b : c); break; }
                    default: break;
                }
                cur[i] = (byte) x;
            }
            for (int x = 0; x < w; x++) out[y * w + x] = pixel(cur, x, ctype, depth, plte, trns);
            byte[] t = prev; prev = cur; cur = t;
        }
        return new Image(w, h, out);
    }

    private static int i32(byte[] d, int o) { return ((d[o] & 255) << 24) | ((d[o + 1] & 255) << 16) | ((d[o + 2] & 255) << 8) | (d[o + 3] & 255); }

    private static int sample(byte[] row, int idx, int depth) {
        if (depth == 8) return row[idx] & 255;
        if (depth == 16) return row[idx * 2] & 255;
        int perByte = 8 / depth, b = row[idx / perByte] & 255, shift = 8 - depth * (idx % perByte + 1);
        return (b >> shift) & ((1 << depth) - 1);
    }

    private static int pixel(byte[] row, int x, int ctype, int depth, byte[] plte, byte[] trns) {
        switch (ctype) {
            case 0: { int g = sample(row, x, depth); if (depth < 8) g = g * 255 / ((1 << depth) - 1); return 0xFF000000 | g << 16 | g << 8 | g; }
            case 2: return 0xFF000000 | sample(row, x * 3, depth) << 16 | sample(row, x * 3 + 1, depth) << 8 | sample(row, x * 3 + 2, depth);
            case 3: { int i = sample(row, x, depth); int a = trns != null && i < trns.length ? trns[i] & 255 : 255;
                if (plte == null || i * 3 + 2 >= plte.length) return 0;
                return a << 24 | (plte[i * 3] & 255) << 16 | (plte[i * 3 + 1] & 255) << 8 | (plte[i * 3 + 2] & 255); }
            case 4: { int g = sample(row, x * 2, depth), a = sample(row, x * 2 + 1, depth); return a << 24 | g << 16 | g << 8 | g; }
            default: return sample(row, x * 4 + 3, depth) << 24 | sample(row, x * 4, depth) << 16 | sample(row, x * 4 + 1, depth) << 8 | sample(row, x * 4 + 2, depth);
        }
    }

    public static byte[] encode(int w, int h, int[] argb) throws IOException {
        byte[] raw = new byte[(w * 4 + 1) * h];
        int p = 0;
        for (int y = 0; y < h; y++) {
            raw[p++] = 0;
            for (int x = 0; x < w; x++) {
                int c = argb[y * w + x];
                raw[p++] = (byte) (c >> 16); raw[p++] = (byte) (c >> 8); raw[p++] = (byte) c; raw[p++] = (byte) (c >>> 24);
            }
        }
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(new byte[] {(byte) 137, 'P', 'N', 'G', 13, 10, 26, 10});
        byte[] ihdr = new byte[13];
        put32(ihdr, 0, w); put32(ihdr, 4, h); ihdr[8] = 8; ihdr[9] = 6;
        chunk(o, "IHDR", ihdr);
        chunk(o, "IDAT", Nbt.zlib(raw));
        chunk(o, "IEND", new byte[0]);
        return o.toByteArray();
    }

    private static void put32(byte[] b, int o, int v) { b[o] = (byte) (v >> 24); b[o + 1] = (byte) (v >> 16); b[o + 2] = (byte) (v >> 8); b[o + 3] = (byte) v; }

    private static void chunk(OutputStream o, String type, byte[] data) throws IOException {
        byte[] l = new byte[4]; put32(l, 0, data.length);
        o.write(l);
        byte[] t = type.getBytes("US-ASCII");
        o.write(t); o.write(data);
        CRC32 c = new CRC32(); c.update(t); c.update(data);
        put32(l, 0, (int) c.getValue()); o.write(l);
    }
}

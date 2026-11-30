package mw.core;

import java.util.Arrays;

/** Growable byte buffer with big/little-endian writers. */
public final class Out {
    public byte[] buf;
    public int len;
    public final boolean le;

    public Out(boolean littleEndian) { this(littleEndian, 256); }
    public Out(boolean littleEndian, int cap) { le = littleEndian; buf = new byte[Math.max(16, cap)]; }

    private void ensure(int n) {
        if (len + n > buf.length) buf = Arrays.copyOf(buf, Math.max(buf.length * 2, len + n));
    }
    public Out u8(int v) { ensure(1); buf[len++] = (byte) v; return this; }
    public Out i16(int v) {
        ensure(2);
        if (le) { buf[len++] = (byte) v; buf[len++] = (byte) (v >> 8); }
        else { buf[len++] = (byte) (v >> 8); buf[len++] = (byte) v; }
        return this;
    }
    public Out i32(int v) {
        ensure(4);
        if (le) { for (int i = 0; i < 4; i++) buf[len++] = (byte) (v >> (8 * i)); }
        else { for (int i = 3; i >= 0; i--) buf[len++] = (byte) (v >> (8 * i)); }
        return this;
    }
    public Out i64(long v) {
        ensure(8);
        if (le) { for (int i = 0; i < 8; i++) buf[len++] = (byte) (v >> (8 * i)); }
        else { for (int i = 7; i >= 0; i--) buf[len++] = (byte) (v >> (8 * i)); }
        return this;
    }
    public Out f32(float v) { return i32(Float.floatToIntBits(v)); }
    public Out f64(double v) { return i64(Double.doubleToLongBits(v)); }
    public Out bytes(byte[] b) { return bytes(b, 0, b.length); }
    public Out bytes(byte[] b, int off, int n) { ensure(n); System.arraycopy(b, off, buf, len, n); len += n; return this; }
    public Out utf(String s) {
        byte[] b = s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        i16(b.length); return bytes(b);
    }
    public Out varint(long v) {
        while ((v & ~0x7FL) != 0) { u8((int) ((v & 0x7F) | 0x80)); v >>>= 7; }
        return u8((int) v);
    }
    public byte[] toArray() { return Arrays.copyOf(buf, len); }
}

package mw.core;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;

/**
 * Minimal NBT model. Tags are plain Java objects:
 * Byte, Short, Integer, Long, Float, Double, String, byte[], int[], long[], NList, Compound.
 * Works for Java edition (big endian) and Bedrock edition (little endian).
 */
public final class Nbt {
    private Nbt() {}

    public static final class Compound extends LinkedHashMap<String, Object> {
        public Compound set(String k, Object v) { put(k, v); return this; }
        public Compound bool(String k, boolean v) { put(k, (byte) (v ? 1 : 0)); return this; }
        public String str(String k) { Object o = get(k); return o instanceof String ? (String) o : null; }
        public int i(String k, int def) { Object o = get(k); return o instanceof Number ? ((Number) o).intValue() : def; }
        public Compound comp(String k) { Object o = get(k); return o instanceof Compound ? (Compound) o : null; }
        public NList list(String k) { Object o = get(k); return o instanceof NList ? (NList) o : null; }
        public long[] longs(String k) { Object o = get(k); return o instanceof long[] ? (long[]) o : null; }
        public Compound copy() { return (Compound) deepCopy(this); }
    }

    public static final class NList extends ArrayList<Object> {
        public NList() {}
        public NList(Collection<?> c) { super(c); }
        @SuppressWarnings("unchecked")
        public Iterable<Compound> compounds() {
            List<Compound> r = new ArrayList<>();
            for (Object o : this) if (o instanceof Compound) r.add((Compound) o);
            return r;
        }
    }

    public static Object deepCopy(Object o) {
        if (o instanceof Compound) {
            Compound c = new Compound();
            for (Map.Entry<String, Object> e : ((Compound) o).entrySet()) c.put(e.getKey(), deepCopy(e.getValue()));
            return c;
        }
        if (o instanceof NList) {
            NList l = new NList();
            for (Object x : (NList) o) l.add(deepCopy(x));
            return l;
        }
        if (o instanceof byte[]) return ((byte[]) o).clone();
        if (o instanceof int[]) return ((int[]) o).clone();
        if (o instanceof long[]) return ((long[]) o).clone();
        return o;
    }

    // ---------------------------------------------------------------- type ids
    static int typeOf(Object o) {
        if (o instanceof Byte) return 1;
        if (o instanceof Short) return 2;
        if (o instanceof Integer) return 3;
        if (o instanceof Long) return 4;
        if (o instanceof Float) return 5;
        if (o instanceof Double) return 6;
        if (o instanceof byte[]) return 7;
        if (o instanceof String) return 8;
        if (o instanceof NList) return 9;
        if (o instanceof Compound) return 10;
        if (o instanceof int[]) return 11;
        if (o instanceof long[]) return 12;
        throw new IllegalArgumentException("Unsupported NBT value: " + (o == null ? "null" : o.getClass()));
    }

    // ---------------------------------------------------------------- reading
    /** Parses a root tag (type, name, payload). Returns the root compound. */
    public static Compound read(byte[] data, boolean littleEndian) { return read(data, 0, littleEndian); }

    public static Compound read(byte[] data, int offset, boolean littleEndian) {
        ByteBuffer bb = ByteBuffer.wrap(data, offset, data.length - offset)
                .order(littleEndian ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        int t = bb.get();
        if (t != 10) throw new IllegalArgumentException("NBT root is not a compound");
        readStr(bb);
        return (Compound) readPayload(bb, 10);
    }

    private static String readStr(ByteBuffer bb) {
        int n = bb.getShort() & 0xFFFF;
        String s = new String(bb.array(), bb.arrayOffset() + bb.position(), n, StandardCharsets.UTF_8);
        bb.position(bb.position() + n);
        return s;
    }

    private static Object readPayload(ByteBuffer bb, int t) {
        switch (t) {
            case 1: return bb.get();
            case 2: return bb.getShort();
            case 3: return bb.getInt();
            case 4: return bb.getLong();
            case 5: return bb.getFloat();
            case 6: return bb.getDouble();
            case 7: { byte[] a = new byte[bb.getInt()]; bb.get(a); return a; }
            case 8: return readStr(bb);
            case 9: {
                int et = bb.get(); int n = bb.getInt();
                NList l = new NList();
                for (int i = 0; i < n; i++) l.add(readPayload(bb, et));
                return l;
            }
            case 10: {
                Compound c = new Compound();
                while (true) {
                    int ct = bb.get();
                    if (ct == 0) break;
                    String name = readStr(bb);
                    c.put(name, readPayload(bb, ct));
                }
                return c;
            }
            case 11: { int[] a = new int[bb.getInt()]; for (int i = 0; i < a.length; i++) a[i] = bb.getInt(); return a; }
            case 12: { long[] a = new long[bb.getInt()]; for (int i = 0; i < a.length; i++) a[i] = bb.getLong(); return a; }
            default: throw new IllegalArgumentException("Bad NBT tag type " + t);
        }
    }

    // ---------------------------------------------------------------- writing
    public static byte[] write(Compound root, String rootName, boolean littleEndian) {
        Out o = new Out(littleEndian, 1024);
        writeTo(o, root, rootName);
        return o.toArray();
    }

    public static void writeTo(Out o, Compound root, String rootName) {
        o.u8(10).utf(rootName);
        writePayload(o, root);
    }

    private static void writePayload(Out o, Object v) {
        switch (typeOf(v)) {
            case 1: o.u8((Byte) v); break;
            case 2: o.i16((Short) v); break;
            case 3: o.i32((Integer) v); break;
            case 4: o.i64((Long) v); break;
            case 5: o.f32((Float) v); break;
            case 6: o.f64((Double) v); break;
            case 7: { byte[] a = (byte[]) v; o.i32(a.length).bytes(a); break; }
            case 8: o.utf((String) v); break;
            case 9: {
                NList l = (NList) v;
                int et = l.isEmpty() ? 0 : typeOf(l.get(0));
                o.u8(et).i32(l.size());
                for (Object x : l) writePayload(o, x);
                break;
            }
            case 10: {
                for (Map.Entry<String, Object> e : ((Compound) v).entrySet()) {
                    o.u8(typeOf(e.getValue())).utf(e.getKey());
                    writePayload(o, e.getValue());
                }
                o.u8(0);
                break;
            }
            case 11: { int[] a = (int[]) v; o.i32(a.length); for (int x : a) o.i32(x); break; }
            case 12: { long[] a = (long[]) v; o.i32(a.length); for (long x : a) o.i64(x); break; }
        }
    }

    // ---------------------------------------------------------------- compression helpers
    public static byte[] gzip(byte[] d) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(d.length / 2 + 64);
        try (GZIPOutputStream g = new GZIPOutputStream(b)) { g.write(d); }
        return b.toByteArray();
    }

    public static byte[] zlib(byte[] d) {
        Deflater df = new Deflater(6);
        df.setInput(d); df.finish();
        ByteArrayOutputStream b = new ByteArrayOutputStream(d.length / 2 + 64);
        byte[] tmp = new byte[8192];
        while (!df.finished()) { int n = df.deflate(tmp); b.write(tmp, 0, n); }
        df.end();
        return b.toByteArray();
    }

    public static byte[] inflate(byte[] d, int off, int len, boolean gz) throws IOException {
        InputStream in = new ByteArrayInputStream(d, off, len);
        in = gz ? new GZIPInputStream(in) : new InflaterInputStream(in);
        ByteArrayOutputStream b = new ByteArrayOutputStream(len * 4);
        byte[] tmp = new byte[16384];
        int n;
        while ((n = in.read(tmp)) > 0) b.write(tmp, 0, n);
        return b.toByteArray();
    }
}

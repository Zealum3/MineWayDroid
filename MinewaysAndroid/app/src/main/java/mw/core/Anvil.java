package mw.core;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.SeekableByteChannel;
import java.util.*;

/** Region (.mca) reading and chunk NBT decoding for Java edition 1.13 and newer. */
public final class Anvil {
    private Anvil() {}

    public static final class UnsupportedChunk extends IOException {
        public UnsupportedChunk(String m) { super(m); }
    }

    /** One open region file; only the 8 KiB header is kept in memory. */
    public static final class Region implements AutoCloseable {
        private final SeekableByteChannel ch;
        private final int[] loc = new int[1024];
        public Region(SeekableByteChannel ch) throws IOException {
            this.ch = ch;
            ByteBuffer h = ByteBuffer.allocate(4096).order(ByteOrder.BIG_ENDIAN);
            ch.position(0);
            while (h.hasRemaining()) if (ch.read(h) < 0) break;
            h.flip();
            for (int i = 0; i < 1024 && h.remaining() >= 4; i++) loc[i] = h.getInt();
        }
        public boolean has(int lx, int lz) { return loc[lx + lz * 32] != 0; }

        /** Decompressed chunk NBT, or null when absent. */
        public synchronized byte[] read(int lx, int lz) throws IOException {
            int l = loc[lx + lz * 32];
            if (l == 0) return null;
            long off = (long) (l >>> 8) * 4096L;
            int sectors = l & 0xFF;
            ByteBuffer b = ByteBuffer.allocate(Math.max(sectors, 1) * 4096);
            ch.position(off);
            while (b.hasRemaining()) if (ch.read(b) < 0) break;
            b.flip();
            if (b.remaining() < 5) return null;
            int len = b.getInt();
            int comp = b.get() & 0xFF;
            if (len <= 1) return null;
            if (len - 1 > b.remaining()) throw new IOException("chunk overruns its sectors (external .mcc not supported)");
            if ((comp & 0x80) != 0) throw new UnsupportedChunk("external chunk (.mcc) not supported");
            int p = b.arrayOffset() + b.position();
            switch (comp) {
                case 1: return Nbt.inflate(b.array(), p, len - 1, true);
                case 2: return Nbt.inflate(b.array(), p, len - 1, false);
                case 3: return Arrays.copyOfRange(b.array(), p, p + len - 1);
                default: throw new UnsupportedChunk("chunk compression type " + comp + " (LZ4) is not supported");
            }
        }
        @Override public void close() throws IOException { ch.close(); }
    }

    /** Decodes chunk NBT. Returns null for chunks that are not fully generated. */
    public static ChunkData parse(byte[] nbt) throws IOException {
        Nbt.Compound root = Nbt.read(nbt, false);
        int dv = root.i("DataVersion", 0);
        Nbt.Compound level = root.comp("Level");
        boolean modern = level == null;
        Nbt.Compound src = modern ? root : level;
        String status = src.str(modern ? "Status" : "Status");
        if (status != null && !status.endsWith("full") && !status.endsWith("fullchunk")) return null;
        if (dv != 0 && dv < 1444) throw new UnsupportedChunk("world is older than Minecraft 1.13 (numeric block ids)");
        int cx = src.i("xPos", 0), cz = src.i("zPos", 0);
        ChunkData cd = new ChunkData(cx, cz, dv);
        Nbt.NList secs = src.list(modern ? "sections" : "Sections");
        if (secs != null) {
            for (Nbt.Compound s : secs.compounds()) {
                int sy = ((Number) s.get("Y")).byteValue();
                BlockState[] pal; long[] data;
                Nbt.Compound biomes = null;
                if (modern) {
                    Nbt.Compound bs = s.comp("block_states");
                    if (bs == null) continue;
                    pal = palette(bs.list("palette"));
                    data = bs.longs("data");
                    biomes = s.comp("biomes");
                } else {
                    if (s.get("Palette") == null) {
                        if (s.get("Blocks") != null) throw new UnsupportedChunk("pre-1.13 chunk format");
                        continue;
                    }
                    pal = palette(s.list("Palette"));
                    data = s.longs("BlockStates");
                }
                if (pal.length == 0) continue;
                short[] idx = null;
                if (pal.length > 1 && data != null) {
                    int bits = Math.max(4, 32 - Integer.numberOfLeadingZeros(pal.length - 1));
                    boolean packed = dv != 0 && dv < 2529 && !modern;   // 1.13-1.15: values may straddle longs
                    idx = unpack(data, bits, packed);
                }
                cd.put(new ChunkData.Section(sy, pal, idx, biomes));
            }
        }
        Nbt.NList be = src.list(modern ? "block_entities" : "TileEntities");
        if (be != null) for (Nbt.Compound c : be.compounds()) cd.blockEntities.add(c);
        return cd;
    }

    private static BlockState[] palette(Nbt.NList l) {
        if (l == null) return new BlockState[0];
        BlockState[] r = new BlockState[l.size()];
        for (int i = 0; i < r.length; i++) {
            Nbt.Compound c = (Nbt.Compound) l.get(i);
            Map<String, String> p = null;
            Nbt.Compound pc = c.comp("Properties");
            if (pc != null) {
                p = new TreeMap<>();
                for (Map.Entry<String, Object> e : pc.entrySet()) p.put(e.getKey(), String.valueOf(e.getValue()));
            }
            r[i] = BlockState.of(c.str("Name"), p);
        }
        return r;
    }

    static short[] unpack(long[] data, int bits, boolean straddle) {
        short[] out = new short[4096];
        long mask = (1L << bits) - 1;
        if (!straddle) {
            int per = 64 / bits;
            for (int i = 0; i < 4096; i++) {
                int w = i / per;
                if (w >= data.length) break;
                out[i] = (short) ((data[w] >>> ((i % per) * bits)) & mask);
            }
        } else {
            for (int i = 0; i < 4096; i++) {
                long bit = (long) i * bits;
                int w = (int) (bit >>> 6), o = (int) (bit & 63);
                if (w >= data.length) break;
                long v = data[w] >>> o;
                if (o + bits > 64 && w + 1 < data.length) v |= data[w + 1] << (64 - o);
                out[i] = (short) (v & mask);
            }
        }
        return out;
    }

    /** Packs 4096 palette indices without straddling (1.16+ layout). Returns null if palette has one entry. */
    public static long[] pack(short[] idx, int paletteSize, int minBits) {
        if (paletteSize <= 1) return null;
        int bits = Math.max(minBits, 32 - Integer.numberOfLeadingZeros(paletteSize - 1));
        int per = 64 / bits;
        long[] out = new long[(4096 + per - 1) / per];
        for (int i = 0; i < 4096; i++) out[i / per] |= ((long) idx[i]) << ((i % per) * bits);
        return out;
    }
}

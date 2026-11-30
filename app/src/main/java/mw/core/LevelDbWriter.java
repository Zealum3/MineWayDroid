package mw.core;

import java.io.IOException;
import java.io.OutputStream;

/**
 * Writes a LevelDB write-ahead log (.log) plus a matching MANIFEST. The game replays the log when it opens
 * the database, so no sorted tables are needed. Format: 32 KiB blocks, CRC32C-masked 7-byte record headers.
 */
public final class LevelDbWriter {
    private static final int BLOCK = 32768;
    private static final int[] CRC = new int[256];
    static {
        for (int i = 0; i < 256; i++) {
            int c = i;
            for (int k = 0; k < 8; k++) c = (c & 1) != 0 ? (c >>> 1) ^ 0x82F63B78 : c >>> 1;
            CRC[i] = c;
        }
    }

    private final OutputStream log;
    private int blockOffset = 0;
    private long seq = 1;
    private Out batch;
    private int batchCount;

    public LevelDbWriter(OutputStream logStream) { this.log = logStream; newBatch(); }

    public long lastSequence() { return seq - 1; }

    private void newBatch() { batch = new Out(true, 4096); batch.i64(0).i32(0); batchCount = 0; }

    public void put(byte[] key, byte[] value) throws IOException {
        batch.u8(1).varint(key.length).bytes(key).varint(value.length).bytes(value);
        batchCount++;
        if (batch.len > (1 << 20)) flush();
    }

    /** Commits queued puts as one WriteBatch record. */
    public void flush() throws IOException {
        if (batchCount == 0) return;
        long s = seq;
        for (int i = 0; i < 8; i++) batch.buf[i] = (byte) (s >> (8 * i));
        for (int i = 0; i < 4; i++) batch.buf[8 + i] = (byte) (batchCount >> (8 * i));
        addRecord(batch.buf, batch.len);
        seq += batchCount;
        newBatch();
    }

    private static int crc(int type, byte[] d, int off, int n) {
        int c = ~0;
        c = CRC[(c ^ type) & 0xFF] ^ (c >>> 8);
        for (int i = 0; i < n; i++) c = CRC[(c ^ d[off + i]) & 0xFF] ^ (c >>> 8);
        c = ~c;
        return ((c >>> 15) | (c << 17)) + 0xa282ead8;
    }

    private void addRecord(byte[] d, int len) throws IOException { addRecord(log, d, len); }

    private void addRecord(OutputStream o, byte[] d, int len) throws IOException {
        int pos = 0, left = len;
        boolean begin = true;
        do {
            int leftover = BLOCK - blockOffset;
            if (leftover < 7) {
                if (leftover > 0) o.write(new byte[leftover]);
                blockOffset = 0; leftover = BLOCK;
            }
            int frag = Math.min(left, leftover - 7);
            boolean end = frag == left;
            int type = begin && end ? 1 : begin ? 2 : end ? 4 : 3;
            int c = crc(type, d, pos, frag);
            byte[] h = {(byte) c, (byte) (c >> 8), (byte) (c >> 16), (byte) (c >> 24), (byte) frag, (byte) (frag >> 8), (byte) type};
            o.write(h);
            o.write(d, pos, frag);
            blockOffset += 7 + frag; pos += frag; left -= frag; begin = false;
        } while (left > 0);
    }

    /** MANIFEST for a database made of the single log file number {@code logNumber}. */
    public byte[] manifest(int logNumber) throws IOException {
        Out e = new Out(true, 128);
        String cmp = "leveldb.BytewiseComparator";
        e.varint(1).varint(cmp.length()).bytes(cmp.getBytes("US-ASCII"));
        e.varint(2).varint(logNumber);
        e.varint(3).varint(logNumber + 1);
        e.varint(4).varint(Math.max(0, seq - 1));
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        LevelDbWriter tmp = new LevelDbWriter(bo);
        tmp.addRecord(bo, e.buf, e.len);
        return bo.toByteArray();
    }

    /** Bedrock chunk key: x, z (int32 LE), optional dimension, tag, optional sub-chunk index. */
    public static byte[] chunkKey(int cx, int cz, int dim, int tag, Integer subY) {
        Out k = new Out(true, 16);
        k.i32(cx).i32(cz);
        if (dim != 0) k.i32(dim);
        k.u8(tag);
        if (subY != null) k.u8(subY);
        return k.toArray();
    }
}

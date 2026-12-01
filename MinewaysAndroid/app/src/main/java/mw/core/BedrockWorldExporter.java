package mw.core;

import java.io.IOException;
import java.io.OutputStream;
import java.util.*;
import java.util.zip.*;

/**
 * Writes the selection as a Bedrock world (.mcworld = zip with level.dat + LevelDB). Chunks use the 1.18+ layout:
 * sub-chunk format 9, Data3D, Version 40. EXPERIMENTAL - see README.
 */
public final class BedrockWorldExporter {
    private BedrockWorldExporter() {}

    static final int TAG_DATA3D = 0x2B, TAG_VERSION = 0x2C, TAG_SUBCHUNK = 0x2F, TAG_FINALIZED = 0x36;
    static final int MIN_SUB = -4, MAX_SUB = 19;      // sub-chunk indices of the 1.18+ overworld

    public static void export(JavaWorld w, Selection sel, ExportOptions o, OutputStream out, Progress p) throws IOException {
        int[] sh = Exporter.shift(sel, o);
        int dim = w.dimension == JavaWorld.OVERWORLD ? 0 : w.dimension == JavaWorld.NETHER ? 1 : 2;
        int biome = dim == 0 ? 1 : dim == 1 ? 8 : 9;
        ZipOutputStream zip = new ZipOutputStream(out);
        zip.putNextEntry(new ZipEntry("db/000003.log"));
        LevelDbWriter db = new LevelDbWriter(zip);
        int total = sel.chunkCount(), done = 0;
        for (int cz = sel.minCz(); cz <= sel.maxCz(); cz++) for (int cx = sel.minCx(); cx <= sel.maxCx(); cx++) {
            if (p != null) { if (p.cancelled()) throw new IOException("Отменено"); p.update(done++, total, "Запись чанков"); }
            ChunkData c = w.chunk(cx, cz);
            if (c == null) continue;
            writeChunk(db, c, sel, cx + sh[0] / 16, cz + sh[1] / 16, dim, biome);
        }
        db.flush();
        zip.closeEntry();
        zip.putNextEntry(new ZipEntry("db/MANIFEST-000001")); zip.write(db.manifest(3)); zip.closeEntry();
        zip.putNextEntry(new ZipEntry("db/CURRENT")); zip.write("MANIFEST-000001\n".getBytes("US-ASCII")); zip.closeEntry();
        zip.putNextEntry(new ZipEntry("levelname.txt")); zip.write(o.safeName().getBytes("UTF-8")); zip.closeEntry();
        int sx = (sel.x1 + sel.x2) / 2 + sh[0], sz = (sel.z1 + sel.z2) / 2 + sh[1];
        int sy = Exporter.spawnY(w, sel, (sel.x1 + sel.x2) / 2, (sel.z1 + sel.z2) / 2);
        zip.putNextEntry(new ZipEntry("level.dat")); zip.write(levelDat(o.safeName(), sx, sy, sz)); zip.closeEntry();
        zip.finish();
    }

    private static void writeChunk(LevelDbWriter db, ChunkData c, Selection sel, int tcx, int tcz, int dim, int biome) throws IOException {
        short[] top = new short[256];
        Arrays.fill(top, (short) 0);
        boolean any = false;
        for (int sy = Math.floorDiv(Math.max(sel.y1, c.minY), 16); sy <= Math.floorDiv(Math.min(sel.y2, c.maxY), 16); sy++) {
            ChunkData.Section s = c.section(sy);
            if (s == null || s.allAir() || sy < MIN_SUB || sy > MAX_SUB) continue;
            Map<String, Integer> lookup = new HashMap<>();
            List<BedrockConverter.Block> pal = new ArrayList<>();
            pal.add(BedrockConverter.AIR); lookup.put(BedrockConverter.AIR.key, 0);
            int[] idx = new int[4096];
            boolean[] wlog = null;
            boolean has = false;
            for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) for (int y = 0; y < 16; y++) {
                int wy = sy * 16 + y;
                if (!sel.contains(c.cx * 16 + x, wy, c.cz * 16 + z)) continue;
                BlockState js = s.get(x, y, z);
                if (js.air) continue;
                BedrockConverter.Block b = BedrockConverter.convert(js);
                if (b.air && !b.waterlogged) continue;
                int bi = (x << 8) | (z << 4) | y;
                if (!b.air) {
                    Integer i = lookup.get(b.key);
                    if (i == null) { i = pal.size(); pal.add(b); lookup.put(b.key, i); }
                    idx[bi] = i;
                    has = true;
                    int h = wy + 65;
                    if (h > top[z * 16 + x]) top[z * 16 + x] = (short) h;
                }
                if (b.waterlogged) {
                    if (wlog == null) wlog = new boolean[4096];
                    wlog[bi] = true; has = true;
                    int h = wy + 65;
                    if (h > top[z * 16 + x]) top[z * 16 + x] = (short) h;
                }
            }
            if (!has) continue;
            Out sc = new Out(true, 8192);
            sc.u8(9).u8(wlog == null ? 1 : 2).u8(sy);
            storage(sc, idx, pal);
            if (wlog != null) {
                int[] wi = new int[4096];
                for (int i = 0; i < 4096; i++) wi[i] = wlog[i] ? 1 : 0;
                storage(sc, wi, Arrays.asList(BedrockConverter.AIR, BedrockConverter.WATER));
            }
            db.put(LevelDbWriter.chunkKey(tcx, tcz, dim, TAG_SUBCHUNK, sy), sc.toArray());
            any = true;
        }
        if (!any) return;
        Out d3 = new Out(true, 1 << 14);
        for (int i = 0; i < 256; i++) d3.i16(top[i]);
        for (int s = 0; s < 24; s++) {
            d3.u8((1 << 1) | 1);                       // 1 bit per entry, runtime ids
            for (int i = 0; i < 128; i++) d3.i32(0);   // 4096 entries / 32 per word
            d3.i32(2).i32(biome).i32(biome);
        }
        db.put(LevelDbWriter.chunkKey(tcx, tcz, dim, TAG_DATA3D, null), d3.toArray());
        db.put(LevelDbWriter.chunkKey(tcx, tcz, dim, TAG_VERSION, null), new byte[] {40});
        db.put(LevelDbWriter.chunkKey(tcx, tcz, dim, TAG_FINALIZED, null), new Out(true, 4).i32(2).toArray());
        db.flush();
    }

    private static void storage(Out o, int[] idx, List<BedrockConverter.Block> pal) {
        int need = Math.max(1, 32 - Integer.numberOfLeadingZeros(Math.max(1, pal.size() - 1)));
        int bits = need <= 1 ? 1 : need <= 2 ? 2 : need <= 3 ? 3 : need <= 4 ? 4 : need <= 5 ? 5 : need <= 6 ? 6 : need <= 8 ? 8 : 16;
        int per = 32 / bits, words = (4096 + per - 1) / per;
        int[] w = new int[words];
        for (int i = 0; i < 4096; i++) w[i / per] |= idx[i] << ((i % per) * bits);
        o.u8(bits << 1);
        for (int x : w) o.i32(x);
        o.i32(pal.size());
        for (BedrockConverter.Block b : pal) Nbt.writeTo(o, b.toNbt(), "");
    }

    static byte[] levelDat(String name, int sx, int sy, int sz) throws IOException {
        Nbt.Compound c = new Nbt.Compound();
        c.set("StorageVersion", 10).set("NetworkVersion", 594).set("LevelName", name).set("Generator", 2)
         .set("FlatWorldLayers", "{\"biome_id\":1,\"block_layers\":[{\"block_name\":\"minecraft:air\",\"count\":1}],"
                 + "\"encoding_version\":6,\"structure_options\":null,\"world_version\":\"version.post_1_18\"}")
         .set("GameType", 1).set("Difficulty", 0).set("SpawnX", sx).set("SpawnY", sy).set("SpawnZ", sz)
         .set("RandomSeed", 0L).set("LastPlayed", System.currentTimeMillis() / 1000).set("Time", 0L).set("Platform", 2)
         .set("WorldVersion", 1).set("NetherScale", 8).set("InventoryVersion", "1.20.10")
         .bool("commandsEnabled", true).bool("hasBeenLoadedInCreative", true).bool("spawnMobs", false)
         .bool("MultiplayerGame", true).bool("LANBroadcast", true).bool("eduOffer", false).bool("ForceGameType", false)
         .set("lastOpenedWithVersion", new Nbt.NList(Arrays.asList(1, 20, 10, 1, 0)))
         .set("MinimumCompatibleClientVersion", new Nbt.NList(Arrays.asList(1, 20, 0, 0, 0)));
        byte[] body = Nbt.write(c, "", true);
        Out h = new Out(true, body.length + 8);
        h.i32(10).i32(body.length).bytes(body);
        return h.toArray();
    }
}

package mw.core;

import java.io.IOException;
import java.io.OutputStream;
import java.util.*;
import java.util.zip.*;

/** Writes the selection as a stand-alone Java world (1.18+ chunk layout) inside a zip. */
public final class JavaWorldExporter {
    private JavaWorldExporter() {}

    static final int MIN_DATA_VERSION = 2825;   // 1.18: sections + block_states/biomes layout

    public static void export(JavaWorld w, Selection sel, ExportOptions o, OutputStream out, Progress p) throws IOException {
        int[] sh = Exporter.shift(sel, o);
        int tcx0 = Math.floorDiv(sel.x1 + sh[0], 16), tcx1 = Math.floorDiv(sel.x2 + sh[0], 16);
        int tcz0 = Math.floorDiv(sel.z1 + sh[1], 16), tcz1 = Math.floorDiv(sel.z2 + sh[1], 16);
        String root = o.safeName() + "/";
        String dim = w.dimDir.isEmpty() ? "" : w.dimDir + "/";
        int total = sel.chunkCount(), done = 0, dataVersion = MIN_DATA_VERSION;
        ZipOutputStream zip = new ZipOutputStream(out);
        for (int rz = Math.floorDiv(tcz0, 32); rz <= Math.floorDiv(tcz1, 32); rz++) {
            for (int rx = Math.floorDiv(tcx0, 32); rx <= Math.floorDiv(tcx1, 32); rx++) {
                byte[][] chunks = new byte[1024][];
                int count = 0;
                for (int lz = 0; lz < 32; lz++) for (int lx = 0; lx < 32; lx++) {
                    int tcx = rx * 32 + lx, tcz = rz * 32 + lz;
                    if (tcx < tcx0 || tcx > tcx1 || tcz < tcz0 || tcz > tcz1) continue;
                    if (p != null) { if (p.cancelled()) throw new IOException("Отменено"); p.update(done++, total, "Запись чанков"); }
                    ChunkData src = w.chunk(tcx - sh[0] / 16, tcz - sh[1] / 16);
                    if (src == null) continue;
                    Nbt.Compound c = buildChunk(src, sel, tcx, tcz, sh, Math.max(src.dataVersion, MIN_DATA_VERSION), o.blockEntities);
                    if (c == null) continue;
                    dataVersion = Math.max(dataVersion, src.dataVersion);
                    chunks[lx + lz * 32] = Nbt.zlib(Nbt.write(c, "", false));
                    count++;
                }
                if (count == 0) continue;
                zip.putNextEntry(new ZipEntry(root + dim + "region/r." + rx + "." + rz + ".mca"));
                zip.write(regionFile(chunks));
                zip.closeEntry();
            }
        }
        int cx = (sel.x1 + sel.x2) / 2 + sh[0], cz = (sel.z1 + sel.z2) / 2 + sh[1];
        int sy = Exporter.spawnY(w, sel, (sel.x1 + sel.x2) / 2, (sel.z1 + sel.z2) / 2);
        zip.putNextEntry(new ZipEntry(root + "level.dat"));
        zip.write(Nbt.gzip(Nbt.write(levelDat(o.safeName(), dataVersion, cx, sy, cz, !w.newLayout), "", false)));
        zip.closeEntry();
        if (w.newLayout) {   // 26.1+: world generator settings live in a data file
            Nbt.Compound g = genSettings();
            g.remove("generate_features"); g.bool("generate_structures", false);
            zip.putNextEntry(new ZipEntry(root + "data/minecraft/world_gen_settings.dat"));
            zip.write(Nbt.gzip(Nbt.write(new Nbt.Compound().set("data", g).set("DataVersion", dataVersion), "", false)));
            zip.closeEntry();
        }
        zip.finish();
    }

    static byte[] regionFile(byte[][] chunks) {
        Out body = new Out(false, 1 << 16);
        int[] loc = new int[1024];
        int sector = 2;
        for (int i = 0; i < 1024; i++) {
            if (chunks[i] == null) continue;
            int len = chunks[i].length + 1;
            int sectors = (len + 4 + 4095) / 4096;
            loc[i] = (sector << 8) | sectors;
            body.i32(len).u8(2).bytes(chunks[i]);
            for (int pad = len + 4; pad < sectors * 4096; pad++) body.u8(0);
            sector += sectors;
        }
        Out h = new Out(false, 8192 + body.len);
        for (int i = 0; i < 1024; i++) h.i32(loc[i]);
        int now = (int) (System.currentTimeMillis() / 1000);
        for (int i = 0; i < 1024; i++) h.i32(chunks[i] == null ? 0 : now);
        h.bytes(body.buf, 0, body.len);
        return h.toArray();
    }

    static Nbt.Compound buildChunk(ChunkData c, Selection sel, int tcx, int tcz, int[] sh, int dv, boolean entities) {
        Nbt.NList sections = new Nbt.NList();
        int dx = sh[0], dz = sh[1];
        for (int sy = Math.floorDiv(Math.max(sel.y1, c.minY), 16); sy <= Math.floorDiv(Math.min(sel.y2, c.maxY), 16); sy++) {
            ChunkData.Section s = c.section(sy);
            if (s == null || s.allAir()) continue;
            Map<BlockState, Integer> lookup = new HashMap<>();
            List<BlockState> pal = new ArrayList<>();
            pal.add(BlockState.AIR); lookup.put(BlockState.AIR, 0);
            short[] idx = new short[4096];
            boolean any = false;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                int wy = sy * 16 + y;
                if (!sel.contains(c.cx * 16 + x, wy, c.cz * 16 + z)) continue;
                BlockState b = s.get(x, y, z);
                if (b.air) continue;
                Integer i = lookup.get(b);
                if (i == null) { i = pal.size(); pal.add(b); lookup.put(b, i); }
                idx[(y << 8) | (z << 4) | x] = i.shortValue();
                any = true;
            }
            if (!any) continue;
            Nbt.NList pl = new Nbt.NList();
            for (BlockState b : pal) {
                Nbt.Compound e = new Nbt.Compound().set("Name", b.name);
                if (!b.props.isEmpty()) {
                    Nbt.Compound pc = new Nbt.Compound();
                    for (Map.Entry<String, String> kv : b.props.entrySet()) pc.put(kv.getKey(), kv.getValue());
                    e.set("Properties", pc);
                }
                pl.add(e);
            }
            Nbt.Compound bs = new Nbt.Compound().set("palette", pl);
            long[] data = Anvil.pack(idx, pal.size(), 4);
            if (data != null) bs.set("data", data);
            Nbt.Compound biomes = s.biomes != null ? s.biomes.copy()
                    : new Nbt.Compound().set("palette", new Nbt.NList(Collections.singletonList("minecraft:plains")));
            sections.add(new Nbt.Compound().set("Y", (byte) sy).set("block_states", bs).set("biomes", biomes));
        }
        if (sections.isEmpty()) return null;
        Nbt.NList bes = new Nbt.NList();
        if (entities) for (Nbt.Compound be : c.blockEntities) {
            int bx = be.i("x", Integer.MIN_VALUE), by = be.i("y", 0), bz = be.i("z", 0);
            if (!sel.contains(bx, by, bz)) continue;
            Nbt.Compound k = be.copy();
            k.put("x", bx + dx); k.put("z", bz + dz);
            k.remove("keepPacked");
            bes.add(k);
        }
        Nbt.Compound root = new Nbt.Compound();
        root.set("DataVersion", dv).set("xPos", tcx).set("zPos", tcz).set("yPos", -4)
            .set("Status", "minecraft:full").set("LastUpdate", 0L).set("InhabitedTime", 0L)
            .set("sections", sections).set("block_entities", bes);
        return root;
    }

    static Nbt.Compound genSettings() {
        Nbt.Compound flat = new Nbt.Compound().set("biome", "minecraft:the_void").bool("features", false).bool("lakes", false)
            .set("layers", new Nbt.NList(Collections.singletonList(new Nbt.Compound().set("block", "minecraft:air").set("height", 1))))
            .set("structure_overrides", new Nbt.NList());
        Nbt.Compound dims = new Nbt.Compound();
        dims.set("minecraft:overworld", new Nbt.Compound().set("type", "minecraft:overworld")
            .set("generator", new Nbt.Compound().set("type", "minecraft:flat").set("settings", flat)));
        dims.set("minecraft:the_nether", new Nbt.Compound().set("type", "minecraft:the_nether")
            .set("generator", new Nbt.Compound().set("type", "minecraft:noise").set("settings", "minecraft:nether")
                .set("biome_source", new Nbt.Compound().set("type", "minecraft:multi_noise").set("preset", "minecraft:nether"))));
        dims.set("minecraft:the_end", new Nbt.Compound().set("type", "minecraft:the_end")
            .set("generator", new Nbt.Compound().set("type", "minecraft:noise").set("settings", "minecraft:end")
                .set("biome_source", new Nbt.Compound().set("type", "minecraft:the_end"))));
        return new Nbt.Compound().set("seed", 0L).bool("generate_features", false).bool("bonus_chest", false)
            .set("dimensions", dims);
    }

    static Nbt.Compound levelDat(String name, int dataVersion, int sx, int sy, int sz, boolean withGenSettings) {
        Nbt.Compound d = new Nbt.Compound();
        d.set("version", 19133).set("DataVersion", dataVersion).set("LevelName", name)
         .set("SpawnX", sx).set("SpawnY", sy).set("SpawnZ", sz).set("GameType", 1)
         .bool("allowCommands", true).bool("hardcore", false).set("Difficulty", (byte) 0).bool("initialized", true)
         .bool("raining", false).bool("thundering", false).set("Time", 0L).set("DayTime", 6000L)
         .set("LastPlayed", System.currentTimeMillis()).bool("WasModded", false)
         .set("Version", new Nbt.Compound().set("Id", dataVersion).set("Name", "Mineways Android").bool("Snapshot", false));
        if (withGenSettings) d.set("WorldGenSettings", genSettings());
        return new Nbt.Compound().set("Data", d);
    }
}

package mw.core;

import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;

/** JVM self-test: builds a synthetic world, renders the map, runs all exporters and re-reads their output. */
public class SelfTest {
    static int fails = 0;
    static void check(boolean ok, String msg) { System.out.println((ok ? "PASS " : "FAIL ") + msg); if (!ok) fails++; }

    // ------------------------------------------------------------ synthetic world
    static int height(int x, int z) { return 60 + (int) (6 * Math.sin(x / 9.0) + 4 * Math.cos(z / 7.0)); }

    static BlockState terrain(int x, int y, int z) {
        int h = height(x, z);
        boolean pond = (x - 20) * (x - 20) + (z - 24) * (z - 24) < 36;
        int hh = pond ? 55 : h;
        if (y > hh) {
            if (pond && y <= 58) return BlockState.parse("minecraft:water[level=0]");
            if (x == 40 && z == 40 && y <= hh + 5) return BlockState.parse("minecraft:oak_log[axis=y]");
            if (Math.abs(x - 40) <= 2 && Math.abs(z - 40) <= 2 && y > hh + 3 && y <= hh + 6) return BlockState.parse("minecraft:oak_leaves[distance=1,persistent=false]");
            if (x == 30 && z == 30 && y == hh + 1) return BlockState.parse("minecraft:oak_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]");
            if (x == 31 && z == 30 && y == hh + 1) return BlockState.parse("minecraft:oak_slab[type=double,waterlogged=false]");
            if (x == 32 && z == 30 && y == hh + 1) return BlockState.parse("minecraft:chest[facing=north,type=single,waterlogged=false]");
            return BlockState.AIR;
        }
        if (y == hh) return pond ? BlockState.parse("minecraft:sand") : BlockState.parse("minecraft:grass_block[snowy=false]");
        if (y > hh - 4) return BlockState.parse("minecraft:dirt");
        if (y == -64) return BlockState.parse("minecraft:bedrock");
        return (x * 7 + y * 3 + z * 5) % 41 == 0 ? BlockState.parse("minecraft:iron_ore") : BlockState.parse("minecraft:stone");
    }

    static Nbt.Compound modernChunk(int cx, int cz) {
        Nbt.NList secs = new Nbt.NList();
        for (int sy = -4; sy <= 6; sy++) {
            List<BlockState> pal = new ArrayList<>(); Map<BlockState, Integer> look = new HashMap<>();
            short[] idx = new short[4096];
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                BlockState b = terrain(cx * 16 + x, sy * 16 + y, cz * 16 + z);
                Integer i = look.get(b);
                if (i == null) { i = pal.size(); pal.add(b); look.put(b, i); }
                idx[(y << 8) | (z << 4) | x] = i.shortValue();
            }
            Nbt.NList pl = new Nbt.NList();
            for (BlockState b : pal) {
                Nbt.Compound e = new Nbt.Compound().set("Name", b.name);
                if (!b.props.isEmpty()) { Nbt.Compound pc = new Nbt.Compound(); b.props.forEach(pc::put); e.set("Properties", pc); }
                pl.add(e);
            }
            Nbt.Compound bs = new Nbt.Compound().set("palette", pl);
            long[] d = Anvil.pack(idx, pal.size(), 4);
            if (d != null) bs.set("data", d);
            secs.add(new Nbt.Compound().set("Y", (byte) sy).set("block_states", bs)
                .set("biomes", new Nbt.Compound().set("palette", new Nbt.NList(Arrays.asList("minecraft:plains")))));
        }
        Nbt.NList bes = new Nbt.NList();
        if (cx == 1 && cz == 1) bes.add(new Nbt.Compound().set("id", "minecraft:chest").set("x", 32).set("y", height(32, 30) + 1).set("z", 30)
            .set("Items", new Nbt.NList()));
        return new Nbt.Compound().set("DataVersion", 3465).set("xPos", cx).set("zPos", cz).set("yPos", -4)
            .set("Status", "minecraft:full").set("sections", secs).set("block_entities", bes);
    }

    /** 1.14-style chunk: Level wrapper, bit-packing that straddles longs (DataVersion 1976). */
    static Nbt.Compound legacyChunk(int cx, int cz) {
        Nbt.NList secs = new Nbt.NList();
        BlockState[] pal = {BlockState.AIR, BlockState.parse("minecraft:stone"), BlockState.parse("minecraft:dirt"),
            BlockState.parse("minecraft:gold_block"), BlockState.parse("minecraft:glass")};
        short[] idx = new short[4096];
        for (int i = 0; i < 4096; i++) idx[i] = (short) ((i / 256 < 3) ? 1 + (i % 4 == 0 ? 2 : 0) : (i / 256 == 3 ? 2 : 0));
        int bits = 4;
        long[] data = new long[4096 * bits / 64];
        for (int i = 0; i < 4096; i++) {
            long bit = (long) i * bits; int w = (int) (bit >>> 6), o = (int) (bit & 63);
            data[w] |= ((long) idx[i]) << o;
            if (o + bits > 64) data[w + 1] |= ((long) idx[i]) >>> (64 - o);
        }
        Nbt.NList pl = new Nbt.NList();
        for (BlockState b : pal) pl.add(new Nbt.Compound().set("Name", b.name));
        secs.add(new Nbt.Compound().set("Y", (byte) 0).set("Palette", pl).set("BlockStates", data));
        Nbt.Compound level = new Nbt.Compound().set("xPos", cx).set("zPos", cz).set("Status", "full").set("Sections", secs)
            .set("TileEntities", new Nbt.NList());
        return new Nbt.Compound().set("DataVersion", 1976).set("Level", level);
    }

    static void writeRegions(File dir) throws Exception {
        File rd = new File(dir, "region"); rd.mkdirs();
        byte[][] chunks = new byte[1024][];
        for (int cz = 0; cz < 4; cz++) for (int cx = 0; cx < 4; cx++)
            chunks[cx + cz * 32] = Nbt.zlib(Nbt.write(modernChunk(cx, cz), "", false));
        Files.write(new File(rd, "r.0.0.mca").toPath(), JavaWorldExporter.regionFile(chunks));
        byte[][] c2 = new byte[1024][];
        c2[0] = Nbt.zlib(Nbt.write(legacyChunk(32, 0), "", false));
        Files.write(new File(rd, "r.1.0.mca").toPath(), JavaWorldExporter.regionFile(c2));
        Nbt.Compound ld = JavaWorldExporter.levelDat("Synthetic", 3465, 32, 70, 32, true);
        Files.write(new File(dir, "level.dat").toPath(), Nbt.gzip(Nbt.write(ld, "", false)));
    }

    // ------------------------------------------------------------ independent LevelDB log reader
    static List<byte[][]> readLog(byte[] log) { return readLog(log, true); }
    static List<byte[][]> readLog(byte[] log, boolean batches) {
        List<byte[][]> kv = new ArrayList<>();
        ByteArrayOutputStream rec = new ByteArrayOutputStream();
        int pos = 0;
        while (pos < log.length) {
            int left = 32768 - (pos % 32768);
            if (left < 7) { pos += left; continue; }
            int crc = (log[pos] & 255) | (log[pos + 1] & 255) << 8 | (log[pos + 2] & 255) << 16 | (log[pos + 3] & 255) << 24;
            int len = (log[pos + 4] & 255) | (log[pos + 5] & 255) << 8;
            int type = log[pos + 6];
            java.util.zip.CRC32C c = new java.util.zip.CRC32C();
            c.update(type); c.update(log, pos + 7, len);
            int v = (int) c.getValue();
            int masked = ((v >>> 15) | (v << 17)) + 0xa282ead8;
            if (masked != crc) throw new RuntimeException("CRC mismatch at " + pos);
            rec.write(log, pos + 7, len);
            pos += 7 + len;
            if (type == 1 || type == 4) {
                byte[] r = rec.toByteArray(); rec.reset();
                if (!batches) continue;
                int count = (r[8] & 255) | (r[9] & 255) << 8 | (r[10] & 255) << 16 | (r[11] & 255) << 24;
                int p = 12;
                for (int i = 0; i < count; i++) {
                    if (r[p++] != 1) throw new RuntimeException("not a put");
                    int[] pp = {p}; int kl = vi(r, pp); byte[] k = Arrays.copyOfRange(r, pp[0], pp[0] + kl); p = pp[0] + kl;
                    pp[0] = p; int vl = vi(r, pp); byte[] v2 = Arrays.copyOfRange(r, pp[0], pp[0] + vl); p = pp[0] + vl;
                    kv.add(new byte[][] {k, v2});
                }
                if (p != r.length) throw new RuntimeException("batch length mismatch");
            }
        }
        return kv;
    }
    static int vi(byte[] b, int[] p) { int r = 0, s = 0; while (true) { int x = b[p[0]++] & 255; r |= (x & 127) << s; if (x < 128) return r; s += 7; } }

    static Map<String, byte[]> unzip(byte[] z) throws IOException {
        Map<String, byte[]> m = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(z))) {
            ZipEntry e;
            while ((e = in.getNextEntry()) != null) { ByteArrayOutputStream b = new ByteArrayOutputStream(); in.transferTo(b); m.put(e.getName(), b.toByteArray()); }
        }
        return m;
    }

    static class MemSource implements WorldSource {
        final Map<String, byte[]> files; final String root;
        MemSource(Map<String, byte[]> f, String root) { files = f; this.root = root; }
        public List<String> list(String dir) { List<String> r = new ArrayList<>(); String p = root + (dir.isEmpty() ? "" : dir + "/");
            for (String k : files.keySet()) if (k.startsWith(p) && k.indexOf('/', p.length()) < 0) r.add(k.substring(p.length())); return r; }
        public boolean exists(String path) { return files.containsKey(root + path); }
        public java.nio.channels.SeekableByteChannel openChannel(String path) { return new java.nio.channels.SeekableByteChannel() {
            final byte[] d = files.get(root + path); long pos;
            public int read(java.nio.ByteBuffer dst) { if (pos >= d.length) return -1; int n = (int) Math.min(dst.remaining(), d.length - pos); dst.put(d, (int) pos, n); pos += n; return n; }
            public int write(java.nio.ByteBuffer s) { throw new UnsupportedOperationException(); }
            public long position() { return pos; } public java.nio.channels.SeekableByteChannel position(long p) { pos = p; return this; }
            public long size() { return d.length; } public java.nio.channels.SeekableByteChannel truncate(long s) { return this; }
            public boolean isOpen() { return true; } public void close() {} }; }
        public InputStream openStream(String path) { return new ByteArrayInputStream(files.get(root + path)); }
    }

    public static void main(String[] a) throws Exception {
        File dir = new File("/tmp/mw_world"); writeRegions(dir);
        JavaWorld w = new JavaWorld(new FileWorldSource(dir), 0);
        int[] b = w.chunkBounds();
        check(b != null && b[0] == 0 && b[1] == 0 && b[2] == 32 && b[3] == 3, "chunk bounds " + Arrays.toString(b));
        check("Synthetic".equals(w.levelName()), "level name");
        // Minecraft 26.1 layout: dimensions/minecraft/overworld/region
        File d26 = new File("/tmp/mw_world26");
        new File(d26, "dimensions/minecraft/overworld").mkdirs();
        Files.copy(new File(dir, "region/r.0.0.mca").toPath(), new File(d26, "dimensions/minecraft/overworld/region/r.0.0.mca").toPath(), StandardCopyOption.REPLACE_EXISTING);
        Files.copy(new File(dir, "level.dat").toPath(), new File(d26, "level.dat").toPath(), StandardCopyOption.REPLACE_EXISTING);
        JavaWorld w26 = new JavaWorld(new FileWorldSource(d26), 0);
        int[] b26 = w26.chunkBounds();
        check(w26.newLayout && b26 != null && w26.chunk(1, 1) != null, "26.1 layout dimensions/minecraft/overworld/region detected");
        ByteArrayOutputStream bo26 = new ByteArrayOutputStream();
        Exporter.run(w26, new Selection(10, 40, 10, 50, 80, 50), Format.JAVA_WORLD, new ExportOptions(), bo26, null);
        check(unzip(bo26.toByteArray()).containsKey("Export/dimensions/minecraft/overworld/region/r.0.0.mca")
            && unzip(bo26.toByteArray()).containsKey("Export/data/minecraft/world_gen_settings.dat"), "26.1 export keeps new layout");

        // legacy (1.14 straddling) chunk
        ChunkData lc = w.chunk(32, 0);
        check(lc != null && lc.get(0, 0, 0).is("gold_block") && lc.get(1, 0, 0).is("stone") && lc.get(5, 14, 7).is("air"), "1.14 chunk decode (straddling longs)");
        boolean ok = true;
        for (int i = 0; i < 4096 && ok; i++) { BlockState e = i / 256 < 3 ? (i % 4 == 0 ? BlockState.parse("minecraft:gold_block") : BlockState.parse("minecraft:stone")) : i / 256 == 3 ? BlockState.parse("minecraft:dirt") : BlockState.AIR;
            ok = lc.get(i & 15, i >> 8, (i >> 4) & 15) == e; }
        check(ok, "1.14 chunk every block matches");

        // map
        BufferedImage img = new BufferedImage(64 * 4, 4 * 16, BufferedImage.TYPE_INT_ARGB);
        int[] px = new int[256];
        for (int cz = 0; cz < 4; cz++) for (int cx = 0; cx < 4; cx++) { MapRenderer.render(w.chunk(cx, cz), 319, px); img.setRGB(cx * 16, cz * 16, 16, 16, px, 0, 16); }
        BufferedImage big = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        big.getGraphics().drawImage(img.getSubimage(0, 0, 64, 64), 0, 0, 256, 256, null);
        ImageIO.write(big, "png", new File("/tmp/mw_map.png"));
        // cut at y=50: should show stone not grass
        MapRenderer.render(w.chunk(0, 0), 50, px);
        check(((px[0] >> 16) & 255) > 60 && Math.abs(((px[0] >> 16) & 255) - ((px[0] & 255))) < 20, "yMax slice shows stone (grey) - px " + Integer.toHexString(px[0]));

        Selection sel = new Selection(10, 40, 10, 50, 80, 50);
        ExportOptions o = new ExportOptions(); o.name = "Test World";

        // ---------------- Java world
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        Exporter.run(w, sel, Format.JAVA_WORLD, o, bo, null);
        Map<String, byte[]> z = unzip(bo.toByteArray());
        System.out.println("java world entries: " + z.keySet());
        check(z.containsKey("Test World/level.dat") && z.containsKey("Test World/region/r.0.0.mca"), "java world has level.dat + region");
        JavaWorld jw = new JavaWorld(new MemSource(z, "Test World/"), 0);
        int mism = 0, cnt = 0, entities = 0;
        int sx = -sel.minCx() * 16, sz = -sel.minCz() * 16;
        for (int x = sel.x1 - 3; x <= sel.x2 + 3; x++) for (int zz = sel.z1 - 3; zz <= sel.z2 + 3; zz++) for (int y = 30; y < 90; y++) {
            BlockState exp = sel.contains(x, y, zz) ? w.chunk(Math.floorDiv(x, 16), Math.floorDiv(zz, 16)).get(Math.floorMod(x, 16), y, Math.floorMod(zz, 16)) : BlockState.AIR;
            ChunkData c = jw.chunk(Math.floorDiv(x + sx, 16), Math.floorDiv(zz + sz, 16));
            BlockState got = c == null ? BlockState.AIR : c.get(Math.floorMod(x + sx, 16), y, Math.floorMod(zz + sz, 16));
            cnt++; if (got != exp) mism++;
        }
        check(mism == 0, "java world blocks identical to source selection (" + cnt + " checked, shifted to origin)");
        for (int cz = 0; cz < 4; cz++) for (int cx = 0; cx < 4; cx++) { ChunkData c = jw.chunk(cx, cz); if (c != null) entities += c.blockEntities.size(); }
        check(entities == 1, "chest block entity copied & shifted (" + entities + ")");
        Nbt.Compound ld = Nbt.read(java.util.zip.GZIPInputStream.class.getName() != null ? gunzip(z.get("Test World/level.dat")) : null, false);
        check(ld.comp("Data").str("LevelName").equals("Test World"), "java level.dat readable");

        // ---------------- schem
        bo.reset(); Exporter.run(w, sel, Format.SCHEM, o, bo, null);
        Nbt.Compound sc = Nbt.read(gunzip(bo.toByteArray()), false);
        int W = ((Number) sc.get("Width")).intValue(), H = ((Number) sc.get("Height")).intValue(), L = ((Number) sc.get("Length")).intValue();
        check(W == 41 && H == 41 && L == 41, "schem size " + W + "x" + H + "x" + L);
        Map<Integer, String> inv = new HashMap<>(); for (Map.Entry<String, Object> e : sc.comp("Palette").entrySet()) inv.put(((Number) e.getValue()).intValue(), e.getKey());
        byte[] bd = (byte[]) sc.get("BlockData");
        int[] pp = {0}; int bad = 0;
        for (int y = 0; y < H; y++) for (int zz = 0; zz < L; zz++) for (int x = 0; x < W; x++) {
            String got = inv.get(vi(bd, pp));
            BlockState e = w.chunk(Math.floorDiv(x + sel.x1, 16), Math.floorDiv(zz + sel.z1, 16)).get(Math.floorMod(x + sel.x1, 16), y + sel.y1, Math.floorMod(zz + sel.z1, 16));
            if (!got.equals(e.key)) bad++;
        }
        check(bad == 0 && pp[0] == bd.length, "schem BlockData matches source (bad=" + bad + ")");
        check(sc.list("BlockEntities").size() == 1 && ((int[]) ((Nbt.Compound) sc.list("BlockEntities").get(0)).get("Pos")).length == 3, "schem block entity");

        // ---------------- mcstructure
        bo.reset(); Exporter.run(w, sel, Format.MCSTRUCTURE, o, bo, null);
        Nbt.Compound ms = Nbt.read(bo.toByteArray(), true);
        Nbt.NList size = ms.list("size");
        check(size.size() == 3 && (Integer) size.get(0) == 41, "mcstructure size");
        Nbt.NList pal = ms.comp("structure").comp("palette").comp("default").list("block_palette");
        Set<String> names = new TreeSet<>(); for (Nbt.Compound c : pal.compounds()) names.add(c.str("name") + c.comp("states"));
        System.out.println("mcstructure palette: " + names);
        Nbt.NList l0 = (Nbt.NList) ms.comp("structure").list("block_indices").get(0);
        check(l0.size() == 41 * 41 * 41, "mcstructure indices count");
        boolean hasStairs = names.stream().anyMatch(s -> s.startsWith("minecraft:oak_stairs{weirdo_direction=0"));
        boolean hasGrass = names.stream().anyMatch(s -> s.startsWith("minecraft:grass{"));
        check(hasStairs && hasGrass, "mcstructure converted stairs + grass_block->grass");

        // ---------------- mcworld
        bo.reset(); Exporter.run(w, sel, Format.BEDROCK_WORLD, o, bo, null);
        Map<String, byte[]> bz = unzip(bo.toByteArray());
        System.out.println("mcworld entries: " + bz.keySet());
        List<byte[][]> kv = readLog(bz.get("db/000003.log"));
        int subs = 0, d3 = 0, ver = 0;
        for (byte[][] e : kv) { int tag = e[0][8]; if (tag == 0x2F) subs++; if (tag == 0x2B) d3++; if (tag == 0x2C) ver++; }
        System.out.println("leveldb entries: " + kv.size() + " subchunks=" + subs);
        check(d3 == 16 && ver == 16 && subs > 16, "mcworld 4x4 chunks present (data3d=" + d3 + ")");
        // decode one sub-chunk and verify blocks
        int okSub = 0, badSub = 0;
        for (byte[][] e : kv) {
            if (e[0][8] != 0x2F) continue;
            java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(e[0]).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            int tcx = bb.getInt(0), tcz = bb.getInt(4), sy = e[0][9];
            byte[] v = e[1];
            java.nio.ByteBuffer vb = java.nio.ByteBuffer.wrap(v).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            if (vb.get() != 9) check(false, "subchunk version 9"); int layers = vb.get(); vb.get();
            int bitsHdr = vb.get() & 255; int bits = bitsHdr >> 1; int per = 32 / bits; int words = (4096 + per - 1) / per;
            int[] wd = new int[words]; for (int i = 0; i < words; i++) wd[i] = vb.getInt();
            int pn = vb.getInt();
            byte[] rest = new byte[vb.remaining()]; vb.get(rest);
            // palette NBT entries parse sequentially
            List<String> names2 = new ArrayList<>(); int off = 0;
            java.nio.ByteBuffer pb = java.nio.ByteBuffer.wrap(rest).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            for (int i = 0; i < pn; i++) { int start = pb.position(); Nbt.Compound c = readOne(rest, pb); names2.add(c.str("name")); }
            int cxSrc = tcx - sx / 16 * 0 + (-0); // source chunk: shift is -minCx
            int srcCx = tcx + sel.minCx(), srcCz = tcz + sel.minCz();
            ChunkData sc2 = w.chunk(srcCx, srcCz);
            for (int x = 0; x < 16; x++) for (int zz = 0; zz < 16; zz++) for (int y = 0; y < 16; y++) {
                int wx = srcCx * 16 + x, wy = sy * 16 + y, wz = srcCz * 16 + zz;
                int bi = (x << 8) | (zz << 4) | y;
                int pi = (wd[bi / per] >>> ((bi % per) * bits)) & ((1 << bits) - 1);
                String got = names2.get(pi);
                BlockState e2 = sel.contains(wx, wy, wz) ? sc2.get(x, wy, wz < 0 ? 0 : zz) : BlockState.AIR;
                e2 = sel.contains(wx, wy, wz) ? sc2.get(x, wy, zz) : BlockState.AIR;
                String exp = BedrockConverter.convert(e2).name;
                if (exp.equals(got)) okSub++; else badSub++;
            }
        }
        check(badSub == 0 && okSub > 0, "mcworld sub-chunk blocks match converted source (ok=" + okSub + " bad=" + badSub + ")");
        Nbt.Compound bl = Nbt.read(bz.get("level.dat"), 8, true);
        check(bl.str("LevelName").equals("Test World") && bl.i("StorageVersion", 0) == 10, "bedrock level.dat");
        check(new String(bz.get("db/CURRENT")).startsWith("MANIFEST-"), "CURRENT");
        readLog(bz.get("db/MANIFEST-000001"), false);
        check(true, "MANIFEST CRC ok");

        // ---------------- obj
        bo.reset(); Exporter.run(w, new Selection(0, 0, 0, 0, 0, 0), Format.OBJ, o, bo, null);
        System.out.println("(empty selection obj entries) " + unzip(bo.toByteArray()).keySet());
        bo.reset(); Exporter.run(w, new Selection(10, 30, 10, 10, 30, 10), Format.OBJ, o, bo, null);
        Map<String, byte[]> oz = unzip(bo.toByteArray());
        String obj = new String(oz.get("model.obj"));
        List<double[]> vs = new ArrayList<>(); int faces = 0, outward = 0;
        List<int[]> fs = new ArrayList<>();
        for (String line : obj.split("\n")) {
            if (line.startsWith("v ")) { String[] t = line.split(" "); vs.add(new double[] {Double.parseDouble(t[1]), Double.parseDouble(t[2]), Double.parseDouble(t[3])}); }
            if (line.startsWith("f ")) { String[] t = line.split(" "); fs.add(new int[] {Integer.parseInt(t[1].split("/")[0]) - 1, Integer.parseInt(t[2].split("/")[0]) - 1, Integer.parseInt(t[3].split("/")[0]) - 1}); }
        }
        double[] ctr = {0.5, 0.5, -0.5};
        for (int[] f : fs) { double[] p0 = vs.get(f[0]), p1 = vs.get(f[1]), p2 = vs.get(f[2]);
            double[] u = {p1[0] - p0[0], p1[1] - p0[1], p1[2] - p0[2]}, v = {p2[0] - p1[0], p2[1] - p1[1], p2[2] - p1[2]};
            double[] n = {u[1] * v[2] - u[2] * v[1], u[2] * v[0] - u[0] * v[2], u[0] * v[1] - u[1] * v[0]};
            double[] m = {(p0[0] + p2[0]) / 2 - ctr[0], (p0[1] + p2[1]) / 2 - ctr[1], (p0[2] + p2[2]) / 2 - ctr[2]};
            if (n[0] * m[0] + n[1] * m[1] + n[2] * m[2] > 0) outward++; }
        check(vs.size() == 8 && fs.size() == 6 && outward == 6, "obj single block: 8 verts, 6 faces, all normals outward");
        check(oz.containsKey("model.mtl"), "obj mtl");
        // ---------------- textures: legacy names, blocks/ folder, tint heuristics, cache round trip
        ByteArrayOutputStream zb = new ByteArrayOutputStream();
        try (ZipOutputStream zo = new ZipOutputStream(zb)) {
            String[] legacy = {"grass_top", "grass_side", "log_oak", "log_oak_top", "planks_big_oak", "wool_colored_silver", "door_wood_lower", "wheat_stage_3", "flower_tulip_pink", "dirt"};
            for (String n : legacy) {
                zo.putNextEntry(new ZipEntry("assets/minecraft/textures/blocks/" + n + ".png"));
                int[] tp = new int[256]; Arrays.fill(tp, n.equals("grass_top") ? 0xFF808080 : 0xFF40A030);
                zo.write(Png.encode(16, 16, tp)); zo.closeEntry();
            }
        }
        TextureSet lt = TextureSet.fromZip(new ByteArrayInputStream(zb.toByteArray()));
        check(lt.has("grass_block_top") && lt.has("oak_log") && lt.has("oak_log_top") && lt.has("dark_oak_planks") && lt.has("light_gray_wool")
            && lt.has("oak_door_bottom") && lt.has("wheat_stage3") && lt.has("pink_tulip") && lt.has("grass_block_side"), "legacy pack names (textures/blocks, pre-1.13) mapped to modern names");
        int gray = lt.get("grass_block_top#91BD59").argb[0], green = lt.get("oak_log#77AB2F").argb[0];
        check(gray != 0xFF808080 && green == 0xFF40A030, "tint applied to grey texture, skipped for already coloured texture");
        ByteArrayOutputStream cz = new ByteArrayOutputStream(); lt.writeZip(cz);
        TextureSet back = TextureSet.fromZip(new ByteArrayInputStream(cz.toByteArray()));
        check(back.size() == lt.size() && back.has("oak_log"), "texture cache zip round trip");
        TextureSet fill = new TextureSet(); fill.putRaw("stone", Png.encode(16, 16, new int[256]));
        lt.fillMissing(fill); check(lt.has("stone"), "fillMissing from vanilla");

        // ---------------- atlas save / load round trip + atlas OBJ
        TextureSet src2 = new TextureSet();
        int[] red = new int[256]; Arrays.fill(red, 0xFFFF0000); int[] blu = new int[256]; Arrays.fill(blu, 0x800000FF);
        src2.putRaw("red_block", Png.encode(16, 16, red)); src2.putRaw("blue_glass", Png.encode(16, 16, blu));
        int[] strip = new int[16 * 48]; Arrays.fill(strip, 0xFF00FF00); src2.putRaw("anim", Png.encode(16, 48, strip));
        TextureAtlas.Packed pkd = TextureAtlas.pack(src2, Arrays.asList("red_block", "blue_glass", "anim", "nope"), null);
        ByteArrayOutputStream ap = new ByteArrayOutputStream(), ai = new ByteArrayOutputStream();
        TextureAtlas.save(pkd, "26.3", ap, ai);
        TextureAtlas.Loaded al = TextureAtlas.load(new ByteArrayInputStream(ap.toByteArray()), new ByteArrayInputStream(ai.toByteArray()));
        check(al.version.equals("26.3") && al.textures.size() == 3 && al.textures.get("red_block").argb[5] == 0xFFFF0000
            && al.textures.get("blue_glass").argb[0] == 0x800000FF && al.textures.get("anim").w == 16, "atlas save/load keeps pixels, alpha and version");
        check("26.3".equals(TextureAtlas.readVersion(new ByteArrayInputStream(ai.toByteArray()))), "atlas version readable without decoding");
        TextureSet viaAtlas = new TextureSet(); viaAtlas.fillMissing(al.textures);
        check(viaAtlas.has("red_block") && viaAtlas.get("red_block") != null, "fillMissing copies decoded atlas textures");

        // ---------------- 0.6.1: grass side over dirt, alpha bleeding, per-biome smooth tint
        TextureSet gs = new TextureSet();
        int[] dirtPx = new int[256]; Arrays.fill(dirtPx, 0xFF664422);
        int[] sidePx = new int[256]; for (int i = 0; i < 256; i++) sidePx[i] = i < 32 ? 0xFF55AA33 : 0x00000000;   // transparent where dirt shows
        gs.putRaw("dirt", Png.encode(16, 16, dirtPx)); gs.putRaw("grass_block_side", Png.encode(16, 16, sidePx));
        check(gs.get("grass_block_side%FFFFFF").argb[200] == 0xFF664422 && gs.get("grass_block_side%91BD59").argb[200] == 0xFF664422,
            "grass side is composited over dirt (no black), tinted or not");
        Png.Image bld = TextureAtlas.bleed(new Png.Image(2, 1, new int[] {0xFFFF0000, 0x00000000}));
        check(bld.argb[1] == 0x00FF0000, "alpha bleeding copies neighbour colour, keeps alpha 0");

        File bdir = new File("/tmp/mw_biome"); new File(bdir, "region").mkdirs();
        {
            List<BlockState> bp = Arrays.asList(BlockState.AIR, BlockState.parse("minecraft:grass_block[snowy=false]"));
            short[] bi = new short[4096]; for (int i = 0; i < 256 * 2; i++) bi[i] = 1;
            Nbt.NList bpal = new Nbt.NList();
            for (BlockState b0 : bp) { Nbt.Compound e = new Nbt.Compound().set("Name", b0.name); if (!b0.props.isEmpty()) { Nbt.Compound pc = new Nbt.Compound(); b0.props.forEach(pc::put); e.set("Properties", pc); } bpal.add(e); }
            long cells = 0; for (int qy = 0; qy < 4; qy++) for (int qz = 0; qz < 4; qz++) for (int qx = 0; qx < 4; qx++) if (qx < 2) cells |= 1L << (qy * 16 + qz * 4 + qx);
            Nbt.Compound biomes = new Nbt.Compound().set("palette", new Nbt.NList(Arrays.asList("minecraft:plains", "minecraft:desert"))).set("data", new long[] {cells});
            Nbt.Compound sec = new Nbt.Compound().set("Y", (byte) 0)
                .set("block_states", new Nbt.Compound().set("palette", bpal).set("data", Anvil.pack(bi, 2, 4))).set("biomes", biomes);
            Nbt.Compound ch = new Nbt.Compound().set("DataVersion", 3465).set("xPos", 0).set("zPos", 0).set("Status", "minecraft:full")
                .set("sections", new Nbt.NList(Arrays.asList(sec))).set("block_entities", new Nbt.NList());
            byte[][] cc = new byte[1024][]; cc[0] = Nbt.zlib(Nbt.write(ch, "", false));
            Files.write(new File(bdir, "region/r.0.0.mca").toPath(), JavaWorldExporter.regionFile(cc));
        }
        int[] cm = new int[65536]; for (int y = 0; y < 256; y++) for (int x = 0; x < 256; x++) cm[y * 256 + x] = 0xFF000000 | (255 - x) << 16 | (255 - y) << 8;
        TextureSet cts = new TextureSet(); cts.putRaw("colormap/grass", Png.encode(256, 256, cm)); cts.putRaw("colormap/foliage", Png.encode(256, 256, cm));
        JavaWorld bw = new JavaWorld(new FileWorldSource(bdir), 0);
        BiomeTint.Field fld = BiomeTint.build(bw, new Selection(0, 0, 0, 15, 4, 15), cts, 2);
        int zr = 8 * 16;   // middle row: the blur window stays inside the chunk
        int r4 = (fld.grass[zr + 4] >> 16) & 255, r14 = (fld.grass[zr + 14] >> 16) & 255, r8 = (fld.grass[zr + 8] >> 16) & 255, r6 = (fld.grass[zr + 6] >> 16) & 255, r10 = (fld.grass[zr + 10] >> 16) & 255;
        check(r4 == 255 && Math.abs(r14 - 204) <= 1 && r8 > 205 && r8 < 250 && r6 >= r8 && r8 >= r10, "biome grass colour blends smoothly desert->plains (r4=" + r4 + " r6=" + r6 + " r8=" + r8 + " r10=" + r10 + " r14=" + r14 + ")");
        check(BiomeTint.colours("badlands", null, null)[0] == 0x90814D && BiomeTint.colours("swamp", null, null)[2] == 0x617B64, "fixed biome colours (badlands grass, swamp water)");

        // auto floor: world is lowered so the lowest visible surface block sits at Y=0, nothing is cut
        ExportOptions of = new ExportOptions(); of.objAutoFloor = true;
        Selection fsel = new Selection(10, 40, 10, 50, 80, 50);
        ByteArrayOutputStream fo = new ByteArrayOutputStream();
        Exporter.run(w, fsel, Format.OBJ, of, fo, null);
        int floorY = AutoDepth.minSurfaceHeight(w, 10, 10, 50, 50, 80);
        double minYv = 1e9;
        for (String line : new String(unzip(fo.toByteArray()).get("model.obj")).split("\n")) if (line.startsWith("v ")) minYv = Math.min(minYv, Double.parseDouble(line.split(" ")[2]));
        check(Math.abs(minYv - (fsel.y1 - floorY)) < 0.01 && minYv < 0, "auto floor: lowest surface block at Y=0, underground below (min y=" + minYv + ", floor=" + floorY + ")");

        System.out.println(fails == 0 ? "ALL TESTS PASSED" : fails + " FAILURES");
        System.exit(fails == 0 ? 0 : 1);
    }

    static Nbt.Compound readOne(byte[] all, java.nio.ByteBuffer pb) {
        int start = pb.position();
        // find the end of this root compound by parsing; Nbt.read works on an offset but doesn't report length, so re-serialize
        Nbt.Compound c = Nbt.read(all, start, true);
        int len = Nbt.write(c, "", true).length;
        pb.position(start + len);
        return c;
    }

    static byte[] gunzip(byte[] d) throws IOException { try (GZIPInputStream g = new GZIPInputStream(new ByteArrayInputStream(d))) { return g.readAllBytes(); } }
}

package mw.core;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Builds a block showcase world + fake textures, exports OBJ with and without textures into /tmp/show. */
public class ShowcaseGen {
    static Map<String, String> put = new LinkedHashMap<>();
    static void set(int x, int y, int z, String s) { put.put(x + "," + y + "," + z, s); }

    static int[] glyphF = new int[16 * 16];
    static byte[] fakeTex(String name, boolean alphaShape) throws IOException {
        int h = name.hashCode();
        int base = 0xFF000000 | (0x50 + ((h >> 16) & 0x9F)) << 16 | (0x50 + ((h >> 8) & 0x9F)) << 8 | (0x50 + (h & 0x9F));
        int[] px = new int[256];
        for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) {
            int c = base;
            if (((x / 4) + (y / 4)) % 2 == 0) c = (c & 0xFF000000) | ((c & 0xFEFEFE) >> 1) + 0x404040;
            if (x == 0 || y == 0 || x == 15 || y == 15) c = 0xFF202020;
            boolean f = (x >= 3 && x <= 4 && y >= 2 && y <= 12) || (y >= 2 && y <= 3 && x >= 3 && x <= 10) || (y >= 7 && y <= 8 && x >= 3 && x <= 8);
            if (f) c = 0xFFFFFFFF;                 // an "F" shows orientation / mirroring
            px[y * 16 + x] = c;
        }
        if (alphaShape) for (int y = 0; y < 16; y++) for (int x = 0; x < 16; x++) if ((x + y) % 5 == 0 || x < 2 || x > 13) px[y * 16 + x] = 0;
        return Png.encode(16, 16, px);
    }

    public static void main(String[] a) throws Exception {
        for (int x = 0; x < 16; x++) for (int z = 0; z < 16; z++) { set(x, 0, z, "minecraft:stone"); set(x, 1, z, "minecraft:grass_block[snowy=false]"); }
        set(2, 2, 2, "minecraft:dirt"); set(4, 2, 2, "minecraft:oak_log[axis=y]"); set(6, 2, 2, "minecraft:oak_log[axis=x]");
        set(8, 2, 2, "minecraft:oak_planks"); set(10, 2, 2, "minecraft:oak_leaves[distance=1,persistent=true]"); set(12, 2, 2, "minecraft:glass");
        set(14, 1, 2, "minecraft:water[level=0]");
        set(2, 2, 5, "minecraft:oak_stairs[facing=east,half=bottom,shape=straight,waterlogged=false]");
        set(4, 2, 5, "minecraft:oak_stairs[facing=north,half=top,shape=straight,waterlogged=false]");
        set(6, 2, 5, "minecraft:oak_stairs[facing=south,half=bottom,shape=outer_left,waterlogged=false]");
        set(8, 2, 5, "minecraft:oak_stairs[facing=west,half=bottom,shape=inner_right,waterlogged=false]");
        set(10, 2, 5, "minecraft:oak_slab[type=bottom,waterlogged=false]"); set(12, 2, 5, "minecraft:oak_slab[type=top,waterlogged=false]");
        set(14, 2, 5, "minecraft:oak_slab[type=double,waterlogged=false]");
        set(2, 2, 8, "minecraft:oak_fence[east=true,north=false,south=false,west=false,waterlogged=false]");
        set(3, 2, 8, "minecraft:oak_fence[east=true,north=false,south=false,west=true,waterlogged=false]");
        set(4, 2, 8, "minecraft:oak_fence[east=false,north=false,south=false,west=true,waterlogged=false]");
        set(6, 2, 8, "minecraft:cobblestone_wall[east=none,north=low,south=tall,up=true,waterlogged=false,west=none]");
        set(9, 2, 8, "minecraft:glass_pane[east=false,north=true,south=true,waterlogged=false,west=false]");
        set(12, 2, 8, "minecraft:oak_door[facing=north,half=lower,hinge=left,open=false,powered=false]");
        set(12, 3, 8, "minecraft:oak_door[facing=north,half=upper,hinge=left,open=false,powered=false]");
        set(14, 2, 8, "minecraft:oak_door[facing=north,half=lower,hinge=left,open=true,powered=false]");
        set(14, 3, 8, "minecraft:oak_door[facing=north,half=upper,hinge=left,open=true,powered=false]");
        set(2, 2, 11, "minecraft:torch"); set(4, 2, 11, "minecraft:wall_torch[facing=east]"); set(6, 2, 11, "minecraft:short_grass");
        set(8, 2, 11, "minecraft:dandelion"); set(10, 2, 11, "minecraft:tall_grass[half=lower]"); set(10, 3, 11, "minecraft:tall_grass[half=upper]");
        set(12, 1, 11, "minecraft:farmland[moisture=7]"); set(12, 2, 11, "minecraft:wheat[age=5]");
        set(2, 2, 14, "minecraft:chest[facing=north,type=single,waterlogged=false]");
        set(4, 2, 14, "minecraft:oak_trapdoor[facing=north,half=bottom,open=true,powered=false,waterlogged=false]");
        set(6, 2, 14, "minecraft:white_carpet"); set(8, 2, 14, "minecraft:snow[layers=3]");
        set(10, 2, 14, "minecraft:ladder[facing=north,waterlogged=false]");
        set(12, 1, 14, "minecraft:water[level=0]"); set(12, 2, 14, "minecraft:lily_pad");
        set(14, 2, 14, "minecraft:oak_sign[rotation=0,waterlogged=false]");
        set(6, 2, 9, "minecraft:wildflowers[facing=north,flower_amount=3]"); set(8, 2, 9, "minecraft:pink_petals[facing=east,flower_amount=4]");

        // world
        Nbt.NList secs = new Nbt.NList();
        List<BlockState> pal = new ArrayList<>(); Map<BlockState, Integer> look = new HashMap<>();
        short[] idx = new short[4096];
        pal.add(BlockState.AIR); look.put(BlockState.AIR, 0);
        for (Map.Entry<String, String> e : put.entrySet()) {
            String[] c = e.getKey().split(",");
            BlockState b = BlockState.parse(e.getValue());
            Integer i = look.get(b); if (i == null) { i = pal.size(); pal.add(b); look.put(b, i); }
            idx[(Integer.parseInt(c[1]) << 8) | (Integer.parseInt(c[2]) << 4) | Integer.parseInt(c[0])] = i.shortValue();
        }
        Nbt.NList pl = new Nbt.NList();
        for (BlockState b : pal) { Nbt.Compound e = new Nbt.Compound().set("Name", b.name);
            if (!b.props.isEmpty()) { Nbt.Compound pc = new Nbt.Compound(); b.props.forEach(pc::put); e.set("Properties", pc); } pl.add(e); }
        Nbt.Compound bs = new Nbt.Compound().set("palette", pl).set("data", Anvil.pack(idx, pal.size(), 4));
        secs.add(new Nbt.Compound().set("Y", (byte) 0).set("block_states", bs));
        Nbt.Compound chunk = new Nbt.Compound().set("DataVersion", 3465).set("xPos", 0).set("zPos", 0).set("Status", "minecraft:full")
            .set("sections", secs).set("block_entities", new Nbt.NList());
        File dir = new File("/tmp/mw_show"); new File(dir, "region").mkdirs();
        byte[][] chunks = new byte[1024][]; chunks[0] = Nbt.zlib(Nbt.write(chunk, "", false));
        Files.write(new File(dir, "region/r.0.0.mca").toPath(), JavaWorldExporter.regionFile(chunks));
        Files.write(new File(dir, "level.dat").toPath(), Nbt.gzip(Nbt.write(JavaWorldExporter.levelDat("Show", 3465, 8, 3, 8, true), "", false)));

        // textures
        TextureSet ts = new TextureSet();
        String[] opaque = {"grass_block_top", "grass_block_side", "dirt", "oak_log", "oak_log_top", "oak_planks", "stone", "cobblestone", "farmland",
            "farmland_moist", "snow", "white_wool", "water_still", "chest", "ladder_x", "iron_door"};
        for (String n : opaque) ts.putRaw(n, fakeTex(n, false));
        String[] cut = {"oak_leaves", "glass", "glass_pane_top", "oak_door_bottom", "oak_door_top", "oak_trapdoor", "torch", "short_grass", "dandelion",
            "tall_grass_bottom", "tall_grass_top", "wheat_stage5", "ladder", "lily_pad", "grass_block_side_overlay", "wildflowers", "pink_petals"};
        for (String n : cut) ts.putRaw(n, fakeTex(n, true));

        JavaWorld w = new JavaWorld(new FileWorldSource(dir), 0);
        Selection sel = new Selection(0, 0, 0, 15, 6, 15);
        for (int mode = 0; mode < 3; mode++) {
            ExportOptions o = new ExportOptions(); o.name = "Showcase"; o.textures = mode >= 1 ? ts : null; o.objFloor = true; o.objCenter = false;
            o.objAtlas = mode == 2;
            FileOutputStream fo = new FileOutputStream("/tmp/show_" + (mode == 2 ? "atlas" : mode == 1 ? "tex" : "color") + ".zip");
            Exporter.run(w, sel, Format.OBJ, o, fo, null); fo.close();
        }
        // auto depth: selection over the grass should give y=1 (grass top) because plants / translucent are skipped
        System.out.println("auto depth = " + AutoDepth.minSurfaceHeight(w, 0, 0, 15, 15, 319));
        JavaWorld.Loc l = w.spawn(); System.out.println("spawn = " + (l == null ? null : l.x + "," + l.y + "," + l.z));
    }
}

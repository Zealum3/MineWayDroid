package mw.core;

import java.util.*;

/**
 * Best-effort Java block state -> Bedrock block state conversion (names/states of Bedrock ~1.20.10).
 * Covers: full blocks, logs/pillars, stairs, slabs, doors, trapdoors, fence gates, walls, torches,
 * furnaces/chests/barrels/pistons etc., leaves, snow, liquids, waterlogging. Unknown properties are dropped,
 * unknown names pass through unchanged. Block entities (chest contents, signs...) are not converted.
 */
public final class BedrockConverter {
    private BedrockConverter() {}

    /** Value stored in the palette's "version" field (1.20.10.32). The game upgrades older versions on load. */
    public static final int BLOCK_VERSION = 18090528;

    public static final class Block {
        public final String name;
        public final Nbt.Compound states;
        public final boolean waterlogged;
        public final boolean air;
        public final String key;
        Block(String name, Nbt.Compound states, boolean wl) {
            this.name = name; this.states = states; this.waterlogged = wl;
            this.air = name.equals("minecraft:air");
            this.key = name + states.toString();
        }
        public Nbt.Compound toNbt() {
            Nbt.Compound c = new Nbt.Compound();
            c.set("name", name);
            c.set("states", states.copy());
            c.set("version", BLOCK_VERSION);
            return c;
        }
    }

    public static final Block AIR = new Block("minecraft:air", new Nbt.Compound(), false);
    public static final Block WATER = new Block("minecraft:water", new Nbt.Compound().set("liquid_depth", 0), false);
    private static final Map<String, Block> CACHE = new HashMap<>();
    private static final Map<String, String> RENAME = new HashMap<>();
    private static final String[] DIR4_ES = {"east", "south", "west", "north"};
    static {
        String[][] r = {{"grass_block", "grass"}, {"dirt_path", "grass_path"}, {"cobweb", "web"}, {"lily_pad", "waterlily"},
            {"nether_bricks", "nether_brick"}, {"red_nether_bricks", "red_nether_brick"}, {"bricks", "brick_block"},
            {"slime_block", "slime"}, {"melon", "melon_block"}, {"magma_block", "magma"}, {"snow_block", "snow"},
            {"terracotta", "hardened_clay"}, {"end_stone_bricks", "end_bricks"}, {"oak_door", "wooden_door"},
            {"oak_trapdoor", "trapdoor"}, {"oak_fence_gate", "fence_gate"}, {"wall_torch", "torch"},
            {"soul_wall_torch", "soul_torch"}, {"redstone_wall_torch", "redstone_torch"}, {"cave_air", "air"},
            {"void_air", "air"}, {"piston_head", "air"}, {"moving_piston", "air"}};
        for (String[] x : r) RENAME.put(x[0], x[1]);
    }

    public static synchronized Block convert(BlockState s) {
        Block b = CACHE.get(s.key);
        if (b == null) { b = doConvert(s); CACHE.put(s.key, b); }
        return b;
    }

    private static String p(BlockState s, String k) { String v = s.props.get(k); return v == null ? "" : v; }
    private static boolean bool(BlockState s, String k) { return "true".equals(s.props.get(k)); }
    private static Byte bit(boolean v) { return (byte) (v ? 1 : 0); }

    private static int facing6(String f) {
        switch (f) { case "down": return 0; case "up": return 1; case "north": return 2; case "south": return 3; case "west": return 4; default: return 5; }
    }
    private static int idx(String[] arr, String v) { for (int i = 0; i < arr.length; i++) if (arr[i].equals(v)) return i; return 0; }

    private static Block doConvert(BlockState s) {
        String n = s.name.startsWith("minecraft:") ? s.name.substring(10) : s.name;
        if (s.air) return n.equals("barrier") ? new Block("minecraft:barrier", new Nbt.Compound(), false) : AIR;
        Nbt.Compound st = new Nbt.Compound();
        boolean wl = bool(s, "waterlogged") || n.equals("kelp") || n.equals("kelp_plant") || n.equals("seagrass")
                || n.equals("tall_seagrass") || n.equals("bubble_column");
        String out = RENAME.containsKey(n) ? RENAME.get(n) : n;

        if (n.equals("water") || n.equals("lava")) {
            int lvl = 0; try { lvl = Integer.parseInt(p(s, "level")); } catch (Exception ignored) {}
            st.set("liquid_depth", lvl);
            return new Block("minecraft:" + n, st, false);
        }
        if (n.equals("short_grass")) { st.set("tall_grass_type", "tall"); out = "tallgrass"; }
        else if (n.equals("fern")) { st.set("tall_grass_type", "fern"); out = "tallgrass"; }
        else if (n.equals("tall_grass") || n.equals("large_fern") || n.equals("sunflower") || n.equals("lilac")
                || n.equals("rose_bush") || n.equals("peony")) {
            String t = n.equals("tall_grass") ? "grass" : n.equals("large_fern") ? "fern" : n.equals("sunflower") ? "sunflower"
                    : n.equals("lilac") ? "syringa" : n.equals("rose_bush") ? "rose" : "paeonia";
            st.set("double_plant_type", t).set("upper_block_bit", bit("upper".equals(p(s, "half"))));
            out = "double_plant";
        } else if (n.equals("snow")) {
            int l = 1; try { l = Integer.parseInt(p(s, "layers")); } catch (Exception ignored) {}
            st.set("height", Math.max(0, l - 1)).set("covered_bit", bit(false));
            out = "snow_layer";
        } else if (n.endsWith("_stairs")) {
            st.set("weirdo_direction", idx(new String[] {"east", "west", "south", "north"}, p(s, "facing")))
              .set("upside_down_bit", bit("top".equals(p(s, "half"))));
        } else if (n.endsWith("_slab")) {
            String type = p(s, "type");
            String base = n.equals("stone_slab") ? "normal_stone_slab" : n;
            if (type.equals("double")) {
                out = base.equals("normal_stone_slab") ? "normal_stone_double_slab"
                        : base.replace("_slab", "_double_slab");
                if (base.startsWith("cut_copper") || base.contains("_cut_copper")) out = "double_" + base;
            } else {
                out = base;
                st.set("minecraft:vertical_half", type.equals("top") ? "top" : "bottom");
            }
        } else if (n.endsWith("_door") && !n.endsWith("trapdoor")) {
            st.set("direction", idx(DIR4_ES, p(s, "facing"))).set("door_hinge_bit", bit("right".equals(p(s, "hinge"))))
              .set("open_bit", bit(bool(s, "open"))).set("upper_block_bit", bit("upper".equals(p(s, "half"))));
        } else if (n.endsWith("_trapdoor")) {
            st.set("direction", idx(new String[] {"east", "west", "south", "north"}, p(s, "facing")))
              .set("open_bit", bit(bool(s, "open"))).set("upside_down_bit", bit("top".equals(p(s, "half"))));
        } else if (n.endsWith("_fence_gate")) {
            st.set("direction", idx(new String[] {"south", "west", "north", "east"}, p(s, "facing")))
              .set("open_bit", bit(bool(s, "open"))).set("in_wall_bit", bit(bool(s, "in_wall")));
        } else if (n.endsWith("_wall") && s.props.containsKey("up")) {
            for (String d : new String[] {"north", "east", "south", "west"}) {
                String v = p(s, d);
                st.set("wall_connection_type_" + d, v.equals("tall") ? "tall" : v.equals("low") ? "short" : "none");
            }
            st.set("wall_post_bit", bit(bool(s, "up")));
        } else if (n.endsWith("torch")) {
            String f = p(s, "facing");
            st.set("torch_facing_direction", n.contains("wall") && !f.isEmpty() ? f : "top");
            if (n.equals("redstone_torch") && !bool(s, "lit")) out = "unlit_redstone_torch";
            if (n.equals("redstone_wall_torch") && !bool(s, "lit")) out = "unlit_redstone_torch";
        } else if (n.equals("furnace") || n.equals("blast_furnace") || n.equals("smoker")) {
            st.set("minecraft:cardinal_direction", p(s, "facing"));
            if (bool(s, "lit")) out = "lit_" + n;
        } else if (n.equals("chest") || n.equals("trapped_chest") || n.equals("ender_chest") || n.equals("carved_pumpkin")
                || n.equals("jack_o_lantern") || n.equals("loom") || n.equals("stonecutter") || n.equals("lectern")
                || n.equals("campfire") || n.equals("soul_campfire")) {
            String f = p(s, "facing");
            st.set("minecraft:cardinal_direction", f.isEmpty() ? "north" : f);
        } else if (n.equals("barrel") || n.equals("dispenser") || n.equals("dropper") || n.equals("piston")
                || n.equals("sticky_piston") || n.equals("observer") || n.equals("end_rod") || n.equals("ladder")
                || n.equals("lightning_rod") || n.endsWith("glazed_terracotta") || n.equals("hopper")) {
            String f = p(s, "facing");
            st.set(n.equals("observer") ? "minecraft:facing_direction" : "facing_direction", f.isEmpty() ? 0 : facing6(f));
            if (n.equals("barrel")) st.set("open_bit", bit(bool(s, "open")));
        } else if (n.endsWith("_leaves")) {
            st.set("persistent_bit", bit(bool(s, "persistent"))).set("update_bit", bit(false));
        } else if (n.equals("redstone_lamp")) {
            if (bool(s, "lit")) out = "lit_redstone_lamp";
        } else if (n.endsWith("_bed")) {
            st.set("direction", idx(new String[] {"south", "west", "north", "east"}, p(s, "facing")))
              .set("head_piece_bit", bit("head".equals(p(s, "part")))).set("occupied_bit", bit(false));
            out = "bed";
        } else if (n.endsWith("_log") || n.endsWith("_wood") || n.endsWith("_stem") || n.endsWith("_hyphae")
                || s.props.containsKey("axis") && !n.equals("nether_portal")) {
            String a = p(s, "axis");
            if (!a.isEmpty()) st.set("pillar_axis", a);
        }
        if (!out.equals(n) && out.equals("air")) return AIR;
        return new Block("minecraft:" + out, st, wl);
    }
}

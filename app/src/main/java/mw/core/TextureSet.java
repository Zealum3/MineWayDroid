package mw.core;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/**
 * Block textures read from a resource pack or a Minecraft client .jar (assets/minecraft/textures/block/*.png).
 * Keys: "name" = the plain texture; "name#RRGGBB" = multiplied by a tint; "grass_block_side%RRGGBB" = side + tinted overlay.
 */
public final class TextureSet {
    private final Map<String, byte[]> raw = new HashMap<>();
    private final Map<String, Png.Image> cache = new HashMap<>();

    public int size() { return raw.size(); }
    public boolean has(String name) { return raw.containsKey(name); }
    /** Raw PNG bytes of a texture that was read from a zip (null for decoded atlas tiles). */
    public byte[] raw(String name) { byte[] b = raw.get(name); return b == null || b.length == 0 ? null : b; }
    public java.util.Set<String> names() { return new java.util.TreeSet<>(raw.keySet()); }
    public void putRaw(String name, byte[] png) { raw.put(name, png); }

    private static final byte[] DECODED = new byte[0];
    /** Registers an already decoded texture (used when reading an atlas). */
    public synchronized void putImage(String name, Png.Image im) { raw.put(name, DECODED); cache.put(name, im); }

    public static TextureSet fromZip(InputStream in) throws IOException {
        TextureSet ts = new TextureSet();
        try (ZipInputStream z = new ZipInputStream(in)) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                String n = e.getName().replace('\\', '/');
                if (e.isDirectory() || !n.endsWith(".png")) continue;
                int ci = n.indexOf("textures/colormap/");
                if (ci >= 0 && (ci == 0 || n.startsWith("assets/minecraft/")) && n.indexOf('/', ci + 18) < 0) {
                    ByteArrayOutputStream cb = new ByteArrayOutputStream();
                    byte[] ct = new byte[8192]; int ck;
                    while ((ck = z.read(ct)) > 0) cb.write(ct, 0, ck);
                    ts.raw.put("colormap/" + n.substring(ci + 18, n.length() - 4), cb.toByteArray());
                    continue;
                }
                int i = n.indexOf("textures/block/"), skip = 15;
                if (i < 0) { i = n.indexOf("textures/blocks/"); skip = 16; }
                if (i < 0 || !(i == 0 || n.startsWith("assets/minecraft/"))) continue;
                String rest = n.substring(i + skip);
                if (rest.indexOf('/') >= 0) continue;
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] t = new byte[8192]; int k;
                while ((k = z.read(t)) > 0) b.write(t, 0, k);
                ts.raw.put(rest.substring(0, rest.length() - 4), b.toByteArray());
            }
        }
        ts.applyLegacyAliases();
        return ts;
    }

    /** Fills textures this pack lacks from another set (e.g. vanilla). */
    public void fillMissing(TextureSet other) {
        if (other == null) return;
        for (Map.Entry<String, byte[]> e : other.raw.entrySet()) {
            if (raw.containsKey(e.getKey())) continue;
            raw.put(e.getKey(), e.getValue());
            Png.Image im = other.cache.get(e.getKey());
            if (im != null) cache.put(e.getKey(), im);
        }
    }

    /** Writes the textures as a minimal resource-pack zip (used as an on-device cache). */
    public void writeZip(OutputStream out) throws IOException {
        ZipOutputStream z = new ZipOutputStream(out);
        for (Map.Entry<String, byte[]> e : raw.entrySet()) {
            if (e.getValue().length == 0) continue;
            z.putNextEntry(new ZipEntry("assets/minecraft/textures/block/" + e.getKey() + ".png"));
            z.write(e.getValue());
            z.closeEntry();
        }
        z.finish();
    }

    /** 0 = auto (do not tint textures that are already coloured), 1 = always tint. */
    public boolean autoTint = true;

    private static boolean isColoured(Png.Image im) {
        long sum = 0; int n = 0;
        for (int p : im.argb) {
            if ((p >>> 24) < 128) continue;
            int r = (p >> 16) & 255, g = (p >> 8) & 255, b = p & 255;
            sum += Math.max(r, Math.max(g, b)) - Math.min(r, Math.min(g, b));
            n++;
        }
        return n > 0 && sum / n > 28;
    }

    // ------------------------------------------------------------------ pre-1.13 names
    private static final String[][] WOOD = {{"oak", "oak"}, {"spruce", "spruce"}, {"birch", "birch"}, {"jungle", "jungle"}, {"acacia", "acacia"}, {"big_oak", "dark_oak"}, {"roofed_oak", "dark_oak"}};
    private static final String[][] COLORS = {{"white", "white"}, {"orange", "orange"}, {"magenta", "magenta"}, {"light_blue", "light_blue"},
        {"yellow", "yellow"}, {"lime", "lime"}, {"pink", "pink"}, {"gray", "gray"}, {"silver", "light_gray"}, {"cyan", "cyan"},
        {"purple", "purple"}, {"blue", "blue"}, {"brown", "brown"}, {"green", "green"}, {"red", "red"}, {"black", "black"}};
    private static final String[] DIRECT = {
        "grass_top", "grass_block_top", "grass_side", "grass_block_side", "grass_side_overlay", "grass_block_side_overlay",
        "grass_side_snowed", "grass_block_snow", "dirt_podzol_top", "podzol_top", "dirt_podzol_side", "podzol_side",
        "cobblestone_mossy", "mossy_cobblestone", "stone_granite", "granite", "stone_granite_smooth", "polished_granite",
        "stone_diorite", "diorite", "stone_diorite_smooth", "polished_diorite", "stone_andesite", "andesite",
        "stone_andesite_smooth", "polished_andesite", "sponge_wet", "wet_sponge", "noteblock", "note_block",
        "dispenser_front_horizontal", "dispenser_front", "sandstone_normal", "sandstone", "sandstone_carved", "chiseled_sandstone",
        "sandstone_smooth", "cut_sandstone", "red_sandstone_normal", "red_sandstone", "red_sandstone_carved", "chiseled_red_sandstone",
        "red_sandstone_smooth", "cut_red_sandstone", "flower_dandelion", "dandelion", "flower_rose", "poppy",
        "flower_blue_orchid", "blue_orchid", "flower_allium", "allium", "flower_houstonia", "azure_bluet",
        "flower_oxeye_daisy", "oxeye_daisy", "mushroom_brown", "brown_mushroom", "mushroom_red", "red_mushroom",
        "brick", "bricks", "furnace_front_off", "furnace_front", "farmland_wet", "farmland_moist", "farmland_dry", "farmland",
        "pumpkin_face_off", "carved_pumpkin", "pumpkin_face_on", "jack_o_lantern", "stonebrick", "stone_bricks",
        "stonebrick_mossy", "mossy_stone_bricks", "stonebrick_cracked", "cracked_stone_bricks", "stonebrick_carved", "chiseled_stone_bricks",
        "nether_brick", "nether_bricks", "red_nether_brick", "red_nether_bricks", "quartz_block_chiseled", "chiseled_quartz_block",
        "quartz_block_chiseled_top", "chiseled_quartz_block_top", "quartz_block_lines", "quartz_pillar", "quartz_block_lines_top", "quartz_pillar_top",
        "hardened_clay", "terracotta", "rail_normal", "rail", "rail_normal_turned", "rail_corner", "rail_golden", "powered_rail",
        "rail_golden_powered", "powered_rail_on", "rail_detector", "detector_rail", "rail_detector_powered", "detector_rail_on",
        "rail_activator", "activator_rail", "rail_activator_powered", "activator_rail_on", "torch_on", "torch",
        "redstone_torch_on", "redstone_torch", "trapdoor", "oak_trapdoor", "waterlily", "lily_pad", "tallgrass", "short_grass",
        "deadbush", "dead_bush", "double_plant_grass_bottom", "tall_grass_bottom", "double_plant_grass_top", "tall_grass_top",
        "double_plant_fern_bottom", "large_fern_bottom", "double_plant_fern_top", "large_fern_top",
        "double_plant_sunflower_bottom", "sunflower_bottom", "double_plant_sunflower_top", "sunflower_top",
        "double_plant_syringa_bottom", "lilac_bottom", "double_plant_syringa_top", "lilac_top",
        "double_plant_rose_bottom", "rose_bush_bottom", "double_plant_rose_top", "rose_bush_top",
        "double_plant_paeonia_bottom", "peony_bottom", "double_plant_paeonia_top", "peony_top",
        "reeds", "sugar_cane", "web", "cobweb", "fire_layer_0", "fire_0", "prismarine_rough", "prismarine",
        "prismarine_dark", "dark_prismarine", "redstone_lamp_off", "redstone_lamp", "piston_top_normal", "piston_top",
        "anvil_base", "anvil", "anvil_top_damaged_0", "anvil_top", "repeater_off", "repeater", "comparator_off", "comparator",
        "slime", "slime_block", "stone_slab_side", "smooth_stone_slab_side", "stone_slab_top", "smooth_stone",
        "mob_spawner", "spawner", "melon_stem_disconnected", "melon_stem", "pumpkin_stem_disconnected", "pumpkin_stem",
        "mushroom_block_skin_brown", "brown_mushroom_block", "mushroom_block_skin_red", "red_mushroom_block",
        "mushroom_block_skin_stem", "mushroom_stem", "mushroom_block_inside", "mushroom_block_inside",
        "log_big_oak", "dark_oak_log", "log_big_oak_top", "dark_oak_log_top", "red_sand", "red_sand",
        "iron_trapdoor", "iron_trapdoor", "end_bricks", "end_stone_bricks", "ice_packed", "packed_ice", "frosted_ice_0", "frosted_ice",
        "coal_block", "coal_block", "nether_wart_block", "nether_wart_block", "bone_block_side", "bone_block_side",
        "hay_block_side", "hay_block_side", "magma", "magma_block"};

    private static String legacyToModern(String n) {
        for (String[] w : WOOD) {
            if (n.equals("log_" + w[0])) return w[1] + "_log";
            if (n.equals("log_" + w[0] + "_top")) return w[1] + "_log_top";
            if (n.equals("planks_" + w[0])) return w[1] + "_planks";
            if (n.equals("leaves_" + w[0])) return w[1] + "_leaves";
            if (n.equals("sapling_" + w[0])) return w[1] + "_sapling";
            if (n.equals("door_" + (w[0].equals("oak") ? "wood" : w[0]) + "_lower")) return w[1] + "_door_bottom";
            if (n.equals("door_" + (w[0].equals("oak") ? "wood" : w[0]) + "_upper")) return w[1] + "_door_top";
        }
        if (n.equals("door_iron_lower")) return "iron_door_bottom";
        if (n.equals("door_iron_upper")) return "iron_door_top";
        for (String[] c : COLORS) {
            if (n.equals("wool_colored_" + c[0])) return c[1] + "_wool";
            if (n.equals("glass_" + c[0])) return c[1] + "_stained_glass";
            if (n.equals("glass_pane_top_" + c[0])) return c[1] + "_stained_glass_pane_top";
            if (n.equals("hardened_clay_stained_" + c[0])) return c[1] + "_terracotta";
            if (n.equals("glazed_terracotta_" + c[0])) return c[1] + "_glazed_terracotta";
            if (n.equals("concrete_" + c[0])) return c[1] + "_concrete";
            if (n.equals("concrete_powder_" + c[0])) return c[1] + "_concrete_powder";
            if (n.equals("flower_tulip_" + c[0])) return c[1] + "_tulip";
        }
        for (int i = 0; i + 1 < DIRECT.length; i += 2) if (DIRECT[i].equals(n)) return DIRECT[i + 1];
        for (String s : new String[] {"wheat", "carrots", "potatoes", "beetroots", "nether_wart"})
            if (n.startsWith(s + "_stage_")) return s + "_stage" + n.substring(s.length() + 7);
        return null;
    }

    private void applyLegacyAliases() {
        Map<String, byte[]> add = new HashMap<>();
        for (Map.Entry<String, byte[]> e : raw.entrySet()) {
            String m = legacyToModern(e.getKey());
            if (m != null && !raw.containsKey(m)) add.put(m, e.getValue());
        }
        raw.putAll(add);
    }

    /** Decoded image for a key (see class doc); null if unavailable. Animated strips are cut to the first frame. */
    public synchronized Png.Image get(String key) {
        Png.Image im = cache.get(key);
        if (im != null) return im;
        try {
            int pc = key.indexOf('%'), ph = key.indexOf('#');
            if (pc > 0) {
                Png.Image side = get(key.substring(0, pc)), ov = get(key.substring(0, pc) + "_overlay");
                if (side == null) return null;
                int[] px = side.argb.clone();
                Png.Image dirt = get("dirt");          // the side may be transparent where the dirt shows: put it on dirt
                if (dirt != null && dirt.w == side.w && dirt.h == side.h) {
                    px = dirt.argb.clone();
                    for (int i = 0; i < px.length; i++) px[i] = blend(px[i], side.argb[i]);
                }
                if (ov != null && ov.w == side.w) {
                    boolean skipTint = autoTint && isColoured(ov);
                    int tint = (int) Long.parseLong(key.substring(pc + 1), 16);
                    for (int i = 0; i < px.length && i < ov.argb.length; i++) {
                        int o = skipTint ? ov.argb[i] : multiply(ov.argb[i], tint);
                        int a = o >>> 24;
                        if (a == 0) continue;
                        px[i] = blend(px[i], o);
                    }
                }
                im = new Png.Image(side.w, side.h, px);
            } else if (ph > 0) {
                Png.Image base = get(key.substring(0, ph));
                if (base == null) return null;
                int tint = (int) Long.parseLong(key.substring(ph + 1), 16);
                int[] px = new int[base.argb.length];
                boolean skipTint = autoTint && isColoured(base);
                for (int i = 0; i < px.length; i++) px[i] = skipTint ? base.argb[i] : multiply(base.argb[i], tint);
                im = new Png.Image(base.w, base.h, px);
            } else {
                byte[] b = raw.get(key);
                if (b == null) return null;
                im = Png.decode(b);
                if (im.h > im.w && im.h % im.w == 0) im = new Png.Image(im.w, im.w, Arrays.copyOf(im.argb, im.w * im.w));
            }
        } catch (Exception ex) { return null; }
        cache.put(key, im);
        return im;
    }

    private static int multiply(int argb, int rgb) {
        int a = argb >>> 24;
        int r = ((argb >> 16) & 255) * ((rgb >> 16) & 255) / 255, g = ((argb >> 8) & 255) * ((rgb >> 8) & 255) / 255, b = (argb & 255) * (rgb & 255) / 255;
        return a << 24 | r << 16 | g << 8 | b;
    }

    private static int blend(int dst, int src) {
        int a = src >>> 24;
        int r = (((src >> 16) & 255) * a + ((dst >> 16) & 255) * (255 - a)) / 255;
        int g = (((src >> 8) & 255) * a + ((dst >> 8) & 255) * (255 - a)) / 255;
        int b = ((src & 255) * a + (dst & 255) * (255 - a)) / 255;
        return 0xFF000000 | r << 16 | g << 8 | b;
    }
}

package mw.core;

import java.util.*;

/**
 * Per-block grass / foliage / water colours like the game: biome temperature+downfall looked up in the
 * colormap/grass.png and foliage.png images, a few biomes with fixed colours, and a box blur over
 * (2R+1)x(2R+1) columns for the smooth transitions.
 */
public final class BiomeTint {
    private BiomeTint() {}

    public static final class Field {
        public final int sx, sz;
        public final int[] grass, foliage, water;     // RGB per selection column, index = (z - z1) * sx + (x - x1)
        Field(int sx, int sz) { this.sx = sx; this.sz = sz; grass = new int[sx * sz]; foliage = new int[sx * sz]; water = new int[sx * sz]; }
    }

    private static final Map<String, float[]> CLIM = new HashMap<>();
    private static final Map<String, Integer> GRASS_FIXED = new HashMap<>(), FOLIAGE_FIXED = new HashMap<>(), WATER = new HashMap<>();
    private static final int DEF_GRASS = 0x91BD59, DEF_FOLIAGE = 0x77AB2F, DEF_WATER = 0x3F76E4;

    private static void c(String names, float t, float d) { for (String n : names.split(",")) CLIM.put(n, new float[] {t, d}); }
    private static void m(Map<String, Integer> map, String names, int rgb) { for (String n : names.split(",")) map.put(n, rgb); }

    static {
        c("plains,sunflower_plains,beach,dripstone_caves,deep_dark", 0.8f, 0.4f);
        c("snowy_plains,ice_spikes,frozen_river", 0.0f, 0.5f);
        c("desert", 2.0f, 0.0f);
        c("swamp,mangrove_swamp", 0.8f, 0.9f);
        c("forest,flower_forest,dark_forest", 0.7f, 0.8f);
        c("birch_forest,old_growth_birch_forest", 0.6f, 0.6f);
        c("taiga,old_growth_spruce_taiga", 0.25f, 0.8f);
        c("old_growth_pine_taiga", 0.3f, 0.8f);
        c("snowy_taiga", -0.5f, 0.4f);
        c("savanna", 1.2f, 0.0f); c("savanna_plateau", 1.0f, 0.0f); c("windswept_savanna", 1.1f, 0.0f);
        c("jungle,bamboo_jungle", 0.95f, 0.9f); c("sparse_jungle", 0.95f, 0.8f);
        c("badlands,eroded_badlands,wooded_badlands", 2.0f, 0.0f);
        c("meadow,cherry_grove", 0.5f, 0.8f); c("grove", -0.2f, 0.8f); c("snowy_slopes", -0.3f, 0.9f);
        c("frozen_peaks,jagged_peaks", -0.7f, 0.9f); c("stony_peaks", 1.0f, 0.3f);
        c("river,warm_ocean,lukewarm_ocean,deep_lukewarm_ocean,ocean,deep_ocean,cold_ocean,deep_cold_ocean,deep_frozen_ocean,lush_caves,the_void", 0.5f, 0.5f);
        c("frozen_ocean", 0.0f, 0.5f); c("snowy_beach", 0.05f, 0.3f);
        c("stony_shore,windswept_hills,windswept_gravelly_hills,windswept_forest", 0.2f, 0.3f);
        c("mushroom_fields", 0.9f, 1.0f); c("pale_garden", 0.7f, 0.8f);
        m(GRASS_FIXED, "badlands,eroded_badlands,wooded_badlands", 0x90814D);
        m(GRASS_FIXED, "cherry_grove", 0xB6DB61); m(GRASS_FIXED, "pale_garden", 0x778272); m(GRASS_FIXED, "swamp,mangrove_swamp", 0x6A7039);
        m(FOLIAGE_FIXED, "badlands,eroded_badlands,wooded_badlands", 0x9E814D);
        m(FOLIAGE_FIXED, "cherry_grove", 0xB6DB61); m(FOLIAGE_FIXED, "pale_garden", 0x878D76);
        m(FOLIAGE_FIXED, "swamp", 0x6A7039); m(FOLIAGE_FIXED, "mangrove_swamp", 0x8DB127);
        m(WATER, "warm_ocean", 0x43D5EE); m(WATER, "lukewarm_ocean,deep_lukewarm_ocean", 0x45ADF2);
        m(WATER, "cold_ocean,deep_cold_ocean", 0x3D57D6); m(WATER, "frozen_ocean,deep_frozen_ocean,frozen_river", 0x3938C9);
        m(WATER, "swamp", 0x617B64); m(WATER, "mangrove_swamp", 0x3A7A6A); m(WATER, "meadow", 0x0E4ECF);
        m(WATER, "cherry_grove", 0x5DB7EF); m(WATER, "pale_garden", 0x76889D);
    }

    private static int sample(Png.Image map, float temp, float down) {
        float t = Math.max(0f, Math.min(1f, temp)), d = Math.max(0f, Math.min(1f, down)) * t;
        int x = (int) ((1f - t) * (map.w - 1)), y = (int) ((1f - d) * (map.h - 1));
        return map.argb[y * map.w + x] & 0xFFFFFF;
    }

    /** Raw (unblended) colours of one biome: {grass, foliage, water}. */
    static int[] colours(String biome, Png.Image grassMap, Png.Image foliageMap) {
        if (biome == null) biome = "plains";
        float[] cl = CLIM.get(biome);
        if (cl == null) cl = CLIM.get("plains");
        int g = grassMap != null ? sample(grassMap, cl[0], cl[1]) : DEF_GRASS;
        int f = foliageMap != null ? sample(foliageMap, cl[0], cl[1]) : DEF_FOLIAGE;
        if (biome.equals("dark_forest")) g = ((g & 0xFEFEFE) + 0x28340A) >> 1;
        Integer v = GRASS_FIXED.get(biome); if (v != null) g = v;
        v = FOLIAGE_FIXED.get(biome); if (v != null) f = v;
        v = WATER.get(biome);
        return new int[] {g, f, v != null ? v : DEF_WATER};
    }

    private static int topY(ChunkData c, int lx, int lz, int yMax, int yMin) {
        int y = Math.min(yMax, c.maxY);
        while (y >= Math.max(yMin, c.minY)) {
            ChunkData.Section s = c.section(Math.floorDiv(y, 16));
            if (s == null || s.allAir()) { y = Math.floorDiv(y, 16) * 16 - 1; continue; }
            if (!s.get(lx, Math.floorMod(y, 16), lz).air) return y;
            y--;
        }
        return Math.max(yMin, c.minY);
    }

    /** Builds the blended colour field for the selection's columns. */
    public static Field build(JavaWorld w, Selection sel, TextureSet ts, int radius) {
        Png.Image gm = ts == null ? null : ts.get("colormap/grass"), fm = ts == null ? null : ts.get("colormap/foliage");
        int R = Math.max(0, radius);
        int W = sel.sizeX() + 2 * R, L = sel.sizeZ() + 2 * R, ox = sel.x1 - R, oz = sel.z1 - R;
        int[][] raw = new int[3][W * L];
        int[] plains = colours("plains", gm, fm);
        for (int k = 0; k < 3; k++) Arrays.fill(raw[k], plains[k]);
        for (int cz = Math.floorDiv(oz, 16); cz <= Math.floorDiv(oz + L - 1, 16); cz++) {
            for (int cx = Math.floorDiv(ox, 16); cx <= Math.floorDiv(ox + W - 1, 16); cx++) {
                ChunkData c = w.chunk(cx, cz);
                if (c == null) continue;
                Map<String, int[]> cache = new HashMap<>();
                for (int z = Math.max(oz, cz * 16); z <= Math.min(oz + L - 1, cz * 16 + 15); z++) {
                    for (int x = Math.max(ox, cx * 16); x <= Math.min(ox + W - 1, cx * 16 + 15); x++) {
                        int lx = x - cx * 16, lz = z - cz * 16;
                        String b = c.biomeAt(lx, topY(c, lx, lz, sel.y2, sel.y1), lz);
                        int[] col = cache.get(b);
                        if (col == null) { col = colours(b, gm, fm); cache.put(b, col); }
                        int i = (z - oz) * W + (x - ox);
                        for (int k = 0; k < 3; k++) raw[k][i] = col[k];
                    }
                }
            }
        }
        Field f = new Field(sel.sizeX(), sel.sizeZ());
        int[][] out = {f.grass, f.foliage, f.water};
        for (int k = 0; k < 3; k++) blur(raw[k], W, L, R, out[k], f.sx, f.sz);
        return f;
    }

    /** Box blur of RGB values; out covers the interior (offset R). */
    private static void blur(int[] src, int W, int L, int R, int[] out, int sx, int sz) {
        long[][] sat = new long[3][(W + 1) * (L + 1)];
        for (int y = 0; y < L; y++) for (int x = 0; x < W; x++) {
            int c = src[y * W + x];
            int[] ch = {(c >> 16) & 255, (c >> 8) & 255, c & 255};
            for (int k = 0; k < 3; k++)
                sat[k][(y + 1) * (W + 1) + x + 1] = ch[k] + sat[k][y * (W + 1) + x + 1] + sat[k][(y + 1) * (W + 1) + x] - sat[k][y * (W + 1) + x];
        }
        for (int z = 0; z < sz; z++) for (int x = 0; x < sx; x++) {
            int x0 = x, x1 = x + 2 * R + 1, y0 = z, y1 = z + 2 * R + 1;      // window in the padded grid (inclusive-exclusive)
            int n = (x1 - x0) * (y1 - y0);
            int rgb = 0;
            for (int k = 0; k < 3; k++) {
                long s = sat[k][y1 * (W + 1) + x1] - sat[k][y0 * (W + 1) + x1] - sat[k][y1 * (W + 1) + x0] + sat[k][y0 * (W + 1) + x0];
                rgb |= (int) (s / n) << (16 - 8 * k);
            }
            out[z * sx + x] = rgb;
        }
    }
}

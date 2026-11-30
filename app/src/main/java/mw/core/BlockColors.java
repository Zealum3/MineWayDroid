package mw.core;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Top-down map colours. Table from Mineways + keyword heuristics for everything else. */
public final class BlockColors {
    private static final Map<String, Integer> TABLE = new HashMap<>();
    private static final Map<String, Float> ALPHA = new HashMap<>();
    private static final Map<String, Integer> CACHE = new HashMap<>();

    private static final String[][] DYES = {
        {"white", "E9ECEC"}, {"orange", "F07613"}, {"magenta", "BD44B3"}, {"light_blue", "3AAFD9"},
        {"yellow", "F8C527"}, {"lime", "70B919"}, {"pink", "ED8DAC"}, {"gray", "3E4447"},
        {"light_gray", "8E8E86"}, {"cyan", "158991"}, {"purple", "792AAC"}, {"blue", "35399D"},
        {"brown", "724728"}, {"green", "546D1B"}, {"red", "A12722"}, {"black", "141519"}};

    private static final String[] SUFFIXES = {"_stairs", "_slab", "_wall", "_fence_gate", "_fence", "_button",
        "_pressure_plate", "_wall_sign", "_sign", "_wall_hanging_sign", "_hanging_sign", "_door", "_trapdoor",
        "_wall_banner", "_banner", "_wall_head", "_head", "_wall_torch", "_carpet", "_pane", "_bed", "_candle",
        "_shulker_box", "_glazed_terracotta", "_concrete_powder", "_concrete", "_wool", "_stained_glass_pane",
        "_stained_glass", "_terracotta"};

    static {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(
                BlockColors.class.getResourceAsStream("/block_colors.txt"), StandardCharsets.UTF_8))) {
            String l;
            while ((l = r.readLine()) != null) {
                if (l.startsWith("#") || l.isEmpty()) continue;
                int e = l.indexOf('=');
                String[] v = l.substring(e + 1).split(",");
                String n = l.substring(0, e);
                TABLE.put(n, Integer.parseInt(v[0], 16));
                if (v.length > 1) ALPHA.put(n, Float.parseFloat(v[1]));
            }
        } catch (Exception ex) {
            throw new RuntimeException("block_colors.txt missing", ex);
        }
        // Names that differ between Mineways' table and Minecraft ids.
        TABLE.put("grass_block", 0x8CBD57); TABLE.put("short_grass", 0x8CBD57); TABLE.put("tall_grass", 0x8CBD57);
        TABLE.put("water", 0x295DFE); TABLE.put("lava", 0xF56D00); TABLE.put("snow", 0xFFFFFF);
        TABLE.put("snow_block", 0xFFFFFF); TABLE.put("ice", 0x8CB4FF); ALPHA.put("ice", 0.75f);
        TABLE.put("seagrass", 0x2F7F3A); TABLE.put("kelp", 0x3B7F3A); TABLE.put("kelp_plant", 0x3B7F3A);
        TABLE.put("tall_seagrass", 0x2F7F3A);
        ALPHA.put("glass", 0.5f); ALPHA.put("glass_pane", 0.5f);
    }

    public static synchronized int rgb(String n) {
        Integer c = CACHE.get(n);
        if (c == null) { c = compute(n); CACHE.put(n, c); }
        return c;
    }

    public static float alpha(String n) {
        Float a = ALPHA.get(n);
        if (a != null) return a;
        if (n.endsWith("stained_glass") || n.endsWith("stained_glass_pane")) return 0.6f;
        return 1f;
    }

    private static int compute(String n) {
        Integer t = TABLE.get(n);
        if (t != null) return t;
        if (n.endsWith("_leaves")) return n.startsWith("birch") ? 0x80A755 : n.startsWith("spruce") ? 0x3D6B3D
                : n.startsWith("cherry") ? 0xE8A5C8 : n.startsWith("azalea") || n.startsWith("flowering") ? 0x6A8A3A : 0x4E9A2A;
        for (String[] d : DYES) {
            if (n.startsWith(d[0] + "_")) {
                int base = Integer.parseInt(d[1], 16);
                if (n.contains("terracotta")) return mix(base, 0x985F45, 0.55f);
                return base;
            }
        }
        String base = n;
        for (String s : SUFFIXES) if (base.endsWith(s)) { base = base.substring(0, base.length() - s.length()); break; }
        if (!base.equals(n)) {
            for (String cand : new String[] {base, base + "_planks", base + "_block", base + "_bricks", base + "s", base + "_log"}) {
                t = TABLE.get(cand);
                if (t != null) return t;
            }
        }
        if (n.contains("stripped_") ) { t = TABLE.get(n.replace("stripped_", "")); if (t != null) return t; }
        if (n.endsWith("_log") || n.endsWith("_wood") || n.endsWith("_stem") || n.endsWith("_hyphae")) return 0x695333;
        if (n.endsWith("_planks")) return 0x9C8149;
        if (n.contains("deepslate")) return 0x4B4B50;
        if (n.contains("copper")) return n.contains("oxidized") ? 0x52A386 : n.contains("weathered") ? 0x6C9A7A
                : n.contains("exposed") ? 0xA08673 : 0xC06C4C;
        if (n.contains("ore")) return 0x7C7C7C;
        if (n.contains("stone") || n.contains("brick") || n.contains("basalt") || n.contains("tuff")) return 0x7F7F7F;
        if (n.contains("sand")) return 0xDCD0A6;
        if (n.contains("nether") || n.contains("crimson") || n.contains("warped")) return n.contains("warped") ? 0x167E86 : 0x6F2A2A;
        if (n.contains("coral")) return 0xD05080;
        if (n.contains("flower") || n.contains("tulip") || n.contains("orchid") || n.contains("allium") || n.contains("bush")) return 0x6F9F3A;
        if (n.contains("moss") || n.contains("vine") || n.contains("fern") || n.contains("sapling") || n.contains("azalea")) return 0x5E8F36;
        int h = n.hashCode();
        return 0x60 + (((h >> 16) & 0x7F)) << 16 | (0x60 + ((h >> 8) & 0x7F)) << 8 | (0x60 + (h & 0x7F));
    }

    static int mix(int a, int b, float t) {
        int r = (int) (((a >> 16) & 255) * (1 - t) + ((b >> 16) & 255) * t);
        int g = (int) (((a >> 8) & 255) * (1 - t) + ((b >> 8) & 255) * t);
        int bl = (int) ((a & 255) * (1 - t) + (b & 255) * t);
        return r << 16 | g << 8 | bl;
    }
}

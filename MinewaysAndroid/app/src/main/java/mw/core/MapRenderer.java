package mw.core;

/** Top-down chunk renderer (Mineways-style: everything above yMax is cut away). */
public final class MapRenderer {
    private MapRenderer() {}

    public static final int EMPTY = 0;    // transparent pixel: no chunk here

    /** Fills out[256] (index z*16+x) with ARGB colours. */
    public static void render(ChunkData c, int yMax, int[] out) {
        int[] h = new int[256];
        int top = Math.min(yMax, c.maxY);
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int y = top;
            BlockState b = null;
            while (y >= c.minY) {
                ChunkData.Section s = c.section(Math.floorDiv(y, 16));
                if (s == null || s.allAir()) { y = Math.floorDiv(y, 16) * 16 - 1; continue; }
                BlockState t = s.get(x, Math.floorMod(y, 16), z);
                if (!t.air) { b = t; break; }
                y--;
            }
            int i = z * 16 + x;
            if (b == null) { out[i] = 0xFF101010; h[i] = c.minY; continue; }
            h[i] = y;
            int rgb = b.rgb;
            if (b.alpha < 0.99f) {
                int depth = 0, yy = y - 1;
                BlockState under = null;
                while (yy >= c.minY && depth < 40) {
                    BlockState u = c.get(x, yy, z);
                    if (u.air) { yy--; continue; }
                    if (u.alpha < 0.99f && u.water == b.water) { depth++; yy--; continue; }
                    under = u; break;
                }
                float a = b.water ? Math.min(0.92f, 0.42f + 0.05f * depth) : b.alpha;
                int below = under == null ? 0x202020 : under.rgb;
                rgb = BlockColors.mix(below, b.rgb, a);
                if (b.water) h[i] = y - depth;   // no relief on water
                out[i] = 0xFF000000 | rgb;
                continue;
            }
            out[i] = 0xFF000000 | rgb;
        }
        for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
            int i = z * 16 + x;
            if (out[i] == 0xFF101010) continue;
            int hn = z > 0 ? h[i - 16] : h[i];
            float f = 1f + Math.max(-0.18f, Math.min(0.18f, (h[i] - 64) * 0.0025f));
            if (h[i] > hn) f += 0.10f; else if (h[i] < hn) f -= 0.10f;
            int c0 = out[i];
            int r = clamp(((c0 >> 16) & 255) * f), g = clamp(((c0 >> 8) & 255) * f), bl = clamp((c0 & 255) * f);
            out[i] = 0xFF000000 | r << 16 | g << 8 | bl;
        }
    }

    private static int clamp(float v) { return v < 0 ? 0 : v > 255 ? 255 : (int) v; }
}

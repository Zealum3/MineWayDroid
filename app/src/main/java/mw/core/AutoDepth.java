package mw.core;

/** Mineways-style automatic depth: the lowest visible surface block in the selected area (area expanded by one block). */
public final class AutoDepth {
    private AutoDepth() {}

    public static final int NONE = Integer.MIN_VALUE;

    /** Returns the lowest Y of the first non-transparent, non-plant block seen from yMax downwards, or NONE. */
    public static int minSurfaceHeight(JavaWorld w, int x1, int z1, int x2, int z2, int yMax) {
        x1--; z1--; x2++; z2++;
        int best = Integer.MAX_VALUE;
        for (int cz = Math.floorDiv(z1, 16); cz <= Math.floorDiv(z2, 16); cz++) {
            for (int cx = Math.floorDiv(x1, 16); cx <= Math.floorDiv(x2, 16); cx++) {
                ChunkData c = w.chunk(cx, cz);
                if (c == null) continue;
                for (int z = Math.max(z1, cz * 16); z <= Math.min(z2, cz * 16 + 15); z++) {
                    for (int x = Math.max(x1, cx * 16); x <= Math.min(x2, cx * 16 + 15); x++) {
                        int y = Math.min(yMax, c.maxY);
                        while (y >= c.minY) {
                            ChunkData.Section sec = c.section(Math.floorDiv(y, 16));
                            if (sec == null || sec.allAir()) { y = Math.floorDiv(y, 16) * 16 - 1; continue; }
                            BlockState b = sec.get(x - cx * 16, Math.floorMod(y, 16), z - cz * 16);
                            if (!b.air && b.alpha >= 0.99f) {
                                BlockModels.Model m = BlockModels.build(b, false, null);
                                if (m != null && m.planes.isEmpty()) break;
                            }
                            y--;
                        }
                        if (y >= c.minY && y < best) best = y;
                    }
                }
            }
        }
        return best == Integer.MAX_VALUE ? NONE : best;
    }
}

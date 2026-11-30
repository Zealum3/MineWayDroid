package mw.core;

import java.io.IOException;
import java.util.*;

/** The selected blocks as one dense array (short palette indices). Used by schem / mcstructure / obj. */
public final class SelectionGrid {
    public static final long MAX_BLOCKS = 64L * 1024 * 1024;

    public final int sx, sy, sz;
    public final List<BlockState> palette = new ArrayList<>();
    public final short[] idx;                      // index = (y * sz + z) * sx + x
    public final List<Nbt.Compound> blockEntities = new ArrayList<>();   // x,y,z relative to the selection
    public int dataVersion = 0;
    private final Map<BlockState, Integer> lookup = new HashMap<>();

    public SelectionGrid(Selection sel) throws IOException {
        if (sel.volume() > MAX_BLOCKS) throw new IOException("Выделение слишком большое для этого формата ("
                + sel.volume() / 1000000 + " млн блоков, максимум " + MAX_BLOCKS / 1000000 + " млн)");
        sx = sel.sizeX(); sy = sel.sizeY(); sz = sel.sizeZ();
        idx = new short[sx * sy * sz];
        pal(BlockState.AIR);
    }

    private int pal(BlockState b) {
        Integer i = lookup.get(b);
        if (i == null) {
            i = palette.size();
            if (i >= Short.MAX_VALUE) throw new IllegalStateException("too many distinct block states");
            palette.add(b); lookup.put(b, i);
        }
        return i;
    }

    public static SelectionGrid load(JavaWorld w, Selection sel, boolean withBlockEntities, Progress pr) throws IOException {
        SelectionGrid g = new SelectionGrid(sel);
        int total = sel.chunkCount(), done = 0;
        for (int cz = sel.minCz(); cz <= sel.maxCz(); cz++) {
            for (int cx = sel.minCx(); cx <= sel.maxCx(); cx++) {
                if (pr != null) { if (pr.cancelled()) throw new IOException("Отменено"); pr.update(done++, total, "Чтение чанков"); }
                ChunkData c = w.chunk(cx, cz);
                if (c == null) continue;
                g.dataVersion = Math.max(g.dataVersion, c.dataVersion);
                int x0 = Math.max(sel.x1, cx * 16), x1 = Math.min(sel.x2, cx * 16 + 15);
                int z0 = Math.max(sel.z1, cz * 16), z1 = Math.min(sel.z2, cz * 16 + 15);
                for (int sy = Math.floorDiv(Math.max(sel.y1, c.minY), 16); sy <= Math.floorDiv(Math.min(sel.y2, c.maxY), 16); sy++) {
                    ChunkData.Section s = c.section(sy);
                    if (s == null || s.allAir()) continue;
                    int y0 = Math.max(sel.y1, sy * 16), y1 = Math.min(sel.y2, sy * 16 + 15);
                    for (int y = y0; y <= y1; y++) for (int z = z0; z <= z1; z++) for (int x = x0; x <= x1; x++) {
                        BlockState b = s.get(x - cx * 16, y - sy * 16, z - cz * 16);
                        if (b.air) continue;
                        g.idx[((y - sel.y1) * g.sz + (z - sel.z1)) * g.sx + (x - sel.x1)] = (short) g.pal(b);
                    }
                }
                if (withBlockEntities) for (Nbt.Compound be : c.blockEntities) {
                    int bx = be.i("x", Integer.MIN_VALUE), by = be.i("y", 0), bz = be.i("z", 0);
                    if (!sel.contains(bx, by, bz)) continue;
                    Nbt.Compound k = be.copy();
                    k.put("x", bx - sel.x1); k.put("y", by - sel.y1); k.put("z", bz - sel.z1);
                    g.blockEntities.add(k);
                }
            }
        }
        return g;
    }

    public BlockState at(int x, int y, int z) { return palette.get(idx[(y * sz + z) * sx + x]); }
}

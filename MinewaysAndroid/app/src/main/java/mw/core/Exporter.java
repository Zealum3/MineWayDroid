package mw.core;

import java.io.IOException;
import java.io.OutputStream;

public final class Exporter {
    private Exporter() {}

    public static void run(JavaWorld w, Selection sel, Format f, ExportOptions o, OutputStream out, Progress p) throws IOException {
        switch (f) {
            case JAVA_WORLD: JavaWorldExporter.export(w, sel, o, out, p); break;
            case BEDROCK_WORLD: BedrockWorldExporter.export(w, sel, o, out, p); break;
            case SCHEM: SchemExporter.export(w, sel, o, out, p); break;
            case MCSTRUCTURE: McStructureExporter.export(w, sel, o, out, p); break;
            case OBJ: ObjExporter.export(w, sel, o, out, p); break;
        }
    }

    /** Chunk-aligned shift applied to world exports (blocks). */
    public static int[] shift(Selection sel, ExportOptions o) {
        if (!o.shiftToOrigin) return new int[] {0, 0};
        return new int[] {-sel.minCx() * 16, -sel.minCz() * 16};
    }

    /** Highest non-air block inside the selection at its centre column (for spawn point), or sel.y2. */
    static int spawnY(JavaWorld w, Selection sel, int x, int z) {
        ChunkData c = w.chunk(Math.floorDiv(x, 16), Math.floorDiv(z, 16));
        if (c == null) return sel.y2;
        for (int y = Math.min(sel.y2, c.maxY); y >= Math.max(sel.y1, c.minY); y--)
            if (!c.get(Math.floorMod(x, 16), y, Math.floorMod(z, 16)).air) return y + 1;
        return sel.y2;
    }
}

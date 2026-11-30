package mw.core;

import java.io.IOException;
import java.io.OutputStream;
import java.util.*;

/** Bedrock .mcstructure (little-endian NBT) - loads with /structure load or a Structure Block. */
public final class McStructureExporter {
    private McStructureExporter() {}

    public static void export(JavaWorld w, Selection sel, ExportOptions o, OutputStream out, Progress p) throws IOException {
        SelectionGrid g = SelectionGrid.load(w, sel, false, p);
        List<BedrockConverter.Block> pal = new ArrayList<>();
        Map<String, Integer> lookup = new HashMap<>();
        int[] map = new int[g.palette.size()];
        int[] wmap = new int[g.palette.size()];
        int waterIdx = -1;
        for (int i = 0; i < map.length; i++) {
            BedrockConverter.Block b = BedrockConverter.convert(g.palette.get(i));
            Integer id = lookup.get(b.key);
            if (id == null) { id = pal.size(); pal.add(b); lookup.put(b.key, id); }
            map[i] = id;
            wmap[i] = -1;
            if (b.waterlogged) {
                if (waterIdx < 0) {
                    BedrockConverter.Block wb = BedrockConverter.WATER;
                    Integer wid = lookup.get(wb.key);
                    if (wid == null) { wid = pal.size(); pal.add(wb); lookup.put(wb.key, wid); }
                    waterIdx = wid;
                }
                wmap[i] = waterIdx;
            }
        }
        int vol = g.sx * g.sy * g.sz;
        Nbt.NList l0 = new Nbt.NList(), l1 = new Nbt.NList();
        int n = 0;
        for (int x = 0; x < g.sx; x++) for (int y = 0; y < g.sy; y++) for (int z = 0; z < g.sz; z++) {
            int gi = g.idx[(y * g.sz + z) * g.sx + x];
            l0.add(map[gi]); l1.add(wmap[gi]);
            if (p != null && (++n & 0xFFFFF) == 0) { if (p.cancelled()) throw new IOException("Отменено"); p.update(n, vol, "Сборка структуры"); }
        }
        Nbt.NList palette = new Nbt.NList();
        for (BedrockConverter.Block b : pal) palette.add(b.toNbt());
        Nbt.NList layers = new Nbt.NList(); layers.add(l0); layers.add(l1);
        Nbt.Compound def = new Nbt.Compound().set("block_palette", palette).set("block_position_data", new Nbt.Compound());
        Nbt.Compound structure = new Nbt.Compound().set("block_indices", layers).set("entities", new Nbt.NList())
                .set("palette", new Nbt.Compound().set("default", def));
        Nbt.Compound root = new Nbt.Compound().set("format_version", 1)
                .set("size", new Nbt.NList(Arrays.asList(g.sx, g.sy, g.sz)))
                .set("structure", structure)
                .set("structure_world_origin", new Nbt.NList(Arrays.asList(0, 0, 0)));
        out.write(Nbt.write(root, "", true));
        out.flush();
    }
}

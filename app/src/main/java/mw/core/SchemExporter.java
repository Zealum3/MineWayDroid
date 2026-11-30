package mw.core;

import java.io.IOException;
import java.io.OutputStream;
import java.util.*;

/** Sponge Schematic v2 (.schem, gzip NBT) - WorldEdit, FAWE, Litematica converters, Mineways itself. */
public final class SchemExporter {
    private SchemExporter() {}

    public static void export(JavaWorld w, Selection sel, ExportOptions o, OutputStream out, Progress p) throws IOException {
        SelectionGrid g = SelectionGrid.load(w, sel, o.blockEntities, p);
        if (g.sx > 65535 || g.sy > 65535 || g.sz > 65535) throw new IOException("Слишком большая область для .schem");
        Nbt.Compound pal = new Nbt.Compound();
        for (int i = 0; i < g.palette.size(); i++) pal.put(g.palette.get(i).key, i);
        Out data = new Out(false, g.idx.length + 16);
        for (short s : g.idx) data.varint(s);
        Nbt.NList bes = new Nbt.NList();
        for (Nbt.Compound be : g.blockEntities) {
            Nbt.Compound c = be.copy();
            Object id = c.remove("id");
            int x = c.i("x", 0), y = c.i("y", 0), z = c.i("z", 0);
            c.remove("x"); c.remove("y"); c.remove("z");
            Nbt.Compound r = new Nbt.Compound();
            r.set("Id", id == null ? "minecraft:air" : id).set("Pos", new int[] {x, y, z});
            r.putAll(c);
            bes.add(r);
        }
        Nbt.Compound root = new Nbt.Compound().set("Version", 2).set("DataVersion", Math.max(g.dataVersion, 1519))
            .set("Width", (short) g.sx).set("Height", (short) g.sy).set("Length", (short) g.sz)
            .set("Offset", new int[] {0, 0, 0}).set("PaletteMax", g.palette.size()).set("Palette", pal)
            .set("BlockData", data.toArray()).set("BlockEntities", bes);
        out.write(Nbt.gzip(Nbt.write(root, "Schematic", false)));
        out.flush();
    }
}

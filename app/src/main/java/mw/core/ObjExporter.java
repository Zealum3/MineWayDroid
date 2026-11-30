package mw.core;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Plain-colour OBJ + MTL (hidden faces removed, 1 block = 1 unit, Y up). Zip with model.obj / model.mtl. */
public final class ObjExporter {
    private ObjExporter() {}

    // output-space normals; neighbour in source space is (nx, ny, -nz)
    private static final int[][] N = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
    private static final int[][] U = {{0, 1, 0}, {0, 0, 1}, {0, 0, 1}, {1, 0, 0}, {1, 0, 0}, {0, 1, 0}};
    private static final int[][] V = {{0, 0, 1}, {0, 1, 0}, {1, 0, 0}, {0, 0, 1}, {0, 1, 0}, {1, 0, 0}};

    private static boolean skipped(BlockState b) {
        String n = b.name.substring(b.name.indexOf(':') + 1);
        return b.air || n.endsWith("grass") || n.contains("flower") || n.contains("torch") || n.contains("sapling")
            || n.equals("fern") || n.equals("vine") || n.contains("carpet") || n.endsWith("_pane") || n.endsWith("_sign")
            || n.endsWith("button") || n.equals("lever") || n.contains("rail") || n.equals("snow") || n.equals("seagrass")
            || n.equals("kelp") || n.equals("kelp_plant") || n.equals("tall_seagrass") || n.endsWith("_fence") || n.endsWith("_wall")
            || n.contains("tulip") || n.equals("dandelion") || n.equals("poppy") || n.equals("lily_pad") || n.equals("cobweb");
    }

    public static void export(JavaWorld w, Selection sel, ExportOptions o, OutputStream out, Progress p) throws IOException {
        SelectionGrid g = SelectionGrid.load(w, sel, false, p);
        boolean[] solid = new boolean[g.palette.size()], visible = new boolean[g.palette.size()];
        for (int i = 0; i < solid.length; i++) {
            BlockState b = g.palette.get(i);
            visible[i] = !skipped(b);
            solid[i] = visible[i] && b.alpha >= 0.99f;
        }
        Map<Long, Integer> verts = new HashMap<>();
        List<int[]> vlist = new ArrayList<>();
        Map<Integer, List<int[]>> quads = new TreeMap<>();
        int total = g.sy, rows = 0;
        for (int y = 0; y < g.sy; y++) {
            if (p != null) { if (p.cancelled()) throw new IOException("Отменено"); p.update(rows++, total, "Построение граней"); }
            for (int z = 0; z < g.sz; z++) for (int x = 0; x < g.sx; x++) {
                int pi = g.idx[(y * g.sz + z) * g.sx + x];
                if (!visible[pi]) continue;
                BlockState b = g.palette.get(pi);
                for (int f = 0; f < 6; f++) {
                    int nx = x + N[f][0], ny = y + N[f][1], nz = z - N[f][2];
                    if (nx >= 0 && nx < g.sx && ny >= 0 && ny < g.sy && nz >= 0 && nz < g.sz) {
                        int ni = g.idx[(ny * g.sz + nz) * g.sx + nx];
                        if (solid[ni]) continue;
                        if (visible[ni] && g.palette.get(ni).water && b.water) continue;
                        if (ni == pi && b.alpha < 0.99f) continue;
                    }
                    // cube in output space: X=x, Y=y, Z=-z-1 .. -z
                    int X0 = x, Y0 = y, Z0 = -z - 1;
                    int bx = X0 + (N[f][0] > 0 ? 1 : 0), by = Y0 + (N[f][1] > 0 ? 1 : 0), bz = Z0 + (N[f][2] > 0 ? 1 : 0);
                    int[] q = new int[4];
                    for (int c = 0; c < 4; c++) {
                        int a = (c == 1 || c == 2) ? 1 : 0, bb = (c == 2 || c == 3) ? 1 : 0;
                        int vx = bx + U[f][0] * a + V[f][0] * bb, vy = by + U[f][1] * a + V[f][1] * bb, vz = bz + U[f][2] * a + V[f][2] * bb;
                        long k = ((long) (vx + 1000000) << 42) ^ ((long) (vy + 1000000) << 21) ^ (vz + 1000000);
                        Integer vi = verts.get(k);
                        if (vi == null) { vi = vlist.size() + 1; vlist.add(new int[] {vx, vy, vz}); verts.put(k, vi); }
                        q[c] = vi;
                    }
                    int col = b.water ? (0x80000000 | b.rgb) : b.rgb;
                    List<int[]> l = quads.get(col);
                    if (l == null) { l = new ArrayList<>(); quads.put(col, l); }
                    l.add(q);
                }
            }
        }
        ZipOutputStream zip = new ZipOutputStream(out);
        zip.putNextEntry(new ZipEntry("model.mtl"));
        Writer mw = new BufferedWriter(new OutputStreamWriter(zip, "UTF-8"));
        for (int col : quads.keySet()) {
            boolean water = (col & 0x80000000) != 0;
            int rgb = col & 0xFFFFFF;
            mw.write(String.format(Locale.ROOT, "newmtl c%06X%s\nKd %.4f %.4f %.4f\nd %s\n\n", rgb, water ? "w" : "",
                ((rgb >> 16) & 255) / 255f, ((rgb >> 8) & 255) / 255f, (rgb & 255) / 255f, water ? "0.6" : "1.0"));
        }
        mw.flush();
        zip.closeEntry();
        zip.putNextEntry(new ZipEntry("model.obj"));
        Writer ow = new BufferedWriter(new OutputStreamWriter(zip, "UTF-8"), 1 << 16);
        ow.write("# Mineways Android export\nmtllib model.mtl\n");
        for (int[] v : vlist) ow.write("v " + v[0] + " " + v[1] + " " + v[2] + "\n");
        for (Map.Entry<Integer, List<int[]>> e : quads.entrySet()) {
            boolean water = (e.getKey() & 0x80000000) != 0;
            ow.write(String.format(Locale.ROOT, "usemtl c%06X%s\n", e.getKey() & 0xFFFFFF, water ? "w" : ""));
            for (int[] q : e.getValue()) ow.write("f " + q[0] + " " + q[1] + " " + q[2] + " " + q[3] + "\n");
        }
        ow.flush();
        zip.closeEntry();
        zip.finish();
    }
}

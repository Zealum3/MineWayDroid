package mw.core;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/**
 * OBJ + MTL (+ PNG textures) export, Mineways style: hidden faces removed, real geometry for slabs, stairs, fences,
 * plants, doors..., optional textures from a resource pack, model lowered to the Blender floor.
 * 1 block = 1 unit, Y up, Minecraft +Z (south) maps to -Z.
 */
public final class ObjExporter {
    private ObjExporter() {}

    private static final int S = 160;    // output units per block (1/10 of a sixteenth)
    private static final int[][] N = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
    private static final int[][] U = {{0, 1, 0}, {0, 0, 1}, {0, 0, 1}, {1, 0, 0}, {1, 0, 0}, {0, 1, 0}};
    private static final int[][] V = {{0, 0, 1}, {0, 1, 0}, {1, 0, 0}, {0, 0, 1}, {0, 1, 0}, {1, 0, 0}};
    private static final int[] TEXFACE = {BlockModels.EAST, BlockModels.WEST, BlockModels.UP, BlockModels.DOWN, BlockModels.NORTH, BlockModels.SOUTH};
    private static final int[][] NB = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, -1}, {0, 0, 1}};   // source-space neighbours

    private static final class IntBuf {
        int[] a = new int[256]; int n;
        void add(int v) { if (n == a.length) a = Arrays.copyOf(a, n * 2); a[n++] = v; }
    }

    private static final class Mat {
        final String name; final String texKey; final int rgb; final boolean alpha, water;
        Mat(String name, String texKey, int rgb, boolean alpha, boolean water) { this.name = name; this.texKey = texKey; this.rgb = rgb; this.alpha = alpha; this.water = water; }
    }

    private static final class Builder {
        final TextureSet ts;
        final Map<Long, Integer> verts = new HashMap<>();
        final List<int[]> vlist = new ArrayList<>();
        final Map<String, Mat> mats = new LinkedHashMap<>();
        final Map<String, IntBuf> quads = new LinkedHashMap<>();
        final Map<String, Boolean> alphaCache = new HashMap<>();
        final Set<String> missing = new TreeSet<>();
        int minY = Integer.MAX_VALUE, minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE;
        ExportOptions o; BiomeTint.Field field;
        final Map<Integer, String> hexCache = new HashMap<>();
        Builder(TextureSet ts) { this.ts = ts; }

        private String hex(int rgb) {
            int q = ((rgb >> 16) & 0xF8 | 4) << 16 | ((rgb >> 8) & 0xF8 | 4) << 8 | (rgb & 0xF8 | 4);   // 8-step quantisation keeps variants few
            String h = hexCache.get(q);
            if (h == null) { h = String.format("%06X", q); hexCache.put(q, h); }
            return h;
        }

        /** Resolves tint markers of a texture key for the block in grid column (gx, gz). */
        String res(String key, int gx, int gz) {
            if (key == null) return null;
            int p = key.indexOf('@');
            if (p < 0) {
                int e = key.indexOf("#=");
                if (e < 0) return key;
                boolean on = o.biomeTint || o.foliageTint != null;
                return on ? key.substring(0, e) + "#" + key.substring(e + 2) : key.substring(0, e);
            }
            char kind = key.charAt(p + 1);
            String head = key.substring(0, p);
            String hx;
            if (field != null) {
                int[] arr = kind == 'G' ? field.grass : kind == 'F' ? field.foliage : field.water;
                hx = hex(arr[gz * field.sx + gx]);
            } else hx = kind == 'G' ? o.grassTint : kind == 'F' ? o.foliageTint : "3F76E4";
            if (hx == null) return head.endsWith("%") ? head + "FFFFFF" : head.substring(0, head.length() - 1);
            return head + hx;
        }

        boolean texAlpha(String key) {
            if (key == null || ts == null) return false;
            Boolean b = alphaCache.get(key);
            if (b == null) {
                int cut = key.length();
                for (char ch : new char[] {'#', '%'}) { int i = key.indexOf(ch); if (i >= 0 && i < cut) cut = i; }
                Png.Image im = ts.get(key.substring(0, cut));
                b = im != null && im.hasAlpha(); alphaCache.put(key, b);
            }
            return b;
        }

        /** Material for a face texture key (or flat colour when absent / unavailable). */
        Mat material(String key, BlockState s, boolean water) {
            boolean usable = key != null && ts != null && ts.get(key) != null;
            if (ts != null && !usable) missing.add(key != null ? "texture: " + key : "block: " + s.name);
            String name = usable ? "t_" + key.replaceAll("[^A-Za-z0-9_]", "_") : String.format("c_%06X%s", s.rgb & 0xFFFFFF, water ? "_w" : "");
            Mat m = mats.get(name);
            if (m == null) {
                m = new Mat(name, usable ? key : null, s.rgb, usable && texAlpha(key) && !water, water);
                mats.put(name, m); quads.put(name, new IntBuf());
            }
            return m;
        }

        int vert(int x, int y, int z) {
            long k = ((long) (x + 4000000) << 42) ^ ((long) (y + 4000000) << 21) ^ (long) (z + 4000000);
            Integer i = verts.get(k);
            if (i == null) {
                i = vlist.size() + 1; vlist.add(new int[] {x, y, z}); verts.put(k, i);
                if (y < minY) minY = y;
                if (x < minX) minX = x; if (x > maxX) maxX = x; if (z < minZ) minZ = z; if (z > maxZ) maxZ = z;
            }
            return i;
        }

        void quad(Mat m, int[][] pos, int[][] uvv) {
            IntBuf b = quads.get(m.name);
            for (int i = 0; i < 4; i++) { b.add(vert(pos[i][0], pos[i][1], pos[i][2])); b.add(uvv[i][0]); b.add(uvv[i][1]); }
        }
    }

    public static void export(JavaWorld w, Selection sel, ExportOptions o, OutputStream out, Progress p) throws IOException {
        SelectionGrid g = SelectionGrid.load(w, sel, false, p);
        TextureSet ts = o.textures;
        int floorY = o.objAutoFloor ? AutoDepth.minSurfaceHeight(w, sel.x1, sel.z1, sel.x2, sel.z2, sel.y2) : AutoDepth.NONE;
        int np = g.palette.size();
        BlockModels.Model[] model = new BlockModels.Model[np], modelLiq = new BlockModels.Model[np];
        boolean[] occl = new boolean[np], liquid = new boolean[np];
        Builder bd = new Builder(ts);
        bd.o = o;
        if (o.biomeTint && ts != null && ts.has("colormap/grass")) bd.field = BiomeTint.build(w, sel, ts, o.biomeBlend);
        for (int i = 0; i < np; i++) {
            BlockState s = g.palette.get(i);
            model[i] = BlockModels.build(s, false, ts);
            modelLiq[i] = model[i] != null && model[i].water ? BlockModels.build(s, true, ts) : model[i];
            liquid[i] = model[i] != null && model[i].water;
            BlockModels.Model m = model[i];
            if (m != null && m.fullCube && !m.cutout && s.alpha >= 0.99f) {
                boolean a = false;
                for (String t : m.boxes.get(0).tex) a |= bd.texAlpha(t);
                occl[i] = !a;
            }
        }

        for (int y = 0; y < g.sy; y++) {
            if (p != null) { if (p.cancelled()) throw new IOException("Отменено"); p.update(y, g.sy, "Построение граней"); }
            for (int z = 0; z < g.sz; z++) for (int x = 0; x < g.sx; x++) {
                int pi = g.idx[(y * g.sz + z) * g.sx + x];
                if (model[pi] == null) continue;
                BlockState s = g.palette.get(pi);
                BlockModels.Model m = model[pi];
                if (liquid[pi]) {
                    int above = y + 1 < g.sy ? g.idx[((y + 1) * g.sz + z) * g.sx + x] : 0;
                    m = modelLiq[pi] == null || above != pi ? model[pi] : modelLiq[pi];
                }
                for (BlockModels.Box bx : m.boxes) emitBox(bd, g, s, m, bx, pi, x, y, z, occl, liquid);
                for (BlockModels.Plane pl : m.planes) emitPlane(bd, s, pl, x, y, z);
            }
        }

        // ---- materials / atlas
        boolean atlas = o.objAtlas && ts != null;
        List<Mat> usedTex = new ArrayList<>();
        Set<String> waterKeys = new HashSet<>();
        for (Mat m : bd.mats.values()) if (bd.quads.get(m.name).n > 0 && m.texKey != null) { usedTex.add(m); if (m.water) waterKeys.add(m.texKey); }
        TextureAtlas.Packed pk = null;
        Map<String, Integer> tileOf = new HashMap<>();
        if (atlas && !usedTex.isEmpty()) {
            List<String> keys = new ArrayList<>();
            for (Mat m : usedTex) if (!keys.contains(m.texKey)) keys.add(m.texKey);
            pk = TextureAtlas.pack(ts, keys, waterKeys);
            for (int i = 0; i < pk.names.size(); i++) tileOf.put(pk.names.get(i), i);
        }
        Map<String, List<Mat>> targets = new LinkedHashMap<>();
        for (Mat m : bd.mats.values()) {
            if (bd.quads.get(m.name).n == 0) continue;
            String tn = atlas && m.texKey != null ? (m.water ? "atlas_water" : m.alpha ? "atlas_cutout" : "atlas_opaque") : m.name;
            List<Mat> l = targets.get(tn);
            if (l == null) { l = new ArrayList<>(); targets.put(tn, l); }
            l.add(m);
        }

        // ---- faces with final texture coordinates
        Map<Long, Integer> vtIdx = new HashMap<>();
        List<float[]> vtOut = new ArrayList<>();
        Map<String, IntBuf> outFaces = new LinkedHashMap<>();
        for (Map.Entry<String, List<Mat>> t : targets.entrySet()) {
            IntBuf of = new IntBuf();
            outFaces.put(t.getKey(), of);
            for (Mat m : t.getValue()) {
                IntBuf q = bd.quads.get(m.name);
                Integer tile = atlas && m.texKey != null && pk != null ? tileOf.get(m.texKey) : null;
                for (int i = 0; i < q.n; i += 12) for (int k = 0; k < 4; k++) {
                    int vi = q.a[i + k * 3];
                    float u = q.a[i + k * 3 + 1] / (float) S, v = q.a[i + k * 3 + 2] / (float) S;
                    if (tile != null) {
                        int col = tile % pk.cols, row = tile / pk.cols;
                        float e = 0.25f / pk.tile;
                        u = (col + e + u * (1 - 2 * e)) / pk.cols;
                        v = 1f - (row + e + (1f - v) * (1 - 2 * e)) / pk.rows;
                    }
                    long key = ((long) Math.round(u * 100000) << 32) ^ (Math.round(v * 100000) & 0xFFFFFFFFL);
                    Integer id = vtIdx.get(key);
                    if (id == null) { id = vtOut.size() + 1; vtOut.add(new float[] {u, v}); vtIdx.put(key, id); }
                    of.add(vi); of.add(id);
                }
            }
        }

        int shY = floorY != AutoDepth.NONE ? (floorY - sel.y1) * S : o.objFloor && bd.minY != Integer.MAX_VALUE ? bd.minY : 0;
        int shX = 0, shZ = 0;
        if (o.objCenter && bd.minX != Integer.MAX_VALUE) { shX = (bd.minX + bd.maxX) / 2; shZ = (bd.minZ + bd.maxZ) / 2; }

        ZipOutputStream zip = new ZipOutputStream(out);
        Writer mw = new BufferedWriter(new OutputStreamWriter(openEntry(zip, "model.mtl"), "UTF-8"));
        List<Mat> texMats = new ArrayList<>();
        for (Map.Entry<String, List<Mat>> t : targets.entrySet()) {
            Mat m = t.getValue().get(0);
            String tn = t.getKey();
            mw.write("newmtl " + tn + "\n");
            if (m.texKey != null) {
                boolean atlasMat = tn.startsWith("atlas_");
                boolean water = m.water, cut = atlasMat ? tn.equals("atlas_cutout") : m.alpha;
                String file = atlasMat ? "textures/atlas.png" : "textures/" + m.name + ".png";
                mw.write("Ka 1 1 1\nKd 1 1 1\nKs 0 0 0\nd " + (water ? "0.7" : "1") + "\nillum 1\n");
                mw.write("map_Kd " + file + "\n");
                if (cut) mw.write("map_d " + file + "\n");
                if (!atlasMat) texMats.add(m);
            } else {
                float r = ((m.rgb >> 16) & 255) / 255f, gg = ((m.rgb >> 8) & 255) / 255f, b = (m.rgb & 255) / 255f;
                mw.write(String.format(Locale.ROOT, "Ka %.4f %.4f %.4f\nKd %.4f %.4f %.4f\nKs 0 0 0\nd %s\nillum 1\n", r, gg, b, r, gg, b, m.water ? "0.7" : "1"));
            }
            mw.write("\n");
        }
        mw.flush(); zip.closeEntry();

        Writer ow = new BufferedWriter(new OutputStreamWriter(openEntry(zip, "model.obj"), "UTF-8"), 1 << 16);
        ow.write("# Mineways Mobile export\nmtllib model.mtl\no " + o.safeName().replace(' ', '_') + "\n");
        StringBuilder sb = new StringBuilder();
        for (int[] v : bd.vlist) {
            sb.setLength(0);
            sb.append("v "); num(sb, v[0] - shX); sb.append(' '); num(sb, v[1] - shY); sb.append(' '); num(sb, v[2] - shZ); sb.append('\n');
            ow.write(sb.toString());
        }
        for (float[] t : vtOut) ow.write(String.format(Locale.ROOT, "vt %.5f %.5f\n", t[0], t[1]));
        for (Map.Entry<String, IntBuf> e : outFaces.entrySet()) {
            IntBuf b = e.getValue();
            ow.write("usemtl " + e.getKey() + "\n");
            for (int i = 0; i < b.n; i += 8) {
                sb.setLength(0);
                sb.append("f");
                for (int k = 0; k < 4; k++) sb.append(' ').append(b.a[i + k * 2]).append('/').append(b.a[i + k * 2 + 1]);
                sb.append('\n');
                ow.write(sb.toString());
            }
        }
        ow.flush(); zip.closeEntry();

        if (pk != null) {
            zip.putNextEntry(new ZipEntry("textures/atlas.png"));
            zip.write(Png.encode(pk.width(), pk.height(), pk.px));
            zip.closeEntry();
        } else {
            Set<String> written = new HashSet<>();
            for (Mat m : texMats) {
                if (!written.add(m.name)) continue;
                Png.Image im = TextureAtlas.bleed(ts.get(m.texKey));
                int[] px = im.argb;
                if (m.water) { px = px.clone(); for (int i = 0; i < px.length; i++) px[i] |= 0xFF000000; }
                zip.putNextEntry(new ZipEntry("textures/" + m.name + ".png"));
                zip.write(Png.encode(im.w, im.h, px));
                zip.closeEntry();
            }
        }
        if (ts != null && !bd.missing.isEmpty()) {
            zip.putNextEntry(new ZipEntry("missing_textures.txt"));
            StringBuilder r = new StringBuilder("Missing textures (flat colour used instead):\n");
            for (String m : bd.missing) r.append(m).append('\n');
            zip.write(r.toString().getBytes("UTF-8"));
            zip.closeEntry();
        }
        zip.finish();
    }

    private static OutputStream openEntry(ZipOutputStream z, String name) throws IOException {
        z.putNextEntry(new ZipEntry(name));
        return new FilterOutputStream(z) {
            @Override public void write(byte[] b, int off, int len) throws IOException { z.write(b, off, len); }
            @Override public void close() throws IOException { flush(); }
        };
    }

    /** value in 1/160 block units -> decimal text. */
    private static void num(StringBuilder sb, int u) {
        if (u < 0) { sb.append('-'); u = -u; }
        sb.append(u / S).append('.');
        String f = Integer.toString((u % S) * 625);
        for (int i = f.length(); i < 5; i++) sb.append('0');
        sb.append(f);
    }

    private static void emitBox(Builder bd, SelectionGrid g, BlockState s, BlockModels.Model m, BlockModels.Box bx, int pi,
                                int x, int y, int z, boolean[] occl, boolean[] liquid) {
        float[] lo = {bx.x0, bx.y0, 16 - bx.z1}, hi = {bx.x1, bx.y1, 16 - bx.z0};
        for (int f = 0; f < 6; f++) {
            int tf = TEXFACE[f];
            if (!bx.face[tf]) continue;
            boolean boundary = f == 0 ? bx.x1 == 16 : f == 1 ? bx.x0 == 0 : f == 2 ? bx.y1 == 16 : f == 3 ? bx.y0 == 0 : f == 4 ? bx.z0 == 0 : bx.z1 == 16;
            if (boundary) {
                int nx = x + NB[f][0], ny = y + NB[f][1], nz = z + NB[f][2];
                if (nx >= 0 && nx < g.sx && ny >= 0 && ny < g.sy && nz >= 0 && nz < g.sz) {
                    int ni = g.idx[(ny * g.sz + nz) * g.sx + nx];
                    if (hidesFull(ni, pi, occl, liquid, m, s, g.palette.get(ni))) continue;
                }
            }
            Mat mat = bd.material(bd.res(bx.tex[tf], x, z), s, m.water);
            int[][] pos = new int[4][3], uv = new int[4][2];
            for (int c = 0; c < 4; c++) {
                int a = (c == 1 || c == 2) ? 1 : 0, b = (c == 2 || c == 3) ? 1 : 0;
                float[] cv = new float[3];
                for (int k = 0; k < 3; k++) {
                    if (N[f][k] != 0) cv[k] = N[f][k] > 0 ? hi[k] : lo[k];
                    else if (U[f][k] != 0) cv[k] = a == 1 ? hi[k] : lo[k];
                    else cv[k] = b == 1 ? hi[k] : lo[k];
                }
                float xs = cv[0], ys = cv[1], zs = 16 - cv[2];
                pos[c][0] = x * S + Math.round(cv[0] * 10);
                pos[c][1] = y * S + Math.round(cv[1] * 10);
                pos[c][2] = (-z - 1) * S + Math.round(cv[2] * 10);
                float u, v;
                switch (f) {
                    case 0: u = zs; v = ys - bx.vOff; break;
                    case 1: u = 16 - zs; v = ys - bx.vOff; break;
                    case 2: u = xs; v = 16 - zs; break;
                    case 3: u = xs; v = zs; break;
                    case 4: u = xs; v = ys - bx.vOff; break;
                    default: u = 16 - xs; v = ys - bx.vOff; break;
                }
                uv[c][0] = Math.round(u * 10); uv[c][1] = Math.round(v * 10);
            }
            bd.quad(mat, pos, uv);
        }
    }

    private static boolean hidesFull(int ni, int pi, boolean[] occl, boolean[] liquid, BlockModels.Model m, BlockState s, BlockState ns) {
        if (occl[ni]) return true;
        if (ni == pi && m.fullCube) return true;
        return liquid[ni] && liquid[pi] && ns.name.equals(s.name);
    }

    private static void emitPlane(Builder bd, BlockState s, BlockModels.Plane pl, int x, int y, int z) {
        Mat mat = bd.material(bd.res(pl.tex, x, z), s, false);
        float[][] c = {{pl.x0, pl.y0, pl.z0}, {pl.x1, pl.y0, pl.z1}, {pl.x1, pl.y1, pl.z1}, {pl.x0, pl.y1, pl.z0}};
        float len = (float) Math.hypot(pl.x1 - pl.x0, pl.z1 - pl.z0);
        float[] us = {0, 16, 16, 0};
        for (int side = 0; side < 2; side++) {
            int[][] pos = new int[4][3], uv = new int[4][2];
            for (int i = 0; i < 4; i++) {
                int j = side == 0 ? i : 3 - i;
                pos[i][0] = x * S + Math.round(c[j][0] * 10);
                pos[i][1] = y * S + Math.round(c[j][1] * 10);
                pos[i][2] = (-z - 1) * S + Math.round((16 - c[j][2]) * 10);
                uv[i][0] = Math.round(us[j] * 10); uv[i][1] = Math.round(c[j][1] * 10);
            }
            bd.quad(mat, pos, uv);
        }
    }
}

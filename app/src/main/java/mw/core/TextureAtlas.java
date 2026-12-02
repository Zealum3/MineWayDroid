package mw.core;

import java.io.*;
import java.util.*;

/** Packs textures into one square-tile atlas (PNG + text index) and reads such an atlas back into a TextureSet. */
public final class TextureAtlas {
    private TextureAtlas() {}

    public static final class Packed {
        public final int tile, cols, rows;
        public final int[] px;                 // (cols*tile) x (rows*tile) ARGB
        public final List<String> names;
        Packed(int tile, int cols, int rows, int[] px, List<String> names) { this.tile = tile; this.cols = cols; this.rows = rows; this.px = px; this.names = names; }
        public int width() { return cols * tile; }
        public int height() { return rows * tile; }
    }

    public static final class Loaded {
        public final String version; public final TextureSet textures;
        Loaded(String v, TextureSet t) { version = v; textures = t; }
    }

    /** Packs the given texture keys (missing ones are skipped). Keys in forceOpaque get alpha 255. */
    public static Packed pack(TextureSet ts, Collection<String> keys, Set<String> forceOpaque) {
        List<String> names = new ArrayList<>();
        List<Png.Image> imgs = new ArrayList<>();
        int tile = 16;
        for (String k : keys) {
            if (k.startsWith("colormap/")) continue;
            Png.Image im = ts.get(k);
            if (im == null) continue;
            names.add(k); imgs.add(im);
            tile = Math.max(tile, im.w);
        }
        int n = Math.max(1, names.size());
        int cols = (int) Math.ceil(Math.sqrt(n)), rows = (n + cols - 1) / cols;
        int w = cols * tile;
        int[] px = new int[w * rows * tile];
        for (int i = 0; i < imgs.size(); i++) {
            Png.Image im = bleed(imgs.get(i));
            boolean opaque = forceOpaque != null && forceOpaque.contains(names.get(i));
            int ox = (i % cols) * tile, oy = (i / cols) * tile;
            for (int y = 0; y < tile; y++) for (int x = 0; x < tile; x++) {
                int p = im.argb[(y * im.h / tile) * im.w + (x * im.w / tile)];
                if (opaque) p |= 0xFF000000;
                px[(oy + y) * w + ox + x] = p;
            }
        }
        return new Packed(tile, cols, rows, px, names);
    }

    /**
     * Copies colour into fully transparent pixels from their opaque neighbours ("alpha bleeding"), so cut-out
     * textures (leaves, flowers, panes) get no dark fringes when the renderer filters them.
     */
    public static Png.Image bleed(Png.Image im) {
        int w = im.w, h = im.h;
        int[] px = im.argb.clone();
        boolean[] known = new boolean[px.length];
        boolean any = false;
        for (int i = 0; i < px.length; i++) { known[i] = (px[i] >>> 24) != 0; any |= !known[i]; }
        if (!any) return im;
        for (int pass = 0; pass < 6; pass++) {
            boolean[] nk = known.clone();
            int[] np = px.clone();
            boolean changed = false;
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) {
                int i = y * w + x;
                if (known[i]) continue;
                int r = 0, g = 0, b = 0, n = 0;
                for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++) {
                    int xx = x + dx, yy = y + dy;
                    if (xx < 0 || yy < 0 || xx >= w || yy >= h || !known[yy * w + xx]) continue;
                    int c = px[yy * w + xx];
                    r += (c >> 16) & 255; g += (c >> 8) & 255; b += c & 255; n++;
                }
                if (n > 0) { np[i] = (r / n) << 16 | (g / n) << 8 | (b / n); nk[i] = true; changed = true; }
            }
            px = np; known = nk;
            if (!changed) break;
        }
        return new Png.Image(w, h, px);
    }

    public static void save(Packed pk, String version, OutputStream png, OutputStream index) throws IOException {
        png.write(Png.encode(pk.width(), pk.height(), pk.px));
        Writer w = new OutputStreamWriter(index, "UTF-8");
        w.write("version=" + version + "\ntile=" + pk.tile + "\ncols=" + pk.cols + "\nrows=" + pk.rows + "\ncount=" + pk.names.size() + "\n");
        for (String n : pk.names) w.write(n + "\n");
        w.flush();
    }

    /** Version string stored in an index file (cheap, does not decode the PNG), or null. */
    public static String readVersion(InputStream index) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(index, "UTF-8"))) {
            String l = r.readLine();
            return l != null && l.startsWith("version=") ? l.substring(8) : null;
        } catch (IOException e) { return null; }
    }

    public static Loaded load(InputStream png, InputStream index) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] t = new byte[16384]; int k;
        while ((k = png.read(t)) > 0) b.write(t, 0, k);
        Png.Image atlas = Png.decode(b.toByteArray());
        BufferedReader r = new BufferedReader(new InputStreamReader(index, "UTF-8"));
        String version = "?"; int tile = 16, cols = 1;
        List<String> names = new ArrayList<>();
        String l;
        while ((l = r.readLine()) != null) {
            if (l.startsWith("version=")) version = l.substring(8);
            else if (l.startsWith("tile=")) tile = Integer.parseInt(l.substring(5));
            else if (l.startsWith("cols=")) cols = Integer.parseInt(l.substring(5));
            else if (l.startsWith("rows=") || l.startsWith("count=")) continue;
            else if (!l.isEmpty()) names.add(l);
        }
        TextureSet ts = new TextureSet();
        for (int i = 0; i < names.size(); i++) {
            int ox = (i % cols) * tile, oy = (i / cols) * tile;
            int[] px = new int[tile * tile];
            for (int y = 0; y < tile; y++) System.arraycopy(atlas.argb, (oy + y) * atlas.w + ox, px, y * tile, tile);
            ts.putImage(names.get(i), new Png.Image(tile, tile, px));
        }
        return new Loaded(version, ts);
    }
}

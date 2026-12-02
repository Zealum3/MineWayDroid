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
            Png.Image im = imgs.get(i);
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

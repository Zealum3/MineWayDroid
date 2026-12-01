package mw.core;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import java.util.regex.*;

/** A Java-edition world dimension: region access, chunk cache, extents. */
public final class JavaWorld implements AutoCloseable {
    public final WorldSource src;
    public final String regionDir;
    public final String dimDir;          // folder holding region/ ("" = world root)
    public final int dimension;
    public final boolean newLayout;      // Minecraft 26.1+: dimensions/minecraft/<dim>/region
    private final Map<Long, Anvil.Region> regions = new LinkedHashMap<Long, Anvil.Region>(16, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, Anvil.Region> e) {
            if (size() > 12) { try { e.getValue().close(); } catch (IOException ignored) {} return true; }
            return false;
        }
    };
    private final Map<Long, ChunkData> chunks = new LinkedHashMap<Long, ChunkData>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, ChunkData> e) { return size() > 384; }
    };
    private final Set<Long> missing = new HashSet<>();
    public String lastError;

    public static final int OVERWORLD = 0, NETHER = -1, END = 1;
    private static final Pattern MCA = Pattern.compile("r\\.(-?\\d+)\\.(-?\\d+)\\.mca");

    public JavaWorld(WorldSource src, int dimension) {
        this.src = src;
        this.dimension = dimension;
        String nd = dimension == NETHER ? "the_nether" : dimension == END ? "the_end" : "overworld";
        String modern = "dimensions/minecraft/" + nd;
        boolean nl = false;
        try { nl = src.exists(modern + "/region"); } catch (IOException ignored) {}
        newLayout = nl;
        dimDir = nl ? modern : dimension == NETHER ? "DIM-1" : dimension == END ? "DIM1" : "";
        regionDir = dimDir.isEmpty() ? "region" : dimDir + "/region";
    }

    public Nbt.Compound levelDat() throws IOException {
        try (InputStream in = src.openStream("level.dat")) {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            byte[] t = new byte[8192]; int n;
            java.util.zip.GZIPInputStream g = new java.util.zip.GZIPInputStream(in);
            while ((n = g.read(t)) > 0) b.write(t, 0, n);
            return Nbt.read(b.toByteArray(), false);
        }
    }

    public String levelName() {
        try { Nbt.Compound d = levelDat().comp("Data"); String n = d == null ? null : d.str("LevelName"); return n == null ? "World" : n; }
        catch (Exception e) { return "World"; }
    }

    /** A position in the world (player or spawn). */
    public static final class Loc {
        public final double x, y, z; public final int dim; public final String label;
        Loc(double x, double y, double z, int dim, String label) { this.x = x; this.y = y; this.z = z; this.dim = dim; this.label = label; }
    }

    private Nbt.Compound readGz(String path) throws IOException {
        try (InputStream in = src.openStream(path)) {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            byte[] t = new byte[8192]; int n;
            java.util.zip.GZIPInputStream g = new java.util.zip.GZIPInputStream(in);
            while ((n = g.read(t)) > 0) b.write(t, 0, n);
            return Nbt.read(b.toByteArray(), false);
        }
    }

    private static int dimOf(Object o) {
        if (o instanceof Number) return ((Number) o).intValue();
        if (o instanceof String) { String d = (String) o; return d.contains("nether") ? NETHER : d.contains("end") ? END : OVERWORLD; }
        return OVERWORLD;
    }

    private static String uuid(int[] a) {
        String h = String.format("%08x%08x%08x%08x", a[0], a[1], a[2], a[3]);
        return h.substring(0, 8) + "-" + h.substring(8, 12) + "-" + h.substring(12, 16) + "-" + h.substring(16, 20) + "-" + h.substring(20);
    }

    private static Loc posOf(Nbt.Compound pl, String label) {
        Nbt.NList pos = pl == null ? null : pl.list("Pos");
        if (pos == null || pos.size() < 3) return null;
        return new Loc(((Number) pos.get(0)).doubleValue(), ((Number) pos.get(1)).doubleValue(), ((Number) pos.get(2)).doubleValue(), dimOf(pl.get("Dimension")), label);
    }

    /** Singleplayer position (level.dat Player tag, or players/data/&lt;uuid&gt;.dat on 26.1+, or any player file). */
    public Loc player() {
        try {
            Nbt.Compound data = levelDat().comp("Data");
            if (data != null) {
                Loc l = posOf(data.comp("Player"), "Игрок");
                if (l != null) return l;
                Object u = data.get("singleplayer_uuid");
                if (u instanceof int[] && ((int[]) u).length == 4) {
                    String id = uuid((int[]) u);
                    for (String dir : new String[] {"players/data", "playerdata"}) {
                        String f = dir + "/" + id + ".dat";
                        if (src.exists(f)) { l = posOf(readGz(f), "Игрок"); if (l != null) return l; }
                    }
                }
            }
            for (String dir : new String[] {"players/data", "playerdata"}) {
                List<String> names = src.list(dir);
                Collections.sort(names);
                for (String n : names) if (n.endsWith(".dat")) { Loc l = posOf(readGz(dir + "/" + n), "Игрок"); if (l != null) return l; }
            }
        } catch (Exception ignored) {}
        return null;
    }

    public Loc spawn() {
        try {
            Nbt.Compound d = levelDat().comp("Data");
            if (d == null) return null;
            if (d.get("SpawnX") instanceof Number) return new Loc(d.i("SpawnX", 0), d.i("SpawnY", 64), d.i("SpawnZ", 0), OVERWORLD, "Спавн");
            Nbt.Compound sp = d.comp("spawn");
            if (sp != null && sp.get("pos") instanceof int[] && ((int[]) sp.get("pos")).length == 3) {
                int[] p = (int[]) sp.get("pos");
                return new Loc(p[0], p[1], p[2], dimOf(sp.get("dimension")), "Спавн");
            }
        } catch (Exception ignored) {}
        return null;
    }

    private static long key(int a, int b) { return ((long) a << 32) | (b & 0xFFFFFFFFL); }

    private synchronized Anvil.Region region(int rx, int rz) throws IOException {
        long k = key(rx, rz);
        Anvil.Region r = regions.get(k);
        if (r == null) {
            String p = regionDir + "/r." + rx + "." + rz + ".mca";
            if (!src.exists(p)) return null;
            r = new Anvil.Region(src.openChannel(p));
            regions.put(k, r);
        }
        return r;
    }

    /** Returns the chunk, or null if missing / not fully generated / unreadable (see lastError). */
    public synchronized ChunkData chunk(int cx, int cz) {
        long k = key(cx, cz);
        ChunkData c = chunks.get(k);
        if (c != null) return c;
        if (missing.contains(k)) return null;
        try {
            Anvil.Region r = region(Math.floorDiv(cx, 32), Math.floorDiv(cz, 32));
            byte[] d = r == null ? null : r.read(Math.floorMod(cx, 32), Math.floorMod(cz, 32));
            c = d == null ? null : Anvil.parse(d);
        } catch (Exception e) { lastError = e.getMessage(); c = null; }
        if (c == null) { missing.add(k); if (missing.size() > 200000) missing.clear(); return null; }
        chunks.put(k, c);
        return c;
    }

    /** Region coordinates {rx, rz} of all .mca files. */
    public List<int[]> regionList() throws IOException {
        List<int[]> l = new ArrayList<>();
        for (String n : src.list(regionDir)) {
            Matcher m = MCA.matcher(n);
            if (m.matches()) l.add(new int[] {Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2))});
        }
        return l;
    }

    /** Bounding box in chunks {minCx, minCz, maxCx, maxCz} of all existing chunks, or null if empty. */
    public int[] chunkBounds() throws IOException {
        int[] b = null;
        for (int[] rg : regionList()) {
            Anvil.Region r = region(rg[0], rg[1]);
            if (r == null) continue;
            for (int lz = 0; lz < 32; lz++) for (int lx = 0; lx < 32; lx++) {
                if (!r.has(lx, lz)) continue;
                int cx = rg[0] * 32 + lx, cz = rg[1] * 32 + lz;
                if (b == null) b = new int[] {cx, cz, cx, cz};
                else { b[0] = Math.min(b[0], cx); b[1] = Math.min(b[1], cz); b[2] = Math.max(b[2], cx); b[3] = Math.max(b[3], cz); }
            }
        }
        return b;
    }

    @Override public synchronized void close() {
        for (Anvil.Region r : regions.values()) try { r.close(); } catch (IOException ignored) {}
        regions.clear(); chunks.clear();
    }
}

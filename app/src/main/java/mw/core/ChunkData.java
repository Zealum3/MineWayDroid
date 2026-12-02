package mw.core;

import java.util.*;

/** A decoded Java-edition chunk (1.13+ block palettes). Local x,z are 0..15, y is absolute. */
public final class ChunkData {
    public static final int SEC_OFFSET = 8;          // section Y -8 .. 31 supported
    public static final class Section {
        public final int y;
        public final BlockState[] palette;
        public final short[] idx;                    // null => whole section is palette[0]
        public final Nbt.Compound biomes;            // 1.18+ only, may be null
        public Section(int y, BlockState[] palette, short[] idx, Nbt.Compound biomes) {
            this.y = y; this.palette = palette; this.idx = idx; this.biomes = biomes;
        }
        public BlockState get(int x, int ly, int z) {
            return idx == null ? palette[0] : palette[idx[(ly << 8) | (z << 4) | x]];
        }
        public boolean allAir() {
            if (idx == null) return palette[0].air;
            for (BlockState b : palette) if (!b.air) return false;
            return true;
        }
    }

    public final int cx, cz, dataVersion;
    public final Section[] sections = new Section[40];
    public final List<Nbt.Compound> blockEntities = new ArrayList<>();
    public int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;   // extent of present sections (blocks)

    public ChunkData(int cx, int cz, int dataVersion) { this.cx = cx; this.cz = cz; this.dataVersion = dataVersion; }

    void put(Section s) {
        int i = s.y + SEC_OFFSET;
        if (i < 0 || i >= sections.length) return;
        sections[i] = s;
        minY = Math.min(minY, s.y * 16);
        maxY = Math.max(maxY, s.y * 16 + 15);
    }

    public Section section(int sy) {
        int i = sy + SEC_OFFSET;
        return i < 0 || i >= sections.length ? null : sections[i];
    }

    /** Biome name (without namespace) at local x,z and absolute y, or null if unknown (1.18+ chunks only). */
    public String biomeAt(int x, int y, int z) {
        Section s = section(Math.floorDiv(y, 16));
        if (s == null || s.biomes == null) return null;
        Nbt.NList pal = s.biomes.list("palette");
        if (pal == null || pal.isEmpty()) return null;
        String name = (String) pal.get(0);
        long[] data = pal.size() > 1 ? s.biomes.longs("data") : null;
        if (data != null) {
            int bits = Math.max(1, 32 - Integer.numberOfLeadingZeros(pal.size() - 1));
            int idx = ((Math.floorMod(y, 16) >> 2) << 4) | ((z >> 2) << 2) | (x >> 2);
            int per = 64 / bits, w = idx / per;
            if (w < data.length) {
                int v = (int) ((data[w] >>> ((idx % per) * bits)) & ((1L << bits) - 1));
                if (v < pal.size()) name = (String) pal.get(v);
            }
        }
        return name.startsWith("minecraft:") ? name.substring(10) : name;
    }

    public BlockState get(int x, int y, int z) {
        Section s = section(Math.floorDiv(y, 16));
        return s == null ? BlockState.AIR : s.get(x, Math.floorMod(y, 16), z);
    }
}

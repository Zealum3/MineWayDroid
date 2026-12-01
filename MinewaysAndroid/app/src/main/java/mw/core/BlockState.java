package mw.core;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Immutable, interned Java-edition block state ("minecraft:oak_stairs[facing=east,half=bottom]"). */
public final class BlockState {
    public final String name;
    public final SortedMap<String, String> props;
    public final String key;
    public final boolean air;        // invisible on the map and skipped by exports
    public final int rgb;            // map colour 0xRRGGBB
    public final float alpha;        // 1 = opaque
    public final boolean water;

    private static final ConcurrentHashMap<String, BlockState> CACHE = new ConcurrentHashMap<>();
    public static final BlockState AIR = of("minecraft:air", null);

    private BlockState(String name, SortedMap<String, String> props, String key) {
        this.name = name; this.props = props; this.key = key;
        String n = name.startsWith("minecraft:") ? name.substring(10) : name;
        this.air = n.equals("air") || n.equals("cave_air") || n.equals("void_air") || n.equals("light")
                || n.equals("structure_void") || n.equals("barrier");
        this.water = n.equals("water") || n.equals("bubble_column");
        this.rgb = air ? 0 : BlockColors.rgb(n);
        this.alpha = water ? 0.55f : BlockColors.alpha(n);
    }

    public static BlockState of(String name, Map<String, String> props) {
        String key = makeKey(name, props);
        BlockState b = CACHE.get(key);
        if (b == null) {
            SortedMap<String, String> p = props == null ? new TreeMap<>() : new TreeMap<>(props);
            b = new BlockState(name, Collections.unmodifiableSortedMap(p), key);
            BlockState prev = CACHE.putIfAbsent(key, b);
            if (prev != null) b = prev;
        }
        return b;
    }

    static String makeKey(String name, Map<String, String> props) {
        if (props == null || props.isEmpty()) return name;
        StringBuilder sb = new StringBuilder(name).append('[');
        boolean first = true;
        for (Map.Entry<String, String> e : new TreeMap<>(props).entrySet()) {
            if (!first) sb.append(',');
            sb.append(e.getKey()).append('=').append(e.getValue());
            first = false;
        }
        return sb.append(']').toString();
    }

    /** Parses "name[a=b,c=d]". */
    public static BlockState parse(String s) {
        int i = s.indexOf('[');
        if (i < 0) return of(s, null);
        Map<String, String> p = new TreeMap<>();
        for (String kv : s.substring(i + 1, s.length() - 1).split(",")) {
            int e = kv.indexOf('=');
            if (e > 0) p.put(kv.substring(0, e), kv.substring(e + 1));
        }
        return of(s.substring(0, i), p);
    }

    public String prop(String k) { return props.get(k); }
    public boolean is(String shortName) { return name.equals("minecraft:" + shortName); }
    @Override public String toString() { return key; }
}

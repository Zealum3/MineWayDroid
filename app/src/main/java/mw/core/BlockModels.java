package mw.core;

import java.util.*;

/**
 * Procedural block geometry (boxes and crossed planes, 0..16 units, Y up, source axes: +x east, +z south)
 * plus texture selection. Covers full cubes, slabs, stairs, fences, walls, panes, doors, trapdoors, plants,
 * crops, torches, carpets, snow, rails, signs, chests, beds, pots, liquids... Unknown blocks become full cubes.
 */
public final class BlockModels {
    private BlockModels() {}

    public static final int DOWN = 0, UP = 1, NORTH = 2, SOUTH = 3, WEST = 4, EAST = 5;
    private static final String[] HDIR = {"north", "east", "south", "west"};

    public static final class Box {
        public final float x0, y0, z0, x1, y1, z1;
        public final String[] tex;           // per face, entries may be null (=> colour fallback)
        public final boolean[] face = {true, true, true, true, true, true};
        Box(float x0, float y0, float z0, float x1, float y1, float z1, String[] tex) {
            this.x0 = x0; this.y0 = y0; this.z0 = z0; this.x1 = x1; this.y1 = y1; this.z1 = z1; this.tex = tex;
        }
        boolean isFull() { return x0 == 0 && y0 == 0 && z0 == 0 && x1 == 16 && y1 == 16 && z1 == 16; }
    }

    public static final class Plane {
        public final float x0, z0, x1, z1, y0, y1;
        public final String tex;
        Plane(float x0, float z0, float x1, float z1, float y0, float y1, String tex) {
            this.x0 = x0; this.z0 = z0; this.x1 = x1; this.z1 = z1; this.y0 = y0; this.y1 = y1; this.tex = tex;
        }
    }

    public static final class Model {
        public final List<Box> boxes = new ArrayList<>();
        public final List<Plane> planes = new ArrayList<>();
        public boolean fullCube;             // single full box (candidate for face culling)
        public boolean water;
        public boolean cutout;               // leaves, glass, plants ...: never hides neighbours
    }

    private static final Map<String, Model> CACHE = new HashMap<>();
    private static TextureSet cacheFor;

    // ------------------------------------------------------------------ public
    public static synchronized Model build(BlockState s, boolean liquidAbove, TextureSet ts) {
        if (cacheFor != ts) { CACHE.clear(); cacheFor = ts; }
        String k = s.key + (liquidAbove ? "^" : "");
        Model m = CACHE.get(k);
        if (m == null && !CACHE.containsKey(k)) { m = make(s, liquidAbove, ts); CACHE.put(k, m); }
        return m;
    }

    // ------------------------------------------------------------------ helpers
    private static String pick(TextureSet ts, String... c) {
        if (ts == null) return null;
        for (String s : c) if (s != null && ts.has(s)) return s;
        return null;
    }

    private static String[] all(String t) { return new String[] {t, t, t, t, t, t}; }

    private static String sn(BlockState s) { return s.name.startsWith("minecraft:") ? s.name.substring(10) : s.name; }
    private static String p(BlockState s, String k) { String v = s.props.get(k); return v == null ? "" : v; }
    private static boolean b(BlockState s, String k) { return "true".equals(s.props.get(k)); }

    private static int hIdx(String d) { for (int i = 0; i < 4; i++) if (HDIR[i].equals(d)) return i; return 0; }
    private static String opposite(String d) { return HDIR[(hIdx(d) + 2) % 4]; }
    private static String leftOf(String f) { return HDIR[(hIdx(f) + 3) % 4]; }    // facing north -> west
    private static String rightOf(String f) { return HDIR[(hIdx(f) + 1) % 4]; }

    private static Box box(Model m, float x0, float y0, float z0, float x1, float y1, float z1, String[] tex) {
        Box bx = new Box(x0, y0, z0, x1, y1, z1, tex);
        m.boxes.add(bx);
        return bx;
    }

    /** Thin slab touching the given horizontal side of the block. */
    private static void sideSlab(Model m, String side, float t, String[] tex) {
        switch (side) {
            case "north": box(m, 0, 0, 0, 16, 16, t, tex); break;
            case "south": box(m, 0, 0, 16 - t, 16, 16, 16, tex); break;
            case "west": box(m, 0, 0, 0, t, 16, 16, tex); break;
            default: box(m, 16 - t, 0, 0, 16, 16, 16, tex); break;
        }
    }

    /** Half-range of a horizontal side as {lo, hi} along its axis. */
    private static float[] half(String side) {
        return (side.equals("north") || side.equals("west")) ? new float[] {0, 8} : new float[] {8, 16};
    }

    private static void quadrant(Model m, String d1, String d2, float y0, float y1, String[] tex) {
        float x0 = 0, x1 = 16, z0 = 0, z1 = 16;
        for (String d : new String[] {d1, d2}) {
            if (d.equals("east") || d.equals("west")) { float[] h = half(d); x0 = h[0]; x1 = h[1]; }
            else { float[] h = half(d); z0 = h[0]; z1 = h[1]; }
        }
        box(m, x0, y0, z0, x1, y1, z1, tex);
    }

    // ------------------------------------------------------------------ tints
    static String GRASS = "91BD59", FOLIAGE = "77AB2F";   // null = no tint

    /** Sets biome tint colours (hex RRGGBB or null for none) used for grass / foliage textures. */
    public static synchronized void setTints(String grass, String foliage) {
        if (!java.util.Objects.equals(grass, GRASS) || !java.util.Objects.equals(foliage, FOLIAGE)) { GRASS = grass; FOLIAGE = foliage; CACHE.clear(); }
    }

    private static String tw(String name, String hex) { return hex == null ? name : name + "#" + hex; }

    private static String tint(String name) {
        if (name == null) return null;
        switch (name) {
            case "grass_block_top": case "short_grass": case "grass": case "tall_grass_top": case "tall_grass_bottom":
            case "fern": case "large_fern_top": case "large_fern_bottom": case "sugar_cane": return tw(name, GRASS);
            case "grass_block_side": return GRASS == null ? name : name + "%" + GRASS;
            case "vine": return tw(name, FOLIAGE);
            case "lily_pad": return name + "#208030";
            case "water_still": case "water_flow": return name + "#3F76E4";
            case "birch_leaves": return FOLIAGE == null ? name : name + "#80A755";
            case "spruce_leaves": return FOLIAGE == null ? name : name + "#619961";
            case "mangrove_leaves": return FOLIAGE == null ? name : name + "#8DB127";
            case "oak_leaves": case "jungle_leaves": case "acacia_leaves": case "dark_oak_leaves": return tw(name, FOLIAGE);
            default: return name;
        }
    }

    private static String[] tint(String[] t) { for (int i = 0; i < t.length; i++) t[i] = tint(t[i]); return t; }

    // ------------------------------------------------------------------ material faces
    private static final String[] SUFFIX = {"_stairs", "_slab", "_wall", "_fence_gate", "_fence", "_button", "_pressure_plate",
        "_pane", "_carpet", "_wall_sign", "_sign", "_hanging_sign", "_wall_hanging_sign"};

    private static String materialBase(String n, TextureSet ts) {
        String b = n;
        if (b.startsWith("waxed_")) b = b.substring(6);
        if (b.endsWith("_wood")) b = b.substring(0, b.length() - 5) + "_log";
        if (b.endsWith("_hyphae")) b = b.substring(0, b.length() - 7) + "_stem";
        if (b.startsWith("infested_")) b = b.substring(9);
        String stripped = b;
        for (String s : SUFFIX) if (b.endsWith(s)) { stripped = b.substring(0, b.length() - s.length()); break; }
        if (stripped.equals("stone_brick")) stripped = "stone";
        String hit = pick(ts, b);
        if (hit != null && stripped.equals(b)) return b;
        if (!stripped.equals(b)) {
            String h = pick(ts, stripped + "_planks", stripped, stripped + "_block", stripped + "_bricks", stripped + "s", stripped + "_log", stripped + "_top");
            if (h != null) return h;
        }
        return hit != null ? b : (stripped.equals(b) ? b : stripped);
    }

    static String[] faces(BlockState s, TextureSet ts) {
        String n = sn(s);
        if (ts == null) return new String[6];
        switch (n) {
            case "grass_block": {
                String top = "grass_block_top", side = b(s, "snowy") ? "grass_block_snow" : "grass_block_side";
                return tint(new String[] {"dirt", top, side, side, side, side});
            }
            case "podzol": case "mycelium": case "dirt_path": case "crimson_nylium": case "warped_nylium": {
                String side = pick(ts, n + "_side"), top = pick(ts, n + "_top", n);
                String bottom = n.endsWith("nylium") ? "netherrack" : "dirt";
                return new String[] {bottom, top, side, side, side, side};
            }
            case "farmland": { String top = pick(ts, b(s, "x") ? "farmland" : (s.props.get("moisture") != null && !p(s, "moisture").equals("0") ? "farmland_moist" : "farmland"));
                return new String[] {"dirt", top, "dirt", "dirt", "dirt", "dirt"}; }
            case "crafting_table": return new String[] {"oak_planks", "crafting_table_top", "crafting_table_front", "crafting_table_front", "crafting_table_side", "crafting_table_side"};
            case "bookshelf": return new String[] {"oak_planks", "oak_planks", "bookshelf", "bookshelf", "bookshelf", "bookshelf"};
            case "carved_pumpkin": case "jack_o_lantern": {
                String f = p(s, "facing").isEmpty() ? "south" : p(s, "facing");
                String[] r = {"pumpkin_top", "pumpkin_top", "pumpkin_side", "pumpkin_side", "pumpkin_side", "pumpkin_side"};
                r[faceIdx(f)] = n; return r;
            }
            case "water": return tint(all("water_still"));
            case "lava": return all("lava_still");
            case "redstone_lamp": return all(b(s, "lit") ? "redstone_lamp_on" : "redstone_lamp");
            case "smooth_quartz": return all("quartz_block_bottom");
            default: break;
        }
        String base = materialBase(n, ts);
        String side = pick(ts, base + "_side", base);
        String up = pick(ts, base + "_top", base + "_end", side);
        String down = pick(ts, base + "_bottom", base + "_end", base + "_top", side);
        if (side == null && up != null) side = up;
        String[] r = {down, up, side, side, side, side};
        String ax = p(s, "axis");
        if (!ax.isEmpty()) {
            String ends = pick(ts, base + "_top", base + "_end", side);
            String sd = pick(ts, base + "_side", base, side);
            r = new String[] {sd, sd, sd, sd, sd, sd};
            if (ax.equals("y")) { r[DOWN] = ends; r[UP] = ends; }
            else if (ax.equals("x")) { r[WEST] = ends; r[EAST] = ends; }
            else { r[NORTH] = ends; r[SOUTH] = ends; }
        } else {
            String fr = pick(ts, b(s, "lit") ? base + "_front_on" : null, base + "_front");
            String f = p(s, "facing");
            if (fr != null && !f.isEmpty() && faceIdx(f) >= 2) {
                r[faceIdx(f)] = fr;
                if (n.equals("observer")) r[faceIdx(opposite(f))] = pick(ts, "observer_back", side);
            }
        }
        if (n.endsWith("leaves")) return tint(all(n));
        return tint(r);
    }

    private static int faceIdx(String d) {
        switch (d) { case "north": return NORTH; case "south": return SOUTH; case "west": return WEST; case "east": return EAST; case "up": return UP; default: return DOWN; }
    }

    // ------------------------------------------------------------------ plants
    private static final Set<String> CROSS = new HashSet<>(Arrays.asList("dandelion", "poppy", "blue_orchid", "allium",
        "azure_bluet", "red_tulip", "orange_tulip", "white_tulip", "pink_tulip", "oxeye_daisy", "cornflower",
        "lily_of_the_valley", "wither_rose", "torchflower", "short_grass", "grass", "fern", "dead_bush", "brown_mushroom",
        "red_mushroom", "crimson_fungus", "warped_fungus", "crimson_roots", "warped_roots", "nether_sprouts",
        "hanging_roots", "sugar_cane", "kelp", "kelp_plant", "seagrass", "cobweb", "sweet_berry_bush", "nether_wart",
        "weeping_vines", "weeping_vines_plant", "twisting_vines", "twisting_vines_plant", "cave_vines", "cave_vines_plant",
        "fire", "soul_fire", "bamboo_sapling", "pitcher_crop", "torchflower_crop", "melon_stem", "pumpkin_stem", "pale_hanging_moss",
        "short_dry_grass", "tall_dry_grass", "bush", "firefly_bush", "leaf_litter", "wildflowers", "pink_petals"));
    private static final Set<String> HASH = new HashSet<>(Arrays.asList("wheat", "carrots", "potatoes", "beetroots"));
    private static final Set<String> DOUBLE = new HashSet<>(Arrays.asList("tall_grass", "large_fern", "sunflower", "lilac",
        "rose_bush", "peony", "tall_seagrass", "pitcher_plant"));

    private static String plantTexture(BlockState s, String n, TextureSet ts) {
        if (DOUBLE.contains(n)) {
            String half = "upper".equals(p(s, "half")) ? "_top" : "_bottom";
            return tint(pick(ts, n + half, n));
        }
        int age = 0; try { age = Integer.parseInt(p(s, "age")); } catch (Exception ignored) {}
        switch (n) {
            case "wheat": return pick(ts, "wheat_stage" + Math.min(age, 7));
            case "carrots": case "potatoes": return pick(ts, n + "_stage" + new int[] {0, 0, 1, 1, 2, 2, 2, 3}[Math.min(age, 7)]);
            case "beetroots": return pick(ts, "beetroots_stage" + Math.min(age, 3));
            case "nether_wart": return pick(ts, "nether_wart_stage" + new int[] {0, 1, 1, 2}[Math.min(age, 3)]);
            case "sweet_berry_bush": return pick(ts, "sweet_berry_bush_stage" + Math.min(age, 3));
            case "short_grass": case "grass": return tint(pick(ts, "short_grass", "grass"));
            case "fire": return pick(ts, "fire_0");
            case "soul_fire": return pick(ts, "soul_fire_0");
            case "kelp": case "kelp_plant": return pick(ts, "kelp_plant", "kelp");
            case "cave_vines": case "cave_vines_plant": return pick(ts, b(s, "berries") ? n + "_lit" : n, n);
            case "melon_stem": case "pumpkin_stem": return pick(ts, n);
            default: return tint(pick(ts, n));
        }
    }

    // ------------------------------------------------------------------ main
    private static Model make(BlockState s, boolean liquidAbove, TextureSet ts) {
        String n = sn(s);
        if (s.air || n.equals("bubble_column") || n.equals("tripwire") || n.endsWith("_head") || n.endsWith("_banner")
            || n.endsWith("skull") || n.equals("moving_piston") || n.equals("piston_head") || n.equals("barrier")) return null;
        Model m = new Model();

        // liquids
        if (n.equals("water") || n.equals("lava")) {
            int lvl = 0; try { lvl = Integer.parseInt(p(s, "level")); } catch (Exception ignored) {}
            float h = liquidAbove || lvl >= 8 ? 16 : Math.max(2f, 14.2f - lvl * 1.7f);
            String t = n.equals("water") ? tint(pick(ts, "water_still")) : pick(ts, "lava_still");
            box(m, 0, 0, 0, 16, h, 16, all(t));
            m.water = true; m.cutout = true;
            return m;
        }

        // plants
        if (n.startsWith("potted_")) {
            String plant = n.substring(7);
            box(m, 5, 0, 5, 11, 6, 11, all(pick(ts, "flower_pot")));
            String t = tint(pick(ts, plant, plant + "_side", plant.equals("azalea_bush") ? "potted_azalea_bush_side" : null));
            m.planes.add(new Plane(3.5f, 3.5f, 12.5f, 12.5f, 6, 15, t));
            m.planes.add(new Plane(12.5f, 3.5f, 3.5f, 12.5f, 6, 15, t));
            m.cutout = true;
            return m;
        }
        // flat flower beds / leaf litter (1.20+/1.21.5+): up to 4 flat quadrants lying on the ground
        if (n.equals("wildflowers") || n.equals("pink_petals") || n.equals("leaf_litter")) {
            int amt = 1;
            try { amt = Integer.parseInt(p(s, n.equals("leaf_litter") ? "segment_amount" : "flower_amount")); } catch (Exception ignored) {}
            int rot = Math.max(0, Arrays.asList(HDIR).indexOf(p(s, "facing").isEmpty() ? "north" : p(s, "facing")));
            int[][] order = {{0, 1}, {0, 0}, {1, 0}, {1, 1}};     // quadrant (qx,qz) for facing north: SW, NW, NE, SE
            String t = pick(ts, n);
            float y = n.equals("leaf_litter") ? 0.2f : 3f;
            for (int i = 0; i < Math.min(4, Math.max(1, amt)); i++) {
                int qx = order[i][0], qz = order[i][1];
                for (int r = 0; r < rot; r++) { int nx = 1 - qz, nz = qx; qx = nx; qz = nz; }   // rotate clockwise
                Box bx = box(m, qx * 8, y, qz * 8, qx * 8 + 8, y + 0.05f, qz * 8 + 8, all(t));
                for (int fi = 0; fi < 6; fi++) bx.face[fi] = fi == UP || fi == DOWN;
            }
            m.cutout = true;
            return m;
        }
        if (n.endsWith("_sapling") || CROSS.contains(n) || HASH.contains(n) || DOUBLE.contains(n)) {
            String t = plantTexture(s, n, ts);
            if (HASH.contains(n)) {
                m.planes.add(new Plane(4, 0, 4, 16, 0, 16, t)); m.planes.add(new Plane(12, 0, 12, 16, 0, 16, t));
                m.planes.add(new Plane(0, 4, 16, 4, 0, 16, t)); m.planes.add(new Plane(0, 12, 16, 12, 0, 16, t));
            } else {
                m.planes.add(new Plane(0.8f, 0.8f, 15.2f, 15.2f, 0, 16, t));
                m.planes.add(new Plane(15.2f, 0.8f, 0.8f, 15.2f, 0, 16, t));
            }
            m.cutout = true;
            return m;
        }

        String[] f = faces(s, ts);
        String base = materialBase(n, ts);
        String[] pl = all(pick(ts, base, base + "_planks", base + "_top"));
        if (f[UP] == null && f[NORTH] == null && pl[0] != null) f = pl;

        // slabs
        if (n.endsWith("_slab")) {
            String type = p(s, "type");
            if (type.equals("double")) box(m, 0, 0, 0, 16, 16, 16, f);
            else if (type.equals("top")) box(m, 0, 8, 0, 16, 16, 16, f);
            else box(m, 0, 0, 0, 16, 8, 16, f);
            m.fullCube = type.equals("double");
            return m;
        }
        // stairs
        if (n.endsWith("_stairs")) {
            String fc = p(s, "facing").isEmpty() ? "north" : p(s, "facing");
            boolean top = "top".equals(p(s, "half"));
            String shape = p(s, "shape");
            float by0 = top ? 8 : 0, by1 = top ? 16 : 8, sy0 = top ? 0 : 8, sy1 = top ? 8 : 16;
            box(m, 0, by0, 0, 16, by1, 16, f);
            String l = top ? rightOf(fc) : leftOf(fc), r = top ? leftOf(fc) : rightOf(fc);
            if (shape.equals("outer_left")) quadrant(m, fc, l, sy0, sy1, f);
            else if (shape.equals("outer_right")) quadrant(m, fc, r, sy0, sy1, f);
            else {
                float[] h = half(fc);
                if (fc.equals("east") || fc.equals("west")) box(m, h[0], sy0, 0, h[1], sy1, 16, f); else box(m, 0, sy0, h[0], 16, sy1, h[1], f);
                if (shape.equals("inner_left")) quadrant(m, opposite(fc), l, sy0, sy1, f);
                else if (shape.equals("inner_right")) quadrant(m, opposite(fc), r, sy0, sy1, f);
            }
            return m;
        }
        // fences
        if (n.endsWith("_fence") && !n.endsWith("_fence_gate") || n.equals("nether_brick_fence")) {
            String t = pick(ts, base, base + "_planks", n.equals("nether_brick_fence") ? "nether_bricks" : null);
            String[] ft = all(t);
            box(m, 6, 0, 6, 10, 16, 10, ft);
            for (String d : HDIR) if (b(s, d)) {
                float[] h = d.equals("north") || d.equals("west") ? new float[] {0, 6} : new float[] {10, 16};
                boolean ew = d.equals("east") || d.equals("west");
                for (float[] y : new float[][] {{6, 9}, {12, 15}}) {
                    if (ew) box(m, h[0], y[0], 7, h[1], y[1], 9, ft); else box(m, 7, y[0], h[0], 9, y[1], h[1], ft);
                }
            }
            return m;
        }
        if (n.endsWith("_fence_gate")) {
            String[] ft = all(pick(ts, base, base + "_planks"));
            boolean alongX = p(s, "facing").equals("north") || p(s, "facing").equals("south");
            float dy = b(s, "in_wall") ? -3 : 0;
            boolean open = b(s, "open");
            if (alongX) {
                box(m, 0, 5 + dy, 7, 2, 16 + dy, 9, ft); box(m, 14, 5 + dy, 7, 16, 16 + dy, 9, ft);
                if (!open) { box(m, 2, 6 + dy, 7, 14, 9 + dy, 9, ft); box(m, 2, 12 + dy, 7, 14, 15 + dy, 9, ft); }
                else { box(m, 0, 6 + dy, 9, 2, 15 + dy, 15, ft); box(m, 14, 6 + dy, 9, 16, 15 + dy, 15, ft); }
            } else {
                box(m, 7, 5 + dy, 0, 9, 16 + dy, 2, ft); box(m, 7, 5 + dy, 14, 9, 16 + dy, 16, ft);
                if (!open) { box(m, 7, 6 + dy, 2, 9, 9 + dy, 14, ft); box(m, 7, 12 + dy, 2, 9, 15 + dy, 14, ft); }
                else { box(m, 9, 6 + dy, 0, 15, 15 + dy, 2, ft); box(m, 9, 6 + dy, 14, 15, 15 + dy, 16, ft); }
            }
            return m;
        }
        // walls
        if (n.endsWith("_wall") && s.props.containsKey("up")) {
            if (b(s, "up")) box(m, 4, 0, 4, 12, 16, 12, f);
            for (String d : HDIR) {
                String v = p(s, d);
                if (v.equals("none") || v.isEmpty()) continue;
                float h = v.equals("tall") ? 16 : 14;
                switch (d) {
                    case "north": box(m, 5, 0, 0, 11, h, 8, f); break;
                    case "south": box(m, 5, 0, 8, 11, h, 16, f); break;
                    case "west": box(m, 0, 0, 5, 8, h, 11, f); break;
                    default: box(m, 8, 0, 5, 16, h, 11, f);
                }
            }
            return m;
        }
        // panes / bars
        if (n.endsWith("glass_pane") || n.equals("iron_bars")) {
            String t = n.equals("iron_bars") ? pick(ts, "iron_bars") : pick(ts, n.replace("_pane", ""), "glass");
            String[] pt = all(t);
            boolean any = false;
            box(m, 7, 0, 7, 9, 16, 9, pt);
            for (String d : HDIR) if (b(s, d)) {
                any = true;
                switch (d) {
                    case "north": box(m, 7, 0, 0, 9, 16, 7, pt); break;
                    case "south": box(m, 7, 0, 9, 9, 16, 16, pt); break;
                    case "west": box(m, 0, 0, 7, 7, 16, 9, pt); break;
                    default: box(m, 9, 0, 7, 16, 16, 9, pt);
                }
            }
            m.cutout = true;
            return m;
        }
        // doors
        if (n.endsWith("_door")) {
            String[] dt = all(pick(ts, n + ("upper".equals(p(s, "half")) ? "_top" : "_bottom")));
            String fc = p(s, "facing").isEmpty() ? "north" : p(s, "facing");
            String side = opposite(fc);
            if (b(s, "open")) side = "left".equals(p(s, "hinge")) ? rightOf(fc) : leftOf(fc);
            sideSlab(m, side, 3, dt);
            m.cutout = true;
            return m;
        }
        if (n.endsWith("_trapdoor")) {
            String[] tt = all(pick(ts, n));
            if (b(s, "open")) sideSlab(m, opposite(p(s, "facing").isEmpty() ? "north" : p(s, "facing")), 3, tt);
            else if ("top".equals(p(s, "half"))) box(m, 0, 13, 0, 16, 16, 16, tt); else box(m, 0, 0, 0, 16, 3, 16, tt);
            m.cutout = true;
            return m;
        }
        // torches / lanterns / small things
        if (n.endsWith("torch")) {
            String t = pick(ts, n.equals("redstone_torch") || n.equals("redstone_wall_torch") ? (b(s, "lit") ? "redstone_torch" : "redstone_torch_off") : n.replace("wall_", ""), "torch");
            String[] tt = all(t);
            if (n.contains("wall")) {
                String fc = p(s, "facing").isEmpty() ? "north" : p(s, "facing");
                float dx = fc.equals("east") ? -5 : fc.equals("west") ? 5 : 0, dz = fc.equals("south") ? -5 : fc.equals("north") ? 5 : 0;
                box(m, 7 + dx, 3, 7 + dz, 9 + dx, 13, 9 + dz, tt);
            } else box(m, 7, 0, 7, 9, 10, 9, tt);
            m.cutout = true;
            return m;
        }
        if (n.equals("lantern") || n.equals("soul_lantern")) {
            float y = b(s, "hanging") ? 2 : 0;
            box(m, 5, y, 5, 11, 7 + y, 11, all(pick(ts, n))); box(m, 6, 7 + y, 6, 10, 9 + y, 10, all(pick(ts, n)));
            m.cutout = true; return m;
        }
        if (n.endsWith("candle")) { box(m, 7, 0, 7, 9, 6, 9, all(pick(ts, n))); m.cutout = true; return m; }
        if (n.equals("end_rod") || n.equals("lightning_rod")) { box(m, 6, 0, 6, 10, 16, 10, all(pick(ts, n))); m.cutout = true; return m; }
        if (n.equals("chain")) {
            String[] ct = all(pick(ts, "chain"));
            String ax = p(s, "axis");
            if (ax.equals("x")) box(m, 0, 6.5f, 6.5f, 16, 9.5f, 9.5f, ct); else if (ax.equals("z")) box(m, 6.5f, 6.5f, 0, 9.5f, 9.5f, 16, ct); else box(m, 6.5f, 0, 6.5f, 9.5f, 16, 9.5f, ct);
            m.cutout = true; return m;
        }
        if (n.equals("flower_pot")) { box(m, 5, 0, 5, 11, 6, 11, all(pick(ts, "flower_pot"))); m.cutout = true; return m; }
        // flat things
        if (n.endsWith("_carpet") || n.equals("moss_carpet") || n.equals("pale_moss_carpet")) { box(m, 0, 0, 0, 16, 1, 16, f); return m; }
        if (n.endsWith("_pressure_plate")) { box(m, 1, 0, 1, 15, b(s, "powered") ? 0.5f : 1, 15, f); return m; }
        if (n.equals("snow")) {
            int l = 1; try { l = Integer.parseInt(p(s, "layers")); } catch (Exception ignored) {}
            box(m, 0, 0, 0, 16, Math.min(16, l * 2), 16, all(pick(ts, "snow")));
            m.fullCube = l >= 8; return m;
        }
        if (n.equals("lily_pad")) { box(m, 0, 0, 0, 16, 1.5f, 16, all(tint(pick(ts, "lily_pad")))); m.cutout = true; return m; }
        if (n.endsWith("rail")) {
            boolean curved = p(s, "shape").matches("(north|south)_(east|west)");
            String t = n.equals("rail") ? pick(ts, curved ? "rail_corner" : "rail")
                : n.equals("powered_rail") ? pick(ts, b(s, "powered") ? "powered_rail_on" : "powered_rail")
                : n.equals("detector_rail") ? pick(ts, b(s, "powered") ? "detector_rail_on" : "detector_rail")
                : pick(ts, b(s, "powered") ? "activator_rail_on" : "activator_rail");
            Box bx = box(m, 0, 0, 0, 16, 1, 16, all(t));
            for (int i = 0; i < 6; i++) bx.face[i] = i == UP;
            m.cutout = true; return m;
        }
        if (n.equals("redstone_wire")) {
            int pw = 0; try { pw = Integer.parseInt(p(s, "power")); } catch (Exception ignored) {}
            int r = 75 + pw * 12;
            String t = pick(ts, "redstone_dust_dot");
            Box bx = box(m, 0, 0, 0, 16, 0.5f, 16, all(t == null ? null : t + "#" + String.format("%02X0000", r)));
            for (int i = 0; i < 6; i++) bx.face[i] = i == UP;
            m.cutout = true; return m;
        }
        if (n.equals("repeater") || n.equals("comparator")) { box(m, 0, 0, 0, 16, 2, 16, all(pick(ts, n))); return m; }
        if (n.endsWith("_button") || n.equals("lever")) {
            String[] bt = f[UP] != null ? f : all(pick(ts, n.equals("lever") ? "cobblestone" : base));
            String face = p(s, "face"), fc = p(s, "facing").isEmpty() ? "north" : p(s, "facing");
            float d = b(s, "powered") ? 1 : 2;
            if (face.equals("floor")) box(m, 5, 0, 6, 11, d, 10, bt);
            else if (face.equals("ceiling")) box(m, 5, 16 - d, 6, 11, 16, 10, bt);
            else switch (fc) {
                case "north": box(m, 5, 6, 16 - d, 11, 10, 16, bt); break;
                case "south": box(m, 5, 6, 0, 11, 10, d, bt); break;
                case "west": box(m, 16 - d, 6, 5, 16, 10, 11, bt); break;
                default: box(m, 0, 6, 5, d, 10, 11, bt);
            }
            return m;
        }
        if (n.equals("ladder")) { String[] lt = all(pick(ts, "ladder")); sideSlab(m, opposite(p(s, "facing").isEmpty() ? "north" : p(s, "facing")), 1, lt); m.cutout = true; return m; }
        if (n.equals("vine") || n.equals("glow_lichen") || n.equals("sculk_vein")) {
            String[] vt = all(tint(pick(ts, n)));
            for (String d : HDIR) if (b(s, d)) sideSlab(m, d, 0.8f, vt);
            if (b(s, "up")) box(m, 0, 15.2f, 0, 16, 16, 16, vt);
            m.cutout = true; return m;
        }
        if (n.endsWith("_sign")) {
            String wood = n.replace("_wall", "").replace("_hanging", "").replace("_sign", "");
            String[] st = all(pick(ts, wood + "_planks"));
            if (n.contains("wall")) {
                String fc = p(s, "facing").isEmpty() ? "north" : p(s, "facing");
                String side = opposite(fc);
                boolean ns = side.equals("north") || side.equals("south");
                float c0 = side.equals("north") || side.equals("west") ? 0 : 14;
                if (ns) box(m, 0, 4.5f, c0, 16, 12.5f, c0 + 2, st); else box(m, c0, 4.5f, 0, c0 + 2, 12.5f, 16, st);
            } else {
                int rot = 0; try { rot = Integer.parseInt(p(s, "rotation")); } catch (Exception ignored) {}
                boolean alongX = rot % 8 < 2 || rot % 8 > 6;
                if (alongX) box(m, 0, 8, 7, 16, 16, 9, st); else box(m, 7, 8, 0, 9, 16, 16, st);
                box(m, 7, 0, 7, 9, 8, 9, st);
            }
            return m;
        }
        if (n.endsWith("chest")) {
            String t = n.equals("ender_chest") ? pick(ts, "obsidian") : pick(ts, "oak_planks");
            box(m, 1, 0, 1, 15, 14, 15, all(t)); return m;
        }
        if (n.endsWith("_bed")) {
            String t = pick(ts, n.replace("_bed", "_wool"), "white_wool");
            box(m, 0, 3, 0, 16, 9, 16, all(t)); return m;
        }
        if (n.equals("cactus")) { Box bx = box(m, 1, 0, 1, 15, 16, 15, f); return m; }
        if (n.equals("farmland") || n.equals("dirt_path")) { box(m, 0, 0, 0, 16, 15, 16, f); return m; }
        if (n.equals("enchanting_table")) { box(m, 0, 0, 0, 16, 12, 16, f); return m; }
        if (n.equals("daylight_detector")) { box(m, 0, 0, 0, 16, 6, 16, f); return m; }
        if (n.equals("cake")) { box(m, 1, 0, 1, 15, 8, 15, f); return m; }
        if (n.equals("end_portal_frame")) { box(m, 0, 0, 0, 16, 13, 16, f); return m; }
        if (n.equals("stonecutter")) { box(m, 0, 0, 0, 16, 9, 16, f); return m; }
        if (n.equals("hopper")) {
            String[] ht = all(pick(ts, "hopper_outside"));
            box(m, 0, 10, 0, 16, 16, 16, ht); box(m, 4, 4, 4, 12, 10, 12, ht); return m;
        }
        if (n.endsWith("anvil")) {
            String[] at = all(pick(ts, n));
            boolean x = p(s, "facing").equals("north") || p(s, "facing").equals("south");
            if (x) { box(m, 2, 0, 2, 14, 4, 14, at); box(m, 4, 4, 3, 12, 5, 13, at); box(m, 6, 5, 4, 10, 10, 12, at); box(m, 3, 10, 0, 13, 16, 16, at); }
            else { box(m, 2, 0, 2, 14, 4, 14, at); box(m, 3, 4, 4, 13, 5, 12, at); box(m, 4, 5, 6, 12, 10, 10, at); box(m, 0, 10, 3, 16, 16, 13, at); }
            return m;
        }

        // default: full cube
        Box bx = box(m, 0, 0, 0, 16, 16, 16, f);
        m.fullCube = true;
        if (n.endsWith("leaves") || n.endsWith("glass") || n.equals("ice") || n.equals("frosted_ice") || n.equals("spawner")
            || n.equals("slime_block") || n.equals("honey_block") || n.equals("tinted_glass") || n.equals("sea_lantern") && false) m.cutout = true;
        return m;
    }
}

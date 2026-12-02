package mw.core;

public final class ExportOptions {
    public String name = "Export";
    public boolean shiftToOrigin = true;     // worlds: move the selection so it starts at chunk 0,0
    public boolean blockEntities = true;     // Java formats only (chests, signs ...)
    public int dimension = JavaWorld.OVERWORLD;

    // OBJ
    public TextureSet textures = null;       // null => flat colours
    public boolean objFloor = true;          // lowest geometry sits at Y = 0 (Blender floor)
    public boolean objCenter = false;        // centre the model on X/Z
    public boolean objAtlas = true;          // one atlas.png + 3 materials instead of one material per texture
    public boolean objAutoFloor = false;     // Blender floor = lowest visible surface (Mineways auto-depth), nothing is cut
    public boolean biomeTint = true;         // smooth per-biome grass / foliage / water colours (needs colormaps, else the presets below)
    public int biomeBlend = 2;               // blend radius in blocks (2 = the game's default 5x5)
    public String grassTint = "91BD59";      // hex RRGGBB, null = no tint
    public String foliageTint = "77AB2F";

    public String safeName() {
        String n = name == null ? "Export" : name.replaceAll("[^\\p{L}\\p{N} _.-]", "_").trim();
        return n.isEmpty() ? "Export" : n;
    }
}

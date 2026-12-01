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

    public String safeName() {
        String n = name == null ? "Export" : name.replaceAll("[^\\p{L}\\p{N} _.-]", "_").trim();
        return n.isEmpty() ? "Export" : n;
    }
}

package mw.core;

/** Axis-aligned block selection, inclusive bounds. */
public final class Selection {
    public final int x1, y1, z1, x2, y2, z2;
    public Selection(int xa, int ya, int za, int xb, int yb, int zb) {
        x1 = Math.min(xa, xb); x2 = Math.max(xa, xb);
        y1 = Math.min(ya, yb); y2 = Math.max(ya, yb);
        z1 = Math.min(za, zb); z2 = Math.max(za, zb);
    }
    public int sizeX() { return x2 - x1 + 1; }
    public int sizeY() { return y2 - y1 + 1; }
    public int sizeZ() { return z2 - z1 + 1; }
    public long volume() { return (long) sizeX() * sizeY() * sizeZ(); }
    public boolean contains(int x, int y, int z) { return x >= x1 && x <= x2 && y >= y1 && y <= y2 && z >= z1 && z <= z2; }
    public int minCx() { return Math.floorDiv(x1, 16); }
    public int maxCx() { return Math.floorDiv(x2, 16); }
    public int minCz() { return Math.floorDiv(z1, 16); }
    public int maxCz() { return Math.floorDiv(z2, 16); }
    public int chunkCount() { return (maxCx() - minCx() + 1) * (maxCz() - minCz() + 1); }
    @Override public String toString() { return sizeX() + "x" + sizeY() + "x" + sizeZ(); }
}

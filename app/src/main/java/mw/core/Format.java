package mw.core;

public enum Format {
    JAVA_WORLD("Java: мир (Anvil, .zip)", ".zip", "application/zip"),
    BEDROCK_WORLD("Bedrock: мир (.mcworld)", ".mcworld", "application/octet-stream"),
    SCHEM("Java: схема Sponge (.schem)", ".schem", "application/octet-stream"),
    MCSTRUCTURE("Bedrock: структура (.mcstructure)", ".mcstructure", "application/octet-stream"),
    OBJ("3D-модель (OBJ + MTL, .zip)", ".zip", "application/zip");

    public final String title, extension, mime;
    Format(String t, String e, String m) { title = t; extension = e; mime = m; }
}

# Changelog

## 0.6.1 (was 0.6.0)
- Grass block side is always composited over the dirt texture (it showed black, also with "no tint").
- Smooth per-biome grass / foliage / water colours like the game: biome temperature+downfall -> colormap/grass.png and foliage.png, fixed colours for badlands, swamp, cherry grove..., 5x5 blend; re-download the atlas once so the colour maps are stored.
- Wall torches: texture rows were shifted (torch looked cut); fixed.
- Transparent texture pixels get the colour of their neighbours (alpha bleeding): no dark fringes around flowers, leaves, grass.

## 0.6.0
- One texture atlas (`atlas.png` + `atlas.txt` with the Minecraft version) is built after the in-app download; the client jar is streamed and never stored.
- On start the app compares the atlas version with Mojang's latest release and offers to rebuild it.
- OBJ option "one atlas": a single `textures/atlas.png` and three materials (opaque / cutout / water) instead of one material per texture.

## 0.5.0
- OBJ: textures from a resource pack / client .jar (`textures/block` and legacy `textures/blocks`, pre-1.13 names mapped), PNGs written next to the model.
- In-app download of the official textures from Mojang's servers (the app ships no Mojang assets). `server.jar` has no textures - use the client jar.
- Real geometry for partial blocks and plants; flat flower beds (wildflowers, pink petals, leaf litter); grass side composited over dirt.
- Auto height: Blender floor = lowest visible surface, the world is lowered as a whole (no cutting); optional Mineways-style crop.
- Teleport to player / spawn / coordinates, separate Move and Select buttons with icons.
- Version comes from `version.properties`; CI names artifacts after it.

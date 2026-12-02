# Changelog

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

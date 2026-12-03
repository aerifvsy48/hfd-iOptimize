hfd iOptimize 0.2.2 optimization update

Replace:
src/main/java/ru/hfd/ioptimize/HfdIOptimize.java

Improvements:
- Cache frustum camera position and only update it when the camera moves.
- Cache squared entity render distance instead of recalculating it for every entity.
- Add configurable particle-count rescan interval (1-20 ticks) to trade precision for less list scanning.
- Expose particle scan interval in the in-game menu.
- Preserve individual toggles and existing config values.

This is source code only, not a compiled or tested JAR. The longer particle scan interval may temporarily overestimate particle count because expired particles are only recounted on the next scan. Start at 5 ticks; use 1 for strictest cap accuracy.

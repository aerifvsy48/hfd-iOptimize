# hfd iOptimize 0.2.0 — Minecraft 1.7.10

Client-side Forge mod. This source update adds an in-game settings screen opened by Mouse4, persistent individual toggles, particle-cap adjustment, camera-frustum entity culling, and optional distance culling.

## Build
Use JDK 8 and the repository's Gradle 4.4.1 GitHub Actions workflow. Run `gradle build --no-daemon`; the jar is in `build/libs/`.

## Controls
- Mouse4: open settings while in a world.
- HUD: independently toggle frame-time overlay.
- Particle limiter: independently toggle and adjust the cap in steps of 50.
- Frustum entity culling: skips living-entity rendering when its bounding box is outside the camera frustum.
- Distance entity culling: optional additional distance cutoff, adjustable in steps of 8 blocks.

Settings are saved to `config/hfd-ioptimize.cfg`.

## Important limitations
This is a source update, not a verified build. It must be compiled and tested against Forge 1.7.10 before use. OptiFine compatibility is not certified. Frustum culling is not the same as occlusion culling: it does not detect entities hidden behind walls. This version does not claim to parallelize Minecraft's chunk generation/render pipeline or make the game use every CPU core; those operations need dedicated engine-level hooks and thread-safety testing. Back up your instance and worlds before testing.

hfd iOptimize 0.4.0 — Minecraft Forge 1.7.10

New performance feature:
- Adaptive living-entity render distance. When FPS falls below the configured target,
  the render radius drops in 8-block steps, down to a configurable minimum. When FPS
  recovers, it expands more gradually in 4-block steps.
- The adaptive decision is recalculated once per configured tick interval, not per entity.
- Existing particle limiter and frustum/distance culling remain.
- Does not change texture resolution, mipmaps, filtering, antialiasing, OptiFine settings,
  or the user's graphics options. No GUI / Mouse4 menu.

Config keys are created in config/hfd-ioptimize.cfg:
- adaptiveEntityDistance=true
- minEntityRenderDistance=32
- adaptiveTargetFps=45
- adaptiveUpdateTicks=20

Note: adaptive entity culling can make distant living entities disappear sooner. This is
source code, not a compiled JAR; it has not yet been built or tested in-game.

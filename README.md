# hfd iOptimize — Minecraft 1.7.10

A standalone **client-side Forge mod** (not a modpack).

## Included in this first prototype

- FPS readout and a rolling 120-frame frametime graph.
- Optional client particle cap. It rejects newly spawned particles after the configured cap; it does not alter server gameplay.
- Optional distant living-entity render culling. It is OFF by default because it can hide mobs and other living entities.
- Config file: `.minecraft/config/hfd-ioptimize.cfg`.

## Build requirements

This is a legacy Minecraft 1.7.10 / ForgeGradle 1.2 project. Build it with a compatible legacy toolchain (typically JDK 8 and Gradle 2.x) and internet access for ForgeGradle dependencies:

```bash
gradle setupDecompWorkspace
gradle build
```

The resulting mod jar will be in `build/libs/`.

Modern Java/Gradle versions are not compatible with the original ForgeGradle 1.2 toolchain without additional migration work.

## Important limitations

This is an initial prototype, not a guaranteed FPS multiplier. It does not perform unsafe forced garbage collection or claim to optimize every rendering path. The particle cap and optional entity culling can reduce some workloads, but the result depends on the world, mods, graphics settings, and hardware. Test with a backup of the instance.

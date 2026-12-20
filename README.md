# CRP Pack Optimizer (crppackoptimizer)

Client-side Fabric mod for **Minecraft 26.3** that speeds up Cartier Roleplay (CartierRP) server resource pack loading
and prevents atlas overflow, off-heap memory spikes, and GPU driver timeouts on lower-end laptops.

Based on [PackForge](https://github.com/Teenkung123/packforge) by Teenkung123 (MIT license, see `LICENSE`).
Changes by Cartier Roleplay are also MIT.

## Install

1. Install **Fabric Loader 0.19.5 or newer** for Minecraft 26.3 (https://fabricmc.net/use/installer/).
2. Put `crppackoptimizer-<version>.jar` in the `mods` folder of that Fabric 26.3 profile
   (Windows: `%appdata%\.minecraft\mods`). Fabric API is not required.
3. **Remove PackForge** if you have it installed (the two cannot run together).
4. Works well alongside Sodium, Lithium, FerriteCore, ModernFix, and Iris.
5. Join the server as usual. The resource pack still comes from the server; this mod only loads it faster and safer.

Allocate 4 GB of RAM in the launcher if available.

## What it does

- Core PackForge 26.3 reload optimizations: per-pack ZIP central-directory index, parallel CPU mip preparation,
  batched model parsing, font provider preselection, and loading-screen phase status.
- **Hardened ZIP and stored-media fast path**: handles zeroed CEN uncompressed sizes cleanly, reads `STORED` PNG/OGG
  entries directly with exact-sized off-heap buffers and reusable thread-local scratch buffers (no redundant `Inflater`
  or repeated `memRealloc` buffer doubling).
- **Bounded sprite decoding and lower peak RAM**: bounded concurrent PNG decoding is enabled by default and capped
  by JVM heap size, and atlas retry releases replaced off-heap `NativeImage` buffers immediately to prevent OOM spikes
  on 4-8 GB systems.
- **Exact-texel atlas fallback**: if an atlas exceeds `GL_MAX_TEXTURE_SIZE`, the largest sprites are halved one
  power-of-two tier at a time (never below 32 px) until the atlas fits. Every halved RGBA sprite selects exact source
  texels without channel blending, keeping shader alpha markers (`alpha == 4`, `252-254`), vehicle `blue & 1` paint
  masks, and thin visible UV edges intact. On GPUs where the atlas already fits, nothing is resized.
- **Shader precompile pacing and on-demand OIT**: skips precompiling the 96 Improved Transparency (`pipeline/oit_*`)
  pipelines while Improved Transparency is off (they still compile on first use if turned on later), and compiles
  remaining pipelines in small batches so AMD/Intel integrated GPUs keep pumping window events and avoid WDDM driver
  timeouts.
- Diagnostics are locked off: no CSV files are written and no pack asset names are logged.

No network access, no telemetry, no update checks, and no pack dumping or caching to disk.

## Configuration

`config/crppackoptimizer.json`, or the cog button on the resource-pack screen. Defaults are tuned for CartierRP.
Test hook: `-Dcrppackoptimizer.debugMaxTextureSize=4096` simulates a 4096 px GPU texture limit.

## Build

Requires Java 25.

```bash
./gradlew clean test build
```

Output jar: `build/libs/crppackoptimizer-<version>.jar`.

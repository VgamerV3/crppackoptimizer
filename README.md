# CRP Pack Optimizer (crppackoptimizer)

Client-side Fabric mod for **Minecraft 26.3** that speeds up Cartier Roleplay (CartierRP) server resource pack loading
and prevents atlas overflow, off-heap memory spikes, server keep-alive timeouts, and GPU driver timeouts on lower-end laptops.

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

- **Lock-free ZIP loader and hardened archive support**: single `FileChannel` `pread()` reader with thread-local
  `Inflater`, `.mcmeta` presence BitSet filter, O(1) namespace and directory-bucket lookups, reload-only `PackIndex`
  activation, and hardened DEFLATED `.json`/`.mcmeta` read reuse.
- **Zero-reload server switching and resilient downloads**: skips redundant downloads and full resource reloads when
  switching between servers with matching pack SHA-1 stacks (while still emitting the full server pack feedback
  lifecycle), defers disconnect pack unloads until needed, throttles download progress toasts, adds HTTP connect/read
  timeouts and buffered atomic writes, and caches file SHA-1 hashes per session.
- **Atlas band-strip upload, Skyline-BL NPOT packing, and exact-texel fallback**: replaces per-sprite temporary GL
  textures and FBO blits with a reusable 8 MiB horizontal band-strip `glTexSubImage2D` upload, packs atlases with a
  64px-aligned Skyline-BL NPOT packer (with zero padding when mipmaps and texture filtering are off), skips redundant
  `MipmapGenerator` work at mip level 0, reuses thread-local native decode buffers, and halves oversized sprites using
  exact-texel selection if an atlas still exceeds `GL_MAX_TEXTURE_SIZE`.
- **Off-heap memory eviction and LRU caches**: closes dead off-heap `NativeImage` mip chains after `ModelManager.apply()`
  with a compact 1-bit translucency bitset bridge for translucent sprites, calls `jemalloc` arena purge post-reload,
  lazily decodes bitmap font sheets under a 12 MiB LRU, and bounds `SoundBufferLibrary` to a 24 MiB LRU.
- **Streaming model/item parsing and lazy 3D item baking**: parses cuboid models and `items/*.json` via streaming
  `JsonReader`, keeps large 3D item models header-only and bakes them lazily on first render, deduplicates item model
  wrappers and shared armor-trim lookup tables, and evicts prior pack models before parsing a new reload.
- **Two-tier shader cache and smooth apply**: injects `CRP_PIPELINE_TYPED` and `CRP_TRANSLUCENT_PASS` shader defines,
  caches compiled SPIR-V and decompiled GLSL (Tier 1) plus AES-GCM encrypted OpenGL program binaries verified by a
  startup canary and CRC32 (Tier 2), carries over unchanged live pipelines across reloads, reuses unchanged vanilla
  `UnihexProvider` and auxiliary vanilla atlases, skips unused OIT pipelines, and pumps window events during heavy
  `apply()` bursts.
- **Keep-alive and timeout resilience**: replies to server keep-alive packets immediately on the Netty event loop while
  a resource reload is active, synchronizes deferred packets, and raises the client read timeout handler from 30s to 90s.
- Diagnostics are locked off: no CSV files are written, no pack assets are dumped, and no pack asset names are logged.

No telemetry and no update checks.

## Configuration

`config/crppackoptimizer.json`, or the cog button on the resource-pack screen. Defaults are tuned for CartierRP.
Test hook: `-Dcrppackoptimizer.debugMaxTextureSize=4096` simulates a 4096 px GPU texture limit.

## Build

Requires Java 25.

```bash
./gradlew clean test build
```

Output jar: `build/libs/crppackoptimizer-<version>.jar`.

---
title: vesper-png
tags:
  - vesper
  - module
---

# vesper-png

PNG decoding under a caller-set allocation cap, over the platform zlib.

## Purpose

Decodes PNG files that arrive through the image protocols. The header is read before anything is
allocated, and a decode that would need more than the caller's limit throws
`PngTooLargeException` without allocating. The result is 8-bit sRGB RGBA with straight alpha;
colour chunks (`gAMA`, `cHRM`, `sRGB`, `iCCP`) are not applied.

## Main files

All under [`vesper-png/src/nativeMain/kotlin/vesper/png`](../../vesper-png/src/nativeMain/kotlin/vesper/png):

| File | What it holds |
| --- | --- |
| `Png.kt` | `Png.header`, `Png.decode`, `Png.encode` (unfiltered, used for fixtures), `PngImage`, `PngHeader`, the exceptions |
| `Chunks.kt` | Chunk reading and the header |
| `Decoder.kt` | Unfiltering, palettes and bit depths |
| `Zlib.kt` | Inflate, deflate and CRC-32 through `platform.zlib` |

## Depends on

No project module. `platform.zlib` ships with Kotlin/Native ([toolchain.md](../../toolchain.md)).

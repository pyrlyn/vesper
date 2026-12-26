---
title: vesper-image
tags:
  - vesper
  - module
---

# vesper-image

Images and their placements under a byte quota, with the iTerm2, sixel and kitty decoders.

## Purpose

Holds decoded images beside the grid and decodes the three inline image protocols. `ImageStore`
keeps images and placements separately, under a byte quota on the pixels and a cap on the number
of each (`DEFAULT_MAX_IMAGES`, `DEFAULT_MAX_PLACEMENTS`). When a new image does not fit, the least
recently used images are evicted first, so a full scrollback never blocks a new image. Image ids
are never reused.

## Main files

All under [`vesper-image/src/commonMain/kotlin/vesper/image`](../../vesper-image/src/commonMain/kotlin/vesper/image):

| File | What it holds |
| --- | --- |
| `ImageStore.kt`, `Image.kt` | The store, `Image`, `Placement`, `Crop` |
| `ITerm2.kt` | `OSC 1337 File=` and the multipart form |
| `SixelDecoder.kt` | Sixel (`DCS q`) as the VT330/VT340 reference defines it |
| `KittyGraphics.kt` | The kitty graphics protocol (`APC G`), written from the specification alone because kitty itself is GPL-3.0-only |
| `Base64Parts.kt` | Base64 decoding that accepts missing padding |
| `Fuzz.kt` | The fuzz targets of the decoders and the store |

## Depends on

[[vesper-png]] (exposed as API). Tests use [[vesper-harness]].

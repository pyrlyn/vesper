---
title: vesper-grid
tags:
  - vesper
  - module
---

# vesper-grid

Cells, rows, the scrollback ring, reflow and the interned style and cluster tables.

## Purpose

The storage behind a screen and its history. A cell is one `Long` (8 bytes), so a row is a
`LongArray` with no object per cell; everything rare (multi-code-point clusters, colours,
underline colour, hyperlinks) lives out of line and the cell holds ids.

## Main files

All under [`vesper-grid/src/commonMain/kotlin/vesper/grid`](../../vesper-grid/src/commonMain/kotlin/vesper/grid):

| File | What it holds |
| --- | --- |
| `Cell.kt` | The fixed 8-byte cell |
| `Row.kt` | One row with its identity, generation and extras; a written prefix plus a fill cell, so a blank or uniform row stores no cells |
| `Grid.kt` | The power-of-two ring of rows shared by the screen and its scrollback, and the owner of the style and cluster tables |
| `Style.kt` | SGR styles and their interning table; a cell carries a 16-bit style id |
| `ClusterTable.kt` | Interned grapheme clusters for cells with more than one code point |
| `Interner.kt` | The capped interning table with mark-and-sweep reclaim that both tables share |
| `Reflow.kt`, `Resize.kt` | One-pass rewrap to a new width that carries tracking points; the alternate screen is truncated, not rewrapped |
| `GridException.kt` | Why the grid refused to intern something; every case is recoverable |

The source comments name where each idea came from (foot, Alacritty, Contour, kitty) and point to
the sections of [[foot-contour]], [[wezterm-alacritty]] and [[kitty]]. Measured memory per row and
scroll cost are in [[grid]].

## Depends on

[[vesper-unicode]] (exposed as API).

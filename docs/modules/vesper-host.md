---
title: vesper-host
tags:
  - vesper
  - module
---

# vesper-host

What both apps share that no graphics API owns: palette, quads, glyph atlas layout, panes, bindings.

## Purpose

Host logic written once in common Kotlin so both apps behave alike and the logic is tested on
every runner without a window.

## Main files

All under [`vesper-host/src/commonMain/kotlin/vesper/host`](../../vesper-host/src/commonMain/kotlin/vesper/host):

| Files | Topic |
| --- | --- |
| `Palette.kt` | The colours a host paints with, from the config's theme |
| `QuadBuilder.kt`, `Quads.kt`, `RowSlots.kt` | The frame turned into quads, kept per row slot so only changed rows are rebuilt |
| `AtlasLayout.kt`, `GlyphCache.kt`, `Bitmap.kt` | The glyph atlas's layout and cache; each host backs the texture with its own API |
| `Shaping.kt`, `CellMetrics.kt`, `Geometry.kt`, `PreeditLine.kt` | Cluster and run helpers, cell metrics and pixel snapping, window padding, preedit underlines |
| `Sprites.kt` | Box drawing, block elements, Powerline separators and underlines rasterised from cell geometry in plain Kotlin |
| `PaneTree.kt`, `PaneSet.kt`, `TabStrip.kt` | The split layout of a window as a value, a per-pane payload that survives splits, and the tab strip |
| `Bindings.kt` | `KeyBindings` lookup, font zoom, scroll and prompt actions from the config |
| `SettingField.kt` | The fields both settings windows edit and how a field is committed to the file |
| `FindState.kt`, `SelectionGesture.kt`, `LinkGesture.kt` | The pure halves of find, mouse selection and the link gesture |
| `LinkTarget.kt` | Which OSC 8 targets may open at all: a web page, a mail address or a local path; a file other than a directory is only revealed |
| `Notifications.kt` | Which of a program's OSC 9 and OSC 777 notifications to show and with what text, limited per pane. No host uses it yet (task T32) |
| `HostEvents.kt`, `Launch.kt` | What a window takes from terminal events; the variables the shell gets on top of the app's environment |

## Depends on

[[vesper-term]] and [[vesper-config]] (both exposed as API), [[vesper-unicode]] and okio.

---
title: vesper-macos
tags:
  - vesper
  - module
---

# vesper-macos

The macOS app: Kotlin/Native over AppKit, Metal and CoreText.

## Purpose

The macOS application. It runs the user's shell in windows, native tabs and split panes, draws
with Metal (CoreText where there is no Metal device), supports input methods through
`NSTextInputClient`, exposes the viewport text to VoiceOver, and has mouse selection, copy, a
find bar, prompt jumps and a Settings window. It applies `~/.config/vesper/config.toml` live. The
minimum system is macOS 26. How to run it is in [[Usage#macOS]].

## Main files

| Path | What it holds |
| --- | --- |
| [`macosMain`](../../vesper-macos/src/macosMain/kotlin/vesper/macos): `Main.kt` | `main`, the app delegate and the menu; the `--bench-renderer` and `--latency` modes |
| [`macosMain`](../../vesper-macos/src/macosMain/kotlin/vesper/macos): `TerminalWindow.kt`, `PaneHostView.kt`, `TerminalView.kt` | A window, its panes and the view that owns a session, input and drawing |
| [`macosMain`](../../vesper-macos/src/macosMain/kotlin/vesper/macos): `MetalRenderer.kt`, `GlyphAtlas.kt`, `Raster.kt`, `RunShaper.kt`, `Text.kt` | The Metal renderer, the atlas texture, glyph rasterising and CoreText shaping |
| [`macosMain`](../../vesper-macos/src/macosMain/kotlin/vesper/macos): `SpriteMasks.kt`, `Symbols.kt` | The shared sprites for the CoreText fallback; the bundled symbols font |
| [`macosMain`](../../vesper-macos/src/macosMain/kotlin/vesper/macos): `FindBar.kt`, `SettingsWindow.kt`, `Links.kt` | Find bar, Settings window, opening OSC 8 links with Cmd+click |
| [`macosMain`](../../vesper-macos/src/macosMain/kotlin/vesper/macos): `RendererBench.kt`, `LatencyProbe.kt` | The measurements behind [[macos-renderer]] |
| [`commonMain`](../../vesper-macos/src/commonMain/kotlin/vesper/macos) | The pure parts, tested on every runner: `MacKeys.kt` (key codes to the core's keys), `TextInput.kt` (marked text), `ScreenReading.kt` (accessibility ranges) |

Symbols Nerd Font Mono is linked into the binary as a Mach-O section (`-sectcreate __TEXT
__nerd_symbols`, see [`build.gradle.kts`](../../vesper-macos/build.gradle.kts)) and read back
through the cinterop definition `macho.def`, so prompt icons draw with no Nerd Font installed.

## Depends on

[[vesper-host]], [[vesper-session]], [[vesper-config]], [[vesper-term]], [[vesper-grid]],
[[vesper-input]], [[vesper-unicode]], and [[vesper-harness]] for the renderer bench input. The
AppKit, Metal, QuartzCore and CoreText bindings are the platform libraries that ship with
Kotlin/Native.

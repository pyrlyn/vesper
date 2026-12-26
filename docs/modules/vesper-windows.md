---
title: vesper-windows
tags:
  - vesper
  - module
---

# vesper-windows

The Windows app: Kotlin/Native over Win32, Direct3D 11, DirectWrite, TSF and UI Automation.

## Purpose

The Windows application, built for `mingwX64` as a GUI program. It runs the user's shell through
ConPTY in windows, tabs and split panes, draws with Direct3D 11 into a flip-model DXGI swap chain
using a DirectWrite glyph atlas, takes input methods through TSF and exposes pane text through UI
Automation. It applies `%APPDATA%\vesper\config.toml` live and has a Settings dialog. Split
panes are viewports of the window's one swap chain. How to run it is in [[Usage#Windows]].

## Main files

| Path | What it holds |
| --- | --- |
| [`mingwMain`](../../vesper-windows/src/mingwMain/kotlin/vesper/windows): `App.kt`, `Window.kt`, `TerminalPane.kt` | `main`, the message loop, windows and panes |
| [`mingwMain`](../../vesper-windows/src/mingwMain/kotlin/vesper/windows): `WindowInput.kt`, `Clipboard.kt`, `Dpi.kt` | Window messages to core input, the clipboard, DPI |
| [`mingwMain`](../../vesper-windows/src/mingwMain/kotlin/vesper/windows): `Gpu.kt`, `SwapChain.kt`, `D3DRenderer.kt`, `GpuAtlas.kt`, `OffscreenTarget.kt` | The Direct3D device (hardware, or the WARP software rasteriser as fallback and in tests), swap chain, renderer and atlas texture |
| [`mingwMain`](../../vesper-windows/src/mingwMain/kotlin/vesper/windows): `Fonts.kt`, `Glyphs.kt`, `TextStyle.kt`, `TextSource.kt` | DirectWrite fonts, fallback, glyph rasterising |
| [`mingwMain`](../../vesper-windows/src/mingwMain/kotlin/vesper/windows): `TsfInput.kt` | The Text Services Framework input method client |
| [`mingwMain`](../../vesper-windows/src/mingwMain/kotlin/vesper/windows): `Automation.kt`, `AutomationTables.kt`, `UiaCore.kt`, `ComServer.kt`, `Com.kt` | The UI Automation providers and the COM plumbing they need |
| [`mingwMain`](../../vesper-windows/src/mingwMain/kotlin/vesper/windows): `SettingsDialog.kt`, `Links.kt` | Settings dialog; opening OSC 8 links with Ctrl+click |
| [`commonMain`](../../vesper-windows/src/commonMain/kotlin/vesper/windows) | The pure parts, tested on every runner: `WindowsInput.kt`, `Composition.kt`, `LiveResize.kt`, `UiaText.kt`, `TextSnapshot.kt`, `TextChange.kt`, `TextAttributes.kt`, `PaneElement.kt` |

## Native bindings

Three cinterop definitions in
[`vesper-windows/src/nativeInterop/cinterop`](../../vesper-windows/src/nativeInterop/cinterop):
`directx.def`, `uiautomation.def` and `tsf.def`. The DirectWrite and UI Automation headers of the
Kotlin/Native mingw sysroot cannot be used, so the build task `copyZigHeaders` copies seven
headers from the installed Zig (`zig env`) into the build directory for the first two
definitions. No Zig code is built. The reasoning is in [[research]] section 6.2.

## Depends on

[[vesper-host]], [[vesper-session]], [[vesper-config]], [[vesper-term]], [[vesper-input]] and
[[vesper-unicode]].

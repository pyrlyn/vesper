---
title: vesper-input
tags:
  - vesper
  - module
---

# vesper-input

Key, mouse, paste and focus encoders: pure functions from an event and the modes to bytes.

## Purpose

The platform-neutral input vocabulary (`Key`, `KeyEvent`, `Modifiers`, `MouseEvent`) and the
encoders that turn an event into the bytes a program expects. No UI-toolkit key type reaches the
core: a host reports what was pressed and what text it produced, and this module decides the
bytes.

## Main files

All under [`vesper-input/src/commonMain/kotlin/vesper/input`](../../vesper-input/src/commonMain/kotlin/vesper/input):

| File | What it holds |
| --- | --- |
| `Key.kt` | The key event every encoder reads and the tables that name keys on the wire |
| `Keyboard.kt` | The one entry point for keys: picks win32-input-mode, the kitty protocol or the legacy encoding from the modes |
| `Legacy.kt` | xterm's legacy encoding, application cursor and keypad modes, modifyOtherKeys |
| `Kitty.kt` | The kitty keyboard protocol: flags, the per-screen flag stack, the `CSI u` encoder |
| `Win32.kt` | win32-input-mode (`CSI ? 9001 h`), which ConPTY sets |
| `Mouse.kt` | xterm tracking modes 9, 1000, 1002, 1003 in the default, UTF-8, SGR, urxvt and SGR-pixel encodings |
| `Paste.kt` | Bracketed paste; a paste-end marker inside the text is removed |
| `Focus.kt` | Focus reports (DECSET 1004) |
| `ByteSink.kt` | The byte buffer every encoder appends to |

## Depends on

Nothing.

---
title: Modules
tags:
  - vesper
  - module
---

# Modules

The Gradle build has sixteen modules, listed in [settings.gradle.kts](../settings.gradle.kts), plus
the included build `build-logic`. Each has its own note. How they fit together is in
[[Architecture]].

## Core

| Module | Purpose |
| --- | --- |
| [[vesper-unicode]] | Generated Unicode width and grapheme-cluster tables, and the one width authority. |
| [[vesper-parser]] | Bulk scanner and sequence state machine that turns PTY bytes into typed actions. |
| [[vesper-grid]] | Cells, rows, the scrollback ring, reflow and the interned style and cluster tables. |
| [[vesper-input]] | Key, mouse, paste and focus encoders: pure functions from an event and the modes to bytes. |
| [[vesper-sync]] | System mutexes, condition variables and threads for the modules that run their own. |
| [[vesper-pty]] | The pseudo-terminal, the child process and the four threads that serve it, with back-pressure. |
| [[vesper-png]] | PNG decoding under a caller-set allocation cap, over the platform zlib. |
| [[vesper-image]] | Images and their placements under a byte quota, with the iTerm2, sixel and kitty decoders. |
| [[vesper-term]] | Terminal state: screens, modes, cursor, SGR, events, selection, search, images and the frame snapshot. |
| [[vesper-session]] | A terminal and the child it runs under one lock: what each window or pane holds. |

## Configuration and shared host logic

| Module | Purpose |
| --- | --- |
| [[vesper-config]] | The TOML config file: parse, validate, edit in place and reload live; default key bindings. |
| [[vesper-host]] | What both apps share that no graphics API owns: palette, quads, glyph atlas layout, panes, bindings. |

## Applications

| Module | Purpose |
| --- | --- |
| [[vesper-macos]] | The macOS app: Kotlin/Native over AppKit, Metal and CoreText. |
| [[vesper-windows]] | The Windows app: Kotlin/Native over Win32, Direct3D 11, DirectWrite, TSF and UI Automation. |

## Test and measurement tools

| Module | Purpose |
| --- | --- |
| [[vesper-harness]] | Test support: fixture and golden-frame readers, the seeded fuzz runner, the baseline input and a stub terminal. |
| [[vesper-bench]] | The benchmark executable that produces the tables under docs/benchmarks. |

## build-logic

[build-logic](../build-logic) is an included Gradle build with three convention plugins:

| Plugin | What it does |
| --- | --- |
| `vesper.kmp` | Kotlin Multiplatform with the targets `macosArm64`, `linuxX64` and `mingwX64`, all warnings as errors, ktlint, `kotlin.test`, and the test environment (`VESPER_TESTS_DIR`, `VESPER_FUZZ_SECONDS`, `VESPER_FUZZ_SEED`). Applied by the apps and the bench |
| `vesper.library` | `vesper.kmp` plus Kotlin's explicit API mode. Applied by every other module |
| `vesper.ucd` | The `generateUcd` and `checkUcd` tasks of [[vesper-unicode]] |

Dependency versions are in [gradle/libs.versions.toml](../gradle/libs.versions.toml) and explained
in [toolchain.md](../toolchain.md).

---
title: vesper-config
tags:
  - vesper
  - module
---

# vesper-config

The TOML config file: parse, validate, edit in place and reload live; default key bindings.

## Purpose

Reads `config.toml` into `Settings` (font, colour scheme and overrides, scrollback, key
bindings), refuses unknown or duplicate keys with a message that names the file, and keeps the
settings current while the app runs. The keys and their ranges are listed in
[[Usage#Configuration]].

## Main files

| Path | What it holds |
| --- | --- |
| [`commonMain`](../../vesper-config/src/commonMain/kotlin/vesper/config): `Settings.kt` | `Settings.parse`, `Settings.load`, `Settings.DEFAULT` and the limits (`MAX_FILE_BYTES`, font size range, `MAX_SCROLLBACK`) |
| [`commonMain`](../../vesper-config/src/commonMain/kotlin/vesper/config): `FileConfig.kt` | The file as written, decoded with ktoml |
| [`commonMain`](../../vesper-config/src/commonMain/kotlin/vesper/config): `Theme.kt` | `Rgb`, `Theme` and the built-in `Scheme`s |
| [`commonMain`](../../vesper-config/src/commonMain/kotlin/vesper/config): `Keybind.kt` | `Action`, `Chord`, `Binding`, chord parsing, `MAC_BINDINGS` and `PC_BINDINGS` |
| [`commonMain`](../../vesper-config/src/commonMain/kotlin/vesper/config): `Edit.kt` | Changing one key in the file on disk while leaving the rest, comments included, as written |
| [`commonMain`](../../vesper-config/src/commonMain/kotlin/vesper/config): `ConfigPath.kt` | `defaultConfigPath` |
| [`commonMain`](../../vesper-config/src/commonMain/kotlin/vesper/config): `ConfigException.kt` | Why a file could not be used |
| [`nativeMain`](../../vesper-config/src/nativeMain/kotlin/vesper/config): `LiveConfig.kt` | `LiveConfig`: loads the file, polls it on its own thread, keeps the last valid settings when the file breaks, and offers `snapshot`, `reload` and `set` |

`docs/config.schema.json` is the JSON Schema of the file. `SchemaTest` rebuilds it from the
config types and fails when the committed file is stale; running the tests with
`VESPER_WRITE_SCHEMA=1` rewrites it.

## Depends on

[[vesper-input]] (exposed as API, for chords), [[vesper-sync]] (the watcher thread), ktoml,
kotlinx.serialization and okio. Tests use [[vesper-harness]].

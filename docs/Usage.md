---
title: Usage
tags:
  - vesper
  - guide
---

# Usage

There is no release and no installer. Vesper is run from a build of the repository; set up the
toolchain first as [[Build]] describes.

## macOS

Requires macOS 26 on Apple silicon (`macosArm64`).

```bash
./gradlew :vesper-macos:linkDebugExecutableMacosArm64 && vesper-macos/build/bin/macosArm64/debugExecutable/vesper-macos.kexe
```

The app opens a window running the user's shell (`SHELL`, or `/bin/sh` when it is not set) and
quits when the last window closes. The menu has Settings (⌘,), Copy, Paste, Find (⌘F), Find Next
(⌘G) and Find Previous (⇧⌘G). Cmd+click opens an OSC 8 link.

The executable takes two measurement arguments, meant for a release build:

| Argument | What it does |
| --- | --- |
| `--bench-renderer` | Prints the renderer throughput and frame cost tables and exits |
| `--latency` | Opens a window running `cat`, measures key-to-screen latency, prints it and quits |

## Windows

```bash
./gradlew :vesper-windows:linkDebugExecutableMingwX64 && vesper-windows/build/bin/mingwX64/debugExecutable/vesper-windows.exe
```

The app runs the user's shell (`COMSPEC`, or `cmd.exe` when it is not set) through ConPTY.
Settings open with Ctrl+, or from the system menu. Ctrl+click opens an OSC 8 link.

## Key bindings

The defaults are defined in
[Keybind.kt](../vesper-config/src/commonMain/kotlin/vesper/config/Keybind.kt). The second column
is also what a build for Linux would use; there is no Linux app.

| Action | macOS | Windows |
| --- | --- | --- |
| `paste` | ⌘V | Ctrl+Shift+V, Shift+Insert |
| `font-larger` | ⌘=, ⇧⌘= | Ctrl+=, Ctrl+Shift+= |
| `font-smaller` | ⌘- | Ctrl+- |
| `font-reset` | ⌘0 | Ctrl+0 |
| `scroll-page-up`, `scroll-page-down` | Shift+PageUp, Shift+PageDown | Shift+PageUp, Shift+PageDown |
| `scroll-to-top`, `scroll-to-bottom` | ⌘Home, ⌘End | Ctrl+Shift+Home, Ctrl+Shift+End |
| `previous-prompt`, `next-prompt` | ⌘↑, ⌘↓ | Ctrl+Shift+↑, Ctrl+Shift+↓ |
| `new-tab` | ⌘T | Ctrl+Shift+T |
| `new-window` | ⌘N | Ctrl+Shift+N |
| `split-right` | ⌘D | Ctrl+Shift+D |
| `split-down` | ⇧⌘D | Ctrl+Shift+E |
| `close-pane` | ⌘W | Ctrl+Shift+W |
| `next-pane`, `previous-pane` | ⌘], ⌘[ | Ctrl+Shift+], Ctrl+Shift+[ |

The prompt jumps need a shell that marks its prompts with OSC 133.

## Configuration

The config file is TOML. Both apps load it at start, apply changes to it while running, and
write to it from their settings window. A missing file means the defaults. A file that stops
being valid keeps the last valid settings and reports the reason.

| Platform | Path |
| --- | --- |
| macOS | `$XDG_CONFIG_HOME/vesper/config.toml` when that variable is an absolute path, otherwise `~/.config/vesper/config.toml` |
| Windows | `%APPDATA%\vesper\config.toml` |

| Key | Default | Limits |
| --- | --- | --- |
| `scrollback` | `10000` | 0 to 1 000 000 rows; applies to terminals opened afterwards |
| `font.family` | empty: the platform's monospace font | at most 128 bytes, no control characters |
| `font.size` | `13` | 4 to 200 points |
| `colors.scheme` | `vesper-dark` | `vesper-dark`, `vesper-light` or `solarized-dark` |
| `colors.foreground`, `colors.background`, `colors.cursor` | from the scheme | `#rrggbb` |
| `colors.ansi` | from the scheme | up to 16 `#rrggbb` colours that replace palette entries from 0 |
| `[[keybind]]` with `key` and `action` | the table above | at most 256 entries |

Unknown keys, a key set twice and a file over 64 KiB are errors. The JSON Schema of the file is
[config.schema.json](config.schema.json).

An example, taken from the module's tests:

```toml
# a comment
scrollback = 500

[font]
family = "JetBrains Mono"
size = 15.5

[colors]
scheme = "solarized-dark"
foreground = "#AABBCC"
cursor = "#010203"
ansi = ["#000001", "#000002"]
```

A `[[keybind]]` entry has a chord and an action:

```toml
[[keybind]]
key = "ctrl+shift+t"
action = "new-tab"
```

- A chord is zero or more modifiers and one key joined by `+`. Modifiers are `ctrl` (`control`),
  `alt` (`option`, `opt`), `shift` and `super` (`cmd`, `win`).
- Keys are a single character, `f1` to `f35`, or one of `space`, `escape`, `enter`, `tab`,
  `backspace`, `insert`, `delete`, `left`, `right`, `up`, `down`, `page-up`, `page-down`, `home`,
  `end`. A character key needs `ctrl`, `alt` or `super`, so a binding cannot take over typing.
- An entry with the chord of a default replaces it. The action `none` removes a default binding,
  which hands the chord back to the program in the terminal.
- The same chord in two entries is an error.

## Embedding the core

The core is not published as a library; other modules of this build use it as Gradle project
dependencies. The entry point for a host is `Session` in [[vesper-session]]. This test from
[SessionTest.kt](../vesper-session/src/posixTest/kotlin/vesper/session/SessionTest.kt) starts
`cat`, types a line and waits for it on the screen:

```kotlin
Session.spawn(SpawnOptions.command("cat")) {}.use { session ->
    session.text("abc")
    session.key(KeyEvent(Key.Enter))
    // The line discipline echoes the line, then cat writes it back.
    session.await(Frame()) { text -> text.lines().count { it == "abc" } == 2 }
}
```

`await` is a helper of that test: it calls `session.update(frame)`, drains `session.pollEvent()`
and reads the rows of the `Frame`, which is the loop a host runs after each wakeup. The lambda
passed to `spawn` is the wakeup callback. To use the terminal state without a child process,
construct `Terminal(cols, rows, scrollback)` from [[vesper-term]] and call `feed`.

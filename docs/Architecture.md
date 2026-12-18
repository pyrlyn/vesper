---
title: Architecture
tags:
  - vesper
  - architecture
---

# Architecture

Vesper is split into a core that computes and hosts that render. The core modules speak cells,
rows, columns and plain integers; pixels, toolkit colours, toolkit key types and windows stay in
the hosts. The reasons behind each choice are in [[research]] (sections 4, 7 and 8) and the plan
is in [PLAN.md](../PLAN.md) section 3. Each module has its own note, indexed in [[Modules]].

## Modules and their dependencies

The arrows are Gradle project dependencies of the main source sets, read from each module's
`build.gradle.kts`. To keep the picture readable it leaves out the direct dependencies the two
hosts also declare on `vesper-term`, `vesper-input` and `vesper-unicode` (and `vesper-grid` on
macOS), which they already reach through `vesper-host`.

```mermaid
graph TD
    macos[vesper-macos] --> host[vesper-host]
    windows[vesper-windows] --> host
    macos --> session[vesper-session]
    windows --> session
    macos --> config[vesper-config]
    windows --> config
    host --> config
    host --> term[vesper-term]
    host --> unicode
    session --> term
    session --> pty[vesper-pty]
    pty --> sync[vesper-sync]
    config --> sync
    config --> input[vesper-input]
    term --> parser[vesper-parser]
    term --> grid[vesper-grid]
    term --> input
    term --> image[vesper-image]
    grid --> unicode[vesper-unicode]
    term --> unicode
    image --> png[vesper-png]
```

`vesper-harness` and `vesper-bench` are test and measurement tools. The harness is a test
dependency of the parser, image, term and config modules, and `vesper-macos` uses its baseline
input for the renderer bench; nothing else in an app depends on them.

## From bytes to pixels

```mermaid
sequenceDiagram
    participant Child as Child process
    participant Pty as vesper-pty threads
    participant Term as Terminal (vesper-term)
    participant Host as Host main thread
    Child->>Pty: output bytes
    Pty->>Term: Sink.feed under the FairLock, at most 64 KiB per hold
    Term-->>Pty: replies (device reports)
    Pty->>Child: replies and queued input
    Pty-)Host: wakeup, at most one until the host looks
    Host->>Term: Session.update(frame) copies changed rows
    Host->>Term: Session.pollEvent() until null
    Host->>Host: build quads, draw with Metal or Direct3D
    Host->>Term: Session.key / text / paste / mouse
```

1. **PTY.** [[vesper-pty]] starts the child on a POSIX PTY or ConPTY and serves it with four
   threads: a reader, an I/O thread, a writer and a child waiter. The queues between them are
   capped (`PtyLimits`), so a busy lock fills the read queue, the reader blocks, and the child
   blocks in `write`. Nothing the child sends grows memory past the caps.
2. **Parse and apply.** The I/O thread takes the session's `FairLock` and hands a bounded batch to
   the `Sink`. In [[vesper-session]] the sink is an adapter over `Terminal.feed`. The
   [[vesper-parser]] turns bytes into typed actions (print runs, C0, ESC, CSI, OSC, DCS, APC) and
   [[vesper-term]] applies them to the [[vesper-grid]], asking [[vesper-unicode]] for widths and
   cluster boundaries. Image payloads go to [[vesper-image]].
3. **Wakeup.** After each lock hold the I/O thread asks the sink whether the UI should be woken.
   The session arms one wakeup at a time; the host's callback only posts to its own thread.
   While synchronized output (mode 2026) holds the picture, no wakeup is sent.
4. **Frame.** On its own thread the host calls `Session.update(frame)`. The host owns the `Frame`
   object; `Terminal.updateFrame` copies only the rows whose stamp changed, under a short lock.
   Rows carry a stable id and a generation, so damage is found by comparing stamps, and rows that
   only moved are moved inside the frame.
5. **Draw.** [[vesper-host]] turns the frame into quads and lays out the glyph atlas; the platform
   shapes text and rasterises glyphs (CoreText on macOS, DirectWrite on Windows) and the host
   draws the quads with Metal or Direct3D 11.
6. **Input.** The host maps platform key and mouse events to the vocabulary of [[vesper-input]].
   `Session` encodes them for the modes the program set (legacy xterm, kitty keyboard protocol,
   win32-input-mode, the mouse encodings, bracketed paste, focus reports) and queues the bytes
   for the writer thread.

## Rules between core and host

These are the hard rules of [AGENTS.md](../AGENTS.md) and [PLAN.md](../PLAN.md) section 3.

- **No UI types in the core.** Core modules do not know about pixel metrics,
  toolkit colours, toolkit key types or windows.
- **The UI never holds a core lock.** It reads frames through the snapshot (`Frame`) only.
- **The core never calls the UI while holding a lock.** The only callback is the wakeup;
  everything else is a polled event (`Event`: bell, title, directory, shell mark, clipboard write
  and read, notification, link).
- **The platform shapes text; the core alone decides cell widths.**
- **One failing terminal never takes the app down.** `Session` catches a throw inside its
  terminal, keeps it in `failure`, and turns later calls into no-ops for that session only.
- **Everything from the PTY is untrusted input.** Every payload, table and queue it can grow has
  a hard cap and a test: the parser's OSC, DCS and APC limits, the grid's interning tables, the
  event and reply queues, the image store's quota, the PTY queues.
- **Clipboard reads are refused.** `Session.pollEvent` answers an OSC 52 read with an empty
  reply instead of handing it to the host.

## Key design decisions

The decisions were settled by the project's creator; the table in [[research]] section 8 has the
full list and [AGENTS.md](../AGENTS.md) repeats them.

| Decision | Reason given |
| --- | --- |
| Both hosts are Kotlin/Native and call the core directly; no C ABI | One language across the project (task T902) |
| Own VT state and grid instead of embedding libghostty-vt | Its API was unstable and it would add a Zig toolchain |
| PTY inside the core, as cinterop `.def` shims | `pty4j` is JVM-only and the one Kotlin/Native library found runs Kotlin code between `fork` and `exec` ([[research]] section 6) |
| Frame snapshot owned by the UI, per-row ids and generations | The UI must not read the grid under the lock the PTY thread writes through ([[research]] sections 2 and 4) |
| One coalesced wakeup plus a polled event queue | No callbacks under the state lock |
| Config file is polled, not watched through file-system events | A poll cannot lose the final state to an overflowing event queue, and it needs no platform binding (`LiveConfig.kt`) |
| DirectWrite headers come from the Zig distribution | The headers in the Kotlin/Native mingw sysroot do not compile as C ([[research]] section 6.2) |
| Minimum macOS is 26; split panes on Windows are viewports of one swap chain | Creator's choices ([[research]] section 8) |

## Targets

| Target | Role |
| --- | --- |
| `macosArm64` | The macOS host and the core |
| `linuxX64` | The core, in CI |
| `mingwX64` | The Windows host and the core |

All three are declared by the `vesper.kmp` convention plugin in
[build-logic](../build-logic/src/main/kotlin/vesper.kmp.gradle.kts). A macOS machine cross-links
all three; tests run only on the machine's own target ([toolchain.md](../toolchain.md)).

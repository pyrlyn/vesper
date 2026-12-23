---
title: vesper-pty
tags:
  - vesper
  - module
---

# vesper-pty

The pseudo-terminal, the child process and the four threads that serve it, with back-pressure.

## Purpose

Runs one child on one pseudo-terminal: a POSIX PTY on macOS and Linux, ConPTY on Windows. This
module never sees a grid; it drives a `Sink`, which is whatever owns the terminal state.

`Pty` starts four threads, because every call on a PTY blocks and none can be interrupted:

| Thread | Job |
| --- | --- |
| `vesper-pty-read` | Reads the child's output into a bounded queue |
| `vesper-pty-io` | Takes the `FairLock`, feeds a bounded batch to the `Sink`, collects its replies, releases the lock and fires the wakeup |
| `vesper-pty-write` | Writes replies and the user's input to the child |
| `vesper-pty-wait` | Waits for the child and reports its status |

`FairLock` is first come, first served, so a flooding child cannot starve a frame read. Every cap
and timeout is a named constant in `PtyLimits` (64 KiB per lock hold, 1 MiB of pending output,
256 KiB of pending writes, and the exit drain and shutdown timeouts).

## Main files

| Path | What it holds |
| --- | --- |
| [`nativeMain`](../../vesper-pty/src/nativeMain/kotlin/vesper/pty): `Pty.kt` | `Pty.spawn`, `writeInput`, `writeInputWhole`, `resize`, `pauseOutput`, `resumeOutput`, `close` |
| [`nativeMain`](../../vesper-pty/src/nativeMain/kotlin/vesper/pty): `Sink.kt` | The `Sink` interface and `ExitStatus` |
| [`nativeMain`](../../vesper-pty/src/nativeMain/kotlin/vesper/pty): `SpawnOptions.kt` | `SpawnOptions` (program, arguments, directory, environment, size) and `PtySize` |
| [`nativeMain`](../../vesper-pty/src/nativeMain/kotlin/vesper/pty): `IoLoop.kt`, `Workers.kt`, `Shared.kt`, `ByteRing.kt` | The I/O loop, the three blocking workers and the queues between them |
| [`nativeMain`](../../vesper-pty/src/nativeMain/kotlin/vesper/pty): `FairLock.kt`, `PtyLimits.kt`, `PtyException.kt` | The lock, the caps and the failures |
| [`posixMain`](../../vesper-pty/src/posixMain/kotlin/vesper/pty) | `PosixChild`: `fork` and `exec` through the shim in `posix.def` |
| [`mingwMain`](../../vesper-pty/src/mingwMain/kotlin/vesper/pty) | `ConptyChild`: ConPTY through `conpty.def` |

## Depends on

[[vesper-sync]]. The cinterop definitions are in
[`vesper-pty/src/nativeInterop/cinterop`](../../vesper-pty/src/nativeInterop/cinterop) and are
compiled by the clang that ships with Kotlin/Native.

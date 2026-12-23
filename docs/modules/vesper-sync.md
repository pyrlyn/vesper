---
title: vesper-sync
tags:
  - vesper
  - module
---

# vesper-sync

System mutexes, condition variables and threads for the modules that run their own.

## Purpose

A thin layer over the system's locks and threads, bound through the cinterop definition
[`sys.def`](../../vesper-sync/src/nativeInterop/cinterop/sys.def). Waits sit in native code, so a
waiting thread does not hold up the Kotlin/Native collector.

## Main files

[`Monitor.kt`](../../vesper-sync/src/nativeMain/kotlin/vesper/sync/Monitor.kt) is the whole
module: `Monitor` (a mutex with numbered condition variables: `lock`, `unlock`, `locked`, `await`,
`signal`, `broadcast`), `startThread` and `ThreadStartException`.

## Depends on

Nothing. It has no tests of its own; [[vesper-pty]] and [[vesper-config]] exercise it.

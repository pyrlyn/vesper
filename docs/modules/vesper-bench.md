---
title: vesper-bench
tags:
  - vesper
  - module
---

# vesper-bench

The benchmark executable that produces the tables under docs/benchmarks.

## Purpose

An executable (`vesper.bench.main`) that measures the core and, on macOS and Linux, launches
reference terminals to time them on the same input. Its working directory is the repository root.

| Argument | Output |
| --- | --- |
| none, or a path | Writes the baseline table to `docs/benchmarks/baseline.md` (or the path) and prints it |
| `parser` | Prints the parser throughput table ([[parser]]) |
| `grid` | Prints the grid memory and scroll tables ([[grid]]) |
| `term` | Prints the terminal throughput table ([[term]]) |
| `write <file>` | What a reference terminal runs: writes the payload to that terminal and leaves the time in the file |

The Gradle commands are in [[Build#Benchmarks]]. [`terminals.sh`](../../vesper-bench/terminals.sh)
installs the reference terminals in a container for the Linux CI job. The Windows build launches
no reference terminal.

## Main files

[`vesper-bench/src/commonMain/kotlin/vesper/bench`](../../vesper-bench/src/commonMain/kotlin/vesper/bench): `Main.kt`, `Baseline.kt`, `Terminals.kt`, `ParserBench.kt`, `GridBench.kt`, `TermBench.kt`,
`Throughput.kt`; `Spawn.kt` per platform under `posixMain` and `mingwMain`.

## Depends on

[[vesper-harness]], [[vesper-parser]], [[vesper-grid]], [[vesper-term]] and okio.

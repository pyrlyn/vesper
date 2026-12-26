---
title: vesper-harness
tags:
  - vesper
  - module
---

# vesper-harness

Test support: fixture and golden-frame readers, the seeded fuzz runner, the baseline input and a stub terminal.

## Purpose

Shared by the tests of the other modules. Native test binaries have no resources, so tests read
the files under `tests/` through this module; Gradle passes the directory in `VESPER_TESTS_DIR`.

## Main files

All under [`vesper-harness/src/commonMain/kotlin/vesper/harness`](../../vesper-harness/src/commonMain/kotlin/vesper/harness):

| File | What it holds |
| --- | --- |
| `Fixtures.kt` | `readFixture`, `readGolden` and the golden-frame format (a `cols rows` line, then the rows) |
| `Fuzz.kt` | `fuzzCases(seed, cases, case)`: a fixed seeded corpus by default; with `VESPER_FUZZ_SECONDS` it runs for that long from a fresh seed or from `VESPER_FUZZ_SEED` |
| `Stub.kt` | `Stub`, a stand-in terminal of fixed size used by the golden frames and the baseline |
| `Baseline.kt` | `baselineInput()`, the fixed input of the baseline benchmark |

## Depends on

okio. Nothing in a shipped app depends on it except the macOS renderer bench.

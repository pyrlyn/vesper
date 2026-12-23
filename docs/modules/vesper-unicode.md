---
title: vesper-unicode
tags:
  - vesper
  - module
---

# vesper-unicode

Generated Unicode width and grapheme-cluster tables, and the one width authority.

## Purpose

Per-code-point properties from the Unicode Character Database, version 18.0.0, and the two things
the terminal needs from them: how many cells a code point or a grapheme cluster takes, and where
clusters break. The printing path of [[vesper-term]] and the [[vesper-grid]] both ask this module,
so they cannot disagree about where the cursor ends up.

## Main files

All under [`vesper-unicode/src/commonMain/kotlin/vesper/unicode`](../../vesper-unicode/src/commonMain/kotlin/vesper/unicode):

| File | What it holds |
| --- | --- |
| `Tables.kt` | The generated three-stage lookup tables. Do not edit by hand |
| `Props.kt` | The packed per-code-point record and the single lookup into the tables |
| `Width.kt` | Cells per code point and per cluster, including the cluster width under DEC private mode 2027 |
| `GraphemeState.kt` | Incremental extended-grapheme-cluster segmentation (UAX #29), fed one code point at a time |
| `UnicodeVersion.kt` | The UCD version the tables come from; only the latest ships |

## Generation

`Tables.kt` and the grapheme-break test cases are written by the `vesper.ucd` convention plugin in
[build-logic](../../build-logic/src/main/kotlin/vesper/ucd/Ucd.kt) from data files pinned by
SHA-256. `./gradlew :vesper-unicode:generateUcd` regenerates them and
`./gradlew :vesper-unicode:checkUcd` fails when the committed tables are stale. Both download
from unicode.org, so they are kept out of `check`; CI runs `checkUcd` in its own job (see
[[Build]]).

## Depends on

Nothing. Tests read `tests/unicode/GraphemeBreakTest.txt`.

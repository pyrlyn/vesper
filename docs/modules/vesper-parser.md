---
title: vesper-parser
tags:
  - vesper
  - module
---

# vesper-parser

Bulk scanner and sequence state machine that turns PTY bytes into typed actions.

## Purpose

Turns the program's output into calls on a `Handler`: `print` for a run of text, `execute` for a
C0 control, `escDispatch`, `csiDispatch`, `oscDispatch`, and streamed `dcsHook`/`dcsPut`/
`dcsUnhook` and `apcStart`/`apcPut`/`apcEnd`. It keeps no screen state.

The machine follows Paul Williams' DEC ANSI parser with the ground state and the string payload
states replaced by bulk scans, so a run of text is one `print`. Deliberate differences, listed at
the top of `Parser.kt`: input is UTF-8, APC has its own streamed state (for kitty graphics), a
string ends only on ST (OSC also on BEL), and a byte 0x80 or above inside a sequence aborts it and
is read again as text.

## Main files

All under [`vesper-parser/src/commonMain/kotlin/vesper/parser`](../../vesper-parser/src/commonMain/kotlin/vesper/parser):

| File | What it holds |
| --- | --- |
| `Parser.kt` | `Parser` and its `feed`; the payload caps `MAX_OSC_BYTES`, `MAX_DCS_BYTES`, `MAX_APC_BYTES`, `MAX_INTERMEDIATES` |
| `Handler.kt` | The `Handler` interface and the reused `Esc`, `Csi`, `Osc`, `Intermediates` objects |
| `Params.kt` | Parameters and colon sub-parameters, capped at `MAX_PARAMS` values of at most `MAX_PARAM_VALUE` |
| `Utf8.kt` | UTF-8 validation for the ground state |
| `Fuzz.kt` | The fuzz target `parserFeedIsChunkingInvariant`: any input, cut anywhere, gives the same actions |

## Depends on

Nothing in main. Tests use [[vesper-harness]] for the seeded fuzz corpus.

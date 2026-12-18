---
title: vesper-term
tags:
  - vesper
  - module
---

# vesper-term

Terminal state: screens, modes, cursor, SGR, events, selection, search, images and the frame snapshot.

## Purpose

`Terminal` is the public type: a thin shell around a [[vesper-parser]] `Parser` and the state its
actions drive. It owns both screens (each a [[vesper-grid]] `Grid`), the cursor and pen, margins,
tab stops, modes, character sets, the OSC 8 link table, shell prompt marks, inline images, the
reply queue and the polled event queue. It has no thread and no lock of its own;
[[vesper-session]] supplies both.

## Entry points

From [`Terminal.kt`](../../vesper-term/src/commonMain/kotlin/vesper/term/Terminal.kt):

| Call | Use |
| --- | --- |
| `Terminal(cols, rows, scrollback)` | A terminal of that size; the alternate screen keeps no history |
| `feed(bytes, from, to)` | Applies program output; a sequence may be split across calls |
| `updateFrame(frame)` | Copies what changed into the UI-owned `Frame`; false while synchronized output holds the picture |
| `syncHeld(now)`, `syncDeadline` | Whether mode 2026 is holding the picture, and until when |
| `pollEvent()`, `takeBell()`, `takeReplies()` | The event queue, the coalesced bell and the bytes to write back |
| `resize(cols, rows)`, `setCellSize(width, height)` | New size in cells with reflow, and the cell size in pixels that images use |
| `scrollDisplay(delta)`, `scrollToPrompt(forward)` | Moves the viewport through history or to an OSC 133 prompt |
| `selectStart`, `selectExtend`, `selectClear`, `selectionText()` | Selection by cell, word, line or block |
| `searchSet`, `searchNext`, `searchPrev`, `searchMatches()`, `searchClear` | Literal search over history and screen |
| `encodeKey`, `encodeText`, `encodePaste`, `encodeFocus`, `encodeMouse` | Input encoded for the modes the program set |
| `linkAt`, `linkUri`, `hoverLink` | OSC 8 links |
| `answerClipboard`, `denyClipboard` | The reply to an OSC 52 read |
| `viewportText()` | The viewport as one string with cell offsets, for screen readers |

## Source layout

All under [`vesper-term/src/commonMain/kotlin/vesper/term`](../../vesper-term/src/commonMain/kotlin/vesper/term). Each file starts with a comment that says why it is separate.

| Files | Topic |
| --- | --- |
| `State.kt`, `Dispatch.kt`, `OscDispatch.kt` | The handler state and the mapping from parser actions to state changes |
| `Print.kt`, `Motion.kt`, `Edit.kt`, `TabStops.kt`, `Charset.kt` | Printing with autowrap, cursor movement, erase and insert and delete, tabs, character sets |
| `Modes.kt`, `Keyboard.kt`, `Sgr.kt`, `Pen.kt` | Modes and DECRQM, key-encoding modes, SGR parsing, the current style |
| `Screen.kt`, `Resize.kt` | The two screens, saved cursors, RIS and DECSTR; resize with reflow |
| `Frame.kt`, `Damage.kt`, `Sync.kt`, `Preedit.kt` | The frame snapshot, damage from row stamps, synchronized output, input-method preedit laid over the frame |
| `Events.kt`, `Reply.kt` | The capped event queue and reply queue |
| `Links.kt`, `Prompts.kt`, `Images.kt` | OSC 8 links, OSC 133 prompt marks, image placement |
| `Selection.kt`, `Search.kt`, `Text.kt`, `ViewportText.kt` | Selection, search and plain-text views of cells |

## Tests

`ConformanceTest` replays the fixture files in `tests/fixtures/`; their format and sources are
described in [tests/README.md](../../tests/README.md). Throughput numbers are in [[term]].

## Depends on

[[vesper-parser]], [[vesper-grid]], [[vesper-input]], [[vesper-unicode]] and [[vesper-image]], all
exposed as API. Tests use [[vesper-harness]].

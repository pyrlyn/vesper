---
title: vesper-session
tags:
  - vesper
  - module
---

# vesper-session

A terminal and the child it runs under one lock: what each window or pane holds.

## Purpose

`Session` is where the terminal and the PTY meet: the [[vesper-term]] `Terminal` never sees the
PTY and the [[vesper-pty]] `Pty` never sees a grid. A host holds one `Session` per pane.

- `Session.spawn(options, scrollback, wakeup)` starts the program (the user's shell when the
  options name none) and returns the session. The default scrollback is `DEFAULT_SCROLLBACK`,
  10 000 lines.
- `wakeup` runs on a PTY thread with no lock held, at most once until the host calls `update`. It
  must only post to the host's own thread. Every other call comes from that one host thread.
- `update(frame)` copies what changed into the host's `Frame`; `pollEvent()` returns the next
  event. A clipboard read never comes out: it is answered with an empty reply.
- `key`, `text`, `paste`, `focus` and `mouse` encode input and queue it for the child.
- `resize`, `pauseOutput` and `resumeOutput` serve an interactive resize: pause, then resize once
  at the final size, then resume.
- `select…`, `search…`, `scrollDisplay`, `scrollToPrompt`, `linkAt`, `linkUri`, `hoverLink` and
  `viewportText` forward to the terminal under the lock.
- An exception inside the terminal stops this session only: `failure` holds it and the calls turn
  into no-ops. `exitStatus` is set once the child has ended and its output is in the terminal.

An example of driving a session is in [[Usage#Embedding the core]].

## Main files

[`Session.kt`](../../vesper-session/src/nativeMain/kotlin/vesper/session/Session.kt) is the whole
module. Its tests drive a Unix shell, so they run on macOS and Linux only.

## Depends on

[[vesper-term]] and [[vesper-pty]], both exposed as API.

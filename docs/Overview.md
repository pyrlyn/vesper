---
title: Overview
tags:
  - vesper
  - overview
---

# Overview

Vesper is a terminal emulator written in Kotlin. Every module is Kotlin/Native: a platform-neutral
core parses the terminal stream, keeps the screen and scrollback, and encodes input, and each
platform has its own host application that draws with the platform's graphics and text APIs and
calls the core directly. There is no C ABI and no bindings layer between the two.

It is for people who want a native terminal on macOS and Windows, and for contributors who want a
terminal core with no UI types in it. The project licence is `GPL-3.0-or-later`; the
[README](../README.md) lists the other licence options.

## Current state

There is no release. The version of the code is whatever `main` holds; the only way to run Vesper
is to build it (see [[Build]] and [[Usage]]).

| Area | State | Where |
| --- | --- | --- |
| Core: parser, Unicode tables, grid and scrollback with reflow, terminal state, input encoders, selection and search, images, PTY | Built and tested on `macosArm64`, `linuxX64` and `mingwX64` | [[Modules]] |
| macOS host | Runs the user's shell in windows, native tabs and split panes; Metal renderer with a CoreText fallback, input methods, VoiceOver text, selection, copy, find bar, prompt jumps, settings window | [[vesper-macos]] |
| Windows host | Runs the user's shell through ConPTY in windows, tabs and split panes; Direct3D 11 renderer with a DirectWrite atlas, TSF input, UI Automation text, settings dialog | [[vesper-windows]] |
| Linux host | Not built. `linuxX64` is a build and test target for the core only; a GTK host is an unapproved entry in [ideas.md](../ideas.md) | [PLAN.md](../PLAN.md) section 2 |
| OSC 8 hyperlinks in the hosts | Task T31 is marked in progress | [plan/T31/task.md](../plan/T31/task.md) |
| Desktop notifications from OSC 9 and OSC 777 | In progress (task T32): the core reports the event and the shared policy decides what to show, the hosts do not show it yet | [plan/T32/task.md](../plan/T32/task.md) |

The UI described in `docs/design/` (sidebar, command blocks, SSH and database sessions, agent,
workflows, monitor) is the design target taken from the Figma file. The hosts today are a terminal
window with tabs, panes, find and settings; the design notes are specifications, not a description
of what is built. They are listed in [[Home#Design]].

> [!note]
> `PLAN.md` keeps unchecked boxes for several tasks (T3, T17, T18, T20, T21, T33, T902) that have
> a `done.md` under `plan/`. Trust the `plan/<id>/done.md` files and the code for what is finished.

## History

The core was first written in Rust and the hosts in Swift, C# and Compose behind a C ABI. The
Kotlin/Native rewrite replaced the Rust core, and task T902 removed the other hosts and the C ABI.
That code is in the git history only. [[research]] and the notes under `docs/research/` were
written before the rewrite; their survey of other terminals still drives the design, and each
says where it predates the change.

## Relation to other pyrlyn projects

Vesper depends on no other pyrlyn repository at build or run time. Two loose ties exist:

- `docs/site.md` is the website copy for the pyrlyn project site; its header says it is copied
  to the `pyrlyn/landing` repository.
- `.github/infra.yml` configures the shared `pyrlyn/ci` scans; the workflow that reads it was
  removed, so the file is inactive ([PLAN.md](../PLAN.md) section 6).

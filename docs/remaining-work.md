---
title: Remaining work
tags:
  - vesper
  - reference
---

# Remaining work

As of 2026-12-31. Vesper is in development and has no release. 44 of the 46 cards in
[plan/](../plan/README.md) are done: the terminal core, the macOS and Windows apps, configuration,
tabs, splits and accessibility work, and CI covers Linux, Windows and macOS (see [[Overview]]). What
is left is one planned feature, checks that need a person at the machine, and decisions about the
next scope. The full history is in [PLAN.md](../PLAN.md).

## P1: before a first release

- [ ] **Check the apps by hand.** Automated tests cannot cover a real input method, a screen reader
  or the look of a real desktop. Done when these are recorded as passed: Japanese and Chinese input
  and VoiceOver on macOS; the look and feel, the input method window, Narrator and Accessibility
  Insights on Windows; one styled shell prompt; frame latency with the screen unlocked. Source:
  [T16](../plan/T16/done.md), [T17](../plan/T17/done.md), [T18](../plan/T18/done.md),
  [T27](../plan/T27/done.md), [[macos-renderer]].

## P2: next scope

- [ ] **Choose which design screens to build.** The notes under Design in [[Home]] describe a
  sidebar, command blocks, SSH and database sessions, an agent, workflows and monitoring. No card
  covers them and [roadmap.md](../roadmap.md) is empty. Done when each screen is approved, postponed
  or dropped, and the approved ones have cards. Source: [[Overview]], [[01-main-macos]].
- [ ] **Decide on packaging and signed releases.** A notarised macOS app and an MSIX package are
  ideas, not approved work. Done when the decision is recorded and, if approved, has a card. Source:
  [ideas.md](../ideas.md).

## P3: polish

- [ ] **Desktop notifications.** The core reports OSC 9 and OSC 777 events and both apps drop them.
  Done when a notification shows on macOS and Windows while the window is not active, with the text
  cleaning and rate limit from the card. Source: [T32](../plan/T32/task.md).
- [ ] **Close the hyperlink card and refresh the plan.** All four parts of
  [T31](../plan/T31/task.md) are done and the Windows tests pass, but it has no `done.md`.
  [PLAN.md](../PLAN.md) still shows T3, T17, T18, T20, T21, T33 and T902 as open. Done when the
  checkboxes match the cards.
- [ ] **Keep the toolchain current.** [PLAN.md](../PLAN.md) section 8 asks for Kotlin 2.5 before
  Gradle 10. Done when both are updated and the checks pass.

## In progress

- [#79](https://github.com/pyrlyn/vesper/pull/79) is a backup of a SonarCloud workflow; it needs a
  decision to finish or close it.

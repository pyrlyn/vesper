---
title: Vesper documentation
aliases:
  - Home
tags:
  - vesper
  - moc
---

# Vesper documentation

Vesper is a terminal emulator written in Kotlin: a Kotlin/Native core and a Kotlin/Native host
application per platform. This note is the map of the vault. The repository root is the vault;
notes live in `docs/`.

## Start here

- [[Overview]]: what the project is and what works today.
- [[Architecture]]: the modules, how bytes become pixels, and the rules between core and host.
- [[Build|Build and test]]: toolchain, the merge gate, benchmarks, CI.
- [[Usage]]: running the apps, key bindings, the config file, driving the core from code.
- [[remaining-work]]: what is left to do, by priority.

## Modules

[[Modules]] is the index. One note per module:

- Core: [[vesper-unicode]], [[vesper-parser]], [[vesper-grid]], [[vesper-input]], [[vesper-sync]],
  [[vesper-pty]], [[vesper-png]], [[vesper-image]], [[vesper-term]], [[vesper-session]]
- Configuration and shared host logic: [[vesper-config]], [[vesper-host]]
- Applications: [[vesper-macos]], [[vesper-windows]]
- Tools: [[vesper-harness]], [[vesper-bench]]

## Research

- [[research]]: the architecture report, with the comparison of terminals by pipeline stage and
  the decisions.
- Per-terminal findings with `path:line` sources:
  - [[ffi-native-ui]]: Rust core + native UI (SwiftUI / WinUI) over FFI — research findings
  - [[foot-contour]]: foot and Contour: source-level analysis for a Rust-core + native-UI terminal
  - [[kitty]]: kitty: bytes-to-pixels pipeline (source analysis)
  - [[warp]]: Warp — source-level structural analysis
  - [[wezterm-alacritty]]: WezTerm and Alacritty: source-level analysis for a Rust terminal core

## Benchmarks

- [[baseline]]: the baseline table, written by `vesper-bench`; it has no frontmatter because the
  tool rewrites the whole file.
- [[parser]]: parser throughput.
- [[grid]]: memory per scrollback row and the cost of a scrolled line.
- [[term]]: terminal throughput.
- [[macos-renderer]]: the Metal renderer.

## Design

One note per frame of the Figma file
[Modern terminal](https://www.figma.com/design/tCFCAuDJvskm2XTh0cOLcX/Modern-terminal). They
specify the target UI: components, states, and behaviour on errors and offline. The mockups call
the product Orbit; read it as Vesper. [[01-main-macos]] describes the shared layout.

- [[00-reference]]: Reference (original)
- [[01-main-macos]]: Main — macOS
- [[02-main-windows]]: Main — Windows 11
- [[03-main-linux]]: Main — Linux (GNOME)
- [[04-command-palette]]: Command palette (⌘K)
- [[05-ssh-session]]: SSH session — prod-eu-1
- [[06-database-session]]: Database — psql staging
- [[07-hosts]]: Hosts & connections
- [[08-agent-natural-language]]: AI agent — natural language
- [[09-agent-explain-error]]: AI agent — explain & fix error
- [[10-workflow-editor]]: Workflows — editor
- [[11-workflow-run]]: Workflows — run in progress
- [[12-settings-appearance]]: Settings — Appearance
- [[13-settings-keybindings]]: Settings — Keybindings
- [[14-monitor-ports]]: Monitor — Ports
- [[15-monitor-logs]]: Monitor — Logs
- [[16-split-panes]]: Split panes
- [[17-new-session-empty]]: New session — empty state
- [[18-ssh-connection-lost]]: SSH — connection lost
- [[19-main-light]]: Main — Light theme
- [[20-onboarding]]: Onboarding — first launch
- [[21-find-and-block-menu]]: Find in output & block menu
- [[22-share-block]]: Share block
- [[23-history-search]]: History — search
- [[24-settings-agent]]: Settings — AI agent
- [[25-settings-terminal-profiles]]: Settings — Terminal profiles
- [[26-settings-account-sync]]: Settings — Account & sync
- [[27-ssh-verify-host]]: SSH — verify host & passphrase
- [[28-quit-running-processes]]: Quit — running processes
- [[29-about-updates]]: About & updates
- [[30-glass-macos]]: Glass — macOS Liquid Glass
- [[31-glass-windows]]: Glass — Windows 11 Acrylic
- [[32-glass-linux]]: Glass — Linux frosted blur
- [[33-glass-macos-light]]: Glass — macOS Liquid Glass (Light)
- [[34-glass-command-palette]]: Glass — Command palette
- [[35-settings-window-material]]: Settings — Window material

## Other files

- [[site]]: website copy for the pyrlyn project site. Its frontmatter follows the site's content
  contract, so it carries no vault tags.
- [config.schema.json](config.schema.json): JSON Schema of the config file, regenerated from the
  config types.
- [docs/README.md](README.md): the plain index of this folder for readers on GitHub.

## Repository root

- [README.md](../README.md): status, how to check and run, layout, licences.
- [AGENTS.md](../AGENTS.md): hard rules, decisions and commands.
- [PLAN.md](../PLAN.md): goal, architecture, phases and CI.
- [plan/](../plan/README.md): one folder per task; a closed task has a `done.md`.
- [roadmap.md](../roadmap.md) and [ideas.md](../ideas.md): approved and unapproved future work.
- [toolchain.md](../toolchain.md): every program and library, with the reason for each.
- [tests/README.md](../tests/README.md): the conformance fixtures and their format.
- [brand/README.md](../brand/README.md): the logo files.

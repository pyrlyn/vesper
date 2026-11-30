---
status: in progress
priority: P2
complexity: 4
readiness: 90%
agent: Claude Code / claude-opus-5-5
---

# T31. OSC 8 hyperlinks on both platforms

Programs mark text as a link with OSC 8; the core keeps the link of each cell and reports a link event. Done when Ctrl+click (Cmd+click on macOS) on a linked cell opens its target through the system, the link under the pointer is underlined while the modifier is held, and the gestures neither leak a lone release to a mouse-reporting program nor leave a stale underline.

What a link may open is decided once, in the core: web (http/https with a host and no userinfo), mail (mailto with an address), or a local file or directory (a `file` URL with no host, `localhost` or this machine's name, percent-decoded to an existing path); everything else is refused, including control characters, over-long URIs and any path that could name another machine (`file:////h/s`, backslashes). A directory opens in Finder or Explorer; any other file is only revealed there, never opened or run. The core also answers the link at a cell and marks one hovered link on every cell that carries it, so a wrapped URL underlines whole.

The removed host code in `macos/` and `windows/` at eaeb20f is the reference. The execution plan is written at claim time.

Check: `./gradlew check` with core tests for the lookup, the hover mark, scrolled history, the sweep and every open-rule case, and host tests for the gestures.

Acceptance:
- [ ] The work described above is implemented in Kotlin/Native.
- [ ] Tests and the `./gradlew check` gate (plus the host tests this task names) pass.

## Execution plan

The core already numbers OSC 8 links and keeps each row's link spans (`Links.kt`, `Row.linkAt`,
`FrameRow.links`, `Terminal.linkUri`). The reference is the removed Rust `link.rs` and
`link_target.rs` (scull-ffi) and the host code at eaeb20f: `TerminalView+Links.swift`,
`LinkHover.cs` and `LinkLauncher.cs`. Slices, each one pull request:

1. **Lookup, hover and underline** (done). `vesper-term`, `vesper-session`, `vesper-host`.
   - `Terminal.linkAt(row, col)`: the link id of a viewport cell, scrolled history included.
   - `Terminal.hoverLink(id)`: from the next frame update every viewport cell carrying the link
     has `FrameCell.LINK`, across rows when it wraps. Null clears it. An id no live link has
     marks nothing, and a sweep that frees the hovered id drops the hover, so a reused id never
     underlines another link.
   - `Session.linkAt`, `linkUri` and `hoverLink` under the session's lock.
   - `QuadBuilder` draws a single underline under `LINK` cells that have none of their own.
   - Check: term tests for the lookup, the hover mark, a wrapped link, scrolled history and the
     sweep; a quad builder test for the underline.
2. **What a link may open** (done). `vesper-host` `LinkTarget.of(uri, machine)`, ported from
   `link_target.rs`: web, mail, directory or file, else refused, by the rules above. The path
   style follows the platform; okio's file system tells a directory from a file and drops a
   missing path.
   - The `file:` URL rule is `fileUrlPath`, which the Windows OSC 7 working directory now uses
     too in place of its own copy, so it also refuses a share path there.
   - Check: a test for every rule case, and a real directory, file and missing path.
3. **macOS gestures** (done). Cmd+click on a linked cell opens it through `NSWorkspace` (a directory
   opens in Finder, a file is only selected there) and is never sent to the program, its
   release included. While Cmd is held, the link under the pointer is underlined. It follows
   pointer moves, output and scrolls, and is cleared when Cmd goes up, the pointer leaves or
   the window loses the keys.
   - The state both hosts share (what the session was last told, whether a press is a link
     press) is `vesper-host` `LinkGesture`, which Windows reuses.
   - Check: host tests for the hover, the click and the release that is not leaked.
4. **Windows gestures** (done). The same with Ctrl. URIs open through `ShellExecuteW`, a directory
   is explored in Explorer, and a file is selected with `SHOpenFolderAndSelectItems`.
   - The window tracks the pane under the pointer (`WM_MOUSELEAVE` through `TrackMouseEvent`),
     so only that pane underlines; Ctrl going up or down and the window's focus re-point it.
   - Check: `ShellTest` for the hover, the click and the release that is not leaked. It runs on
     the Windows CI only; T31 closes once it passes there.

Each slice runs the gate and the Linux tests in Colima.

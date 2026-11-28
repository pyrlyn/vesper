# T21. Done

Both Kotlin/Native hosts have tabs, split panes and windows over one shared pane tree, and a
terminal that fails or exits closes only its pane.

- **Shared model (`vesper-host`, `vesper-config`), #58.**
  - `PaneTree` splits, closes, focuses and walks panes, lays one pixel surface out into
    viewports with a divider, and finds the pane under a pixel.
  - `PaneSet<T>` keeps one closeable per pane. A new pane's item is made before the tree changes,
    and closing a pane closes only its item.
  - The actions `new-tab`, `new-window`, `split-right`, `split-down`, `close-pane`, `next-pane`
    and `previous-pane`, bound to ⌘T, ⌘N, ⌘D, ⇧⌘D, ⌘W, ⌘], ⌘[ on macOS and to Ctrl+Shift with
    T, N, D, E, W, ], [ on PC. The schema is rebuilt.
- **macOS host, #59.** `PaneHostView` lays one `TerminalView` per pane out from the tree. New
  tabs are native window tabs, new windows are new windows, and the last pane closes its tab.
- **Windows host, #60.**
  - The panes are viewports of the window's one swap chain and share one glyph atlas.
  - `QuadBuilder` rebuilds its rows when a pane sharing its glyph cache grew the atlas.
  - The mouse goes to the pane under it, and a click focuses that pane.
  - Ctrl+Shift+N opens a top-level window, and the process ends with the last one.
- **Windows tabs, this slice.**
  - `vesper-host` `TabStrip` is a one-row terminal fed the tab labels, so the strip is drawn by
    the panes' renderer in their font. The selected tab is in reverse video. Titles lose their
    control characters and are cut to leave room for the other labels.
  - The strip shows once there are two tabs. A click on a label selects its tab.
  - Ctrl+Shift+T opens a tab. The last pane of a tab closes the tab, and the last tab closes the
    window. Hidden tabs keep running, are resized with the window and close when their shell
    exits.

How it was checked:

- `./gradlew check` on macOS arm64 for every slice. The mingwX64 test binaries of
  `vesper-windows`, `vesper-config`, `vesper-pty` and `vesper-host` were linked.
- The linuxX64 test binaries ran in Colima.
- Tests:
  - `PaneTreeTest` and `PaneSetTest`: splits, closes, focus order, layout and the pane under a
    pixel.
  - `SessionTest`: a failed session leaves its sibling working.
  - `QuadBuilderTest`: a builder rebuilds after another one sharing its cache grew it.
  - `TabStripTest`: label spans, the selected style, long titles, control characters and wide
    characters.
  - The macOS `PaneHostTest`: splits and layout, a child exit, and window close and ⌘T routing.
  - The Windows `RendererTest` and `ShellTest`: two panes in one target, a shell per pane, child
    exits, new windows, tabs under the strip and the last pane of a tab. They run on the Windows
    CI runner.

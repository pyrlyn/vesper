# T31. Done

Ctrl+click on Windows and Cmd+click on macOS open the target of an OSC 8 link, and the link under the
pointer is underlined while the modifier is held. Four slices, one pull request each:

- **Lookup, hover mark and underline, #71.** `Terminal.linkAt` and `hoverLink`, the same calls on
  `Session` under its lock, and the underline in `QuadBuilder`.
- **What a link may open, #72.** `vesper-host` `LinkTarget` decides it once for both hosts.
- **macOS gestures, #73.** `LinkGesture` in `vesper-host` holds the state both hosts share.
- **Windows gestures, #74.** URIs open through the shell, a directory in Explorer, and a file is only
  selected there.

How it was checked:

- The CI run of the last slice on `main`, https://github.com/pyrlyn/vesper/actions/runs/46691632622:
  `./gradlew check` passed on `windows-2025 (mingwX64)`, which ran `:vesper-windows:mingwX64Test` and with
  it `ShellTest`, and on `macos-14 (macosArm64)`.
- Tests:
  - `LinkHoverTest` and `OscTest` (`vesper-term`): the lookup, the hover mark, a wrapped link,
    scrolled history and the sweep.
  - `LinkTargetTest`, `LinkGestureTest` and `QuadBuilderTest` (`vesper-host`): every open rule, the
    release that is kept from the program, and the underline.
  - `LinkUiTest` (`vesper-macos`) and
    `ctrlUnderlinesTheLinkUnderThePointerAndCtrlClickOpensOnlyAllowedOnes` in `ShellTest`
    (`vesper-windows`): hover and click in each host.

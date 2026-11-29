# T18. Done

The Kotlin/Native Windows app has TSF text input and a UI Automation text provider per pane,
following the removed C# reference at eaeb20f. It landed in two squash commits: #63 (slices 1–2,
carrying #62) and #67 (slices 3–6, carrying #64, #65 and #66).

- **Text units, #62 in #63.** Common code in `vesper-windows`: the UI Automation text units and
  endpoints, unit boundaries over the terminal's clusters, words, lines and the whole text;
  expand, move, move an endpoint, find; the text change between two reads, and a tracker that
  reads only while a client listens.
- **Snapshot and attributes, #63.** One pane's text, caret and selection at one moment with its
  cells' styles; text attributes from those styles, get and find; a range's rectangles, the range
  under a point and the composition box.
- **UI Automation provider, #64 in #67.** A cinterop of `uiautomationcore.h` with its functions
  looked up at run time, COM objects written in Kotlin, a root fragment for the window and one
  child per pane answered from `WM_GETOBJECT`, and `ITextProvider`/`ITextRangeProvider` over a
  snapshot.
- **Events and selection, #65 in #67.** `Select` and the selection read back, attribute values
  from the frame's styles, focus changes, and focus, text and selection events raised only while
  `UiaClientsAreListening`.
- **TSF composition, #66 in #67.** A cinterop of `msctf.h`; a context owner with no text store,
  activated as Windows Terminal does; the composition read in an edit session, its clauses in the
  focused pane's preedit and the finished text sent to the program; `VK_PROCESSKEY` and a pending
  composition before other keys; the app runs without TSF when it cannot start.
- **Candidate window and finish, #67.** TSF hears `OnLayoutChange` when the text moves on resize,
  DPI change or window move while composing; a composition ends when the keys move to another
  pane or tab, and its text leaves the pane that showed it.

How it was checked:

- `./gradlew ktlintFormat check` on macOS arm64 for every slice, with the mingwX64 test binaries
  of `vesper-windows`, `vesper-config`, `vesper-pty` and `vesper-host` and the Windows executable
  linked.
- The linuxX64 test binaries ran in Colima (15 of 15).
- Full CI, including the Windows runner, passed on #63 and #67. There the Windows tests ran:
  `UiaTextTest`, `CompositionTest`, `TsfInputTest` (the context owner and sinks through their
  vtables) and `ShellTest` (a range selects and reads attributes; a preedit and its commit reach
  the focused pane and its shell; the composition box follows the pane and the DPI; a pane switch
  ends an open composition).

Not checked: a real IME's candidate window, Narrator reading and Accessibility Insights need a
human on Windows. They are the open items if either misbehaves.

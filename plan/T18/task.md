---
status: in progress
priority: P2
complexity: 5
readiness: 45%
agent: Claude Code / claude-opus-5-5
---

# T18. Windows input method and accessibility

TSF text input and a UI Automation text provider in the Kotlin/Native Windows app (T17), through the C interfaces of `msctf.h` and `uiautomationcore.h`. TSF as Windows Terminal ships it: a context owner with no text store of our own, the composition and its clauses carried in the frame, the candidate window at the cursor. UIA: one text provider per pane over a viewport read-text call, with the selection, text attributes from the frame's cell styles, and text-changed events only while a client listens. Done when CJK input and Narrator reading work.

The removed C# code in `windows/` at eaeb20f (`ScreenText`, `TextRange`, `TsfInput`, the automation peers) is the reference. The execution plan is written at claim time and split into slices of at most 500 lines.

Check: `./gradlew check` with tests for the text model, unit moves, selection and attribute mapping; a real IME, Narrator and Accessibility Insights need a human on Windows.

Acceptance:
- [ ] The work described above is implemented in Kotlin/Native.
- [ ] Tests and the `./gradlew check` gate (plus the host tests this task names) pass.

## Execution plan

The reference is the C# at eaeb20f: `ScreenText`, `TextUnits`, `TextSnapshot`, `TextAttributes`,
`TextChange` and `TextChangeTracker` in `Scull.Core`, and `TsfInput`, `TerminalTextRange` and the
automation peers in `Scull.App`. `vesper-term`'s `ViewportText` already maps text offsets to cells
and back, so it is the text every slice reads.

**Slices**, each one pull request of at most 500 lines:

1. **Text units** (done). In `vesper-windows` common code, so every runner tests it:
   - the UI Automation text units and endpoints;
   - the unit boundaries (characters as the terminal clustered them, words, lines, the whole text);
   - expand, move, move an endpoint, find;
   - the text change between two reads, and a tracker that reads only while a client listens.
2. **Snapshot and attributes** (done). Common code:
   - one pane's text, caret and selection at one moment, with its cells' styles;
   - the text attributes from the styles (colours as shown, font, weight, italic, hidden, line
     styles), get and find;
   - the geometry: a range's rectangles, the range under a point, the candidate window's box.
3. **UI Automation provider** (done).
   - A cinterop of `uiautomationcore.h`, from Zig's headers. The sysroot has no UIAutomationCore
     import library, so its functions are looked up at run time.
   - COM objects written in Kotlin.
   - A root fragment for the window and one child per pane, answered from `WM_GETOBJECT`.
   - `ITextProvider` and `ITextRangeProvider` over a snapshot. Every attribute answers "not
     supported" and `Select` is not implemented until slice 4.
4. **UI Automation events and selection.**
   - The selection both ways and the attributes.
   - Focus changes.
   - Text-changed events, raised only while `UiaClientsAreListening`.
5. **TSF composition.**
   - A cinterop of `msctf.h`.
   - A context owner with no text store, as Windows Terminal has.
   - The composition and its clauses carried into the frame's preedit, and the result sent to the
     program.
6. **TSF candidate window and finish.**
   - The candidate window at the composition or the cursor.
   - Focus and DPI changes.
   - Host tests.

Each slice runs the gate and the Linux tests in Colima. A real IME, Narrator and Accessibility
Insights need a human on Windows.

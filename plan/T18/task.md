---
status: in progress
priority: P2
complexity: 5
readiness: 90%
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
4. **UI Automation events and selection** (done).
   - The selection both ways and the attributes.
   - Focus changes.
   - Text-changed events, raised only while `UiaClientsAreListening`.

   Plan:
   - `Session.selectCells` selects a span of viewport cells, or clears for none. VoiceOver's
     setter on macOS moves to it, so both hosts share it.
   - Common code: `SelectionTracker` (the selection or caret moved) and `PaneFocusTracker` (the
     pane to announce), with tests. They follow the C# reference.
   - `UiaCore` looks up `UiaRaiseAutomationEvent`, `UiaClientsAreListening` and the reserved
     mixed value.
   - Ranges:
     - `Select` selects the range's cells.
     - `GetAttributeValue` answers from the snapshot's `TextAttributes`: unsupported, mixed or a
       value.
     - `FindAttribute` reads the client's VARIANT.
     - The pane's `TextLook` comes from the window's palette and font.
   - After each paint, the root raises focus-changed, text-changed and text-selection-changed
     for the panes, only while a client listens.
   - Check: common tests, plus a ShellTest that selects through a range, reads an attribute and
     sees the selection come back.
5. **TSF composition** (done).
   - A cinterop of `msctf.h`.
   - A context owner with no text store, as Windows Terminal has.
   - The composition and its clauses carried into the frame's preedit, and the result sent to the
     program.

   Plan:
   - Cinterop:
     - Kotlin/Native's sysroot `msctf.h` is generated from IDL and complete, except that it has
       no `ITfContextOwner`. That vtable is built by hand from the Windows SDK header (in
       microsoft/win32metadata).
     - The class ids and `GUID_PROP_COMPOSING` are in no import library here, so they are
       spelled out.
   - Common code: `CompositionTracker` and `CompositionSplit`, ported from the C# reference,
     with its tests.
   - `TsfInput`:
     - one `ComObject` with four interfaces: owner, composition sink, edit sink, edit session;
     - activated with Windows Terminal's flags;
     - the composition is read in an edit session, finished text is sent, and the rest goes to
       the focused pane's preedit;
     - if TSF cannot start, the window runs without it.
   - The window:
     - `VK_PROCESSKEY` is the IME's;
     - a pending composition is read before any other key;
     - characters are dropped while a composition is open;
     - focus goes to TSF;
     - `GetTextExt` answers the pane's composition box on screen.
   - Check: common tests, plus a Windows test that starts TSF and calls the owner and sinks
     through their vtables.
6. **TSF candidate window and finish** (done).
   - The candidate window at the composition or the cursor. `GetTextExt` already answers the
     composition box on screen (slice 5); what is left is checking it with a real IME and
     moving it when the pane scrolls or the window moves.
   - Focus and DPI changes.
   - Host tests.

   Plan:
   - `TsfInput.layoutChanged()` tells TSF through `ITfContextOwnerServices::OnLayoutChange`
     that the text moved, so the input method asks `GetTextExt` again. The window calls it when
     it is resized (which a DPI change ends with) or moved, and only while a composition is open.
   - A composition belongs to the pane it was typed in. When the keys move to another pane or
     tab, the window ends it, and the text leaves the pane that showed it, not the new one.
   - Host tests in `ShellTest`: a preedit and its commit through the window's TSF client reach
     the focused pane and its shell; the candidate box is the pane's on screen and follows the
     DPI; with COM up the window starts TSF, and moving the focus ends an open composition.
   - Left for a human on Windows: a real IME's candidate window, Narrator and Accessibility
     Insights; the acceptance boxes stay open until then.

Each slice runs the gate and the Linux tests in Colima. A real IME, Narrator and Accessibility
Insights need a human on Windows.

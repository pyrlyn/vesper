---
status: in progress
priority: P1
complexity: 1
readiness: 90%
agent: Claude Code / claude-opus-5-5
---

# T903. StarvationTest without a runner-throughput floor

`vesper.pty.StarvationTest.aFloodingChildCannotStarveAFrameRead` fails now and then on the `windows-2025 (mingwX64)` runner, which blocks unrelated PRs. On PR #62 it failed twice: "the flood fed only 398723 bytes in 2380 frames, worst wait 75.38ms" and "329794 bytes in 2267 frames, worst wait 13.34ms". The frame waits were far under the 250 ms cap; what failed is the floor `fed > MAX_PENDING_READ_BYTES` (1 MiB). The Windows flood is a `cmd.exe` `for /L` echo loop through ConPTY, which on that runner delivers about 13 KB/s, so the loop ran into its 30 s limit before the floor.

Done means the test still proves a flooding child cannot starve a frame read, but no assertion depends on how fast the runner's child and console write.

## Execution plan

1. In `vesper-pty/src/nativeTest/kotlin/vesper/pty/StarvationTest.kt`, count the frame reads that find output fed since the previous read ("raced" frames): each one took the lock between two holds of a live flood.
2. Replace the fed-bytes floor and the plain frame count with `raced >= MIN_RACED_FRAMES` (100), both as the loop's exit condition and as the assertion. Keep the frame-wait cap and the per-hold byte cap.
3. Back-pressure (the reader blocking on a full queue) stays covered by `WorkersTest`, which drains more than `2 * MAX_PENDING_READ_BYTES` and checks the queue bound.
4. Verify: `./gradlew ktlintFormat check` on macOS, `:vesper-pty:linkDebugTestMingwX64`, then the `windows-2025 (mingwX64)` CI job on the PR.

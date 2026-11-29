# T903. Done

`StarvationTest.aFloodingChildCannotStarveAFrameRead` no longer needs the flood to feed more than `MAX_PENDING_READ_BYTES`. It now needs at least 100 frame reads that found output fed since the previous read. Each such read took the lock between two holds of a live flood, and the count does not depend on how fast the runner's child and console write. The frame-wait cap (250 ms) and the per-hold cap (`MAX_LOCKED_BYTES`) are unchanged. Back-pressure stays covered by `WorkersTest`.

- PR: https://github.com/pyrlyn/vesper/pull/69, merged as `9ef7d84`.
- Local: `./gradlew ktlintFormat check` and `:vesper-pty:linkDebugTestMingwX64` passed on macOS. On macOS 764 of 795 frame reads raced the flood, worst wait 0.95 ms.
- CI on the PR: every job passed, `windows-2025 (mingwX64)` included (run 46306804222). A passing test's output is not printed in that log, so the Windows counts are not recorded here.

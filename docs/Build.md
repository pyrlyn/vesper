---
title: Build and test
tags:
  - vesper
  - guide
---

# Build and test

Every command below comes from [AGENTS.md](../AGENTS.md), the [README](../README.md), the build
files or [ci.yml](../.github/workflows/ci.yml). The full list of programs and libraries, with the
reason for each, is in [toolchain.md](../toolchain.md).

## Toolchain

| Tool | Version | Where it is pinned |
| --- | --- | --- |
| JDK (Temurin) | 21 | `mise.toml` |
| Gradle | 9.9.2, through the wrapper | `gradle/wrapper/gradle-wrapper.properties` |
| Kotlin (Multiplatform, Kotlin/Native) | 2.4.21 | `gradle/libs.versions.toml` |
| ktlint | 1.8.0, run by ktlint-gradle 14.2.0 | `gradle/libs.versions.toml` |
| Zig | 0.17.1, for Windows headers only | `mise.toml` |
| jactionlint | 2.0.2 | `mise.toml` |
| hk | 2.5.0 | `mise.toml` |
| shellcheck | 0.11.0 | `mise.toml` |
| mise | at least 2026.11.14 | `mise.toml` |

Gradle downloads the Kotlin/Native compiler into `~/.konan`. The PTY, lock and DirectX bindings
need no extra package: they are cinterop definitions compiled by the clang that ships with
Kotlin/Native.

```bash
mise install                    # JDK 21, Zig and the lint tools
mise x -- hk install --mise     # install the pre-push hook once per clone
```

## The merge gate

```bash
./gradlew check
```

This runs ktlint and the native tests of every module for the targets the machine can run. It is
offline and repeatable: the fuzz corpora run their fixed seeded cases. On macOS it also renders a
typed command and a test screen offscreen to `vesper-macos/build/reports/first-light/`.

Compiler warnings are errors in every module, and every core module uses Kotlin's explicit API
mode (see [[Modules#build-logic]]).

## Building the apps

```bash
./gradlew :vesper-macos:linkDebugExecutableMacosArm64
./gradlew :vesper-windows:linkDebugExecutableMingwX64
```

A macOS machine can link the Windows executable when Zig from `mise.toml` is installed; the
`.exe` runs only on Windows. Running the apps is covered in [[Usage]].

## Checks kept out of `check`

```bash
./gradlew :vesper-unicode:generateUcd   # regenerate the Unicode tables from the pinned data files
./gradlew :vesper-unicode:checkUcd      # fail when the committed tables are stale
VESPER_FUZZ_SECONDS=30 ./gradlew :vesper-image:macosArm64Test                    # fuzz for 30 s per corpus
VESPER_FUZZ_SEED=<seed> VESPER_FUZZ_SECONDS=600 ./gradlew :vesper-image:macosArm64Test  # rerun a failing seed
```

The Unicode tasks download from unicode.org. No coverage-guided fuzzer runs Kotlin/Native code,
so each fuzz target keeps a seeded corpus in its tests through `fuzzCases` in [[vesper-harness]].
A failing fuzz run prints the seed that reproduces it.

The config schema is checked by `SchemaTest` in [[vesper-config]]; running that module's tests
with `VESPER_WRITE_SCHEMA=1` rewrites `docs/config.schema.json` from the config types.

## Workflow lint

```bash
mise x -- jactionlint                    # lint workflows, composite actions, dependabot.yml
mise x -- jactionlint --baseline-write   # refresh the baseline after fixing findings
```

`.github/jactionlint.yaml` applies the default profile and the baseline
`.github/jactionlint-baseline.json`. `hk.pkl` runs jactionlint as a pre-push hook.

## Benchmarks

```bash
./gradlew :vesper-bench:runReleaseExecutableMacosArm64                 # rewrite docs/benchmarks/baseline.md
./gradlew :vesper-bench:runReleaseExecutableMacosArm64 --args=parser   # parser throughput table
./gradlew :vesper-bench:runReleaseExecutableMacosArm64 --args=grid     # grid memory and scroll tables
./gradlew :vesper-bench:runReleaseExecutableMacosArm64 --args=term     # terminal throughput table
```

The renderer measurements of the macOS app are run from a release build:

```bash
./gradlew :vesper-macos:linkReleaseExecutableMacosArm64
vesper-macos/build/bin/macosArm64/releaseExecutable/vesper-macos.kexe --bench-renderer
vesper-macos/build/bin/macosArm64/releaseExecutable/vesper-macos.kexe --latency
```

Results are recorded in [[baseline]], [[parser]], [[grid]], [[term]] and [[macos-renderer]]. A
claim of speed goes into a note or a commit only with a number from these tools.

## Tests and fixtures

| Path | Contents |
| --- | --- |
| `tests/fixtures/` | Conformance cases replayed by `ConformanceTest` in [[vesper-term]]; the format is in [tests/README.md](../tests/README.md) |
| `tests/harness/` | Golden frames |
| `tests/unicode/GraphemeBreakTest.txt` | The pinned Unicode grapheme-break cases |
| `tests/images/` | An image fixture |

Each host's pure logic is common code tested on every runner. The Metal renderer is tested on an
offscreen target on macOS and the Direct3D renderer on the WARP software rasteriser on Windows.
Input methods, screen readers and how a window looks are checked by a person
([PLAN.md](../PLAN.md) section 5).

## CI

[ci.yml](../.github/workflows/ci.yml) runs on pushes to `main`, on manual dispatch and once for a
pull request to `main`: when it is opened, reopened or marked ready for review. Later pushes start
nothing. Comment `/ci` or `run ci` on the pull request to run CI for its last commit
([ci-command.yml](../.github/workflows/ci-command.yml)); this needs write access. The linters run
first, then the Linux jobs, then macOS and Windows. A failed job stops the rest.

| Job | Runs |
| --- | --- |
| `jactionlint` | `jactionlint --color` |
| `ktlint` | `./gradlew ktlintCheck` |
| `macos-14 (macosArm64)`, `ubuntu-24.04 (linuxX64)`, `windows-2025 (mingwX64)` | `./gradlew check --console=plain`. The Windows job also builds `vesper-bench` and writes the baseline and terminal tables to the job summary; the Linux job times the reference terminals in a container (allowed to fail) |
| `fuzz and Unicode (linuxX64)` | `:vesper-unicode:checkUcd`, then the fuzz corpora of `vesper-parser`, `vesper-harness` and `vesper-image` with `VESPER_FUZZ_SECONDS=30` |

The `main` ruleset requires these checks by name, except `ktlint`, so renaming a job needs the
ruleset changed with it. All jobs skip while a pull request is a draft. The repository
variables `SKIP_CI_TESTS` and `MACOS_CI_DISABLED` skip the tests or the macOS build and leave a
notice in the run. Details are in [PLAN.md](../PLAN.md) section 6.

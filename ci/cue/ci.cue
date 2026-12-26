package ci

import (
	"github.com/pyrlyn/ci/pipeline"
	shared "github.com/pyrlyn/ci/steps"
)

// Gradle build of the Kotlin/Native core (PLAN.md, section 6) plus the workflow lint. The main
// ruleset requires the three `<os> (<target>)` jobs, `jactionlint` and `fuzz and Unicode (linuxX64)`
// by name (T29), so renaming a job or a matrix entry needs the ruleset changed with it.
//
// Order: the linters, then the Linux tests, then macOS and Windows. A failed job stops the rest.
// A pull request starts CI once, when it is opened or marked ready for review; drafts and later
// pushes start nothing. Comment `/ci` or `run ci` on the pull request to run it for the last commit
// (ci-command.yml). GitHub does not count such a run on the pull request, so `manual-result` copies
// its result to the commit, the required checks included.
workflows: ci: {
	name: "ci"
	on: {
		push: branches: ["main"]
		pull_request: {
			branches: ["main"]
			types:    pipeline.#PullRequestTypes
		}
		workflow_dispatch: null
	}
	permissions: contents: "read"

	// A push gets its own group: with one group for main, each newly queued run cancelled the one
	// queued before it, so a burst of merges left commits on main that CI never ran. A pull request and
	// the manual runs on its branch share a group, so a new run replaces the old one.
	concurrency: pipeline.#Concurrency & {#push: "sha", "cancel-in-progress": "${{ github.event_name != 'push' }}"}
	jobs: {
		workflows: pipeline.#Generated & {#stopRun: true}
		jactionlint: {
			if:                pipeline.#NotDraft
			"runs-on":         "ubuntu-latest"
			"timeout-minutes": 10
			permissions: {
				contents: "read"
				actions:  "write" // stop the run when this job fails
			}
			steps: [{
				uses: shared.#Actions.checkout.ref
				with: "persist-credentials": false
			}, {
				uses: pins.miseV4.ref
				with: {
					version:      "2026.11.14"
					install_args: "github:jdx/jactionlint@2.0.2"
				}
			}, {
				run: "jactionlint --color"
			}, {
				if:   "failure()"
				uses: pipeline.#Uses.stopRun
			}]
		}
		ktlint: {
			if:                pipeline.#NotDraft
			"runs-on":         "ubuntu-24.04"
			"timeout-minutes": 20
			permissions: {
				contents: "read"
				actions:  "write" // stop the run when this job fails
			}
			steps: [{
				uses: shared.#Actions.checkout.ref
				with: "persist-credentials": false
			}, {
				name: "Install tools (mise.toml)"
				uses: shared.#Actions.mise.ref
				with: {
					version: "2026.11.14"
					install: true
				}
			}, {
				uses: shared.#Actions.setupGradle.ref
			}, {
				run: "./gradlew ktlintCheck --console=plain"
			}, {
				if:   "failure()"
				uses: pipeline.#Uses.stopRun
			}]
		}
		linux: {
			name:              "ubuntu-24.04 (linuxX64)"
			needs:             ["workflows", "jactionlint", "ktlint"]
			"runs-on":         "ubuntu-24.04"
			"timeout-minutes": 60
			permissions: {
				contents: "read"
				actions:  "write" // stop the run when this job fails
			}
			defaults: run: shell: "bash"
			env: SKIP_TESTS: "${{ vars.SKIP_CI_TESTS == 'true' }}"
			steps: [{
				uses: shared.#Actions.checkout.ref
				with: "persist-credentials": false
			}, {
				name: "Install tools (mise.toml)"
				uses: shared.#Actions.mise.ref
				with: {
					version: "2026.11.14"
					install: true
				}
			}, {
				uses: shared.#Actions.setupGradle.ref
			}, {
				name: "Cache the Kotlin/Native toolchain"
				uses: shared.#Actions.cache.ref
				with: {
					path: "~/.konan"
					key:  "konan-${{ runner.os }}-${{ runner.arch }}-${{ hashFiles('gradle/libs.versions.toml') }}"
				}
			}, {
				if:   "env.SKIP_TESTS != 'true'"
				name: "Check (tests and ktlint)"
				run:  "./gradlew check --console=plain"
			}, {

				// The T3 reference terminals: Linux has packages for all but Warp, so they are installed in a
				// container and timed there, the table again to the job summary and the log. It downloads from mirrors and
				// releases outside this repository, so an outage there must not turn the build red.
				if:                  "env.SKIP_TESTS != 'true'"
				name:                "Benchmark (reference terminals)"
				"continue-on-error": true
				"timeout-minutes":   15
				run: """
					./gradlew :vesper-bench:linkReleaseExecutableLinuxX64 --console=plain
					docker run --rm -v "$PWD":/w -w /w ubuntu@sha256:6a06111c3b0a8600feadb270aec771dc239bf407b25625f93f44ab00e11f4d3c \\
					  sh vesper-bench/terminals.sh build/baseline.md | tee -a "$GITHUB_STEP_SUMMARY"

					"""
			}, {
				if:   "env.SKIP_TESTS == 'true'"
				name: "tests skipped (SKIP_CI_TESTS)"
				run:  #"echo "::notice title=SKIP_CI_TESTS::tests skipped by SKIP_CI_TESTS""#
			}, {
				if:   "failure()"
				uses: pipeline.#Uses.stopRun
			}]
		}

		// T25: the checks kept out of `./gradlew check`, which stays offline and repeatable. checkUcd
		// fails when the committed Unicode tables differ from what the pinned data files produce. The
		// fuzz smoke runs the seeded fuzz corpora of the parser, the stub and the image decoders for a
		// time budget from a fresh seed; a failure prints the VESPER_FUZZ_SEED that reproduces it.
		"fuzz-unicode": {
			name:              "fuzz and Unicode (linuxX64)"
			needs:             ["workflows", "jactionlint", "ktlint"]
			"runs-on":         "ubuntu-24.04"
			"timeout-minutes": 30
			permissions: {
				contents: "read"
				actions:  "write" // stop the run when this job fails
			}
			steps: [{
				uses: shared.#Actions.checkout.ref
				with: "persist-credentials": false
			}, {
				name: "Install tools (mise.toml)"
				uses: shared.#Actions.mise.ref
				with: {
					version: "2026.11.14"
					install: true
				}
			}, {
				uses: shared.#Actions.setupGradle.ref
			}, {
				name: "Cache the Kotlin/Native toolchain"
				uses: shared.#Actions.cache.ref
				with: {
					path: "~/.konan"
					key:  "konan-${{ runner.os }}-${{ runner.arch }}-${{ hashFiles('gradle/libs.versions.toml') }}"
				}
			}, {

				// The data files are checked against the SHA-256s in Ucd.kt, so a cache keyed on it holds
				// exactly the pinned files and spares unicode.org a download per run.
				name: "Cache the Unicode data files"
				uses: shared.#Actions.cache.ref
				with: {
					path: "vesper-unicode/build/ucd"
					key:  "ucd-${{ hashFiles('build-logic/src/main/kotlin/vesper/ucd/Ucd.kt') }}"
				}
			}, {
				name: "Unicode tables match the pinned data files"
				run:  "./gradlew :vesper-unicode:checkUcd --console=plain"
			}, {

				// Nine corpora at 30 s each; the image module's seven run one after another.
				name: "Fuzz smoke (30 s per corpus)"
				env: VESPER_FUZZ_SECONDS: "30"
				run: "./gradlew :vesper-parser:linuxX64Test :vesper-harness:linuxX64Test :vesper-image:linuxX64Test --console=plain"
			}, {
				if:   "failure()"
				uses: pipeline.#Uses.stopRun
			}]
		}
		desktop: {
			name:  "${{ matrix.os }} (${{ matrix.target }})"
			needs: ["linux", "fuzz-unicode"]
			// MACOS_CI_DISABLED moves the macOS job to Ubuntu as a no-op. `runner` overrides the label
			// `os` names: main requires the check `macos-14 (macosArm64)`, and GitHub no longer runs the
			// macos-14 image, so that job runs on macos-15 under its old name.
			"runs-on":         "${{ vars.MACOS_CI_DISABLED == 'true' && startsWith(matrix.os, 'macos') && 'ubuntu-24.04' || matrix.runner || matrix.os }}"
			"timeout-minutes": 60
			strategy: {
				"fail-fast": true
				matrix: include: [{
					os:     "macos-14"
					runner: "macos-15"
					target: "macosArm64"
					task:   "MacosArm64"
				}, {
					os:     "windows-2025"
					target: "mingwX64"
					task:   "MingwX64"
				}]
			}
			defaults: run: shell: "bash"
			env: {
				RUN:        "${{ !(vars.MACOS_CI_DISABLED == 'true' && startsWith(matrix.os, 'macos')) }}"
				SKIP_TESTS: "${{ vars.SKIP_CI_TESTS == 'true' }}"
			}
			steps: [{
				if:   "env.RUN == 'true'"
				uses: shared.#Actions.checkout.ref
				with: "persist-credentials": false
			}, {
				if:   "env.RUN == 'true'"
				name: "Install tools (mise.toml)"
				uses: shared.#Actions.mise.ref
				with: {
					version: "2026.11.14"
					install: true
				}
			}, {
				if:   "env.RUN == 'true'"
				uses: shared.#Actions.setupGradle.ref
			}, {
				if:   "env.RUN == 'true'"
				name: "Cache the Kotlin/Native toolchain"
				uses: shared.#Actions.cache.ref
				with: {
					path: "~/.konan"
					key:  "konan-${{ runner.os }}-${{ runner.arch }}-${{ hashFiles('gradle/libs.versions.toml') }}"
				}
			}, {
				if:   "env.RUN == 'true' && env.SKIP_TESTS != 'true'"
				name: "Check (tests and ktlint)"
				run:  "./gradlew check --console=plain"
			}, {

				// No machine here runs Windows, so this is where the T3 bench runs on it. The tables go to the
				// job summary rather than docs/benchmarks: a CI VM's numbers describe that run only. They go to
				// the log too, which `gh run view --log` reads without a GitHub sign-in, unlike the summary.
				if:   "env.RUN == 'true' && env.SKIP_TESTS != 'true' && matrix.target == 'mingwX64'"
				name: "Benchmark (baseline and terminal tables)"
				run: """
					./gradlew :vesper-bench:linkReleaseExecutableMingwX64 --console=plain
					bench=vesper-bench/build/bin/mingwX64/releaseExecutable/vesper-bench.exe
					"$bench" build/baseline.md | tee -a "$GITHUB_STEP_SUMMARY"
					"$bench" term | tee -a "$GITHUB_STEP_SUMMARY"

					"""
			}, {
				if:   "env.RUN == 'true' && env.SKIP_TESTS == 'true'"
				name: "tests skipped (SKIP_CI_TESTS)"
				run:  #"echo "::notice title=SKIP_CI_TESTS::tests skipped by SKIP_CI_TESTS""#
			}, {

				// The no-op job is green, so without a notice nothing in the run says macOS was not built.
				if:   "vars.MACOS_CI_DISABLED == 'true' && startsWith(matrix.os, 'macos')"
				name: "macOS skipped (MACOS_CI_DISABLED)"
				run:  #"echo "::notice title=MACOS_CI_DISABLED::macOS build and tests skipped by MACOS_CI_DISABLED""#
			}]
		}
		"manual-result": pipeline.#ManualResult & {
			needs: ["workflows", "jactionlint", "ktlint", "linux", "fuzz-unicode", "desktop"]
			with: required: "jactionlint=jactionlint\nubuntu-24.04 (linuxX64)=linux\nfuzz and Unicode (linuxX64)=fuzz-unicode\nmacos-14 (macosArm64)=desktop\nwindows-2025 (mingwX64)=desktop\n"
		}
	}
}

package ci

import "github.com/pyrlyn/ci/pipeline"

pipeline.#Project

// Actions that only this repository uses; the common ones are in github.com/pyrlyn/ci/steps.
pins: {
	miseV4: {repo: "jdx/mise-action", sha: "c2a87611a18de5b3828c5652fe268e992400cb5c", tag: "v4.3.0"}
}

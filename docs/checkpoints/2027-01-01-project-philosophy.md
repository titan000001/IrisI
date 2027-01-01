# January 1, 2027 · Project philosophy

The user requested a detailed guide that future agents can use to understand IrisI and implement features consistently.

Added [PROJECT_PHILOSOPHY.md](../../PROJECT_PHILOSOPHY.md) at the repository root and linked it from `AGENTS.md` and `GOAL.md`. The guide derives durable principles from the engineering rules, roadmap, salvage and merge records, existing UI tokens, and user feedback. It covers capture integrity, manual control during recording, zoom, stable composition, capability discovery, color and LUT behavior, accessibility, architecture, ownership, performance, recovery, evidence, and feature review.

The document distinguishes established engineering requirements from derived design guidance. Changing implementation status and test results remain in the checkpoints. It makes no new production-readiness or hardware-verification claim. Existing application changes remain in progress and require their own qualification.

Verification of this documentation pass found all 11 relative links in the guide resolve. `git diff --check -- AGENTS.md GOAL.md` passed. The first sandboxed build could not download the Gradle wrapper because network access was denied. Retrying with the installed Gradle cache succeeded.

`./gradlew assembleDebug` returned `BUILD SUCCESSFUL in 1m 28s`, with `157 actionable tasks: 11 executed, 146 up-to-date`. No APK was installed or published as part of this documentation pass. No device or media operations were performed for this request.

Keep [the checkpoint index](../CHECKPOINT.md), dated camera qualification records, and the full test suite as the source for current implementation work. This philosophy document supplies intent and decision criteria.

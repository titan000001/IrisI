# IrisI test branch and release agent

Paste this assignment into a coding agent with this checkout, GitHub access and the Android SDK. For the existing beta, start with step 1 and reuse the verified branch, tag and APK. Never republish an existing tag.

> Read AGENTS.md and this file. Preserve the complete IrisI camera update from the v1.1.0 base. Publish the reviewed changes on a separate testing branch and upload a signed GitHub prerelease for testing. Run [FULL_TEST_SUITE.md](FULL_TEST_SUITE.md) on the exact APK. Drive every applicable case you have permission and equipment to run, write the evidence report, then return the report and a short release decision in chat. Leave main and existing releases untouched. Only dedicated synthetic Android emulators are authorized by default. Do not use a phone, even if ADB discovers one, without explicit authorization for that device and capture.

## 1. Identify the candidate

- From the repository root run `git status --short --branch`, `git remote -v`, `git log -1 --oneline`, `git diff HEAD --stat`, `git ls-remote --heads --tags origin` and `gh release list --repo titan000001/IrisI`. Verify origin is `titan000001/IrisI`. Review both staged and unstaged diffs and new files. Keep all related user changes. Protect pre-existing work unrelated to the release.
- The initial candidate is `testing/iris1-camera-logic`, `v1.1.1-beta.1`, `dev.iris.one` version code 3, from `5641c0e`. For an existing remote candidate fetch and verify its commit, tag and API asset digest. If unchanged, skip creation and use the existing release. Do not check out over a dirty tree.
- For a new candidate use `git switch -c testing/iris1-camera-logic` from the intended base with the local changes intact. When that name already belongs to different work, use an unused testing branch and a new prerelease version with a higher code. Never force-push or move tags. Do not merge.

## 2. Build and sign

Use PowerShell from the project root, a compatible JDK and the installed SDK. Reuse the local homes when present. Run the debug gate after each change and keep its exact summary.

```powershell
if (Test-Path .gradle-home) { $env:GRADLE_USER_HOME = (Resolve-Path .gradle-home).Path }
if (Test-Path .android) { $env:ANDROID_USER_HOME = (Resolve-Path .android).Path }
./gradlew assembleDebug
if ($LASTEXITCODE) { throw 'Debug build failed' }
python scripts/iris_qa.py
if ($LASTEXITCODE) { throw 'Host QA failed. Inspect build/iris-qa' }
```

Use the authorized signing environment for `IRIS_KEYSTORE_PATH`, `IRIS_KEYSTORE_PASSWORD`, `IRIS_KEY_ALIAS` and `IRIS_KEY_PASSWORD`. Keep credentials out of source, arguments, logs and reports. Verify the APK with the installed SDK's `apksigner verify --print-certs` and `aapt dump badging`. Check the package, non-debuggable status, version and SHA-256 of the signer against a verified previous GitHub release. If signing fails, report the blocker and keep the branch ready for review. Never substitute an unsigned or debug APK for a signed update.

```powershell
./gradlew :app:assembleRelease --no-daemon
if ($LASTEXITCODE) { throw 'Release build failed' }
$tag = 'v1.1.1-beta.1'
$branch = 'testing/iris1-camera-logic'
$repo = 'titan000001/IrisI'
$dir = New-Item -ItemType Directory -Force -Path "build/publish/$tag"
$name = "IrisI-$tag.apk"
$apk = Join-Path $dir.FullName $name
Copy-Item -LiteralPath app/build/outputs/apk/release/app-release.apk -Destination $apk
$sha = (Get-FileHash -LiteralPath $apk -Algorithm SHA256).Hash.ToLowerInvariant()
"$sha  $name" | Set-Content -Encoding ascii -LiteralPath "$apk.sha256"
```

## 3. Push just the test branch

Stage the reviewed app, camera, rendering, UI, unit tests, wrapper corrections, QA scripts and documentation by path. Exclude build outputs, signing files, SDK paths, private media, emulator state, logs and local configuration. Inspect `git diff --cached --check`, `git diff --cached --stat` and `git diff --cached`. Check for missed files. Stop on command errors. Confirm the current branch is exactly the test branch before committing.

```powershell
if ((git branch --show-current) -ne $branch) { throw 'Wrong branch' }
git commit -m 'Prepare IrisI camera logic beta and automated QA handoff'
if ($LASTEXITCODE) { throw 'Commit failed' }
$commit = git rev-parse HEAD
git push -u origin "HEAD:refs/heads/$branch"
if ($LASTEXITCODE) { throw 'Push failed' }
if ((git ls-remote origin "refs/heads/$branch").Split()[0] -ne $commit) { throw 'Remote mismatch' }
```

## 4. Publish, test and return the report

1. Write `notes.md` in the ignored publish directory. Include the commit, changes, install guidance, limitations, SHA-256, test priorities and links to both QA documents at the commit. Identify unverified hardware paths. Confirm the tag is unused. Use the tested binary without rebuilding it.

   ```powershell
   gh release create $tag $apk "$apk.sha256" --repo $repo --target $commit --prerelease --latest=false --title "IrisI $tag" --notes-file (Join-Path $dir.FullName 'notes.md')
   if ($LASTEXITCODE) { throw 'Publication failed' }
   gh release view $tag --repo $repo --json url,isDraft,isPrerelease,assets,targetCommitish
   git ls-remote origin "refs/tags/$tag" "refs/heads/$branch"
   ```

2. Verify the tag resolves to the pushed commit, the release is published as a prerelease, the stable latest release is unchanged and the downloaded APK matches both checksum and signing certificate. If an existing release differs, stop publication and report the discrepancy.
3. Run [the full suite](FULL_TEST_SUITE.md). For an existing candidate, download both assets into a fresh run directory using `gh release download`. Verify them before installing. Return the GitHub branch, commit, release, APK, checksum, build results, coverage counts, report link, critical findings and exact remaining device tests. Keep private evidence local. Do not publish reports or personal data without permission.

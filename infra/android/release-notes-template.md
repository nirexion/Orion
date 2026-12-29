# Orion Android Release v<VERSION_NAME> (Build <VERSION_CODE>)

- **Package:** `com.nirexion.orion`
- **Minimum SDK:** API 26 (Android 8.0) | **Target SDK:** API 36 (36.1)
- **Commit:** `<GIT_SHA>`

## Highlights
- <User-facing change 1>
- <User-facing change 2>

## Security & Reliability
- <Security or stability note>

## Verification Artifacts
- `Orion-release.apk` (SHA-256: `<SHA256>`)
- `Orion-release.aab` (SHA-256: `<SHA256>`)

## Rollback Plan
If a crash or regression is detected after release:
1. Halt staged rollout in Google Play Console immediately.
2. Promote the previous verified release bundle (`versionCode - 1`) or re-publish the prior GitHub Release tag as `latest`.
3. For backend-triggered issues, roll back Cloud Run traffic via `./infra/cloud-run/rollback.sh prod <PREVIOUS_REVISION>`.

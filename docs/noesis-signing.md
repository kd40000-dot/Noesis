# Noesis signing and channels

Use the full flavor. Select a channel with `-PnoesisChannel=production` or `-PnoesisChannel=development` (production default). Release application IDs are `io.github.kd40000_dot.noesis` and `io.github.kd40000_dot.noesis.dev`; local debug builds add `.debug` and are test-only.

## Owner-controlled permanent keys

Generate two independent private release keystores on a trusted local machine with JDK keytool (or Android Studio). Use strong unique passwords. For example, run each command separately and answer the password prompts locally:

```sh
keytool -genkeypair -v -keystore noesis-dev.p12 -storetype PKCS12 -alias noesis-dev -keyalg RSA -keysize 3072 -validity 10000
keytool -genkeypair -v -keystore noesis-production.p12 -storetype PKCS12 -alias noesis-production -keyalg RSA -keysize 3072 -validity 10000
```

With PKCS12 use the same password for the key and store. Make encrypted offline backups of both keystores and securely retain the passwords. Never commit a key, password, or base64-encoded keystore; never paste these in chat. Base64 is not encryption.

Inspect each certificate locally with `keytool -list -v -keystore noesis-dev.p12 -alias noesis-dev` (and the corresponding production file). Record its SHA-256 fingerprint. The two fingerprints must differ. Never replace a provisioned key for routine updates.

## GitHub configuration

Create environments named `noesis-development` and `noesis-production` in repository Settings → Environments. Restrict deployments to the trusted integration branch and require review for production where available. In each environment configure its own secrets:

| Secret | Value |
|---|---|
| KEYSTORE_BASE64 | Base64 of the corresponding private keystore, entered directly into GitHub |
| STORE_PASSWORD | Keystore password |
| KEY_ALIAS | Corresponding alias |
| KEY_PASSWORD | Private key password |

Also add environment variable `CERT_SHA256` with that channel's public signing certificate fingerprint (colons allowed). Linux base64 example: `base64 -w0 noesis-dev.p12`; use a trusted local clipboard, clear it afterward, and avoid logs or shell history containing secrets. The signing job decodes only on the runner, deletes the temporary key and signs the previously compiled APK using Android apksigner. No Gradle invocation receives signing secrets in CI.

The consolidated Noesis CI workflow is `.github/workflows/noesis_baseline.yml`. On the trusted default branch `rebuild/main`, ordinary pushes run focused Linux tests; a version increment automatically runs full Linux validation and builds, aligns, signs, verifies and publishes one universal development APK. Build-system/API changes also trigger full Linux validation, but do not publish an already-released version. The signing job receives only the checked exact unsigned artifact, with source metadata and SHA-256, and never invokes Gradle. A separate contents-write job publishes the verified artifact; it rejects existing tags and non-increasing version codes. Existing permanent signing environments, keys, certificate pins and application IDs are unchanged.

Manual dispatch of Noesis CI offers **focused**, **full** and **candidate** modes plus channel selection. Full runs the complete Linux app and API tests, Android lint, Kotlin style checks and an unsigned universal build without signing. Candidate always runs full validation and signs only after success; publish is explicitly opt-in. Production is manual only and requires its own provisioned environment. A private signed candidate with an existing version is test-only; increment the version for normal distribution. Do not install unsigned artifacts or use the inherited upstream publishing workflows. The old separate signed-candidate workflow is retired to avoid a second path that bypasses validation.

All release ABIs use base versionCode + 400000000. Ordinary internal unsigned candidate artifacts use the .apk.unsigned suffix. Published universal APK assets include SHA256SUMS.txt and release-metadata.json.

## Local builds

Release signing accepts four environment variables for the selected channel: `NOESIS_PROD_KEYSTORE_PATH`, `NOESIS_PROD_STORE_PASSWORD`, `NOESIS_PROD_KEY_ALIAS`, `NOESIS_PROD_KEY_PASSWORD`, or corresponding `NOESIS_DEV_*` values. Partial configurations fail. No public fallback key is used; without credentials the release output is unsigned and must never be distributed.

Local test build: `./gradlew :AnkiDroid:assembleFullDebug -PnoesisChannel=development`. Release build after provisioning: `./gradlew :AnkiDroid:assembleFullRelease -PnoesisChannel=development -Duniversal-apk=true --no-daemon --no-configuration-cache`. No keys are provisioned by this guide.


## Validation and release policy

Focused pushes: compile debug test sources, Kotlin source/test formatting and targeted native regression tests (all Noesis tests, both typed-answer paths, browser and note editor, analytics). Full Linux: all application and standalone API unit tests, Android lint and one universal release assembly, with native package identity verification. Automatic new-version and manual candidate signing require the full gate. No production key is needed for routine development.

The upstream cross-platform unit, emulator and broad code-quality workflows remain manually dispatchable, including the standard and 16 KB emulator configurations. Run them deliberately for major architectural changes and before production/stable publication; investigate failures rather than treating a passing Linux gate as equivalent to full cross-platform coverage. They are no longer parallel push triggers. The active branch is allowed to write Gradle caches; the consolidated workflow caches the Robolectric SDK artifacts actually used, instead of forcing downloads of every SDK before each build. Maven availability can still block tests.

The full validation gate has not yet been exercised under the new workflow. Offline APK signing and alignment require a real first signed-candidate run to verify compatibility with the pinned certificate and device upgrade behavior. No release version changed in the architecture update.

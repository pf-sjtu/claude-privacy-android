# Build and test

Use Linux or WSL with Bash, JDK 17, the Android SDK command-line tools, OpenSSL, curl, unzip and GNU coreutils. Install Android API 35 and Android Build Tools 35.0.0. The APK still targets Android 11/API 30.

```bash
sdkmanager "platforms;android-35" "build-tools;35.0.0"
bash build.sh dist/ClaudePrivacy-ci.apk
```

Set `ANDROID_HOME` to the SDK directory if your environment does not already define it. The script verifies the SHA-256 of the Xposed API 82 compile-only JAR from the Liferay mirror. You can point `XPOSED_API_JAR` at the same verified binary for an offline build. The script compiles the module, runs the `*Test.java` JVM test programs, and verifies APK alignment, signature, launcher, adaptive icon files, legacy Xposed entry, Claude-only scope, and the explicit Android backup opt-out. The device instrumentation sources under `tests/` are separate from both the APK and the JVM tests.

The one-argument build uses a disposable signing key. The APK can be installed for testing on a fresh setup. Android requires the signature of an installed app to match for an in-place update, so CI APKs cannot upgrade one another or an installation signed with your key.

To build a series of locally upgradable APKs, choose a PKCS12 file outside the repository and protect it with a unique password. The script uses alias `claude-privacy` and prompts on standard input if the password is absent from the environment.

```bash
bash build.sh dist/ClaudePrivacy-local.apk /secure/path/claude-privacy.p12
```

Retain the same key and increase `android:versionCode` for later local versions. Local builds read the version from `AndroidManifest.xml`. CI can provide `CLAUDE_PRIVACY_VERSION_CODE` and `CLAUDE_PRIVACY_VERSION_NAME`. The build renders the APK manifest and the module's compiled coverage version from the same values, then checks the resulting APK version.

## Automatic public releases

Pushes to `main` run the tests, build a release APK and verify the signing certificate before publishing an APK and `SHA256SUMS` to GitHub Releases. Branch and PR builds and manual workflow dispatches only upload temporary test builds.

The release workflow calculates Android `versionCode` as `31 + GITHUB_RUN_NUMBER` and the displayed version as `1.9.(versionCode - 10)`. A rerun gets the same version. Non-release runs can leave gaps. Do not reset the version counter or change the workflow path without first comparing the highest published Android version code.

The repository uses a persistent public-release PKCS12 key with alias `claude-privacy`. Configure the base64-encoded keystore and password as the `CLAUDE_PRIVACY_RELEASE_KEY_B64` and `CLAUDE_PRIVACY_RELEASE_KEY_PASSWORD` Actions secrets. Store the lower-case certificate SHA-256 digest as the `CLAUDE_PRIVACY_RELEASE_CERT_SHA256` repository variable. Keep an offline backup of the release key, and keep personal device signing keys, files and captures outside Git.

The publisher uses the exact source commit for its tag. A successful rerun validates the existing tag and assets. An incomplete existing release fails visibly for maintainer review. A superseded main commit is not promoted. Public releases and locally signed APKs form separate Android update chains.

# Build and test

Use Linux or WSL with Bash, JDK 17, the Android SDK command-line tools, OpenSSL, curl, unzip and GNU coreutils. Install Android API 35 and Android Build Tools 35.0.0. The APK still targets Android 11/API 30.

```bash
sdkmanager "platforms;android-35" "build-tools;35.0.0"
bash build.sh dist/ClaudePrivacy-ci.apk
```

Set `ANDROID_HOME` to the SDK directory if your environment does not already define it. The script verifies the SHA-256 of the Xposed API 82 compile-only JAR from the Liferay mirror. You can point `XPOSED_API_JAR` at the same verified binary for an offline build. The script compiles the module, runs the `*Test.java` JVM test programs, and verifies APK alignment, signature, launcher, adaptive icon files, legacy Xposed entry, and Claude-only scope. The device instrumentation sources under `tests/` are separate from both the APK and the JVM tests.

The one-argument build uses a disposable signing key. The APK can be installed for testing on a fresh setup. Android requires the signature of an installed app to match for an in-place update, so CI APKs cannot upgrade one another or an installation signed with your key.

To build a series of locally upgradable APKs, choose a PKCS12 file outside the repository and protect it with a unique password. The script uses alias `claude-privacy` and prompts on standard input if the password is absent from the environment.

```bash
bash build.sh dist/ClaudePrivacy-local.apk /secure/path/claude-privacy.p12
```

Retain the same key and increase `android:versionCode` for later versions. GitHub Actions uses the one-argument build and publishes only the APK and checksum as temporary workflow artifacts. Keep signing keys, real-device logs, personal files and test captures outside Git.

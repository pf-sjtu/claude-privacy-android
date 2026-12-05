#!/usr/bin/env bash
set -euo pipefail

module="$(cd "$(dirname "$0")" && pwd)"
export LC_ALL=C.UTF-8

case "$#" in
    1|2)
        output="$1"
        key="${2:-}"
        android_sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}"
        : "${android_sdk:?Set ANDROID_HOME to the Android SDK directory}"
        sdk="$android_sdk/platforms/android-35/android.jar"
        tool_dir="$android_sdk/build-tools/35.0.0"
        aapt="$tool_dir/aapt"
        zipalign="$tool_dir/zipalign"
        dexer=("$tool_dir/d8")
        signer=("$tool_dir/apksigner")
        api="${XPOSED_API_JAR:-}"
        ;;
    4)
        # Compatibility for existing local installations with the older ARM64 toolchain.
        project="$(cd "$module/../.." && pwd)"
        sysroot="$project/tmp/privacy-probe/sysroot/usr"
        api="$1"
        dexer=(java -cp "$2" com.android.tools.r8.D8)
        output="$3"
        key="$4"
        sdk="$sysroot/lib/android-sdk/platforms/android-23/android.jar"
        ziproot="$project/tmp/claude-xlua-control-20261205/zipalign/extracted"
        aapt="$sysroot/bin/aapt"
        zipalign="${ZTE_APK_ZIPALIGN:-$ziproot/usr/bin/zipalign}"
        zopfli="$(find "$ziproot" -name 'libzopfli.so.1*' -printf '%h\n' | sort -u | paste -sd ':')"
        export LD_LIBRARY_PATH="$sysroot/lib/aarch64-linux-gnu/android:$sysroot/lib/aarch64-linux-gnu:$zopfli${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
        signer=(java -cp "$sysroot/share/java/apksigner.jar:$sysroot/share/java/apksig.jar" com.android.apksigner.ApkSignerTool)
        ;;
    *)
        printf 'Usage: bash build.sh OUTPUT.apk [LOCAL-KEY.p12]\n' >&2
        exit 2
        ;;
esac

if [[ -e "$output" ]]; then
    printf 'Output already exists: %s\n' "$output" >&2
    exit 2
fi
if [[ ! -r "$sdk" || ! -x "$aapt" || ! -x "$zipalign" ]]; then
    printf 'Android SDK platform or build-tools missing. See docs/BUILD.md.\n' >&2
    exit 2
fi

mkdir -p "$module/.build" "$(dirname "$output")"
work="$(mktemp -d "$module/.build/build.XXXXXX")"
trap 'rm -rf -- "$work"' EXIT
if [[ -z "$api" ]]; then
    api="$work/xposed-api-82.jar"
    curl --fail --silent --show-error --location --max-time 60 \
        --proto '=https' --proto-redir '=https' \
        https://repository-cdn.liferay.com/nexus/content/repositories/gradle-plugins/de/robv/android/xposed/api/82/api-82.jar \
        --output "$api"
fi
api_sha256='f48c635f1c7469fdec0e00ad2ea0b7a6b2f5b55065784a35b7ca3a84615e8e25'
if ! printf '%s  %s\n' "$api_sha256" "$api" | sha256sum --check --status; then
    printf 'Xposed API 82 JAR is missing or failed SHA-256 verification.\n' >&2
    exit 2
fi

if [[ -z "$key" ]]; then
    key="$work/ci-test-key.p12"
    ZTE_CLAUDE_PRIVACY_SIGN_PASS="$(openssl rand -hex 24)"
    subject='CN=Claude Privacy CI Test Build'
else
    if [[ -z "${ZTE_CLAUDE_PRIVACY_SIGN_PASS:-}" ]]; then
        IFS= read -rs ZTE_CLAUDE_PRIVACY_SIGN_PASS
    fi
    ZTE_CLAUDE_PRIVACY_SIGN_PASS="${ZTE_CLAUDE_PRIVACY_SIGN_PASS%$'\r'}"
    : "${ZTE_CLAUDE_PRIVACY_SIGN_PASS:?A local signing password is required}"
    subject='CN=Local Claude Privacy'
fi
export ZTE_CLAUDE_PRIVACY_SIGN_PASS

mkdir "$work/classes" "$work/tests" "$work/dex"
manifest="$module/AndroidManifest.xml"
source_code="$(sed -nE 's/.*android:versionCode="([0-9]+)".*/\1/p' "$manifest")"
source_name="$(sed -nE 's/.*android:versionName="([0-9.]+)".*/\1/p' "$manifest")"
version_code="${CLAUDE_PRIVACY_VERSION_CODE:-$source_code}"
version_name="${CLAUDE_PRIVACY_VERSION_NAME:-$source_name}"
if [[ ! "$version_code" =~ ^[1-9][0-9]{0,9}$ || "$version_code" -gt 2100000000
    || ! "$version_name" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
    printf 'Invalid Android module version.\n' >&2
    exit 2
fi
sed -E "s/android:versionCode=\"[0-9]+\"/android:versionCode=\"$version_code\"/; s/android:versionName=\"[0-9.]+\"/android:versionName=\"$version_name\"/" \
    "$manifest" > "$work/AndroidManifest.xml"
cat > "$work/BuildVersion.java" <<EOF
package dev.phoneroot.claudeprivacy;
final class BuildVersion {
    private BuildVersion() {}
    static final int CODE = $version_code;
}
EOF
sources=("$module"/src/dev/phoneroot/claudeprivacy/*.java)
tests=("$module"/tests/dev/phoneroot/claudeprivacy/*Test.java)
javac --release 8 -Xlint:-options -classpath "$sdk:$api" -d "$work/classes" "${sources[@]}" "$work/BuildVersion.java"
javac --release 8 -Xlint:-options -classpath "$work/classes:$sdk:$api" -d "$work/tests" "${tests[@]}"
for test in "${tests[@]}"; do
    class="$(basename "$test" .java)"
    java -classpath "$work/classes:$work/tests:$sdk:$api" "dev.phoneroot.claudeprivacy.$class" "$work"
done
jar cf "$work/classes.jar" -C "$work/classes" .
"${dexer[@]}" --release --min-api 30 --lib "$sdk" \
    --classpath "$api" --output "$work/dex" "$work/classes.jar"

"$aapt" package -M "$work/AndroidManifest.xml" -S "$module/res" -A "$module/assets" \
    -I "$sdk" -F "$work/unsigned.apk"
(cd "$work/dex" && "$aapt" add "$work/unsigned.apk" classes.dex)
"$zipalign" -f 4 "$work/unsigned.apk" "$work/aligned.apk"

if [[ ! -e "$key" ]]; then
    keytool -genkeypair -keystore "$key" -storetype PKCS12 -alias claude-privacy \
        -storepass:env ZTE_CLAUDE_PRIVACY_SIGN_PASS -keyalg RSA -keysize 3072 -validity 7300 \
        -dname "$subject" -noprompt
fi
"${signer[@]}" sign --ks "$key" \
    --ks-key-alias claude-privacy --ks-pass env:ZTE_CLAUDE_PRIVACY_SIGN_PASS \
    --min-sdk-version 30 --v1-signing-enabled false --v2-signing-enabled true \
    --out "$work/signed.apk" "$work/aligned.apk"
"${signer[@]}" verify --verbose --print-certs \
    --min-sdk-version 30 --max-sdk-version 30 "$work/signed.apk"
"$zipalign" -c 4 "$work/signed.apk"
bash "$module/tests/verify-apk.sh" "$aapt" "$work/signed.apk"
badging="$("$aapt" dump badging "$work/signed.apk")"
grep -Fq "versionCode='$version_code' versionName='$version_name'" <<< "$badging"
"$aapt" dump permissions "$work/signed.apk"
cp "$work/signed.apk" "$output"
sha256sum "$output"

#!/usr/bin/env bash
set -euo pipefail

aapt="$1"
apk="$2"
entry='dev.phoneroot.claudeprivacy.GuardEntry'
panel='dev.phoneroot.claudeprivacy.PrivacyActivity'

check() {
    if ! grep -Fq -- "$1" <<< "$2"; then
        printf 'APK packaging check failed: %s\n' "$1" >&2
        exit 1
    fi
}

badging="$("$aapt" dump badging "$apk")"
check "launchable-activity: name='$panel'" "$badging"
icon_v26='res/mipmap-anydpi-v26/privacy_icon.xml'
icon_v33='res/mipmap-anydpi-v33/privacy_icon.xml'
if ! grep -Eq "^application: .*icon='res/mipmap-anydpi-v(26|33)/privacy_icon\.xml'" <<< "$badging"; then
    printf 'APK application must select the adaptive launcher icon.\n' >&2
    exit 1
fi
check "E: adaptive-icon" "$("$aapt" dump xmltree "$apk" "$icon_v26")"
check "E: monochrome" "$("$aapt" dump xmltree "$apk" "$icon_v33")"
manifest="$("$aapt" dump xmltree "$apk" AndroidManifest.xml)"
if ! grep -Eq '^[[:space:]]+A: android:allowBackup\(0x01010280\)=\(type 0x12\)0x0([[:space:]]|$)' <<< "$manifest"; then
    printf 'APK application must explicitly disable Android backup.\n' >&2
    exit 1
fi
for metadata in xposedmodule xposedminversion xposeddescription xposedscope; do
    check "\"$metadata\"" "$manifest"
done
if [[ "$(unzip -p "$apk" assets/xposed_init)" != "$entry" ]]; then
    printf 'APK must contain exactly the legacy Claude hook entry.\n' >&2
    exit 1
fi
scope="$("$aapt" dump --values resources "$apk" | awk '/array\/claude_scope: <bag>/ {getline; print; getline; print}')"
check 'Count=1' "$scope"
check '"com.anthropic.claude"' "$scope"
printf 'APK launcher, adaptive icons, and Claude-only legacy Xposed metadata verified.\n'

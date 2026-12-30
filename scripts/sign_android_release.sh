#!/bin/zsh
set -euo pipefail

# 使用旧 Debug 证书和新 release 证书共同签名，生成可覆盖旧版本的过渡 APK。
# Android 9 及以上使用新证书，Android 8.x 仍由旧证书提供 v2 签名。

if [[ $# -lt 2 ]]; then
  print -u2 "用法：$0 <输入 APK> <输出 APK>"
  exit 1
fi

input_apk="$1"
output_apk="$2"
key_dir="${ATTENDANCE_KEY_DIR:-$HOME/Documents/Keys/AttendanceTool}"
release_keystore="${ATTENDANCE_RELEASE_KEYSTORE:-$key_dir/attendance-release.jks}"
lineage="${ATTENDANCE_RELEASE_LINEAGE:-$key_dir/attendance-release-lineage.bin}"
debug_keystore="${ATTENDANCE_DEBUG_KEYSTORE:-$HOME/.android/debug.keystore}"
debug_password="${ATTENDANCE_DEBUG_KEYSTORE_PASSWORD:-android}"
release_password="${ATTENDANCE_RELEASE_KEYSTORE_PASSWORD:-}"
if [[ -z "${release_password}" ]]; then
  release_password="$(security find-generic-password \
    -a attendance-release \
    -s AttendanceToolReleaseKeystore \
    -w)"
fi

sdk_root="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/Library/Android/sdk}}"
apksigner="$sdk_root/build-tools/37.0.0/apksigner"
if [[ ! -x "${apksigner}" ]]; then
  print -u2 "找不到 apksigner：${apksigner}"
  exit 1
fi

JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}" \
  "${apksigner}" sign \
  --in "${input_apk}" \
  --out "${output_apk}" \
  --ks "${debug_keystore}" \
  --ks-key-alias androiddebugkey \
  --ks-pass "pass:${debug_password}" \
  --key-pass "pass:${debug_password}" \
  --next-signer \
  --ks "${release_keystore}" \
  --ks-key-alias attendance-release \
  --ks-pass "pass:${release_password}" \
  --key-pass "pass:${release_password}" \
  --lineage "${lineage}" \
  --rotation-min-sdk-version 28 \
  --v1-signing-enabled true \
  --v2-signing-enabled true \
  --v3-signing-enabled true

JAVA_HOME="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}" \
  "${apksigner}" verify --verbose --print-certs "${output_apk}" >/dev/null
print "signed=${output_apk}"

# 考勤统计 Android 原生版

Android 版使用 Kotlin + Jetpack Compose，Excel 解析和考勤计算全部在本机完成，不依赖在线服务。

## 环境

- Android Studio 2026.2 或兼容版本
- JDK 17（可直接使用 Android Studio 自带 JBR）
- Android SDK Platform 37.1
- Android SDK Build-Tools 37.0.0
- 最低支持 Android 8（API 26）

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"
```

## 构建

```bash
cd apps/android
./gradlew :app:assembleDebug
```

调试 APK 输出到：

```text
app/build/outputs/apk/debug/app-debug.apk
```

发布 APK：

```bash
./gradlew :app:assembleRelease
```

输出到：

```text
app/build/outputs/apk/release/app-release.apk
```

未配置正式密钥时，构建会回退到 Android Debug 证书；正式发布应配置 release keystore。迁移签名时必须使用证书轮换链，不能直接替换签名。

正式签名迁移：

```bash
export ATTENDANCE_RELEASE_KEYSTORE="$HOME/Documents/Keys/AttendanceTool/attendance-release.jks"
export ATTENDANCE_RELEASE_LINEAGE="$HOME/Documents/Keys/AttendanceTool/attendance-release-lineage.bin"
export ATTENDANCE_RELEASE_KEY_ALIAS="attendance-release"
export ATTENDANCE_RELEASE_KEYSTORE_PASSWORD="$(security find-generic-password -a attendance-release -s AttendanceToolReleaseKeystore -w)"
export ATTENDANCE_RELEASE_KEY_PASSWORD="$ATTENDANCE_RELEASE_KEYSTORE_PASSWORD"
./gradlew :app:assembleRelease
```

从旧 Debug 证书迁移到正式证书时，使用 `scripts/sign_android_release.sh` 生成带证书轮换链的过渡 APK。该 APK 在 Android 9 及以上使用正式证书，在 Android 8.x 保留旧证书的 v2 签名。

## 测试

```bash
./gradlew \
  :core:model:test \
  :core:engine:test \
  :core:excel:test \
  :core:data:testDebugUnitTest \
  :core:designsystem:testDebugUnitTest \
  :feature:result:testDebugUnitTest \
  :feature:update:testDebugUnitTest \
  :app:testDebugUnitTest
```

与桌面 Python 引擎做逐字段对照：

```bash
cd ../..
scripts/run_android_differential.sh 报表.xlsx
scripts/run_android_differential.sh --merge 旧报表.xlsx 新报表.xlsx
```

差分脚本只读取报表并在 `apps/android/core/excel/build/differential` 临时生成基准，通过后自动清理。真实报表不得提交到仓库。

## 安装到设备

```bash
"$ANDROID_HOME/platform-tools/adb" install -r app/build/outputs/apk/debug/app-debug.apk
```

手机需要在开发者选项中启用 USB 调试和 USB 安装。

## 更新发布约定

- GitHub Release 资产名：`AttendanceTool_{版本号}_android_{ABI}.apk`
- 通用安装包使用 `AttendanceTool_{版本号}_android_universal.apk`
- 同一 Release 必须提供 `SHA256SUMS.txt`
- 自定义更新服务使用 HTTPS manifest，字段包括 `version`、`apkUrl`、`sha256`，可选 `sizeBytes`、`notes`、`mandatory`、`releasePageUrl`

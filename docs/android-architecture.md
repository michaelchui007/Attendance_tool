# 安卓工程架构与目录划分

## 当前状态

`apps/android` 是独立的 Gradle 多模块工程，工具链为 AGP 9.5.3、Gradle 9.9.4、Kotlin 2.5.0、compileSdk 37.1、targetSdk 37、minSdk 26。应用已经替换为 Kotlin + Jetpack Compose 原生实现，不再依赖 Java、Chaquopy 或 Python。

| 模块 | 类型 | 职责 |
|---|---|---|
| `app` | Android 应用 | 单 Activity、系统入口、文件选择器、ViewModel、手工依赖装配和页面编排 |
| `core:model` | 纯 Kotlin JVM | 领域结果与系统配置，不依赖 Android |
| `core:engine` | 纯 Kotlin JVM | 计算、多文件合并、来源冲突、离线日历和人工修订 |
| `core:excel` | 纯 Kotlin JVM | Apache POI 工作簿读取、企业微信报表解析和内容指纹 |
| `core:data` | Android Library | DataStore 配置与修订、私有文件导入、MediaStore 导出、应用更新 |
| `core:designsystem` | Android Library | Material 3 主题、语义色、间距、通用组件和格式化函数 |
| `feature:import` | Android Library | 文件集、添加、移除和重新统计入口 |
| `feature:result` | Android Library | 汇总、每日明细、单日修订和结果状态机 |
| `feature:settings` | Android Library | 标准工时、默认作息、日期段规则和更新来源 |
| `feature:update` | Android Library | 更新弹窗、检查、下载安装和手动安装状态 |

插件与依赖版本统一放在 `gradle/libs.versions.toml`。Android 模块使用 AGP 9 内置 Kotlin，Compose 编译器插件直接映射到 Maven Central 的插件本体，避免插件标记在部分网络环境下无法解析。

## 目录结构

```text
apps/android/
  settings.gradle.kts
  build.gradle.kts
  gradle/libs.versions.toml
  app/                         # 应用装配与系统入口
  core/
    model/
    engine/
    excel/
    data/
    designsystem/
  feature/
    import/                    # Java 包名使用 importer，避免 import 关键字
    result/
    settings/
    update/
```

依赖规则：

- `core:engine` 只依赖 `core:model`，保持纯 JVM。
- `core:excel` 依赖 `core:engine` 的来源模型，并提供 POI 读取实现。
- `core:data` 只依赖 `core:model`，不依赖计算引擎。
- `feature/*` 只依赖 `core/*`，不互相依赖。
- `app` 依赖所有功能模块，负责系统入口、状态编排和依赖装配。

包名约定：应用 `com.attendance.tool`，核心 `com.attendance.core.*`，功能 `com.attendance.feature.*`。

## 计算与数据流

1. 系统文件选择器、企业微信“用其他应用打开”或分享入口提供内容 URI。
2. `core:data` 把内容复制到不参与备份的私有目录，并按内容 SHA-256 去重。
3. `app` 先解析每份报表的员工身份，再按员工分组。
4. `core:engine` 合并同员工文件，识别冲突并应用来源选择。
5. 引擎使用内置节假日数据离线计算，不访问网络。
6. 人工修订和来源冲突选择按员工持久化；重新启动后继续生效，文件集变化时旧来源选择会清空。
7. 页面只读取状态并转发操作，不直接访问文件、DataStore 或网络。

## 引擎对照

- 桌面端 `attendance_engine/` 继续作为业务口径基准。
- `scripts/engine_json.py` 生成稳定的 Python 基准。
- `scripts/run_android_differential.sh` 现场生成基准并运行 Kotlin 差分测试，不把真实报表提交到仓库。
- 差分范围覆盖来源、冲突、解析记录、逐日字段、汇总和月度小计。

## Excel 与 Android 兼容

- Excel 读取采用 Apache POI 5.5.1，因此最低系统版本为 Android 8。
- 工作簿指纹解析逐项启用 XML 安全特性；Android 不支持的特性不会导致解析失败，DOCTYPE 在解析后仍会被拒绝。
- 正则解析使用显式 Unicode 空白集合，不依赖 Android 不支持的 `UNICODE_CHARACTER_CLASS`。
- 已在 Android 37 模拟器验证单文件、六文件合并、分享入口、手动修订持久化和更新检查；真实手机验证仍需在设备连接后执行。

## 应用内更新

- 默认来源为 GitHub latest-release API。
- 系统配置可改为自定义 HTTPS manifest，适合内网文件服务器。
- 自动安装要求安装包使用 HTTPS，并通过 SHA-256 校验。
- GitHub 发布资产命名约定为 `AttendanceTool_{版本号}_android_{ABI}.apk`，同时提供 `SHA256SUMS.txt`。
- 通用安装包使用 `AttendanceTool_{版本号}_android_universal.apk`；当前发布构建沿用测试版 Android Debug 证书以支持覆盖升级。
- 下载页和手动 APK 安装作为网络不可用时的后备入口。

## 为什么现在不单独拆项目

- 业务口径、需求文档和差分测试只有一份，避免桌面端与安卓端漂移。
- Python 引擎仍是对照基准，同仓库可以同时运行两端测试。
- 版本号、发布说明和变更记录统一。

出现以下任一情况时再拆成独立仓库：

- 安卓有独立发布节奏或独立贡献者。
- Python 引擎退役，桌面端也迁到 Kotlin 或 Kotlin Multiplatform。
- 仓库体积或 CI 时长明显拖慢另一端。

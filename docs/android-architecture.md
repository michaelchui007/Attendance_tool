# 安卓工程架构与目录划分

## 现状

`apps/android` 是独立的 Gradle 多模块工程，工具链为 AGP 9.5.3、Gradle 9.9.4、Kotlin 2.5.0、compileSdk 36。原生 Kotlin 应用目标为 minSdk 26；过渡期 Java + Chaquopy 应用仍保留 minSdk 24，替换完成时统一为 26。

| 模块 | 类型 | 职责 |
|---|---|---|
| `app` | 安卓应用 | 当前已真机验证的 Java + Chaquopy 版本，作为过渡期基线保留 |
| `core:model` | 纯 Kotlin JVM | 领域模型与系统配置，不依赖安卓，便于快速单测 |
| `core:engine` | 纯 Kotlin JVM | `CalculationEngine` 接口与 Kotlin 实现（移植目标），只依赖 `core:model` |
| `core:excel` | 纯 Kotlin JVM | Apache POI 工作簿读取、报表解析及与桌面端一致的内容指纹 |

插件与依赖版本统一放在 `gradle/libs.versions.toml`，各模块通过别名引用，不再各自写死版本号。

## 目标结构

```
apps/android/
  settings.gradle.kts
  build.gradle.kts
  gradle/libs.versions.toml      # 版本目录
  app/                           # 应用模块：单 Activity、导航、依赖装配
  core/
    model/                       # 领域模型、配置
    engine/                      # 计算引擎接口与 Kotlin 实现
    data/                        # DataStore 配置、文件导入导出、SAF/MediaStore
    designsystem/                # 主题、字体、通用组件
  feature/
    import/                      # 文件集、企业微信“用其他应用打开”导入
    result/                      # 汇总、每日明细、编辑
    team/                        # 多员工
    settings/                    # 系统配置
    update/                      # 应用内更新
  testing/                       # 共享匿名报表夹具与差分测试
```

依赖规则：

- `feature/*` 只依赖 `core/*`，不互相依赖。
- `core:engine` 只依赖 `core:model`，保持纯 JVM，可在任意环境快速跑测试。
- `core:data`、`core:designsystem` 可依赖 `core:model`，不依赖 `core:engine`。
- `app` 依赖各 `feature`，负责导航与依赖注入装配。

包名约定：应用 `com.attendance.tool`，核心 `com.attendance.core.*`，功能 `com.attendance.feature.*`。

## 引擎移植策略

- Python 版本 `attendance_engine/` 保留为对照基准，不在移植完成前删除。
- 差分测试：同一批报表，Kotlin 引擎与 Python 引擎逐字段比对来源、冲突、每日结果、汇总和月度小计，全部一致才算通过。
- `scripts/engine_json.py` 生成稳定的 Python 基准，`scripts/run_android_differential.sh` 负责现场生成基准并运行 Kotlin 差分测试，不把真实报表提交到仓库。
- Excel 读取采用 Apache POI 5.5.1。POI 使用 Android 8 才支持的 `MethodHandle`，因此原生应用最低支持 API 26；打包验证已通过，真机运行验证在替换过渡应用后完成。

## 为什么现在不单独拆项目

- 业务口径只有一份：需求文档、规则说明、匿名测试夹具共用，避免桌面端与安卓端口径漂移。
- 引擎移植需要 Python 版本作为对照基准，同仓库的 CI 可以同时跑两边做差分测试。
- 一个人维护，版本号、发布说明与变更记录统一。
- 工具链差异用目录与工作流隔离（安卓单独的工作流），不需要靠拆仓库解决。

## 什么时候拆

出现以下任一情况时再拆成独立仓库：

- 安卓有独立的发布节奏或独立贡献者。
- Python 引擎退役，桌面端也迁到 Kotlin 或 Kotlin Multiplatform。
- 仓库体积或 CI 时长明显拖慢另一端。

拆分成本低：`apps/android` 整体迁出，Python 引擎通过 git submodule 或发布包作为测试依赖引入。

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
    resolutionStrategy {
        eachPlugin {
            // 插件标记在部分网络环境下不可解析，直接映射到 Maven Central 的插件本体。
            if (requested.id.id == "org.jetbrains.kotlin.plugin.compose") {
                useModule("org.jetbrains.kotlin:compose-compiler-gradle-plugin:${requested.version}")
            }
        }
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "AttendanceAndroid"
include(":app")
include(":core:model")
include(":core:engine")
include(":core:excel")
include(":core:data")
include(":core:designsystem")
include(":feature:import")
include(":feature:result")
include(":feature:settings")
include(":feature:update")

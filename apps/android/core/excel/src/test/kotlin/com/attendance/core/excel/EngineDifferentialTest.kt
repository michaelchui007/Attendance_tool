package com.attendance.core.excel

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.junit.jupiter.api.Assumptions
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import java.io.File
import kotlin.test.assertTrue

/**
 * Kotlin 引擎与桌面端 Python 引擎的差分测试。
 *
 * 基准由 `scripts/engine_json.py` 生成，用例清单按环境变量
 * `ATTENDANCE_DIFF_MANIFEST`、系统属性 `attendance.diff.manifest`、
 * 模块内固定路径 `build/differential/manifest.json` 的顺序查找：
 *
 * ```json
 * {"cases": [{"name": "单人单表", "paths": ["/abs/1.xlsx"],
 *             "sourceChoices": {}, "expected": "/abs/1.expected.json"}]}
 * ```
 *
 * Gradle 守护进程不会继承新的环境变量，所以 `scripts/run_android_differential.sh`
 * 统一把清单写到固定路径；找不到清单时整组跳过，避免在没有夹具的机器上误报失败。
 */
class EngineDifferentialTest {
    /**
     * 对清单中的每个用例逐字段比对 Kotlin 输出与 Python 基准。
     *
     * Returns:
     *     每个用例一个动态测试，便于在报告中定位具体报表。
     */
    @TestFactory
    fun `Kotlin 引擎与 Python 基准逐字段一致`(): List<DynamicTest> {
        val manifestFile = resolveManifest()
        if (manifestFile == null) {
            return listOf(
                DynamicTest.dynamicTest("未提供差分清单") {
                    Assumptions.assumeTrue(false, "未找到差分清单，跳过差分测试")
                },
            )
        }
        val manifest = Json.parseToJsonElement(manifestFile.readText(Charsets.UTF_8))
        val cases = (manifest as? JsonObject)?.get("cases") as? JsonArray
            ?: error("差分清单缺少 cases 数组：${manifestFile.absolutePath}")
        return cases.map { element ->
            val case = element as JsonObject
            val name = case.text("name") ?: error("差分用例缺少 name")
            val paths = (case["paths"] as? JsonArray)?.map { it.asText() }
                ?: error("差分用例 $name 缺少 paths")
            val sourceChoices = (case["sourceChoices"] as? JsonObject)
                ?.mapValues { it.value.asText() } ?: emptyMap()
            val expectedPath = case.text("expected") ?: error("差分用例 $name 缺少 expected")
            DynamicTest.dynamicTest(name) {
                val expected = Json.parseToJsonElement(File(expectedPath).readText(Charsets.UTF_8))
                val actual = EngineJson.build(paths, sourceChoices)
                val differences = mutableListOf<String>()
                collectDifferences(name, expected, actual, differences)
                assertTrue(
                    differences.isEmpty(),
                    "用例 $name 共 ${differences.size} 处不一致：\n" +
                        differences.take(MAX_REPORTED).joinToString("\n") +
                        if (differences.size > MAX_REPORTED) "\n……其余 ${differences.size - MAX_REPORTED} 处已省略" else "",
                )
            }
        }
    }

    /**
     * 递归比较两棵 JSON 树，把差异写成可定位的路径。
     *
     * Args:
     *     path: 当前节点路径，用于在报告中标明字段位置。
     *     expected: Python 基准节点。
     *     actual: Kotlin 输出节点。
     *     out: 累积差异描述的列表。
     */
    private fun collectDifferences(
        path: String,
        expected: JsonElement,
        actual: JsonElement,
        out: MutableList<String>,
    ) {
        when {
            expected is JsonObject && actual is JsonObject -> {
                for (key in (expected.keys + actual.keys).sorted()) {
                    val left = expected[key]
                    val right = actual[key]
                    when {
                        left == null -> out += "$path.$key：基准无此字段，Kotlin=$right"
                        right == null -> out += "$path.$key：Kotlin 无此字段，基准=$left"
                        else -> collectDifferences("$path.$key", left, right, out)
                    }
                }
            }
            expected is JsonArray && actual is JsonArray -> {
                if (expected.size != actual.size) {
                    out += "$path：数组长度不一致，基准=${expected.size}，Kotlin=${actual.size}"
                }
                for (index in 0 until minOf(expected.size, actual.size)) {
                    collectDifferences("$path[$index]", expected[index], actual[index], out)
                }
            }
            expected != actual -> out += "$path：基准=$expected，Kotlin=$actual"
        }
    }

    private fun JsonElement.asText(): String =
        (this as? kotlinx.serialization.json.JsonPrimitive)?.content
            ?: error("期望字符串或数字，实际为 $this")

    private fun JsonObject.text(key: String): String? = this[key]?.asText()

    /**
     * 按环境变量、系统属性、模块内固定路径的顺序定位清单文件。
     *
     * Returns:
     *     存在的清单文件；三处都没有时返回 null。
     */
    private fun resolveManifest(): File? {
        val candidates = listOfNotNull(
            System.getenv("ATTENDANCE_DIFF_MANIFEST"),
            System.getProperty("attendance.diff.manifest"),
            DEFAULT_MANIFEST,
        )
        return candidates.firstOrNull { it.isNotBlank() }?.let(::File)?.takeIf { it.isFile }
    }

    private companion object {
        /** 单个用例最多打印的差异条数，避免报告被逐日明细淹没。 */
        const val MAX_REPORTED = 40

        /** 相对模块目录的兜底清单路径，Gradle 测试默认工作目录即模块目录。 */
        const val DEFAULT_MANIFEST = "build/differential/manifest.json"
    }
}

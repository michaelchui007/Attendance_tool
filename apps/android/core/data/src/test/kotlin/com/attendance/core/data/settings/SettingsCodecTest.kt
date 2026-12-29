package com.attendance.core.data.settings

import com.attendance.core.model.CalculationSettings
import com.attendance.core.model.DateRule
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** 验证配置 JSON 的往返、兼容性和拒绝分支。 */
class SettingsCodecTest {
    private val custom = CalculationSettings(
        standardMinutes = 450,
        workdayStart = "08:30",
        workdayEnd = "17:30",
        lunchStart = null,
        lunchEnd = null,
        dateRules = listOf(
            DateRule("summer", "暑期", "2026-07-01", "2026-07-31", "08:00", "16:30", "11:30", "12:30"),
        ),
    )

    @Test
    fun `编码后解码得到相同配置`() {
        assertEquals(custom, SettingsCodec.decode(SettingsCodec.encode(custom)))
    }

    @Test
    fun `编码结果带版本号且字段名与桌面端一致`() {
        val root = Json.parseToJsonElement(SettingsCodec.encode(CalculationSettings())).jsonObject

        assertEquals(SettingsCodec.VERSION, root["version"]?.jsonPrimitive?.content?.toInt())
        val calculation = root["calculation"]?.jsonObject
        assertEquals(
            setOf("standardMinutes", "workdayStart", "workdayEnd", "lunchStart", "lunchEnd", "dateRules"),
            calculation?.keys,
        )
        assertEquals("480", calculation?.get("standardMinutes")?.jsonPrimitive?.content)
    }

    @Test
    fun `无午休编码为 null`() {
        val calculation = Json.parseToJsonElement(SettingsCodec.encode(custom)).jsonObject["calculation"]?.jsonObject

        assertEquals(JsonNull, calculation?.get("lunchStart"))
        assertEquals(JsonNull, calculation?.get("lunchEnd"))
    }

    @Test
    fun `未知字段被忽略`() {
        val text = """
            {"version":1,"outputRoot":"D:\\报表","calculation":{"standardMinutes":480,"workdayStart":"09:00",
            "workdayEnd":"18:30","lunchStart":"12:00","lunchEnd":"13:30","dateRules":[],"extra":1}}
        """.trimIndent()

        assertEquals(CalculationSettings(), SettingsCodec.decode(text))
    }

    @Test
    fun `缺少可选字段时使用默认值`() {
        val text = """{"version":1,"calculation":{"standardMinutes":480,"workdayStart":"09:00","workdayEnd":"18:30"}}"""

        assertEquals(CalculationSettings(lunchStart = null, lunchEnd = null), SettingsCodec.decode(text))
    }

    @Test
    fun `版本不受支持时拒绝`() {
        val text = SettingsCodec.encode(custom).replace("\"version\":1", "\"version\":2")

        assertFailsWith<IllegalArgumentException> { SettingsCodec.decode(text) }
    }

    @Test
    fun `损坏的文本被拒绝`() {
        assertFailsWith<IllegalArgumentException> { SettingsCodec.decode("{") }
        assertFailsWith<IllegalArgumentException> { SettingsCodec.decode("") }
    }

    @Test
    fun `字段内容无法转换时拒绝`() {
        val text = """{"version":1,"calculation":{"standardMinutes":"abc","workdayStart":"09:00","workdayEnd":"18:30"}}"""

        assertFailsWith<IllegalArgumentException> { SettingsCodec.decode(text) }
    }

    @Test
    fun `带引号的数字按数字解析`() {
        val text = """{"version":1,"calculation":{"standardMinutes":"480","workdayStart":"09:00","workdayEnd":"18:30"}}"""

        assertEquals(480, SettingsCodec.decode(text).standardMinutes)
    }

    @Test
    fun `缺失必填字段被拒绝`() {
        val text = """{"version":1,"calculation":{"workdayStart":"09:00","workdayEnd":"18:30"}}"""

        assertFailsWith<IllegalArgumentException> { SettingsCodec.decode(text) }
    }
}

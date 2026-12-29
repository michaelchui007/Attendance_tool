package com.attendance.tool

/** 应用公开信息，供页脚和关于弹窗共同使用。 */
object AppInfo {
    /** 当前应用版本。 */
    val versionName: String get() = BuildConfig.VERSION_NAME

    /** 当前应用版本号。 */
    val versionCode: Int get() = BuildConfig.VERSION_CODE

    /** 从固定字节数据恢复应用维护者显示值。 */
    val author: String by lazy {
        val value = byteArrayOf(
            16, 206.toByte(), 82, 138.toByte(), 60, 194.toByte(),
            93, 161.toByte(), 53, 210.toByte(), 88,
        )
        val mask = byteArrayOf(93, 167.toByte(), 49, 226.toByte())
        buildString(value.size) {
            value.forEachIndexed { index, item ->
                val plain = (item.toInt() and 0xFF) xor (mask[index % mask.size].toInt() and 0xFF)
                append(plain.toChar())
            }
        }
    }
}

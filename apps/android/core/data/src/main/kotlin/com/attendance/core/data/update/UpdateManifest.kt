package com.attendance.core.data.update

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 自定义更新服务器返回的 manifest。
 *
 * `sha256` 必须提供，自动更新不会安装无法校验的 APK。
 */
@Serializable
data class UpdateManifest(
    val version: String,
    val apkUrl: String,
    val sha256: String,
    val sizeBytes: Long = 0,
    val notes: String = "",
    val mandatory: Boolean = false,
    val releasePageUrl: String = "",
)

/** manifest 解析与安全校验。 */
object UpdateManifestParser {
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * 解析并校验 manifest。
     *
     * Throws:
     *     UpdateException: JSON 无法解析、版本无效、地址不安全或摘要格式错误。
     */
    fun parse(text: String): UpdateManifest {
        val manifest = try {
            json.decodeFromString(UpdateManifest.serializer(), text)
        } catch (error: Exception) {
            throw UpdateException("无法解析更新 manifest：${error.message}", error)
        }
        try {
            SemanticVersion.parse(manifest.version)
        } catch (error: IllegalArgumentException) {
            throw UpdateException("更新 manifest 的版本号无效：${manifest.version}", error)
        }
        requireHttps(manifest.apkUrl, "安装包地址")
        if (manifest.releasePageUrl.isNotBlank()) requireHttps(manifest.releasePageUrl, "下载页地址")
        val digest = manifest.sha256.lowercase()
        if (digest.length != 64 || digest.any { it !in '0'..'9' && it !in 'a'..'f' }) {
            throw UpdateException("更新 manifest 的 SHA-256 格式无效。")
        }
        if (manifest.sizeBytes < 0) throw UpdateException("更新 manifest 的文件大小无效。")
        return manifest.copy(sha256 = digest)
    }

    /** 更新地址只允许 HTTPS。 */
    private fun requireHttps(url: String, label: String) {
        if (!url.startsWith("https://")) throw UpdateException("${label}必须使用 HTTPS：$url")
    }
}

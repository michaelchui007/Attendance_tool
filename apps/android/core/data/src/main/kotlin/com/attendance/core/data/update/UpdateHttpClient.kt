package com.attendance.core.data.update

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** 一次下载的结果：字节数与十六进制 SHA-256。 */
data class DownloadResult(val sizeBytes: Long, val sha256: String)

/**
 * 更新流程使用的 HTTP 客户端。
 *
 * 只访问 HTTPS，测试时允许本机回环地址；超时与桌面端保持一致。下载直接写入文件并同步计算
 * 摘要，避免把整个安装包读进内存。
 *
 * @param userAgent 请求头标识，桌面端使用 `AttendanceTool/{版本号}`。
 * @param connectTimeoutMillis 连接超时。
 * @param readTimeoutMillis 读取超时。
 */
class UpdateHttpClient(
    private val userAgent: String,
    private val connectTimeoutMillis: Int = CONNECT_TIMEOUT_MILLIS,
    private val readTimeoutMillis: Int = READ_TIMEOUT_MILLIS,
) {

    /**
     * 读取文本内容。
     *
     * Args:
     *     url: 请求地址。
     *
     * Returns:
     *     UTF-8 解码后的全文。
     *
     * Throws:
     *     UpdateException: 地址不可信、连接失败或状态码非 2xx。
     */
    fun getText(url: String): String {
        val connection = open(url)
        try {
            val status = connection.responseCode
            if (status !in 200..299) throw UpdateException("更新接口返回错误：HTTP $status")
            return connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var total = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > MAX_TEXT_BYTES) throw UpdateException("更新接口返回内容超过大小限制")
                    output.write(buffer, 0, read)
                }
                output.toByteArray().toString(Charsets.UTF_8)
            }
        } catch (error: IOException) {
            throw UpdateException("无法连接更新服务：${error.message}", error)
        } finally {
            connection.disconnect()
        }
    }

    /**
     * 下载文件到指定位置，并返回字节数与摘要。
     *
     * Args:
     *     url: 下载地址。
     *     target: 写入位置，调用方负责在校验通过后改名。
     *     onProgress: 进度回调，取值为 0～1；服务端未给出长度时为 null。
     *
     * Returns:
     *     实际字节数与十六进制 SHA-256。
     *
     * Throws:
     *     UpdateException: 地址不可信、连接失败或状态码非 2xx。
     */
    fun downloadTo(
        url: String,
        target: File,
        maxBytes: Long = MAX_DOWNLOAD_BYTES,
        onProgress: (Float?) -> Unit = {},
    ): DownloadResult {
        val connection = open(url)
        try {
            val status = connection.responseCode
            if (status !in 200..299) throw UpdateException("安装包下载失败：HTTP $status")
            val total = connection.contentLengthLong
            val digest = MessageDigest.getInstance("SHA-256")
            var size = 0L
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (size + read > maxBytes) {
                            throw UpdateException("安装包超过 ${maxBytes / 1024 / 1024} MB 上限，已停止下载")
                        }
                        digest.update(buffer, 0, read)
                        output.write(buffer, 0, read)
                        size += read
                        onProgress(if (total > 0) (size.toDouble() / total).coerceIn(0.0, 1.0).toFloat() else null)
                    }
                }
            }
            return DownloadResult(size, digest.digest().toHex())
        } catch (error: IOException) {
            throw UpdateException("安装包下载失败：${error.message}", error)
        } finally {
            connection.disconnect()
        }
    }

    /** 建立连接并设置请求头。 */
    private fun open(url: String): HttpURLConnection {
        val parsed = URL(url)
        if (parsed.protocol != "https" && !isLoopback(parsed.host)) {
            throw UpdateException("更新地址必须使用 HTTPS：$url")
        }
        return (parsed.openConnection() as HttpURLConnection).apply {
            connectTimeout = connectTimeoutMillis
            readTimeout = readTimeoutMillis
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", "application/vnd.github+json")
        }
    }

    /** 本机回环地址仅用于测试服务，正式更新只走 HTTPS。 */
    private fun isLoopback(host: String?): Boolean =
        host == "127.0.0.1" || host == "localhost" || host == "::1" || host == "[::1]"

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private companion object {
        /** 检查更新的连接超时，与桌面端一致。 */
        const val CONNECT_TIMEOUT_MILLIS = 20_000

        /** 下载安装包的读取超时，与桌面端一致。 */
        const val READ_TIMEOUT_MILLIS = 120_000

        /** 更新接口文本上限，避免异常响应占用内存。 */
        const val MAX_TEXT_BYTES = 1024L * 1024L

        /** 安装包下载上限。 */
        const val MAX_DOWNLOAD_BYTES = 200L * 1024L * 1024L
    }
}

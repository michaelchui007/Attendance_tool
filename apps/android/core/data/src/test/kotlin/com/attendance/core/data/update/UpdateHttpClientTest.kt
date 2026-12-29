package com.attendance.core.data.update

import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * 本机回环地址上的最小 HTTP 服务。
 *
 * 每个连接只响应一次请求后关闭，响应头固定带 `Connection: close`，
 * 不带长度时由客户端读到连接结束为止。
 */
private class StubHttpServer(private val respond: (String) -> Response) : AutoCloseable {

    /** 一次响应；[withLength] 为 false 时不返回长度，模拟长度未知的下载。 */
    data class Response(val status: Int = 200, val body: ByteArray, val withLength: Boolean = true)

    private val server = ServerSocket(0, 0, InetAddress.getLoopbackAddress())
    private val worker = Thread { serve() }.apply { isDaemon = true; start() }

    /** 服务根地址。 */
    val url: String get() = "http://127.0.0.1:${server.localPort}"

    private fun serve() {
        while (!server.isClosed) {
            try {
                server.accept().use { client -> handle(client) }
            } catch (error: IOException) {
                if (server.isClosed) return
            }
        }
    }

    private fun handle(client: Socket) {
        val reader = client.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val requestLine = reader.readLine() ?: return
        while (true) {
            if (reader.readLine().isNullOrEmpty()) break
        }
        val path = requestLine.split(' ').getOrNull(1).orEmpty()
        val response = respond(path)
        val head = buildString {
            append("HTTP/1.1 ").append(response.status).append(' ').append(reason(response.status)).append("\r\n")
            append("Content-Type: application/octet-stream\r\n")
            append("Connection: close\r\n")
            if (response.withLength) append("Content-Length: ").append(response.body.size).append("\r\n")
            append("\r\n")
        }
        val output = client.getOutputStream()
        output.write(head.toByteArray(Charsets.ISO_8859_1))
        output.write(response.body)
        output.flush()
    }

    private fun reason(status: Int): String = when (status) {
        200 -> "OK"
        404 -> "Not Found"
        else -> "Status"
    }

    override fun close() {
        server.close()
        worker.join(TIMEOUT_MILLIS)
    }

    private companion object {
        const val TIMEOUT_MILLIS = 2_000L
    }
}

/** 验证更新客户端的读取、下载进度、摘要与失败分支。 */
class UpdateHttpClientTest {
    @TempDir
    lateinit var tempDir: Path

    private val client = UpdateHttpClient("AttendanceTool/test")

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun `读取文本内容`() {
        StubHttpServer { StubHttpServer.Response(body = "{\"tag_name\":\"v0.6.0\"}".toByteArray()) }.use { server ->
            assertEquals("{\"tag_name\":\"v0.6.0\"}", client.getText("${server.url}/releases/latest"))
        }
    }

    @Test
    fun `状态码非成功时拒绝`() {
        StubHttpServer { StubHttpServer.Response(status = 404, body = ByteArray(0)) }.use { server ->
            val error = assertFailsWith<UpdateException> { client.getText("${server.url}/releases/latest") }

            assertEquals("更新接口返回错误：HTTP 404", error.message)
        }
    }

    @Test
    fun `下载写入文件并返回摘要与进度`() {
        val bytes = ByteArray(20_000) { (it % 251).toByte() }
        StubHttpServer { StubHttpServer.Response(body = bytes) }.use { server ->
            val target = tempDir.resolve("update.apk.part").toFile()
            val progress = mutableListOf<Float?>()

            val result = client.downloadTo("${server.url}/asset", target) { progress += it }

            assertEquals(bytes.size.toLong(), result.sizeBytes)
            assertEquals(sha256(bytes), result.sha256)
            assertContentEquals(bytes, target.readBytes())
            assertTrue(progress.isNotEmpty())
            assertEquals(1f, progress.last())
            assertTrue(progress.zipWithNext().all { (left, right) -> left!! <= right!! })
        }
    }

    @Test
    fun `长度未知时进度为空`() {
        val bytes = "安装包".toByteArray()
        StubHttpServer { StubHttpServer.Response(body = bytes, withLength = false) }.use { server ->
            val target = tempDir.resolve("update.apk.part").toFile()
            val progress = mutableListOf<Float?>()

            val result = client.downloadTo("${server.url}/asset", target) { progress += it }

            assertEquals(bytes.size.toLong(), result.sizeBytes)
            assertEquals(sha256(bytes), result.sha256)
            assertTrue(progress.isNotEmpty())
            assertTrue(progress.all { it == null })
            assertNull(progress.first())
        }
    }

    @Test
    fun `下载状态码非成功时拒绝`() {
        StubHttpServer { StubHttpServer.Response(status = 500, body = ByteArray(0)) }.use { server ->
            val target = tempDir.resolve("update.apk.part").toFile()

            val error = assertFailsWith<UpdateException> { client.downloadTo("${server.url}/asset", target) }

            assertEquals("安装包下载失败：HTTP 500", error.message)
        }
    }

    @Test
    fun `非本机的明文地址被拒绝`() {
        val error = assertFailsWith<UpdateException> { client.getText("http://example.com/releases/latest") }

        assertEquals("更新地址必须使用 HTTPS：http://example.com/releases/latest", error.message)
    }
}

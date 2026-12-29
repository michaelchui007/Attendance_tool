package com.attendance.feature.update

import com.attendance.core.data.update.AppUpdateService
import com.attendance.core.data.update.GitHubAsset
import com.attendance.core.data.update.SemanticVersion
import com.attendance.core.data.update.UpdateCandidate
import com.attendance.core.data.update.UpdateCheckResult
import com.attendance.core.data.update.UpdateException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.jupiter.api.AfterEach
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 记录调用并可注入结果的更新服务。 */
private class FakeUpdateService : AppUpdateService {
    var checkCalls: Int = 0
    var downloadCalls: Int = 0
    var installed: File? = null
    var installedUri: String? = null
    var releasePageOpened: Boolean = false
    var checkGate: CompletableDeferred<Unit>? = null
    var checkResult: () -> UpdateCheckResult = { UpdateCheckResult.UpToDate("0.5.0", "0.5.0") }
    var downloadResult: suspend ((Float?) -> Unit) -> File = { File("update.apk") }
    var installError: Exception? = null

    override suspend fun check(currentVersion: String): UpdateCheckResult {
        checkCalls += 1
        checkGate?.await()
        return checkResult()
    }

    override suspend fun download(candidate: UpdateCandidate, onProgress: (Float?) -> Unit): File {
        downloadCalls += 1
        return downloadResult(onProgress)
    }

    override fun install(packageFile: File) {
        installError?.let { throw it }
        installed = packageFile
    }

    override fun installFromUri(uri: String) {
        installError?.let { throw it }
        installedUri = uri
    }

    override fun openReleasePage() {
        releasePageOpened = true
    }

    override fun openInstallPermissionSettings() = Unit
}

/** 验证更新弹窗的状态流转、重复点击保护与失败提示。 */
class UpdateStateHolderTest {
    private val service = FakeUpdateService()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val packageFile = File("AttendanceTool_0.6.0_android_arm64-v8a.apk")

    @AfterEach
    fun tearDown() {
        scope.cancel()
    }

    private fun holder(): UpdateStateHolder = UpdateStateHolder(service, scope, "0.5.0")

    private fun candidate(mandatory: Boolean = false): UpdateCandidate = UpdateCandidate(
        version = SemanticVersion.parse("0.6.0"),
        tagName = "v0.6.0",
        notes = "修复考勤口径",
        asset = GitHubAsset(
            name = "AttendanceTool_0.6.0_android_arm64-v8a.apk",
            browserDownloadUrl =
                "https://github.com/michaelchui007/Attendance_tool/releases/download/v0.6.0/" +
                    "AttendanceTool_0.6.0_android_arm64-v8a.apk",
            size = 2_048,
        ),
        releasePageUrl = "https://github.com/michaelchui007/Attendance_tool/releases/tag/v0.6.0",
        mandatory = mandatory,
    )

    @Test
    fun `初始状态只展示当前版本`() {
        val state = holder().state

        assertEquals("0.5.0", state.currentVersionName)
        assertFalse(state.isChecking)
        assertFalse(state.isDownloading)
        assertNull(state.release)
        assertNull(state.errorMessage)
    }

    @Test
    fun `发现新版本时展示发布信息`() {
        service.checkResult = { UpdateCheckResult.Available("0.5.0", candidate(mandatory = true)) }
        val holder = holder()

        holder.check()

        val release = holder.state.release
        assertFalse(holder.state.isChecking)
        assertFalse(holder.state.upToDate)
        assertEquals("0.6.0", release?.versionName)
        assertEquals("修复考勤口径", release?.notes)
        assertEquals(2_048L, release?.sizeBytes)
        assertTrue(release?.mandatory == true)
    }

    @Test
    fun `已是最新时展示提示`() {
        val holder = holder()

        holder.check()

        assertTrue(holder.state.upToDate)
        assertNull(holder.state.release)
        assertFalse(holder.state.isChecking)
    }

    @Test
    fun `检查失败时展示原因`() {
        service.checkResult = { throw UpdateException("无法连接更新服务") }
        val holder = holder()

        holder.check()

        assertEquals("无法连接更新服务", holder.state.errorMessage)
        assertFalse(holder.state.isChecking)
    }

    @Test
    fun `检查进行中忽略重复点击`() {
        val gate = CompletableDeferred<Unit>()
        service.checkGate = gate
        service.checkResult = { UpdateCheckResult.Available("0.5.0", candidate()) }
        val holder = holder()

        holder.check()
        holder.check()

        assertEquals(1, service.checkCalls)
        assertTrue(holder.state.isChecking)

        gate.complete(Unit)

        assertFalse(holder.state.isChecking)
        assertEquals("0.6.0", holder.state.release?.versionName)
    }

    @Test
    fun `重新检查会清除上一次的结果`() {
        service.checkResult = { UpdateCheckResult.Available("0.5.0", candidate()) }
        val holder = holder()
        holder.check()
        service.checkResult = { UpdateCheckResult.UpToDate("0.5.0", "0.5.0") }

        holder.check()

        assertTrue(holder.state.upToDate)
        assertNull(holder.state.release)
    }

    @Test
    fun `下载完成后拉起安装器`() {
        service.checkResult = { UpdateCheckResult.Available("0.5.0", candidate()) }
        service.downloadResult = { packageFile }
        val holder = holder()
        holder.check()

        holder.downloadAndInstall()

        assertEquals(packageFile, service.installed)
        assertFalse(holder.state.isDownloading)
        assertNull(holder.state.downloadProgress)
        assertNull(holder.state.errorMessage)
    }

    @Test
    fun `下载过程中展示进度`() {
        service.checkResult = { UpdateCheckResult.Available("0.5.0", candidate()) }
        val seen = mutableListOf<Float?>()
        lateinit var holder: UpdateStateHolder
        service.downloadResult = { onProgress ->
            onProgress(0.5f)
            seen += holder.state.downloadProgress
            onProgress(null)
            seen += holder.state.downloadProgress
            packageFile
        }
        holder = holder()
        holder.check()

        holder.downloadAndInstall()

        assertEquals(listOf(0.5f, null), seen)
        assertNull(holder.state.downloadProgress)
    }

    @Test
    fun `下载失败时保留发布信息并提示`() {
        service.checkResult = { UpdateCheckResult.Available("0.5.0", candidate()) }
        service.downloadResult = { throw UpdateException("安装包 SHA-256 校验失败，已阻止安装。") }
        val holder = holder()
        holder.check()

        holder.downloadAndInstall()

        assertEquals("安装包 SHA-256 校验失败，已阻止安装。", holder.state.errorMessage)
        assertFalse(holder.state.isDownloading)
        assertNull(holder.state.downloadProgress)
        assertEquals("0.6.0", holder.state.release?.versionName)
        assertNull(service.installed)
    }

    @Test
    fun `安装缺少权限时展示提示`() {
        service.checkResult = { UpdateCheckResult.Available("0.5.0", candidate()) }
        service.installError = UpdateException("请在系统设置中允许本应用安装未知来源应用，然后重新点击下载并更新。")
        val holder = holder()
        holder.check()

        holder.downloadAndInstall()

        assertEquals(
            "请在系统设置中允许本应用安装未知来源应用，然后重新点击下载并更新。",
            holder.state.errorMessage,
        )
        assertFalse(holder.state.isDownloading)
    }

    @Test
    fun `下载进行中忽略重复点击`() {
        service.checkResult = { UpdateCheckResult.Available("0.5.0", candidate()) }
        val gate = CompletableDeferred<Unit>()
        service.downloadResult = { gate.await(); packageFile }
        val holder = holder()
        holder.check()

        holder.downloadAndInstall()
        holder.downloadAndInstall()

        assertEquals(1, service.downloadCalls)
        assertTrue(holder.state.isDownloading)

        gate.complete(Unit)

        assertFalse(holder.state.isDownloading)
        assertEquals(packageFile, service.installed)
    }

    @Test
    fun `未检查时点击下载不发起请求`() {
        val holder = holder()

        holder.downloadAndInstall()

        assertEquals(0, service.downloadCalls)
        assertFalse(holder.state.isDownloading)
    }

    @Test
    fun `打开下载页`() {
        val holder = holder()

        holder.openReleasePage()

        assertTrue(service.releasePageOpened)
        assertNull(holder.state.errorMessage)
    }

    @Test
    fun `安装所选安装包`() {
        val holder = holder()

        holder.installFromUri("content://downloads/update.apk")

        assertEquals("content://downloads/update.apk", service.installedUri)
    }

    @Test
    fun `安装所选安装包失败时展示原因`() {
        service.installError = UpdateException("无法启动系统安装器")
        val holder = holder()

        holder.installFromUri("content://downloads/update.apk")

        assertEquals("无法启动系统安装器", holder.state.errorMessage)
    }

    @Test
    fun `重置后恢复初始状态`() {
        service.checkResult = { UpdateCheckResult.Available("0.5.0", candidate()) }
        val holder = holder()
        holder.check()

        holder.reset()

        assertNull(holder.state.release)
        assertNull(holder.state.errorMessage)
        assertFalse(holder.state.upToDate)
        assertEquals("0.5.0", holder.state.currentVersionName)
    }

    @Test
    fun `重置后不再下载旧版本`() {
        service.checkResult = { UpdateCheckResult.Available("0.5.0", candidate()) }
        val holder = holder()
        holder.check()
        holder.reset()

        holder.downloadAndInstall()

        assertEquals(0, service.downloadCalls)
    }
}

package com.attendance.core.data.update

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 验证新版本筛选、资产可信校验与强制更新标记。 */
class ReleaseSelectorTest {
    private val current = SemanticVersion.parse("0.5.0")
    private val arm64 = listOf("arm64-v8a", "armeabi-v7a")

    private fun asset(name: String, tag: String = "v0.6.0", repository: String = ReleaseSelector.REPOSITORY) =
        GitHubAsset(
            name = name,
            browserDownloadUrl = "https://github.com/$repository/releases/download/$tag/$name",
            size = 3,
        )

    private fun release(
        tag: String = "v0.6.0",
        body: String? = "更新说明",
        draft: Boolean = false,
        prerelease: Boolean = false,
        assets: List<GitHubAsset> = listOf(
            asset("AttendanceTool_0.6.0_android_arm64-v8a.apk", tag),
            asset("AttendanceTool_0.6.0_android_universal.apk", tag),
        ),
    ) = GitHubRelease(tagName = tag, body = body, draft = draft, prerelease = prerelease, assets = assets)

    @Test
    fun `按设备架构选择安装包`() {
        val candidate = ReleaseSelector.select(release(), current, arm64)

        assertEquals("0.6.0", candidate?.version.toString())
        assertEquals("AttendanceTool_0.6.0_android_arm64-v8a.apk", candidate?.asset?.name)
        assertEquals("https://github.com/michaelchui007/Attendance_tool/releases/tag/v0.6.0", candidate?.releasePageUrl)
    }

    @Test
    fun `没有架构包时退回通用包`() {
        val candidate = ReleaseSelector.select(release(), current, listOf("x86_64"))

        assertEquals("AttendanceTool_0.6.0_android_universal.apk", candidate?.asset?.name)
    }

    @Test
    fun `草稿和预发布被忽略`() {
        assertNull(ReleaseSelector.select(release(draft = true), current, arm64))
        assertNull(ReleaseSelector.select(release(prerelease = true), current, arm64))
        assertNull(ReleaseSelector.select(release(tag = "v0.6.0-beta.1"), current, arm64))
    }

    @Test
    fun `不高于当前版本被忽略`() {
        assertNull(ReleaseSelector.select(release(tag = "v0.5.0", assets = emptyList()), current, arm64))
        assertNull(ReleaseSelector.select(release(tag = "v0.4.9", assets = emptyList()), current, arm64))
    }

    @Test
    fun `缺少当前设备安装包时拒绝`() {
        val error = assertFailsWith<UpdateException> {
            ReleaseSelector.select(release(assets = listOf(asset("AttendanceTool_0.6.0_windows_x64_setup.exe"))), current, arm64)
        }

        assertEquals("新版 v0.6.0 缺少适用于当前设备的安装包。", error.message)
    }

    @Test
    fun `下载地址不可信时拒绝`() {
        val untrusted = GitHubAsset(
            name = "AttendanceTool_0.6.0_android_arm64-v8a.apk",
            browserDownloadUrl = "https://example.com/AttendanceTool_0.6.0_android_arm64-v8a.apk",
            size = 3,
        )

        val error = assertFailsWith<UpdateException> {
            ReleaseSelector.select(release(assets = listOf(untrusted)), current, arm64)
        }

        assertEquals("安装包下载地址与本仓库 Release 不一致，已阻止更新。", error.message)
    }

    @Test
    fun `标签版本号无效时拒绝`() {
        val error = assertFailsWith<UpdateException> { ReleaseSelector.select(release(tag = "latest"), current, arm64) }

        assertEquals("Release 版本号无效：latest", error.message)
    }

    @Test
    fun `说明按上限截断`() {
        val candidate = ReleaseSelector.select(release(body = "说".repeat(ReleaseSelector.MAX_NOTES_CHARS + 10)), current, arm64)

        assertEquals(ReleaseSelector.MAX_NOTES_CHARS, candidate?.notes?.length)
    }

    @Test
    fun `说明为空时仍可选择`() {
        val candidate = ReleaseSelector.select(release(body = null), current, arm64)

        assertEquals("", candidate?.notes)
        assertFalse(candidate?.mandatory == true)
    }

    @Test
    fun `强制更新标记生效`() {
        assertTrue(ReleaseSelector.isMandatory("[强制更新]\n修复考勤口径"))
        assertTrue(ReleaseSelector.isMandatory("  [mandatory] 需要升级"))
        assertFalse(ReleaseSelector.isMandatory("修复考勤口径"))
        assertFalse(ReleaseSelector.isMandatory("说明中提到强制更新但没有标记"))

        assertTrue(ReleaseSelector.select(release(body = "[强制更新]"), current, arm64)?.mandatory == true)
    }

    @Test
    fun `校验文件地址按标签拼接`() {
        assertEquals(
            "https://github.com/michaelchui007/Attendance_tool/releases/download/v0.6.0/SHA256SUMS.txt",
            ReleaseSelector.checksumsUrl("v0.6.0"),
        )
    }
}

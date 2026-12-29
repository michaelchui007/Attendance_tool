package com.attendance.core.data.update

import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse

/** 验证安装包临时文件、提交改名与目录清理。 */
class UpdatePackageStoreTest {
    @TempDir
    lateinit var tempDir: Path

    private val root: File get() = tempDir.toFile()
    private val assetName = "AttendanceTool_0.6.0_android_arm64-v8a.apk"

    @Test
    fun `提交后改名为正式安装包`() {
        val store = UpdatePackageStore(File(root, "updates"))
        val partial = store.partialFile(assetName)
        partial.writeBytes("apk".toByteArray())

        val committed = store.commit(partial, assetName)

        assertEquals(assetName, committed.name)
        assertEquals(root.resolve("updates"), committed.parentFile)
        assertContentEquals("apk".toByteArray(), committed.readBytes())
        assertFalse(partial.exists())
    }

    @Test
    fun `提交后清理目录里的其他文件`() {
        val store = UpdatePackageStore(root)
        val partial = store.partialFile(assetName)
        partial.writeBytes("apk".toByteArray())
        File(root, "old.apk").writeBytes("old".toByteArray())

        store.commit(partial, assetName)

        assertEquals(listOf(assetName), root.listFiles()?.map { it.name })
    }

    @Test
    fun `同名安装包被替换`() {
        val store = UpdatePackageStore(root)
        val first = store.partialFile(assetName)
        first.writeBytes("first".toByteArray())
        store.commit(first, assetName)
        val second = store.partialFile(assetName)
        second.writeBytes("second".toByteArray())

        val committed = store.commit(second, assetName)

        assertContentEquals("second".toByteArray(), committed.readBytes())
    }

    @Test
    fun `丢弃临时文件`() {
        val store = UpdatePackageStore(root)
        val partial = store.partialFile(assetName)
        partial.writeBytes("apk".toByteArray())

        store.discard(partial)

        assertFalse(partial.exists())
        assertEquals(0, root.listFiles()?.size)
    }

    @Test
    fun `清空目录`() {
        val store = UpdatePackageStore(root)
        store.partialFile(assetName).writeBytes("apk".toByteArray())
        File(root, "old.apk").writeBytes("old".toByteArray())

        store.clear()

        assertEquals(0, root.listFiles()?.size)
    }

    @Test
    fun `提交不存在的临时文件时拒绝`() {
        val store = UpdatePackageStore(root)

        val error = assertFailsWith<UpdateException> { store.commit(File(root, "missing.part"), assetName) }

        assertEquals("下载内容不存在：missing.part", error.message)
    }

    @Test
    fun `资产名中的路径分隔符被替换`() {
        val store = UpdatePackageStore(root)

        val partial = store.partialFile("../../evil.apk")

        assertEquals(root, partial.parentFile)
        assertFalse(partial.name.contains('/'))
    }

    @Test
    fun `名称无效时拒绝`() {
        val store = UpdatePackageStore(root)

        assertFailsWith<UpdateException> { store.partialFile("...") }
        assertFailsWith<UpdateException> { store.partialFile("") }
    }
}

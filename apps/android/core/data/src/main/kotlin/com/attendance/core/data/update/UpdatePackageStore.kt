package com.attendance.core.data.update

import java.io.File

/**
 * 已校验安装包的本地存放目录。
 *
 * 下载先写入 `.part` 临时文件，校验通过后再改名为正式文件，中断不会留下可安装的半成品；
 * 每次提交后清理目录里的其他文件，避免旧版本安装包长期占用空间。
 *
 * @param rootDir 存放目录，不存在时在首次写入时创建。
 */
class UpdatePackageStore(private val rootDir: File) {

    /**
     * 返回临时文件位置，下载内容先写在这里。
     *
     * Args:
     *     assetName: 资产文件名。
     *
     * Returns:
     *     `.part` 临时文件。
     *
     * Throws:
     *     UpdateException: 目录无法创建或名称无效。
     */
    fun partialFile(assetName: String): File {
        ensureRoot()
        return File(rootDir, safeName(assetName) + PARTIAL_SUFFIX)
    }

    /**
     * 把校验通过的临时文件改名为正式安装包，并清理目录里的其他文件。
     *
     * Args:
     *     partial: 临时文件。
     *     assetName: 资产文件名。
     *
     * Returns:
     *     正式安装包文件。
     *
     * Throws:
     *     UpdateException: 临时文件不存在或改名失败。
     */
    fun commit(partial: File, assetName: String): File {
        if (!partial.isFile) throw UpdateException("下载内容不存在：${partial.name}")
        val target = File(rootDir, safeName(assetName))
        if (target.exists() && !target.delete()) {
            throw UpdateException("无法替换旧安装包：${target.name}")
        }
        if (!partial.renameTo(target)) {
            throw UpdateException("无法保存安装包：${target.name}")
        }
        rootDir.listFiles()?.forEach { file -> if (file != target) file.delete() }
        return target
    }

    /**
     * 删除下载失败留下的临时文件。
     *
     * Args:
     *     partial: 临时文件。
     */
    fun discard(partial: File) {
        if (partial.exists()) partial.delete()
    }

    /** 删除目录里的全部文件。 */
    fun clear() {
        rootDir.listFiles()?.forEach { it.delete() }
    }

    private fun ensureRoot() {
        if (!rootDir.isDirectory && !rootDir.mkdirs()) {
            throw UpdateException("无法创建更新目录")
        }
    }

    /** 只保留字母、数字、点、下划线和连字符，避免资产名带路径分隔符。 */
    private fun safeName(assetName: String): String {
        val cleaned = assetName.map { character ->
            if (character in 'a'..'z' || character in 'A'..'Z' || character in '0'..'9' ||
                character == '.' || character == '_' || character == '-'
            ) {
                character
            } else {
                '_'
            }
        }.joinToString("")
        val trimmed = cleaned.trim('.').take(NAME_MAX_LENGTH)
        if (trimmed.isEmpty()) throw UpdateException("安装包名称无效：$assetName")
        return trimmed
    }

    private companion object {
        const val PARTIAL_SUFFIX = ".part"
        const val NAME_MAX_LENGTH = 120
    }
}

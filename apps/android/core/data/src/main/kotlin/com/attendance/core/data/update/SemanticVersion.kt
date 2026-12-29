package com.attendance.core.data.update

/**
 * 语义化版本号，只用于比较发布版本。
 *
 * 解析规则与桌面端 Rust 的 semver 一致：必须由三段数字组成，可带预发布标识和构建元数据，
 * 数字段不允许前导零；构建元数据不参与比较。
 */
data class SemanticVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val prerelease: String = "",
) : Comparable<SemanticVersion> {

    /** 是否为预发布版本，正式更新只接受正式版本。 */
    val isPrerelease: Boolean get() = prerelease.isNotEmpty()

    override fun compareTo(other: SemanticVersion): Int {
        major.compareTo(other.major).let { if (it != 0) return it }
        minor.compareTo(other.minor).let { if (it != 0) return it }
        patch.compareTo(other.patch).let { if (it != 0) return it }
        return comparePrerelease(prerelease, other.prerelease)
    }

    override fun toString(): String = buildString {
        append(major).append('.').append(minor).append('.').append(patch)
        if (prerelease.isNotEmpty()) append('-').append(prerelease)
    }

    companion object {
        private val PATTERN =
            Regex("""^(\d+)\.(\d+)\.(\d+)(?:-([0-9A-Za-z.-]+))?(?:\+([0-9A-Za-z.-]+))?$""")

        /**
         * 解析版本号文本，允许带 `v` 或 `V` 前缀。
         *
         * Args:
         *     text: 版本号文本，例如 `v0.5.0` 或 `0.5.0-beta.1`。
         *
         * Returns:
         *     解析后的版本号。
         *
         * Throws:
         *     IllegalArgumentException: 文本不是合法的语义化版本号。
         */
        fun parse(text: String): SemanticVersion {
            val trimmed = text.trim()
            val body = trimmed.removePrefix("v").removePrefix("V")
            val match = PATTERN.matchEntire(body)
                ?: throw IllegalArgumentException("版本号无效：$text")
            val numbers = listOf(match.groupValues[1], match.groupValues[2], match.groupValues[3])
            if (numbers.any { it.length > 1 && it.startsWith('0') }) {
                throw IllegalArgumentException("版本号无效：$text")
            }
            val prerelease = match.groupValues[4]
            if (prerelease.isNotEmpty() && prerelease.split('.').any { !isValidIdentifier(it) }) {
                throw IllegalArgumentException("版本号无效：$text")
            }
            return SemanticVersion(
                major = numbers[0].toInt(),
                minor = numbers[1].toInt(),
                patch = numbers[2].toInt(),
                prerelease = prerelease,
            )
        }

        /** 预发布标识段不能为空，纯数字段不允许前导零。 */
        private fun isValidIdentifier(value: String): Boolean =
            value.isNotEmpty() && !(value.all { it in '0'..'9' } && value.length > 1 && value.startsWith('0'))

        /** 按语义化版本规则比较预发布标识，缺少标识的正式版本更高。 */
        private fun comparePrerelease(left: String, right: String): Int {
            if (left == right) return 0
            if (left.isEmpty()) return 1
            if (right.isEmpty()) return -1
            val leftParts = left.split('.')
            val rightParts = right.split('.')
            for (index in 0 until minOf(leftParts.size, rightParts.size)) {
                val result = compareIdentifier(leftParts[index], rightParts[index])
                if (result != 0) return result
            }
            return leftParts.size.compareTo(rightParts.size)
        }

        /** 数字段按数值比较，数字段小于字母段，其余按字典序。 */
        private fun compareIdentifier(left: String, right: String): Int {
            val leftNumber = left.toIntOrNull()
            val rightNumber = right.toIntOrNull()
            return when {
                leftNumber != null && rightNumber != null -> leftNumber.compareTo(rightNumber)
                leftNumber != null -> -1
                rightNumber != null -> 1
                else -> left.compareTo(right)
            }
        }
    }
}

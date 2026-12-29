package com.attendance.core.excel

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.parsers.ParserConfigurationException
import org.w3c.dom.Attr
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.SAXException

/**
 * 计算不受考勤工具配置表影响的源工作簿内容指纹。
 *
 * 算法与桌面端 `attendance_engine.portable.workbook_fingerprint` 保持一致：
 * 注册 XML 先按元素、属性和文本结构规范化，再与其余包条目一起计算 SHA-256。
 */
object WorkbookIdentity {
    private const val CONFIG_SHEET = "_考勤工具配置"
    private const val MAIN_NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private const val REL_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val XMLNS_NS = "http://www.w3.org/2000/xmlns/"
    private const val WORKBOOK = "xl/workbook.xml"
    private const val RELATIONS = "xl/_rels/workbook.xml.rels"
    private const val CONTENT_TYPES = "[Content_Types].xml"
    private const val WORKSHEET_RELATION = "$REL_NS/worksheet"
    private const val MAX_PACKAGE_BYTES = 256L * 1024L * 1024L
    private const val BUFFER_SIZE = 32 * 1024

    /**
     * 计算完整 SHA-256 指纹。
     *
     * Args:
     *     data: 完整源 xlsx 字节。
     *
     * Returns:
     *     与桌面端 Python 引擎逐字节一致的 64 位小写十六进制摘要。
     */
    fun fingerprint(data: ByteArray): String {
        val entries = readPackage(data)
        val layout = readLayout(entries)
        removeConfiguredParts(layout)

        val digest = MessageDigest.getInstance("SHA-256")
        appendStructuredXml(digest, WORKBOOK, layout.workbook.documentElement)
        appendStructuredXml(digest, RELATIONS, layout.relationships.documentElement)
        appendStructuredXml(digest, CONTENT_TYPES, layout.contentTypes.documentElement)

        val excluded = setOf(WORKBOOK, RELATIONS, CONTENT_TYPES) + layout.configuredTarget
        for (name in entries.keys.sortedWith(CODE_POINT_COMPARATOR)) {
            if (name in excluded) continue
            digest.update(name.toByteArray(Charsets.UTF_8))
            digest.update(0.toByte())
            digest.update(entries.getValue(name))
        }
        return digest.digest().toLowerCaseHex()
    }

    /** 计算指定工作簿的完整 SHA-256 指纹。 */
    fun fingerprint(path: String): String = fingerprint(File(path).readBytes())

    /**
     * 返回用于来源去重和冲突选择的 16 位内容标识。
     *
     * 桌面端同样截取完整指纹的前 16 位，因此该值可跨平台保持一致。
     */
    fun of(path: String): String = fingerprint(path).take(16)

    /** 读取有界且无重复条目的 OOXML 包。 */
    private fun readPackage(data: ByteArray): Map<String, ByteArray> {
        val entries = linkedMapOf<String, ByteArray>()
        var total = 0L
        ZipInputStream(ByteArrayInputStream(data)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                if (entries.containsKey(name)) {
                    throw WorkbookIdentityException("工作簿包重复或解压后过大，无法安全保存配置")
                }
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    val count = zip.read(buffer)
                    if (count < 0) break
                    total += count
                    if (total > MAX_PACKAGE_BYTES) {
                        throw WorkbookIdentityException("工作簿包重复或解压后过大，无法安全保存配置")
                    }
                    output.write(buffer, 0, count)
                }
                entries[name] = output.toByteArray()
                zip.closeEntry()
            }
        }
        if (entries.keys.any(::hasInvalidPackagePath)) {
            throw WorkbookIdentityException("工作簿包包含无效内部路径")
        }
        return entries
    }

    /** 判断包内路径是否含绝对路径或上级目录片段。 */
    private fun hasInvalidPackagePath(name: String): Boolean =
        name.startsWith('/') || name.split('/').any { it == ".." }

    /** 解析工作表注册信息，并校验配置表是否为独立普通工作表。 */
    private fun readLayout(entries: Map<String, ByteArray>): PackageLayout {
        val workbook = parseXml(requiredEntry(entries, WORKBOOK))
        val relationships = parseXml(requiredEntry(entries, RELATIONS))
        val contentTypes = parseXml(requiredEntry(entries, CONTENT_TYPES))
        val sheets = directChildren(workbook.documentElement).firstOrNull {
            expandedName(it) == "{$MAIN_NS}sheets"
        } ?: throw WorkbookIdentityException("工作簿缺少工作表注册信息")

        val links = linkedMapOf<String?, Element>()
        for (link in directChildren(relationships.documentElement)) {
            links[if (link.hasAttribute("Id")) link.getAttribute("Id") else null] = link
        }

        val rows = directChildren(sheets).map { sheet ->
            val relationId = namespacedAttribute(sheet, REL_NS, "id")
            val link = links[relationId] ?: throw WorkbookIdentityException("工作表引用不存在")
            val target = normalizeTarget(link.getAttribute("Target"))
            if (!target.startsWith("xl/") || target.split('/').any { it == ".." } ||
                link.getAttribute("TargetMode") == "External"
            ) {
                throw WorkbookIdentityException("不支持外部工作表引用")
            }
            SheetRegistration(sheet, link, target)
        }
        val configured = rows.filter { it.sheet.getAttribute("name") == CONFIG_SHEET }
        if (configured.size > 1) {
            throw WorkbookIdentityException("配置工作表名称重复")
        }
        val selected = configured.singleOrNull()
        if (selected != null &&
            (selected.link.getAttribute("Type") != WORKSHEET_RELATION ||
                rows.count { it.target == selected.target } != 1)
        ) {
            throw WorkbookIdentityException("配置工作表引用无效或与其他表共用数据")
        }
        return PackageLayout(workbook, relationships, contentTypes, selected)
    }

    /** 取得必需的包条目，缺失时给出明确错误。 */
    private fun requiredEntry(entries: Map<String, ByteArray>, name: String): ByteArray =
        entries[name] ?: throw WorkbookIdentityException("工作簿包缺少必要部件：$name")

    /** 使用禁用外部实体的解析器读取 XML。 */
    private fun parseXml(data: ByteArray): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isCoalescing = true
            // Android 的 DocumentBuilderFactory 不支持 setXIncludeAware；默认值即为 false。
            isExpandEntityReferences = false
            // Android 只实现部分 XML 安全特性，逐项启用并在解析后再次拒绝 DOCTYPE。
            listOf(
                XMLConstants.FEATURE_SECURE_PROCESSING to true,
                "http://apache.org/xml/features/disallow-doctype-decl" to true,
                "http://xml.org/sax/features/external-general-entities" to false,
                "http://xml.org/sax/features/external-parameter-entities" to false,
                "http://apache.org/xml/features/nonvalidating/load-external-dtd" to false,
            ).forEach { (name, value) ->
                try {
                    setFeature(name, value)
                } catch (_: ParserConfigurationException) {
                    // 当前平台不支持该特性；DOCTYPE 会在解析后再次拒绝。
                }
            }
        }
        return try {
            factory.newDocumentBuilder().parse(ByteArrayInputStream(data)).also { document ->
                if (document.doctype != null) {
                    throw WorkbookIdentityException("工作簿 XML 不允许包含 DOCTYPE 或外部实体")
                }
            }
        } catch (error: ParserConfigurationException) {
            throw WorkbookIdentityException("无法安全解析工作簿 XML：${error.message}")
        } catch (error: SAXException) {
            throw WorkbookIdentityException("无法解析工作簿 XML：${error.message}")
        }
    }

    /** 从三个注册 XML 中移除配置表的注册项和内容类型。 */
    private fun removeConfiguredParts(layout: PackageLayout) {
        val configured = layout.configured ?: return
        configured.sheet.parentNode.removeChild(configured.sheet)
        configured.link.parentNode.removeChild(configured.link)
        val root = layout.contentTypes.documentElement
        directChildren(root).filter {
            it.getAttribute("PartName").trimStart('/') == configured.target
        }.forEach { root.removeChild(it) }
    }

    /** 按 Python ElementTree 的结构规则把 XML 写入摘要。 */
    private fun appendStructuredXml(digest: MessageDigest, name: String, root: Element) {
        digest.update(name.toByteArray(Charsets.UTF_8))
        val json = StringBuilder()
        appendElementJson(json, root)
        digest.update(json.toString().toByteArray(Charsets.UTF_8))
    }

    /** 递归追加 `[tag, attributes, text, children]` JSON。 */
    private fun appendElementJson(output: StringBuilder, element: Element) {
        output.append('[')
        appendJsonString(output, expandedName(element))
        output.append(',')
        output.append('[')
        val attributes = element.attributes
        val values = mutableListOf<Pair<String, String>>()
        for (index in 0 until attributes.length) {
            val attribute = attributes.item(index) as Attr
            if (attribute.namespaceURI == XMLNS_NS || attribute.name == "xmlns" ||
                attribute.prefix == "xmlns"
            ) {
                continue
            }
            values += expandedName(attribute) to attribute.value
        }
        values.sortWith { left, right -> CODE_POINT_COMPARATOR.compare(left.first, right.first) }
        values.forEachIndexed { index, (name, value) ->
            if (index > 0) output.append(',')
            output.append('[')
            appendJsonString(output, name)
            output.append(',')
            appendJsonString(output, value)
            output.append(']')
        }
        output.append(']')
        output.append(',')
        appendJsonString(output, leadingText(element))
        output.append(',')
        output.append('[')
        directChildren(element).forEachIndexed { index, child ->
            if (index > 0) output.append(',')
            appendElementJson(output, child)
        }
        output.append(']')
        output.append(']')
    }

    /** 返回首个子元素之前的直接文本，并按 Python `str.strip()` 规则裁剪。 */
    private fun leadingText(element: Element): String {
        val text = StringBuilder()
        var node = element.firstChild
        while (node != null) {
            when (node.nodeType) {
                Node.ELEMENT_NODE -> return text.toString().pythonStrip()
                Node.TEXT_NODE, Node.CDATA_SECTION_NODE -> text.append(node.nodeValue)
            }
            node = node.nextSibling
        }
        return text.toString().pythonStrip()
    }

    /** 返回直接子元素，注释和处理指令与 ElementTree 一样不参与结构。 */
    private fun directChildren(element: Element): List<Element> {
        val children = mutableListOf<Element>()
        var node = element.firstChild
        while (node != null) {
            if (node.nodeType == Node.ELEMENT_NODE) children += node as Element
            node = node.nextSibling
        }
        return children
    }

    /** 把 DOM 名称转换为 ElementTree 使用的 Clark notation。 */
    private fun expandedName(node: Node): String {
        val local = node.localName ?: node.nodeName
        val namespace = node.namespaceURI
        return if (namespace.isNullOrEmpty()) local else "{$namespace}$local"
    }

    /** 读取指定命名空间下的属性；属性不存在时返回空。 */
    private fun namespacedAttribute(element: Element, namespace: String, localName: String): String? {
        val attributes = element.attributes
        for (index in 0 until attributes.length) {
            val attribute = attributes.item(index) as Attr
            if (attribute.namespaceURI == namespace && attribute.localName == localName) {
                return attribute.value
            }
        }
        return null
    }

    /** 规范化关系目标路径，行为与 `posixpath.normpath('xl/' + target)` 一致。 */
    private fun normalizeTarget(target: String): String {
        if (target.startsWith('/')) return target.trimStart('/')
        val parts = mutableListOf<String>()
        for (part in "xl/$target".split('/')) {
            when {
                part.isEmpty() || part == "." -> continue
                part == ".." -> if (parts.isNotEmpty()) parts.removeLast() else parts += part
                else -> parts += part
            }
        }
        return parts.joinToString("/")
    }

    /** 按 Python `json.dumps(..., ensure_ascii=False)` 规则追加字符串。 */
    private fun appendJsonString(output: StringBuilder, value: String) {
        output.append('"')
        for (character in value) {
            when (character) {
                '"' -> output.append("\\\"")
                '\\' -> output.append("\\\\")
                '\b' -> output.append("\\b")
                '\u000C' -> output.append("\\f")
                '\n' -> output.append("\\n")
                '\r' -> output.append("\\r")
                '\t' -> output.append("\\t")
                else -> if (character.code < 0x20) {
                    output.append("\\u")
                    output.append(character.code.toString(16).padStart(4, '0'))
                } else {
                    output.append(character)
                }
            }
        }
        output.append('"')
    }

    /** 按 Python `str.strip()` 的 Unicode 空白集合裁剪两端。 */
    private fun String.pythonStrip(): String {
        var start = 0
        var end = length
        while (start < end && this[start].isPythonWhitespace()) start++
        while (end > start && this[end - 1].isPythonWhitespace()) end--
        return substring(start, end)
    }

    /** 判断字符是否属于 Python `str.isspace()` 集合。 */
    private fun Char.isPythonWhitespace(): Boolean = when (code) {
        0x09, 0x0A, 0x0B, 0x0C, 0x0D, 0x1C, 0x1D, 0x1E, 0x1F, 0x20,
        0x85, 0xA0, 0x1680, 0x2028, 0x2029, 0x202F, 0x205F, 0x3000 -> true
        in 0x2000..0x200A -> true
        else -> false
    }

    /** 将摘要转换为小写十六进制。 */
    private fun ByteArray.toLowerCaseHex(): String {
        val digits = "0123456789abcdef"
        return buildString(size * 2) {
            for (byte in this@toLowerCaseHex) {
                val value = byte.toInt() and 0xFF
                append(digits[value ushr 4])
                append(digits[value and 0x0F])
            }
        }
    }

    /** Python 字符串排序按 Unicode code point，而不是 Java 的 UTF-16 code unit。 */
    private val CODE_POINT_COMPARATOR = Comparator<String> { left, right ->
        var leftIndex = 0
        var rightIndex = 0
        var result = 0
        while (leftIndex < left.length && rightIndex < right.length) {
            val leftPoint = left.codePointAt(leftIndex)
            val rightPoint = right.codePointAt(rightIndex)
            if (leftPoint != rightPoint) {
                result = leftPoint.compareTo(rightPoint)
                break
            }
            leftIndex += Character.charCount(leftPoint)
            rightIndex += Character.charCount(rightPoint)
        }
        if (result == 0) {
            result = (left.length - leftIndex).compareTo(right.length - rightIndex)
        }
        result
    }

    /** 工作表及其关系注册。 */
    private data class SheetRegistration(
        val sheet: Element,
        val link: Element,
        val target: String,
    )

    /** 三个注册 XML 及配置表信息。 */
    private data class PackageLayout(
        val workbook: Document,
        val relationships: Document,
        val contentTypes: Document,
        val configured: SheetRegistration?,
    ) {
        val configuredTarget: Set<String>
            get() = configured?.let { setOf(it.target) } ?: emptySet()
    }
}

/** 工作簿指纹无法安全计算时抛出。 */
class WorkbookIdentityException(message: String) : IllegalArgumentException(message)

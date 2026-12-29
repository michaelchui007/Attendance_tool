package com.attendance.core.data.file

/** 工作簿相关的 MIME 类型，供文件选择、保存和分享统一使用。 */
object WorkbookMimeTypes {
    /** `.xlsx` 工作簿。 */
    const val XLSX: String = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    /** 选择器中用于匹配工作簿的类型集合，部分应用会把 `.xlsx` 报告成通用类型。 */
    val IMPORT_FILTER: Array<String> = arrayOf(
        XLSX,
        "application/vnd.ms-excel",
        "application/octet-stream",
    )
}

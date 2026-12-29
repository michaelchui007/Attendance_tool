package com.attendance.core.excel

import com.attendance.core.engine.SourceReader
import com.attendance.core.engine.model.AttendanceSource

/** 用 Apache POI 读取工作簿并解析为考勤来源。 */
class PoiSourceReader : SourceReader {
    override fun read(path: String): AttendanceSource = WorkbookParser.parse(path)

    /** 返回与桌面端一致的内容标识，用于跨设备去重和来源冲突选择。 */
    override fun identity(path: String): String = WorkbookIdentity.of(path)
}

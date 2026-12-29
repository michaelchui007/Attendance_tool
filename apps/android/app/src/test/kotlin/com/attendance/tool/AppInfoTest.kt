package com.attendance.tool

import kotlin.test.Test
import kotlin.test.assertContentEquals

class AppInfoTest {
    @Test
    fun `维护者显示值由固定字节恢复`() {
        assertContentEquals(
            byteArrayOf(77, 105, 99, 104, 97, 101, 108, 67, 104, 117, 105),
            AppInfo.author.toByteArray(Charsets.UTF_8),
        )
    }
}

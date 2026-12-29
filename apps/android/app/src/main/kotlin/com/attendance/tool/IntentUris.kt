package com.attendance.tool

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat

/**
 * 提取“用其他应用打开”、分享和批量分享入口携带的工作簿 URI。
 *
 * Args:
 *     intent: 系统传入的入口意图。
 *
 * Returns:
 *     去重且保持原始顺序的内容 URI 列表。
 */
fun Intent.attendanceUris(): List<Uri> {
    val primary = listOfNotNull(data)
    val extras = when (action) {
        Intent.ACTION_VIEW -> emptyList()
        Intent.ACTION_SEND -> listOfNotNull(
            IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java),
        )
        Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(
            this,
            Intent.EXTRA_STREAM,
            Uri::class.java,
        ).orEmpty()
        else -> emptyList()
    }
    val clipUris = clipData?.let { clip ->
        (0 until clip.itemCount).mapNotNull { index -> clip.getItemAt(index).uri }
    }.orEmpty()
    return (primary + extras + clipUris).distinct()
}

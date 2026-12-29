package com.attendance.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.attendance.core.designsystem.ErrorBanner
import com.attendance.core.designsystem.PrimaryActionButton
import com.attendance.core.designsystem.SectionCard
import com.attendance.core.model.CalculationSettings
import com.attendance.core.model.DateRule
import java.time.LocalDate
import java.util.UUID

/** 日期规则编辑态，保存前再转换为领域模型。 */
private data class EditableRule(
    val id: String,
    var name: String,
    var startDate: String,
    var endDate: String,
    var workdayStart: String,
    var workdayEnd: String,
    var lunchStart: String,
    var lunchEnd: String,
    var lunchEnabled: Boolean,
)

/**
 * 系统配置页面，编辑标准工时、默认作息、日期段规则和更新来源。
 *
 * Args:
 *     settings: 当前已保存配置。
 *     updateSourceUrl: 应用更新检查地址。
 *     onSave: 保存配置和更新地址。
 *     onReset: 恢复默认配置。
 *     onBack: 返回上一页。
 *     modifier: 页面布局修饰符。
 */
@Composable
fun SettingsScreen(
    settings: CalculationSettings,
    updateSourceUrl: String,
    onSave: (CalculationSettings, String) -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var standardHours by remember { mutableStateOf("") }
    var standardMinutes by remember { mutableStateOf("") }
    var workdayStart by remember { mutableStateOf("") }
    var workdayEnd by remember { mutableStateOf("") }
    var lunchEnabled by remember { mutableStateOf(true) }
    var lunchStart by remember { mutableStateOf("") }
    var lunchEnd by remember { mutableStateOf("") }
    var updateUrl by remember { mutableStateOf("") }
    var validationError by remember { mutableStateOf<String?>(null) }
    val rules = remember { mutableStateListOf<EditableRule>() }

    LaunchedEffect(settings, updateSourceUrl) {
        standardHours = (settings.standardMinutes / 60).toString()
        standardMinutes = (settings.standardMinutes % 60).toString()
        workdayStart = settings.workdayStart
        workdayEnd = settings.workdayEnd
        lunchEnabled = settings.lunchStart != null && settings.lunchEnd != null
        lunchStart = settings.lunchStart.orEmpty()
        lunchEnd = settings.lunchEnd.orEmpty()
        updateUrl = updateSourceUrl
        rules.clear()
        rules.addAll(settings.dateRules.map(::toEditableRule))
        validationError = null
    }

    LazyColumn(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "title") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回")
                }
                Text("系统配置", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
            }
        }
        validationError?.let { message ->
            item(key = "error") {
                ErrorBanner(message = message, onDismiss = { validationError = null })
            }
        }
        item(key = "standard") {
            SectionCard(title = "标准工时") {
                Text(
                    text = "标准工时独立于上下班时间，默认 8 小时，可按公司制度修改。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = standardHours,
                        onValueChange = { standardHours = it.filter(Char::isDigit) },
                        label = { Text("小时") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = standardMinutes,
                        onValueChange = { standardMinutes = it.filter(Char::isDigit) },
                        label = { Text("分钟") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        item(key = "schedule") {
            SectionCard(title = "默认上下班与午休") {
                TimeField("上班时间", workdayStart, { workdayStart = it }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                TimeField("下班时间", workdayEnd, { workdayEnd = it }, Modifier.fillMaxWidth())
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("扣除午休", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = "关闭后按上下班完整跨度计算",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(checked = lunchEnabled, onCheckedChange = { lunchEnabled = it })
                }
                if (lunchEnabled) {
                    Spacer(Modifier.height(12.dp))
                    TimeField("午休开始", lunchStart, { lunchStart = it }, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(12.dp))
                    TimeField("午休结束", lunchEnd, { lunchEnd = it }, Modifier.fillMaxWidth())
                }
            }
        }
        item(key = "rules-title") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("日期段作息", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "用于春节前后等特殊工作时段，优先于默认作息。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                OutlinedButton(onClick = { rules += newRule(workdayStart, workdayEnd, lunchStart, lunchEnd, lunchEnabled) }) {
                    Icon(Icons.Outlined.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("新增")
                }
            }
        }
        items(rules, key = { it.id }) { rule ->
            RuleCard(
                rule = rule,
                onChanged = { updated ->
                    val index = rules.indexOfFirst { it.id == updated.id }
                    if (index >= 0) rules[index] = updated
                },
                onRemove = { rules.removeAll { it.id == rule.id } },
            )
        }
        item(key = "update") {
            SectionCard(title = "应用更新") {
                OutlinedTextField(
                    value = updateUrl,
                    onValueChange = { updateUrl = it },
                    label = { Text("更新检查地址") },
                    supportingText = { Text("可填写自定义 manifest 地址或 GitHub latest-release API 地址") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        item(key = "actions") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(onClick = onReset, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Outlined.RestartAlt, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("恢复默认")
                }
                PrimaryActionButton(
                    text = "保存配置",
                    onClick = {
                        val result = buildSettings(
                            standardHours,
                            standardMinutes,
                            workdayStart,
                            workdayEnd,
                            lunchEnabled,
                            lunchStart,
                            lunchEnd,
                            rules,
                        )
                        result.fold(
                            onSuccess = { value ->
                                validationError = null
                                onSave(value, updateUrl.trim())
                            },
                            onFailure = { error -> validationError = error.message },
                        )
                    },
                    enabled = true,
                    loading = false,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        item(key = "bottom-space") {
            Spacer(Modifier.height(24.dp))
        }
    }
}

/** 时间输入框，格式由保存前校验统一检查。 */
@Composable
private fun TimeField(label: String, value: String, onValueChange: (String) -> Unit, modifier: Modifier) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text("HH:mm") },
        singleLine = true,
        modifier = modifier,
    )
}

/** 单条日期段规则编辑卡片。 */
@Composable
private fun RuleCard(rule: EditableRule, onChanged: (EditableRule) -> Unit, onRemove: () -> Unit) {
    SectionCard(title = rule.name.ifBlank { "未命名规则" }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = rule.name,
                onValueChange = { onChanged(rule.copy(name = it)) },
                label = { Text("规则名称") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onRemove) {
                Icon(Icons.Outlined.Delete, contentDescription = "删除规则")
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                value = rule.startDate,
                onValueChange = { onChanged(rule.copy(startDate = it)) },
                label = { Text("开始日期") },
                placeholder = { Text("yyyy-MM-dd") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = rule.endDate,
                onValueChange = { onChanged(rule.copy(endDate = it)) },
                label = { Text("结束日期") },
                placeholder = { Text("yyyy-MM-dd") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TimeField("上班", rule.workdayStart, { onChanged(rule.copy(workdayStart = it)) }, Modifier.weight(1f))
            TimeField("下班", rule.workdayEnd, { onChanged(rule.copy(workdayEnd = it)) }, Modifier.weight(1f))
        }
        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("扣除午休")
            Switch(
                checked = rule.lunchEnabled,
                onCheckedChange = { onChanged(rule.copy(lunchEnabled = it)) },
            )
        }
        if (rule.lunchEnabled) {
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TimeField("午休开始", rule.lunchStart, { onChanged(rule.copy(lunchStart = it)) }, Modifier.weight(1f))
                TimeField("午休结束", rule.lunchEnd, { onChanged(rule.copy(lunchEnd = it)) }, Modifier.weight(1f))
            }
        }
    }
}

/** 把领域规则转换为可编辑副本。 */
private fun toEditableRule(rule: DateRule) = EditableRule(
    id = rule.id,
    name = rule.name,
    startDate = rule.startDate,
    endDate = rule.endDate,
    workdayStart = rule.workdayStart,
    workdayEnd = rule.workdayEnd,
    lunchStart = rule.lunchStart.orEmpty(),
    lunchEnd = rule.lunchEnd.orEmpty(),
    lunchEnabled = rule.lunchStart != null && rule.lunchEnd != null,
)

/** 新增规则默认沿用当前默认作息，日期从今天开始。 */
private fun newRule(
    workdayStart: String,
    workdayEnd: String,
    lunchStart: String,
    lunchEnd: String,
    lunchEnabled: Boolean,
) = EditableRule(
    id = UUID.randomUUID().toString(),
    name = "特殊作息",
    startDate = LocalDate.now().toString(),
    endDate = LocalDate.now().toString(),
    workdayStart = workdayStart,
    workdayEnd = workdayEnd,
    lunchStart = lunchStart,
    lunchEnd = lunchEnd,
    lunchEnabled = lunchEnabled,
)

/** 校验并构造系统配置，引擎会在保存后再次做严格校验。 */
private fun buildSettings(
    standardHours: String,
    standardMinutes: String,
    workdayStart: String,
    workdayEnd: String,
    lunchEnabled: Boolean,
    lunchStart: String,
    lunchEnd: String,
    rules: List<EditableRule>,
): Result<CalculationSettings> = runCatching {
    val hours = standardHours.toIntOrNull() ?: error("标准工时小时数须为整数")
    val minutes = standardMinutes.toIntOrNull() ?: error("标准工时分钟数须为整数")
    val total = hours * 60 + minutes
    require(total in 1..1440) { "标准工时须为 1～1440 分钟" }
    require(workdayStart.isNotBlank() && workdayEnd.isNotBlank()) { "上下班时间不能为空" }
    if (lunchEnabled) require(lunchStart.isNotBlank() && lunchEnd.isNotBlank()) { "午休时间不能为空" }
    val dateRules = rules.map { rule ->
        val start = runCatching { LocalDate.parse(rule.startDate) }.getOrElse { error("规则“${rule.name}”的开始日期无效") }
        val end = runCatching { LocalDate.parse(rule.endDate) }.getOrElse { error("规则“${rule.name}”的结束日期无效") }
        require(!end.isBefore(start)) { "规则“${rule.name}”的结束日期不能早于开始日期" }
        require(rule.workdayStart.isNotBlank() && rule.workdayEnd.isNotBlank()) { "规则“${rule.name}”的上下班时间不能为空" }
        DateRule(
            id = rule.id,
            name = rule.name.trim(),
            startDate = start.toString(),
            endDate = end.toString(),
            workdayStart = rule.workdayStart,
            workdayEnd = rule.workdayEnd,
            lunchStart = rule.lunchStart.takeIf { rule.lunchEnabled && it.isNotBlank() },
            lunchEnd = rule.lunchEnd.takeIf { rule.lunchEnabled && it.isNotBlank() },
        )
    }
    CalculationSettings(
        standardMinutes = total,
        workdayStart = workdayStart,
        workdayEnd = workdayEnd,
        lunchStart = lunchStart.takeIf { lunchEnabled },
        lunchEnd = lunchEnd.takeIf { lunchEnabled },
        dateRules = dateRules,
    )
}

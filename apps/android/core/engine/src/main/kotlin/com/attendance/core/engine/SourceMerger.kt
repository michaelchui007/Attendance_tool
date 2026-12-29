package com.attendance.core.engine

import com.attendance.core.engine.model.AttendanceSource
import com.attendance.core.engine.model.CompensatoryLeaveRecord
import com.attendance.core.engine.model.GeneralLeaveRecord
import com.attendance.core.engine.model.PunchRecord
import com.attendance.core.engine.model.PunchType
import com.attendance.core.engine.model.RecordSource
import com.attendance.core.engine.model.SourceConflict
import com.attendance.core.engine.model.SourceFile
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale

/** 合并阶段进度回调，字段含义与桌面端 Python 引擎一致。 */
fun interface MergeProgressListener {
    /** 报告当前阶段、当前项、总项和说明。 */
    fun onProgress(stage: String, current: Int, total: Int, message: String)
}

/** 一次缓存读取的结果。 */
data class SourceReadResult(
    val source: AttendanceSource,
    val identity: String,
    val cacheHit: Boolean,
)

/** 多文件合并结果及本次命中的解析缓存数量。 */
data class MergeResult(
    val source: AttendanceSource,
    val cacheHits: Int,
)

/**
 * 在常驻引擎中复用内容未变的解析对象。
 *
 * 缓存按规范路径和文件元数据失效，最多保留 32 份。来源对象及记录均按不可变数据
 * 使用，合并器只创建带来源信息的副本，因此命中缓存时无需再次深拷贝。
 */
class SourceCache(private val maxEntries: Int = DEFAULT_MAX_ENTRIES) {
    private data class Entry(val stamp: FileStamp, val identity: String, val source: AttendanceSource)

    private data class FileStamp(
        val device: Long?,
        val inode: Long?,
        val fileKey: String?,
        val size: Long,
        val modifiedAt: Instant,
        val changedAt: Instant?,
    )

    private val lock = Any()
    private val entries = LinkedHashMap<String, Entry>(16, 0.75f, true)

    init {
        require(maxEntries > 0) { "缓存容量必须为正整数" }
    }

    /**
     * 读取并缓存一个工作簿。
     *
     * Args:
     *     path: 已规范化的源文件路径。
     *     reader: 提供业务解析和稳定内容标识的读取器。
     *
     * Returns:
     *     解析结果、16 位内容标识及是否命中缓存。
     *
     * Raises:
     *     IllegalArgumentException: 读取期间文件发生变化。
     */
    fun read(path: File, reader: SourceReader): SourceReadResult = synchronized(lock) {
        val key = path.path
        val before = fileStamp(path.toPath())
        val cached = entries[key]
        if (cached != null && cached.stamp == before) {
            return@synchronized SourceReadResult(cached.source, cached.identity, true)
        }

        val identityValue = reader.identity(key).trim().lowercase(Locale.ROOT)
        val validIdentity = identityValue.length >= IDENTITY_LENGTH &&
            identityValue.all { it in '0'..'9' || it in 'a'..'f' }
        require(validIdentity) {
            "工作簿内容标识须为至少 16 位十六进制：${path.name}"
        }
        val identity = identityValue.take(IDENTITY_LENGTH)
        val source = reader.read(key)
        val after = fileStamp(path.toPath())
        require(before == after) { "读取期间文件发生变化，请重新导入：${path.name}" }

        entries[key] = Entry(before, identity, source)
        while (entries.size > maxEntries) {
            val eldest = entries.entries.first()
            entries.remove(eldest.key)
        }
        SourceReadResult(source, identity, false)
    }

    /** 读取文件元数据；Unix 扩展可用时同时包含设备号、inode 和状态变更时间。 */
    private fun fileStamp(path: Path): FileStamp {
        val basic = Files.readAttributes(path, BasicFileAttributes::class.java)
        val unix = runCatching { Files.readAttributes(path, "unix:dev,ino,ctime") }.getOrNull()
        return FileStamp(
            device = (unix?.get("dev") as? Number)?.toLong(),
            inode = (unix?.get("ino") as? Number)?.toLong(),
            fileKey = basic.fileKey()?.toString(),
            size = basic.size(),
            modifiedAt = basic.lastModifiedTime().toInstant(),
            changedAt = (unix?.get("ctime") as? FileTime)?.toInstant(),
        )
    }

    private companion object {
        const val DEFAULT_MAX_ENTRIES = 32
        const val IDENTITY_LENGTH = 16
    }
}

/**
 * 合并同一员工的多份考勤报表。
 *
 * 规则与桌面端 `attendance_engine.importer.merge_workbooks` 一致：内容标识去重、
 * 同日版本冲突识别、较早制表时间自动选择、用户来源选择校验及全部来源追溯。
 */
class SourceMerger(
    private val reader: SourceReader,
    private val cache: SourceCache = SourceCache(),
) {
    /**
     * 合并一个或多个工作簿。
     *
     * Args:
     *     paths: 用户选择的原始路径，输出基准仍取第一个路径的规范路径。
     *     sourceChoices: 按日期选择的内容标识。
     *     progress: 可选的解析进度回调。
     *
     * Returns:
     *     合并后的考勤来源和缓存命中数量。
     *
     * Raises:
     *     IllegalArgumentException: 路径无效、文件不可解析、员工不一致或来源选择失效。
     */
    fun merge(
        paths: List<String>,
        sourceChoices: Map<String, String> = emptyMap(),
        progress: MergeProgressListener? = null,
    ): MergeResult {
        require(paths.isNotEmpty() && paths.all { it.isNotBlank() }) {
            "请提供一个或多个有效的源文件路径"
        }
        val resolvedPaths = paths.map(::resolvePath)
        val files = mutableListOf<SourceFile>()
        val originals = mutableListOf<Pair<String, AttendanceSource>>()
        val seen = linkedSetOf<String>()
        var cacheHits = 0

        paths.forEachIndexed { index, inputPath ->
            val path = resolvedPaths[index]
            progress?.onProgress(
                "parse",
                index + 1,
                paths.size,
                "正在读取第 ${index + 1}/${paths.size} 个报表：${path.name}",
            )
            val read = try {
                cache.read(path, reader)
            } catch (error: Exception) {
                throw IllegalArgumentException("无法读取文件 ${path.name}：${error.message}", error)
            }
            cacheHits += if (read.cacheHit) 1 else 0
            val identity = read.identity
            val duplicate = identity in seen
            files += SourceFile(
                id = identity,
                path = path.path,
                name = path.name,
                startDate = read.source.startDate,
                endDate = read.source.endDate,
                duplicateOf = identity.takeIf { duplicate },
                inputPath = inputPath,
                cacheHit = read.cacheHit,
                generatedAt = read.source.generatedAt,
            )
            if (duplicate) return@forEachIndexed

            seen += identity
            originals += identity to withProvenance(read.source, identity, path)
        }

        validateEmployees(originals, files)
        val employeeName = originals.first().second.employeeName
        val employeeAccount = originals.first().second.employeeAccount
        val startDate = originals.minOf { it.second.startDate }
        val endDate = originals.maxOf { it.second.endDate }
        val coveredDates = originals.flatMap { (_, source) -> dateRange(source.startDate, source.endDate) }.toSet()
        val resolution = resolveChoices(originals, findConflicts(originals), sourceChoices)
        val conflicts = resolution.conflicts
        val choices = resolution.choices
        val conflictDates = conflicts.map { it.workDate.toString() }.toSet()
        val retainedChoices = choices.filterKeys { it in conflictDates }

        val records = mergePunches(originals)
        val compensatory = mergeCompensatoryLeave(originals)
        val general = mergeGeneralLeave(originals)
        val source = AttendanceSource(
            inputPath = resolvedPaths.first().path,
            employeeName = employeeName,
            employeeAccount = employeeAccount,
            startDate = startDate,
            endDate = endDate,
            records = records,
            compensatoryLeaveRecords = compensatory,
            leaveRecords = general,
            generatedAt = originals.mapNotNull { it.second.generatedAt }.minOrNull(),
            files = files,
            coveredDates = coveredDates,
            conflicts = conflicts,
            sourceChoices = retainedChoices,
        )
        return MergeResult(source, cacheHits)
    }

    /** 校验所有非重复来源属于同一员工。 */
    private fun validateEmployees(originals: List<Pair<String, AttendanceSource>>, files: List<SourceFile>) {
        val identities = originals.map { it.second.employeeName to it.second.employeeAccount }.toSet()
        if (originals.size > 1 && originals.any { it.second.employeeAccount.isBlank() }) {
            val names = files.filter { it.duplicateOf == null }.joinToString("、") { it.name }
            throw IllegalArgumentException(
                "多个报表缺少员工账号，不能仅凭姓名确认同一员工；" +
                    "请检查源报表身份字段：$names"
            )
        }
        if (identities.size != 1) {
            throw IllegalArgumentException(
                "所选报表包含不同员工，不能合并；请检查文件：" +
                    files.joinToString("、") { it.name }
            )
        }
    }

    /** 为每条原始记录附加唯一来源，合并时再汇总重复记录的全部来源。 */
    private fun withProvenance(source: AttendanceSource, identity: String, path: File): AttendanceSource {
        fun recordSource(sheet: String, row: Int) = RecordSource(identity, path.path, path.name, sheet, row)
        return source.copy(
            records = source.records.map { record ->
                record.copy(sources = listOf(recordSource("打卡详情", record.sourceRow)))
            },
            compensatoryLeaveRecords = source.compensatoryLeaveRecords.map { record ->
                record.copy(sources = listOf(recordSource(record.sourceSheet, record.sourceRow)))
            },
            leaveRecords = source.leaveRecords.map { record ->
                record.copy(sources = listOf(recordSource(record.sourceSheet, record.sourceRow)))
            },
        )
    }

    /** 找出所有重叠日期中原始内容不一致的来源组合。 */
    private fun findConflicts(originals: List<Pair<String, AttendanceSource>>): List<SourceConflict> {
        val signatures = mutableMapOf<Pair<String, LocalDate>, DailySignature>()
        originals.forEach { (identity, source) ->
            dateRange(source.startDate, source.endDate).forEach { day ->
                signatures[identity to day] = dailySignature(source, day)
            }
        }
        val conflictIds = sortedMapOf<LocalDate, MutableSet<String>>()
        for (leftIndex in originals.indices) {
            for (rightIndex in leftIndex + 1 until originals.size) {
                val (leftId, left) = originals[leftIndex]
                val (rightId, right) = originals[rightIndex]
                val overlapStart = maxOf(left.startDate, right.startDate)
                val overlapEnd = minOf(left.endDate, right.endDate)
                if (overlapStart.isAfter(overlapEnd)) continue
                dateRange(overlapStart, overlapEnd).forEach { day ->
                    val different = signatures.getValue(leftId to day) != signatures.getValue(rightId to day)
                    if (different) {
                        conflictIds.getOrPut(day) { linkedSetOf() }.addAll(listOf(leftId, rightId))
                    }
                }
            }
        }
        return conflictIds.map { (day, _) ->
            val ids = originals
                .filter { (_, source) -> !day.isBefore(source.startDate) && !day.isAfter(source.endDate) }
                .map { it.first }
                .sorted()
            SourceConflict(
                workDate = day,
                sourceIds = ids,
                resolved = false,
                selectedSourceId = null,
                reason = CONFLICT_REASON,
            )
        }
    }

    /** 应用用户选择，并在制表时间可比较时自动采用较早版本。 */
    private fun resolveChoices(
        originals: List<Pair<String, AttendanceSource>>,
        unresolved: List<SourceConflict>,
        sourceChoices: Map<String, String>,
    ): ResolvedChoices {
        val sourceById = originals.toMap()
        val choices = linkedMapOf<String, String>()
        choices.putAll(sourceChoices)
        val resolved = unresolved.map { conflict ->
            val key = conflict.workDate.toString()
            val ids = conflict.sourceIds
            var chosen = choices[key]
            if (chosen != null && chosen !in ids) {
                throw IllegalArgumentException("${conflict.workDate} 选择的来源已失效，请重新选择")
            }
            var automatic = false
            if (chosen == null) {
                val dated = ids.mapNotNull { identity ->
                    sourceById.getValue(identity).generatedAt?.let { it to identity }
                }
                if (dated.size == ids.size && dated.map { it.first }.distinct().size > 1) {
                    val oldest = dated.minWith(
                        compareBy<Pair<LocalDateTime, String>> { it.first }.thenBy { it.second }
                    )
                    chosen = oldest.second
                    automatic = true
                }
            }
            if (chosen != null) choices[key] = chosen
            conflict.copy(
                resolved = chosen != null,
                selectedSourceId = chosen,
                automatic = automatic,
                selectionReason = when {
                    automatic -> "较早制表时间的报表优先"
                    chosen != null -> "手动选择来源"
                    else -> ""
                },
            )
        }
        return ResolvedChoices(choices, resolved)
    }

    /** 合并完全相同的打卡，保留每一条来源。 */
    private fun mergePunches(originals: List<Pair<String, AttendanceSource>>): List<PunchRecord> {
        val records = linkedMapOf<PunchKey, PunchRecord>()
        originals.forEach { (_, source) ->
            source.records.forEach { record ->
                val key = PunchKey(record.timestamp, record.punchType, record.location, record.status)
                val existing = records[key]
                records[key] = existing?.copy(sources = existing.sources + record.sources) ?: record
            }
        }
        return records.values.sortedBy { it.timestamp }
    }

    /** 合并同一调休申请，重复来源只保留一次。 */
    private fun mergeCompensatoryLeave(
        originals: List<Pair<String, AttendanceSource>>,
    ): List<CompensatoryLeaveRecord> {
        val records = linkedMapOf<LeaveKey, CompensatoryLeaveRecord>()
        originals.forEach { (_, source) ->
            source.compensatoryLeaveRecords.forEach { record ->
                val key = leaveKey(record)
                val existing = records[key]
                records[key] = existing?.copy(
                    sources = existing.sources + record.sources.filterNot { it in existing.sources }
                ) ?: record
            }
        }
        return records.values.sortedWith(compareBy({ it.workDate }, { it.description }))
    }

    /** 合并同一非调休申请，重复来源只保留一次。 */
    private fun mergeGeneralLeave(originals: List<Pair<String, AttendanceSource>>): List<GeneralLeaveRecord> {
        val records = linkedMapOf<GeneralLeaveKey, GeneralLeaveRecord>()
        originals.forEach { (_, source) ->
            source.leaveRecords.forEach { record ->
                val key = GeneralLeaveKey(
                    record.leaveType,
                    record.quantity,
                    record.unit,
                    record.description,
                    record.itemIndex,
                )
                val existing = records[key]
                records[key] = existing?.copy(
                    sources = existing.sources + record.sources.filterNot { it in existing.sources }
                ) ?: record
            }
        }
        return records.values.sortedWith(compareBy({ it.workDate }, { it.leaveType }, { it.itemIndex }))
    }

    /**
     * 按原始记录生成单日签名。
     *
     * 任一集合不同即形成冲突；不重叠日期的互补记录可自然合并。
     */
    private fun dailySignature(source: AttendanceSource, day: LocalDate): DailySignature {
        val punches = PunchType.entries.associateWith { kind ->
            source.records
                .filter { it.workDate == day && it.punchType == kind }
                .map { PunchKey(it.timestamp, it.punchType, it.location, it.status) }
                .toSet()
        }
        val leaves = source.compensatoryLeaveRecords
            .filter { record -> appliesToDay(record.workDate, record.startAt, record.endAt, day) }
            .map(::leaveKey)
            .toSet()
        val general = source.leaveRecords
            .filter { record -> appliesToDay(record.workDate, record.startAt, record.endAt, day) }
            .map { GeneralLeaveKey(it.leaveType, it.quantity, it.unit, it.description, it.itemIndex) }
            .toSet()
        return DailySignature(punches, leaves, general)
    }

    /** 判断一条申请是否覆盖指定考勤日。 */
    private fun appliesToDay(
        workDate: LocalDate,
        startAt: LocalDateTime?,
        endAt: LocalDateTime?,
        day: LocalDate,
    ): Boolean {
        val hasInterval = startAt != null && endAt != null
        return (hasInterval && !day.isBefore(startAt.toLocalDate()) && !day.isAfter(endAt.toLocalDate())) ||
            workDate == day
    }

    /** 生成与 Python `_leave_key` 等价的调休身份。 */
    private fun leaveKey(record: CompensatoryLeaveRecord): LeaveKey {
        val hasInterval = record.startAt != null && record.endAt != null
        return if (hasInterval) {
            LeaveKey(record.startAt, record.endAt, record.minutes, record.parseWarning)
        } else {
            LeaveKey(
                startAt = null,
                endAt = null,
                minutes = record.minutes,
                // Python 对无区间申请不比较提示文本，避免同一申请因解析提示不同被重复保留。
                parseWarning = "",
                workDate = record.workDate,
                description = record.description,
                itemIndex = record.itemIndex,
            )
        }
    }

    /** 展开 `~` 并解析符号链接，结果与 Python `Path.resolve()` 的用途一致。 */
    private fun resolvePath(value: String): File {
        val home = System.getProperty("user.home").orEmpty()
        val expanded = when {
            value == "~" && home.isNotEmpty() -> home
            value.startsWith("~/") && home.isNotEmpty() -> File(home, value.substring(2)).path
            value.startsWith("~\\") && home.isNotEmpty() -> File(home, value.substring(2)).path
            else -> value
        }
        return File(expanded).canonicalFile
    }

    private data class PunchKey(
        val timestamp: LocalDateTime,
        val punchType: PunchType,
        val location: String,
        val status: String,
    )

    private data class LeaveKey(
        val startAt: LocalDateTime?,
        val endAt: LocalDateTime?,
        val minutes: Int,
        val parseWarning: String,
        val workDate: LocalDate? = null,
        val description: String? = null,
        val itemIndex: Int? = null,
    )

    private data class GeneralLeaveKey(
        val leaveType: String,
        val quantity: Double,
        val unit: String,
        val description: String,
        val itemIndex: Int,
    )

    private data class DailySignature(
        val punches: Map<PunchType, Set<PunchKey>>,
        val compensatoryLeave: Set<LeaveKey>,
        val generalLeave: Set<GeneralLeaveKey>,
    )

    private data class ResolvedChoices(
        val choices: Map<String, String>,
        val conflicts: List<SourceConflict>,
    )

    private companion object {
        const val CONFLICT_REASON = "同日来源版本存在不同打卡或假勤申请"
    }
}

/** 逐日遍历包含两端的日期区间。 */
private fun dateRange(start: LocalDate, end: LocalDate): Sequence<LocalDate> =
    if (start.isAfter(end)) emptySequence()
    else generateSequence(start) { current -> if (current.isBefore(end)) current.plusDays(1) else null }

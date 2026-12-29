package com.attendance.core.excel

import org.apache.poi.ss.usermodel.Cell
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.ss.usermodel.DateUtil
import org.apache.poi.ss.usermodel.Row
import org.apache.poi.ss.usermodel.Sheet
import org.apache.poi.ss.usermodel.Workbook
import org.apache.poi.ss.usermodel.WorkbookFactory
import java.io.Closeable
import java.io.File

/** 只读打开工作簿，按单元格返回带类型的取值。 */
class PoiWorkbook private constructor(private val workbook: Workbook) : Closeable {
    fun hasSheet(name: String): Boolean = workbook.getSheet(name) != null

    fun sheet(name: String): PoiSheet = PoiSheet(workbook.getSheet(name))

    override fun close() = workbook.close()

    companion object {
        fun open(file: File): PoiWorkbook = PoiWorkbook(WorkbookFactory.create(file, null, true))
    }
}

/** 单张工作表，行号从 1 开始、列号从 0 开始，与报表列位置一致。 */
class PoiSheet(private val sheet: Sheet) {
    val title: String get() = sheet.sheetName

    /** 最后一行行号（从 1 开始），空表返回 0。 */
    val lastRowNumber: Int get() = sheet.lastRowNum + 1

    fun cell(rowNumber: Int, columnIndex: Int): CellValue? {
        val row = sheet.getRow(rowNumber - 1) ?: return null
        val cell = row.getCell(columnIndex, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL) ?: return null
        return convert(cell)
    }

    private fun convert(cell: Cell): CellValue? = when (cell.cellType) {
        CellType.STRING -> CellValue.Text(cell.stringCellValue)
        CellType.NUMERIC -> numeric(cell, cell.numericCellValue)
        CellType.BOOLEAN -> CellValue.Bool(cell.booleanCellValue)
        CellType.FORMULA -> when (cell.cachedFormulaResultType) {
            CellType.STRING -> CellValue.Text(cell.stringCellValue)
            CellType.NUMERIC -> numeric(cell, cell.numericCellValue)
            CellType.BOOLEAN -> CellValue.Bool(cell.booleanCellValue)
            else -> null
        }
        else -> null
    }

    /** 日期格式的数值按格式还原为日期时间或时间，与 openpyxl 的类型一致。 */
    private fun numeric(cell: Cell, value: Double): CellValue {
        if (!DateUtil.isCellDateFormatted(cell)) return CellValue.Number(value)
        val stamp = cell.localDateTimeCellValue
        return if (isTimeOnly(cell.cellStyle?.dataFormatString)) CellValue.Time(stamp.toLocalTime())
        else CellValue.DateTime(stamp)
    }

    private fun isTimeOnly(format: String?): Boolean {
        val text = format?.lowercase() ?: return false
        return text.contains('h') && !text.contains('y') && !text.contains('d')
    }
}

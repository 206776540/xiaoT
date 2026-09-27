package com.xiaot.jizhang.util

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 最小 xlsx 生成器（需求 3：一键导出 Excel）。
 *
 * 【为什么自己写】Apache POI 在 Android 上有 10MB+ 的依赖和一坨脱糖问题，
 * 而我们只需要「一行行数据导出来能双击打开」这一个功能。
 *
 * xlsx 本质就是一个 zip，里面装着几个 XML。最小可用集合是这 5 个文件：
 *   [Content_Types].xml
 *   _rels/.rels
 *   xl/workbook.xml
 *   xl/_rels/workbook.xml.rels
 *   xl/worksheets/sheet1.xml
 *
 * 单元格文字用 `t="inlineStr"` 内联，省掉 sharedStrings 表，结构更简单。
 */
object XlsxWriter {

    /** 一个单元格 */
    sealed interface Cell
    data class TextCell(val text: String) : Cell
    data class NumberCell(val value: Double) : Cell
    data class IntCell(val value: Long) : Cell
    object BlankCell : Cell

    data class Sheet(val name: String, val rows: List<List<Cell>>)

    /** 把列下标转成 Excel 的列名：0 -> A，25 -> Z，26 -> AA */
    fun columnLetter(index: Int): String {
        require(index >= 0) { "列下标不能为负" }
        var n = index
        val sb = StringBuilder()
        while (true) {
            sb.insert(0, ('A'.code + (n % 26)).toChar())
            n = n / 26 - 1
            if (n < 0) break
        }
        return sb.toString()
    }

    /** XML 转义，并去掉 XML 不允许的控制字符 */
    fun escapeXml(raw: String): String {
        val sb = StringBuilder(raw.length + 16)
        for (ch in raw) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> {
                    // XML 1.0 不允许这些控制字符，留着会让 Excel 打不开
                    if (ch.code < 0x20 && ch != '\t' && ch != '\n' && ch != '\r') continue
                    sb.append(ch)
                }
            }
        }
        return sb.toString()
    }

    /** sheet 名字有长度和字符限制，这里统一清洗 */
    fun sanitizeSheetName(raw: String): String {
        var s = raw.replace(Regex("[\\\\/*?\\[\\]:]"), "_")
        if (s.isBlank()) s = "Sheet1"
        if (s.length > 31) s = s.substring(0, 31)
        return s
    }

    /** 生成 xlsx 字节 */
    fun write(sheet: Sheet): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putText("[Content_Types].xml", CONTENT_TYPES)
            zip.putText("_rels/.rels", ROOT_RELS)
            zip.putText("xl/workbook.xml", workbookXml(sanitizeSheetName(sheet.name)))
            zip.putText("xl/_rels/workbook.xml.rels", WORKBOOK_RELS)
            zip.putText("xl/worksheets/sheet1.xml", sheetXml(sheet.rows))
        }
        return out.toByteArray()
    }

    private fun ZipOutputStream.putText(name: String, text: String) {
        putNextEntry(ZipEntry(name))
        write(text.toByteArray(Charsets.UTF_8))
        closeEntry()
    }

    private fun workbookXml(sheetName: String) = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="${escapeXml(sheetName)}" sheetId="1" r:id="rId1"/></sheets></workbook>
    """.trimIndent()

    private fun sheetXml(rows: List<List<Cell>>): String {
        val sb = StringBuilder(4096)
        sb.append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        sb.append("""<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
        rows.forEachIndexed { rowIdx, row ->
            val rowNum = rowIdx + 1
            sb.append("""<row r="$rowNum">""")
            row.forEachIndexed { colIdx, cell ->
                val ref = columnLetter(colIdx) + rowNum
                when (cell) {
                    is TextCell -> {
                        sb.append("""<c r="$ref" t="inlineStr"><is><t xml:space="preserve">""")
                        sb.append(escapeXml(cell.text))
                        sb.append("</t></is></c>")
                    }
                    is NumberCell -> {
                        sb.append("""<c r="$ref"><v>""").append(formatNumber(cell.value)).append("</v></c>")
                    }
                    is IntCell -> {
                        sb.append("""<c r="$ref"><v>""").append(cell.value).append("</v></c>")
                    }
                    BlankCell -> Unit   // 空单元格直接跳过
                }
            }
            sb.append("</row>")
        }
        sb.append("</sheetData></worksheet>")
        return sb.toString()
    }

    /** 用固定的小数点写法，避免出现 1.0E10 这种科学计数法让 Excel 认错 */
    private fun formatNumber(v: Double): String {
        if (v == v.toLong().toDouble()) return v.toLong().toString()
        return String.format(java.util.Locale.US, "%.2f", v)
    }

    // ---------------- 固定部件 ----------------

    private val CONTENT_TYPES = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/></Types>
    """.trimIndent()

    private val ROOT_RELS = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>
    """.trimIndent()

    private val WORKBOOK_RELS = """
        <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
        <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/></Relationships>
    """.trimIndent()

    /** MIME 类型，SAF 保存对话框要用 */
    const val MIME_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
}

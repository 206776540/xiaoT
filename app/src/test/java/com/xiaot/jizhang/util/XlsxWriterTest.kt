package com.xiaot.jizhang.util

import com.xiaot.jizhang.data.TxType
import java.io.ByteArrayInputStream
import java.time.LocalDate
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * xlsx 生成器测试（需求 3）。
 *
 * 重点：
 *  - 生成的是不是一个**合法的 zip**，里面有没有那 5 个必需部件
 *  - XML 转义对不对（中文、&、<、引号）
 *  - 控制字符要剔掉，否则 Excel 会打不开
 */
class XlsxWriterTest {

    private fun unzip(bytes: ByteArray): Map<String, String> {
        val map = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zin ->
            var e = zin.nextEntry
            while (e != null) {
                map[e.name] = zin.readBytes().toString(Charsets.UTF_8)
                zin.closeEntry()
                e = zin.nextEntry
            }
        }
        return map
    }

    private fun simpleSheet() = XlsxWriter.Sheet(
        name = "日常",
        rows = listOf(
            listOf(XlsxWriter.TextCell("日期"), XlsxWriter.TextCell("金额")),
            listOf(XlsxWriter.TextCell("2026-09-26"), XlsxWriter.NumberCell(-28.5))
        )
    )

    // ---------- 列名 ----------

    @Test
    fun `列名从A开始`() {
        assertEquals("A", XlsxWriter.columnLetter(0))
        assertEquals("B", XlsxWriter.columnLetter(1))
        assertEquals("Z", XlsxWriter.columnLetter(25))
    }

    @Test
    fun `超过26列进位成两个字母`() {
        assertEquals("AA", XlsxWriter.columnLetter(26))
        assertEquals("AB", XlsxWriter.columnLetter(27))
        assertEquals("AZ", XlsxWriter.columnLetter(51))
        assertEquals("BA", XlsxWriter.columnLetter(52))
    }

    @Test(expected = IllegalArgumentException::class)
    fun `负数列下标报错`() {
        XlsxWriter.columnLetter(-1)
    }

    // ---------- XML 转义 ----------

    @Test
    fun `转义特殊字符`() {
        assertEquals("a&amp;b", XlsxWriter.escapeXml("a&b"))
        assertEquals("a&lt;b&gt;c", XlsxWriter.escapeXml("a<b>c"))
        assertEquals("&quot;x&quot;", XlsxWriter.escapeXml("\"x\""))
        assertEquals("it&apos;s", XlsxWriter.escapeXml("it's"))
    }

    @Test
    fun `中文原样保留`() {
        assertEquals("餐饮 午餐", XlsxWriter.escapeXml("餐饮 午餐"))
    }

    /** 控制字符会让 Excel 直接报「文件损坏」，必须剔掉 */
    @Test
    fun `剔除XML不允许的控制字符`() {
        val dirty = "正常\u0000文本\u0001带\u001F控制符"
        val clean = XlsxWriter.escapeXml(dirty)
        assertEquals("正常文本带控制符", clean)
        assertFalse(clean.contains('\u0000'))
        assertFalse(clean.contains('\u001F'))
    }

    @Test
    fun `保留制表符和换行`() {
        assertTrue(XlsxWriter.escapeXml("a\tb").contains('\t'))
        assertTrue(XlsxWriter.escapeXml("a\nb").contains('\n'))
    }

    // ---------- sheet 名清洗 ----------

    @Test
    fun `sheet名里的非法字符被替换`() {
        assertEquals("日_常", XlsxWriter.sanitizeSheetName("日/常"))
        // Excel 不允许的 7 个字符： \ / * ? [ ] :
        // 输入 a\b/c?d[e] 一共 5 个非法字符（\ / ? [ ]），全部换成下划线
        assertEquals("a_b_c_d_e_", XlsxWriter.sanitizeSheetName("a\\b/c?d[e]"))
        assertEquals("12_34_56", XlsxWriter.sanitizeSheetName("12:34*56"))
    }

    @Test
    fun `sheet名超过31字符会被截断`() {
        val long = "一二三四五六七八九十一二三四五六七八九十一二三四五六七八九十一二三四五"
        assertTrue(long.length > 31)
        assertEquals(31, XlsxWriter.sanitizeSheetName(long).length)
    }

    @Test
    fun `空sheet名有兜底`() {
        assertEquals("Sheet1", XlsxWriter.sanitizeSheetName("   "))
    }

    // ---------- 生成的文件结构 ----------

    @Test
    fun `生成的字节是非空的`() {
        assertTrue(XlsxWriter.write(simpleSheet()).isNotEmpty())
    }

    @Test
    fun `xlsx里必须有5个必需部件`() {
        val files = unzip(XlsxWriter.write(simpleSheet()))
        val required = listOf(
            "[Content_Types].xml",
            "_rels/.rels",
            "xl/workbook.xml",
            "xl/_rels/workbook.xml.rels",
            "xl/worksheets/sheet1.xml"
        )
        required.forEach { name ->
            assertTrue("缺少必需部件：$name", files.containsKey(name))
        }
        assertEquals(5, files.size)
    }

    @Test
    fun `每个部件都是合法XML开头`() {
        val files = unzip(XlsxWriter.write(simpleSheet()))
        files.forEach { (name, content) ->
            assertTrue("$name 应该以 XML 声明开头", content.trimStart().startsWith("<?xml"))
        }
    }

    @Test
    fun `sheet名出现在workbook里`() {
        val files = unzip(XlsxWriter.write(simpleSheet()))
        assertTrue(files["xl/workbook.xml"]!!.contains("name=\"日常\""))
    }

    @Test
    fun `单元格内容写进了sheet`() {
        val sheet = unzip(XlsxWriter.write(simpleSheet()))["xl/worksheets/sheet1.xml"]!!
        assertTrue(sheet.contains("2026-09-26"))
        assertTrue(sheet.contains("日期"))
        // NumberCell 统一按两位小数写，避免 Excel 把一个单元格的格式猜来猜去
        assertTrue(sheet.contains("<v>-28.50</v>"))
    }

    @Test
    fun `单元格引用带行列号`() {
        val sheet = unzip(XlsxWriter.write(simpleSheet()))["xl/worksheets/sheet1.xml"]!!
        assertTrue(sheet.contains("""r="A1""""))
        assertTrue(sheet.contains("""r="B1""""))
        assertTrue(sheet.contains("""r="A2""""))
        assertTrue(sheet.contains("""r="B2""""))
    }

    @Test
    fun `行号从1开始`() {
        val sheet = unzip(XlsxWriter.write(simpleSheet()))["xl/worksheets/sheet1.xml"]!!
        assertTrue(sheet.contains("""<row r="1">"""))
        assertTrue(sheet.contains("""<row r="2">"""))
        assertFalse(sheet.contains("""<row r="0">"""))
    }

    @Test
    fun `空单元格被跳过不写`() {
        val s = XlsxWriter.Sheet("t", listOf(listOf(XlsxWriter.TextCell("a"), XlsxWriter.BlankCell, XlsxWriter.TextCell("c"))))
        val sheet = unzip(XlsxWriter.write(s))["xl/worksheets/sheet1.xml"]!!
        assertTrue(sheet.contains("""r="A1""""))
        assertFalse("B1 应该被跳过", sheet.contains("""r="B1""""))
        assertTrue(sheet.contains("""r="C1""""))
    }

    @Test
    fun `特殊字符在最终文件里是转义过的`() {
        val s = XlsxWriter.Sheet("t", listOf(listOf(XlsxWriter.TextCell("A&B <C>"))))
        val sheet = unzip(XlsxWriter.write(s))["xl/worksheets/sheet1.xml"]!!
        assertTrue(sheet.contains("A&amp;B &lt;C&gt;"))
        assertFalse(sheet.contains("A&B <C>"))
    }

    @Test
    fun `整数金额不会写成科学计数法`() {
        val s = XlsxWriter.Sheet("t", listOf(listOf(XlsxWriter.NumberCell(1000.0))))
        val sheet = unzip(XlsxWriter.write(s))["xl/worksheets/sheet1.xml"]!!
        assertTrue(sheet.contains("<v>1000</v>"))
        assertFalse(sheet.contains("E"))
    }

    @Test
    fun `大额也不出科学计数法`() {
        val s = XlsxWriter.Sheet("t", listOf(listOf(XlsxWriter.NumberCell(12345678.0))))
        val sheet = unzip(XlsxWriter.write(s))["xl/worksheets/sheet1.xml"]!!
        assertTrue(sheet.contains("<v>12345678</v>"))
    }

    @Test
    fun `小数保留两位`() {
        val s = XlsxWriter.Sheet("t", listOf(listOf(XlsxWriter.NumberCell(-28.5))))
        val sheet = unzip(XlsxWriter.write(s))["xl/worksheets/sheet1.xml"]!!
        assertTrue(sheet.contains("<v>-28.50</v>"))
    }

    @Test
    fun `整数单元格`() {
        val s = XlsxWriter.Sheet("t", listOf(listOf(XlsxWriter.IntCell(42))))
        val sheet = unzip(XlsxWriter.write(s))["xl/worksheets/sheet1.xml"]!!
        assertTrue(sheet.contains("<v>42</v>"))
    }

    @Test
    fun `空表格也能生成`() {
        val bytes = XlsxWriter.write(XlsxWriter.Sheet("空", emptyList()))
        val files = unzip(bytes)
        assertEquals(5, files.size)
        assertTrue(files["xl/worksheets/sheet1.xml"]!!.contains("<sheetData></sheetData>"))
    }

    @Test
    fun `两次生成的内容一致`() {
        assertTrue(XlsxWriter.write(simpleSheet()).contentEquals(XlsxWriter.write(simpleSheet())))
    }

    @Test
    fun `MIME类型正确`() {
        assertEquals(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            XlsxWriter.MIME_TYPE
        )
    }
}

/**
 * 导出内容组装测试（需求 3）。
 */
class ExportBuilderTest {

    private fun tx(
        id: Long,
        day: LocalDate,
        cents: Long,
        type: TxType = TxType.EXPENSE,
        catId: Long = 1L,
        note: String = "",
        createdAt: Long = id * 1000
    ) = com.xiaot.jizhang.data.TransactionEntity(
        id = id,
        ledgerId = 1L,
        type = type.name,
        amountCents = cents,
        categoryId = catId,
        note = note,
        dateEpochDay = day.toEpochDay(),
        photoName = null,
        createdAt = createdAt,
        updatedAt = createdAt
    )

    private fun cat(id: Long, name: String) = com.xiaot.jizhang.data.CategoryEntity(
        id = id, name = name, emoji = "🍚", type = TxType.EXPENSE.name,
        sortOrder = 0, isBuiltIn = true, createdAt = 0, updatedAt = 0
    )

    private val cats = mapOf(1L to cat(1, "餐饮"), 2L to cat(2, "购物"))
    private val d26 = LocalDate.of(2026, 9, 26)

    private fun textOf(cell: XlsxWriter.Cell): String = (cell as XlsxWriter.TextCell).text

    // ---------- 表头 ----------

    @Test
    fun `表头正确`() {
        val r = ExportBuilder.build(emptyList(), cats, "日常", "2026年9月")
        assertEquals(listOf("日期", "星期", "类型", "分类", "备注", "金额(元)"), ExportBuilder.HEADERS)
        assertEquals(ExportBuilder.HEADERS, r.rows[0].map { textOf(it) })
    }

    // ---------- 行数与顺序 ----------

    @Test
    fun `空数据只有表头和合计两行`() {
        val r = ExportBuilder.build(emptyList(), cats, "日常", "2026年9月")
        assertEquals(2, r.rows.size)
        assertEquals(0, r.dataCount)
    }

    @Test
    fun `数据行数正确`() {
        val list = listOf(tx(1, d26, 1000), tx(2, d26, 2000), tx(3, d26, 3000))
        val r = ExportBuilder.build(list, cats, "日常", "2026年9月")
        assertEquals(3 + 2, r.rows.size)   // 表头 + 3 条 + 合计
        assertEquals(3, r.dataCount)
    }

    @Test
    fun `数据按日期升序排列`() {
        val list = listOf(
            tx(1, LocalDate.of(2026, 9, 28), 100),
            tx(2, LocalDate.of(2026, 9, 26), 200),
            tx(3, LocalDate.of(2026, 9, 27), 300)
        )
        val r = ExportBuilder.build(list, cats, "日常", "2026年9月")
        assertEquals("2026-09-26", textOf(r.rows[1][0]))
        assertEquals("2026-09-27", textOf(r.rows[2][0]))
        assertEquals("2026-09-28", textOf(r.rows[3][0]))
    }

    @Test
    fun `同一天按记账时间升序`() {
        val list = listOf(
            tx(1, d26, 100, createdAt = 3000),
            tx(2, d26, 200, createdAt = 1000),
            tx(3, d26, 300, createdAt = 2000)
        )
        val r = ExportBuilder.build(list, cats, "日常", "2026年9月")
        // 记账时间顺序：id2(1000) -> id3(2000) -> id1(3000)
        // 金额分别是 -2.00 / -3.00 / -1.00 元（支出为负）
        val amounts = (1..3).map { (r.rows[it][5] as XlsxWriter.NumberCell).value }
        assertEquals(listOf(-2.0, -3.0, -1.0), amounts)
    }

    // ---------- 每列内容 ----------

    @Test
    fun `日期格式是YYYY-MM-DD`() {
        val r = ExportBuilder.build(listOf(tx(1, d26, 100)), cats, "日常", "2026年9月")
        assertEquals("2026-09-26", textOf(r.rows[1][0]))
    }

    @Test
    fun `月份和日补零`() {
        val r = ExportBuilder.build(listOf(tx(1, LocalDate.of(2026, 1, 5), 100)), cats, "日常", "2026年1月")
        assertEquals("2026-01-05", textOf(r.rows[1][0]))
    }

    @Test
    fun `星期列`() {
        val r = ExportBuilder.build(listOf(tx(1, LocalDate.of(2026, 1, 5), 100)), cats, "日常", "2026年1月")
        assertEquals("星期一", textOf(r.rows[1][1]))
    }

    @Test
    fun `类型列区分收支`() {
        val list = listOf(tx(1, d26, 100, TxType.EXPENSE), tx(2, d26, 200, TxType.INCOME))
        val r = ExportBuilder.build(list, cats, "日常", "2026年9月")
        assertEquals("支出", textOf(r.rows[1][2]))
        assertEquals("收入", textOf(r.rows[2][2]))
    }

    @Test
    fun `分类列换成名字`() {
        val r = ExportBuilder.build(listOf(tx(1, d26, 100, catId = 2L)), cats, "日常", "2026年9月")
        assertEquals("购物", textOf(r.rows[1][3]))
    }

    @Test
    fun `找不到分类时显示未知分类而不是崩溃`() {
        val r = ExportBuilder.build(listOf(tx(1, d26, 100, catId = 999L)), cats, "日常", "2026年9月")
        assertEquals("未知分类", textOf(r.rows[1][3]))
    }

    @Test
    fun `备注列`() {
        val r = ExportBuilder.build(listOf(tx(1, d26, 100, note = "午饭")), cats, "日常", "2026年9月")
        assertEquals("午饭", textOf(r.rows[1][4]))
    }

    // ---------- 金额符号（关键）----------

    @Test
    fun `支出是负数`() {
        val r = ExportBuilder.build(listOf(tx(1, d26, 2850, TxType.EXPENSE)), cats, "日常", "2026年9月")
        assertEquals(-28.5, (r.rows[1][5] as XlsxWriter.NumberCell).value, 0.001)
    }

    @Test
    fun `收入是正数`() {
        val r = ExportBuilder.build(listOf(tx(1, d26, 500000, TxType.INCOME)), cats, "日常", "2026年9月")
        assertEquals(5000.0, (r.rows[1][5] as XlsxWriter.NumberCell).value, 0.001)
    }

    /** 带符号的意义：在 Excel 里直接 SUM 金额列就是结余 */
    @Test
    fun `金额列求和等于结余`() {
        val list = listOf(
            tx(1, d26, 10000, TxType.EXPENSE),
            tx(2, d26, 50000, TxType.INCOME),
            tx(3, d26, 20000, TxType.EXPENSE)
        )
        val r = ExportBuilder.build(list, cats, "日常", "2026年9月")
        val sum = (1..3).sumOf { (r.rows[it][5] as XlsxWriter.NumberCell).value }
        // -100 + 500 - 200 = 200 元
        assertEquals(200.0, sum, 0.001)
    }

    // ---------- 合计行 ----------

    @Test
    fun `合计行统计收入支出结余`() {
        val list = listOf(
            tx(1, d26, 10000, TxType.EXPENSE),
            tx(2, d26, 50000, TxType.INCOME)
        )
        val r = ExportBuilder.build(list, cats, "日常", "2026年9月")
        val last = r.rows.last()
        assertEquals("合计", textOf(last[0]))
        assertTrue(textOf(last[2]).contains("500.00"))
        assertTrue(textOf(last[3]).contains("100.00"))
        assertTrue(textOf(last[4]).contains("400.00"))
        assertEquals(400.0, (last[5] as XlsxWriter.NumberCell).value, 0.001)
    }

    @Test
    fun `合计金额与返回值一致`() {
        val list = listOf(tx(1, d26, 12345, TxType.EXPENSE), tx(2, d26, 67890, TxType.INCOME))
        val r = ExportBuilder.build(list, cats, "日常", "2026年9月")
        assertEquals(12345L, r.expenseCents)
        assertEquals(67890L, r.incomeCents)
    }

    // ---------- 文件名 ----------

    @Test
    fun `文件名带账本和周期`() {
        val n = ExportBuilder.fileNameFor("日常", "2026年9月")
        assertTrue(n.startsWith("小T记账_"))
        assertTrue(n.contains("日常"))
        assertTrue(n.endsWith(".xlsx"))
    }

    @Test
    fun `文件名里的非法字符被替换`() {
        val n = ExportBuilder.fileNameFor("日/常", "2026年9月")
        assertFalse(n.contains("/"))
    }

    @Test
    fun `文件名不含空格`() {
        assertFalse(ExportBuilder.fileNameFor("我的 日常", "2026年9月").contains(" "))
    }

    @Test
    fun `不同账本周期产生不同文件名`() {
        assertNotEquals(
            ExportBuilder.fileNameFor("日常", "2026年9月"),
            ExportBuilder.fileNameFor("装修", "2026年9月")
        )
    }

    // ---------- 端到端 ----------

    @Test
    fun `能生成合法的xlsx且内容可读`() {
        val list = listOf(
            tx(1, d26, 2850, TxType.EXPENSE, note = "午饭 & 咖啡"),
            tx(2, d26, 500000, TxType.INCOME, catId = 2L, note = "工资")
        )
        val r = ExportBuilder.build(list, cats, "日常", "2026年9月")
        val bytes = ExportBuilder.toXlsx(r)
        assertTrue(bytes.isNotEmpty())

        // 解压出来看内容
        val map = mutableMapOf<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zin ->
            var e = zin.nextEntry
            while (e != null) {
                map[e.name] = zin.readBytes().toString(Charsets.UTF_8)
                zin.closeEntry()
                e = zin.nextEntry
            }
        }
        assertEquals(5, map.size)
        val sheet = map["xl/worksheets/sheet1.xml"]!!
        assertTrue("中文备注要能读出来", sheet.contains("午饭 &amp; 咖啡"))
        assertTrue("要有合计行", sheet.contains("合计"))
        assertEquals("日常", XlsxWriter.sanitizeSheetName(r.sheetName))
    }

    @Test
    fun `sheet名用账本名`() {
        val r = ExportBuilder.build(emptyList(), cats, "装修", "2026年9月")
        assertEquals("装修", r.sheetName)
    }
}

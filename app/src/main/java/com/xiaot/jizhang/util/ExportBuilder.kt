package com.xiaot.jizhang.util

import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.data.TransactionEntity
import com.xiaot.jizhang.data.TxType
import java.time.LocalDate

/**
 * 导出内容组装（需求 3）。
 *
 * 表格结构（第 1 行表头、中间数据、最后一行合计）：
 *
 * | 日期 | 星期 | 类型 | 分类 | 备注 | 金额(元) |
 *
 * 金额用**带符号**的数：支出为负、收入为正，这样在 Excel 里直接 SUM 就是结余。
 */
object ExportBuilder {

    val HEADERS = listOf("日期", "星期", "类型", "分类", "备注", "金额(元)")

    data class ExportResult(
        val sheetName: String,
        val fileName: String,
        val rows: List<List<XlsxWriter.Cell>>,
        val dataCount: Int,
        val incomeCents: Long,
        val expenseCents: Long
    )

    /** 把分转成元（保留两位），用于导出 */
    private fun centsToYuan(cents: Long): Double = cents / 100.0

    /**
     * @param transactions 要导出的账目（内部会按日期升序重排，方便阅读）
     * @param categories   分类表，用来把 id 换成名字
     */
    fun build(
        transactions: List<TransactionEntity>,
        categories: Map<Long, CategoryEntity>,
        ledgerName: String,
        periodLabel: String
    ): ExportResult {
        val sorted = transactions.sortedWith(
            compareBy({ it.dateEpochDay }, { it.createdAt })
        )

        val rows = mutableListOf<List<XlsxWriter.Cell>>()
        rows.add(HEADERS.map { XlsxWriter.TextCell(it) })

        var income = 0L
        var expense = 0L

        sorted.forEach { tx ->
            val isIncome = tx.type == TxType.INCOME.name
            if (isIncome) income += tx.amountCents else expense += tx.amountCents

            val date = LocalDate.ofEpochDay(tx.dateEpochDay)
            val signedYuan = centsToYuan(if (isIncome) tx.amountCents else -tx.amountCents)

            rows.add(
                listOf(
                    XlsxWriter.TextCell("${date.year}-" + pad(date.monthValue) + "-" + pad(date.dayOfMonth)),
                    XlsxWriter.TextCell(DateUtils.weekName(date)),
                    XlsxWriter.TextCell(if (isIncome) "收入" else "支出"),
                    XlsxWriter.TextCell(categories[tx.categoryId]?.name ?: "未知分类"),
                    XlsxWriter.TextCell(tx.note),
                    XlsxWriter.NumberCell(signedYuan)
                )
            )
        }

        // 合计行
        rows.add(
            listOf(
                XlsxWriter.TextCell("合计"),
                XlsxWriter.BlankCell,
                XlsxWriter.TextCell("收入 " + Money.formatCents(income)),
                XlsxWriter.TextCell("支出 " + Money.formatCents(expense)),
                XlsxWriter.TextCell("结余 " + Money.formatCents(income - expense)),
                XlsxWriter.NumberCell(centsToYuan(income - expense))
            )
        )

        return ExportResult(
            sheetName = XlsxWriter.sanitizeSheetName(ledgerName),
            fileName = fileNameFor(ledgerName, periodLabel),
            rows = rows,
            dataCount = sorted.size,
            incomeCents = income,
            expenseCents = expense
        )
    }

    private fun pad(v: Int) = if (v < 10) "0$v" else "$v"

    /**
     * 文件名，如 `小T记账_日常_2026年9月.xlsx`。
     * 会把文件名里不允许的字符换掉。
     */
    fun fileNameFor(ledgerName: String, periodLabel: String): String {
        val clean = (ledgerName + "_" + periodLabel)
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .replace(Regex("\\s+"), "")
        return "小T记账_$clean.xlsx"
    }

    /** 生成 xlsx 字节 */
    fun toXlsx(result: ExportResult): ByteArray =
        XlsxWriter.write(XlsxWriter.Sheet(result.sheetName, result.rows))
}

package com.xiaot.jizhang.ui.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 导航结构测试。
 *
 * 对应 PRD 2.1 / 2.2 / 2.4：
 *   底部 5 格 = 明细 ｜ 图表 ｜ ＋ ｜ 预算 ｜ 我的
 *   ＋ 不是页面；记账页不在导航里。
 */
class RoutesTest {

    @Test
    fun `主干页正好四个`() {
        assertEquals(4, Routes.mainRoutes.size)
    }

    @Test
    fun `主干页是明细图表预算我的`() {
        assertTrue(Routes.DETAIL in Routes.mainRoutes)
        assertTrue(Routes.CHART in Routes.mainRoutes)
        assertTrue(Routes.BUDGET in Routes.mainRoutes)
        assertTrue(Routes.MINE in Routes.mainRoutes)
    }

    /** PRD 2.4：记账页由 ＋ 触发，是弹出页不是 Tab */
    @Test
    fun `记账页不在底部导航里`() {
        assertFalse(Routes.RECORD in Routes.mainRoutes)
    }

    /** 记录 / 照片大图 / 设置 都收在「我的」里面 */
    @Test
    fun `记录相册和设置都不是主干页`() {
        assertFalse(Routes.GALLERY in Routes.mainRoutes)
        assertFalse(Routes.SETTINGS in Routes.mainRoutes)
        assertFalse(Routes.CATEGORY in Routes.mainRoutes)
    }

    @Test
    fun `编辑账目的路由带得上id`() {
        assertEquals("record_edit/42", Routes.recordEdit(42L))
    }

    @Test
    fun `编辑路由模板与生成规则一致`() {
        val generated = Routes.recordEdit(7L)
        val prefix = Routes.RECORD_EDIT.substringBefore("{")
        assertTrue(generated.startsWith(prefix))
    }

    @Test
    fun `照片大图路由带得上id`() {
        assertEquals("photo/42", Routes.photo(42L))
    }

    @Test
    fun `照片路由模板与生成规则一致`() {
        val generated = Routes.photo(7L)
        val prefix = Routes.PHOTO.substringBefore("{")
        assertTrue(generated.startsWith(prefix))
    }

    /** PRD 2.4：＋ 是唯一记账入口，记账页只能通过 ＋ 或点账目进入 */
    @Test
    fun `相册和设置也都不是主干页`() {
        assertFalse(Routes.PHOTO in Routes.mainRoutes)
        assertFalse(Routes.RECORD_EDIT in Routes.mainRoutes)
    }

    // ---------- 需求 7：日历 ----------

    @Test
    fun `日历不是主干页`() {
        assertFalse(Routes.CALENDAR in Routes.mainRoutes)
        assertFalse(Routes.RECORD_DATE in Routes.mainRoutes)
    }

    @Test
    fun `日历补记的路由带得上日期`() {
        // 2026-09-15 的 epochDay
        val day = java.time.LocalDate.of(2026, 9, 15).toEpochDay()
        assertEquals("record_date/$day", Routes.recordForDate(day))
    }

    @Test
    fun `日历补记路由模板与生成规则一致`() {
        val generated = Routes.recordForDate(12345L)
        val prefix = Routes.RECORD_DATE.substringBefore("{")
        assertTrue(generated.startsWith(prefix))
    }

    @Test
    fun `日历路由和记账路由不打架`() {
        assertFalse(Routes.CALENDAR == Routes.RECORD)
        assertFalse(Routes.RECORD_DATE == Routes.RECORD_EDIT)
        assertFalse(Routes.recordForDate(100L) == Routes.recordEdit(100L))
    }
}

package com.xiaot.jizhang.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.4.5 · 记账页照片的「什么时候能删文件」规则。
 *
 * 排查记录页/编辑页时发现的真实问题：
 *  - 编辑一笔已有的带图账目，点照片上的 ✕ 会立刻删磁盘文件；这时返回/放弃，数据库里旧账还指着它 → 裂图。
 *  - 新记一笔时选了照片又放弃（或换了一张），刚复制的文件没人清理 → 变成永远用不到的孤儿文件。
 *
 * 规则：旧账目的照片文件只有「保存成功、数据库真的换掉/删掉它」时才由 Repository 删；
 * 页面上只负责删除本次新产生、又没被保存的草稿文件。
 */
class RecordPhotoPolicyTest {

    private val original = "old_001.jpg"
    private val draftA = "draft_a.jpg"
    private val draftB = "draft_b.jpg"

    // ---------- 点缩略图上的 ✕ ----------

    @Test
    fun `移除刚选的新照片_可以马上删草稿文件`() {
        assertTrue(RecordPhotoPolicy.shouldDeleteOnRemove(draftA, original = null))
        assertTrue("编辑旧账时新换上的照片也是草稿", RecordPhotoPolicy.shouldDeleteOnRemove(draftA, original))
    }

    @Test
    fun `移除数据库里原有的旧照片_不能马上删文件`() {
        assertFalse("放弃编辑还要用原图，提前删会裂图", RecordPhotoPolicy.shouldDeleteOnRemove(original, original))
    }

    @Test
    fun `没有照片时移除_什么都不删`() {
        assertFalse(RecordPhotoPolicy.shouldDeleteOnRemove(null, null))
        assertFalse(RecordPhotoPolicy.shouldDeleteOnRemove(null, original))
    }

    // ---------- 新选了一张，之前那张草稿怎么办 ----------

    @Test
    fun `新记一笔连续换图_上一次的草稿被替换掉要删`() {
        assertEquals(draftA, RecordPhotoPolicy.replacedDraftToDelete(previous = draftA, original = null, picked = draftB))
    }

    @Test
    fun `编辑旧账换新图_替换掉的是旧草稿就删旧草稿`() {
        assertEquals(draftA, RecordPhotoPolicy.replacedDraftToDelete(previous = draftA, original = original, picked = draftB))
    }

    @Test
    fun `编辑旧账第一次换图_不能把数据库原图当草稿删掉`() {
        assertNull("原图在保存成功前必须保留", RecordPhotoPolicy.replacedDraftToDelete(previous = original, original = original, picked = draftA))
    }

    @Test
    fun `移除照片后什么都不选_没有要删的草稿`() {
        assertNull(RecordPhotoPolicy.replacedDraftToDelete(previous = null, original = original, picked = draftA))
        assertNull(RecordPhotoPolicy.replacedDraftToDelete(previous = null, original = null, picked = draftA))
    }

    @Test
    fun `又选回同一个文件名_不会误删正在使用的那张`() {
        assertNull(RecordPhotoPolicy.replacedDraftToDelete(previous = draftA, original = null, picked = draftA))
    }

    // ---------- 放弃这次记账/离开页面 ----------

    @Test
    fun `新记一笔放弃_清理这次新选的草稿照片`() {
        assertEquals(draftA, RecordPhotoPolicy.abandonedDraftToDelete(draftA, original = null))
    }

    @Test
    fun `编辑旧账放弃_不能删数据库里原有的照片`() {
        assertNull(RecordPhotoPolicy.abandonedDraftToDelete(original, original = original))
    }

    @Test
    fun `编辑旧账换成新照片后放弃_只删新草稿_原图保留`() {
        assertEquals(draftA, RecordPhotoPolicy.abandonedDraftToDelete(draftA, original = original))
        // 对照：原图绝不会被这条规则选中
        assertNull(RecordPhotoPolicy.abandonedDraftToDelete(original, original = original))
    }

    @Test
    fun `把旧照片点掉但没有保存就放弃_原图不能被草稿清理顺手删掉`() {
        // 点 ✕ 后 current 变成 null：移除时不删，放弃时也没有可删的草稿 → 数据库原图仍然存在
        assertFalse(RecordPhotoPolicy.shouldDeleteOnRemove(original, original))
        val currentAfterRemove: String? = null
        assertNull(RecordPhotoPolicy.abandonedDraftToDelete(currentAfterRemove, original = original))
    }

    @Test
    fun `编辑旧账换成新图后又点掉并放弃_新草稿在点掉时已删_原图保留`() {
        // 换成 draftA（保留原图）→ 点 ✕（draftA 是草稿，删）→ 放弃（current=null，无可删）
        assertNull(RecordPhotoPolicy.replacedDraftToDelete(previous = original, original = original, picked = draftA))
        assertTrue(RecordPhotoPolicy.shouldDeleteOnRemove(draftA, original))
        assertNull(RecordPhotoPolicy.abandonedDraftToDelete(null, original))
    }
}

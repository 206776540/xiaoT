package com.xiaot.jizhang.util

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.time.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 照片文件管理测试。
 * 对应 PRD 7.1 / 7.2 第 2、4、6 条 / 验收 K3、K4。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class PhotoStoreTest {

    private lateinit var store: PhotoStore

    @Before
    fun setUp() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        store = PhotoStore(ctx)
        store.deleteAll()
    }

    // ---------- 目录 ----------

    @Test
    fun `照片目录会被自动创建`() {
        assertTrue(store.dir.exists())
        assertTrue(store.dir.isDirectory)
    }

    @Test
    fun `照片目录放在files下面而不是外部存储`() {
        // PRD 7.1：存在 App 私有目录，不需要任何存储权限
        assertTrue(store.dir.absolutePath.contains("files"))
        assertTrue(store.dir.absolutePath.contains("photos"))
    }

    // ---------- 文件名 ----------

    @Test
    fun `文件名是时间加随机串`() {
        val n = store.newFileName(LocalDateTime.of(2026, 9, 26, 8, 30, 12))
        assertTrue("应以时间戳开头，实际是 $n", n.startsWith("20260926_083012_"))
        assertTrue(n.endsWith(".jpg"))
    }

    @Test
    fun `文件名长度固定`() {
        val n = store.newFileName(LocalDateTime.of(2026, 9, 26, 8, 30, 12))
        // 20260926_083012_ + 6 位随机 + .jpg
        assertEquals("20260926_083012_".length + 6 + 4, n.length)
    }

    @Test
    fun `连续生成的文件名不会重复`() {
        val t = LocalDateTime.of(2026, 9, 26, 8, 30, 12)
        val names = (1..200).map { store.newFileName(t) }.toSet()
        assertEquals("200 次生成必须有 200 个不同名字", 200, names.size)
    }

    @Test
    fun `文件名里不含原始文件名可以避免重名覆盖`() {
        val n = store.newFileName()
        assertFalse(n.contains("IMG_"))
        assertFalse(n.contains(" "))   // 不能有空格
    }

    // ---------- 存取 ----------

    @Test
    fun `新建文件落在照片目录里`() {
        val name = store.newFileName()
        val f = store.newFile(name)
        assertEquals(store.dir.absolutePath, f.parentFile?.absolutePath)
    }

    @Test
    fun `按文件名能取回文件`() {
        val name = store.newFileName()
        File(store.dir, name).writeText("x")
        assertTrue(store.exists(name))
        assertNotNull(store.fileOf(name))
    }

    @Test
    fun `文件不存在时exists为false`() {
        assertFalse(store.exists("不存在的文件.jpg"))
    }

    @Test
    fun `传null或空串不会崩溃`() {
        assertFalse(store.exists(null))
        assertFalse(store.exists(""))
        assertNull(store.fileOf(null))
        assertNull(store.fileOf(""))
    }

    // ---------- 删除 ----------

    @Test
    fun `删除照片文件`() {
        val name = store.newFileName()
        File(store.dir, name).writeText("x")
        assertTrue(store.delete(name))
        assertFalse(store.exists(name))
    }

    @Test
    fun `删不存在的文件也算成功`() {
        assertTrue(store.delete("根本没有.jpg"))
    }

    @Test
    fun `清空所有照片`() {
        repeat(5) { File(store.dir, store.newFileName()).writeText("x") }
        assertEquals(5, store.listAll().size)
        assertEquals(5, store.deleteAll())
        assertEquals(0, store.listAll().size)
    }

    // ---------- 孤儿清理 ----------

    @Test
    fun `清理没有账目引用的孤儿照片`() {
        val used = store.newFileName()
        val orphan1 = store.newFileName()
        val orphan2 = store.newFileName()
        File(store.dir, used).writeText("x")
        File(store.dir, orphan1).writeText("x")
        File(store.dir, orphan2).writeText("x")

        val removed = store.cleanOrphans(listOf(used))

        assertEquals(2, removed)
        assertTrue(store.exists(used))
        assertFalse(store.exists(orphan1))
        assertFalse(store.exists(orphan2))
    }

    @Test
    fun `全部都在用时不删任何东西`() {
        val a = store.newFileName()
        val b = store.newFileName()
        File(store.dir, a).writeText("x")
        File(store.dir, b).writeText("x")
        assertEquals(0, store.cleanOrphans(listOf(a, b)))
    }

    @Test
    fun `没有账目引用时全部清掉`() {
        repeat(3) { File(store.dir, store.newFileName()).writeText("x") }
        assertEquals(3, store.cleanOrphans(emptyList()))
    }

    // ---------- 列目录 ----------

    @Test
    fun `列出目录里所有照片`() {
        val names = (1..4).map { store.newFileName() }
        names.forEach { File(store.dir, it).writeText("x") }
        assertEquals(names.toSet(), store.listAll().toSet())
    }

    @Test
    fun `空目录列出空列表`() {
        assertEquals(0, store.listAll().size)
    }
}

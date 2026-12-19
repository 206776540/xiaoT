package com.xiaot.jizhang.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.xiaot.jizhang.util.PhotoStore
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * v1.4.3 · 给「AI 对话里的美食照 / 人文风景照」准备的存照入口：
 * Repository.saveRecordPhoto / deleteRecordPhoto。
 * 关键约定：存进的是和手动记账同一套 PhotoStore（filesDir/photos），只存必要字节，绝不留下空文件。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RepositoryPhotoV143Test {

    private lateinit var ctx: Context
    private lateinit var photos: PhotoStore
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        photos = PhotoStore(ctx)
        db = AppDatabase.buildInMemory(ctx)
        repo = Repository(db, photos) { 1_700_000_000_000L }
    }

    @After
    fun tearDown() {
        db.close()
    }

    private val jpegA = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x11, 0x22, 0x33)
    private val jpegB = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x44, 0x55)

    @Test
    fun `保存记录照片_返回文件名_文件真的落在手动记账同一个photos目录且字节一致`() {
        val name = repo.saveRecordPhoto(jpegA)
        assertNotNull(name)
        val file = photos.fileOf(name)!!
        assertTrue("文件真实存在", file.isFile)
        assertArrayEquals("写入的字节和原图完全一致", jpegA, file.readBytes())
        assertEquals("与手动记账同一个 photos 目录", File(ctx.filesDir, "photos").canonicalPath, file.parentFile!!.canonicalPath)
        assertEquals(listOf(name), photos.listAll())
        assertTrue("文件名沿用 PhotoStore 的命名（以 .jpg 结尾）", name!!.endsWith(".jpg"))
    }

    @Test
    fun `保存记录照片_没有字节或空字节返回null_不留下空文件`() {
        assertNull(repo.saveRecordPhoto(null))
        assertNull(repo.saveRecordPhoto(ByteArray(0)))
        assertTrue("失败时不能留下半个/空文件", photos.listAll().isEmpty())
    }

    @Test
    fun `连续保存两张照片_文件名不同_各自的字节互不覆盖`() {
        val first = repo.saveRecordPhoto(jpegA)!!
        val second = repo.saveRecordPhoto(jpegB)!!
        assertNotEquals("每次都要生成新文件名，不能覆盖已有照片", first, second)
        assertArrayEquals(jpegA, photos.fileOf(first)!!.readBytes())
        assertArrayEquals(jpegB, photos.fileOf(second)!!.readBytes())
        assertEquals(setOf(first, second), photos.listAll().toSet())
    }

    @Test
    fun `删除记录照片_只删指定的那一张_空名字和不存在的名字不报错也不误删`() {
        val first = repo.saveRecordPhoto(jpegA)!!
        val second = repo.saveRecordPhoto(jpegB)!!
        repo.deleteRecordPhoto(first)
        assertTrue("指定的那张要删掉", !photos.exists(first))
        assertTrue("别家的照片不能被连带删掉", photos.exists(second))
        assertArrayEquals(jpegB, photos.fileOf(second)!!.readBytes())

        // 这些调用都应该安静地什么都不做
        repo.deleteRecordPhoto(null)
        repo.deleteRecordPhoto("")
        repo.deleteRecordPhoto("   ")
        repo.deleteRecordPhoto("没有这张照片.jpg")
        assertTrue("不该误删还在用的照片", photos.exists(second))
        assertEquals(listOf(second), photos.listAll())
    }
}

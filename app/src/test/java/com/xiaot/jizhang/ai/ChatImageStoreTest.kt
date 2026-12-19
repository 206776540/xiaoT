package com.xiaot.jizhang.ai

import android.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * v1.4.2 · 聊天图片仓库与图片规则：缩放尺寸、识别格式、安全文件名、读写、转成发给 AI 的 base64。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ChatImageStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10, 0x4A, 0x46, 0x49, 0x46)
    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00)
    private val gif = "GIF89a....".toByteArray()
    private val webp = (byteArrayOf(0x52, 0x49, 0x46, 0x46, 0x00, 0x00, 0x00, 0x00, 0x57, 0x45, 0x42, 0x50) + byteArrayOf(0x56, 0x50, 0x38))

    private fun store(): ChatImageStore = ChatImageStore(File(tmp.root, "ai_chat/images"))

    // ==================== 纯规则 ====================

    @Test
    fun `图片本来就不大时尺寸不变`() {
        assertEquals(1280 to 1280, ChatImagePolicy.scaledSize(1280, 1280))
        assertEquals(100 to 200, ChatImagePolicy.scaledSize(100, 200))
        assertEquals(720 to 1280, ChatImagePolicy.scaledSize(720, 1280))
    }

    @Test
    fun `横图按最长边等比缩到1280`() {
        assertEquals(1280 to 960, ChatImagePolicy.scaledSize(2560, 1920))
        assertEquals(1280 to 720, ChatImagePolicy.scaledSize(4000, 2250))
    }

    @Test
    fun `竖图按最长边等比缩到1280`() {
        assertEquals(960 to 1280, ChatImagePolicy.scaledSize(1920, 2560))
        assertEquals(720 to 1280, ChatImagePolicy.scaledSize(2160, 3840))
    }

    @Test
    fun `特别细长的图片缩完也不会变成0像素`() {
        assertEquals(1280 to 1, ChatImagePolicy.scaledSize(4000, 1))
        assertEquals(1 to 1280, ChatImagePolicy.scaledSize(1, 4000))
    }

    @Test
    fun `宽高不是正数或上限不是正数都返回null`() {
        assertNull(ChatImagePolicy.scaledSize(0, 100))
        assertNull(ChatImagePolicy.scaledSize(100, 0))
        assertNull(ChatImagePolicy.scaledSize(-5, 100))
        assertNull(ChatImagePolicy.scaledSize(100, 100, 0))
        assertNull(ChatImagePolicy.scaledSize(100, 100, -1))
    }

    @Test
    fun `按文件头认出四种图片格式`() {
        assertEquals("image/jpeg", ChatImagePolicy.detectMime(jpeg))
        assertEquals("image/png", ChatImagePolicy.detectMime(png))
        assertEquals("image/gif", ChatImagePolicy.detectMime(gif))
        assertEquals("image/webp", ChatImagePolicy.detectMime(webp))
    }

    @Test
    fun `不是图片的内容认不出来返回null`() {
        assertNull(ChatImagePolicy.detectMime(ByteArray(0)))
        assertNull(ChatImagePolicy.detectMime("hello world".toByteArray()))
        assertNull(ChatImagePolicy.detectMime(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))) // 只有两个字节不算
        // RIFF 开头但不是 WEBP（比如 wav 音频）
        assertNull(ChatImagePolicy.detectMime("RIFF....WAVEfmt ".toByteArray()))
    }

    @Test
    fun `data URL前缀格式正确`() {
        assertEquals("data:image/jpeg;base64,", ChatImagePolicy.dataUrlPrefix("image/jpeg"))
        assertEquals("data:image/png;base64,", ChatImagePolicy.dataUrlPrefix("image/png"))
    }

    // ==================== 文件名安全 ====================

    @Test
    fun `合法文件名会指向仓库目录里的那个文件`() {
        val s = store()
        val f = s.fileOf("img_1700000000000_123.jpg")
        assertNotNull(f)
        assertEquals(File(tmp.root, "ai_chat/images/img_1700000000000_123.jpg"), f)
    }

    @Test
    fun `空名字和想跳出目录的路径一律拒绝`() {
        val s = store()
        assertNull(s.fileOf(null))
        assertNull(s.fileOf(""))
        assertNull(s.fileOf("   "))
        assertNull(s.fileOf("../img_1.jpg"))
        assertNull(s.fileOf("img_../secret.jpg"))
        assertNull(s.fileOf("img_1/../../secret.jpg"))
        assertNull(s.fileOf("img_1\\..\\secret.jpg"))
        assertNull(s.fileOf("/data/data/img_1.jpg"))
        assertNull(s.fileOf("secret.jpg"))
        assertNull(s.fileOf("IMG_1.JPG"))
        assertNull(s.fileOf("img_中文.jpg"))
        assertNull(s.fileOf("img_1 2.jpg"))
    }

    @Test
    fun `生成的新文件名以img_开头jpg结尾且两次不同`() {
        val s = store()
        val a = s.newName(nowMillis = 1_700_000_000_000L, salt = 1)
        val b = s.newName(nowMillis = 1_700_000_000_000L, salt = 2)
        assertEquals("img_1700000000000_1.jpg", a)
        assertEquals("img_1700000000000_2.jpg", b)
        assertTrue(s.fileOf(a) != null)
        assertTrue(s.fileOf(b) != null)
    }

    // ==================== 读写 ====================

    @Test
    fun `保存后能读回一样的字节_删除后就没了`() {
        val s = store()
        val name = s.save(jpeg)
        assertNotNull(name)
        assertTrue(s.exists(name))
        assertArrayEquals(jpeg, s.read(name))
        s.delete(name)
        assertFalse(s.exists(name))
        assertNull(s.read(name))
    }

    @Test
    fun `空内容不能保存`() {
        val s = store()
        assertNull(s.save(ByteArray(0)))
        assertTrue(s.allNames().isEmpty())
    }

    @Test
    fun `读不存在或名字不合法的图片都返回null`() {
        val s = store()
        assertNull(s.read("img_nope.jpg"))
        assertNull(s.read(null))
        assertNull(s.read("../img_1.jpg"))
        assertFalse(s.exists("img_nope.jpg"))
        assertFalse(s.exists(null))
    }

    @Test
    fun `清空会删掉仓库里的全部图片`() {
        val s = store()
        val a = s.save(jpeg)!!
        val b = s.save(png)!!
        assertEquals(setOf(a, b), s.allNames().toSet())
        s.clear()
        assertTrue(s.allNames().isEmpty())
        assertFalse(s.exists(a))
        assertFalse(s.exists(b))
    }

    @Test
    fun `转成发给AI的图片_格式对_内容是无换行的base64`() {
        val s = store()
        val name = s.save(jpeg)!!
        val img = s.toAiImage(name)
        assertNotNull(img)
        assertEquals("image/jpeg", img!!.mimeType)
        assertFalse(img.base64.contains("\n"))
        assertFalse(img.base64.contains("\r"))
        val decoded = Base64.decode(img.base64, Base64.DEFAULT)
        assertArrayEquals(jpeg, decoded)
    }

    @Test
    fun `png也能转对格式`() {
        val s = store()
        val name = s.save(png)!!
        assertEquals("image/png", s.toAiImage(name)!!.mimeType)
    }

    @Test
    fun `不是图片的文件或空文件不能转给AI`() {
        val s = store()
        val notImage = s.save("我不是图片".toByteArray())!!
        assertNull(s.toAiImage(notImage))
        assertNull(s.toAiImage("img_missing.jpg"))
        assertNull(s.toAiImage(null))
        // 0 字节文件（比如相机刚建的空占位文件）
        val dir = File(tmp.root, "ai_chat/images")
        val zero = File(dir, "img_zero.jpg")
        zero.writeBytes(ByteArray(0))
        assertNull(s.toAiImage("img_zero.jpg"))
        assertNull(s.read("img_zero.jpg"))
    }
}

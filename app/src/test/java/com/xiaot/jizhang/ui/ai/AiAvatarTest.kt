package com.xiaot.jizhang.ui.ai

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.xiaot.jizhang.R
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.zip.Inflater
import kotlin.math.abs

/**
 * v1.4.4 · 用户把 AI 头像从 🤖 换成自己提供的插画（蓝发女仆装小鲸鱼，白底）。
 *
 * 两类检查：
 * 1）真的读打包进 App 的图片资源：是一张能解码的正方形 PNG、白底、中间确实有角色（不是空白占位图）；
 * 2）接线检查：对话气泡、思考中气泡、空状态大图三处都改用了新头像；错误气泡的 ⚠️ 保留。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AiAvatarTest {

    private fun projectDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        while (dir != null) {
            if (File(dir, "src/main/java/com/xiaot/jizhang").isDirectory) return dir
            dir = dir.parentFile
        }
        error("找不到 app 模块目录，工作目录是 ${System.getProperty("user.dir")}")
    }

    private fun mainSource(relative: String): String =
        File(projectDir(), "src/main/java/com/xiaot/jizhang/$relative").readText()

    /** 从 Robolectric 打包好的 App 资源里读头像原图，而不是直接读源码目录的文件 */
    private fun avatarBytes(): ByteArray {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        return ctx.resources.openRawResource(R.drawable.ai_avatar).use { it.readBytes() }
    }

    @Test
    fun `头像资源是一张真实的 png 图片`() {
        val bytes = avatarBytes()
        assertTrue("头像图片不可能是空文件或几字节的占位符，实际 ${bytes.size} 字节", bytes.size > 50_000)
        // PNG 文件签名：89 50 4E 47 0D 0A 1A 0A
        val signature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        assertArrayEquals(signature, bytes.copyOfRange(0, 8))
        // IHDR 块紧跟在签名后面，宽高各占 4 字节、大端序
        assertEquals("PNG 第一块应当是 IHDR", "IHDR", String(bytes, 12, 4, Charsets.US_ASCII))
        assertEquals(384, ByteBuffer.wrap(bytes, 16, 4).int)
        assertEquals(384, ByteBuffer.wrap(bytes, 20, 4).int)
    }

    @Test
    fun `头像是正方形_四角是白底_中间有角色而不是空白图`() {
        val bytes = avatarBytes()
        // 安卓单测编译时没有电脑上的 javax.imageio，这里用 JDK 自带的 Inflater 自己解 PNG 像素
        val image = decodePng(bytes)
        val w: Int = image.width
        val h: Int = image.height
        assertEquals("补白成正方形，避免显示时被裁掉呆毛或尾巴", w, h)

        fun isNearlyWhite(rgb: Int): Boolean {
            val r = (rgb shr 16) and 0xFF
            val g = (rgb shr 8) and 0xFF
            val b = rgb and 0xFF
            return r >= 250 && g >= 250 && b >= 250
        }

        val corners = listOf(
            0 to 0,
            w - 1 to 0,
            0 to h - 1,
            w - 1 to h - 1
        )
        for ((x, y) in corners) {
            val rgb = image.rgb(x, y)
            assertTrue("四个角应当是白底，($x,$y) 实际 #${"%06x".format(rgb)}", isNearlyWhite(rgb))
        }

        // 在中间一半的区域里抽样：应当有大量带颜色的像素（角色的头发、衣服等），不是一张全白占位图
        var colored = 0
        var sampled = 0
        for (y in (h / 4) until (h * 3 / 4) step 4) {
            for (x in (w / 4) until (w * 3 / 4) step 4) {
                sampled++
                if (!isNearlyWhite(image.rgb(x, y))) colored++
            }
        }
        assertTrue("中间区域应当有内容（抽了 $sampled 个点，$colored 个有颜色）", colored > sampled / 2)
    }

    @Test
    fun `对话气泡_思考中气泡_空状态大图三处都换成了新头像`() {
        val src = mainSource("ui/ai/AiChatScreen.kt")
        assertTrue("应当有一个统一的 AiAvatar 头像组件", src.contains("private fun AiAvatar("))
        assertTrue("头像要从资源图片加载", src.contains("painterResource(R.drawable.ai_avatar)"))
        assertTrue("图片铺满圆角框", src.contains("contentScale = ContentScale.Crop"))

        // 普通 AI 气泡 + 思考中气泡：两处 32dp 小头像
        val bubbleUses = Regex("""AiAvatar\(size = 32\.dp\)""").findAll(src).count()
        assertEquals("普通气泡和思考中气泡都应当使用新头像", 2, bubbleUses)

        // 空状态（还没说过话时）的 76dp 大图标：保留原来的粗野风大圆角卡片
        assertTrue(
            "空状态大图应当换成 76dp 的新头像，并沿用原来的卡片形状和粗边框",
            src.contains("AiAvatar(size = 76.dp, shape = NbShape.card, borderWidth = Nb.BorderWidth)")
        )
    }

    @Test
    fun `旧的机器人emoji已从AI界面移除_错误气泡的警告仍然保留`() {
        val screen = mainSource("ui/ai/AiChatScreen.kt")
        val ui = mainSource("ui/ai/AiChatUi.kt")
        assertFalse("AI 对话界面里不该再出现 🤖 头像", screen.contains("🤖"))
        assertFalse("提示文案里也不该再出现 🤖 头像", ui.contains("🤖"))
        assertTrue("出错的气泡仍是 ⚠️ 警告，没有一起换掉", screen.contains("BubbleAvatar(\"⚠️\")"))
    }

    @Test
    fun `头像带有给读屏软件用的文字说明`() {
        assertEquals("AI 头像", AiChatText.AI_AVATAR_DESC)
        val src = mainSource("ui/ai/AiChatScreen.kt")
        assertTrue(src.contains("contentDescription = AiChatText.AI_AVATAR_DESC"))
    }
}

/** 解码后的一张 8 位 RGB 图片（每个像素 3 字节，按行存放） */
private class DecodedPng(val width: Int, val height: Int, private val rgbBytes: ByteArray) {
    fun rgb(x: Int, y: Int): Int {
        val i = (y * width + x) * 3
        val r = rgbBytes[i].toInt() and 0xFF
        val g = rgbBytes[i + 1].toInt() and 0xFF
        val b = rgbBytes[i + 2].toInt() and 0xFF
        return (r shl 16) or (g shl 8) or b
    }
}

private fun pngInt(bytes: ByteArray, offset: Int): Int =
    ((bytes[offset].toInt() and 0xFF) shl 24) or
        ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
        ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
        (bytes[offset + 3].toInt() and 0xFF)

private fun paethPredictor(a: Int, b: Int, c: Int): Int {
    val p = a + b - c
    val pa = abs(p - a)
    val pb = abs(p - b)
    val pc = abs(p - c)
    return when {
        pa <= pb && pa <= pc -> a
        pb <= pc -> b
        else -> c
    }
}

/**
 * 极简 PNG 解码：只支持本项目头像用到的「8 位、非隔行、RGB / RGBA」，足够把真实像素读出来检查。
 * 按 PNG 规范：收集 IDAT → Inflater 解压 → 逐行撤销 0~4 号过滤器。
 */
private fun decodePng(bytes: ByteArray): DecodedPng {
    var pos = 8
    var width = 0
    var height = 0
    var bpp = 3
    val idat = ByteArrayOutputStream()
    while (pos + 8 <= bytes.size) {
        val length = pngInt(bytes, pos)
        val type = String(bytes, pos + 4, 4, Charsets.US_ASCII)
        val data = pos + 8
        when (type) {
            "IHDR" -> {
                width = pngInt(bytes, data)
                height = pngInt(bytes, data + 4)
                assertEquals("头像应为 8 位色深", 8, bytes[data + 8].toInt() and 0xFF)
                val colorType = bytes[data + 9].toInt() and 0xFF
                bpp = when (colorType) {
                    2 -> 3
                    6 -> 4
                    else -> error("头像 PNG 的未知颜色类型：$colorType")
                }
                assertEquals("头像 PNG 应为非隔行扫描", 0, bytes[data + 12].toInt() and 0xFF)
            }
            "IDAT" -> idat.write(bytes, data, length)
            "IEND" -> break
        }
        pos = data + length + 4
    }
    assertTrue("PNG 应当有 IHDR 宽高", width > 0 && height > 0)

    val stride = 1 + width * bpp
    val raw = ByteArray(height * stride)
    val inflater = Inflater()
    inflater.setInput(idat.toByteArray())
    var got = 0
    while (got < raw.size) {
        val n = inflater.inflate(raw, got, raw.size - got)
        if (n == 0) break
        got += n
    }
    inflater.end()
    assertEquals("解压后的像素数据长度不对", raw.size, got)

    val pixels = ByteArray(width * height * bpp)
    for (y in 0 until height) {
        val filter = raw[y * stride].toInt() and 0xFF
        val rowStart = y * width * bpp
        for (i in 0 until width * bpp) {
            val cur = raw[y * stride + 1 + i].toInt() and 0xFF
            val left = if (i >= bpp) pixels[rowStart + i - bpp].toInt() and 0xFF else 0
            val up = if (y > 0) pixels[rowStart - width * bpp + i].toInt() and 0xFF else 0
            val upLeft = if (y > 0 && i >= bpp) pixels[rowStart - width * bpp + i - bpp].toInt() and 0xFF else 0
            val value = when (filter) {
                0 -> cur
                1 -> (cur + left) and 0xFF
                2 -> (cur + up) and 0xFF
                3 -> (cur + ((left + up) / 2)) and 0xFF
                4 -> (cur + paethPredictor(left, up, upLeft)) and 0xFF
                else -> error("头像 PNG 出现了未知的行过滤器：$filter")
            }
            pixels[rowStart + i] = value.toByte()
        }
    }

    if (bpp == 3) return DecodedPng(width, height, pixels)
    // RGBA：丢掉透明度通道，只留 RGB 给测试看颜色
    val rgb = ByteArray(width * height * 3)
    for (i in 0 until width * height) {
        rgb[i * 3] = pixels[i * 4]
        rgb[i * 3 + 1] = pixels[i * 4 + 1]
        rgb[i * 3 + 2] = pixels[i * 4 + 2]
    }
    return DecodedPng(width, height, rgb)
}

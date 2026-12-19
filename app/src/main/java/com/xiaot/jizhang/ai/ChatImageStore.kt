package com.xiaot.jizhang.ai

import android.util.Base64
import java.io.File
import java.io.IOException
import kotlin.random.Random

/**
 * 准备发给 AI 的一张图片。
 *
 * 用 base64 的 data URL 形式放在请求体的 image_url 里（DeepSeek 官方文档支持这种写法，不要求图片先传到公网）。
 * mimeType 例如 image/jpeg；base64 是不带换行的纯编码。
 */
data class AiImage(val mimeType: String, val base64: String)

/**
 * 「聊天里发的图片」的纯规则（不依赖 Android，方便单元测试）。
 */
object ChatImagePolicy {
    /** 最长边压到 1280 像素就够 AI 看清小票上的字了，再大只是白花流量和 token */
    const val MAX_SIDE = 1280
    const val JPEG_QUALITY = 85

    /** 用户选的原始图片最大 20 MB；超过的不读进内存，直接提示换一张 */
    const val MAX_INPUT_BYTES = 20L * 1024 * 1024

    /**
     * 把宽高按最长边不超过 [maxSide] 等比缩小。
     * 宽高不是正数（图片坏了）→ null；本来就不大 → 原样返回。
     */
    fun scaledSize(width: Int, height: Int, maxSide: Int = MAX_SIDE): Pair<Int, Int>? {
        if (width <= 0 || height <= 0 || maxSide <= 0) return null
        val longest = maxOf(width, height)
        if (longest <= maxSide) return width to height
        val ratio = maxSide.toDouble() / longest
        val w = Math.round(width * ratio).toInt().coerceAtLeast(1)
        val h = Math.round(height * ratio).toInt().coerceAtLeast(1)
        return w to h
    }

    /** 根据文件开头的几个字节猜图片类型；不是认识的图片返回 null */
    fun detectMime(header: ByteArray): String? {
        fun at(i: Int): Int = if (i < header.size) header[i].toInt() and 0xFF else -1
        if (at(0) == 0xFF && at(1) == 0xD8 && at(2) == 0xFF) return "image/jpeg"
        if (at(0) == 0x89 && at(1) == 0x50 && at(2) == 0x4E && at(3) == 0x47) return "image/png"
        if (at(0) == 0x47 && at(1) == 0x49 && at(2) == 0x46 && at(3) == 0x38) return "image/gif"
        if (at(0) == 0x52 && at(1) == 0x49 && at(2) == 0x46 && at(3) == 0x46 &&
            at(8) == 0x57 && at(9) == 0x45 && at(10) == 0x42 && at(11) == 0x50
        ) return "image/webp"
        return null
    }

    /** 组装 image_url 里的 data URL 前缀 */
    fun dataUrlPrefix(mimeType: String): String = "data:$mimeType;base64,"
}

/**
 * 聊天图片的本机仓库（v1.4.2）。
 *
 * 位置：filesDir/ai_chat/images/。存的是用户为了发给 AI 而选的小票/账单照片，
 * 和「记账凭证照片」（PhotoStore，跟着账目走）是两回事：
 * - 这里的图片只服务于 AI 对话：发出去解析、在气泡里显示
 * - 清空聊天记录时一起删掉；退出 App 也还在（所以重启后能看到聊天气泡里的图）
 * - 只存在 App 私有目录，不会自动上传到任何地方；只有用户点发送时才随请求发给所选服务商
 */
class ChatImageStore(private val dir: File) {

    /**
     * 文件名 → 文件。名字不合法（空、带路径分隔符、.. , 不是 img_ 开头）一律返回 null。
     * 这样即使聊天记录文件被改坏，也不可能读到别的地方去。
     */
    fun fileOf(name: String?): File? {
        val n = name?.trim().orEmpty()
        if (n.isEmpty()) return null
        if (!isSafeName(n)) return null
        return File(dir, n)
    }

    private fun isSafeName(name: String): Boolean {
        if (!name.startsWith("img_")) return false
        for (ch in name) {
            val ok = ch.isLetterOrDigit() && ch.code < 128 || ch == '_' || ch == '.' || ch == '-'
            if (!ok) return false
        }
        return !name.contains("..")
    }

    fun exists(name: String?): Boolean = fileOf(name)?.isFile == true

    /** 生成一个新文件名（时间 + 随机数，避免同一毫秒撞名） */
    fun newName(nowMillis: Long = System.currentTimeMillis(), salt: Int = Random.nextInt(1_000_000)): String =
        "img_${nowMillis}_$salt.jpg"

    /** 把图片字节存进仓库，成功返回文件名；空内容、写不进去返回 null */
    fun save(bytes: ByteArray): String? {
        if (bytes.isEmpty()) return null
        return try {
            if (!dir.exists()) dir.mkdirs()
            var name = newName()
            var tries = 0
            while (File(dir, name).exists() && tries < 5) {
                name = newName()
                tries++
            }
            val f = File(dir, name)
            f.writeBytes(bytes)
            if (f.isFile && f.length() > 0) name else null
        } catch (e: IOException) {
            null
        } catch (e: SecurityException) {
            null
        }
    }

    fun read(name: String?): ByteArray? {
        val f = fileOf(name) ?: return null
        return try {
            if (f.isFile && f.length() > 0) f.readBytes() else null
        } catch (e: Exception) {
            null
        }
    }

    /** 转成发给 AI 用的 AiImage；找不到文件、不是认识的图片格式、内容为空都返回 null */
    fun toAiImage(name: String?): AiImage? {
        val bytes = read(name) ?: return null
        val head = bytes.copyOfRange(0, minOf(bytes.size, 16))
        val mime = ChatImagePolicy.detectMime(head) ?: return null
        return AiImage(mime, Base64.encodeToString(bytes, Base64.NO_WRAP))
    }

    fun delete(name: String?) {
        runCatching { fileOf(name)?.delete() }
    }

    /** 清空全部聊天图片（连目录里的残留文件一起） */
    fun clear() {
        runCatching {
            if (dir.isDirectory) {
                dir.listFiles()?.forEach { runCatching { it.delete() } }
            }
        }
    }

    fun allNames(): List<String> = try {
        if (dir.isDirectory) dir.listFiles()?.filter { it.isFile }?.map { it.name }.orEmpty() else emptyList()
    } catch (e: Exception) {
        emptyList()
    }
}

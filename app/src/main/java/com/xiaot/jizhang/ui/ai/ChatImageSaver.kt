package com.xiaot.jizhang.ui.ai

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import com.xiaot.jizhang.ai.ChatImagePolicy
import com.xiaot.jizhang.ai.ChatImageStore
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.Collections
import java.util.IdentityHashMap

/**
 * 把用户选的照片 / 拍的照片「整理好」再交给 [ChatImageStore]（v1.4.2）。
 *
 * 整理的意思：
 * 1. 从相册读到的 Uri 先复制到缓存目录的临时文件（有的系统无法直接按路径解码）
 * 2. 只读图片的宽高，按 2 的倍数降采样解码，避免几千万像素的照片把内存撑爆
 * 3. 最长边缩到 1280 像素以内，按拍照方向摆正（很多手机拍出来的照片是横躺的）
 * 4. 压成 JPEG（质量 85）存进聊天图片仓库
 *
 * 任何一步失败都返回 null（界面会提示「没读出来/没拍到」），不会让 App 崩溃。
 */
class ChatImageSaver(private val context: Context, private val store: ChatImageStore) {

    /** 相册选图：把 Uri 内容读成临时文件再保存；返回仓库里的文件名，失败 null */
    fun saveFromUri(uri: Uri): String? {
        val dir = File(context.cacheDir, "ai_pick")
        var tmp: File? = null
        try {
            if (!dir.exists()) dir.mkdirs()
            tmp = File.createTempFile("pick_", ".img", dir)
            var total = 0L
            val input = context.contentResolver.openInputStream(uri) ?: return null
            input.use { ins ->
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > ChatImagePolicy.MAX_INPUT_BYTES) return null
                        out.write(buf, 0, n)
                    }
                }
            }
            return saveFromFile(tmp)
        } catch (e: Exception) {
            return null
        } catch (e: OutOfMemoryError) {
            return null
        } finally {
            runCatching { tmp?.delete() }
        }
    }

    /** 拍照文件（或任意本地图片）→ 压缩摆正 → 存进仓库；返回仓库里的文件名，失败 null */
    fun saveFromFile(source: File): String? {
        var full: Bitmap? = null
        var scaled: Bitmap? = null
        var rotated: Bitmap? = null
        return try {
            if (!source.isFile || source.length() <= 0L) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(source.absolutePath, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return null
            var sample = 1
            val longest = maxOf(w, h).toDouble()
            while (longest / sample > ChatImagePolicy.MAX_SIDE * 2) sample *= 2
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            full = BitmapFactory.decodeFile(source.absolutePath, opts) ?: return null
            val target = ChatImagePolicy.scaledSize(full.width, full.height) ?: return null
            val bmp = if (target.first != full.width || target.second != full.height) {
                Bitmap.createScaledBitmap(full, target.first, target.second, true).also { scaled = it }
            } else {
                full
            }
            rotated = applyOrientation(bmp, readOrientation(source))
            val bos = ByteArrayOutputStream()
            if (!rotated.compress(Bitmap.CompressFormat.JPEG, ChatImagePolicy.JPEG_QUALITY, bos)) return null
            store.save(bos.toByteArray())
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        } finally {
            val seen = Collections.newSetFromMap(IdentityHashMap<Bitmap, Boolean>())
            for (b in listOfNotNull(full, scaled, rotated)) {
                if (seen.add(b)) runCatching { if (!b.isRecycled) b.recycle() }
            }
        }
    }

    private fun readOrientation(source: File): Int = try {
        ExifInterface(source.absolutePath).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
    } catch (e: Exception) {
        ExifInterface.ORIENTATION_NORMAL
    }

    private fun applyOrientation(src: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
            else -> return src
        }
        return try {
            Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        } catch (e: Exception) {
            src
        } catch (e: OutOfMemoryError) {
            src
        }
    }
}

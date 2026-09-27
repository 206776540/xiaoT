package com.xiaot.jizhang.util

import android.content.Context
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * 照片仓库（PRD 7.1 / 7.2）。
 *
 * 位置：`/data/data/com.xiaot.jizhang/files/photos/`
 * 文件名：`20260926_083012_a1b2c3.jpg`（时间 + 随机串）
 *
 * 【硬性规定】
 *  - 数据库里只存**文件名**，绝不存完整路径（沙盒路径会变，存绝对路径重启后会裂图）
 *  - 删账目时必须同时删照片，否则空间越占越多
 */
class PhotoStore(private val context: Context) {

    companion object {
        const val DIR_NAME = "photos"
        private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")
        const val EXT = ".jpg"
    }

    val dir: File
        get() = File(context.filesDir, DIR_NAME).apply { if (!exists()) mkdirs() }

    /** 生成一个新的照片文件名：20260926_083012_a1b2c3.jpg */
    fun newFileName(now: LocalDateTime = LocalDateTime.now()): String {
        val stamp = STAMP.format(now)
        val rand = UUID.randomUUID().toString().replace("-", "").take(6)
        return stamp + "_" + rand + EXT
    }

    /** 新照片的完整文件（相机往里写） */
    fun newFile(name: String): File = File(dir, name)

    /** 按文件名取文件 */
    fun fileOf(name: String?): File? {
        if (name.isNullOrBlank()) return null
        return File(dir, name)
    }

    fun exists(name: String?): Boolean = fileOf(name)?.exists() == true

    /** 删除照片文件；文件不存在也算成功 */
    fun delete(name: String?): Boolean {
        val f = fileOf(name) ?: return false
        return if (f.exists()) f.delete() else true
    }

    /** 列出目录里所有照片文件名 */
    fun listAll(): List<String> =
        dir.listFiles()?.filter { it.isFile }?.map { it.name } ?: emptyList()

    /**
     * 清理孤儿照片：目录里有、但数据库里已经没有记录的，删掉。
     * 返回删掉的个数。
     */
    fun cleanOrphans(usedNames: Collection<String>): Int {
        val used = usedNames.toSet()
        var removed = 0
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.name !in used) {
                if (f.delete()) removed++
            }
        }
        return removed
    }

    /** 清空所有照片（「清空全部数据」用） */
    fun deleteAll(): Int {
        var removed = 0
        dir.listFiles()?.forEach { f ->
            if (f.isFile && f.delete()) removed++
        }
        return removed
    }
}

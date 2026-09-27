package com.xiaot.jizhang.util

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 拍照 / 选图结果判定测试（bug 17）。
 *
 * 这个 bug 的现象是「记账时添加照片，记录里没变化」——
 * 根因是相机 App 回传 RESULT_CANCELED 却已经写好了照片，被我们当取消删掉了。
 */
class PhotoResultPolicyTest {

    // ---------- 相机 ----------

    /** 这一条就是 bug 17 本身 */
    @Test
    fun `相机回传成功且文件有效_接受`() {
        assertTrue(PhotoResultPolicy.cameraCaptured(fileExists = true, fileBytes = 1024))
    }

    /** 关键：文件写进去了就认，哪怕相机说"取消" */
    @Test
    fun `相机回传取消但文件真的写进去了_也要接受`() {
        // 这里刻意不传 success 参数：判定标准本来就不该看它。
        // 老代码是 `if (success && name != null)`，success=false 时会把照片删掉。
        assertTrue(
            "很多相机 App 明明拍成功却回传 RESULT_CANCELED，只看 success 会丢照片",
            PhotoResultPolicy.cameraCaptured(fileExists = true, fileBytes = 2048)
        )
    }

    @Test
    fun `文件不存在_不接受`() {
        assertFalse(PhotoResultPolicy.cameraCaptured(fileExists = false, fileBytes = 0))
        assertFalse(PhotoResultPolicy.cameraCaptured(fileExists = false, fileBytes = 999))
    }

    @Test
    fun `文件是0字节_不接受`() {
        assertFalse(
            "用户真的取消时，我们创建的空占位文件应该被清掉",
            PhotoResultPolicy.cameraCaptured(fileExists = true, fileBytes = 0)
        )
    }

    @Test
    fun `用户真的取消时的典型情况_不接受`() {
        // 取消 -> 占位文件还在但没内容
        assertFalse(PhotoResultPolicy.cameraCaptured(fileExists = true, fileBytes = 0))
    }

    @Test
    fun `一字节也算拍到了`() {
        assertTrue(PhotoResultPolicy.cameraCaptured(fileExists = true, fileBytes = 1))
    }

    @Test
    fun `负数字节数当没拍到`() {
        assertFalse(PhotoResultPolicy.cameraCaptured(fileExists = true, fileBytes = -1))
    }

    // ---------- 相册 ----------

    @Test
    fun `相册复制成功且文件有效_接受`() {
        assertTrue(PhotoResultPolicy.galleryCopied(copySucceeded = true, fileExists = true, fileBytes = 500))
    }

    @Test
    fun `相册复制抛异常_不接受`() {
        assertFalse(PhotoResultPolicy.galleryCopied(copySucceeded = false, fileExists = true, fileBytes = 500))
    }

    @Test
    fun `相册复制完文件是空的_不接受`() {
        assertFalse(PhotoResultPolicy.galleryCopied(copySucceeded = true, fileExists = true, fileBytes = 0))
    }

    @Test
    fun `相册复制完文件不存在_不接受`() {
        assertFalse(PhotoResultPolicy.galleryCopied(copySucceeded = true, fileExists = false, fileBytes = 0))
    }
}

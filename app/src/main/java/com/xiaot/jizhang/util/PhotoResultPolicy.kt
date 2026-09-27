package com.xiaot.jizhang.util

/**
 * 拍照 / 选图结果的判定（bug 17）。
 *
 * 【为什么需要这个类】
 * `ActivityResultContracts.TakePicture()` 回调里的 `success` 参数来自
 * `resultCode == RESULT_OK`。但 Android 上有一个长期存在的问题：
 * **相当多的相机 App 明明已经把照片写进我们给的 URI 了，却回传 RESULT_CANCELED**。
 *
 * 如果我们只看 `success`，用户拍完照会被我们当成"取消"，把刚拍的照片文件删掉，
 * 结果就是「记账时添加照片，记录里没变化」——照片静默丢失，连报错都没有。
 *
 * 所以判定标准改成**只看文件本身**：文件存在且字节数大于 0，就算拍到了。
 */
object PhotoResultPolicy {

    /**
     * 相机拍完之后：这张照片算不算数？
     *
     * @param fileExists 文件是否存在
     * @param fileBytes  文件字节数
     */
    fun cameraCaptured(fileExists: Boolean, fileBytes: Long): Boolean =
        fileExists && fileBytes > 0L

    /**
     * 从相册复制完之后：这次复制算不算成功？
     *
     * @param copySucceeded 复制过程有没有抛异常
     * @param fileExists    目标文件是否存在
     * @param fileBytes     目标文件字节数
     */
    fun galleryCopied(copySucceeded: Boolean, fileExists: Boolean, fileBytes: Long): Boolean =
        copySucceeded && fileExists && fileBytes > 0L
}

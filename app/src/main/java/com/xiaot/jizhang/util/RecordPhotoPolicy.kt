package com.xiaot.jizhang.util

/**
 * 记账页里「照片文件」的暂存规则（v1.4.5 修复）。
 *
 * 照片一拍 / 一选，文件就已经落在 photos 目录里了，但数据库里那笔账还没有改。
 * 打开「编辑」时带进来的原照片仍属于数据库里的旧账目；本次新选的照片只是草稿：
 *  - 点 ✕ 时，只有「本次新选的、还没保存的」照片才能立刻删文件；
 *    原照片不能马上删——用户可能接着点「离开 / 放弃」，那时旧账目仍然引用它。
 *    保存成功时由 Repository 负责删旧照片；放弃时什么都不用做。
 *  - 连续换新照片时，把上一张还没保存的新照片删掉，免得留下孤儿文件。
 *  - 离开页面（保存成功以外）时，把本次新选但没保存的照片删掉。
 */
object RecordPhotoPolicy {

    /** 点缩略图上的 ✕：当前照片是否应该马上从磁盘删除 */
    fun shouldDeleteOnRemove(current: String?, original: String?): Boolean =
        current != null && current != original

    /** 又选了新照片 picked：上一张 previous 中哪一张是该立刻清理的草稿（原照片不在此列） */
    fun replacedDraftToDelete(previous: String?, original: String?, picked: String?): String? =
        previous?.takeIf { it != original && it != picked }

    /** 没保存就离开页面时，应该删掉哪张草稿照片（原照片不在此列） */
    fun abandonedDraftToDelete(current: String?, original: String?): String? =
        current?.takeIf { it != original }
}

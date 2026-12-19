package com.xiaot.jizhang.ui.detail

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.4.5 · 接线审计：这几个修复必须真的挂在界面上，而不是只写了工具类没人调用。
 *
 * 和时间有关的真实行为由 [PendingDeleteStoreTest]、[PendingDeleteRepositoryV145Test] 验证；
 * 这里像 AiWiringTest 一样读源码，锁住关键调用和调用顺序，防止以后改界面时又退回去。
 */
class FixWiringV145Test {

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

    // ==================== 1. 左滑删除的计时器不再住在手动记账页面里 ====================

    @Test
    fun `明细页改用App级待删除队列_不再在页面里自己计时`() {
        val src = mainSource("ui/detail/DetailScreen.kt")
        assertTrue(src.contains("val pendingDeletes = Graph.pendingDeletes"))
        assertTrue(src.contains("val pendingDelete by pendingDeletes.pending.collectAsState()"))
        assertTrue(src.contains("pendingDeletes.schedule(tx)"))
        assertTrue(src.contains("pendingDeletes.undo()"))
        assertTrue("长按确认删除也要走同一个队列", src.contains("pendingDeletes.schedule(target)"))

        assertFalse("页面局部状态会随切页丢失，不能再用", src.contains("var pendingDelete by remember"))
        assertFalse("不能在页面组合里再起 3 秒计时，切到 AI对话 时它会被取消", src.contains("delay(UNDO_WINDOW_MS)"))
        assertFalse("撤销窗口常量已搬到 PendingDeleteStore", src.contains("private const val UNDO_WINDOW_MS"))
        assertFalse(src.contains("LaunchedEffect(pendingDelete?.id)"))
    }

    @Test
    fun `Graph在整个App范围持有唯一的待删除队列_两个记账层无缝切换不丢状态`() {
        val src = mainSource("di/Graph.kt")
        assertTrue(src.contains("private var pendingDeletesStore: PendingDeleteStore? = null"))
        assertTrue(src.contains("val pendingDeletes: PendingDeleteStore"))
        assertTrue(
            "正式环境到期要真的调用 Repository 删除（不是只清界面状态）",
            src.contains("pendingDeletesStore = PendingDeleteStore(mainScope()) { id -> r.deleteTransaction(id) }")
        )
        assertTrue(src.contains("pendingDeletesStore = PendingDeleteStore(mainScope()) { id -> repository.deleteTransaction(id) }"))
        assertTrue("计时作用域属于 Graph，不随页面取消", src.contains("CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)"))
        // 明细页的「AI对话 / 手动记账」只是同一页面内切换显示层，控制器/队列都是 App 级单例
        val detail = mainSource("ui/detail/DetailScreen.kt")
        assertTrue(detail.contains("DetailLayer.MANUAL -> ManualDetailLayer("))
        assertTrue(detail.contains("DetailLayer.AI -> AiChatScreen("))
    }

    // ==================== 2. 清空全部数据时顺带复位 App 级状态 ====================

    @Test
    fun `清空全部数据按顺序_先丢弃待删除再清库再复位AI对话`() {
        val src = mainSource("ui/settings/SettingsScreen.kt")
        val discard = src.indexOf("Graph.pendingDeletes.discardPending()")
        val clear = src.indexOf("repo.clearAll()", startIndex = if (discard >= 0) discard else 0)
        val reset = src.indexOf("Graph.aiController.resetAfterClearAll()", startIndex = if (clear >= 0) clear else 0)
        assertTrue("清空数据前先丢弃待删除队列", discard >= 0)
        assertTrue("确实调用了 repo.clearAll()", clear > discard)
        assertTrue("清库之后复位 AI 控制器，否则旧对话/旧开关会残留", reset > clear)
        assertTrue("清空提示要告诉用户 AI 聊天记录也会被删", src.contains("AI 聊天记录都会被删掉"))
    }

    @Test
    fun `启动时清理上次异常退出遗留的孤儿记账照片`() {
        val src = mainSource("XiaoTApp.kt")
        val seeded = src.indexOf("repo.ensureSeeded()")
        val clean = src.indexOf("runCatching { repo.cleanOrphanPhotos() }")
        assertTrue("先有数据库和种子数据再清理", seeded >= 0 && clean > seeded)
        assertTrue("清理失败不能挡住 App 启动", src.contains("runCatching { repo.cleanOrphanPhotos() }"))
    }

    // ==================== 3. 记账页照片：不误删原图、不留草稿垃圾 ====================

    @Test
    fun `记账页用RecordPhotoPolicy区分原图和本次新选的草稿`() {
        val src = mainSource("ui/record/RecordScreen.kt")
        assertTrue("记住编辑前数据库里的原图", src.contains("var originalPhotoName by remember { mutableStateOf<String?>(null) }"))
        assertTrue("载入旧账时保存原图文件名", src.contains("originalPhotoName = tx.photoName"))
        assertTrue(
            "点 ✕ 只删新草稿，不删旧账原图",
            src.contains("if (RecordPhotoPolicy.shouldDeleteOnRemove(removing, originalPhotoName)) {")
        )
        assertTrue("换图时清掉上一张没用上的草稿", src.contains("RecordPhotoPolicy.replacedDraftToDelete(photoName, originalPhotoName, name)"))
        assertTrue("放弃页面时清掉没保存的新照片", src.contains("RecordPhotoPolicy.abandonedDraftToDelete(photoName, originalPhotoName)"))
        assertTrue("只有保存成功才算照片有主了", src.contains("savedOk = true"))
        assertTrue("离开页面时只有没保存成功才按草稿清理", src.contains("if (!savedOk) {"))
        assertFalse(
            "旧代码不分原图/草稿，点 ✕ 就直接删文件",
            src.contains("photoStore.delete(photoName)")
        )
    }
}

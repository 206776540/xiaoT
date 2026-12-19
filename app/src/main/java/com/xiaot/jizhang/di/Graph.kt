package com.xiaot.jizhang.di

import android.content.Context
import com.xiaot.jizhang.ai.AiChatController
import com.xiaot.jizhang.ai.AiSettingsStore
import com.xiaot.jizhang.ai.ChatImageStore
import com.xiaot.jizhang.ai.FileAiChatStore
import com.xiaot.jizhang.ai.HttpAiGateway
import com.xiaot.jizhang.data.AppDatabase
import com.xiaot.jizhang.data.Repository
import com.xiaot.jizhang.ui.detail.PendingDeleteStore
import com.xiaot.jizhang.util.PhotoStore
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * 极简服务定位器。
 *
 * 【为什么不用 Hilt】PRD 技术选型里写明了：小项目引依赖注入框架是杀鸡用牛刀。
 * 整个 App 只有一个 Activity、一个数据库、一个仓库，用这个就够了。
 */
object Graph {

    @Volatile
    private var repo: Repository? = null

    @Volatile
    private var ai: AiChatController? = null

    @Volatile
    private var chatImagesStore: ChatImageStore? = null

    @Volatile
    private var pendingDeletesStore: PendingDeleteStore? = null

    val repository: Repository
        get() = repo ?: error("Graph 还没初始化，检查 XiaoTApp.onCreate")

    /**
     * 需求 19 · AI 记账的控制器（整个 App 共用一个）。
     * 对话和草稿由 [FileAiChatStore] 存到本机文件里：切到别的页、杀掉 App 再打开都还在（v1.4.2 起）。
     * 只有确认记账之后才会写进账本数据库；单纯的聊天内容不进数据库。
     */
    val aiController: AiChatController
        get() = ai ?: error("AI 控制器还没初始化，检查 XiaoTApp.onCreate")

    /** 需求 19 · 聊天里发的图片存在这里（filesDir/ai_chat/images） */
    val chatImages: ChatImageStore
        get() = chatImagesStore ?: error("聊天图片仓库还没初始化，检查 XiaoTApp.onCreate")

    /**
     * v1.4.5：手动记账「左滑删除 → 3 秒内可撤销」的待删除队列。
     * 它属于整个 App 而不是某个页面：切到「AI对话」或别的底部页时计时器不会被取消。
     */
    val pendingDeletes: PendingDeleteStore
        get() = pendingDeletesStore ?: error("待删除队列还没初始化，检查 XiaoTApp.onCreate")

    fun init(context: Context) {
        if (repo == null) {
            synchronized(this) {
                if (repo == null) {
                    val app = context.applicationContext
                    val db = AppDatabase.build(app)
                    val r = Repository(db, PhotoStore(app))
                    val dir = File(app.filesDir, "ai_chat")
                    val images = ChatImageStore(File(dir, "images"))
                    repo = r
                    chatImagesStore = images
                    pendingDeletesStore = PendingDeleteStore(mainScope()) { id -> r.deleteTransaction(id) }
                    ai = AiChatController(
                        gateway = HttpAiGateway(),
                        repo = r,
                        store = AiSettingsStore(r),
                        chatStore = FileAiChatStore(File(dir, "chat.json"), images),
                        chatImages = images
                    )
                }
            }
        }
    }

    /** 测试用：直接塞一个仓库进来 */
    fun override(repository: Repository) {
        repo = repository
        ai = null
        chatImagesStore = null
        pendingDeletesStore = PendingDeleteStore(mainScope()) { id -> repository.deleteTransaction(id) }
    }

    private fun mainScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
}

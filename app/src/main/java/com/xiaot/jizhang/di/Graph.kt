package com.xiaot.jizhang.di

import android.content.Context
import com.xiaot.jizhang.ai.AiChatController
import com.xiaot.jizhang.ai.AiSettingsStore
import com.xiaot.jizhang.ai.HttpAiGateway
import com.xiaot.jizhang.data.AppDatabase
import com.xiaot.jizhang.data.Repository
import com.xiaot.jizhang.util.PhotoStore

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

    val repository: Repository
        get() = repo ?: error("Graph 还没初始化，检查 XiaoTApp.onCreate")

    /**
     * 需求 19 · AI 记账的控制器（整个 App 共用一个）。
     * 对话和草稿都在它的内存里：切到别的页再回来还在，杀掉 App 就清空（本来就不入库）。
     */
    val aiController: AiChatController
        get() = ai ?: error("AI 控制器还没初始化，检查 XiaoTApp.onCreate")

    fun init(context: Context) {
        if (repo == null) {
            synchronized(this) {
                if (repo == null) {
                    val app = context.applicationContext
                    val db = AppDatabase.build(app)
                    val r = Repository(db, PhotoStore(app))
                    repo = r
                    ai = AiChatController(HttpAiGateway(), r, AiSettingsStore(r))
                }
            }
        }
    }

    /** 测试用：直接塞一个仓库进来 */
    fun override(repository: Repository) {
        repo = repository
        ai = null
    }
}

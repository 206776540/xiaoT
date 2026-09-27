package com.xiaot.jizhang.di

import android.content.Context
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

    val repository: Repository
        get() = repo ?: error("Graph 还没初始化，检查 XiaoTApp.onCreate")

    fun init(context: Context) {
        if (repo == null) {
            synchronized(this) {
                if (repo == null) {
                    val app = context.applicationContext
                    val db = AppDatabase.build(app)
                    repo = Repository(db, PhotoStore(app))
                }
            }
        }
    }

    /** 测试用：直接塞一个仓库进来 */
    fun override( repository: Repository) {
        repo = repository
    }
}

package com.xiaot.jizhang

import android.app.Application
import com.xiaot.jizhang.di.Graph
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 应用入口。第一版是纯本地单机 App，这里负责初始化数据库并灌入内置分类。
 */
class XiaoTApp : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        instance = this
        Graph.init(this)
        // 首次启动灌入内置分类（已有分类就什么都不做）
        appScope.launch {
            runCatching { Graph.repository.ensureSeeded() }
        }
    }

    companion object {
        lateinit var instance: XiaoTApp
            private set
    }
}

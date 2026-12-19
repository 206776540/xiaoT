package com.xiaot.jizhang

import android.app.Application
import com.xiaot.jizhang.di.Graph
import com.xiaot.jizhang.util.Haptics
import com.xiaot.jizhang.util.ReminderScheduler
import com.xiaot.jizhang.util.SoundPlayer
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

        // 音效和震动要在最早期就把系统服务拿到手：
        // 第一次按键才去 getSystemService 的话，那一下会有几十毫秒延迟（按键就不跟手了）
        SoundPlayer.attach(this)
        Haptics.attach(this)

        // 首次启动灌入内置分类（已有分类就什么都不做），顺便把音效开关读回来
        appScope.launch {
            runCatching {
                val repo = Graph.repository
                repo.ensureSeeded()
                // v1.4.5：上次进程被杀掉时没来得及保存的记账照片（比如相机写完图、表单还没保存）
                // 数据库里没有任何账目引用它们，启动时清掉，避免越攒越多。只动 photos 目录，不碰账目和聊天图片。
                runCatching { repo.cleanOrphanPhotos() }
                SoundPlayer.enabled =
                    repo.getBoolSetting(com.xiaot.jizhang.data.SettingsKeys.SOUND_ENABLED, true)
                Haptics.enabled =
                    repo.getBoolSetting(com.xiaot.jizhang.data.SettingsKeys.VIBRATE_ENABLED, true)
                SoundPlayer.warmUp()

                // 修 bug 19：AlarmManager 里的闹钟重启手机就没了，
                // 也扛不住被系统清后台，所以每次开 App 都补排一次，成本极低。
                if (repo.dailyReminderOn()) {
                    ReminderScheduler.scheduleDaily(this@XiaoTApp)
                }
            }
        }
    }

    companion object {
        lateinit var instance: XiaoTApp
            private set
    }
}

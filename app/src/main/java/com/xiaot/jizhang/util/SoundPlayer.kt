package com.xiaot.jizhang.util

import android.media.AudioManager
import android.media.ToneGenerator
import android.util.Log

/**
 * 记账成功的提示音（PRD 5.8「记账音效」）。
 *
 * 用系统自带的 ToneGenerator，不额外打包音频文件，也不占体积。
 */
object SoundPlayer {

    private const val TAG = "SoundPlayer"
    private var tone: ToneGenerator? = null

    fun playSaved() {
        try {
            if (tone == null) {
                tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 70)
            }
            tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 90)
        } catch (t: Throwable) {
            // 没有音频设备 / 被占用时静默失败，不能因为一声"叮"让记账崩掉
            Log.d(TAG, "播放音效失败: ${t.message}")
        }
    }

    fun release() {
        runCatching {
            tone?.release()
            tone = null
        }
    }
}

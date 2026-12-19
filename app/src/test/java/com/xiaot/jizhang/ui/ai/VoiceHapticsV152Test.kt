package com.xiaot.jizhang.ui.ai

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.5.2 · 按住说话的轻震动接线测试。
 *
 * 不碰真马达：用假后端验证「只有一次真正被接受的按住才会触发一次触感」，
 * 再读源码确认真机的 rememberVoiceInput 真的把 Haptics.playVoiceStart 接上了。
 */
class VoiceHapticsV152Test {

    private class FakeBackend(var throwOnStart: Boolean = false) : VoiceBackend {
        var starts = 0
        var cancels = 0
        override fun start(onEvent: (VoiceEvent) -> Unit) {
            starts++
            if (throwOnStart) throw IllegalStateException("模拟麦克风被占用")
        }
        override fun stop() {}
        override fun cancel() { cancels++ }
        override fun release() {}
    }

    private fun projectDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        while (dir != null) {
            if (File(dir, "src/main/java/com/xiaot/jizhang").isDirectory) return dir
            dir = dir.parentFile
        }
        error("找不到 app 模块目录")
    }

    private fun mainSource(relative: String): String =
        File(projectDir(), "src/main/java/com/xiaot/jizhang/$relative").readText()

    @Test
    fun `真正开始一次按住识别时只震一下`() {
        val backend = FakeBackend()
        var ticks = 0
        val v = VoiceInput(backend, onText = {}, post = { it() }, onPressed = { ticks++ })
        v.press()
        assertEquals("按住一次只给一下触感", 1, ticks)
        assertEquals(1, backend.starts)
        assertTrue(v.active)
    }

    @Test
    fun `已经按着时重复的按下事件不会多震`() {
        val backend = FakeBackend()
        var ticks = 0
        val v = VoiceInput(backend, onText = {}, post = { it() }, onPressed = { ticks++ })
        v.press()
        v.press()
        v.press()
        assertEquals(1, ticks)
        assertEquals(1, backend.starts)
    }

    @Test
    fun `松开后再按一次_新的一次识别会再轻震一下`() {
        val backend = FakeBackend()
        var ticks = 0
        val v = VoiceInput(backend, onText = {}, post = { it() }, onPressed = { ticks++ })
        v.press()
        v.release()
        assertEquals("松开本身不再额外震动", 1, ticks)
        v.press()
        assertEquals(2, ticks)
    }

    @Test
    fun `页面销毁后或后端启动失败时不会白震`() {
        val backend = FakeBackend()
        var ticks = 0
        val v = VoiceInput(backend, onText = {}, post = { it() }, onPressed = { ticks++ })
        v.destroy()
        v.press()
        assertEquals(0, ticks)

        val bad = FakeBackend(throwOnStart = true)
        var badTicks = 0
        val v2 = VoiceInput(bad, onText = {}, post = { it() }, onPressed = { badTicks++ })
        v2.press()
        assertEquals("麦克风没起来就不该假装开始了", 0, badTicks)
        assertFalse(v2.active)
        assertTrue(v2.hint != null)
    }

    @Test
    fun `触感回调出问题也绝不能挡住录音`() {
        val backend = FakeBackend()
        val v = VoiceInput(backend, onText = {}, post = { it() }, onPressed = { error("马达异常") })
        v.press()
        assertEquals(1, backend.starts)
        assertTrue(v.active)
    }

    @Test
    fun `真机的语音输入已经接上轻轻的开始震动`() {
        val voice = mainSource("ui/ai/VoiceInput.kt")
        assertTrue("rememberVoiceInput 要传入 onPressed", voice.contains("onPressed = { Haptics.playVoiceStart() }"))
        assertTrue("需要导入 Haptics", voice.contains("import com.xiaot.jizhang.util.Haptics"))
        val haptics = mainSource("util/Haptics.kt")
        assertTrue("要有一个独立的轻震动规格", haptics.contains("val VOICE_START = HapticSpec("))
        assertTrue("要有播放这个规格的入口", haptics.contains("fun playVoiceStart(): Boolean = perform(VOICE_START)"))
        // 不能绕过 Haptics.enabled / available：必须走 perform
        assertFalse(haptics.substringAfter("fun playVoiceStart").substringBefore("\n").contains("vibrate("))
    }
}

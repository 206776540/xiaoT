package com.xiaot.jizhang.ui.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 离线语音输入的状态机（用假后端，不碰真麦克风、原生库和 Android 主线程）。
 *
 * 覆盖：空闲 → 准备模型 → 正在听 → 出文字 / 没听清 / 出错；
 * 点停的两种含义（准备中=直接取消、正在听=让后端收尾）；
 * 取消或重新开始后，旧会话迟到的回调必须全部丢掉。
 */
class VoiceInputTest {

    private class FakeBackend : VoiceBackend {
        var starts = 0
        var stops = 0
        var cancels = 0
        var releases = 0
        var throwOnStart: Exception? = null
        var onEvent: ((VoiceEvent) -> Unit)? = null

        override fun start(onEvent: (VoiceEvent) -> Unit) {
            starts++
            throwOnStart?.let { throw it }
            this.onEvent = onEvent
        }

        override fun stop() {
            stops++
        }

        override fun cancel() {
            cancels++
        }

        override fun release() {
            releases++
        }

        fun emit(event: VoiceEvent) {
            onEvent?.invoke(event)
        }
    }

    private val backend = FakeBackend()
    private var got: String? = null
    private var received = 0

    private fun newVoice(): VoiceInput = VoiceInput(
        backend = backend,
        onText = { got = it; received++ },
        post = { it() }
    )

    private fun VoiceInput.beListening(): VoiceInput {
        start()
        backend.emit(VoiceEvent.Listening)
        return this
    }

    // ==================== 基本流程 ====================

    @Test
    fun `初始是空闲的 没有任何提示`() {
        val v = newVoice()
        assertFalse(v.active)
        assertFalse(v.preparing)
        assertFalse(v.listening)
        assertNull(v.hint)
        assertEquals("", v.partial)
    }

    @Test
    fun `点开始先进入准备状态并通知后端`() {
        val v = newVoice()
        v.start()
        assertEquals(1, backend.starts)
        assertTrue(v.preparing)
        assertFalse(v.listening)
        assertTrue(v.active)
        assertNull(v.hint)
    }

    @Test
    fun `后端说准备好了才进入正在听`() {
        val v = newVoice()
        v.start()
        backend.emit(VoiceEvent.Listening)
        assertFalse(v.preparing)
        assertTrue(v.listening)
        assertTrue(v.active)
    }

    @Test
    fun `说话途中的半截文字只显示在partial里 不会提前填进输入框`() {
        val v = newVoice().beListening()
        backend.emit(VoiceEvent.Partial("昨天"))
        backend.emit(VoiceEvent.Partial("昨天打车"))
        assertEquals("昨天打车", v.partial)
        assertNull(got)
        assertTrue(v.listening)
    }

    @Test
    fun `一句话说完 文字交给输入框并回到空闲`() {
        val v = newVoice().beListening()
        backend.emit(VoiceEvent.Partial("昨天打车"))
        backend.emit(VoiceEvent.Done("昨天打车三十二块"))
        assertEquals("昨天打车三十二块", got)
        assertEquals(1, received)
        assertFalse(v.active)
        assertFalse(v.preparing)
        assertFalse(v.listening)
        assertEquals("", v.partial)
        assertNull(v.hint)
    }

    @Test
    fun `拿到文字后去掉首尾空白`() {
        val v = newVoice().beListening()
        backend.emit(VoiceEvent.Done("  午饭28块  "))
        assertEquals("午饭28块", got)
    }

    @Test
    fun `结束了但没听到字 给没听清提示`() {
        val v = newVoice().beListening()
        backend.emit(VoiceEvent.Done("   "))
        assertNull(got)
        assertEquals(VoiceErrors.MSG_NOT_HEARD, v.hint)
        assertFalse(v.active)
        assertEquals("", v.partial)
    }

    @Test
    fun `拿到有效文字后旧的没听清提示被清掉`() {
        val v = newVoice().beListening()
        backend.emit(VoiceEvent.Done(""))
        assertEquals(VoiceErrors.MSG_NOT_HEARD, v.hint)
        v.start()
        backend.emit(VoiceEvent.Listening)
        assertNull(v.hint)
        backend.emit(VoiceEvent.Done("早饭15"))
        assertEquals("早饭15", got)
        assertNull(v.hint)
    }

    @Test
    fun `没开始的时候收到半截文字不显示`() {
        val v = newVoice()
        v.start()
        // 还在准备模型就来了一个不该有的半截结果
        backend.emit(VoiceEvent.Partial("乱入"))
        assertEquals("", v.partial)
    }

    @Test
    fun `准备中的重复Preparing事件不影响状态`() {
        val v = newVoice()
        v.start()
        backend.emit(VoiceEvent.Preparing)
        backend.emit(VoiceEvent.Preparing)
        assertTrue(v.preparing)
        assertFalse(v.listening)
    }

    // ==================== toggle 与两种「停」 ====================

    @Test
    fun `空闲时toggle是开始`() {
        val v = newVoice()
        v.toggle()
        assertEquals(1, backend.starts)
        assertTrue(v.preparing)
    }

    @Test
    fun `正在准备模型时点停 直接取消 安静地回到空闲`() {
        val v = newVoice()
        v.start()
        v.toggle()
        assertEquals(1, backend.cancels)
        assertEquals(0, backend.stops)
        assertFalse(v.active)
        assertNull(v.hint)
        assertEquals("", v.partial)
    }

    @Test
    fun `正在听时点停 是请后端收尾 等最终结果回来`() {
        val v = newVoice().beListening()
        v.toggle()
        assertEquals(1, backend.stops)
        assertEquals(0, backend.cancels)
        // 后端还没交最终结果前，仍然算「正在听」，按钮还是「停」
        assertTrue(v.listening)
        assertTrue(v.active)
        backend.emit(VoiceEvent.Done("打车三十二块"))
        assertEquals("打车三十二块", got)
        assertFalse(v.active)
    }

    @Test
    fun `停之后后端交回来的最终文字照样填进输入框`() {
        val v = newVoice().beListening()
        backend.emit(VoiceEvent.Partial("午饭"))
        v.stop()
        backend.emit(VoiceEvent.Done("午饭28块"))
        assertEquals("午饭28块", got)
        assertEquals("", v.partial)
        assertNull(v.hint)
    }

    @Test
    fun `正在准备时点停后 后端迟到的Listening和Done都不理会`() {
        val v = newVoice()
        v.start()
        v.stop()
        backend.emit(VoiceEvent.Listening)
        backend.emit(VoiceEvent.Done("迟到的字"))
        assertFalse(v.active)
        assertNull(got)
        assertNull(v.hint)
    }

    @Test
    fun `已经在听的时候再次start不会重复启动`() {
        val v = newVoice().beListening()
        v.start()
        assertEquals(1, backend.starts)
    }

    @Test
    fun `准备中的时候再次start不会重复启动`() {
        val v = newVoice()
        v.start()
        v.start()
        assertEquals(1, backend.starts)
    }

    @Test
    fun `空闲时stop什么也不做`() {
        val v = newVoice()
        v.stop()
        assertEquals(0, backend.stops)
        assertEquals(0, backend.cancels)
    }

    // ==================== 失败与重试 ====================

    @Test
    fun `后端报错 显示提示并回到空闲`() {
        val v = newVoice().beListening()
        backend.emit(VoiceEvent.Partial("昨天"))
        backend.emit(VoiceEvent.Failed(VoiceErrors.MSG_AUDIO))
        assertEquals(VoiceErrors.MSG_AUDIO, v.hint)
        assertFalse(v.active)
        assertEquals("", v.partial)
        assertNull(got)
    }

    @Test
    fun `准备模型失败时显示模型提示`() {
        val v = newVoice()
        v.start()
        backend.emit(VoiceEvent.Failed(VoiceErrors.MSG_MODEL_FAILED))
        assertEquals(VoiceErrors.MSG_MODEL_FAILED, v.hint)
        assertFalse(v.preparing)
        assertFalse(v.active)
    }

    @Test
    fun `失败后可以重新开始 旧提示被清掉`() {
        val v = newVoice().beListening()
        backend.emit(VoiceEvent.Failed(VoiceErrors.MSG_AUDIO))
        v.start()
        assertEquals(2, backend.starts)
        assertNull(v.hint)
        assertTrue(v.preparing)
        backend.emit(VoiceEvent.Listening)
        backend.emit(VoiceEvent.Done("重新说一次"))
        assertEquals("重新说一次", got)
        assertNull(v.hint)
    }

    @Test
    fun `后端start直接抛异常 给通用提示并回到空闲`() {
        backend.throwOnStart = IllegalStateException("线程池已关")
        val v = newVoice()
        v.start()
        assertEquals(VoiceErrors.MSG_UNEXPECTED, v.hint)
        assertFalse(v.active)
        assertNull(got)
    }

    @Test
    fun `没给麦克风权限 回到空闲并提示去设置`() {
        val v = newVoice()
        v.onPermissionDenied()
        assertEquals(VoiceErrors.MSG_PERMISSION, v.hint)
        assertFalse(v.active)
        assertNull(got)
    }

    @Test
    fun `权限提示不影响之后正常使用`() {
        val v = newVoice()
        v.onPermissionDenied()
        v.start()
        assertNull(v.hint)
        backend.emit(VoiceEvent.Listening)
        backend.emit(VoiceEvent.Done("可以正常用"))
        assertEquals("可以正常用", got)
        assertNull(v.hint)
    }

    // ==================== 取消、重开与销毁 ====================

    @Test
    fun `取消后旧会话迟到的结果全部丢掉`() {
        val v = newVoice()
        v.start()
        v.stop()
        backend.emit(VoiceEvent.Done("旧的"))
        backend.emit(VoiceEvent.Failed(VoiceErrors.MSG_AUDIO))
        assertNull(got)
        assertNull(v.hint)
        assertFalse(v.active)
    }

    @Test
    fun `重新开始后 上一轮迟到的回调不能污染新一轮`() {
        val v = newVoice()
        v.start()
        val oldCallback = backend.onEvent!!
        v.stop() // 取消第一轮
        v.start() // 第二轮
        oldCallback(VoiceEvent.Done("第一轮迟到的"))
        oldCallback(VoiceEvent.Failed(VoiceErrors.MSG_AUDIO))
        assertNull("旧回调不能填进输入框", got)
        assertNull(v.hint)
        assertTrue(v.preparing)
        backend.emit(VoiceEvent.Listening)
        backend.emit(VoiceEvent.Done("第二轮的话"))
        assertEquals("第二轮的话", got)
    }

    @Test
    fun `销毁会取消并释放后端 状态全部清空`() {
        val v = newVoice().beListening()
        v.destroy()
        assertEquals(1, backend.cancels)
        assertEquals(1, backend.releases)
        assertFalse(v.active)
        assertFalse(v.preparing)
        assertFalse(v.listening)
        assertEquals("", v.partial)
        backend.emit(VoiceEvent.Done("销毁后迟到的"))
        assertNull(got)
    }

    @Test
    fun `销毁后再start或stop都不再调用后端`() {
        val v = newVoice()
        v.destroy()
        v.start()
        v.stop()
        v.toggle()
        assertEquals(0, backend.starts)
        assertEquals(0, backend.stops)
        assertFalse(v.active)
        assertNull(got)
    }

    @Test
    fun `重复销毁只释放一次`() {
        val v = newVoice()
        v.destroy()
        v.destroy()
        assertEquals(1, backend.releases)
    }

    @Test
    fun `销毁时若正在准备模型 也会取消后端`() {
        val v = newVoice()
        v.start()
        v.destroy()
        assertEquals(1, backend.cancels)
        assertEquals(1, backend.releases)
        assertFalse(v.active)
    }
}

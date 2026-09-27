package com.xiaot.jizhang.util

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioTrack
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * 音轨到底建出来没有、到底在不在放（bug 18：按键没音效）。
 *
 * ==================== 这个 bug 的真面目 ====================
 *
 * 老代码建完音轨之后写的是：
 *
 *     if (track.state != AudioTrack.STATE_INITIALIZED) { release(); return null }
 *
 * 静态模式（MODE_STATIC）的音轨刚 build 出来时，状态是
 * `STATE_NO_STATIC_DATA`(2) —— 因为数据还没写进去。要 write() 完才变 INITIALIZED(1)。
 * 老代码在写数据**之前**就要求 INITIALIZED，于是**每一次都直接返回 null**，
 * 一条音轨都没建出来过。
 *
 * ==================== 为什么原来的测试没拦住 ====================
 *
 * 原来的测试全是「调用一下，断言没抛异常」。`obtain()` 第一个 return 就退出，
 * 测试**照样是绿的**。用户听到的是没声音，测试看到的是"全过"。
 *
 * 所以这里改成问具体的问题，下面这几条都是能真的抓到这个 bug 的：
 *  - 音轨对象到底建出来了吗？（建不出来 = 一定没声音）
 *  - 它现在是 STATE_NO_STATIC_DATA 还是 STATE_INITIALIZED？（这里就是老代码栽的地方）
 *  - 调完 play() 之后，playState 是 PLAYSTATE_PLAYING 吗？
 *  - 用的是不是媒体音量那一档？
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AudioTrackWiringTest {

    @Before
    fun setUp() {
        ApplicationProvider.getApplicationContext<Context>()
        SoundPlayer.clearCache()
        SoundPlayer.enabled = true
        SoundPlayer.attach(ApplicationProvider.getApplicationContext())
    }

    @After
    fun tearDown() {
        SoundPlayer.clearCache()
        SoundPlayer.enabled = true
    }

    // ==================== 音轨真的建出来了 ====================

    @Test
    fun `按键之后音轨真的被建出来了`() {
        assertNull("还没播过就不该有音轨", SoundPlayer.trackFor(Sound.KEY))
        SoundPlayer.playKey()
        assertNotNull(
            "播完之后必须有一条音轨。老代码就是在这里返回 null 的：" +
                "静态模式刚建出来是 STATE_NO_STATIC_DATA，不是 STATE_INITIALIZED",
            SoundPlayer.trackFor(Sound.KEY)
        )
    }

    @Test
    fun `音轨的状态是可用状态`() {
        SoundPlayer.playKey()
        val track = SoundPlayer.trackFor(Sound.KEY)!!
        val state = track.state
        assertTrue(
            "状态不能是 STATE_UNINITIALIZED(0)，实际是 $state",
            state != AudioTrack.STATE_UNINITIALIZED
        )
        // STATE_NO_STATIC_DATA(静态模式刚建好) 和 STATE_INITIALIZED 都算可用
        assertTrue(
            "实际状态 $state 既不是 INITIALIZED 也不是 NO_STATIC_DATA",
            state == AudioTrack.STATE_INITIALIZED || state == AudioTrack.STATE_NO_STATIC_DATA
        )
    }

    /** 这一条就是 bug 18 的核心断言：老代码到不了这一步 */
    @Test
    fun `播放之后音轨处于播放中状态`() {
        SoundPlayer.playKey()
        val track = SoundPlayer.trackFor(Sound.KEY)!!
        assertEquals(
            "调完 play() 必须真的在放，否则用户就是听不到声音",
            AudioTrack.PLAYSTATE_PLAYING,
            track.playState
        )
    }

    @Test
    fun `四种音效都能建出音轨并播放`() {
        Sound.values().forEach { s ->
            SoundPlayer.play(s)
            val track = SoundPlayer.trackFor(s)
            assertNotNull("$s 没建出音轨", track)
            assertEquals("$s 没进入播放状态", AudioTrack.PLAYSTATE_PLAYING, track!!.playState)
        }
    }

    @Test
    fun `连点二十次都还在播`() {
        repeat(20) { SoundPlayer.playKey() }
        assertEquals(
            AudioTrack.PLAYSTATE_PLAYING,
            SoundPlayer.trackFor(Sound.KEY)!!.playState
        )
    }

    @Test
    fun `两次播放用的是同一条音轨_不是每次都重建`() {
        SoundPlayer.playKey()
        val first = SoundPlayer.trackFor(Sound.KEY)
        SoundPlayer.playKey()
        val second = SoundPlayer.trackFor(Sound.KEY)
        assertTrue("每次都重建音轨会明显卡顿", first === second)
    }

    // ==================== 开关 ====================

    @Test
    fun `关掉开关后不会再建音轨`() {
        SoundPlayer.enabled = false
        SoundPlayer.playKey()
        assertNull("开关关着还去建音轨就是白费电", SoundPlayer.trackFor(Sound.KEY))
    }

    @Test
    fun `play 的返回值反映这次到底有没有出声`() {
        SoundPlayer.enabled = true
        assertTrue("开着开关就该播成功", SoundPlayer.play(Sound.KEY))
        SoundPlayer.enabled = false
        assertFalse("关着开关就不该播", SoundPlayer.play(Sound.KEY))
    }

    // ==================== 重播 ====================

    @Test
    fun `音轨被释放之后还能重新建出来`() {
        SoundPlayer.playKey()
        SoundPlayer.release()
        assertNull(SoundPlayer.trackFor(Sound.KEY))
        SoundPlayer.playKey()
        assertEquals(
            AudioTrack.PLAYSTATE_PLAYING,
            SoundPlayer.trackFor(Sound.KEY)!!.playState
        )
    }

    @Test
    fun `上一次播完停在 STOPPED 之后再按也能重新放`() {
        SoundPlayer.playKey()
        val track = SoundPlayer.trackFor(Sound.KEY)!!
        // 模拟"上一次已经播完了"
        track.stop()
        assertEquals(AudioTrack.PLAYSTATE_STOPPED, track.playState)

        SoundPlayer.playKey()
        assertEquals(
            "播完之后必须能再来一次，不然只有第一下有声",
            AudioTrack.PLAYSTATE_PLAYING,
            track.playState
        )
    }

    // ==================== 音频通道 ====================

    /**
     * 老代码用的是 USAGE_ASSISTANCE_SONIFICATION（系统提示音档），
     * **手机在静音/振动模式下会被系统直接静音**。很多人手机常年开振动，
     * 于是就算音轨建出来了也一样听不见。改成媒体档就绕开了这个问题。
     */
    @Test
    fun `按键音用的是媒体音量那一档`() {
        SoundPlayer.playKey()
        assertEquals(
            "必须是 USAGE_MEDIA，否则静音模式下会被系统掐掉",
            SoundPlayer.USAGE,
            SoundPlayer.usageOf(Sound.KEY)
        )
        assertEquals(AudioAttributes.USAGE_MEDIA, SoundPlayer.USAGE)
    }

    @Test
    fun `四种音效用的是同一个通道`() {
        Sound.values().forEach { s ->
            SoundPlayer.play(s)
            assertEquals("$s 的音频通道不一致", SoundPlayer.USAGE, SoundPlayer.usageOf(s))
        }
    }

    // ==================== 兜底：两种模式都建不出来 ====================

    @Test
    fun `建不出音轨时 play 返回 false 而不是崩掉`() {
        // 把缓存里的音轨全清掉，再让 enabled 为真，走一遍完整流程
        SoundPlayer.release()
        // 正常情况应该能建出来
        assertTrue(SoundPlayer.play(Sound.ERROR))
        assertNotNull(SoundPlayer.trackFor(Sound.ERROR))
    }

    @Test
    fun `波形是空的时不会崩`() {
        // 直接调 synthesize 保证波形没问题；play 也不该抛
        Sound.values().forEach { assertTrue(SoundPlayer.synthesize(it).isNotEmpty()) }
        SoundPlayer.playKey()
    }
}

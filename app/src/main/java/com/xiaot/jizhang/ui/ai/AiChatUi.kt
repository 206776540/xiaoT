package com.xiaot.jizhang.ui.ai

import com.xiaot.jizhang.ai.AiBatch
import com.xiaot.jizhang.ai.DraftItem
import com.xiaot.jizhang.ai.DraftStatus
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.util.Money
import java.time.LocalDate

/**
 * 「明细」页（底部第 1 格）的两个层：AI对话 ｜ 手动记账。
 *
 * 用户确认（需求 19）：明细页分成两层，默认落在「AI对话」；
 * 「手动记账」就是原来那一页，一模一样，只是上面多了一条切换栏。
 */
enum class DetailLayer(val label: String) {
    AI("AI对话"),
    MANUAL("手动记账");

    companion object {
        /** 打开 App 先看到的是「AI对话」 */
        val default: DetailLayer = AI

        fun labels(): List<String> = entries.map { it.label }

        /** 找不到（越界）就回到默认层，不让界面崩 */
        fun byOrdinal(ordinal: Int): DetailLayer = entries.getOrNull(ordinal) ?: default
    }
}

/**
 * AI 对话层上显示的文字，全在这里算好。
 * 这样不用启动界面也能写单元测试（标红、标黄、按钮文案、金额格式）。
 */
object AiChatText {

    /** 金额一栏显示什么：缺金额是红色的「请填写金额」，收入带 +，支出带 - */
    fun amountText(item: DraftItem): String {
        val cents = item.amountCents ?: return "请填写金额"
        val body = "¥" + Money.formatCents(cents)
        return when (item.type) {
            TxType.INCOME -> "+$body"
            TxType.EXPENSE -> "-$body"
            // 类型还没判断出来：不擅自加正负号
            null -> body
        }
    }

    /** 类型一栏显示什么；null = 标红「请选择类型」 */
    fun typeText(type: TxType?): String = when (type) {
        TxType.EXPENSE -> "支出"
        TxType.INCOME -> "收入"
        null -> "请选择类型"
    }

    /** 日期一栏显示什么；日期有问题时显示具体原因（「日期不能晚于今天」等） */
    fun dateText(item: DraftItem): String {
        val day = item.dateEpochDay
        if (day != null && item.dateIssue == null) return LocalDate.ofEpochDay(day).toString()
        return item.dateIssue?.message ?: "请填写日期"
    }

    /** 分类是 AI 猜的 / 兜底「其他」时，给一句提示让用户看一眼 */
    fun categoryHint(item: DraftItem): String? {
        if (!item.categoryGuessed || item.categoryId == null) return null
        return "分类拿不准，已先归到「${item.categoryName}」，请确认一下"
    }

    /** 这一组底部的按钮文案 */
    fun confirmLabel(batch: AiBatch): String {
        val n = batch.pendingItems.size
        return if (n == 0) "已处理完" else "确认记账（$n 笔）"
    }

    /** 这一组还不能确认时的原因（信息不全）；能确认返回 null */
    fun incompleteHint(batch: AiBatch): String? {
        val n = batch.pendingIncompleteCount
        if (n == 0) return null
        return "还有 $n 笔信息不全，补齐后才能记账"
    }

    /** 状态印章：只有已入账 / 已撤销才有；待确认不盖 */
    fun stampText(status: DraftStatus): String? = when (status) {
        DraftStatus.PENDING -> null
        DraftStatus.POSTED -> "已入账"
        DraftStatus.REVOKED -> "已撤销"
    }

    /** 输入框里的字能不能发出去：不能是空白，也不能正在等上一条回复 */
    fun canSend(input: String, thinking: Boolean): Boolean = input.isNotBlank() && !thinking

    /** 一打开（还没说过话）时的招呼语和例子 */
    const val GREETING_TITLE = "说一句就能记账"
    const val GREETING_SUBTITLE = "比如：昨天打车 32 块"
    const val GREETING_EXAMPLE = "也可以一次说好几笔：早饭 15，午饭 28，打车 32"
}

/**
 * 语音识别出错时给用户看的中文提示（纯数字映射，方便单测）。
 * 数字和 Android 的 SpeechRecognizer.ERROR_* 常量一致。
 */
object VoiceErrors {
    const val MSG_UNAVAILABLE = "这台手机没有可用的语音识别服务，请用键盘输入"
    const val MSG_PERMISSION = "没有麦克风权限，请到系统设置打开，或用键盘输入"
    const val MSG_NOT_HEARD = "没听清，请再说一次，或用键盘输入"
    const val MSG_AUDIO = "录音出错了，请再试一次，或用键盘输入"
    const val MSG_NETWORK = "语音识别服务连不上，请检查网络，或用键盘输入"
    const val MSG_BUSY = "语音识别正忙，稍后再试"
    const val MSG_RATE = "语音识别太频繁了，稍后再试"
    const val MSG_LANGUAGE = "手机语音识别不支持中文，请用键盘输入"
    const val MSG_GENERIC = "语音识别出错了，请用键盘输入"

    // 与 android.speech.SpeechRecognizer 的 ERROR_* 常量取值一一对应
    private const val ERROR_NETWORK_TIMEOUT = 1
    private const val ERROR_NETWORK = 2
    private const val ERROR_AUDIO = 3
    private const val ERROR_SERVER = 4
    private const val ERROR_CLIENT = 5
    private const val ERROR_SPEECH_TIMEOUT = 6
    private const val ERROR_NO_MATCH = 7
    private const val ERROR_RECOGNIZER_BUSY = 8
    private const val ERROR_INSUFFICIENT_PERMISSIONS = 9
    private const val ERROR_TOO_MANY_REQUESTS = 10
    private const val ERROR_SERVER_DISCONNECTED = 11
    private const val ERROR_LANGUAGE_NOT_SUPPORTED = 12
    private const val ERROR_LANGUAGE_UNAVAILABLE = 13

    fun messageFor(code: Int): String = when (code) {
        ERROR_INSUFFICIENT_PERMISSIONS -> MSG_PERMISSION
        ERROR_NETWORK_TIMEOUT, ERROR_NETWORK, ERROR_SERVER, ERROR_SERVER_DISCONNECTED -> MSG_NETWORK
        ERROR_AUDIO -> MSG_AUDIO
        ERROR_SPEECH_TIMEOUT, ERROR_NO_MATCH -> MSG_NOT_HEARD
        ERROR_RECOGNIZER_BUSY, ERROR_CLIENT -> MSG_BUSY
        ERROR_TOO_MANY_REQUESTS -> MSG_RATE
        ERROR_LANGUAGE_NOT_SUPPORTED, ERROR_LANGUAGE_UNAVAILABLE -> MSG_LANGUAGE
        else -> MSG_GENERIC
    }
}

package com.xiaot.jizhang.ui.ai

import com.xiaot.jizhang.ai.AiBatch
import com.xiaot.jizhang.ai.AiImageKind
import com.xiaot.jizhang.ai.DraftItem
import com.xiaot.jizhang.ai.DraftStatus
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.util.Money
import java.io.IOException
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

    /**
     * v1.4.3：带图片的那批草稿顶部的一行说明，告诉用户 AI 把图片认成了什么、入账时图片会怎么处理。
     * 没发图片 / 模型没给类型（null）→ 不显示任何提示。
     */
    fun imageKindHint(batch: AiBatch): String? {
        if (batch.imageName == null) return null
        return when (batch.imageKind) {
            AiImageKind.FOOD -> "AI 认出是美食照：确认记账后，照片会一起存进「记录」，和手动记账的照片放在同一处"
            AiImageKind.SCENERY -> "AI 认出是人文风景照：确认记账后，照片会一起存进「记录」，和手动记账的照片放在同一处"
            AiImageKind.BILL -> "AI 认出是支付账单：只识别账单内容记账，截图不存进「记录」"
            AiImageKind.OTHER -> "AI 觉得是其他图片或拿不准类型：只识别内容记账，不存进「记录」"
            null -> "AI 没判断出这张图片的类型：只识别内容记账，不存进「记录」"
        }
    }

    /**
     * 输入框里的字能不能发出去：不能是空白，也不能正在等上一条回复。
     * v1.4.2：只要带了一张待发送的图片，文字空着也能发（hasImage = true）。
     */
    fun canSend(input: String, thinking: Boolean, hasImage: Boolean = false): Boolean =
        !thinking && (input.isNotBlank() || hasImage)

    /** v1.4.4：AI 头像图片的无障碍说明（读屏软件会读它） */
    const val AI_AVATAR_DESC = "AI 头像"

    /** 一打开（还没说过话）时的招呼语和例子 */
    const val GREETING_TITLE = "说一句就能记账"
    const val GREETING_SUBTITLE = "比如：昨天打车 32 块"
    const val GREETING_EXAMPLE = "也可以一次说好几笔：早饭 15，午饭 28，打车 32"
    const val GREETING_IMAGE_TIP = "也可以点 ＋ 发一张美食照、风景照或账单截图；按住 🎤 说一句，松开就发"

    /** 语音状态行：第一次在解压离线模型 */
    const val VOICE_PREPARING = "正在准备离线语音，请按住别松手…"

    /** 语音状态行：正在听（后面接识别到一半的字） */
    const val VOICE_LISTENING = "正在听，松开就发…"

    /** 刚点完「允许」拿到麦克风权限后的提示：弹窗期间手指已经抬起，所以要请用户重新按住 */
    const val MSG_MIC_READY = "麦克风权限已开启，请按住 🎤 说话，松开就发"

    /** AI 还在回复时又说了一句：不直接发，先放进输入框，并显示这句提示 */
    const val VOICE_BUSY_KEPT = "AI 还在回复，这句话先放进输入框，等它回完再发"

    /** 输入框里没字也没图时的占位提示 */
    const val INPUT_PLACEHOLDER = "记一笔，比如：昨天打车 32 块"

    /** 已经选了一张图片、还没发出去时，输入框的占位提示 */
    const val INPUT_PLACEHOLDER_IMAGE = "可以补一句说明，比如：这是昨晚的晚饭"

    /** 待发送图片下面的一行小字 */
    const val IMAGE_PENDING_HINT = "图片会随这条消息一起发给 AI"

    /** 聊天气泡里的图片文件已经不在了（被清理掉）时显示的字 */
    const val IMAGE_MISSING = "图片已不在了"

    /** 选图 / 拍照失败的提示（Toast） */
    const val MSG_IMAGE_READ_FAILED = "这张图片没读出来，换一张试试"
    const val MSG_PHOTO_FAILED = "没拍到照片，再试一次"
}

/**
 * 输入框右边那个按钮此刻是什么（v1.4.2 起不再有独立的「发送」按钮）。
 * v1.4.3：麦克风改成「按住说话、松开识别」，不再有「点击停止」的 ⏹ 状态，所以只剩两种。
 */
enum class RightSlot {
    /** 有一张待发送的图片：显示「发送」，图片和文字一起发 */
    SEND_IMAGE,
    /** 平时：显示麦克风 🎤，按住说话、松开就发 */
    MIC
}

/** 语音识别结束、拿到文字之后该做什么 */
sealed interface VoiceAction {
    /** 直接作为一条消息发给 AI */
    data class Send(val text: String) : VoiceAction

    /** AI 还在回上一条：先放进输入框，等会儿由用户发 */
    data class KeepInInput(val text: String) : VoiceAction

    /** 什么也没识别到：什么都不做 */
    data object Ignore : VoiceAction
}

/**
 * 「AI对话」输入区的纯逻辑（v1.4.2），不依赖界面，方便单测。
 */
object AiChatInput {

    /**
     * 语音识别结束后做什么：
     * - 空白 → 忽略
     * - AI 正在回复 → 先放回输入框（不丢字、也不打断）
     * - 其它 → 文字直接发给 AI（用户不用再点一次发送）
     */
    fun afterVoice(text: String, thinking: Boolean): VoiceAction {
        val t = text.trim()
        if (t.isEmpty()) return VoiceAction.Ignore
        if (thinking) return VoiceAction.KeepInInput(t)
        return VoiceAction.Send(t)
    }

    /** 右边那个按钮显示什么：有待发送的图片时是「发送」，否则是麦克风（按住说话） */
    fun rightSlot(hasImage: Boolean): RightSlot = if (hasImage) RightSlot.SEND_IMAGE else RightSlot.MIC

    /** 现在能不能发出去（带图时文字可以为空，但 AI 正在回复时不能发） */
    fun canSend(input: String, thinking: Boolean, hasImage: Boolean): Boolean =
        !thinking && (input.isNotBlank() || hasImage)
}

/**
 * 离线语音识别出错时给用户看的中文提示（纯函数映射，方便单测）。
 * 每条都告诉用户「可以用键盘输入」，免得语音坏了就卡住记不了账。
 */
object VoiceErrors {
    const val MSG_PERMISSION = "没有麦克风权限，请到系统设置打开，或用键盘输入"
    const val MSG_NOT_HEARD = "没听清，请再说一次，或用键盘输入"
    const val MSG_AUDIO = "录音出错了，请再试一次，或用键盘输入"
    const val MSG_MODEL_FAILED = "离线语音模型准备失败，请再试一次，或用键盘输入"
    const val MSG_MEMORY = "手机内存不足，加载不了离线语音模型，请用键盘输入"
    const val MSG_UNEXPECTED = "离线语音识别出错了，请再试一次，或用键盘输入"

    /** 把离线识别过程中抛出的异常翻成给用户看的中文提示 */
    fun forError(error: Throwable?): String = when (error) {
        is SecurityException -> MSG_PERMISSION
        is OutOfMemoryError -> MSG_MEMORY
        is IOException -> MSG_MODEL_FAILED
        else -> MSG_UNEXPECTED
    }
}

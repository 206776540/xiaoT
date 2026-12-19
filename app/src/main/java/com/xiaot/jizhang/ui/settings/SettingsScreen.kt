package com.xiaot.jizhang.ui.settings

import com.xiaot.jizhang.ui.components.nbClickable
import com.xiaot.jizhang.ui.components.NbTextButton
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xiaot.jizhang.BuildConfig
import com.xiaot.jizhang.data.SettingsKeys
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import com.xiaot.jizhang.ui.components.NbDivider
import com.xiaot.jizhang.ui.theme.Nb
import com.xiaot.jizhang.ui.theme.NbShape
import com.xiaot.jizhang.util.Feedback
import com.xiaot.jizhang.util.Haptics
import com.xiaot.jizhang.util.MonthCycle
import com.xiaot.jizhang.util.SoundPlayer
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.util.ExportBuilder
import com.xiaot.jizhang.util.XlsxWriter
import com.xiaot.jizhang.di.Graph
import com.xiaot.jizhang.ui.components.NbCard
import com.xiaot.jizhang.ui.components.NbSegmented
import com.xiaot.jizhang.ui.components.NbSwitchRow
import com.xiaot.jizhang.ui.components.NbTopBar
import com.xiaot.jizhang.ui.theme.NbTheme
import com.xiaot.jizhang.ui.theme.ThemeMode
import com.xiaot.jizhang.ui.theme.ThemeState
import kotlinx.coroutines.launch

/**
 * 设置页 —— PRD 5.8 / 验收 I1-I5。
 *
 * 【注意】按 PRD 9.2：**没有**手势密码，**没有**导出备份 / 导入恢复。
 */
@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenCategories: () -> Unit,
    onOpenAiSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val repo = Graph.repository
    val scope = rememberCoroutineScope()
    val colors = NbTheme.colors

    var themeMode by remember { mutableStateOf(ThemeState.mode) }
    var sound by remember { mutableStateOf(true) }
    // 需求 18：按键震动（和音效分开的开关）
    var vibrate by remember { mutableStateOf(true) }
    /** 「试一下」之后显示的一句话结论 */
    var feedbackHint by remember { mutableStateOf<String?>(null) }
    var hideAmount by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }
    var showStartDayPicker by remember { mutableStateOf(false) }
    var monthStartDay by remember { mutableStateOf(MonthCycle.DEFAULT_START_DAY) }
    var clearStep by remember { mutableStateOf(0) }   // 0 没点；1 第一次确认；2 第二次确认
    var clearedToast by remember { mutableStateOf(false) }

    // ---- 需求 3：一键导出 Excel ----
    val context = LocalContext.current
    var exportFileName by remember { mutableStateOf("小T记账.xlsx") }
    var exportHint by remember { mutableStateOf<String?>(null) }
    var showClearChat by remember { mutableStateOf(false) }
    var chatClearHint by remember { mutableStateOf<String?>(null) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(XlsxWriter.MIME_TYPE)
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val result = buildExport(repo)
            val bytes = ExportBuilder.toXlsx(result)
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } != null
            }.getOrDefault(false)
            exportHint = if (ok) "已导出 ${result.dataCount} 条账目" else "导出失败，换个位置试试"
        }
    }

    LaunchedEffect(Unit) {
        // 预先算好建议文件名
        runCatching {
            val ledger = repo.currentLedger()
            val p = repo.currentPeriod()
            exportFileName = ExportBuilder.fileNameFor(
                ledger?.name ?: "账本",
                MonthCycle.label(p, repo.monthStartDay())
            )
        }
        themeMode = ThemeState.fromString(repo.getSetting(SettingsKeys.THEME_MODE))
        ThemeState.set(themeMode)
        sound = repo.getBoolSetting(SettingsKeys.SOUND_ENABLED, true)
        vibrate = repo.getBoolSetting(SettingsKeys.VIBRATE_ENABLED, true)
        SoundPlayer.enabled = sound
        Haptics.enabled = vibrate
        // 提前把系统服务拿到手，第一次按键才不会有延迟
        SoundPlayer.attach(context)
        Haptics.attach(context)
        SoundPlayer.warmUp()
        hideAmount = repo.getBoolSetting(SettingsKeys.HIDE_AMOUNT, false)
        monthStartDay = repo.monthStartDay()
    }

    // ---- 每月开始日选择（需求 6）----
    if (showStartDayPicker) {
        AlertDialog(
            onDismissRequest = { showStartDayPicker = false },
            title = { Text("每月从几号开始记账？", fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    Text(
                        "选 1 号就是自然月。选别的号数，账期会跨月，比如 5 号开始的 9 月账期是" +
                            " 9月5日 ~ 10月4日。",
                        color = colors.subText,
                        fontSize = 13.sp,
                        lineHeight = 20.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    (1..28).chunked(7).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
                            row.forEach { d ->
                                Box(
                                    Modifier
                                        .size(38.dp)
                                        .padding(2.dp)
                                        .clip(NbShape.button)
                                        .background(if (d == monthStartDay) colors.primaryContainer else colors.surfaceVariant)
                                        .border(Nb.BorderWidth, if (d == monthStartDay) colors.primary else colors.border, NbShape.button)
                                        .nbClickable {
                                            monthStartDay = d
                                            scope.launch { repo.setMonthStartDay(d) }
                                            showStartDayPicker = false
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        "$d",
                                        color = if (d == monthStartDay) colors.primary else colors.text,
                                        fontSize = 14.sp,
                                        fontWeight = if (d == monthStartDay) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "只能选到 28 号，因为 2 月没有 29~31 号。",
                        color = colors.subText,
                        fontSize = 12.sp
                    )
                }
            },
            confirmButton = {
                NbTextButton(onClick = { showStartDayPicker = false }) { Text("取消") }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        NbTopBar(title = "设置", onBack = onBack)

        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            // ==================== 外观 ====================
            SectionTitle("外观")
            NbCard(Modifier.fillMaxWidth()) {
                Column {
                    Text("主题", color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(8.dp))
                    NbSegmented(
                        options = listOf("浅色", "深色", "跟随系统"),
                        selectedIndex = themeMode.ordinal,
                        onSelect = { idx ->
                            val m = ThemeMode.values()[idx]
                            themeMode = m
                            ThemeState.set(m)
                            scope.launch {
                                repo.putSetting(SettingsKeys.THEME_MODE, ThemeState.toStringValue(m))
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // ==================== 记账 ====================
            SectionTitle("记账")
            NbCard(Modifier.fillMaxWidth()) {
                Column {
                    NbSwitchRow(
                        label = "记账音效",
                        checked = sound,
                        onCheckedChange = { on ->
                            sound = on
                            SoundPlayer.enabled = on
                            if (on) Feedback.key()
                            feedbackHint = null
                            scope.launch { repo.putSetting(SettingsKeys.SOUND_ENABLED, on.toString()) }
                        }
                    )
                    Text(
                        "手机开着静音或者振动的时候，有些手机的提示音会被系统掐掉。"
                            + "这一档走的是媒体音量，一般都能响。",
                        color = colors.subText,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )

                    NbDivider()

                    // 需求 18：按键震动
                    NbSwitchRow(
                        label = "按键震动",
                        checked = vibrate,
                        onCheckedChange = { on ->
                            vibrate = on
                            Haptics.enabled = on
                            if (on) Feedback.key()
                            feedbackHint = null
                            scope.launch {
                                repo.putSetting(SettingsKeys.VIBRATE_ENABLED, on.toString())
                            }
                        }
                    )
                    Text(
                        "静音的时候也能摸到「按到了」。和音效是两个独立开关，可以只留一个。",
                        color = colors.subText,
                        fontSize = 12.sp,
                        modifier = Modifier.padding(bottom = 4.dp)
                    )

                    // 试一下：把结果直接写在屏幕上，不用去猜
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "试一下",
                            color = colors.text,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(NbShape.button)
                                .nbClickable {
                                    val soundOk = Feedback.key()
                                    // 震动是异步的，这里只报"发出去没有"
                                    val vibOk = Haptics.available() && vibrate
                                    feedbackHint = buildFeedbackHint(soundOk, vibOk, sound, vibrate)
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                        Spacer(Modifier.weight(1f))
                        feedbackHint?.let {
                            Text(it, color = colors.subText, fontSize = 12.sp)
                        }
                    }

                    NbDivider()
                    // 需求 6：每月开始日
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .nbClickable { showStartDayPicker = true }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "每月开始日",
                                color = colors.text,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                if (monthStartDay == 1) "每月 1 号算起（自然月）"
                                else "每月 $monthStartDay 号算起到下月 ${monthStartDay - 1} 号",
                                color = colors.subText,
                                fontSize = 12.sp
                            )
                        }
                        Text(
                            "$monthStartDay 号 ›",
                            color = colors.text,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            // ==================== 隐私 ====================
            SectionTitle("隐私")
            NbCard(Modifier.fillMaxWidth()) {
                Column {
                    NbSwitchRow(
                        label = "隐藏金额",
                        checked = hideAmount,
                        onCheckedChange = { on ->
                            hideAmount = on
                            scope.launch { repo.putSetting(SettingsKeys.HIDE_AMOUNT, on.toString()) }
                        }
                    )
                    Text(
                        "打开后，明细页顶部的大数字会变成 ****，点一下才显示",
                        color = colors.subText,
                        fontSize = 12.sp
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // ==================== 分类 ====================
            SectionTitle("分类")
            NbCard(Modifier.fillMaxWidth(), onClick = onOpenCategories) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("分类管理", color = colors.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    Text("›", color = colors.subText, fontSize = 20.sp)
                }
            }
            Spacer(Modifier.height(8.dp))
            NbCard(Modifier.fillMaxWidth(), onClick = { showClearChat = true }) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("清空 AI 聊天记录", color = colors.text, fontSize = 16.sp)
                        Text(
                            "只删「AI对话」里的聊天、草稿卡片和发过的图片，账目不受影响",
                            color = colors.subText,
                            fontSize = 12.sp
                        )
                    }
                    Text("›", color = colors.subText, fontSize = 20.sp)
                }
            }
            chatClearHint?.let { text ->
                Spacer(Modifier.height(6.dp))
                Text(text, color = colors.subText, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
            }

            Spacer(Modifier.height(16.dp))

            // ==================== AI 记账（需求 19） ====================
            SectionTitle("AI 记账")
            NbCard(Modifier.fillMaxWidth(), onClick = onOpenAiSettings) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("AI 记账设置", color = colors.text, fontSize = 16.sp)
                        Text(
                            "服务商、模型与 API Key（可选功能，不填也能正常记账）",
                            color = colors.subText,
                            fontSize = 12.sp
                        )
                    }
                    Text("›", color = colors.subText, fontSize = 20.sp)
                }
            }

            Spacer(Modifier.height(16.dp))

            // ==================== 数据 ====================
            SectionTitle("数据")
            NbCard(Modifier.fillMaxWidth(), onClick = { exportLauncher.launch(exportFileName) }) {
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "导出 Excel",
                            color = colors.text,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f)
                        )
                        Text("›", color = colors.subText, fontSize = 20.sp)
                    }
                    Text(
                        "把当前账本、当前周期的账目导出成 .xlsx，可以用 Excel / WPS 直接打开",
                        color = colors.subText,
                        fontSize = 12.sp
                    )
                }
            }

            exportHint?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = colors.income, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }

            Spacer(Modifier.height(12.dp))

            NbCard(Modifier.fillMaxWidth(), onClick = { clearStep = 1 }) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "清空全部数据",
                        color = colors.danger,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f)
                    )
                    Text("›", color = colors.danger, fontSize = 20.sp)
                }
            }

            if (clearedToast) {
                Spacer(Modifier.height(8.dp))
                Text("已清空", color = colors.income, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }

            Spacer(Modifier.height(16.dp))

            // ==================== 其他 ====================
            SectionTitle("其他")
            NbCard(Modifier.fillMaxWidth(), onClick = { showAbout = true }) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("关于", color = colors.text, fontSize = 16.sp, modifier = Modifier.weight(1f))
                    Text("›", color = colors.subText, fontSize = 20.sp)
                }
            }

            Spacer(Modifier.height(20.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("版本 ${BuildConfig.VERSION_NAME}", color = colors.subText, fontSize = 12.sp)
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    // ---- 清空数据：两次确认（PRD 5.8）----
    if (clearStep == 1) {
        AlertDialog(
            onDismissRequest = { clearStep = 0 },
            title = { Text("清空全部数据？", fontWeight = FontWeight.SemiBold) },
            text = { Text("账目、分类、预算、备注历史、照片和 AI 聊天记录都会被删掉，而且**没法恢复**。") },
            confirmButton = {
                NbTextButton(onClick = { clearStep = 2 }) {
                    Text("继续", color = colors.danger)
                }
            },
            dismissButton = { NbTextButton(onClick = { clearStep = 0 }) { Text("算了") } }
        )
    }
    if (clearStep == 2) {
        AlertDialog(
            onDismissRequest = { clearStep = 0 },
            title = { Text("真的确定吗？", fontWeight = FontWeight.SemiBold) },
            text = { Text("这是最后一次确认。点「彻底清空」之后数据就永远没了。") },
            confirmButton = {
                NbTextButton(onClick = {
                    clearStep = 0
                    scope.launch {
                        // v1.4.5：待删除队列和 AI 对话也是 App 级状态，清空全部数据时要一起复位，
                        // 否则清空后还可能冒出旧的「已删除 / 撤销」条或指向已删账目的 AI 草稿卡片。
                        Graph.pendingDeletes.discardPending()
                        repo.clearAll()
                        Graph.aiController.resetAfterClearAll()
                        clearedToast = true
                    }
                }) { Text("彻底清空", color = colors.danger) }
            },
            dismissButton = { NbTextButton(onClick = { clearStep = 0 }) { Text("取消") } }
        )
    }

    // ---- 关于 ----
    if (showClearChat) {
        AlertDialog(
            onDismissRequest = { showClearChat = false },
            title = { Text("清空 AI 聊天记录？", fontWeight = FontWeight.SemiBold) },
            text = { Text("只会删掉「AI对话」里的聊天内容、草稿卡片和发过的图片；已经记到账本里的账目不会动。") },
            confirmButton = {
                NbTextButton(onClick = {
                    showClearChat = false
                    Graph.aiController.clear()
                    chatClearHint = "聊天记录已清空"
                }) { Text("清空", color = colors.danger) }
            },
            dismissButton = { NbTextButton(onClick = { showClearChat = false }) { Text("取消") } }
        )
    }

    // ---- 关于 ----
    if (showAbout) {
        AlertDialog(
            onDismissRequest = { showAbout = false },
            title = { Text("关于 小T记账", fontWeight = FontWeight.SemiBold) },
            text = {
                Column {
                    Text("版本 ${BuildConfig.VERSION_NAME}", color = colors.text, fontSize = 14.sp)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "数据全部保存在本机，不上传任何东西，也不需要联网。",
                        color = colors.subText,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "提醒：卸载 App 或换手机，数据会一起没掉。",
                        color = colors.danger,
                        fontSize = 13.sp
                    )
                }
            },
            confirmButton = { NbTextButton(onClick = { showAbout = false }) { Text("知道了") } }
        )
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        color = NbTheme.colors.subText,
        fontSize = 13.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
    )
}

/**
 * 收集当前账本、当前周期的账目，组装成导出表格（需求 3）。
 */
private suspend fun buildExport(repo: com.xiaot.jizhang.data.Repository): ExportBuilder.ExportResult {
    val ledger = repo.currentLedger()
    val startDay = repo.monthStartDay()
    val period = repo.currentPeriod()
    val list = repo.periodList(period)
    val cats = (repo.categories(TxType.EXPENSE) + repo.categories(TxType.INCOME)).associateBy { it.id }
    return ExportBuilder.build(
        transactions = list,
        categories = cats,
        ledgerName = ledger?.name ?: "账本",
        periodLabel = MonthCycle.label(period, startDay)
    )
}

/**
 * 「试一下」之后显示哪句话（需求 18）。
 *
 * 做成纯函数是为了能测：用户点完按钮到底看到什么提示，
 * 不应该只能靠人去真机上肉眼瞧。
 *
 * @param soundOk 这次声音有没有真的发出去
 * @param vibrateOk 这次震动有没有真的发出去
 * @param soundOn 音效开关是不是开着
 * @param vibrateOn 震动开关是不是开着
 */
internal fun buildFeedbackHint(
    soundOk: Boolean,
    vibrateOk: Boolean,
    soundOn: Boolean,
    vibrateOn: Boolean
): String = when {
    !soundOn && !vibrateOn -> "两个开关都关着，当然没反应"
    soundOk && vibrateOk -> "都发出去了，正常"
    soundOk && !vibrateOn -> "声音正常；震动开关关着"
    !soundOn && vibrateOk -> "震动正常；音效开关关着"
    !soundOn -> "音效开关关着"
    else -> {
        // 声音开了却没发出去 —— 这时候最可能的原因就是媒体音量为 0
        val vol = SoundPlayer.mediaVolume()
        when {
            vol == 0 -> "媒体音量是 0，把音量调上来就有了"
            vol > 0 -> "声音没能发出去，重启一下手机试试"
            else -> "声音没能发出去（音量读不到），重启一下手机试试"
        }
    }
}

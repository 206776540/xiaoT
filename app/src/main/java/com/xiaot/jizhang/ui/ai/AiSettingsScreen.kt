package com.xiaot.jizhang.ui.ai

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xiaot.jizhang.ai.AiConfig
import com.xiaot.jizhang.ai.AiProvider
import com.xiaot.jizhang.ai.AiSettingsStore
import com.xiaot.jizhang.di.Graph
import com.xiaot.jizhang.ui.components.NbSurface
import com.xiaot.jizhang.ui.components.NbTopBar
import com.xiaot.jizhang.ui.components.nbClickable
import com.xiaot.jizhang.ui.theme.Nb
import com.xiaot.jizhang.ui.theme.NbShape
import com.xiaot.jizhang.ui.theme.NbTheme
import kotlinx.coroutines.launch

/**
 * 需求 19 ·「AI 记账设置」：选服务商、填接口地址 / 模型名 / API Key，测试连接、保存。
 *
 * - 入口一：明细页「AI对话」层的错误气泡 →「去设置」
 * - 入口二：我的 → 设置 → AI 记账
 * - API Key 只存在本机数据库的设置表里，不上传任何第三方、不写日志。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AiSettingsScreen(onBack: () -> Unit, modifier: Modifier = Modifier) {
    val colors = NbTheme.colors
    val scope = rememberCoroutineScope()
    var form by remember { mutableStateOf(AiConfig()) }
    var loaded by remember { mutableStateOf(false) }
    var showKey by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    var statusOk by remember { mutableStateOf(true) }
    var testing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        form = runCatching { AiSettingsStore(Graph.repository).load() }.getOrDefault(AiConfig())
        loaded = true
    }

    // 手动改了预设的地址或模型 → 当作「自定义」，避免给别的平台发它不认识的参数
    fun edited(newBase: String = form.baseUrl, newModel: String = form.model): AiConfig {
        val p = form.provider
        val changed = p != AiProvider.CUSTOM && (newBase.trim().trimEnd('/') != p.baseUrl || newModel.trim() != p.model)
        return form.copy(
            providerId = if (changed) AiProvider.CUSTOM.id else form.providerId,
            baseUrl = newBase,
            model = newModel
        )
    }

    val save: () -> Unit = {
        if (!saving) {
            saving = true
            status = null
            scope.launch {
                val result = runCatching { AiSettingsStore(Graph.repository).save(form) }
                saving = false
                if (result.isSuccess) {
                    form = form.normalized()
                    statusOk = true
                    status = if (form.apiKey.isBlank()) "已保存。还没填 API Key，暂时不能对话" else "已保存"
                } else {
                    statusOk = false
                    status = result.exceptionOrNull()?.message ?: "没保存上，请检查一下填写的内容"
                }
            }
        }
    }

    val test: () -> Unit = {
        if (!testing) {
            testing = true
            statusOk = true
            status = "正在测试连接…"
            scope.launch {
                val err = Graph.aiController.testConnection(form)
                testing = false
                if (err == null) {
                    statusOk = true
                    status = "连接成功！模型有回应，可以回「AI对话」说一句试试"
                } else {
                    statusOk = false
                    status = err
                }
            }
        }
    }

    Column(modifier.fillMaxSize().background(colors.bg)) {
        NbTopBar(title = "AI 记账设置", onBack = onBack)
        if (!loaded) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("正在读取…", color = colors.subText, fontSize = 14.sp)
            }
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                Hint("AI 负责把你说的「昨天打车 32 块」或发来的一张账单图片拆成账目草稿；记不记账始终由你点「确认记账」决定。")

                Spacer(Modifier.height(14.dp))
                SectionLabel("选择服务商（点一下自动填好地址和模型名）")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AiProvider.entries.forEach { p ->
                        val selected = form.providerId == p.id
                        Box(
                            Modifier
                                .clip(NbShape.pill)
                                .background(if (selected) colors.primaryContainer else colors.surfaceVariant)
                                .border(Nb.BorderWidth, if (selected) colors.primary else colors.border, NbShape.pill)
                                .nbClickable {
                                    if (!testing && !saving) {
                                        form = form.selecting(p)
                                        status = null
                                    }
                                }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(p.label, color = if (selected) colors.primary else colors.text, fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Hint(providerTip(form.provider))

                Spacer(Modifier.height(14.dp))
                SectionLabel("接口地址（Base URL）")
                InputBox(
                    value = form.baseUrl,
                    placeholder = form.provider.baseUrl.ifBlank { "https://你的服务地址/v1" },
                    keyboardType = KeyboardType.Uri,
                    onValue = { form = edited(newBase = it); status = null }
                )

                Spacer(Modifier.height(12.dp))
                SectionLabel("模型名")
                InputBox(
                    value = form.model,
                    placeholder = form.provider.model.ifBlank { "比如 deepseek-flash" },
                    keyboardType = KeyboardType.Ascii,
                    onValue = { form = edited(newModel = it); status = null }
                )

                Spacer(Modifier.height(12.dp))
                SectionLabel("API Key")
                Box(
                    Modifier.fillMaxWidth().height(48.dp).clip(NbShape.button).background(colors.card)
                        .border(Nb.BorderWidth, colors.border, NbShape.button).padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                            if (form.apiKey.isEmpty()) {
                                Text("粘贴你在这个平台的 API Key", color = colors.subText, fontSize = 14.sp)
                            }
                            BasicTextField(
                                value = form.apiKey,
                                onValueChange = { raw -> form = form.copy(apiKey = raw.trim().take(300)); status = null },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true,
                                textStyle = TextStyle(color = colors.text, fontSize = 15.sp),
                                cursorBrush = SolidColor(colors.text),
                                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password)
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (showKey) "隐藏" else "显示",
                            color = colors.primary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.clip(NbShape.pill).background(colors.primaryContainer)
                                .border(Nb.BorderWidth, colors.border, NbShape.pill)
                                .nbClickable { showKey = !showKey }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Hint("Key 只保存在这台手机上，界面里遮住显示，不会发给除你选的 AI 平台以外的任何地方。")

                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    NbSurface(
                        modifier = Modifier.weight(1f),
                        shape = NbShape.button,
                        background = colors.card,
                        enabled = !testing && !saving,
                        onClick = if (!testing && !saving) test else null
                    ) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
                            Text(if (testing) "测试中…" else "测试连接", color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    NbSurface(
                        modifier = Modifier.weight(1f),
                        shape = NbShape.button,
                        background = colors.primary,
                        enabled = !testing && !saving,
                        onClick = if (!testing && !saving) save else null
                    ) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 13.dp), contentAlignment = Alignment.Center) {
                            Text(if (saving) "保存中…" else "保存", color = colors.onPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                status?.let { text ->
                    Spacer(Modifier.height(12.dp))
                    Box(
                        Modifier.fillMaxWidth().clip(NbShape.card)
                            .background(if (statusOk) colors.incomeContainer else colors.dangerContainer)
                            .border(Nb.BorderWidth, colors.border, NbShape.card)
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Text(text, color = if (statusOk) colors.onIncomeContainer else colors.danger, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    }
                }

                Spacer(Modifier.height(20.dp))
                SectionLabel("它是怎么工作的")
                Hint("1. 你在「AI对话」里说话、打字或发图；文字和图片会随消息一起发给你选的服务商。")
                Spacer(Modifier.height(4.dp))
                Hint("2. AI 只回一段拆好的账目（金额、分类、备注、日期），App 把它画成草稿卡片。聊天里的图片只保存在这台手机上；AI 认作美食照或人文风景照的，入账时照片会一起存进「记录」。")
                Spacer(Modifier.height(4.dp))
                Hint("3. 你确认后才写进本机账本；说错了、识别错了都可以先改或删。")
                Spacer(Modifier.height(4.dp))
                Hint("4. 没有网络、Key 失效或额度用完时，只有 AI 这一块不能用；手动记账、预算、图表都不受影响。")
                Spacer(Modifier.height(4.dp))
                Hint("5. 发图片需要你选的模型会「看图」：DeepSeek 官方 deepseek-flash 支持；其它平台或免费档如果不支持图片，发图时 AI 会报错，改成只发文字即可，不影响记账。")
                Spacer(Modifier.height(4.dp))
                Hint("6. 图片入账怎么存，看 AI 识别出的内容类型：美食照、人文风景照 → 入账时存进「记录」（和手动记账的照片同一处，可点开看大图）；支付账单 → 只识别内容记账，不保存截图；其他图片或拿不准 → 同样只识别记账、不存图。")
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

private fun providerTip(p: AiProvider): String = when (p) {
    AiProvider.DEEPSEEK -> "DeepSeek 官方：在 platform.deepseek.com 申请 API Key，按用量付费（很便宜）；模型名默认 deepseek-flash，支持文字＋图片一起识别。"
    AiProvider.ZHIPU -> "智谱开放平台：open.bigmodel.cn 注册后可以免费申请 GLM-4.7-Flash 的 API Key。是否支持看图以平台说明为准，不支持时请只发文字。"
    AiProvider.ORCAROUTER -> "OrcaRouter 的 DeepSeek 免费档：orcarouter.ai 注册后申请 Key（免费档有次数限制，且国内网络可能需要代理）。图片识别是否可用取决于该免费档的模型，不支持时请只发文字。"
    AiProvider.CUSTOM -> "任何兼容 OpenAI /chat/completions 的地址都行（要 https）。图片按通用 image_url 格式发送，还需所选模型本身支持看图；不支持时请只发文字。"
}

@Composable
private fun SectionLabel(text: String) {
    val colors = NbTheme.colors
    Text(text, color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 6.dp))
}

@Composable
private fun Hint(text: String) {
    val colors = NbTheme.colors
    Text(text, color = colors.subText, fontSize = 13.sp, lineHeight = 20.sp)
}

@Composable
private fun InputBox(value: String, placeholder: String, keyboardType: KeyboardType, onValue: (String) -> Unit) {
    val colors = NbTheme.colors
    Box(
        Modifier.fillMaxWidth().height(48.dp).clip(NbShape.button).background(colors.card)
            .border(Nb.BorderWidth, colors.border, NbShape.button).padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        if (value.isEmpty()) {
            Text(placeholder, color = colors.subText, fontSize = 14.sp, maxLines = 1)
        }
        BasicTextField(
            value = value,
            onValueChange = { onValue(it.take(200)) },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            textStyle = TextStyle(color = colors.text, fontSize = 15.sp),
            cursorBrush = SolidColor(colors.text),
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType)
        )
    }
}

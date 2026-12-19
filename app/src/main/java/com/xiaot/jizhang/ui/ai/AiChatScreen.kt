package com.xiaot.jizhang.ui.ai

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.xiaot.jizhang.R
import com.xiaot.jizhang.ai.AiBatch
import com.xiaot.jizhang.ai.AiChatMessage
import com.xiaot.jizhang.ai.AiChatRole
import com.xiaot.jizhang.ai.ChatImageStore
import com.xiaot.jizhang.ai.DraftEdit
import com.xiaot.jizhang.ai.DraftFactory
import com.xiaot.jizhang.ai.DraftItem
import com.xiaot.jizhang.ai.DraftStatus
import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.di.Graph
import com.xiaot.jizhang.ui.components.NbCard
import com.xiaot.jizhang.ui.components.NbSegmented
import com.xiaot.jizhang.ui.components.NbSurface
import com.xiaot.jizhang.ui.components.NbSwitch
import com.xiaot.jizhang.ui.components.NbTextButton
import com.xiaot.jizhang.ui.components.nbClickable
import com.xiaot.jizhang.ui.theme.Nb
import com.xiaot.jizhang.ui.theme.NbShape
import com.xiaot.jizhang.ui.theme.NbTheme
import com.xiaot.jizhang.util.PhotoResultPolicy
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate

/**
 * 需求 19 ·「AI对话」层：说一句话（或打一句话）→ AI 拆成几笔草稿 → 用户看一眼、改一改 → 确认才入账。
 *
 * 所有对话状态都在 Graph.aiController 里（不写数据库；v1.4.2 起聊天记录存到本机文件，杀掉 App 再打开也还在）。
 * 这里只负责把状态画出来、把点击转给控制器。
 *
 * v1.4.2 输入区：
 * - 去掉语音按钮右侧的「发送」：语音识别完的文字直接作为一条消息发给 AI
 * - 输入框左侧新增「＋」：可以拍一张或从相册选一张图，图片和输入框里的文字一起发给 AI
 * - 输入框右侧平时只有麦克风；选了图片后多一个「发送」，麦克风仍在最右边（可以边带图边说话）
 */
@Composable
fun AiChatScreen(
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val controller = Graph.aiController
    val state by controller.state.collectAsState()
    val colors = NbTheme.colors
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val listState = rememberLazyListState()

    val chatImages = remember { Graph.chatImages }
    val saver = remember(context, chatImages) { ChatImageSaver(context, chatImages) }

    var input by remember { mutableStateOf("") }

    // v1.4.2：待发送的图片（ChatImageStore 里的文件名）；null = 还没选图
    var pendingImage by rememberSaveable { mutableStateOf<String?>(null) }

    // 输入区状态行上的一句提示（选图失败 / 「AI 还在回复，先放进输入框」等）
    var notice by remember { mutableStateOf<String?>(null) }
    var showImageMenu by remember { mutableStateOf(false) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }

    // 「修改这一笔」弹窗
    var editing by remember { mutableStateOf<DraftItem?>(null) }
    var expenseCats by remember { mutableStateOf<List<CategoryEntity>>(emptyList()) }
    var incomeCats by remember { mutableStateOf<List<CategoryEntity>>(emptyList()) }
    var catsReady by remember { mutableStateOf(false) }

    /** 换一张待发送的图片（旧的那张删掉，免得越攒越多） */
    fun replacePendingImage(name: String?) {
        val old = pendingImage
        if (old != null && old != name) chatImages.delete(old)
        pendingImage = name
    }

    // v1.4.2：语音识别结果不再填回输入框等用户点发送，而是直接作为一条消息发给 AI。
    // （AI 正在回上一条时先放回输入框，等它回完由用户发，不打断也不丢字。）
    val voice = rememberVoiceInput { spoken ->
        when (val act = AiChatInput.afterVoice(spoken, controller.state.value.thinking)) {
            is VoiceAction.Send -> {
                val img = pendingImage
                input = ""
                pendingImage = null
                editing = null
                notice = null
                controller.send(act.text, img)
            }
            is VoiceAction.KeepInInput -> {
                input = act.text
                notice = AiChatText.VOICE_BUSY_KEPT
            }
            VoiceAction.Ignore -> Unit
        }
    }

    // ---- 从相册选图 ----
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val name = saver.saveFromUri(uri)
        if (name != null) {
            replacePendingImage(name)
            notice = null
        } else {
            notice = AiChatText.MSG_IMAGE_READ_FAILED
        }
    }

    // ---- 拍照 ----
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { _ ->
        val file = pendingCameraFile
        pendingCameraFile = null
        if (file == null) return@rememberLauncherForActivityResult
        try {
            val exists = file.exists()
            // 和记账页拍照一样：不能只看 resultCode，要看文件真的写进去了没有
            val captured = PhotoResultPolicy.cameraCaptured(
                fileExists = exists,
                fileBytes = if (exists) file.length() else 0L
            )
            if (captured) {
                val name = saver.saveFromFile(file)
                if (name != null) {
                    replacePendingImage(name)
                    notice = null
                } else {
                    notice = AiChatText.MSG_IMAGE_READ_FAILED
                }
            } else {
                notice = AiChatText.MSG_PHOTO_FAILED
            }
        } finally {
            runCatching { file.delete() }
        }
    }

    val launchCamera: () -> Unit = {
        try {
            val dir = File(context.cacheDir, "ai_camera")
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, "shot_${System.currentTimeMillis()}.jpg")
            // 先占一个 0 字节空文件：有的相机要求目标已存在（0 字节不会被当成拍到了）
            if (!file.exists()) file.createNewFile()
            val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
            pendingCameraFile = file
            cameraLauncher.launch(uri)
        } catch (e: Exception) {
            notice = AiChatText.MSG_PHOTO_FAILED
        }
    }

    LaunchedEffect(editing?.id) {
        val repo = Graph.repository
        if (editing != null) {
            expenseCats = repo.categories(TxType.EXPENSE)
            incomeCats = repo.categories(TxType.INCOME)
            catsReady = true
        }
    }

    // 新消息来了 / 开始思考或思考完 → 滚到底
    val itemCount = state.messages.size + if (state.thinking) 1 else 0
    // 注意键要用「消息数 + 是否思考中」：回复到达时消息数 +1、思考气泡 -1，
    // 两相抵消总数不变，只按总数当键会漏掉「AI 回复刚到」这一刻，卡片就停在屏幕外面。
    LaunchedEffect(state.messages.size, state.thinking) {
        if (itemCount > 0) {
            listState.animateScrollToItem(itemCount - 1)
            // 一次说好几笔时，AI 卡片可能比屏幕还高：第一句只把卡片顶端滚进视野，
            // 「确认记账」按钮还在下面。所以继续往下滚，直到滚不动为止（最多 30 次，防呆）。
            var turns = 0
            while (listState.canScrollForward && turns < 30) {
                listState.animateScrollBy(2_000f)
                turns++
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // v1.4.3：麦克风是「按住说」——系统权限弹窗出现时手指早就抬起了（抬起 = 不录音），
        // 所以允许后不自动开始识别，只提示「现在可以按住说了」；拒绝了仍给原来的中文提示。
        if (granted) {
            notice = AiChatText.MSG_MIC_READY
        } else {
            voice.onPermissionDenied()
        }
    }

    val hasMicPermission: () -> Boolean = {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        granted
    }

    // v1.4.3：按住麦克风开始识别，松开结束识别（识别出的文字仍由 voice 回调直接发给 AI）
    val onMicPress: () -> Unit = {
        if (hasMicPermission()) {
            notice = null
            voice.press()
        } else {
            // 第一次用：按住时先弹窗要权限；弹窗期间不录音，等用户允许后再重新按住说
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    val onMicRelease: () -> Unit = { voice.release() }

    // v1.4.2：发消息只有这一个入口——输入框里的文字 + 待发送的图片（可能只有其中之一）
    val sendNow: (String?) -> Unit = { explicit ->
        val text = (explicit ?: input).trim()
        val img = pendingImage
        if (AiChatInput.canSend(text, state.thinking, img != null)) {
            if (voice.active) voice.release()
            input = ""
            pendingImage = null
            editing = null
            notice = null
            controller.send(text, img)
        }
    }

    Column(modifier.fillMaxSize().background(colors.bg).imePadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            if (state.messages.isEmpty() && !state.thinking) {
                EmptyGreeting(Modifier.align(Alignment.Center))
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(state.messages, key = { it.id }) { msg ->
                        when (msg.role) {
                            AiChatRole.USER -> UserBubble(msg.text, msg.imageName, chatImages)
                            AiChatRole.AI -> AiBubble(
                                msg = msg,
                                batch = msg.batchId?.let { state.batches[it] },
                                confirming = msg.batchId != null && state.confirmingBatchId == msg.batchId,
                                actionsEnabled = !state.thinking && state.confirmingBatchId == null,
                                onConfirm = { msg.batchId?.let { controller.confirm(it) } },
                                onEdit = { editing = it },
                                onDelete = { controller.deleteItem(it) },
                                onUndo = { controller.undo(it) }
                            )
                            AiChatRole.ERROR -> ErrorBubble(
                                msg = msg,
                                onRetry = { controller.retry() },
                                onOpenSettings = onOpenSettings
                            )
                        }
                    }
                    if (state.thinking) {
                        item(key = "thinking") { ThinkingBubble() }
                    }
                }
            }
        }

        // ==================== 底部：自动记账开关 + 输入栏 ====================
        Box(Modifier.fillMaxWidth().height(Nb.BorderWidth).background(colors.border))
        Column(Modifier.fillMaxWidth().background(colors.card).padding(horizontal = 12.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NbSwitch(checked = state.autoRecord, onCheckedChange = { controller.setAuto(it) })
                Spacer(Modifier.size(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("自动记账", color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text(
                        if (state.autoRecord) "已开启：信息完整的账会直接记上；信息不全的仍要你确认"
                        else "已关闭：先说一句，看草稿，确认后才记账",
                        color = colors.subText,
                        fontSize = 11.sp
                    )
                }
            }
            // 状态行：语音状态优先；没有语音状态时显示输入区提示（选图失败、「AI 还在回复」等）
            val voiceBusy = voice.preparing || voice.listening
            val voiceStatus: String? = when {
                voice.preparing -> AiChatText.VOICE_PREPARING
                voice.listening -> AiChatText.VOICE_LISTENING + voice.partial
                voice.hint != null -> voice.hint.orEmpty()
                else -> null
            }
            val showingError = voiceStatus != null && !voiceBusy
            val statusLine = voiceStatus ?: notice
            if (statusLine != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = statusLine,
                    color = if (showingError) colors.danger else colors.subText,
                    fontSize = 12.sp,
                    fontWeight = if (showingError) FontWeight.Bold else FontWeight.Normal
                )
            }

            // 待发送的图片：缩略图 + 一句提示 + 「去掉」
            val pending = pendingImage
            val pendingFile = if (pending != null) chatImages.fileOf(pending) else null
            if (pending != null) {
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(NbShape.cell)
                            .background(colors.bg)
                            .border(Nb.BorderWidth, colors.border, NbShape.cell),
                        contentAlignment = Alignment.Center
                    ) {
                        if (pendingFile != null && pendingFile.exists()) {
                            AsyncImage(
                                model = pendingFile,
                                contentDescription = "待发送的图片",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Text(AiChatText.IMAGE_MISSING, color = colors.subText, fontSize = 11.sp)
                        }
                    }
                    Spacer(Modifier.size(8.dp))
                    Text(
                        AiChatText.IMAGE_PENDING_HINT,
                        color = colors.subText,
                        fontSize = 12.sp,
                        modifier = Modifier.weight(1f)
                    )
                    NbTextButton(onClick = { replacePendingImage(null) }) {
                        Text("去掉", color = colors.danger, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                // 左：添加图片（相册 / 拍照）
                NbSurface(
                    shape = NbShape.button,
                    background = colors.card,
                    shadowOffset = Nb.ShadowOffsetLight,
                    enabled = !state.thinking,
                    onClick = if (state.thinking) null else ({ showImageMenu = true })
                ) {
                    Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
                        Text(
                            "＋",
                            color = if (state.thinking) colors.subText else colors.text,
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Spacer(Modifier.size(6.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 46.dp)
                        .clip(NbShape.button)
                        .background(colors.bg)
                        .border(Nb.BorderWidth, colors.border, NbShape.button)
                        .padding(horizontal = 12.dp, vertical = 11.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (input.isEmpty()) {
                        Text(
                            if (pending != null) AiChatText.INPUT_PLACEHOLDER_IMAGE else AiChatText.INPUT_PLACEHOLDER,
                            color = colors.subText,
                            fontSize = 14.sp
                        )
                    }
                    BasicTextField(
                        value = input,
                        onValueChange = { input = it.take(300) },
                        modifier = Modifier.fillMaxWidth(),
                        textStyle = TextStyle(color = colors.text, fontSize = 15.sp),
                        cursorBrush = SolidColor(colors.text),
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { sendNow(null) })
                    )
                }
                Spacer(Modifier.size(6.dp))
                val slot = AiChatInput.rightSlot(pending != null)
                // 带图待发：「发送」出现在麦克风左边；平时这里没有按钮（纯文字靠键盘上的发送键）
                if (slot == RightSlot.SEND_IMAGE) {
                    val canSend = AiChatInput.canSend(input, state.thinking, hasImage = true)
                    NbSurface(
                        shape = NbShape.button,
                        background = if (canSend) colors.primary else colors.primary.copy(alpha = 0.4f),
                        shadowOffset = Nb.ShadowOffsetLight,
                        enabled = canSend,
                        onClick = if (canSend) ({ sendNow(null) }) else null
                    ) {
                        Box(Modifier.height(46.dp).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
                            Text(
                                "发送",
                                color = if (canSend) colors.text else colors.subText,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }
                    }
                    Spacer(Modifier.size(6.dp))
                }
                // 最右：麦克风（v1.4.3 按住说话、松开识别）。按住时按钮变红，松开恢复。
                HoldMicButton(holding = voice.active, onPress = onMicPress, onRelease = onMicRelease)
            }
        }
    }

    val currentEditing = editing
    if (currentEditing != null && catsReady) {
        DraftEditDialog(
            item = currentEditing,
            today = LocalDate.now(),
            expense = expenseCats,
            income = incomeCats,
            onDismiss = { editing = null },
            onSave = { edit -> controller.editItem(currentEditing.id, edit) }
        )
    }

    // 「添加图片」来源选择：拍照 / 从相册选
    if (showImageMenu) {
        AlertDialog(
            onDismissRequest = { showImageMenu = false },
            containerColor = colors.card,
            title = { Text("添加图片", color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold) },
            text = {
                Column {
                    Text(
                        "图片会和输入框里的文字一起发给 AI，AI 只会先给草稿，确认后才入账。\n\n" +
                            "AI 认出是美食照或人文风景照：入账时照片会一起存进「记录」。\n" +
                            "AI 认出是支付账单：只识别内容记账，账单截图不存进「记录」。\n" +
                            "其他图片或拿不准：同样只识别记账，不存图。",
                        color = colors.subText,
                        fontSize = 13.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    NbSurface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = NbShape.button,
                        background = colors.primary,
                        shadowOffset = Nb.ShadowOffsetLight,
                        onClick = {
                            showImageMenu = false
                            launchCamera()
                        }
                    ) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                            Text("📷 拍照", color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    NbSurface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = NbShape.button,
                        background = colors.card,
                        shadowOffset = Nb.ShadowOffsetLight,
                        onClick = {
                            showImageMenu = false
                            galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }
                    ) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                            Text("🖼 从相册选择", color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            confirmButton = {
                NbTextButton(onClick = { showImageMenu = false }) {
                    Text("取消", color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

/**
 * v1.4.3 ·「按住说话」的麦克风按钮。
 *
 * 为什么不用 NbSurface(onClick = ...)：那是「点一下」的语义，做不了「按住时一直录、松手立刻停」。
 * 这里沿用新粗野风外观（粗边框 + 硬阴影 + 按住时整体右下移、阴影归零，120ms 线性），
 * 用 detectTapGestures(onPress) 拿到「按下」和「松手」两个时刻：
 * - onPress 一触发就调 [onPress] 开始识别；
 * - tryAwaitRelease() 无论正常松手还是手势被系统取消都会返回，随后调 [onRelease] 结束（取消也停，不会一直录）。
 * 回调通过 rememberUpdatedState 取最新值，避免重组后还调到旧的 lambda。
 *
 * @param holding 正在准备模型或正在听（按钮显示按下的样子、底色变红）
 */
@Composable
private fun HoldMicButton(
    holding: Boolean,
    onPress: () -> Unit,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = NbTheme.colors
    val shadowOffset = Nb.ShadowOffsetLight
    val currentOnPress by rememberUpdatedState(onPress)
    val currentOnRelease by rememberUpdatedState(onRelease)
    val spec = tween<Dp>(durationMillis = 120, easing = LinearEasing)
    val shift by animateDpAsState(if (holding) shadowOffset else 0.dp, spec, label = "nbMicShift")
    val shadow by animateDpAsState(if (holding) 0.dp else shadowOffset, spec, label = "nbMicShadow")
    Box(modifier.padding(end = shadowOffset, bottom = shadowOffset)) {
        // 硬阴影层
        Box(
            Modifier
                .matchParentSize()
                .offset(x = shadow, y = shadow)
                .clip(NbShape.button)
                .background(colors.shadow)
        )
        // 主体：按住时底色变红，手指离开才算松开
        Box(
            modifier = Modifier
                .offset(x = shift, y = shift)
                .clip(NbShape.button)
                .background(if (holding) colors.danger else colors.card)
                .border(Nb.BorderWidth, colors.border, NbShape.button)
                .pointerInput(Unit) {
                    detectTapGestures(onPress = {
                        currentOnPress()
                        tryAwaitRelease()
                        currentOnRelease()
                    })
                }
        ) {
            Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
                Text("🎤", fontSize = 20.sp)
            }
        }
    }
}

// ==================== 空状态：招呼语 + 例子 ====================

@Composable
private fun EmptyGreeting(modifier: Modifier = Modifier) {
    val colors = NbTheme.colors
    Column(modifier.padding(horizontal = 28.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        AiAvatar(size = 76.dp, shape = NbShape.card, borderWidth = Nb.BorderWidth)
        Spacer(Modifier.height(16.dp))
        Text(AiChatText.GREETING_TITLE, color = colors.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.height(8.dp))
        NbCard(shape = NbShape.card, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
            Text(AiChatText.GREETING_SUBTITLE, color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(12.dp))
        Text(AiChatText.GREETING_EXAMPLE, color = colors.subText, fontSize = 13.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(10.dp))
        Text(AiChatText.GREETING_IMAGE_TIP, color = colors.subText, fontSize = 12.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text("AI 只帮你拆账、不会直接写进账本；\n确认无误点「确认记账」才会入账。", color = colors.subText, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

// ==================== 气泡 ====================

/**
 * v1.4.4：AI 的头像换成用户提供的插画（res/drawable/ai_avatar.png）。
 * 外面仍是新粗野风的粗边框 + 圆角框；里面用 ContentScale.Crop 把正方形图片铺满。
 * 招呼语图标（76dp，大卡片形状）和气泡头像（32dp，10dp 圆角）共用这一个头像，换图只改这一处。
 */
@Composable
private fun AiAvatar(
    size: Dp,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(10.dp),
    borderWidth: Dp = 2.dp
) {
    val colors = NbTheme.colors
    Box(
        modifier = modifier
            .size(size)
            .clip(shape)
            .background(Color.White)
            .border(borderWidth, colors.border, shape),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(R.drawable.ai_avatar),
            contentDescription = AiChatText.AI_AVATAR_DESC,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize()
        )
    }
}

/**
 * 纯 emoji 的小头像：目前只有「出错」气泡的 ⚠️ 还在用。
 * AI 的对话气泡、思考中气泡和空状态大图标已经改为 [AiAvatar]。
 */
@Composable
private fun BubbleAvatar(emoji: String, modifier: Modifier = Modifier) {
    val colors = NbTheme.colors
    Box(
        modifier.size(32.dp).clip(RoundedCornerShape(10.dp)).background(colors.primary).border(2.dp, colors.border, RoundedCornerShape(10.dp)),
        contentAlignment = Alignment.Center
    ) { Text(emoji, fontSize = 16.sp) }
}

@Composable
private fun UserBubble(text: String, imageName: String? = null, chatImages: ChatImageStore? = null) {
    val colors = NbTheme.colors
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
        Column(
            Modifier
                .widthIn(max = 290.dp)
                .clip(NbShape.card)
                .background(colors.primary)
                .border(Nb.BorderWidth, colors.border, NbShape.card)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            val file = chatImages?.fileOf(imageName)
            if (imageName != null) {
                if (file != null && file.exists()) {
                    AsyncImage(
                        model = file,
                        contentDescription = "我发的图片",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 180.dp, min = 60.dp)
                            .clip(NbShape.cell)
                            .border(2.dp, colors.border, NbShape.cell)
                    )
                } else {
                    Text(AiChatText.IMAGE_MISSING, color = colors.subText, fontSize = 12.sp)
                }
            }
            if (text.isNotBlank()) {
                if (imageName != null) Spacer(Modifier.height(6.dp))
                Text(text, color = colors.text, fontSize = 15.sp)
            }
        }
    }
}

@Composable
private fun AiBubble(
    msg: AiChatMessage,
    batch: AiBatch?,
    confirming: Boolean,
    actionsEnabled: Boolean,
    onConfirm: () -> Unit,
    onEdit: (DraftItem) -> Unit,
    onDelete: (Long) -> Unit,
    onUndo: (Long) -> Unit
) {
    val colors = NbTheme.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        AiAvatar(size = 32.dp)
        Spacer(Modifier.size(8.dp))
        NbCard(Modifier.weight(1f), shape = NbShape.card, contentPadding = PaddingValues(12.dp)) {
            Column(Modifier.fillMaxWidth()) {
                if (msg.text.isNotBlank()) {
                    Text(msg.text, color = colors.text, fontSize = 15.sp)
                }
                Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.End) {
                    Text("AI 生成", color = colors.subText, fontSize = 10.sp)
                }
                if (batch != null) {
                    // v1.4.3：AI 把图片认成了什么、入账时图片会怎么处理，先告诉用户
                    val kindHint = AiChatText.imageKindHint(batch)
                    if (kindHint != null) {
                        Spacer(Modifier.height(4.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.primary)
                                .border(2.dp, colors.border, RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 5.dp)
                        ) {
                            Text(kindHint, color = Nb.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    batch.items.forEach { item ->
                        Spacer(Modifier.height(8.dp))
                        DraftItemCard(
                            item = item,
                            actionsEnabled = actionsEnabled,
                            onEdit = { onEdit(item) },
                            onDelete = { onDelete(item.id) },
                            onUndo = { onUndo(item.id) }
                        )
                    }
                    if (batch.pendingItems.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        val hint = AiChatText.incompleteHint(batch)
                        if (hint != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.size(8.dp).clip(NbShape.pill).background(colors.danger))
                                Spacer(Modifier.size(6.dp))
                                Text(hint, color = colors.danger, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(6.dp))
                        }
                        if (confirming) {
                            Text("正在记账…", color = colors.subText, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
                        }
                        val enabled = batch.canConfirm && actionsEnabled
                        NbSurface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = NbShape.button,
                            background = if (enabled) colors.primary else colors.primary.copy(alpha = 0.4f),
                            shadowOffset = Nb.ShadowOffsetLight,
                            enabled = enabled,
                            onClick = if (enabled) onConfirm else null
                        ) {
                            Box(Modifier.fillMaxWidth().padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                                Text(
                                    AiChatText.confirmLabel(batch),
                                    color = if (enabled) colors.text else colors.subText,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DraftItemCard(
    item: DraftItem,
    actionsEnabled: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onUndo: () -> Unit
) {
    val colors = NbTheme.colors
    val posted = item.status == DraftStatus.POSTED
    val revoked = item.status == DraftStatus.REVOKED
    val boxBg = when {
        posted -> colors.primary.copy(alpha = 0.28f)
        revoked -> colors.bg.copy(alpha = 0.6f)
        else -> colors.bg
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(NbShape.button)
            .background(boxBg)
            .border(2.dp, if (posted) colors.income else colors.border, NbShape.button)
            .padding(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(colors.card).border(2.dp, colors.border, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) { Text(item.categoryEmoji.ifBlank { "🏷️" }, fontSize = 19.sp) }
            Spacer(Modifier.size(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    item.categoryName.ifBlank { "还没选分类" },
                    color = if (item.categoryId == null) colors.danger else colors.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    AiChatText.typeText(item.type),
                    color = if (item.type == null) colors.danger else colors.subText,
                    fontSize = 12.sp,
                    fontWeight = if (item.type == null) FontWeight.Bold else FontWeight.Normal
                )
            }
            Text(
                AiChatText.amountText(item),
                color = when {
                    item.amountMissing -> colors.danger
                    posted || revoked -> colors.subText
                    item.type == TxType.INCOME -> colors.income
                    else -> colors.text
                },
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
        if (item.note.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text(item.note, color = colors.subText, fontSize = 13.sp, maxLines = 2)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            AiChatText.dateText(item),
            color = if (item.dateEpochDay == null || item.dateIssue != null) colors.danger else colors.subText,
            fontSize = 12.sp,
            fontWeight = if (item.dateEpochDay == null || item.dateIssue != null) FontWeight.Bold else FontWeight.Normal
        )
        val guess = AiChatText.categoryHint(item)
        if (guess != null && item.status != DraftStatus.REVOKED) {
            Spacer(Modifier.height(6.dp))
            Box(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(colors.primary).border(2.dp, colors.border, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 5.dp)
            ) {
                Text(guess, color = Nb.Black, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            val stamp = AiChatText.stampText(item.status)
            if (stamp != null) {
                Box(
                    Modifier.clip(NbShape.pill).background(if (posted) colors.income else colors.subText).padding(horizontal = 10.dp, vertical = 3.dp)
                ) {
                    Text(stamp, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
            Spacer(Modifier.weight(1f))
            when (item.status) {
                DraftStatus.PENDING -> {
                    SmallCardButton("改", enabled = actionsEnabled, onClick = onEdit)
                    Spacer(Modifier.size(6.dp))
                    SmallCardButton("删", enabled = actionsEnabled, onClick = onDelete)
                }
                DraftStatus.POSTED -> SmallCardButton("撤销", enabled = actionsEnabled, onClick = onUndo)
                DraftStatus.REVOKED -> {}
            }
        }
    }
}

@Composable
private fun SmallCardButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    val colors = NbTheme.colors
    NbSurface(
        shape = NbShape.button,
        background = if (enabled) colors.card else colors.card.copy(alpha = 0.4f),
        shadowOffset = 2.dp,
        enabled = enabled,
        onClick = if (enabled) onClick else null
    ) {
        Text(
            text,
            color = if (enabled) colors.text else colors.subText,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun ErrorBubble(msg: AiChatMessage, onRetry: () -> Unit, onOpenSettings: () -> Unit) {
    val colors = NbTheme.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        BubbleAvatar("⚠️")
        Spacer(Modifier.size(8.dp))
        Box(
            Modifier
                .weight(1f)
                .clip(NbShape.card)
                .background(colors.card)
                .border(Nb.BorderWidth, colors.danger, NbShape.card)
                .padding(12.dp)
        ) {
            Column(Modifier.fillMaxWidth()) {
                Text("没办成", color = colors.danger, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
                Spacer(Modifier.height(4.dp))
                Text(msg.text, color = colors.text, fontSize = 14.sp)
                if (msg.retryText != null || msg.needsSettings) {
                    Spacer(Modifier.height(10.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (msg.retryText != null) {
                            SmallCardButton("重试", enabled = true, onClick = onRetry)
                        }
                        if (msg.retryText != null && msg.needsSettings) Spacer(Modifier.size(8.dp))
                        if (msg.needsSettings) {
                            SmallCardButton("去设置", enabled = true, onClick = onOpenSettings)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ThinkingBubble() {
    val colors = NbTheme.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        AiAvatar(size = 32.dp)
        Spacer(Modifier.size(8.dp))
        NbCard(shape = NbShape.card, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 11.dp)) {
            Text("正在记账…", color = colors.subText, fontSize = 14.sp)
        }
    }
}

// ==================== 「修改这一笔」弹窗 ====================

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun DraftEditDialog(
    item: DraftItem,
    today: LocalDate,
    expense: List<CategoryEntity>,
    income: List<CategoryEntity>,
    onDismiss: () -> Unit,
    onSave: suspend (DraftEdit) -> Boolean
) {
    val colors = NbTheme.colors
    val scope = rememberCoroutineScope()
    var form by remember(item.id) { mutableStateOf(DraftEditForm.from(item)) }
    var result by remember(item.id) { mutableStateOf<DraftEditResult.Bad?>(null) }
    var saving by remember { mutableStateOf(false) }
    var saveFailed by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    val pool = if (form.type == TxType.INCOME) income else expense

    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        containerColor = colors.card,
        title = { Text("修改这一笔", color = colors.text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                // ---------- 类型 ----------
                FieldLabel("类型")
                NbSegmented(
                    options = listOf("支出", "收入"),
                    selectedIndex = if (form.type == TxType.INCOME) 1 else 0,
                    onSelect = { index ->
                        val t = if (index == 1) TxType.INCOME else TxType.EXPENSE
                        if (t != form.type) {
                            form = form.copy(type = t, categoryId = null)
                            result = null
                            saveFailed = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                // ---------- 金额 ----------
                Spacer(Modifier.height(10.dp))
                FieldLabel("金额（元）")
                Box(
                    Modifier.fillMaxWidth().height(46.dp).clip(NbShape.button).background(colors.bg)
                        .border(Nb.BorderWidth, if (result?.amountError != null) colors.danger else colors.border, NbShape.button)
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (form.amountText.isEmpty()) {
                        Text("比如 32.5", color = colors.subText, fontSize = 14.sp)
                    }
                    BasicTextField(
                        value = form.amountText,
                        onValueChange = { raw ->
                            form = form.copy(amountText = DraftEditValidator.sanitizeAmountInput(raw))
                            result = null
                            saveFailed = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        textStyle = TextStyle(color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.Bold),
                        cursorBrush = SolidColor(colors.text),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                    )
                }
                result?.amountError?.let { ErrorLine(it) }

                // ---------- 分类 ----------
                Spacer(Modifier.height(10.dp))
                FieldLabel("分类")
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    pool.forEach { c ->
                        val selected = form.categoryId == c.id
                        Box(
                            Modifier
                                .clip(NbShape.pill)
                                .background(if (selected) colors.primary else colors.bg)
                                .border(2.dp, colors.border, NbShape.pill)
                                .nbClickable {
                                    form = form.copy(categoryId = c.id)
                                    result = null
                                    saveFailed = false
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("${c.emoji} ${c.name}", color = colors.text, fontSize = 13.sp, fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Normal)
                        }
                    }
                }
                result?.categoryError?.let { ErrorLine(it) }

                // ---------- 备注 ----------
                Spacer(Modifier.height(10.dp))
                FieldLabel("备注（可不填）")
                Box(
                    Modifier.fillMaxWidth().height(46.dp).clip(NbShape.button).background(colors.bg)
                        .border(Nb.BorderWidth, colors.border, NbShape.button).padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (form.note.isEmpty()) {
                        Text("比如：请朋友吃饭", color = colors.subText, fontSize = 14.sp)
                    }
                    BasicTextField(
                        value = form.note,
                        onValueChange = { raw ->
                            form = form.copy(note = raw.take(DraftFactory.MAX_NOTE_LENGTH))
                            saveFailed = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        textStyle = TextStyle(color = colors.text, fontSize = 15.sp),
                        cursorBrush = SolidColor(colors.text)
                    )
                }

                // ---------- 日期 ----------
                Spacer(Modifier.height(10.dp))
                FieldLabel("日期（年-月-日）")
                Box(
                    Modifier.fillMaxWidth().height(46.dp).clip(NbShape.button).background(colors.bg)
                        .border(Nb.BorderWidth, if (result?.dateError != null) colors.danger else colors.border, NbShape.button)
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (form.dateText.isEmpty()) {
                        Text("比如 2026-12-13", color = colors.subText, fontSize = 14.sp)
                    }
                    BasicTextField(
                        value = form.dateText,
                        onValueChange = { raw ->
                            form = form.copy(dateText = raw.take(10))
                            result = null
                            saveFailed = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        textStyle = TextStyle(color = colors.text, fontSize = 15.sp),
                        cursorBrush = SolidColor(colors.text),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
                result?.dateError?.let { ErrorLine(it) }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    QuickDateChip("今天") {
                        form = form.copy(dateText = today.toString()); result = null; saveFailed = false
                    }
                    QuickDateChip("昨天") {
                        form = form.copy(dateText = today.minusDays(1).toString()); result = null; saveFailed = false
                    }
                    QuickDateChip("📅 选日期") { showDatePicker = true }
                }

                if (saveFailed) {
                    Spacer(Modifier.height(8.dp))
                    Text("没保存上：这一笔可能刚刚已经入账或被删掉了，请关掉弹窗重新看一下", color = colors.danger, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        },
        confirmButton = {
            NbTextButton(
                onClick = {
                    when (val r = DraftEditValidator.validate(form, expense, income, today)) {
                        is DraftEditResult.Bad -> {
                            result = r
                            saveFailed = false
                        }
                        is DraftEditResult.Ok -> {
                            if (saving) return@NbTextButton
                            saving = true
                            scope.launch {
                                val ok = runCatching { onSave(r.edit) }.getOrDefault(false)
                                saving = false
                                if (ok) onDismiss() else saveFailed = true
                            }
                        }
                    }
                },
                enabled = !saving
            ) { Text(if (saving) "保存中…" else "保存") }
        },
        dismissButton = {
            NbTextButton(onClick = onDismiss, enabled = !saving) { Text("取消") }
        }
    )

    if (showDatePicker) {
        val initial = DraftFactory.parseDate(form.dateText, today).first?.let { LocalDate.ofEpochDay(it) }
            ?: today
        AiDatePickerDialog(
            initial = initial,
            onDismiss = { showDatePicker = false },
            onPick = { picked ->
                form = form.copy(dateText = picked.toString())
                result = null
                saveFailed = false
                showDatePicker = false
            }
        )
    }
}

@Composable
private fun FieldLabel(text: String) {
    val colors = NbTheme.colors
    Text(text, color = colors.text, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(bottom = 4.dp))
}

@Composable
private fun ErrorLine(text: String) {
    val colors = NbTheme.colors
    Text(text, color = colors.danger, fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun QuickDateChip(text: String, onClick: () -> Unit) {
    val colors = NbTheme.colors
    Box(
        Modifier.clip(NbShape.pill).background(colors.card).border(2.dp, colors.border, NbShape.pill).nbClickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        Text(text, color = colors.text, fontSize = 12.sp, fontWeight = FontWeight.Bold)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AiDatePickerDialog(initial: LocalDate, onDismiss: () -> Unit, onPick: (LocalDate) -> Unit) {
    val today = LocalDate.now()
    val state = rememberDatePickerState(initialSelectedDateMillis = initial.toEpochDay() * 86_400_000L)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            NbTextButton(onClick = {
                val millis = state.selectedDateMillis
                if (millis != null) {
                    var picked = LocalDate.ofEpochDay(millis / 86_400_000L)
                    if (picked.isAfter(today)) picked = today
                    onPick(picked)
                } else {
                    onDismiss()
                }
            }) { Text("确定") }
        },
        dismissButton = {
            NbTextButton(onClick = onDismiss) { Text("取消") }
        }
    ) { DatePicker(state = state) }
}

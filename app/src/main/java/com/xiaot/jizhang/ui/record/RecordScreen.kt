package com.xiaot.jizhang.ui.record

import com.xiaot.jizhang.ui.components.nbClickable
import com.xiaot.jizhang.ui.components.NbTextButton
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xiaot.jizhang.data.BuiltInCategories
import com.xiaot.jizhang.data.CategoryEntity
import com.xiaot.jizhang.data.TxDraft
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.di.Graph
import com.xiaot.jizhang.ui.components.NbButton
import com.xiaot.jizhang.ui.components.NbCategoryCell
import com.xiaot.jizhang.ui.components.NbMiniButton
import com.xiaot.jizhang.ui.components.NbSegmented
import com.xiaot.jizhang.ui.components.NbSurface
import com.xiaot.jizhang.ui.theme.Nb
import com.xiaot.jizhang.ui.theme.NbShape
import com.xiaot.jizhang.ui.theme.NbTextSize
import com.xiaot.jizhang.ui.theme.NbTheme
import com.xiaot.jizhang.util.DateUtils
import com.xiaot.jizhang.util.Money
import com.xiaot.jizhang.util.RecordPhotoPolicy
import com.xiaot.jizhang.util.Feedback
import com.xiaot.jizhang.util.Haptics
import com.xiaot.jizhang.util.SoundPlayer
import java.time.LocalDate
import kotlinx.coroutines.launch

/**
 * ③ 记账页（全屏弹出，不在底部导航里）。
 *
 * 需求：PRD 5.1
 * 形态：分类九宫格 + 数字键盘（**不是表单**）
 */
@Composable
fun RecordScreen(
    onClose: () -> Unit,
    editId: Long = 0L,
    /**
     * 需求 7：日历页「补记」时带过来的日期。
     * 传 0 或负数表示不指定，用今天。
     */
    initialDateEpochDay: Long = 0L,
    modifier: Modifier = Modifier
) {
    val repo = Graph.repository
    val scope = rememberCoroutineScope()
    val colors = NbTheme.colors

    var type by remember { mutableStateOf(TxType.EXPENSE) }
    // 需求 2：用 State 对象而不是 by 委托。这样能把「读」推迟到子组件里，
    // 按键盘时只重组金额区和键盘，不会连分类九宫格一起重组。
    val expressionState = remember { mutableStateOf("") }
    var categoryId by remember { mutableStateOf<Long?>(null) }
    var note by remember { mutableStateOf("") }
    // 默认今天；从日历补记时用传进来的那天
    var date by remember {
        mutableStateOf(
            if (initialDateEpochDay > 0L) LocalDate.ofEpochDay(initialDateEpochDay) else LocalDate.now()
        )
    }
    var photoName by remember { mutableStateOf<String?>(null) }
    // v1.4.5：编辑时数据库里原来那张照片的文件名（新记账为 null）。
    // 用来区分「原照片」和「本次新选、还没保存的草稿照片」，避免点 ✕ 或放弃时把旧账目还在用的照片删掉。
    var originalPhotoName by remember { mutableStateOf<String?>(null) }
    // 保存成功后离开页面，onDispose 里就不应该再把手上的新照片当草稿删掉（它已经属于新账目了）
    var savedOk by remember { mutableStateOf(false) }

    var categories by remember { mutableStateOf<List<CategoryEntity>>(emptyList()) }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }
    var showAllCategories by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }
    var showDiscard by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showPhotoSource by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(editId <= 0L) }
    var soundEnabled by remember { mutableStateOf(true) }
    var vibrateEnabled by remember { mutableStateOf(true) }

    val context = androidx.compose.ui.platform.LocalContext.current
    val photoStore = remember { com.xiaot.jizhang.util.PhotoStore(context) }
    val photoPicker = rememberPhotoPicker(photoStore) { name ->
        RecordPhotoPolicy.replacedDraftToDelete(photoName, originalPhotoName, name)
            ?.let { photoStore.delete(it) }
        photoName = name
    }

    // v1.4.5：放弃编辑（点 ✕ 后确认离开、或按系统返回键）时，清掉本次新选但没保存的照片。
    // 原照片不归这里删：保存时 Repository 会删旧图，放弃时旧账目继续用它。
    DisposableEffect(Unit) {
        onDispose {
            if (!savedOk) {
                RecordPhotoPolicy.abandonedDraftToDelete(photoName, originalPhotoName)
                    ?.let { photoStore.delete(it) }
            }
        }
    }

    // ---- 载入要编辑的那笔 ----
    LaunchedEffect(editId) {
        if (editId > 0L) {
            repo.getTransaction(editId)?.let { tx ->
                type = runCatching { TxType.valueOf(tx.type) }.getOrDefault(TxType.EXPENSE)
                expressionState.value = centsToExpression(tx.amountCents)
                categoryId = tx.categoryId
                note = tx.note
                date = LocalDate.ofEpochDay(tx.dateEpochDay)
                photoName = tx.photoName
                originalPhotoName = tx.photoName
            }
            loaded = true
        }
    }

    // ---- 分类列表 ----
    LaunchedEffect(type, loaded) {
        if (!loaded) return@LaunchedEffect
        categories = repo.categories(type)
        if (categoryId != null && categories.none { it.id == categoryId }) {
            categoryId = null
        }
    }

    // ---- 备注智能提示 ----
    LaunchedEffect(note) {
        suggestions = if (note.isBlank()) emptyList() else repo.suggestNotes(note)
    }

    // ---- 记账音效 / 震动开关（需求 1、需求 18）----
    LaunchedEffect(Unit) {
        soundEnabled = repo.getBoolSetting(com.xiaot.jizhang.data.SettingsKeys.SOUND_ENABLED, true)
        vibrateEnabled = repo.getBoolSetting(com.xiaot.jizhang.data.SettingsKeys.VIBRATE_ENABLED, true)
        SoundPlayer.enabled = soundEnabled
        Haptics.enabled = vibrateEnabled
        SoundPlayer.warmUp()
    }

    // 需求 2：写成函数而不是 val，避免每次重组都读一遍这些状态
    fun hasContent(): Boolean = expressionState.value.isNotEmpty() || categoryId != null ||
        note.isNotBlank() || photoName != null

    fun doSave() {
        scope.launch {
            val err = repo.saveTransaction(
                TxDraft(
                    id = editId,
                    type = type,
                    expression = expressionState.value,
                    categoryId = categoryId,
                    note = note,
                    dateEpochDay = date.toEpochDay(),
                    photoName = photoName
                )
            )
            if (err != null) {
                // 校验失败：低音 + 长震动提示"不行"（需求 1、需求 18）
                errorText = err.message
                Feedback.error()
            } else {
                // 保存成功：清脆的"叮-铃" + 一下落袋的震动
                savedOk = true
                Feedback.saved()
                onClose()
            }
        }
    }

    fun doCancel() {
        if (hasContent()) showDiscard = true else onClose()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
    ) {
        // ============ 顶部：支出 / 收入 + 关闭 ============
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.width(72.dp)) {
                Text(
                    if (editId > 0L) "编辑" else "记一笔",
                    color = colors.text,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Box(Modifier.weight(1f)) {
                NbSegmented(
                    options = listOf("支出", "收入"),
                    selectedIndex = if (type == TxType.EXPENSE) 0 else 1,
                    onSelect = { type = if (it == 0) TxType.EXPENSE else TxType.INCOME },
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Box(Modifier.width(48.dp), contentAlignment = Alignment.CenterEnd) {
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(NbShape.pill)
                        .background(colors.surfaceVariant)
                        .nbClickable { doCancel() },
                    contentAlignment = Alignment.Center
                ) { Text("✕", color = colors.subText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
            }
        }

        // ============ 分类九宫格 ============
        val shown = remember(categories, showAllCategories) {
            if (showAllCategories) categories else categories.take(BuiltInCategories.GRID_FIRST_PAGE)
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            LazyVerticalGrid(
                columns = GridCells.Fixed(4),
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 14.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items(shown, key = { it.id }) { c ->
                    NbCategoryCell(
                        emoji = c.emoji,
                        name = c.name,
                        selected = c.id == categoryId,
                        onClick = { categoryId = c.id; errorText = null },
                        modifier = Modifier.padding(2.dp)
                    )
                }
                if (!showAllCategories && categories.size > BuiltInCategories.GRID_FIRST_PAGE) {
                    item(key = -1L) {
                        NbCategoryCell(
                            emoji = "⋯",
                            name = "更多",
                            selected = false,
                            onClick = { showAllCategories = true },
                            modifier = Modifier.padding(2.dp)
                        )
                    }
                }
            }
        }

        // ============ 备注 + 照片 + 日期 ============
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(NbShape.input)
                    .background(colors.card)
                    .border(Nb.BorderWidth, colors.border, NbShape.input)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (note.isEmpty()) {
                    Text("写点备注…", color = colors.hint, fontSize = 14.sp)
                }
                BasicTextField(
                    value = note,
                    onValueChange = { note = it },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(
                        color = colors.text,
                        fontSize = 15.sp
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Spacer(Modifier.width(8.dp))
            // 照片：没拍时是 📷 按钮，拍了显示缩略图 + 小 ✕
            val photoFile = remember(photoName) {
                photoName?.let { java.io.File(photoStore.dir, it) }
            }
            Box(
                Modifier
                    .size(48.dp)
                    .clip(NbShape.input)
                    .background(colors.card)
                    .border(Nb.BorderWidth, colors.border, NbShape.input)
                    .nbClickable { if (photoName == null) showPhotoSource = true },
                contentAlignment = Alignment.Center
            ) {
                if (photoFile != null && photoFile.exists()) {
                    coil.compose.AsyncImage(
                        model = photoFile,
                        contentDescription = "这笔账的照片",
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(Modifier.align(Alignment.TopEnd)) {
                        NbMiniButton(text = "✕", onClick = {
                            // v1.4.5：只立刻删「本次新选、还没保存」的照片；原照片等保存成功由 Repository 删，
                            // 或者放弃编辑时原样留给旧账目。以前这里不分青红皂白就删，点 ✕ 再放弃会让旧账目裂图。
                            val removing = photoName
                            if (RecordPhotoPolicy.shouldDeleteOnRemove(removing, originalPhotoName)) {
                                photoStore.delete(removing)
                            }
                            photoName = null
                        })
                    }
                } else {
                    Text("＋", color = colors.primary, fontSize = 24.sp, fontWeight = FontWeight.Medium)
                }
            }

            Spacer(Modifier.width(8.dp))
            // 日期按钮
            Box(
                Modifier
                .height(48.dp)
                .clip(NbShape.input)
                .background(colors.card)
                .border(Nb.BorderWidth, colors.border, NbShape.input)
                    .nbClickable { showDatePicker = true }
                    .padding(horizontal = 13.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    dateLabel(date),
                    color = colors.text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        // ---- 备注建议 ----
        if (suggestions.isNotEmpty()) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .heightIn(max = 42.dp)
                    .verticalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                suggestions.forEach { s ->
                    Box(
                        Modifier
                            .padding(end = 8.dp)
                            .clip(NbShape.pill)
                            .background(colors.surfaceVariant)
                            .nbClickable { note = s }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(s, fontSize = 12.sp, color = colors.subText, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }

        // ---- 错误提示 ----
        if (errorText != null) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp)
                    .clip(NbShape.button)
                    .background(colors.dangerContainer)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(
                    errorText!!,
                    color = colors.danger,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Start
                )
            }
        }

        // ============ 金额显示 + 数字键盘 ============
        // 需求 2：整块抽成子组件，让「读 expression」这件事只发生在子组件的作用域里。
        // 这样按键盘时只有这一块重组，上面的分类九宫格完全不动。
        AmountAndKeypad(
            expressionState = expressionState,
            dateLabel = dateLabel(date),
            onErrorCleared = { errorText = null },
            onToday = { showDatePicker = true },
            onDone = { doSave() }
        )
    }

    // ---- 放弃编辑确认 ----
    if (showDiscard) {
        AlertDialog(
            onDismissRequest = { showDiscard = false },
            title = { Text("内容还没保存，要离开吗？", fontWeight = FontWeight.Bold) },
            confirmButton = {
                NbTextButton(onClick = { showDiscard = false; onClose() }) { Text("离开") }
            },
            dismissButton = {
                NbTextButton(onClick = { showDiscard = false }) { Text("继续编辑") }
            }
        )
    }

    // ---- 日期选择 ----
    if (showDatePicker) {
        NbDatePickerDialog(
            initial = date,
            onDismiss = { showDatePicker = false },
            onPick = { date = it; showDatePicker = false }
        )
    }

    // ---- 照片来源选择 ----
    if (showPhotoSource) {
        AlertDialog(
            onDismissRequest = { showPhotoSource = false },
            title = { Text("添加照片", fontWeight = FontWeight.SemiBold) },
            text = { Text("这笔账要附一张照片吗？") },
            confirmButton = {
                NbTextButton(onClick = {
                    showPhotoSource = false
                    photoPicker.takePhoto()
                }) { Text("拍照") }
            },
            dismissButton = {
                NbTextButton(onClick = {
                    showPhotoSource = false
                    photoPicker.pickFromGallery()
                }) { Text("从相册选") }
            }
        )
    }
}

/** 把「分」还原成键盘表达式，编辑时用 */
internal fun centsToExpression(cents: Long): String {
    val yuan = cents / 100
    val fen = cents % 100
    return if (fen == 0L) "$yuan" else "$yuan." + fen.toString().padStart(2, '0')
}

private fun dateLabel(date: LocalDate): String {
    val today = LocalDate.now()
    return when (date.toEpochDay()) {
        today.toEpochDay() -> "今天"
        today.minusDays(1).toEpochDay() -> "昨天"
        today.minusDays(2).toEpochDay() -> "前天"
        else -> DateUtils.formatMonthDay(date)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NbDatePickerDialog(
    initial: LocalDate,
    onDismiss: () -> Unit,
    onPick: (LocalDate) -> Unit
) {
    val today = LocalDate.now()
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.toEpochDay() * 86_400_000L
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            NbTextButton(onClick = {
                val millis = state.selectedDateMillis
                if (millis != null) {
                    var picked = LocalDate.ofEpochDay(millis / 86_400_000L)
                    // PRD 5.1：不允许选未来日期
                    if (picked.isAfter(today)) picked = today
                    onPick(picked)
                } else onDismiss()
            }) { Text("确定") }
        },
        dismissButton = { NbTextButton(onClick = onDismiss) { Text("取消") } }
    ) {
        DatePicker(state = state)
    }
}

/**
 * 数字键盘。
 * 布局（PRD 5.1）：7 8 9 今天 / 4 5 6 + / 1 2 3 - / . 0 ⌫ 完成
 */
/**
 * 金额显示 + 数字键盘。
 *
 * 【需求 2 的关键优化】把这一块单独抽出来，是为了把「读 expression」这件事
 * 限制在自己的作用域内。如果直接在 RecordScreen 顶层读，
 * 每按一个数字都会让整个页面（包括上面的分类九宫格）一起重组，
 * 按起来就会"发飘"。抽出来之后只有这一块重组。
 */
@Composable
private fun AmountAndKeypad(
    expressionState: MutableState<String>,
    dateLabel: String,
    onErrorCleared: () -> Unit,
    onToday: () -> Unit,
    onDone: () -> Unit
) {
    val colors = NbTheme.colors
    val expr = expressionState.value

    // ---- 金额显示 ----
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 10.dp),
        contentAlignment = Alignment.CenterEnd
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                "¥ ",
                color = colors.text,
                fontSize = 22.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                KeypadLogic.display(expr),
                color = colors.text,
                fontSize = 40.sp,
                lineHeight = 48.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.6).sp,
                style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
            )
        }
    }

    // ---- 数字键盘 ----
    Keypad(
        dateLabel = dateLabel,
        onDigit = {
            expressionState.value = KeypadLogic.pressDigit(expr, it)
            onErrorCleared()
        },
        onDot = {
            expressionState.value = KeypadLogic.pressDot(expr)
        },
        onOperator = {
            expressionState.value = KeypadLogic.pressOperator(expr, it)
        },
        onBackspace = {
            expressionState.value = KeypadLogic.backspace(expr)
        },
        onToday = {
            onToday()
        },
        onDone = onDone,
        doneEnabled = expr.isNotEmpty()
    )
}

@Composable
private fun Keypad(
    dateLabel: String,
    onDigit: (Char) -> Unit,
    onDot: () -> Unit,
    onOperator: (Char) -> Unit,
    onBackspace: () -> Unit,
    onToday: () -> Unit,
    onDone: () -> Unit,
    doneEnabled: Boolean
) {
    val colors = NbTheme.colors
    val rows = listOf(
        listOf(KeySpec("7", KeyKind.DIGIT), KeySpec("8", KeyKind.DIGIT), KeySpec("9", KeyKind.DIGIT), KeySpec(dateLabel, KeyKind.DATE)),
        listOf(KeySpec("4", KeyKind.DIGIT), KeySpec("5", KeyKind.DIGIT), KeySpec("6", KeyKind.DIGIT), KeySpec("+", KeyKind.OP)),
        listOf(KeySpec("1", KeyKind.DIGIT), KeySpec("2", KeyKind.DIGIT), KeySpec("3", KeyKind.DIGIT), KeySpec("-", KeyKind.OP)),
        listOf(KeySpec(".", KeyKind.DOT), KeySpec("0", KeyKind.DIGIT), KeySpec("⌫", KeyKind.BACK), KeySpec("完成", KeyKind.DONE))
    )

    Column(
        Modifier
            .fillMaxWidth()
            .background(colors.bg)
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { key ->
                    val isDone = key.kind == KeyKind.DONE
                    val bg = when {
                        isDone -> colors.primary
                        key.kind == KeyKind.OP -> colors.primaryContainer
                        key.kind == KeyKind.DATE -> colors.primaryContainer
                        else -> colors.card
                    }
                    val fg = when {
                        isDone -> colors.onPrimary
                        key.kind == KeyKind.OP || key.kind == KeyKind.DATE -> colors.primary
                        else -> colors.text
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .padding(3.dp)
                            .height(54.dp)
                            .clip(NbShape.input)
                            .background(if (isDone && !doneEnabled) colors.surfaceVariant else bg)
                            .nbClickable(enabled = !isDone || doneEnabled) {
                                when (key.kind) {
                                    KeyKind.DIGIT -> onDigit(key.label[0])
                                    KeyKind.DOT -> onDot()
                                    KeyKind.OP -> onOperator(key.label[0])
                                    KeyKind.BACK -> onBackspace()
                                    KeyKind.DATE -> onToday()
                                    KeyKind.DONE -> onDone()
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            key.label,
                            color = if (isDone && !doneEnabled) colors.subText else fg,
                            fontSize = if (isDone) 16.sp else if (key.kind == KeyKind.DATE) 13.sp else 22.sp,
                            fontWeight = if (isDone || key.kind == KeyKind.DATE) FontWeight.SemiBold else FontWeight.Medium,
                            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum"),
                        )
                    }
                }
            }
        }
    }
}

private enum class KeyKind { DIGIT, DOT, OP, BACK, DATE, DONE }
private data class KeySpec(val label: String, val kind: KeyKind)

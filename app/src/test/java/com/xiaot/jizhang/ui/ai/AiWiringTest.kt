package com.xiaot.jizhang.ui.ai

import com.xiaot.jizhang.ui.nav.Routes
import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 需求 19 · 接线审查：界面已经真的挂到 App 上了，而不是只写了几个文件放着。
 *
 * 做法和 NbClickableAuditTest 一样：直接读源码，检查关键接线和文案还在。
 * 这样以后谁不小心把分段栏、路由或入口删了，测试会立刻变红。
 */
class AiWiringTest {

    private fun projectDir(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        while (dir != null) {
            if (File(dir, "src/main/java/com/xiaot/jizhang").isDirectory) return dir
            dir = dir.parentFile
        }
        error("找不到 app 模块目录，工作目录是 ${System.getProperty("user.dir")}")
    }

    private fun mainSource(relative: String): String =
        File(projectDir(), "src/main/java/com/xiaot/jizhang/$relative").readText()

    private fun manifest(): String = File(projectDir(), "src/main/AndroidManifest.xml").readText()

    // ==================== 明细页两层 ====================

    @Test
    fun `明细页顶部挂了 AI对话 与 手动记账 的分段栏`() {
        val src = mainSource("ui/detail/DetailScreen.kt")
        assertTrue(src.contains("NbSegmented("))
        assertTrue(src.contains("DetailLayer.labels()"))
        assertTrue(src.contains("DetailLayer.default.ordinal"))
        assertTrue(src.contains("rememberSaveable"))
    }

    @Test
    fun `明细页默认显示的层是AI对话`() {
        val src = mainSource("ui/detail/DetailScreen.kt")
        assertTrue(src.contains("DetailLayer.AI -> AiChatScreen("))
        assertTrue(src.contains("DetailLayer.MANUAL -> ManualDetailLayer("))
        // 默认层来自 DetailLayer.default.ordinal，而 default 是 AI（AiChatUiTest 里也锁了）
        assertTrue(src.contains("DetailLayer.default.ordinal"))
    }

    @Test
    fun `手动记账层保留了原来明细页的全部入口`() {
        val src = mainSource("ui/detail/DetailScreen.kt")
        val manual = src.substringAfter("private fun ManualDetailLayer(")
        assertTrue(manual.contains("onOpenCalendar"))
        assertTrue(manual.contains("onOpenSearch"))
        assertTrue(manual.contains("onOpenLedger"))
        assertTrue(manual.contains("onEdit"))
    }

    @Test
    fun `AI对话层把设置入口接到了AI设置页`() {
        assertTrue(mainSource("ui/detail/DetailScreen.kt").contains("onOpenSettings = onOpenAiSettings"))
        val nav = mainSource("ui/nav/AppNav.kt")
        assertTrue(nav.contains("onOpenAiSettings = { navController.navigate(Routes.AI_SETTINGS) }"))
    }

    // ==================== 路由 ====================

    @Test
    fun `AI设置是一个独立路由并且不在底部导航里`() {
        assertTrue(Routes.AI_SETTINGS.isNotBlank())
        assertFalse(Routes.AI_SETTINGS in Routes.mainRoutes)
        val nav = mainSource("ui/nav/AppNav.kt")
        assertTrue(nav.contains("composable(Routes.AI_SETTINGS)"))
        assertTrue(nav.contains("AiSettingsScreen(onBack = { navController.popBackStack() })"))
    }

    @Test
    fun `底部导航仍然是五格 没有给AI新加一格`() {
        val nav = mainSource("ui/nav/AppNav.kt")
        assertTrue(Routes.mainRoutes.size == 4)
        assertFalse(nav.contains("Routes.AI_SETTINGS in Routes.mainRoutes"))
        assertTrue(mainSource("ui/ai/AiChatScreen.kt").contains("imePadding"))
    }

    // ==================== 设置里的入口 ====================

    @Test
    fun `设置页里有AI记账设置入口`() {
        val settings = mainSource("ui/settings/SettingsScreen.kt")
        assertTrue(settings.contains("onOpenAiSettings: () -> Unit"))
        assertTrue(settings.contains("SectionTitle(\"AI 记账\")"))
        assertTrue(settings.contains("AI 记账设置"))
        assertTrue(settings.contains("onClick = onOpenAiSettings"))
    }

    @Test
    fun `设置入口写明了这是可选功能`() {
        val settings = mainSource("ui/settings/SettingsScreen.kt")
        assertTrue(settings.contains("可选功能"))
        assertTrue(settings.contains("不填也能正常记账"))
    }

    // ==================== AI对话界面 ====================

    @Test
    fun `聊天页持续观察控制器状态而不是只读一次`() {
        val src = mainSource("ui/ai/AiChatScreen.kt")
        assertTrue(src.contains("collectAsState"))
        assertTrue(src.contains("controller.state"))
        assertFalse("不能用 .first() 只读一次快照", src.contains(".first()"))
    }

    @Test
    fun `聊天页把发送 确认 撤销 重试 都接到了控制器`() {
        val src = mainSource("ui/ai/AiChatScreen.kt")
        assertTrue(src.contains("controller.send(text)"))
        assertTrue(src.contains("controller.confirm("))
        assertTrue(src.contains("controller.retry()"))
        assertTrue(src.contains("controller.undo("))
        assertTrue(src.contains("controller.deleteItem("))
        assertTrue(src.contains("controller.editItem("))
    }

    @Test
    fun `聊天页有自动记账开关并说明开着和关着的区别`() {
        val src = mainSource("ui/ai/AiChatScreen.kt")
        assertTrue(src.contains("controller.setAuto("))
        assertTrue(src.contains("自动记账"))
        assertTrue(src.contains("确认后才记账"))
        assertTrue(src.contains("信息不全的仍要你确认"))
    }

    @Test
    fun `聊天页有输入框 占位提示 和 AI生成 标识`() {
        val src = mainSource("ui/ai/AiChatScreen.kt")
        assertTrue(src.contains("记一笔，比如：昨天打车 32 块"))
        assertTrue(src.contains("AI 生成"))
        assertTrue(src.contains("BasicTextField"))
    }

    @Test
    fun `聊天页有空状态招呼语`() {
        val src = mainSource("ui/ai/AiChatScreen.kt")
        assertTrue(src.contains("AiChatText.GREETING_TITLE"))
        assertTrue(src.contains("AiChatText.GREETING_EXAMPLE"))
        assertTrue(src.contains("不会直接写进账本"))
    }

    @Test
    fun `聊天页有正在记账和没办成的提示以及重试和去设置按钮`() {
        val src = mainSource("ui/ai/AiChatScreen.kt")
        assertTrue(src.contains("正在记账…"))
        assertTrue(src.contains("没办成"))
        assertTrue(src.contains("重试"))
        assertTrue(src.contains("去设置"))
    }

    @Test
    fun `聊天页点麦克风会先检查录音权限再走离线语音识别`() {
        val src = mainSource("ui/ai/AiChatScreen.kt")
        assertTrue(src.contains("Manifest.permission.RECORD_AUDIO"))
        assertTrue(src.contains("RequestPermission()"))
        assertTrue(src.contains("voice.toggle()"))
        assertTrue(src.contains("voice.onPermissionDenied()"))
        assertTrue(src.contains("voice.preparing"))
        assertTrue(src.contains("AiChatText.VOICE_PREPARING"))
        assertTrue(src.contains("AiChatText.VOICE_LISTENING"))
        val voice = mainSource("ui/ai/VoiceInput.kt")
        assertTrue(voice.contains("VoskVoiceBackend(appContext)"))
        assertTrue(voice.contains("class VoiceInput"))
        assertTrue(voice.contains("VoiceErrors.MSG_NOT_HEARD"))
        assertTrue(voice.contains("onDispose"))
        val backend = mainSource("ui/ai/VoskVoiceBackend.kt")
        assertTrue(backend.contains("org.vosk.Model"))
        assertTrue(backend.contains("org.vosk.Recognizer"))
        assertTrue(backend.contains("AudioRecord"))
        assertTrue(backend.contains("MediaRecorder.AudioSource.VOICE_RECOGNITION"))
        assertTrue(backend.contains("VoskModel.SAMPLE_RATE"))
        assertTrue(backend.contains("VoiceErrors.forError(t)"))
    }

    @Test
    fun `语音识别不再调用手机系统的识别服务`() {
        listOf("VoiceInput.kt", "VoskVoiceBackend.kt", "VoskModel.kt", "VoskText.kt").forEach { f ->
            val s = mainSource("ui/ai/$f")
            assertFalse("$f 不该再引用系统语音识别", s.contains("SpeechRecognizer"))
            assertFalse("$f 不该再引用系统语音识别意图", s.contains("RecognizerIntent"))
            assertFalse("$f 不该依赖系统语音服务是否可用", s.contains("isRecognitionAvailable"))
        }
    }

    @Test
    fun `聊天页有修改这一笔弹窗并保存回控制器`() {
        val src = mainSource("ui/ai/AiChatScreen.kt")
        assertTrue(src.contains("修改这一笔"))
        assertTrue(src.contains("DraftEditValidator.validate"))
        assertTrue(src.contains("onSave = { edit -> controller.editItem(currentEditing.id, edit) }"))
        assertTrue(src.contains("保存中…"))
    }

    @Test
    fun `聊天页取分类时用仓库按收支类型取`() {
        val src = mainSource("ui/ai/AiChatScreen.kt")
        assertTrue(src.contains("val repo = Graph.repository"))
        assertTrue(src.contains("repo.categories(TxType.EXPENSE)"))
        assertTrue(src.contains("repo.categories(TxType.INCOME)"))
    }

    @Test
    fun `聊天页通过 Graph 拿控制器`() {
        assertTrue(mainSource("ui/ai/AiChatScreen.kt").contains("Graph.aiController"))
        val graph = mainSource("di/Graph.kt")
        assertTrue(graph.contains("val aiController: AiChatController"))
        assertTrue(graph.contains("AiChatController(HttpAiGateway(), r, AiSettingsStore(r))"))
    }

    // ==================== 设置页 ====================

    @Test
    fun `AI设置页有服务商选择 地址 模型 和Key四项`() {
        val src = mainSource("ui/ai/AiSettingsScreen.kt")
        assertTrue(src.contains("AiProvider.entries"))
        assertTrue(src.contains("接口地址"))
        assertTrue(src.contains("模型名"))
        assertTrue(src.contains("API Key"))
        assertTrue(src.contains("deepseek-flash"))
    }

    @Test
    fun `AI设置页的Key默认遮住显示可以点开看`() {
        val src = mainSource("ui/ai/AiSettingsScreen.kt")
        assertTrue(src.contains("PasswordVisualTransformation()"))
        assertTrue(src.contains("\"显示\""))
        assertTrue(src.contains("\"隐藏\""))
    }

    @Test
    fun `AI设置页有测试连接和保存两个按钮`() {
        val src = mainSource("ui/ai/AiSettingsScreen.kt")
        assertTrue(src.contains("测试连接"))
        assertTrue(src.contains("测试中…"))
        assertTrue(src.contains("正在测试连接…"))
        assertTrue(src.contains("连接成功"))
        assertTrue(src.contains("Graph.aiController.testConnection(form)"))
        assertTrue(src.contains("AiSettingsStore(Graph.repository).save(form)"))
        assertTrue(src.contains("AiSettingsStore(Graph.repository).load()"))
    }

    @Test
    fun `AI设置页说明AI只拆账 确认后才记账`() {
        val src = mainSource("ui/ai/AiSettingsScreen.kt")
        assertTrue(src.contains("确认记账"))
        assertTrue(src.contains("不会直接写进账本") || src.contains("确认后才写进本机账本"))
        assertTrue(src.contains("手动记账"))
    }

    // ==================== Manifest 权限 ====================

    @Test
    fun `Manifest 里有联网和录音权限`() {
        val m = manifest()
        assertTrue(m.contains("android.permission.INTERNET"))
        assertTrue(m.contains("android.permission.RECORD_AUDIO"))
    }

    @Test
    fun `Manifest 里没有悄悄加别的危险权限`() {
        val m = manifest()
        assertFalse(m.contains("READ_CONTACTS"))
        assertFalse(m.contains("ACCESS_FINE_LOCATION"))
        assertFalse(m.contains("CAMERA"))
        assertFalse(m.contains("READ_EXTERNAL_STORAGE"))
    }

    // ==================== 新增依赖审查 ====================

    @Test
    fun `没有为了AI记账引入第三方网络库`() {
        val gradle = File(projectDir().parentFile, "app/build.gradle.kts").readText()
        assertFalse(gradle.contains("okhttp"))
        assertFalse(gradle.contains("retrofit"))
        assertFalse(gradle.contains("ktor-client"))
        assertFalse(gradle.contains("volley"))
    }

    @Test
    fun `离线语音依赖 Vosk 并只打包两种主流手机芯片架构`() {
        val gradle = File(projectDir().parentFile, "app/build.gradle.kts").readText()
        assertTrue(gradle.contains("com.alphacephei:vosk-android:0.3.75"))
        assertTrue(gradle.contains("arm64-v8a"))
        assertTrue(gradle.contains("armeabi-v7a"))
        val pg = File(projectDir(), "proguard-rules.pro").readText()
        assertTrue(pg.contains("-keep class org.vosk.** { *; }"))
        assertTrue(pg.contains("-keep class com.sun.jna.** { *; }"))
    }
}

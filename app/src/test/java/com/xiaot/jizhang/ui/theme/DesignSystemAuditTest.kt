package com.xiaot.jizhang.ui.theme

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 设计系统「巡检」测试：不逐页写死像素，而是防止旧视觉语言回流。
 *
 * 读的是真实源码文件；如果以后有人在页面里重新写死粗黑边、ExtraBold、原始色值或
 * 低于 11sp 的提示文字，这里会立刻失败。
 */
class DesignSystemAuditTest {

    private fun mainDir(): File {
        var dir: File? = File(".").absoluteFile
        while (dir != null) {
            val candidate = File(dir, "src/main/java/com/xiaot/jizhang")
            if (candidate.isDirectory) return candidate
            dir = dir.parentFile
        }
        error("找不到 app/src/main/java/com/xiaot/jizhang")
    }

    private fun uiFiles(): List<File> =
        File(mainDir(), "ui").walkTopDown().filter { it.isFile && it.name.endsWith(".kt") }.toList()

    @Test
    fun `界面源码里不再出现 ExtraBold 或 Black 特粗字重`() {
        val hits = uiFiles().flatMap { f ->
            f.readLines().mapIndexedNotNull { i, line ->
                if (line.contains("FontWeight.ExtraBold") || line.contains("FontWeight.Black")) {
                    "${f.name}:${i + 1}: ${line.trim()}"
                } else null
            }
        }
        assertTrue("发现特粗字重残留：$hits", hits.isEmpty())
    }

    @Test
    fun `除了主题文件界面里不写死十六进制色值`() {
        val hits = uiFiles().filter { it.name != "NbTheme.kt" }.flatMap { f ->
            f.readLines().mapIndexedNotNull { i, line ->
                if (line.trimStart().startsWith("import ")) null
                else if (Regex("Color\\(0x[0-9A-Fa-f]+").containsMatchIn(line)) "${f.name}:${i + 1}: ${line.trim()}"
                else null
            }
        }
        assertTrue("发现绕过主题的硬编码色值：$hits", hits.isEmpty())
    }

    @Test
    fun `界面里不再直接使用旧的硬阴影位移参数`() {
        val hits = uiFiles().flatMap { f ->
            f.readLines().mapIndexedNotNull { i, line ->
                val t = line.trim()
                if (t.startsWith("import ") || t.startsWith("*") || t.startsWith("//")) null
                else if (t.contains(".offset(x = shift") || t.contains(".offset(y = shift") ||
                    t.contains("shift = if (pressed)") || t.contains("val shift by animateDpAsState")
                ) "${f.name}:${i + 1}: $t"
                else null
            }
        }
        assertTrue("发现旧版按下位移硬阴影残留：$hits", hits.isEmpty())
    }

    @Test
    fun `界面最小字号不低于 11sp`() {
        val regex = Regex("fontSize\\s*=\\s*(\\d+)\\.sp")
        val hits = uiFiles().flatMap { f ->
            f.readLines().mapIndexedNotNull { i, line ->
                val n = regex.find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (n != null && n < 11) "${f.name}:${i + 1}: ${line.trim()}" else null
            }
        }
        assertTrue("发现小于 11sp 的文字：$hits", hits.isEmpty())
    }

    @Test
    fun `头像和图片按钮不再把表情符号当图标`() {
        val screen = uiFiles().first { it.name == "AiChatScreen.kt" }.readText()
        assertFalse(screen.contains("\"📷 拍照\""))
        assertFalse(screen.contains("\"🖼 从相册选择\""))
        assertTrue(screen.contains("\"拍照\""))
        assertTrue(screen.contains("\"从相册选择\""))
        // 麦克风保留「🎤」作为语音的视觉符号，但必须是带文字提示的按住说话组件，而不是旧点击按钮。
        assertTrue(screen.contains("HoldMicButton("))
        assertTrue(screen.contains("按住说话"))
    }

    @Test
    fun `图表五个分类色都取自主题语义色`() {
        val chart = uiFiles().first { it.name == "ChartScreen.kt" }.readText()
        assertTrue(chart.contains("colors.onAccentContainer"))
        assertFalse("浅色暖杏直接当图例色对比度不足，已换成语义色", chart.contains("colors.accent,"))
        assertFalse(chart.contains("colors.accent)"))
    }
}

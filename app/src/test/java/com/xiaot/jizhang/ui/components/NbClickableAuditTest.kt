package com.xiaot.jizhang.ui.components

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 静态审查：全 App 的可点区域都必须走统一反馈入口（需求 18）。
 *
 * ==================== 为什么需要这种测试 ====================
 *
 * 用户的要求是「**所有按键**都要有音效和震动」。全 App 有一百多处可点的地方，
 * 这种事靠人工检查是**必然要漏**的 —— 第一版就漏了几乎全部，
 * 只有数字键盘有声音，别的按钮全是哑的，而所有测试还是绿的。
 *
 * 所以这里换个思路：不去逐个点按钮，而是**直接把这条规矩变成一条测试**。
 * 扫一遍源码，只要 `ui/` 下还出现裸的 `.clickable(` 就失败。
 *
 * 这样做的价值：
 *  - 以后新写的按钮如果忘了用 nbClickable，**测试当场就会红**
 *  - 不需要人去记住"要加反馈"这件事
 *  - 整个检查跑在电脑上，不需要插手机
 */
class NbClickableAuditTest {

    /** 唯一允许出现裸 clickable 的文件：它自己就是那层封装 */
    private val allowed = setOf("NbClickable.kt")

    private fun uiSourceRoot(): File {
        // Gradle 跑单元测试时工作目录是 app/，但为了稳一点，
        // 从工作目录往上找，直到看见 src/main/java/com/xiaot/jizhang 为止
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        while (dir != null) {
            val candidate = File(dir, "src/main/java/com/xiaot/jizhang")
            if (candidate.isDirectory) return candidate
            dir = dir.parentFile
        }
        error("找不到源码目录，工作目录是 ${System.getProperty("user.dir")}")
    }

    private fun uiFiles(): List<File> {
        val ui = File(uiSourceRoot(), "ui")
        assertTrue("ui 目录不存在：${ui.absolutePath}", ui.isDirectory)
        return ui.walkTopDown()
            .filter { it.isFile && it.name.endsWith(".kt") }
            .toList()
    }

    @Test
    fun `ui 目录下不允许出现裸的 clickable`() {
        val offenders = mutableListOf<String>()
        uiFiles().forEach { f ->
            if (f.name in allowed) return@forEach
            f.readLines().forEachIndexed { i, line ->
                // 跳过注释行，不然文档里提到 .clickable 也会被误判
                val trimmed = line.trim()
                if (trimmed.startsWith("//") || trimmed.startsWith("*")) return@forEachIndexed
                // 注意：这里只找带点号的 `.clickable`，
                // 所以 `Modifier.clickable {`（尾随 lambda 不写括号）也逃不掉
                if (line.contains(".clickable") || line.contains(".combinedClickable")) {
                    offenders.add("${f.name}:${i + 1}  ${trimmed.take(100)}")
                }
            }
        }
        assertEquals(
            "这些地方绕过了统一反馈，点了不会有声音和震动。请把 .clickable 换成 .nbClickable：\n" +
                offenders.joinToString("\n"),
            0,
            offenders.size
        )
    }

    @Test
    fun `ui 目录下不允许出现裸的 Material TextButton`() {
        val offenders = mutableListOf<String>()
        uiFiles().forEach { f ->
            if (f.name in allowed) return@forEach
            f.readLines().forEachIndexed { i, line ->
                val trimmed = line.trim()
                if (trimmed.startsWith("//") || trimmed.startsWith("*")) return@forEachIndexed
                if (Regex("(?<![A-Za-z])TextButton\\(").containsMatchIn(line)) {
                    offenders.add("${f.name}:${i + 1}  ${trimmed.take(100)}")
                }
            }
        }
        assertEquals(
            "弹窗按钮请用 NbTextButton，否则对话框里的按钮点了没反馈：\n" +
                offenders.joinToString("\n"),
            0,
            offenders.size
        )
    }

    @Test
    fun `封装本身确实存在`() {
        val root = uiSourceRoot()
        assertTrue(
            "NbClickable.kt 不见了",
            File(root, "ui/components/NbClickable.kt").isFile
        )
    }

    @Test
    fun `覆盖到的界面文件数量是合理的`() {
        // 防止"源码目录找错了所以一个文件都没扫到"这种假绿
        val count = uiFiles().size
        assertTrue("只扫到 $count 个界面文件，八成是路径找错了", count >= 15)
    }

    @Test
    fun `主源码里确实用上了 nbClickable`() {
        var hits = 0
        uiFiles().forEach { f ->
            if (f.name in allowed) return@forEach
            val text = f.readText()
            hits += Regex("\\.nbClickable").findAll(text).count()
            hits += Regex("\\.nbCombinedClickable").findAll(text).count()
        }
        assertTrue("一处 nbClickable 都没用上，肯定不对（扫到 $hits 处）", hits >= 50)
    }
}

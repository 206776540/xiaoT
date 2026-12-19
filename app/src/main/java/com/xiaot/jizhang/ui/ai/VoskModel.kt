package com.xiaot.jizhang.ui.ai

import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * 离线中文语音模型（Vosk 小模型 vosk-model-small-cn-0.22，Apache-2.0）的安装与校验。
 *
 * 模型 zip 约 44 MB，随安装包放在 assets/vosk/ 里；第一次点麦克风时才解压到 App 自己的
 * filesDir/vosk/ 下（不需要任何存储权限）。以后再打开就只查一下文件在不在，不用重新解压。
 *
 * 【为什么要自己解压，不用 Vosk 自带的 StorageService？】
 * 自带的工具把「解压」和「加载」绑在一起，出错时很难分清是哪一步；自己解压可以先解到临时目录、
 * 逐个核对 14 个文件的大小，全对再改名成正式目录——中途杀掉 App 也不会留下"看起来装好了"的半成品。
 */
object VoskModel {
    /** 打进安装包的模型压缩包（相对 assets 的路径） */
    const val ASSET_ZIP = "vosk/vosk-model-small-cn-0.22.zip"

    /** 解压后的模型目录名（zip 里最外层就是这个名字） */
    const val DIR_NAME = "vosk-model-small-cn-0.22"

    /** Vosk 小中文模型要求 16kHz 单声道 16bit PCM 音频 */
    const val SAMPLE_RATE = 16000

    private const val PREFIX = "$DIR_NAME/"

    /**
     * 解压后应该有的全部 14 个文件：相对模型目录的路径 → 字节数。
     * 数字来自官方 zip（含 1 个 0 字节的 online_cmvn.conf），用来判断模型是否完整。
     */
    val FILES: Map<String, Long> = linkedMapOf(
        "README" to 82L,
        "am/final.mdl" to 15901896L,
        "conf/mfcc.conf" to 153L,
        "conf/model.conf" to 289L,
        "graph/Gr.fst" to 26082259L,
        "graph/HCLr.fst" to 16158762L,
        "graph/disambig_tid.int" to 234L,
        "graph/phones/word_boundary.int" to 7161L,
        "ivector/final.dubm" to 168048L,
        "ivector/final.ie" to 9927287L,
        "ivector/final.mat" to 44975L,
        "ivector/global_cmvn.stats" to 1090L,
        "ivector/online_cmvn.conf" to 0L,
        "ivector/splice.conf" to 35L
    )

    /** 解压后模型占多少字节（约 65 MB） */
    val TOTAL_BYTES: Long = FILES.values.sum()

    /** 模型正式目录：filesDir/vosk/vosk-model-small-cn-0.22 */
    fun modelDir(filesRoot: File): File = File(File(filesRoot, "vosk"), DIR_NAME)

    /** 模型目录里的文件是不是都齐了、大小对不对（只查 14 个文件的长度，很快） */
    fun isComplete(dir: File): Boolean = FILES.all { (rel, size) ->
        val f = File(dir, rel)
        f.isFile && f.length() == size
    }

    /**
     * 把模型 zip 流解压到 filesRoot/vosk/ 下，返回模型目录。
     * 已经完整装过就直接返回，不重复解压；解压到一半出错会把临时目录清掉并抛 IOException。
     */
    @Throws(IOException::class)
    fun install(zip: InputStream, filesRoot: File): File {
        val target = modelDir(filesRoot)
        if (isComplete(target)) return target
        val parent = target.parentFile ?: throw IOException("没有模型目录")
        if (!parent.isDirectory && !parent.mkdirs()) throw IOException("无法创建模型目录")
        val work = File(parent, "$DIR_NAME.tmp")
        work.deleteRecursively()
        if (!work.mkdirs()) throw IOException("无法创建临时目录")
        try {
            val root = work.canonicalPath + File.separator
            ZipInputStream(BufferedInputStream(zip)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val name = entry.name.replace('\\', '/').trimStart('/')
                    val rel = if (name.startsWith(PREFIX)) name.removePrefix(PREFIX) else name
                    val expected = FILES[rel]
                    if (!entry.isDirectory && expected != null) {
                        val out = File(work, rel)
                        if (!out.canonicalPath.startsWith(root)) throw IOException("模型压缩包里有非法路径")
                        val dir = out.parentFile
                        if (dir != null && !dir.isDirectory && !dir.mkdirs()) throw IOException("无法创建目录 ${dir.name}")
                        FileOutputStream(out).use { fos -> zis.copyTo(fos) }
                        if (out.length() != expected) throw IOException("模型文件不完整：$rel")
                    }
                    zis.closeEntry()
                }
            }
            if (!isComplete(work)) throw IOException("离线语音模型不完整")
            target.deleteRecursively()
            if (!work.renameTo(target)) throw IOException("无法把模型移到最终目录")
            return target
        } catch (e: Throwable) {
            work.deleteRecursively()
            throw if (e is IOException) e else IOException("解压离线语音模型失败", e)
        }
    }
}

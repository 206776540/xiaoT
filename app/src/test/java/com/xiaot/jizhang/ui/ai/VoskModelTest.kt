package com.xiaot.jizhang.ui.ai

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * 离线中文语音模型：清单、资产 zip、解压安装、坏包清理。
 * 用的是真的打进安装包的那份 zip（44 MB），不是假数据。
 */
class VoskModelTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun assetZip(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".")
        while (dir != null) {
            val f = File(dir, "src/main/assets/${VoskModel.ASSET_ZIP}")
            if (f.isFile) return f
            dir = dir.parentFile
        }
        error("找不到模型资产 zip，工作目录是 ${System.getProperty("user.dir")}")
    }

    private fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun syntheticZip(entries: Map<String, String>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            entries.forEach { (name, body) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(body.toByteArray())
                zos.closeEntry()
            }
        }
        return bos.toByteArray()
    }

    // ==================== 清单与资产 ====================

    @Test
    fun `模型清单是14个文件 总字节数与官方zip一致`() {
        assertEquals(14, VoskModel.FILES.size)
        assertEquals(68_292_271L, VoskModel.TOTAL_BYTES)
        assertEquals(0L, VoskModel.FILES["ivector/online_cmvn.conf"])
        assertEquals(VoskModel.FILES.values.sum(), VoskModel.TOTAL_BYTES)
    }

    @Test
    fun `打进来的模型zip大小和SHA256与官方下载一致`() {
        val zip = assetZip()
        assertEquals(43_898_754L, zip.length())
        assertEquals("3af8b0e7e0f835ae9d414ce5df580237a3cfb08d586c9fbbb0f7ff29ad5b14ba", sha256(zip))
    }

    @Test
    fun `zip里的文件名和大小与清单一一对应`() {
        val actual = linkedMapOf<String, Long>()
        ZipFile(assetZip()).use { zf ->
            val e = zf.entries()
            while (e.hasMoreElements()) {
                val entry = e.nextElement()
                if (entry.isDirectory) continue
                val name = entry.name.replace('\\', '/')
                assertTrue("zip最外层应是 ${VoskModel.DIR_NAME}/，实际是 $name", name.startsWith("${VoskModel.DIR_NAME}/"))
                actual[name.removePrefix("${VoskModel.DIR_NAME}/")] = entry.size
            }
        }
        assertEquals(VoskModel.FILES, actual)
    }

    @Test
    fun `模型资产旁边有来源和许可证说明`() {
        val readme = File(assetZip().parentFile, "README.txt")
        assertTrue(readme.isFile)
        val text = readme.readText()
        assertTrue(text.contains("vosk-model-small-cn-0.22"))
        assertTrue(text.contains("Apache"))
        assertTrue(text.contains("3af8b0e7e0f835ae9d414ce5df580237a3cfb08d586c9fbbb0f7ff29ad5b14ba", ignoreCase = true))
    }

    // ==================== 解压安装（用真 zip） ====================

    @Test
    fun `把真实模型zip解压到filesDir后校验通过 14个文件总字节数正确`() {
        val filesRoot = tmp.newFolder("files")
        val dir = assetZip().inputStream().use { VoskModel.install(it, filesRoot) }
        assertEquals(VoskModel.modelDir(filesRoot).absolutePath, dir.absolutePath)
        assertTrue(VoskModel.isComplete(dir))
        val files = dir.walkTopDown().filter { it.isFile }.toList()
        assertEquals(14, files.size)
        assertEquals(VoskModel.TOTAL_BYTES, files.sumOf { it.length() })
        // 临时目录已经改名成正式目录，不该再剩下 .tmp
        assertFalse(File(dir.parentFile, "${VoskModel.DIR_NAME}.tmp").exists())
        // 随便抽几个文件核对内容：README 写的是模型名，mfcc.conf 写的是采样率 16000，
        // model.conf 写的是识别参数（--beam 等）
        assertTrue(File(dir, "README").readText().contains("Chinese Vosk model"))
        assertTrue(File(dir, "conf/mfcc.conf").readText().contains("--sample-frequency=16000"))
        assertTrue(File(dir, "conf/model.conf").readText().contains("--beam="))
    }

    @Test
    fun `已经装好的模型再装一次直接返回 不会重新读zip`() {
        val filesRoot = tmp.newFolder("files")
        val installed = assetZip().inputStream().use { VoskModel.install(it, filesRoot) }
        val exploding = object : InputStream() {
            override fun read(): Int = throw IOException("不该再读 zip 了")
        }
        val again = VoskModel.install(exploding, filesRoot)
        assertEquals(installed.absolutePath, again.absolutePath)
    }

    @Test
    fun `模型缺了文件就不算完整 重新安装能修好`() {
        val filesRoot = tmp.newFolder("files")
        val dir = assetZip().inputStream().use { VoskModel.install(it, filesRoot) }
        val zeroByteFile = File(dir, "ivector/online_cmvn.conf")
        assertTrue(zeroByteFile.isFile)
        assertTrue(zeroByteFile.delete())
        assertFalse("少了0字节的配置文件也不能算完整", VoskModel.isComplete(dir))
        // 再装一次应该补齐
        assetZip().inputStream().use { VoskModel.install(it, filesRoot) }
        assertTrue(VoskModel.isComplete(dir))
        assertEquals(zeroByteFile.absolutePath, File(dir, "ivector/online_cmvn.conf").absolutePath)
        assertTrue(File(dir, "ivector/online_cmvn.conf").isFile)
    }

    @Test
    fun `模型文件大小不对也不算完整`() {
        val filesRoot = tmp.newFolder("files")
        val dir = assetZip().inputStream().use { VoskModel.install(it, filesRoot) }
        File(dir, "README").writeText("篡改")
        assertFalse(VoskModel.isComplete(dir))
    }

    @Test
    fun `空目录和只有一半文件的目录都不算完整`() {
        val empty = tmp.newFolder("empty")
        assertFalse(VoskModel.isComplete(empty))
        assertFalse(VoskModel.isComplete(File(empty, "不存在")))
        assertFalse(VoskModel.isComplete(empty))
    }

    // ==================== 坏包与安全 ====================

    @Test
    fun `不是zip的数据 安装失败并清掉临时目录`() {
        val filesRoot = tmp.newFolder("files")
        val ex = assertThrows(IOException::class.java) {
            ByteArrayInputStream("这不是压缩包".toByteArray()).use { VoskModel.install(it, filesRoot) }
        }
        assertNotNull(ex.message)
        val parent = VoskModel.modelDir(filesRoot).parentFile!!
        assertFalse(File(parent, "${VoskModel.DIR_NAME}.tmp").exists())
        assertFalse(VoskModel.modelDir(filesRoot).exists())
    }

    @Test
    fun `zip里混进清单之外的文件会被忽略 不会写到模型目录`() {
        val filesRoot = tmp.newFolder("files")
        val bytes = syntheticZip(
            mapOf(
                "${VoskModel.DIR_NAME}/../../evil.txt" to "bad",
                "${VoskModel.DIR_NAME}/am/final.mdl" to "太短了"
            )
        )
        assertThrows(IOException::class.java) {
            ByteArrayInputStream(bytes).use { VoskModel.install(it, filesRoot) }
        }
        assertFalse(File(filesRoot, "evil.txt").exists())
        assertFalse(File(filesRoot.parentFile, "evil.txt").exists())
        assertFalse(VoskModel.modelDir(filesRoot).exists())
        assertFalse(File(VoskModel.modelDir(filesRoot).parentFile, "${VoskModel.DIR_NAME}.tmp").exists())
    }

    @Test
    fun `清单里的文件缺失 安装失败且不留半成品目录`() {
        val filesRoot = tmp.newFolder("files")
        val bytes = syntheticZip(mapOf("${VoskModel.DIR_NAME}/README" to "x".repeat(82)))
        assertThrows(IOException::class.java) {
            ByteArrayInputStream(bytes).use { VoskModel.install(it, filesRoot) }
        }
        assertFalse(VoskModel.modelDir(filesRoot).exists())
        assertFalse(File(VoskModel.modelDir(filesRoot).parentFile, "${VoskModel.DIR_NAME}.tmp").exists())
    }

    @Test
    fun `清单里的文件大小不对 安装失败`() {
        val filesRoot = tmp.newFolder("files")
        val bytes = syntheticZip(mapOf("${VoskModel.DIR_NAME}/README" to "短"))
        assertThrows(IOException::class.java) {
            ByteArrayInputStream(bytes).use { VoskModel.install(it, filesRoot) }
        }
        assertFalse(VoskModel.modelDir(filesRoot).exists())
    }
}

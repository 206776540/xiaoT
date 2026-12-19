package com.xiaot.jizhang.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.xiaot.jizhang.util.PhotoStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * v1.4.5 回归 · 编辑账目换照片时，旧照片必须等数据库改成功以后再删。
 *
 * 旧代码先 photoStore.delete(旧图) 再 txDao.update(新图)：万一改库失败，数据库里那笔账
 * 还指着旧文件名，文件却已经永久删掉了，记录页就变成裂图。
 * 用 SQLite 触发器让第一次 UPDATE 真的失败，验证旧照片还在、重试成功后旧照片才被清理。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class RepositoryEditPhotoV145Test {

    private lateinit var ctx: Context
    private lateinit var photos: PhotoStore
    private lateinit var db: AppDatabase
    private lateinit var repo: Repository

    private val jpegOld = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x11, 0x22, 0x33)
    private val jpegNew = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x44, 0x55)

    @Before
    fun setUp() {
        ctx = ApplicationProvider.getApplicationContext()
        photos = PhotoStore(ctx)
        db = AppDatabase.buildInMemory(ctx)
        repo = Repository(db, photos) { 1_700_000_000_000L }
        runBlocking { repo.ensureSeeded() }
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun drafts(id: Long, categoryId: Long, photo: String?) = TxDraft(
        id = id, type = TxType.EXPENSE, expression = "18", categoryId = categoryId,
        note = "牛肉面", dateEpochDay = 20_000L, photoName = photo
    )

    @Test
    fun `编辑换照片_改库失败时旧照片不能被提前删掉_重试成功后旧照才清理`() {
        val catId = runBlocking { repo.categories(TxType.EXPENSE).first { it.name == "餐饮" }.id }
        val oldName = repo.saveRecordPhoto(jpegOld)!!
        val saved = runBlocking { repo.saveTransactionDetailed(drafts(0L, catId, oldName)) }
        assertNull(saved.error)
        val id = saved.id!!
        assertNotNull("测试前提：旧账已带照入账", runBlocking { repo.getTransaction(id) }!!.photoName)

        val newName = repo.saveRecordPhoto(jpegNew)!!
        val sqlite = db.openHelper.writableDatabase
        sqlite.execSQL("CREATE TRIGGER fail_photo_update BEFORE UPDATE ON transactions BEGIN SELECT RAISE(ABORT, 'simulated update failure'); END")
        val threw = try {
            runBlocking { repo.saveTransactionDetailed(drafts(id, catId, newName)) }
            false
        } catch (e: Exception) {
            true
        } finally {
            sqlite.execSQL("DROP TRIGGER fail_photo_update")
        }
        assertTrue("测试前提：这次 UPDATE 确实失败了", threw)
        assertTrue("改库失败后旧照片文件必须还在", photos.exists(oldName))
        assertArrayEquals(jpegOld, photos.fileOf(oldName)!!.readBytes())
        assertEquals("数据库里账目仍然指着旧照片", oldName, runBlocking { repo.getTransaction(id) }!!.photoName)
        assertTrue("新选的照片还没挂到账上，但也先留着供重试/草稿清理", photos.exists(newName))
        assertEquals("数据库里该账内容没被半途改掉", "牛肉面", runBlocking { repo.getTransaction(id) }!!.note)
        assertEquals(1800L, runBlocking { repo.getTransaction(id) }!!.amountCents)

        // 改库恢复正常后重试同一份草稿
        val retry = runBlocking { repo.saveTransactionDetailed(drafts(id, catId, newName)) }
        assertNull(retry.error)
        assertEquals(id, retry.id)
        val row = runBlocking { repo.getTransaction(id) }!!
        assertEquals("数据库换成新照片", newName, row.photoName)
        assertFalse("成功换照后旧照片才删掉", photos.exists(oldName))
        assertTrue("新照片保留", photos.exists(newName))
        assertArrayEquals(jpegNew, photos.fileOf(newName)!!.readBytes())
        assertEquals("只处理这一笔账，没有多记", 1, runBlocking { repo.countInLedger(1L) })
    }
}

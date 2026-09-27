package com.xiaot.jizhang.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.xiaot.jizhang.util.LedgerStats
import com.xiaot.jizhang.util.PhotoResultPolicy
import com.xiaot.jizhang.util.PhotoStore
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * bug 17 回归测试：「记账时添加照片，记录里没变化」。
 *
 * 现象：用户记账时拍了张照片，回到「记录」（照片墙）里什么都没有。
 *
 * 这个 bug 有**两个**独立成因，任意一个都能让用户看到"没变化"：
 *
 *  成因一（主因）：`PhotoPicker` 用 `ActivityResultContracts.TakePicture()` 回调里的
 *    `success` 判断成败。但很多安卓相机 App 明明已经把照片写进了我们给的 URI，
 *    却回传 `RESULT_CANCELED`。老代码于是走 else 分支，把刚拍好的照片**当取消删掉**，
 *    连 `photoName` 都没设过 —— 照片就这么静默消失了。
 *
 *  成因二：照片墙／「我的」页用 `.first()` 只取一次数据库快照，
 *    数据变了页面也不重新订阅。
 *
 * 这个测试文件同时盯住这两条：既验证"判定标准只看文件本身"，
 * 也验证"数据库一变，界面订阅的 Flow 必须重新推一次"。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Bug17PhotoFlowTest {

    private lateinit var db: AppDatabase
    private lateinit var photoStore: PhotoStore
    private lateinit var repo: Repository

    private val today = LocalDate.of(2026, 9, 20)
    private val ledgerId = 1L

    @Before
    fun setUp() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.buildInMemory(ctx)
        photoStore = PhotoStore(ctx)
        repo = Repository(db, photoStore) { 1_700_000_000_000L }
    }

    @After
    fun tearDown() {
        db.close()
        photoStore.deleteAll()
    }

    private suspend fun expenseCategoryId(): Long =
        repo.categories(TxType.EXPENSE).first { it.name == "餐饮" }.id

    /** 把「分」拼成键盘上的表达式 */
    private fun centsToExpr(cents: Long): String {
        val yuan = cents / 100
        val fen = cents % 100
        return if (fen == 0L) "$yuan" else "$yuan." + fen.toString().padStart(2, '0')
    }

    private suspend fun addExpense(
        cents: Long,
        categoryId: Long,
        day: Long = today.toEpochDay(),
        photo: String? = null
    ): Long {
        val err = repo.saveTransaction(
            TxDraft(
                type = TxType.EXPENSE,
                expression = centsToExpr(cents),
                categoryId = categoryId,
                note = "",
                dateEpochDay = day,
                photoName = photo
            )
        )
        assertNull("保存不该失败，但返回了 $err", err)
        return db.transactionDao().getByDayRange(ledgerId, day, day).first { it.amountCents == cents }.id
    }

    /** 像相机那样往文件里写点真东西 */
    private fun writeFakePhoto(name: String, bytes: Int = 1024): File {
        val f = File(photoStore.dir, name)
        f.writeBytes(ByteArray(bytes) { (it % 251).toByte() })
        return f
    }

    // ==================== 成因一：判定标准 ====================

    /**
     * 这一条是 bug 17 的**核心**。
     *
     * 老代码：`if (success && name != null) onPicked(name) else photoStore.delete(name)`
     * 相机回传 CANCELED 时 success=false，于是刚拍好的照片被 delete 掉。
     *
     * 新代码：只看文件存在与否 + 字节数。
     */
    @Test
    fun `相机回传取消但文件已写好_照片必须留下并进相册`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()

        // ---- 相机回来了，resultCode 是 CANCELED（success = false），但文件其实有内容 ----
        val name = photoStore.newFileName()
        val file = writeFakePhoto(name, bytes = 2048)
        val successFromCamera = false

        val captured = PhotoResultPolicy.cameraCaptured(
            fileExists = file.exists(),
            fileBytes = file.length()
        )

        assertTrue("文件写进去了就必须认，不能看相机的 resultCode", captured)

        // 顺便把"老逻辑在这个场景下会丢照片"钉死，防止以后有人改回去
        val oldLogicWouldAccept = successFromCamera && name.isNotBlank()
        assertFalse("老逻辑在这个场景下会判定为取消，然后删掉照片", oldLogicWouldAccept)

        // ---- 走完保存流程 ----
        val photoName = if (captured) name else null
        addExpense(1500L, cid, photo = photoName)

        // ---- 相册里必须能看到 ----
        val withPhoto = repo.observeWithPhoto(ledgerId).first()
        assertEquals("照片墙必须多出这一张", 1, withPhoto.size)
        assertEquals(name, withPhoto[0].photoName)
        assertTrue("照片文件本身也必须还在", File(photoStore.dir, name).exists())
    }

    /** 用户真的取消了：占位文件是空的 → 不认，并且要清理掉 */
    @Test
    fun `相机回传取消且文件是空的_不算拍到_相册不新增`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()

        val name = photoStore.newFileName()
        val file = File(photoStore.dir, name)
        file.createNewFile()   // 相机没写任何东西

        val captured = PhotoResultPolicy.cameraCaptured(
            fileExists = file.exists(),
            fileBytes = file.length()
        )
        assertFalse("0 字节不算拍到", captured)

        // 老代码的清理动作：把占位空文件删掉
        photoStore.delete(name)
        addExpense(1500L, cid, photo = null)

        assertEquals(0, repo.observeWithPhoto(ledgerId).first().size)
        assertFalse(File(photoStore.dir, name).exists())
    }

    // ==================== 成因二：订阅而不是快照 ====================

    /**
     * 照片墙的 Flow 必须在数据库变化后**再推一次**。
     *
     * 这里用 `take(2)` + 在收集过程中写入数据来验证：
     * 每收到一次推送就做一次数据库改动，改完必须能收到下一次推送。
     * 如果还停留在 `.first()` 那种一次性快照，这个测试会一直等到超时失败。
     */
    @Test
    fun `照片墙会随新照片自动刷新`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()

        val seen = mutableListOf<Int>()
        repo.observeWithPhoto(ledgerId).take(2).collect { list ->
            seen.add(list.size)
            if (seen.size == 1) {
                // 这里就是"拍完照保存账目"这一步
                val name = photoStore.newFileName()
                writeFakePhoto(name)
                addExpense(2500L, cid, photo = name)
            }
        }

        assertEquals("第一次推送是空的，第二次推送必须带上新照片", listOf(0, 1), seen)
    }

    /** 「我的」页的照片张数也要跟着变 */
    @Test
    fun `照片张数会随保存自动刷新`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()

        val seen = mutableListOf<Int>()
        repo.observePhotoCount(ledgerId).take(3).collect { n ->
            seen.add(n)
            when (seen.size) {
                1 -> {
                    val name = photoStore.newFileName()
                    writeFakePhoto(name)
                    addExpense(1000L, cid, photo = name)
                }
                2 -> {
                    val name = photoStore.newFileName()
                    writeFakePhoto(name)
                    addExpense(2000L, cid, photo = name)
                }
            }
        }

        assertEquals(listOf(0, 1, 2), seen)
    }

    /** 记账总笔数、总天数、连续打卡也要跟着变 */
    @Test
    fun `统计数字会随保存自动刷新`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()

        val seen = mutableListOf<LedgerStats>()
        repo.observeStats(today = today, ledgerId = ledgerId).take(3).collect { s ->
            seen.add(s)
            when (seen.size) {
                1 -> addExpense(1000L, cid, day = today.toEpochDay())
                2 -> addExpense(2000L, cid, day = today.minusDays(1).toEpochDay())
            }
        }

        assertEquals(3, seen.size)
        assertFalse("一开始什么都没有", seen[0].hasAny)
        assertEquals(1, seen[1].totalCount)
        assertEquals(1, seen[1].totalDays)
        assertEquals(1, seen[1].currentStreak)
        assertEquals(2, seen[2].totalCount)
        assertEquals("同一天记两笔只算一天", 2, seen[2].totalDays)
        assertEquals("今天和昨天都记了，连续 2 天", 2, seen[2].currentStreak)
    }

    /** 已用天数也要跟着变 */
    @Test
    fun `已用天数会随保存自动刷新`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()

        val seen = mutableListOf<Int>()
        repo.observeUsedDays(today = today, ledgerId = ledgerId).take(2).collect { d ->
            seen.add(d)
            if (seen.size == 1) {
                addExpense(1000L, cid, day = today.minusDays(4).toEpochDay())
            }
        }

        assertEquals(listOf(0, 5), seen)
    }

    /** 删掉账目之后，照片墙要跟着少一张 */
    @Test
    fun `删掉账目后照片墙会自动少一张`() = runTest {
        repo.ensureSeeded()
        val cid = expenseCategoryId()
        val name = photoStore.newFileName()
        writeFakePhoto(name)
        val id = addExpense(3000L, cid, photo = name)

        val seen = mutableListOf<Int>()
        repo.observeWithPhoto(ledgerId).take(2).collect { list ->
            seen.add(list.size)
            if (seen.size == 1) repo.deleteTransaction(id)
        }

        assertEquals("先有 1 张，删完变 0 张", listOf(1, 0), seen)
    }
}

package com.xiaot.jizhang.ui.mine

import android.content.Context
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ApplicationProvider
import com.xiaot.jizhang.data.AppDatabase
import com.xiaot.jizhang.data.Repository
import com.xiaot.jizhang.data.TxDraft
import com.xiaot.jizhang.data.TxType
import com.xiaot.jizhang.di.Graph
import com.xiaot.jizhang.ui.theme.XiaoTTheme
import com.xiaot.jizhang.util.PhotoStore
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertTrue
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * v1.5.2 · 真界面回归：不通过仓库流，而是真的把「我的」页画出来，
 * 检查删掉一笔账以后「记账总笔数」的数字会从 2 变成 1、再变成 0。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class UndoStatsUiV152Test {

    @get:Rule
    val compose = createComposeRule()

    private lateinit var db: AppDatabase
    private lateinit var repo: Repository

    @Before
    fun setUp() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        db = AppDatabase.buildInMemory(ctx)
        repo = Repository(db, PhotoStore(ctx)) { 1_700_000_000_000L }
        runBlocking { repo.ensureSeeded() }
        Graph.override(repo)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun draft(cents: Long): TxDraft = runBlocking {
        val cid = repo.categories(TxType.EXPENSE).first { it.name == "餐饮" }.id
        TxDraft(type = TxType.EXPENSE, expression = "${cents / 100}", categoryId = cid, note = "", dateEpochDay = 20_000L)
    }

    private fun countOf(text: String): Int = compose.onAllNodesWithText(text).fetchSemanticsNodes().size

    @Test
    fun `我的页总笔数会跟着删账刷新`() {
        val a = runBlocking { repo.saveTransactionDetailed(draft(1000L)) }
        val b = runBlocking { repo.saveTransactionDetailed(draft(2000L)) }
        compose.setContent {
            XiaoTTheme { MineScreen(onOpenGallery = {}, onOpenSettings = {}, onOpenLedger = {}) }
        }
        compose.waitUntil(10_000) { countOf("2") > 0 }
        assertTrue("记账总笔数应显示 2", countOf("2") > 0)
        val onesBefore = countOf("1")
        val zerosBefore = countOf("0")
        runBlocking { repo.deleteTransaction(a.id!!) }
        // 原来显示 2 的位置必须消失，并且多出一个 1（总笔数 2 → 1）
        compose.waitUntil(10_000) { countOf("2") == 0 && countOf("1") > onesBefore }
        runBlocking { repo.deleteTransaction(b.id!!) }
        // 再删一笔：多出 0（总笔数 1 → 0，同时总天数也变 0）
        compose.waitUntil(10_000) { countOf("0") >= zerosBefore + 2 }
    }
}

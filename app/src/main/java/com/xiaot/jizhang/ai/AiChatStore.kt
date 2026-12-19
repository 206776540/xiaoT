package com.xiaot.jizhang.ai

import com.xiaot.jizhang.data.TxType
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 一次对话里需要「记住」的东西：气泡、草稿批次、最近一次可以重试的原话。
 *
 * 不包含「正在等 AI 回复」「正在入账」这类临时状态——App 被杀掉时它们本来就不该留着。
 */
data class AiChatSnapshot(
    val messages: List<AiChatMessage> = emptyList(),
    val batches: List<AiBatch> = emptyList(),
    val retryText: String? = null,
    val retryImageName: String? = null
)

/**
 * 聊天记录的存放口（v1.4.2）。
 *
 * 做成接口是为了测试时可以换成假的；不传就是 [NoAiChatStore]（什么都不存）。
 */
interface AiChatStore {
    /** 读出上次的聊天记录；没有记录、文件坏了都返回空快照，绝不抛错 */
    suspend fun load(): AiChatSnapshot

    /** 整体覆盖保存当前聊天记录 */
    suspend fun save(snapshot: AiChatSnapshot)

    /** 清掉全部聊天记录（连聊天图片一起） */
    suspend fun clear()
}

/** 什么都不存的实现：只关心对话逻辑的测试用它，界面永远不会用到它 */
object NoAiChatStore : AiChatStore {
    override suspend fun load(): AiChatSnapshot = AiChatSnapshot()
    override suspend fun save(snapshot: AiChatSnapshot) {}
    override suspend fun clear() {}
}

/**
 * 把聊天记录存成 App 私有目录下的一个 json 文件（默认 filesDir/ai_chat/chat.json）。
 *
 * 【为什么用文件不用数据库】聊天记录只是「界面状态」，不是账目：
 * - 不用改数据库结构、不用写迁移，出问题也不会碰坏账本
 * - 整体覆盖写：先写临时文件再改名，写到一半被杀掉也不会留下半个 json
 * - 文件不存在、内容坏了 → 当成「没有聊天记录」，App 照常能用
 *
 * 注意：这里不存 API Key（Key 在设置表里），只存对话内容和草稿。
 */
class FileAiChatStore(
    private val file: File,
    private val images: ChatImageStore? = null
) : AiChatStore {

    override suspend fun load(): AiChatSnapshot {
        return try {
            if (!file.isFile) return AiChatSnapshot()
            val text = file.readText(Charsets.UTF_8)
            if (text.isBlank()) return AiChatSnapshot()
            decode(text)
        } catch (e: Exception) {
            // 文件读不了 / 不是合法 json / 字段类型不对：都当作没有记录
            AiChatSnapshot()
        }
    }

    override suspend fun save(snapshot: AiChatSnapshot) {
        try {
            val dir = file.parentFile
            if (dir != null && !dir.exists()) dir.mkdirs()
            val text = encode(snapshot)
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(text, Charsets.UTF_8)
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                // 个别文件系统 rename 会失败：退回直接写
                file.writeText(text, Charsets.UTF_8)
                tmp.delete()
            }
        } catch (e: Exception) {
            // 存不了聊天记录不该影响记账本身
        }
    }

    override suspend fun clear() {
        try {
            if (file.exists()) file.delete()
        } catch (e: Exception) {
            // 忽略
        }
        try {
            images?.clear()
        } catch (e: Exception) {
            // 忽略
        }
    }

    companion object {
        /** 文件格式版本：以后改结构时用它判断老文件 */
        const val VERSION = 1

        /** 把快照写成 json 字符串 */
        fun encode(snapshot: AiChatSnapshot): String {
            val root = JSONObject()
            root.put("version", VERSION)
            snapshot.retryText?.let { root.put("retryText", it) }
            snapshot.retryImageName?.let { root.put("retryImageName", it) }

            val msgs = JSONArray()
            for (m in snapshot.messages) {
                val o = JSONObject()
                o.put("id", m.id)
                o.put("role", m.role.name)
                o.put("text", m.text)
                m.batchId?.let { o.put("batchId", it) }
                m.retryText?.let { o.put("retryText", it) }
                o.put("needsSettings", m.needsSettings)
                m.imageName?.let { o.put("imageName", it) }
                msgs.put(o)
            }
            root.put("messages", msgs)

            val batches = JSONArray()
            for (b in snapshot.batches) {
                val bo = JSONObject()
                bo.put("id", b.id)
                // v1.4.3：这一批对应的图片和 AI 判断的图片类型（重启后仍决定入账时存不存进「记录」）
                b.imageName?.let { bo.put("imageName", it) }
                b.imageKind?.let { bo.put("imageKind", it.name) }
                val items = JSONArray()
                for (it in b.items) {
                    val io = JSONObject()
                    io.put("id", it.id)
                    io.put("batchId", it.batchId)
                    it.type?.let { t -> io.put("type", t.name) }
                    it.amountCents?.let { a -> io.put("amountCents", a) }
                    it.categoryId?.let { c -> io.put("categoryId", c) }
                    io.put("categoryName", it.categoryName)
                    io.put("categoryEmoji", it.categoryEmoji)
                    io.put("categoryGuessed", it.categoryGuessed)
                    io.put("note", it.note)
                    it.dateEpochDay?.let { d -> io.put("dateEpochDay", d) }
                    it.dateIssue?.let { i -> io.put("dateIssue", i.name) }
                    io.put("status", it.status.name)
                    it.txId?.let { t -> io.put("txId", t) }
                    it.recordPhotoName?.let { p -> io.put("recordPhotoName", p) }
                    items.put(io)
                }
                bo.put("items", items)
                batches.put(bo)
            }
            root.put("batches", batches)
            return root.toString()
        }

        /** 把 json 字符串读回快照。解析不了就返回空快照；个别坏条目跳过，不拖垮整段对话 */
        fun decode(text: String): AiChatSnapshot {
            val root = try {
                JSONObject(text)
            } catch (e: Exception) {
                return AiChatSnapshot()
            }

            val messages = mutableListOf<AiChatMessage>()
            val marr = root.optJSONArray("messages") ?: JSONArray()
            for (i in 0 until marr.length()) {
                val o = marr.optJSONObject(i) ?: continue
                val id = o.longOrNull("id") ?: continue
                val role = enumOrNull<AiChatRole>(o.textOrNull("role")) ?: continue
                messages.add(
                    AiChatMessage(
                        id = id,
                        role = role,
                        text = o.textOrNull("text") ?: "",
                        batchId = o.longOrNull("batchId"),
                        retryText = o.textOrNull("retryText"),
                        needsSettings = o.optBoolean("needsSettings", false),
                        imageName = o.textOrNull("imageName")
                    )
                )
            }

            val batches = mutableListOf<AiBatch>()
            val barr = root.optJSONArray("batches") ?: JSONArray()
            for (i in 0 until barr.length()) {
                val bo = barr.optJSONObject(i) ?: continue
                val bid = bo.longOrNull("id") ?: continue
                val items = mutableListOf<DraftItem>()
                val iarr = bo.optJSONArray("items") ?: JSONArray()
                for (j in 0 until iarr.length()) {
                    val io = iarr.optJSONObject(j) ?: continue
                    val item = decodeItem(io, bid) ?: continue
                    items.add(item)
                }
                batches.add(
                    AiBatch(
                        id = bid,
                        items = items,
                        imageName = bo.textOrNull("imageName"),
                        imageKind = enumOrNull<AiImageKind>(bo.textOrNull("imageKind"))
                    )
                )
            }

            return AiChatSnapshot(
                messages = messages,
                batches = batches,
                retryText = root.textOrNull("retryText"),
                retryImageName = root.textOrNull("retryImageName")
            )
        }

        private fun decodeItem(o: JSONObject, batchId: Long): DraftItem? {
            val id = o.longOrNull("id") ?: return null
            val status = enumOrNull<DraftStatus>(o.textOrNull("status")) ?: return null
            val type: TxType? = enumOrNull<TxType>(o.textOrNull("type"))
            val issue: DateIssue? = enumOrNull<DateIssue>(o.textOrNull("dateIssue"))
            val emoji = o.textOrNull("categoryEmoji").orEmpty().ifBlank { "❓" }
            return DraftItem(
                id = id,
                batchId = batchId,
                type = type,
                amountCents = o.longOrNull("amountCents"),
                categoryId = o.longOrNull("categoryId"),
                categoryName = o.textOrNull("categoryName") ?: "",
                categoryEmoji = emoji,
                categoryGuessed = o.optBoolean("categoryGuessed", false),
                note = o.textOrNull("note") ?: "",
                dateEpochDay = o.longOrNull("dateEpochDay"),
                dateIssue = issue,
                status = status,
                txId = o.longOrNull("txId"),
                recordPhotoName = o.textOrNull("recordPhotoName")
            )
        }

        private inline fun <reified E : Enum<E>> enumOrNull(name: String?): E? {
            if (name == null) return null
            return try {
                enumValueOf<E>(name)
            } catch (e: Exception) {
                null
            }
        }

        /** json 里的 null / 不存在的字段 → null；空字符串 "" 仍然保留成 "" */
        private fun JSONObject.textOrNull(key: String): String? {
            if (!has(key) || isNull(key)) return null
            return runCatching { getString(key) }.getOrNull()
        }

        private fun JSONObject.longOrNull(key: String): Long? {
            if (!has(key) || isNull(key)) return null
            return runCatching { getLong(key) }.getOrNull()
        }
    }
}

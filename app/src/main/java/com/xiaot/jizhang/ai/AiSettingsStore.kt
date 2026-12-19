package com.xiaot.jizhang.ai

import com.xiaot.jizhang.data.Repository
import com.xiaot.jizhang.data.SettingsKeys

/**
 * AI 设置的读写（需求 19）。
 *
 * 存在原来的 settings 表里（key-value），所以**数据库版本仍是 v4，不用升级、不用迁移**。
 * 五个键：ai_provider / ai_base_url / ai_model / ai_api_key / ai_auto_record。
 */
class AiSettingsStore(private val repo: Repository) {

    /** 读配置。没存过的用默认值（DeepSeek 官方 deepseek-flash；Key 为空；自动记账关） */
    suspend fun load(): AiConfig {
        val stored = repo.getSetting(SettingsKeys.AI_PROVIDER)
        val provider = AiProvider.byId(stored) ?: AiProvider.DEEPSEEK
        val base = repo.getSetting(SettingsKeys.AI_BASE_URL) ?: provider.baseUrl
        val model = repo.getSetting(SettingsKeys.AI_MODEL) ?: provider.model
        val key = repo.getSetting(SettingsKeys.AI_API_KEY) ?: ""
        return AiConfig(providerId = provider.id, baseUrl = base, model = model, apiKey = key).normalized()
    }

    /**
     * 保存配置。保存前统一去空白；
     * 地址/模型名不合法时抛 [IllegalArgumentException]，不写进数据库。
     */
    suspend fun save(config: AiConfig) {
        val c = config.normalized()
        require(c.baseUrl.isNotBlank()) { "接口地址不能为空" }
        AiConfig.validateBaseUrl(c.baseUrl)?.let { throw IllegalArgumentException(it) }
        require(c.model.isNotBlank()) { "模型名不能为空" }
        val p = AiProvider.byId(c.providerId) ?: AiProvider.CUSTOM
        repo.putSetting(SettingsKeys.AI_PROVIDER, p.id)
        repo.putSetting(SettingsKeys.AI_BASE_URL, c.baseUrl)
        repo.putSetting(SettingsKeys.AI_MODEL, c.model)
        repo.putSetting(SettingsKeys.AI_API_KEY, c.apiKey)
    }

    /** 「自动记账」开关，默认关 */
    suspend fun autoRecord(): Boolean = repo.getBoolSetting(SettingsKeys.AI_AUTO_RECORD, false)

    suspend fun setAutoRecord(on: Boolean) {
        repo.putSetting(SettingsKeys.AI_AUTO_RECORD, on.toString())
    }
}

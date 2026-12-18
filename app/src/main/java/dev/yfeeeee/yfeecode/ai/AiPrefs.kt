// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode.ai

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** AI assistant prefs live in SharedPreferences "session". */
object AiPrefs {
    var enabled by mutableStateOf(true)
    var autoDownload by mutableStateOf(true)
    /** Off by default: many users have mobile data only. When on and there is no Wi-Fi, the UI asks before using mobile data. */
    var wifiOnly by mutableStateOf(false)
    /** Empty = use ModelCatalog.recommended. */
    var modelId by mutableStateOf("")
    /** The user deleted/cancelled the model by hand: auto-download must not fetch it again. */
    var userOptOut by mutableStateOf(false)
    /** The "a smarter model is available for your phone" offer was shown once (any answer closes it for good). */
    var upgradeOffered by mutableStateOf(false)
    /** Model source: false = on this phone, true = PC/server over local network (OpenAI-compatible). */
    var pcMode by mutableStateOf(false)
    var pcUrl by mutableStateOf("")
    var pcModel by mutableStateOf("")

    fun load(ctx: Context) {
        val sp = ctx.getSharedPreferences("session", Context.MODE_PRIVATE)
        enabled = sp.getBoolean("ai_enabled", true)
        autoDownload = sp.getBoolean("ai_auto_download", true)
        wifiOnly = sp.getBoolean("ai_wifi_only", false)
        modelId = sp.getString("ai_model_id", "") ?: ""
        userOptOut = sp.getBoolean("ai_opt_out", false)
        upgradeOffered = sp.getBoolean("ai_upgrade_offered", false)
        pcMode = sp.getBoolean("ai_pc_mode", false)
        pcUrl = sp.getString("ai_pc_url", "") ?: ""
        pcModel = sp.getString("ai_pc_model", "") ?: ""
    }

    fun save(ctx: Context) {
        ctx.getSharedPreferences("session", Context.MODE_PRIVATE).edit()
            .putBoolean("ai_enabled", enabled).putBoolean("ai_auto_download", autoDownload)
            .putBoolean("ai_wifi_only", wifiOnly).putString("ai_model_id", modelId)
            .putBoolean("ai_opt_out", userOptOut).putBoolean("ai_upgrade_offered", upgradeOffered)
            .putBoolean("ai_pc_mode", pcMode).putString("ai_pc_url", pcUrl).putString("ai_pc_model", pcModel).apply()
    }

    /**
     * Active model: from prefs if valid; otherwise the biggest model already on disk (an old install keeps its 1.5B and is never
     * switched silently to a bigger recommendation), otherwise the pick for this device.
     */
    fun selected(ctx: Context): ModelInfo {
        CustomModels.byId(ctx, modelId)?.let { return it }
        ModelCatalog.byId(modelId)?.let { return it }
        val ready = ModelManager.readyIds(ctx)
        ModelLogic.biggestReady(ModelCatalog.models.filter { it.id in ready }.associate { it.id to it.sizeBytes })
            ?.let { id -> ModelCatalog.byId(id)?.let { return it } }
        return ModelCatalog.recommended(ctx)
    }

    /** Writes the active model into prefs if it is empty while a model is on disk (call before any new download can finish). */
    fun pinActive(ctx: Context) {
        if (!ModelLogic.shouldPinActive(modelId, ModelManager.readyIds(ctx).isNotEmpty())) return
        modelId = selected(ctx).id
        save(ctx)
    }

    /** One-time offer: a smarter model than the active ready one exists for this phone (null = nothing to offer). */
    fun upgradeOffer(ctx: Context): ModelInfo? {
        if (upgradeOffered || !enabled || ModelManager.isDownloading()) return null
        val ready = ModelManager.readyIds(ctx)
        val active = selected(ctx)
        if (active.id !in ready) return null
        val rec = ModelCatalog.recommended(ctx, ready)
        return if (ModelLogic.shouldOfferUpgrade(active.paramsB, rec.paramsB, rec.id in ready, upgradeOffered)) rec else null
    }
}

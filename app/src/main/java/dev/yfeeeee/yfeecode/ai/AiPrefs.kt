// YfeeCode — developer: @yfeeeee
package dev.yfeeeee.yfeecode.ai

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** AI assistant prefs live in SharedPreferences "session" (like TypingFxPrefs). */
object AiPrefs {
    var enabled by mutableStateOf(true)
    var autoDownload by mutableStateOf(true)
    var wifiOnly by mutableStateOf(true)
    /** Empty = use ModelCatalog.recommended. */
    var modelId by mutableStateOf("")
    /** The user deleted/cancelled the model by hand: auto-download must not fetch it again. */
    var userOptOut by mutableStateOf(false)

    fun load(ctx: Context) {
        val sp = ctx.getSharedPreferences("session", Context.MODE_PRIVATE)
        enabled = sp.getBoolean("ai_enabled", true)
        autoDownload = sp.getBoolean("ai_auto_download", true)
        wifiOnly = sp.getBoolean("ai_wifi_only", true)
        modelId = sp.getString("ai_model_id", "") ?: ""
        userOptOut = sp.getBoolean("ai_opt_out", false)
    }

    fun save(ctx: Context) {
        ctx.getSharedPreferences("session", Context.MODE_PRIVATE).edit()
            .putBoolean("ai_enabled", enabled).putBoolean("ai_auto_download", autoDownload)
            .putBoolean("ai_wifi_only", wifiOnly).putString("ai_model_id", modelId)
            .putBoolean("ai_opt_out", userOptOut).apply()
    }

    /** Selected model: from prefs if valid, otherwise recommended for this device. */
    fun selected(ctx: Context): ModelInfo = ModelCatalog.byId(modelId) ?: ModelCatalog.recommended(ctx)
}

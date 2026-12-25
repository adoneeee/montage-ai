package com.montagai.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
/**
 * Encrypted at-rest storage for provider credentials and user preferences.
 * The API key is never written to plain SharedPreferences or the Room database.
 */
class SecureSettings(context: Context) {
    private val masterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private val prefs: SharedPreferences = EncryptedSharedPreferences.create(
        context,
        "montage_secure_settings",
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
    )

    var lastProjectId: String?
        get() = prefs.getString(KEY_LAST_PROJECT, null)
        set(value) = prefs.edit().putString(KEY_LAST_PROJECT, value).apply()

    var exportResolution: Int
        get() = prefs.getInt(KEY_EXPORT_RES, 720)
        set(value) = prefs.edit().putInt(KEY_EXPORT_RES, value).apply()

    var exportFps: Int
        get() = prefs.getInt(KEY_EXPORT_FPS, 30)
        set(value) = prefs.edit().putInt(KEY_EXPORT_FPS, value).apply()

    var exportBitrateMbps: Int
        get() = prefs.getInt(KEY_EXPORT_BITRATE, 6)
        set(value) = prefs.edit().putInt(KEY_EXPORT_BITRATE, value).apply()

    fun loadAiSettings(): AiSettings {
        val provider = AiProvider.from(prefs.getString(KEY_PROVIDER, AiProvider.OPENAI.name) ?: "")
        return AiSettings(
            provider = provider,
            apiKey = prefs.getString(KEY_API_KEY, "") ?: "",
            baseUrl = prefs.getString(KEY_BASE_URL, provider.defaultBaseUrl) ?: provider.defaultBaseUrl,
            model = prefs.getString(KEY_MODEL, provider.defaultModel) ?: provider.defaultModel,
            temperature = prefs.getString(KEY_TEMPERATURE, "0.3")?.toDoubleOrNull() ?: 0.3,
            transcribeModel = prefs.getString(KEY_TRANSCRIBE_MODEL, "") ?: "",
            visionAuto = prefs.getBoolean(KEY_VISION_AUTO, true),
        )
    }

    fun saveAiSettings(settings: AiSettings) {
        prefs.edit()
            .putString(KEY_PROVIDER, settings.provider.name)
            .putString(KEY_API_KEY, settings.apiKey.trim())
            .putString(KEY_BASE_URL, settings.baseUrl.trim().ifEmpty { settings.provider.defaultBaseUrl })
            .putString(KEY_MODEL, settings.model.trim().ifEmpty { settings.provider.defaultModel })
            .putString(KEY_TEMPERATURE, settings.temperature.toString())
            .putString(KEY_TRANSCRIBE_MODEL, settings.transcribeModel.trim())
            .putBoolean(KEY_VISION_AUTO, settings.visionAuto)
            .apply()
    }

    fun clearApiKey() {
        prefs.edit().remove(KEY_API_KEY).apply()
    }

    companion object {
        private const val KEY_PROVIDER = "ai_provider"
        private const val KEY_API_KEY = "ai_api_key"
        private const val KEY_BASE_URL = "ai_base_url"
        private const val KEY_MODEL = "ai_model"
        private const val KEY_TEMPERATURE = "ai_temperature"
        private const val KEY_TRANSCRIBE_MODEL = "ai_transcribe_model"
        private const val KEY_VISION_AUTO = "ai_vision_auto"
        private const val KEY_LAST_PROJECT = "last_project_id"
        private const val KEY_EXPORT_RES = "export_resolution"
        private const val KEY_EXPORT_FPS = "export_fps"
        private const val KEY_EXPORT_BITRATE = "export_bitrate"
    }
}

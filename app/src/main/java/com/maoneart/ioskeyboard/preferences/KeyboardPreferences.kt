package com.maoneart.ioskeyboard.preferences

import android.content.Context
import android.content.SharedPreferences

class KeyboardPreferences(context: Context) {
    private val prefs: SharedPreferences = context.getSharedPreferences("ios_keyboard_prefs", Context.MODE_PRIVATE)

    var themeMode: String
        get() = prefs.getString("theme_mode", "auto") ?: "auto"
        set(value) = prefs.edit().putString("theme_mode", value).apply()

    var isSoundEnabled: Boolean
        get() = prefs.getBoolean("sound_enabled", true)
        set(value) = prefs.edit().putBoolean("sound_enabled", value).apply()

    var soundVolume: Float
        get() = prefs.getFloat("sound_volume", 0.7f)
        set(value) = prefs.edit().putFloat("sound_volume", value).apply()

    var soundProfile: String
        get() = prefs.getString("sound_profile", "ios") ?: "ios"
        set(value) = prefs.edit().putString("sound_profile", value).apply()

    var isHapticEnabled: Boolean
        get() = prefs.getBoolean("haptic_enabled", true)
        set(value) = prefs.edit().putBoolean("haptic_enabled", value).apply()

    var hapticStrength: Int
        get() = prefs.getInt("haptic_strength", 45) // ms calibrated for Android tactile feedback
        set(value) = prefs.edit().putInt("haptic_strength", value).apply()

    var isKeyPopupEnabled: Boolean
        get() = prefs.getBoolean("key_popup_enabled", true)
        set(value) = prefs.edit().putBoolean("key_popup_enabled", value).apply()

    var activeLanguage: String
        get() = prefs.getString("active_language", "id") ?: "id"
        set(value) = prefs.edit().putString("active_language", value).apply()

    var isAutoCorrectEnabled: Boolean
        get() = prefs.getBoolean("auto_correct_enabled", true)
        set(value) = prefs.edit().putBoolean("auto_correct_enabled", value).apply()

    var isDoubleSpacePeriodEnabled: Boolean
        get() = prefs.getBoolean("double_space_period", true)
        set(value) = prefs.edit().putBoolean("double_space_period", value).apply()

    var isLiveTranslateEnabled: Boolean
        get() = prefs.getBoolean("live_translate_enabled", false)
        set(value) = prefs.edit().putBoolean("live_translate_enabled", value).apply()

    var isCalculatorEnabled: Boolean
        get() = prefs.getBoolean("calculator_enabled", true)
        set(value) = prefs.edit().putBoolean("calculator_enabled", value).apply()

    var translateSourceLang: String
        get() = prefs.getString("translate_source_lang", "id") ?: "id"
        set(value) = prefs.edit().putString("translate_source_lang", value).apply()

    var translateTargetLang: String
        get() = prefs.getString("translate_target_lang", "en") ?: "en"
        set(value) = prefs.edit().putString("translate_target_lang", value).apply()

    var isPredictiveTextEnabled: Boolean
        get() = prefs.getBoolean("predictive_text_enabled", true)
        set(value) = prefs.edit().putBoolean("predictive_text_enabled", value).apply()

    var isSwipeTypingEnabled: Boolean
        get() = prefs.getBoolean("swipe_typing_enabled", true)
        set(value) = prefs.edit().putBoolean("swipe_typing_enabled", value).apply()

    var isSpaceTrackpadEnabled: Boolean
        get() = prefs.getBoolean("space_trackpad_enabled", true)
        set(value) = prefs.edit().putBoolean("space_trackpad_enabled", value).apply()

    var isDictationEnabled: Boolean
        get() = prefs.getBoolean("dictation_enabled", true)
        set(value) = prefs.edit().putBoolean("dictation_enabled", value).apply()

    var clipboardViewMode: String
        get() = prefs.getString("clipboard_view_mode", "card") ?: "card"
        set(value) = prefs.edit().putString("clipboard_view_mode", value).apply()

    var isAutoCapitalizationEnabled: Boolean
        get() = prefs.getBoolean("auto_capitalization_enabled", true)
        set(value) = prefs.edit().putBoolean("auto_capitalization_enabled", value).apply()

    var isSmartPunctuationEnabled: Boolean
        get() = prefs.getBoolean("smart_punctuation_enabled", true)
        set(value) = prefs.edit().putBoolean("smart_punctuation_enabled", value).apply()

    var isNumberRowEnabled: Boolean
        get() = prefs.getBoolean("number_row_enabled", true)
        set(value) = prefs.edit().putBoolean("number_row_enabled", value).apply()

    var isLongPressSymbolEnabled: Boolean
        get() = prefs.getBoolean("long_press_symbol_enabled", true)
        set(value) = prefs.edit().putBoolean("long_press_symbol_enabled", value).apply()

    var oneHandedMode: String
        get() = prefs.getString("one_handed_mode", "off") ?: "off" // "off", "left", "right"
        set(value) = prefs.edit().putString("one_handed_mode", value).apply()

    var keyboardHeightScale: Int
        get() = prefs.getInt("keyboard_height_scale", 100).coerceIn(85, 125)
        set(value) = prefs.edit().putInt("keyboard_height_scale", value.coerceIn(85, 125)).apply()

    var quickSnippetsJson: String
        get() = prefs.getString("quick_snippets_json", "") ?: ""
        set(value) = prefs.edit().putString("quick_snippets_json", value).apply()

    // Custom Photo Theme Preferences
    var customPhotoUpdatedAt: Long
        get() = prefs.getLong("custom_photo_updated_at", 0L)
        set(value) = prefs.edit().putLong("custom_photo_updated_at", value).apply()

    var customKeyOpacity: Int
        get() = prefs.getInt("custom_key_opacity", 58).coerceIn(20, 95)
        set(value) = prefs.edit().putInt("custom_key_opacity", value.coerceIn(20, 95)).apply()

    var customPhotoDarkness: Int
        get() = prefs.getInt("custom_photo_darkness", 28).coerceIn(0, 75)
        set(value) = prefs.edit().putInt("custom_photo_darkness", value.coerceIn(0, 75)).apply()

    // AI Writing Assistant (Multi-Provider API Key: Gemini, Claude, OpenAI/Codex, Antigravity, Custom)
    var aiProvider: String
        get() = prefs.getString("ai_provider", "openai") ?: "openai"
        set(value) = prefs.edit().putString("ai_provider", value.trim().lowercase()).apply()

    var aiEndpointUrl: String
        get() = prefs.getString("ai_endpoint_url", "https://api.openai.com/v1") ?: "https://api.openai.com/v1"
        set(value) = prefs.edit().putString("ai_endpoint_url", value.trim()).apply()

    var aiModelName: String
        get() = prefs.getString("ai_model_name", "gpt-4o-mini") ?: "gpt-4o-mini"
        set(value) = prefs.edit().putString("ai_model_name", value.trim()).apply()

    var aiApiKey: String
        get() = prefs.getString("ai_api_key", "") ?: ""
        set(value) = prefs.edit().putString("ai_api_key", value.trim()).apply()

    fun getAiApiKeyFor(providerId: String): String {
        val keyName = "ai_key_${providerId.lowercase()}"
        if (prefs.contains(keyName)) {
            return prefs.getString(keyName, "") ?: ""
        }
        // Only fall back to legacy single key when no per-provider key has ever been saved for this provider
        // AND the legacy key belongs to the currently stored provider (never leak across providers)
        val hasAnySpecific = prefs.all.keys.any { it.startsWith("ai_key_") }
        if (!hasAnySpecific && providerId.equals(aiProvider, ignoreCase = true)) {
            return aiApiKey
        }
        return ""
    }

    fun setAiApiKeyFor(providerId: String, key: String) {
        val clean = key.trim()
        prefs.edit().putString("ai_key_${providerId.lowercase()}", clean).apply()
        if (providerId.equals(aiProvider, ignoreCase = true)) {
            aiApiKey = clean
        }
    }

    fun getAiModelFor(providerId: String, defaultModel: String): String {
        return prefs.getString("ai_model_${providerId.lowercase()}", null)?.takeIf { it.isNotBlank() } ?: defaultModel
    }

    fun setAiModelFor(providerId: String, model: String) {
        prefs.edit().putString("ai_model_${providerId.lowercase()}", model.trim()).apply()
    }

    fun getAiEndpointFor(providerId: String, defaultUrl: String): String {
        return prefs.getString("ai_endpoint_${providerId.lowercase()}", null)?.takeIf { it.isNotBlank() } ?: defaultUrl
    }

    fun setAiEndpointFor(providerId: String, url: String) {
        prefs.edit().putString("ai_endpoint_${providerId.lowercase()}", url.trim()).apply()
    }

    // Kaomoji & Aesthetic Symbols Recent Favorites
    var kaomojiFavoritesJson: String
        get() = prefs.getString("kaomoji_favorites_json", "") ?: ""
        set(value) = prefs.edit().putString("kaomoji_favorites_json", value).apply()

    var appShortcutsJson: String
        get() = prefs.getString("app_shortcuts_json", "") ?: ""
        set(value) = prefs.edit().putString("app_shortcuts_json", value).apply()

    var isAppShortcutsBarActive: Boolean
        get() = prefs.getBoolean("app_shortcuts_bar_active", false)
        set(value) = prefs.edit().putBoolean("app_shortcuts_bar_active", value).apply()

    fun getAppShortcuts(): List<String> {
        val raw = appShortcutsJson.trim()
        if (raw.isNotEmpty()) {
            try {
                val array = org.json.JSONArray(raw)
                val list = mutableListOf<String>()
                for (i in 0 until array.length()) {
                    val pkg = array.optString(i)
                    if (pkg.isNotEmpty() && !list.contains(pkg)) {
                        list.add(pkg)
                    }
                }
                if (list.isNotEmpty()) return list
            } catch (_: Throwable) {}
        }
        return listOf(
            "com.whatsapp",
            "com.termux",
            "com.android.chrome",
            "com.google.android.youtube",
            "com.android.settings"
        )
    }

    fun saveAppShortcuts(list: List<String>) {
        val array = org.json.JSONArray()
        list.distinct().forEach { array.put(it) }
        appShortcutsJson = array.toString()
    }
}

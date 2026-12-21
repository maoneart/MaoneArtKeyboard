package com.maoneart.ioskeyboard.ai

import com.maoneart.ioskeyboard.preferences.KeyboardPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class AiAssistantManager(private val prefs: KeyboardPreferences) {

    enum class Action(val label: String, val systemPrompt: String) {
        FIX_TYPO(
            "✨ Rapikan",
            "Perbaiki ejaan, typo, dan tanda baca teks berikut agar rapi dan enak dibaca tanpa mengubah maknanya. Balas HANYA dengan teks hasil perbaikan, tanpa pembukaan atau tanda kutip."
        ),
        FORMAL(
            "👔 Formal",
            "Ubah teks berikut menjadi bahasa Indonesia yang sopan, formal, dan profesional. Balas HANYA dengan teks hasilnya, tanpa penjelasan."
        ),
        CASUAL(
            "😎 Santai",
            "Ubah teks berikut menjadi bahasa chat Indonesia yang santai, ramah, dan natural. Balas HANYA dengan teks hasilnya, tanpa penjelasan."
        ),
        ENGLISH(
            "🌐 English",
            "Translate and polish the following text into natural, fluent English. Reply ONLY with the final English text, no explanation."
        ),
        REPLY(
            "💬 Balas Chat",
            "Buatkan 1 balasan chat yang sopan, ramah, singkat, dan natural dalam bahasa yang sama untuk pesan berikut. Balas HANYA dengan isi pesan balasannya, tanpa tanda kutip."
        ),
        SUMMARIZE(
            "📝 Ringkas",
            "Ringkas teks berikut menjadi 1-2 kalimat singkat, padat, dan jelas. Balas HANYA dengan hasil ringkasannya."
        )
    }

    data class AiResult(
        val success: Boolean,
        val output: String,
        val usedModel: String = ""
    )

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    @Volatile private var cachedAutoModel: String? = null

    private fun normalizedBaseUrl(): String {
        val raw = prefs.aiEndpointUrl.trim().trimEnd('/')
        return if (raw.isEmpty()) "http://127.0.0.1:20128/v1" else raw
    }

    private fun buildAuthHeader(): String? {
        val key = prefs.aiApiKey.trim()
        return if (key.isNotEmpty()) "Bearer $key" else null
    }

    private fun discoverFirstModel(baseUrl: String): String {
        cachedAutoModel?.let { if (it.isNotEmpty()) return it }
        try {
            val reqBuilder = Request.Builder().url("$baseUrl/models").get()
            buildAuthHeader()?.let { reqBuilder.header("Authorization", it) }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val obj = JSONObject(body)
                    val data = obj.optJSONArray("data")
                    if (data != null && data.length() > 0) {
                        val preferred = mutableListOf<String>()
                        for (i in 0 until data.length()) {
                            val id = data.optJSONObject(i)?.optString("id")?.trim().orEmpty()
                            if (id.isNotEmpty()) preferred.add(id)
                        }
                        // Prefer fast flash/mini models for low-latency keyboard UX
                        val chosen = preferred.firstOrNull {
                            val l = it.lowercase()
                            l.contains("flash") || l.contains("mini") || l.contains("haiku") || l.contains("fast")
                        } ?: preferred.firstOrNull()
                        if (!chosen.isNullOrEmpty()) {
                            cachedAutoModel = chosen
                            return chosen
                        }
                    }
                }
            }
        } catch (_: Throwable) {}
        return "gemini-2.5-flash"
    }

    suspend fun testConnection(): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val baseUrl = normalizedBaseUrl()
        try {
            val reqBuilder = Request.Builder().url("$baseUrl/models").get()
            buildAuthHeader()?.let { reqBuilder.header("Authorization", it) }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.isSuccessful) {
                    val body = resp.body?.string().orEmpty()
                    val count = try { JSONObject(body).optJSONArray("data")?.length() ?: 0 } catch (_: Throwable) { 0 }
                    cachedAutoModel = null
                    val model = discoverFirstModel(baseUrl)
                    return@withContext Pair(true, "Terhubung ($count model, aktif: $model)")
                }
                return@withContext Pair(false, "HTTP ${resp.code}: Gagal menghubungi gateway")
            }
        } catch (t: Throwable) {
            return@withContext Pair(false, "Offline / 9Router belum jalan (${t.javaClass.simpleName})")
        }
    }

    suspend fun processText(inputText: String, action: Action): AiResult = withContext(Dispatchers.IO) {
        val clean = inputText.trim()
        if (clean.isEmpty()) {
            return@withContext AiResult(false, "Ketik teks atau salin chat terlebih dahulu.")
        }

        val baseUrl = normalizedBaseUrl()
        val configuredModel = prefs.aiModelName.trim()
        val model = if (configuredModel.isEmpty() || configuredModel.equals("auto", ignoreCase = true)) {
            discoverFirstModel(baseUrl)
        } else {
            configuredModel
        }

        try {
            val messages = JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", action.systemPrompt)
                })
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", clean)
                })
            }
            val payload = JSONObject().apply {
                put("model", model)
                put("messages", messages)
                put("temperature", 0.4)
                put("max_tokens", 320)
            }

            val reqBuilder = Request.Builder()
                .url("$baseUrl/chat/completions")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .header("Content-Type", "application/json")
            buildAuthHeader()?.let { reqBuilder.header("Authorization", it) }

            client.newCall(reqBuilder.build()).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    cachedAutoModel = null
                    return@withContext AiResult(false, "Gagal (HTTP ${resp.code}). Pastikan 9Router aktif.")
                }
                val root = JSONObject(body)
                val choices = root.optJSONArray("choices")
                val content = choices
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.trim()
                    .orEmpty()
                if (content.isNotEmpty()) {
                    val unwrapped = content.removeSurrounding("\"").trim()
                    return@withContext AiResult(true, unwrapped, model)
                }
                return@withContext AiResult(false, "AI mengembalikan respons kosong.")
            }
        } catch (t: Throwable) {
            return@withContext AiResult(false, "9Router belum aktif di $baseUrl (${t.javaClass.simpleName})")
        }
    }
}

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
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class AiAssistantManager(private val prefs: KeyboardPreferences) {

    enum class Provider(
        val id: String,
        val displayName: String,
        val defaultEndpoint: String,
        val defaultModel: String,
        val keyHint: String,
        val requiresKey: Boolean,
        val isAnthropicNative: Boolean = false
    ) {
        GEMINI(
            id = "gemini",
            displayName = "Google Gemini",
            defaultEndpoint = "https://generativelanguage.googleapis.com/v1beta/openai",
            defaultModel = "gemini-2.5-flash",
            keyHint = "AIzaSy...",
            requiresKey = true
        ),
        CLAUDE(
            id = "claude",
            displayName = "Anthropic Claude",
            defaultEndpoint = "https://api.anthropic.com/v1",
            defaultModel = "claude-3-5-haiku-latest",
            keyHint = "sk-ant-api03-...",
            requiresKey = true,
            isAnthropicNative = true
        ),
        OPENAI(
            id = "openai",
            displayName = "OpenAI / Codex",
            defaultEndpoint = "https://api.openai.com/v1",
            defaultModel = "gpt-4o-mini",
            keyHint = "sk-proj-... / sk-...",
            requiresKey = true
        ),
        ANTIGRAVITY(
            id = "antigravity",
            displayName = "Antigravity (API / Gateway)",
            defaultEndpoint = "http://127.0.0.1:20128/v1",
            defaultModel = "auto",
            keyHint = "API Key Antigravity / 9Router",
            requiresKey = false
        ),
        CUSTOM(
            id = "custom",
            displayName = "Custom OpenAI-Compatible",
            defaultEndpoint = "https://openrouter.ai/api/v1",
            defaultModel = "openai/gpt-4o-mini",
            keyHint = "sk-or-v1-... / API Key provider",
            requiresKey = true
        );

        companion object {
            fun fromId(id: String): Provider {
                return values().firstOrNull { it.id.equals(id, ignoreCase = true) } ?: OPENAI
            }
        }
    }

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
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(28, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val cachedAutoModels = ConcurrentHashMap<String, String>()

    companion object {
        fun sanitizeApiKey(raw: String): String {
            return raw
                .replace("\u200B", "")
                .replace("\uFEFF", "")
                .trim()
                .replace(Regex("^Bearer\\s+", RegexOption.IGNORE_CASE), "")
                .replace(Regex("\\s+"), "")
        }

        fun normalizeBaseUrl(raw: String, fallback: String): String {
            var url = raw
                .replace("\u200B", "")
                .replace("\uFEFF", "")
                .trim()
                .trimEnd('/')
            if (url.isEmpty()) return fallback.trimEnd('/')
            listOf("/chat/completions", "/messages", "/models").forEach { suffix ->
                if (url.endsWith(suffix, ignoreCase = true)) {
                    url = url.substring(0, url.length - suffix.length).trimEnd('/')
                }
            }
            return url.ifEmpty { fallback.trimEnd('/') }
        }

        fun isReasoningModel(model: String): Boolean {
            val l = model.lowercase()
            return l.startsWith("o1") ||
                l.startsWith("o3") ||
                l.startsWith("o4") ||
                l.contains("gpt-5") ||
                l.contains("codex")
        }
    }

    fun currentProvider(): Provider = Provider.fromId(prefs.aiProvider)

    private fun resolveConfig(provider: Provider = currentProvider()): Triple<String, String, String> {
        val baseUrl = normalizeBaseUrl(
            prefs.getAiEndpointFor(provider.id, provider.defaultEndpoint),
            provider.defaultEndpoint
        )
        val model = prefs.getAiModelFor(provider.id, provider.defaultModel).trim()
            .ifEmpty { provider.defaultModel }
        val apiKey = sanitizeApiKey(prefs.getAiApiKeyFor(provider.id))
        return Triple(baseUrl, model, apiKey)
    }

    private fun isNonChatModel(id: String): Boolean {
        val l = id.lowercase()
        return l.contains("embedding") ||
            l.contains("whisper") ||
            l.contains("dall-e") ||
            l.contains("imagen") ||
            l.contains("moderation") ||
            l.contains("rerank") ||
            l.contains("-tts") ||
            l.startsWith("tts-") ||
            l.contains("transcribe")
    }

    private fun fetchModels(baseUrl: String, apiKey: String, provider: Provider): Triple<Int, List<String>, String> {
        val reqBuilder = Request.Builder().url("$baseUrl/models").get()
        if (apiKey.isNotEmpty()) reqBuilder.header("Authorization", "Bearer $apiKey")
        return client.newCall(reqBuilder.build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                return@use Triple(resp.code, emptyList(), extractErrorMessage(body))
            }
            val ids = mutableListOf<String>()
            try {
                val data = JSONObject(body).optJSONArray("data")
                if (data != null) {
                    for (i in 0 until data.length()) {
                        var id = data.optJSONObject(i)?.optString("id")?.trim().orEmpty()
                        if (provider == Provider.GEMINI && id.startsWith("models/")) {
                            id = id.removePrefix("models/")
                        }
                        if (id.isNotEmpty()) ids.add(id)
                    }
                }
            } catch (_: Throwable) {}
            Triple(resp.code, ids, "")
        }
    }

    private fun pickBestModel(ids: List<String>, fallback: String): String {
        val chatIds = ids.filterNot { isNonChatModel(it) }.ifEmpty { ids }
        return chatIds.firstOrNull {
            val l = it.lowercase()
            l.contains("flash") || l.contains("mini") || l.contains("haiku") || l.contains("fast")
        } ?: chatIds.firstOrNull() ?: fallback
    }

    private fun discoverFirstModel(baseUrl: String, apiKey: String, provider: Provider, fallback: String): String {
        val cacheKey = "${provider.id}|$baseUrl"
        cachedAutoModels[cacheKey]?.let { if (it.isNotEmpty()) return it }
        try {
            val (code, ids, _) = fetchModels(baseUrl, apiKey, provider)
            if (code in 200..299 && ids.isNotEmpty()) {
                val chosen = pickBestModel(ids, fallback)
                cachedAutoModels[cacheKey] = chosen
                return chosen
            }
        } catch (_: Throwable) {}
        return fallback
    }

    private fun buildChatPayload(
        model: String,
        messages: JSONArray,
        maxTokens: Int,
        temperature: Double? = null
    ): JSONObject {
        val reasoning = isReasoningModel(model)
        return JSONObject().apply {
            put("model", model)
            put("messages", messages)
            if (reasoning) {
                put("max_completion_tokens", maxTokens.coerceAtLeast(16))
            } else {
                put("max_tokens", maxTokens)
                if (temperature != null) put("temperature", temperature)
            }
        }
    }

    private fun defaultFallbackModel(provider: Provider): String = when (provider) {
        Provider.GEMINI -> "gemini-2.5-flash"
        Provider.CLAUDE -> "claude-3-5-haiku-latest"
        Provider.ANTIGRAVITY -> "auto"
        else -> "gpt-4o-mini"
    }

    suspend fun testConnection(providerOverride: Provider? = null): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val provider = providerOverride ?: currentProvider()
        val (baseUrl, rawModel, apiKey) = resolveConfig(provider)

        if (provider.requiresKey && apiKey.isEmpty()) {
            return@withContext Pair(false, "API Key ${provider.displayName} masih kosong.")
        }

        try {
            if (provider.isAnthropicNative) {
                val payload = JSONObject().apply {
                    put("model", rawModel)
                    put("max_tokens", 8)
                    put("messages", JSONArray().put(JSONObject().apply {
                        put("role", "user")
                        put("content", "OK")
                    }))
                }
                val req = Request.Builder()
                    .url("$baseUrl/messages")
                    .post(payload.toString().toRequestBody(jsonMediaType))
                    .header("x-api-key", apiKey)
                    .header("anthropic-version", "2023-06-01")
                    .header("Content-Type", "application/json")
                    .build()
                client.newCall(req).execute().use { resp ->
                    return@withContext if (resp.isSuccessful) {
                        Pair(true, "Terhubung & terverifikasi ke ${provider.displayName} ($rawModel)")
                    } else {
                        val err = extractErrorMessage(resp.body?.string().orEmpty())
                        Pair(false, "HTTP ${resp.code}: ${err.ifBlank { "Cek API Key / model" }}")
                    }
                }
            }

            // Step 1: Resolve model (for 'auto') & count models via GET /models if available
            var modelCount = 0
            val cacheKey = "${provider.id}|$baseUrl"
            cachedAutoModels.remove(cacheKey)
            var activeModel = rawModel
            if (activeModel.isEmpty() || activeModel.equals("auto", ignoreCase = true)) {
                val (mCode, ids, mErr) = try {
                    fetchModels(baseUrl, apiKey, provider)
                } catch (_: Throwable) {
                    Triple(0, emptyList(), "")
                }
                if (mCode == 401 || mCode == 403) {
                    return@withContext Pair(false, "HTTP $mCode: ${mErr.ifBlank { "API Key ${provider.displayName} tidak valid atau ditolak." }}")
                }
                modelCount = ids.size
                activeModel = if (ids.isNotEmpty()) {
                    val chosen = pickBestModel(ids, defaultFallbackModel(provider))
                    cachedAutoModels[cacheKey] = chosen
                    chosen
                } else {
                    defaultFallbackModel(provider)
                }
            }

            // Step 2: REAL auth & completion verification via POST /chat/completions
            // (Gateways like 9Router/OpenRouter return 200 on GET /models even with invalid API keys!)
            val pingMessages = JSONArray().put(JSONObject().apply {
                put("role", "user")
                put("content", "OK")
            })
            val pingPayload = buildChatPayload(
                model = activeModel,
                messages = pingMessages,
                maxTokens = 16,
                temperature = null
            )
            val reqBuilder = Request.Builder()
                .url("$baseUrl/chat/completions")
                .post(pingPayload.toString().toRequestBody(jsonMediaType))
                .header("Content-Type", "application/json")
            if (apiKey.isNotEmpty()) {
                reqBuilder.header("Authorization", "Bearer $apiKey")
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.isSuccessful) {
                    val suffix = if (modelCount > 0) "$modelCount model, aktif: $activeModel" else "aktif: $activeModel"
                    return@withContext Pair(true, "Terhubung & terverifikasi (${provider.displayName} • $suffix)")
                }
                val err = extractErrorMessage(resp.body?.string().orEmpty())
                if (resp.code == 401 || resp.code == 403) {
                    val keyNote = if (apiKey.isEmpty()) "API Key kosong, tetapi server mewajibkan API Key." else "API Key tidak valid atau bukan milik ${provider.displayName}."
                    return@withContext Pair(false, "HTTP ${resp.code}: ${err.ifBlank { keyNote }}")
                }
                return@withContext Pair(false, "HTTP ${resp.code}: ${err.ifBlank { "Gagal memverifikasi model $activeModel di ${provider.displayName}." }}")
            }
        } catch (t: Throwable) {
            return@withContext Pair(false, "Gagal terhubung (${t.javaClass.simpleName}). Cek internet/endpoint.")
        }
    }

    suspend fun processText(inputText: String, action: Action): AiResult =
        executePrompt(action.systemPrompt, inputText.trim(), requireInput = true)

    suspend fun processCustomPrompt(userPrompt: String, contextText: String = ""): AiResult {
        val cleanPrompt = userPrompt.trim()
        if (cleanPrompt.isEmpty()) {
            return AiResult(false, "Tulis perintah / prompt terlebih dahulu.")
        }
        val cleanCtx = contextText.trim()
        val combinedUser = if (cleanCtx.isNotEmpty()) {
            "Teks konteks:\n$cleanCtx\n\nPerintah: $cleanPrompt"
        } else {
            cleanPrompt
        }
        val system = "Kamu adalah asisten penulisan langsung di keyboard smartphone. Ikuti perintah pengguna dengan natural, tepat, dan ringkas. Balas HANYA dengan teks hasil akhir siap kirim (tanpa pembukaan basa-basi atau tanda kutip)."
        return executePrompt(system, combinedUser, requireInput = false)
    }

    private suspend fun executePrompt(
        systemPrompt: String,
        userContent: String,
        requireInput: Boolean
    ): AiResult = withContext(Dispatchers.IO) {
        val clean = userContent.trim()
        if (requireInput && clean.isEmpty()) {
            return@withContext AiResult(false, "Ketik teks atau salin chat terlebih dahulu.")
        }

        val provider = currentProvider()
        val (baseUrl, rawModel, apiKey) = resolveConfig(provider)

        if (provider.requiresKey && apiKey.isEmpty()) {
            return@withContext AiResult(
                false,
                "API Key ${provider.displayName} belum diisi. Ketuk ikon ⚙ di kanan atas untuk memasukkan API Key."
            )
        }

        val cacheKey = "${provider.id}|$baseUrl"
        val model = if (rawModel.isEmpty() || rawModel.equals("auto", ignoreCase = true)) {
            discoverFirstModel(baseUrl, apiKey, provider, defaultFallbackModel(provider))
        } else {
            rawModel
        }

        try {
            if (provider.isAnthropicNative) {
                val payload = JSONObject().apply {
                    put("model", model)
                    put("max_tokens", 420)
                    put("system", systemPrompt)
                    put("messages", JSONArray().put(JSONObject().apply {
                        put("role", "user")
                        put("content", clean)
                    }))
                }
                val req = Request.Builder()
                    .url("$baseUrl/messages")
                    .post(payload.toString().toRequestBody(jsonMediaType))
                    .header("x-api-key", apiKey)
                    .header("anthropic-version", "2023-06-01")
                    .header("Content-Type", "application/json")
                    .build()

                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        val err = extractErrorMessage(body)
                        return@withContext AiResult(false, "Claude Error (${resp.code}): ${err.ifBlank { "Cek API Key & model." }}")
                    }
                    val root = JSONObject(body)
                    val contentArr = root.optJSONArray("content")
                    val text = contentArr?.optJSONObject(0)?.optString("text")?.trim().orEmpty()
                    return@withContext if (text.isNotEmpty()) {
                        AiResult(true, text.removeSurrounding("\"").trim(), model)
                    } else {
                        AiResult(false, "Claude mengembalikan respons kosong.")
                    }
                }
            }

            // OpenAI-compatible Chat Completions (Gemini, OpenAI/Codex, Antigravity, Custom)
            val messages = JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", systemPrompt)
                })
                put(JSONObject().apply {
                    put("role", "user")
                    put("content", clean)
                })
            }
            val payload = buildChatPayload(
                model = model,
                messages = messages,
                maxTokens = 420,
                temperature = 0.45
            )

            val reqBuilder = Request.Builder()
                .url("$baseUrl/chat/completions")
                .post(payload.toString().toRequestBody(jsonMediaType))
                .header("Content-Type", "application/json")
            if (apiKey.isNotEmpty()) {
                reqBuilder.header("Authorization", "Bearer $apiKey")
            }

            client.newCall(reqBuilder.build()).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    cachedAutoModels.remove(cacheKey)
                    val err = extractErrorMessage(body)
                    val hint = when {
                        resp.code == 401 || resp.code == 403 ->
                            "${err.ifBlank { "API Key tidak valid" }} — cek ulang API Key ${provider.displayName} di Pengaturan (ikon ⚙)."
                        else ->
                            err.ifBlank { "Cek API Key / model ${provider.displayName}." }
                    }
                    return@withContext AiResult(
                        false,
                        "Gagal (${resp.code}): $hint"
                    )
                }
                val root = JSONObject(body)
                val content = root.optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.trim()
                    .orEmpty()
                if (content.isNotEmpty()) {
                    return@withContext AiResult(true, content.removeSurrounding("\"").trim(), model)
                }
                return@withContext AiResult(false, "AI mengembalikan respons kosong.")
            }
        } catch (t: Throwable) {
            return@withContext AiResult(false, "Gagal terhubung ke ${provider.displayName} (${t.javaClass.simpleName}).")
        }
    }

    private fun extractErrorMessage(body: String): String {
        return try {
            val obj = JSONObject(body)
            val err = obj.optJSONObject("error")
            err?.optString("message")?.takeIf { it.isNotBlank() }
                ?: obj.optString("message").takeIf { it.isNotBlank() }
                ?: ""
        } catch (_: Throwable) {
            ""
        }
    }
}

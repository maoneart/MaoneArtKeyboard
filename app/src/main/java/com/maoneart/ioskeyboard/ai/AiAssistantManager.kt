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
import java.net.URLEncoder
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
            keyHint = "AQ.xxx / AIzaSy...",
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
            displayName = "Antigravity (Google AQ. / 9Router)",
            defaultEndpoint = "http://127.0.0.1:20128/v1",
            defaultModel = "auto",
            keyHint = "AQ.xxx / key 9Router",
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
    private val googleRouteCache = ConcurrentHashMap<String, String>()

    companion object {
        private const val VERTEX_EXPRESS_BASE = "https://aiplatform.googleapis.com/v1/publishers/google/models"
        private const val AI_STUDIO_NATIVE_BASE = "https://generativelanguage.googleapis.com/v1beta/models"
        private const val AI_STUDIO_OPENAI_BASE = "https://generativelanguage.googleapis.com/v1beta/openai"

        fun presetModelsFor(provider: Provider): List<Pair<String, String>> = when (provider) {
            Provider.GEMINI -> listOf(
                "gemini-2.5-flash" to "gemini-2.5-flash  •  Cepat & Stabil",
                "gemini-2.5-flash-lite" to "gemini-2.5-flash-lite  •  Super Hemat",
                "gemini-2.5-pro" to "gemini-2.5-pro  •  Pro / Analisis",
                "gemini-2.0-flash" to "gemini-2.0-flash",
                "gemini-3-flash-preview" to "gemini-3-flash-preview",
                "gemini-3.1-pro-preview" to "gemini-3.1-pro-preview",
                "gemini-3.5-flash" to "gemini-3.5-flash",
                "gemini-3.6-flash" to "gemini-3.6-flash",
                "gemini-4-hydrogen" to "gemini-4-hydrogen  •  Cepat",
                "gemini-4-argon" to "gemini-4-argon",
                "gemini-4-carbon" to "gemini-4-carbon  •  Flagship"
            )
            Provider.CLAUDE -> listOf(
                "claude-3-5-haiku-latest" to "claude-3-5-haiku-latest  •  Cepat",
                "claude-haiku-4-5" to "claude-haiku-4-5",
                "claude-sonnet-4-20250514" to "claude-sonnet-4-20250514",
                "claude-sonnet-4-6" to "claude-sonnet-4-6",
                "claude-opus-4-20250514" to "claude-opus-4-20250514",
                "claude-opus-4-6" to "claude-opus-4-6",
                "claude-haiku-5-5" to "claude-haiku-5-5  •  Ringan",
                "claude-sonnet-5-5" to "claude-sonnet-5-5",
                "claude-sonnet-5-6" to "claude-sonnet-5-6  •  Workhorse",
                "claude-opus-5-5" to "claude-opus-5-5",
                "claude-opus-5-6" to "claude-opus-5-6",
                "claude-fable-5-2" to "claude-fable-5-2  •  Flagship"
            )
            Provider.OPENAI -> listOf(
                "gpt-4o-mini" to "gpt-4o-mini  •  Cepat & Hemat",
                "gpt-4o" to "gpt-4o",
                "gpt-4.1-mini" to "gpt-4.1-mini",
                "gpt-4.1" to "gpt-4.1",
                "o4-mini" to "o4-mini  •  Reasoning",
                "o3-mini" to "o3-mini  •  Reasoning",
                "gpt-5-mini" to "gpt-5-mini",
                "gpt-5" to "gpt-5",
                "gpt-5-codex" to "gpt-5-codex  •  Codex",
                "gpt-6-luna" to "gpt-6-luna  •  Cepat",
                "gpt-6.1-sol" to "gpt-6.1-sol  •  Default / Codex",
                "gpt-6.3-astra" to "gpt-6.3-astra  •  Flagship"
            )
            Provider.ANTIGRAVITY -> listOf(
                "auto" to "auto  •  Pilih Otomatis",
                "MaoneArt" to "MaoneArt  •  Combo 9Router",
                "gemini-2.5-flash" to "gemini-2.5-flash  •  Google AQ. / Vertex",
                "gemini-2.5-pro" to "gemini-2.5-pro  •  Google AQ. / Vertex",
                "gemini-2.0-flash" to "gemini-2.0-flash  •  Google AQ. / Vertex",
                "ag/gemini-3.6-flash-high" to "ag/gemini-3.6-flash-high",
                "ag/gemini-3.6-flash-medium" to "ag/gemini-3.6-flash-medium",
                "ag/gemini-3.6-flash-low" to "ag/gemini-3.6-flash-low",
                "ag/gemini-3.5-flash-high" to "ag/gemini-3.5-flash-high",
                "ag/gemini-3.5-flash-low" to "ag/gemini-3.5-flash-low",
                "ag/gemini-3-flash" to "ag/gemini-3-flash",
                "ag/gemini-3-flash-agent" to "ag/gemini-3-flash-agent",
                "ag/gemini-pro-agent" to "ag/gemini-pro-agent",
                "ag/gemini-3.1-pro-low" to "ag/gemini-3.1-pro-low",
                "ag/claude-sonnet-4-6" to "ag/claude-sonnet-4-6",
                "ag/claude-opus-4-6-thinking" to "ag/claude-opus-4-6-thinking",
                "ag/gpt-oss-120b-medium" to "ag/gpt-oss-120b-medium"
            )
            Provider.CUSTOM -> listOf(
                "openai/gpt-4o-mini" to "openai/gpt-4o-mini",
                "openai/gpt-4o" to "openai/gpt-4o",
                "anthropic/claude-sonnet-4" to "anthropic/claude-sonnet-4",
                "google/gemini-2.5-flash" to "google/gemini-2.5-flash",
                "deepseek/deepseek-chat" to "deepseek/deepseek-chat",
                "meta-llama/llama-3.3-70b-instruct" to "meta-llama/llama-3.3-70b-instruct"
            )
        }

        fun isAqKey(apiKey: String): Boolean = apiKey.startsWith("AQ.")

        fun isGoogleApiKey(apiKey: String): Boolean =
            apiKey.startsWith("AQ.") || apiKey.startsWith("AIza")

        fun isLocalGatewayUrl(url: String): Boolean {
            val l = url.lowercase()
            return l.isBlank() ||
                l.contains("127.0.0.1:20128") ||
                l.contains("localhost:20128")
        }

        fun normalizeGoogleModel(rawModel: String): String {
            var m = rawModel.trim().removePrefix("models/").removePrefix("ag/")
            if (m.isEmpty() ||
                m.equals("auto", ignoreCase = true) ||
                m.equals("MaoneArt", ignoreCase = true) ||
                m.startsWith("claude", ignoreCase = true) ||
                m.startsWith("gpt", ignoreCase = true) ||
                m.equals("gemini-pro-agent", ignoreCase = true)
            ) {
                return "gemini-2.5-flash"
            }
            listOf("-high", "-medium", "-low", "-extra-low", "-agent").forEach { suffix ->
                if (m.endsWith(suffix, ignoreCase = true)) {
                    m = m.substring(0, m.length - suffix.length)
                }
            }
            return m.ifEmpty { "gemini-2.5-flash" }
        }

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

    private fun shouldUseGoogleDirect(provider: Provider, baseUrl: String, apiKey: String): Boolean {
        if (provider == Provider.GEMINI) return true
        if (provider == Provider.ANTIGRAVITY && isGoogleApiKey(apiKey) && isLocalGatewayUrl(baseUrl)) {
            return true
        }
        return false
    }

    private fun googleRoutesFor(apiKey: String, cacheKey: String): List<String> {
        val base = if (isAqKey(apiKey)) {
            listOf("vertex", "aistudio", "gemini_openai")
        } else {
            listOf("aistudio", "gemini_openai", "vertex")
        }
        val cached = googleRouteCache[cacheKey]
        return if (cached != null && base.contains(cached)) {
            listOf(cached) + base.filterNot { it == cached }
        } else {
            base
        }
    }

    private fun googleRouteLabel(route: String): String = when (route) {
        "vertex" -> "Vertex AI Express"
        "aistudio" -> "Google AI Studio"
        else -> "Gemini OpenAI-Compat"
    }

    private fun extractGoogleNativeText(body: String): String {
        return try {
            val root = JSONObject(body)
            val parts = root.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts") ?: return ""
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val p = parts.optJSONObject(i) ?: continue
                if (p.optBoolean("thought", false)) continue
                val t = p.optString("text", "")
                if (t.isNotEmpty()) sb.append(t)
            }
            sb.toString().trim()
        } catch (_: Throwable) {
            ""
        }
    }

    private data class GoogleCallResult(
        val ok: Boolean,
        val code: Int,
        val text: String,
        val error: String,
        val usedModel: String,
        val route: String
    )

    private fun callGoogleRouteOnce(
        route: String,
        model: String,
        apiKey: String,
        systemPrompt: String?,
        userContent: String,
        maxTokens: Int
    ): GoogleCallResult {
        try {
            if (route == "gemini_openai") {
                val messages = JSONArray().apply {
                    if (!systemPrompt.isNullOrBlank()) {
                        put(JSONObject().apply {
                            put("role", "system")
                            put("content", systemPrompt)
                        })
                    }
                    put(JSONObject().apply {
                        put("role", "user")
                        put("content", userContent)
                    })
                }
                val payload = buildChatPayload(
                    model = model,
                    messages = messages,
                    maxTokens = maxTokens,
                    temperature = if (systemPrompt != null) 0.45 else null
                )
                val req = Request.Builder()
                    .url("$AI_STUDIO_OPENAI_BASE/chat/completions")
                    .post(payload.toString().toRequestBody(jsonMediaType))
                    .header("Content-Type", "application/json")
                    .header("Authorization", "Bearer $apiKey")
                    .build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        return GoogleCallResult(false, resp.code, "", extractErrorMessage(body), model, route)
                    }
                    val txt = try {
                        JSONObject(body).optJSONArray("choices")
                            ?.optJSONObject(0)
                            ?.optJSONObject("message")
                            ?.optString("content")
                            ?.trim().orEmpty()
                    } catch (_: Throwable) { "" }
                    return GoogleCallResult(true, resp.code, txt, "", model, route)
                }
            }

            // Native generateContent (Vertex AI Express OR Google AI Studio)
            val url = if (route == "vertex") {
                val encodedKey = URLEncoder.encode(apiKey, "UTF-8")
                "$VERTEX_EXPRESS_BASE/$model:generateContent?key=$encodedKey"
            } else {
                "$AI_STUDIO_NATIVE_BASE/$model:generateContent"
            }
            val payload = JSONObject().apply {
                if (!systemPrompt.isNullOrBlank()) {
                    put("systemInstruction", JSONObject().apply {
                        put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
                    })
                }
                put("contents", JSONArray().put(JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().put(JSONObject().put("text", userContent)))
                }))
                put("generationConfig", JSONObject().apply {
                    put("maxOutputTokens", maxTokens.coerceAtLeast(16))
                    if (systemPrompt != null) put("temperature", 0.45)
                })
            }
            val reqBuilder = Request.Builder()
                .url(url)
                .post(payload.toString().toRequestBody(jsonMediaType))
                .header("Content-Type", "application/json")
            if (route == "aistudio") {
                reqBuilder.header("x-goog-api-key", apiKey)
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    return GoogleCallResult(false, resp.code, "", extractErrorMessage(body), model, route)
                }
                val txt = extractGoogleNativeText(body)
                return GoogleCallResult(true, resp.code, txt, "", model, route)
            }
        } catch (t: Throwable) {
            // Never expose t.message (may contain URL with query key)
            return GoogleCallResult(false, 0, "", t.javaClass.simpleName, model, route)
        }
    }

    private fun callGoogleWithFallback(
        provider: Provider,
        rawModel: String,
        apiKey: String,
        systemPrompt: String?,
        userContent: String,
        maxTokens: Int
    ): GoogleCallResult {
        val routeKey = "${provider.id}|${apiKey.hashCode()}"
        val routes = googleRoutesFor(apiKey, routeKey)
        val primaryModel = normalizeGoogleModel(rawModel)
        val modelsToTry = if (primaryModel != "gemini-2.5-flash") {
            listOf(primaryModel, "gemini-2.5-flash")
        } else {
            listOf(primaryModel)
        }

        var lastFail: GoogleCallResult? = null
        for (route in routes) {
            for (m in modelsToTry) {
                val res = callGoogleRouteOnce(route, m, apiKey, systemPrompt, userContent, maxTokens)
                if (res.ok) {
                    googleRouteCache[routeKey] = route
                    return res
                }
                lastFail = res
                // Only retry fallback model on 404 (model not found)
                if (res.code != 404) break
            }
        }
        googleRouteCache.remove(routeKey)
        return lastFail ?: GoogleCallResult(false, 0, "", "Gagal menghubungi server Google.", primaryModel, routes.first())
    }

    suspend fun fetchModelsForPicker(providerOverride: Provider? = null): Triple<Boolean, List<String>, String> =
        withContext(Dispatchers.IO) {
            val provider = providerOverride ?: currentProvider()
            val (baseUrl, _, apiKey) = resolveConfig(provider)
            try {
                if (provider.isAnthropicNative) {
                    if (apiKey.isEmpty()) return@withContext Triple(false, emptyList(), "Isi API Key Claude terlebih dahulu.")
                    val req = Request.Builder()
                        .url("$baseUrl/models")
                        .get()
                        .header("x-api-key", apiKey)
                        .header("anthropic-version", "2023-06-01")
                        .build()
                    client.newCall(req).execute().use { resp ->
                        val body = resp.body?.string().orEmpty()
                        if (!resp.isSuccessful) {
                            return@withContext Triple(false, emptyList(), "HTTP ${resp.code}: ${extractErrorMessage(body).ifBlank { "Gagal memuat model Claude" }}")
                        }
                        val ids = mutableListOf<String>()
                        val data = JSONObject(body).optJSONArray("data")
                        if (data != null) {
                            for (i in 0 until data.length()) {
                                val id = data.optJSONObject(i)?.optString("id")?.trim().orEmpty()
                                if (id.isNotEmpty()) ids.add(id)
                            }
                        }
                        return@withContext Triple(ids.isNotEmpty(), ids, if (ids.isEmpty()) "Daftar model kosong." else "")
                    }
                }

                if (shouldUseGoogleDirect(provider, baseUrl, apiKey) && apiKey.isNotEmpty()) {
                    val req = Request.Builder()
                        .url(AI_STUDIO_NATIVE_BASE)
                        .get()
                        .header("x-goog-api-key", apiKey)
                        .build()
                    client.newCall(req).execute().use { resp ->
                        if (resp.isSuccessful) {
                            val body = resp.body?.string().orEmpty()
                            val ids = mutableListOf<String>()
                            val models = JSONObject(body).optJSONArray("models")
                            if (models != null) {
                                for (i in 0 until models.length()) {
                                    val m = models.optJSONObject(i) ?: continue
                                    val methods = m.optJSONArray("supportedGenerationMethods")?.toString().orEmpty()
                                    if (methods.isNotEmpty() && !methods.contains("generateContent")) continue
                                    val id = m.optString("name").removePrefix("models/").trim()
                                    if (id.isNotEmpty() && !isNonChatModel(id)) ids.add(id)
                                }
                            }
                            if (ids.isNotEmpty()) return@withContext Triple(true, ids, "")
                        }
                    }
                    // Vertex Express AQ. keys often don't expose listModels -> return curated Gemini list
                    return@withContext Triple(
                        true,
                        presetModelsFor(Provider.GEMINI).map { it.first },
                        ""
                    )
                }

                val (code, ids, err) = fetchModels(baseUrl, apiKey, provider)
                if (code in 200..299 && ids.isNotEmpty()) {
                    Triple(true, ids.filterNot { isNonChatModel(it) }.ifEmpty { ids }, "")
                } else {
                    Triple(false, emptyList(), "HTTP $code: ${err.ifBlank { "Gagal memuat daftar model." }}")
                }
            } catch (t: Throwable) {
                Triple(false, emptyList(), "Gagal memuat model (${t.javaClass.simpleName}).")
            }
        }

    suspend fun testConnection(providerOverride: Provider? = null): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val provider = providerOverride ?: currentProvider()
        val (baseUrl, rawModel, apiKey) = resolveConfig(provider)

        if (provider.requiresKey && apiKey.isEmpty()) {
            return@withContext Pair(false, "API Key ${provider.displayName} masih kosong.")
        }

        // Smart direct routing for Google Gemini & Antigravity AQ./AIza keys
        if (shouldUseGoogleDirect(provider, baseUrl, apiKey)) {
            if (apiKey.isEmpty()) {
                return@withContext Pair(false, "API Key ${provider.displayName} masih kosong.")
            }
            val gRes = callGoogleWithFallback(
                provider = provider,
                rawModel = rawModel,
                apiKey = apiKey,
                systemPrompt = null,
                userContent = "OK",
                maxTokens = 16
            )
            return@withContext if (gRes.ok) {
                Pair(true, "Terhubung (${googleRouteLabel(gRes.route)} • ${gRes.usedModel})")
            } else {
                val hint = when {
                    gRes.code == 401 || gRes.code == 403 ->
                        gRes.error.ifBlank { "API Key Google (AQ./AIza) ditolak. Pastikan API Vertex AI / Gemini aktif di project." }
                    gRes.code == 0 ->
                        "Gagal menghubungi server Google (${gRes.error}). Cek koneksi internet."
                    else ->
                        gRes.error.ifBlank { "Gagal memverifikasi model ${gRes.usedModel}." }
                }
                Pair(false, if (gRes.code > 0) "HTTP ${gRes.code}: $hint" else hint)
            }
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

        if (shouldUseGoogleDirect(provider, baseUrl, apiKey)) {
            if (apiKey.isEmpty()) {
                return@withContext AiResult(
                    false,
                    "API Key ${provider.displayName} belum diisi. Ketuk ikon ⚙ di kanan atas."
                )
            }
            val gRes = callGoogleWithFallback(
                provider = provider,
                rawModel = rawModel,
                apiKey = apiKey,
                systemPrompt = systemPrompt,
                userContent = clean,
                maxTokens = 480
            )
            if (!gRes.ok) {
                val hint = if (gRes.code == 401 || gRes.code == 403) {
                    "${gRes.error.ifBlank { "API Key tidak valid" }} — cek ulang API Key di Pengaturan (ikon ⚙)."
                } else {
                    gRes.error.ifBlank { "Gagal menghubungi Google (${googleRouteLabel(gRes.route)})." }
                }
                return@withContext AiResult(
                    false,
                    if (gRes.code > 0) "Gagal (${gRes.code}): $hint" else "Gagal: $hint"
                )
            }
            return@withContext if (gRes.text.isNotEmpty()) {
                AiResult(true, gRes.text.removeSurrounding("\"").trim(), gRes.usedModel)
            } else {
                AiResult(false, "AI mengembalikan respons kosong.")
            }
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
        val trimmed = body.trim()
        return try {
            val obj = if (trimmed.startsWith("[")) {
                JSONArray(trimmed).optJSONObject(0) ?: return ""
            } else {
                JSONObject(trimmed)
            }
            val err = obj.optJSONObject("error")
            err?.optString("message")?.takeIf { it.isNotBlank() }
                ?: obj.optString("message").takeIf { it.isNotBlank() }
                ?: ""
        } catch (_: Throwable) {
            ""
        }
    }
}

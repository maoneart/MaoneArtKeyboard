package com.maoneart.ioskeyboard.shortcut

import com.maoneart.ioskeyboard.preferences.KeyboardPreferences
import org.json.JSONArray
import org.json.JSONObject

data class QuickSnippet(
    val id: String,
    val title: String,
    val content: String
)

class QuickSnippetManager(private val prefs: KeyboardPreferences) {

    private val defaultSnippets = listOf(
        QuickSnippet("def_salam", "🙏 Salam Pembuka", "Assalamu'alaikum, halo kak! Ada yang bisa saya bantu?"),
        QuickSnippet("def_otw", "🚗 Lagi OTW", "Siap, sebentar lagi saya meluncur ke lokasi ya!"),
        QuickSnippet("def_terimakasih", "✨ Terima Kasih", "Terima kasih banyak ya kak, ditunggu kabar selanjutnya!"),
        QuickSnippet("def_alamat", "🏠 Template Alamat", "Alamat pengiriman: (ubah di Pengaturan > Balasan Cepat)")
    )

    fun getSnippets(): List<QuickSnippet> {
        val raw = prefs.quickSnippetsJson.trim()
        if (raw.isEmpty()) {
            return defaultSnippets
        }
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<QuickSnippet>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").ifEmpty { "snip_$i" }
                val title = obj.optString("title").trim()
                val content = obj.optString("content").trim()
                if (title.isNotEmpty() && content.isNotEmpty()) {
                    list.add(QuickSnippet(id, title, content))
                }
            }
            list
        } catch (_: Throwable) {
            defaultSnippets
        }
    }

    fun addSnippet(title: String, content: String): QuickSnippet {
        val cleanTitle = title.trim().ifEmpty { content.trim().take(18) }
        val cleanContent = content.trim()
        val current = getSnippets().toMutableList()
        val item = QuickSnippet(
            id = "snip_${System.currentTimeMillis()}",
            title = cleanTitle,
            content = cleanContent
        )
        current.add(0, item)
        saveSnippets(current)
        return item
    }

    fun updateSnippet(id: String, title: String, content: String) {
        val current = getSnippets().toMutableList()
        val idx = current.indexOfFirst { it.id == id }
        if (idx >= 0) {
            current[idx] = QuickSnippet(id, title.trim(), content.trim())
            saveSnippets(current)
        }
    }

    fun deleteSnippet(id: String) {
        val current = getSnippets().filterNot { it.id == id }
        saveSnippets(current)
    }

    private fun saveSnippets(list: List<QuickSnippet>) {
        val arr = JSONArray()
        for (item in list) {
            val obj = JSONObject()
            obj.put("id", item.id)
            obj.put("title", item.title)
            obj.put("content", item.content)
            arr.put(obj)
        }
        prefs.quickSnippetsJson = arr.toString()
    }
}

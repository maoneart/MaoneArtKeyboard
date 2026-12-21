package com.maoneart.ioskeyboard.emoji

import com.maoneart.ioskeyboard.preferences.KeyboardPreferences
import org.json.JSONArray

class KaomojiManager(private val prefs: KeyboardPreferences) {

    data class Category(
        val id: String,
        val tabLabel: String,
        val columns: Int,
        val items: List<String>
    )

    private val defaultFavorites = listOf(
        "(◕‿◕)", "(づ｡◕‿‿◕｡)づ", "¯\\_(ツ)_/¯", "(≧◡≦)",
        "★", "✦", "✓", "➜", "♥", "━━━━━━━━━━"
    )

    fun getFavorites(): List<String> {
        val raw = prefs.kaomojiFavoritesJson.trim()
        if (raw.isEmpty()) return defaultFavorites
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val s = arr.optString(i)
                if (s.isNotEmpty() && !list.contains(s)) list.add(s)
            }
            if (list.isEmpty()) defaultFavorites else list
        } catch (_: Throwable) {
            defaultFavorites
        }
    }

    fun recordUsage(item: String) {
        if (item.isEmpty()) return
        val current = getFavorites().toMutableList()
        current.remove(item)
        current.add(0, item)
        val trimmed = current.take(24)
        val arr = JSONArray()
        trimmed.forEach { arr.put(it) }
        prefs.kaomojiFavoritesJson = arr.toString()
    }

    fun getCategories(): List<Category> = listOf(
        Category("fav", "⭐ Favorit", 3, getFavorites()),
        Category(
            "happy", "😊 Lucu", 3, listOf(
                "(◕‿◕)", "(づ｡◕‿‿◕｡)づ", "(≧◡≦)",
                "ヽ(>∀<☆)ノ", "(っ˘ω˘ς )", "(´• ω •`)",
                "(ﾉ◕ヮ◕)ﾉ*:･ﾟ✧", "٩(◕‿◕｡)۶", "( ˘ ³˘)♥",
                "(❁´◡`❁)", "(*^▽^*)", "(｡♥‿♥｡)",
                "(✿◠‿◠)", "(◠‿◠✿)", "o(*￣▽￣*)ブ",
                "(つ≧▽≦)つ", "(●'◡'●)", "(☆▽☆)"
            )
        ),
        Category(
            "react", "😂 Reaksi", 3, listOf(
                "(≧▽≦)", "¯\\_(ツ)_/¯", "(¬_¬)",
                "(╯°□°)╯︵ ┻━┻", "┬─┬ノ( º _ ºノ)", "(☞ﾟヮﾟ)☞",
                "(⊙_⊙;)", "(；一_一)", "(•_•)",
                "(ಥ﹏ಥ)", "(T_T)", "(╥﹏╥)",
                "(；′⌒`)", "(°ロ°) !", "(-_-;)",
                "(¬‿¬)", "(☞ ͡° ͜ʖ ͡°)☞", "( ˘︹˘ )"
            )
        ),
        Category(
            "cheer", "🙏 Semangat", 3, listOf(
                "m(_ _)m", "(｀・ω・´)ゞ", "٩(｡•́‿•̀｡)۶",
                "ᕙ(⇀‸↼‶)ᕗ", "(๑•̀ㅂ•́)و✧", "(づ￣ ³￣)づ",
                "(っ´▽`)っ", "(*•̀ᴗ•́*)و", "(人 •͈ᴗ•͈)",
                "ヾ(＾-＾)ノ", "(ง •̀_•́)ง", "＼(＾▽＾)／",
                "(*￣3￣)╭", "( ^_^)／", "(^人^)"
            )
        ),
        Category(
            "aesthetic", "★ Estetik", 6, listOf(
                "★", "☆", "✦", "✧", "❖", "◈",
                "◇", "◆", "✓", "✔", "✕", "✖",
                "•", "◦", "▪", "▫", "➜", "➤",
                "➢", "➔", "⟵", "⟶", "♥", "♡",
                "♪", "♫", "☀", "☾", "⚡", "❄",
                "✿", "❀", "♛", "♔", "∞", "§"
            )
        ),
        Category(
            "dividers", "━ Garis", 2, listOf(
                "━━━━━━━━━━", "──────────",
                "══════════", "•────────•",
                "✦ ────── ✦", "❖ ────── ❖",
                "╔════════╗", "╚════════╝",
                "『 』", "【 】",
                "「 」", "《 》",
                "〔 〕", "★彡  彡★"
            )
        )
    )
}

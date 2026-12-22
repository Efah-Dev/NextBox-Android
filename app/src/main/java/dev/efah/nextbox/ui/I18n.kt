package dev.efah.nextbox.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.efah.nextbox.nbcore.Nbcore
import java.util.concurrent.ConcurrentHashMap
import java.util.Locale

/**
 * UI language. Source strings are Simplified Chinese and double as keys; the
 * dictionaries live in the Go core (shared with the desktop app), so a string
 * crosses JNI once and is cached here afterwards.
 */
object Lang {
    /** "zh-CN", "zh-TW" or "en". Compose state: reading it in a composable follows language changes. */
    var current by mutableStateOf("zh-CN")
        private set

    private val cache = ConcurrentHashMap<String, String>()

    /** Applies the language preference ("auto" follows the system language). */
    fun apply(pref: String) {
        val lang = if (pref == "auto") fromSystem() else pref
        Nbcore.setLanguage(lang)
        cache.clear()
        current = lang
    }

    private fun fromSystem(): String {
        val l = Locale.getDefault()
        return when {
            l.language != "zh" -> "en"
            l.script == "Hant" || l.country in setOf("TW", "HK", "MO") -> "zh-TW"
            else -> "zh-CN"
        }
    }

    internal fun translate(s: String): String {
        if (current == "zh-CN" || s.isEmpty()) return s
        return cache.getOrPut(s) { runCatching { Nbcore.translate(s) }.getOrDefault(s) }
    }
}

/**
 * 3.0: what the code, the stored data and NextBox for Windows call a policy group (分组代理) is
 * shown as 代理组 on the phone (线路 for a few days of the 3.0 drafts; the user chose 代理组): "分组" (where nodes are kept) and "分组代理" (one node picked out of
 * several) were told apart by two characters only. The source strings keep the old word, since
 * they are the keys of the dictionaries shared with the desktop app; the word is changed where a
 * text is shown (here, and in the toasts for messages that come from the core). English keeps
 * "policy group".
 */
fun wording(text: String): String =
    if (text.contains("分组代理") || text.contains("分組代理")) text.replace("分组代理", "代理组").replace("分組代理", "代理組") else text

/**
 * A message of failure in words a person can act on, as the toast shows it: what failed, then why
 * and what to try. The core knows the faults everybody meets (no answer in time, a name that
 * does not resolve, a server that says 403) and says them the way NextBox for Windows does; any
 * other message stays as it is, and so does one of several lines.
 */
fun explained(text: String): String {
    if (text.isEmpty() || text.contains('\n')) return text
    return runCatching {
        val told = org.json.JSONObject(Nbcore.explainError(text))
        val title = told.optString("title")
        val detail = told.optString("detail")
        when {
            title.isEmpty() -> text
            detail.isEmpty() -> title
            else -> title + (if (Lang.current == "en") ": " else "：") + detail
        }
    }.getOrDefault(text)
}

/** Translates a Simplified Chinese source string into the current UI language. */
fun T(s: String): String = wording(Lang.translate(s))

/** [T] for format strings: T("已选 %d 个", n). */
fun T(s: String, vararg args: Any?): String = String.format(Locale.US, wording(Lang.translate(s)), *args)

package com.uni404.speechkit.edge.fetch

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

/** What one fetch step does: list a GitHub repo's files, read a page or file, or list a page's links. */
enum class FetchDo(val key: String) {
    FILES("files"), READ("read"), LINKS("links");

    companion object {
        fun of(key: String): FetchDo? = entries.firstOrNull { it.key == key.trim().lowercase() }
    }
}

/** One step in the review list. [problem] set: shown, but never fetched. */
data class FetchItem(val what: FetchDo, val url: String, val from: Int = 0, val problem: String? = null) {
    val allowed: Boolean get() = problem == null
}

/**
 * Turns what was pasted (an AI's reply, usually) into the review list. JSON like
 * `{"fetch":[{"do":"read","url":"https://…","from":0}]}` anywhere in the text, even inside a code
 * fence or next to other words; with no such JSON, every link in the text becomes a `read` from 0.
 * Nothing here touches the network: each item only gets a [FetchItem.problem] if its URL can't be
 * fetched at all (not HTTPS, a private address, …).
 */
object FetchPlan {
    const val MAX_INPUT = 300_000
    const val MAX_ITEMS = 50
    private const val MAX_TRIES = 400

    fun parse(input: String): List<FetchItem> {
        val text = input.take(MAX_INPUT)
        val json = fromJson(text)
        val items = json.ifEmpty { links(text).map { FetchItem(FetchDo.READ, it, 0) } }
        return items.map { it.copy(problem = it.problem ?: FetchGuard.problem(it.url)) }
            .distinctBy { Triple(it.what, it.url, it.from) }
            .take(MAX_ITEMS)
    }

    /** Every `{"fetch":[…]}` object in the text, in order. */
    internal fun fromJson(text: String): List<FetchItem> {
        val out = ArrayList<FetchItem>()
        var i = text.indexOf('{')
        var tries = 0
        while (i >= 0 && tries++ < MAX_TRIES) {
            val obj = runCatching { JSONTokener(text.substring(i)).nextValue() as? JSONObject }.getOrNull()
            val arr = obj?.opt("fetch") as? JSONArray
            if (arr != null) {
                for (k in 0 until arr.length()) {
                    val o = arr.optJSONObject(k) ?: continue
                    val url = o.optString("url", "").trim()
                    if (url.isEmpty()) continue
                    val doKey = o.optString("do", "read")
                    val what = FetchDo.of(doKey)
                    val from = o.optInt("from", 0).coerceAtLeast(0)
                    out += if (what == null) FetchItem(FetchDo.READ, url, from, "Unknown action \"${doKey.take(20)}\"")
                    else FetchItem(what, url, from)
                }
                // Skip past this object: its inner objects have no "fetch" of their own anyway.
                val end = text.indexOf("]", i).let { if (it < 0) i + 1 else it }
                i = text.indexOf('{', end)
            } else i = text.indexOf('{', i + 1)
        }
        return out
    }

    private val LINK = Regex("""\b[a-zA-Z][a-zA-Z0-9+.\-]{1,20}://[^\s<>"'`]+""")

    /** Links in plain text, with stray punctuation trimmed off the end. */
    internal fun links(text: String): List<String> =
        LINK.findAll(text).map { trimLink(it.value) }.filter { it.contains("://") && !it.endsWith("://") }.distinct().toList()

    /**
     * Trailing quotes, commas and sentence ends come off. A closing `)` or `]` comes off only
     * when the link has no matching opening one (a Wikipedia link keeps its brackets).
     */
    internal fun trimLink(raw: String): String {
        var s = raw
        while (s.isNotEmpty()) {
            val c = s.last()
            val drop = when (c) {
                '"', '\'', ',', '.', ';', ':', '!', '?', '`', '>' -> true
                ')' -> s.count { it == '(' } < s.count { it == ')' }
                ']' -> s.count { it == '[' } < s.count { it == ']' }
                '}' -> s.count { it == '{' } < s.count { it == '}' }
                else -> false
            }
            if (!drop) break
            s = s.dropLast(1)
        }
        return s
    }

    /** The JSON that asks for one more step, ready to paste back to the AI or into the drawer. */
    fun request(what: FetchDo, url: String, from: Int): String =
        "{\"fetch\":[{\"do\":\"${what.key}\",\"url\":" + JSONObject.quote(url).replace("\\/", "/") + ",\"from\":$from}]}"
}

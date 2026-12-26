package com.uni404.speechkit.tts

import android.speech.tts.TextToSpeech
import com.uni404.speechkit.engine.TextPacker
import com.uni404.speechkit.engine.Voice
import com.uni404.speechkit.engine.Voices

/**
 * What Android's text-to-speech sees of Kokoro: the American and British English voices
 * (yours from the Voice lab first), their names and locales, and the small conversions the
 * service needs. Kept apart from the service so it can be tested on its own.
 */
object SystemVoices {
    private const val PREFIX = "kokoro-"

    /** Voice lab voices first, then the stock English voices, best-graded first. */
    fun all(): List<Voice> =
        Voices.custom.filter { it.english } +
            (Voices.BY_LANGUAGE["American English"].orEmpty() + Voices.BY_LANGUAGE["British English"].orEmpty())

    /** Like "en-us-x-kokoro-af_heart", or "en-gb-x-kokoro-mine-1001" for a Voice lab voice. */
    fun name(v: Voice): String =
        (if (v.british) "en-gb-x-" else "en-us-x-") + PREFIX + if (v.recipe != null) "mine-${v.id}" else v.code

    fun byName(name: String?): Voice? {
        val tail = name?.substringAfter("-x-$PREFIX", "")?.takeIf { it.isNotEmpty() } ?: return null
        if (tail.startsWith("mine-")) return tail.removePrefix("mine-").toIntOrNull()?.let { id -> Voices.custom.firstOrNull { it.id == id } }
        return Voices.sidOf(tail)?.let { Voices.ALL[it] }?.takeIf { it.english }
    }

    /** ISO 3166 alpha-3 country of [v]: "USA" or "GBR". */
    fun country(v: Voice): String = if (v.british) "GBR" else "USA"

    private fun isEnglish(lang: String?) = lang?.lowercase() in setOf("eng", "en")
    private fun isUs(c: String?) = c?.uppercase() in setOf("USA", "US")
    private fun isGb(c: String?) = c?.uppercase() in setOf("GBR", "GB")

    /** Android's answer for a locale: English US/UK fully, other English by language, the rest not. */
    fun status(lang: String?, country: String?): Int = when {
        !isEnglish(lang) -> TextToSpeech.LANG_NOT_SUPPORTED
        isUs(country) || isGb(country) -> TextToSpeech.LANG_COUNTRY_AVAILABLE
        else -> TextToSpeech.LANG_AVAILABLE
    }

    /** The country Kokoro reads for a request: UK for GB, US for anything else. */
    fun normalCountry(country: String?): String = if (isGb(country)) "GBR" else "USA"

    /**
     * The voice for a request with no voice named: the one picked for other apps, else the
     * app's own voice, when it fits the country; otherwise the best voice for that country.
     */
    fun default(systemVoice: Int, appVoice: Int, country: String?): Voice {
        val gb = normalCountry(country) == "GBR"
        listOf(systemVoice, appVoice).filter { it >= 0 }.forEach { id ->
            val v = Voices.byId(id)
            if (v.english && v.british == gb && (id < Voices.CUSTOM_BASE || v.recipe != null)) return v
        }
        val list = all().filter { it.british == gb && it.recipe == null }
        return list.firstOrNull() ?: Voices.ALL[3]
    }

    /** Android's speech rate (100 = normal) as Kokoro's speed, kept to 0.5..2. */
    fun rate(speechRate: Int): Float = (speechRate / 100f).let { if (it <= 0f) 1f else it }.coerceIn(0.5f, 2f)

    /** Float samples (-1..1, clamped) as little-endian signed 16-bit PCM. */
    fun pcm16(a: FloatArray): ByteArray {
        val out = ByteArray(a.size * 2)
        for (i in a.indices) {
            val s = (a[i].coerceIn(-1f, 1f) * 32767f).toInt()
            out[2 * i] = (s and 0xff).toByte()
            out[2 * i + 1] = ((s shr 8) and 0xff).toByte()
        }
        return out
    }

    /**
     * One piece as sentences, so the first sound comes quickly and a stop lands between
     * sentences. Each keeps the piece's voice; the last keeps the piece's own pause.
     */
    fun sentences(p: TextPacker.Piece): List<TextPacker.Piece> {
        val parts = ArrayList<String>()
        var start = 0
        for (m in BREAK.findAll(p.text)) {
            val left = p.text.substring(start, m.range.first)
            // "Dr. Smith", "J. R. R. Tolkien", "e.g. this": not the end of a sentence
            val lastWord = left.trimEnd().substringAfterLast(' ').lowercase()
            if (lastWord in ABBREVIATIONS || Regex("""^\(?[a-z]\.$""").matches(lastWord)) continue
            parts += left.trim()
            start = m.range.last + 1
        }
        parts += p.text.substring(start).trim()
        val kept = parts.filter { it.isNotEmpty() }
        if (kept.size <= 1) return listOf(p)
        return kept.mapIndexed { i, t ->
            TextPacker.Piece(t, if (i == kept.lastIndex) p.pauseMs else TextPacker.PAUSE_SENTENCE, p.voiceId)
        }
    }

    /** The space after a sentence's end mark (and any closing quote or bracket). */
    private val BREAK = Regex("""(?<=[.!?…]["'”’)\]]{0,2})\s+""")
    private val ABBREVIATIONS = setOf(
        "mr.", "mrs.", "ms.", "dr.", "prof.", "st.", "jr.", "sr.", "mt.", "vs.", "etc.", "e.g.", "i.e.",
        "no.", "inc.", "ltd.", "co.", "u.s.", "u.k.", "approx.", "dept.", "fig.", "vol.", "ch.",
    )

    /** [n] bytes in slices of at most [max], as (offset, length) pairs. */
    fun slices(n: Int, max: Int): List<Pair<Int, Int>> {
        val step = max.coerceAtLeast(2) and 1.inv() // whole samples
        return (0 until n step step).map { it to minOf(step, n - it) }
    }
}

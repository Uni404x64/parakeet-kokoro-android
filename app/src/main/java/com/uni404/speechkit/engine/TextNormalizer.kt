package com.uni404.speechkit.engine

/**
 * Kokoro in sherpa-onnx 2.x reads words only from its lexicon. Anything the
 * lexicon doesn't have (digits, $, %, "NPU", quotes stuck to words) is
 * silently skipped. This turns text into words Kokoro can say:
 *
 *  - numbers, years, decimals, money, percentages, ordinals, times, & and the like
 *  - ALL-CAPS acronyms it doesn't know get spelled: NPU -> N P U
 *  - CamelCase and glued words get split into words it knows: SpeechKit -> speech kit
 *  - your own pronunciations ("Uni = you knee") win over everything
 *  - whatever is still unknown is reported so you can add a pronunciation
 */
object TextNormalizer {

    class Result(val text: String, val unknown: List<String>, val guessed: List<String>)

    /**
     * [keepCaps]: leave short ALL-CAPS words (NPU, NASA) whole, for the natural reader, which
     * spells or reads them itself with the right stress.
     */
    fun normalize(
        input: String, known: (String) -> Boolean, subs: Map<String, String>,
        keepCaps: Boolean = false,
        /** Say symbols in code, paths and links out loud (slash, dot, underscore) instead of dropping them. */
        verbatim: Boolean = false,
    ): Result {
        var t = input
        t = cleanUnicode(t)
        t = applySubs(t, subs)
        if (verbatim) t = verbatimSymbols(t)
        t = symbols(t)
        t = money(t)
        t = percents(t)
        t = units(t)
        t = ordinals(t)
        t = times(t)
        t = decades(t)
        t = years(t)
        t = versions(t)
        t = decimals(t)
        t = numbersWithCommas(t)
        t = alnumSplit(t, known)
        t = negatives(t)
        t = integers(t)
        t = stripStuckSymbols(t)
        val unknown = LinkedHashSet<String>()
        val guessed = LinkedHashSet<String>()
        t = words(t, known, unknown, guessed, keepCaps)
        t = t.replace(Regex("[ \\t]+"), " ").replace(Regex(" ?\\n ?"), "\n")
            .replace(Regex(" +([,.!?;:])"), "$1").replace(Regex("([,.!?;:])(?=[A-Za-z])"), "$1 ").trim()
        return Result(t, unknown.toList(), guessed.toList())
    }

    // ------------------------------------------------------------------ steps

    private fun cleanUnicode(s: String): String = s
        .replace('\u2019', '\'').replace('\u2018', '\'').replace('\u02BC', '\'')
        .replace('\u201C', '"').replace('\u201D', '"')
        .replace('\u00A0', ' ').replace('\u2009', ' ').replace('\u202F', ' ')
        .replace("\u2026", "...")
        .replace(Regex("\\s*[\u2014\u2013]\\s*"), ", ")
        .replace(Regex("(?<=\\s)--(?=\\s)"), ",")

    private fun applySubs(s: String, subs: Map<String, String>): String {
        if (subs.isEmpty()) return s
        var t = s
        // longest first, so "New York" wins over "New"
        for ((k, v) in subs.entries.sortedByDescending { it.key.length }) {
            t = Regex("(?<![A-Za-z'])" + Regex.escape(k) + "(?![A-Za-z'])", RegexOption.IGNORE_CASE).replace(t) { " $v " }
        }
        return t
    }

    private fun symbols(s: String): String {
        var t = s
        t = t.replace(Regex("(?<=\\S)\\s*&\\s*(?=\\S)"), " and ").replace("&", " and ")
        t = t.replace(Regex("(?i)\\bw/(?=\\s)"), "with")
        t = t.replace(Regex("(?i)\\bvs\\.?(?=\\s)"), "versus")
        t = t.replace(Regex("(?i)\\be\\.g\\.,?"), "for example,")
        t = t.replace(Regex("(?i)\\bi\\.e\\.,?"), "that is,")
        t = t.replace(Regex("(?<=\\d)\\s*\\+\\s*(?=\\d)"), " plus ")
        t = t.replace(Regex("(?<=\\d)\\s*=\\s*(?=\\d)"), " equals ")
        t = t.replace(Regex("(?<=\\d)(\\s+[x\u00D7]\\s+|\\s*\u00D7\\s*)(?=\\d)"), " by ")
        t = t.replace(Regex("#(?=\\d)"), "number ")
        t = t.replace(Regex("(?<=\\d)\\s*\u00B0\\s*([CF])\\b")) { if (it.groupValues[1] == "C") " degrees Celsius" else " degrees Fahrenheit" }
        t = t.replace("\u00B0", " degrees")
        t = t.replace(Regex("@(?=\\s)"), " at ")
        // links: https://www.youtube.com/watch -> youtube dot com
        t = t.replace(Regex("(?i)https?://(www\\.)?"), "")
        t = t.replace(Regex("(?i)\\b([a-z0-9-]+)\\.(com|org|net|io|dev|app|ai|co|gov|edu|tv|gg|me|uk)\\b(/\\S*)?")) { "${it.groupValues[1]} dot ${it.groupValues[2]}" }
        return t
    }

    /** github.com/Uni404x64 -> github dot com slash Uni404x64 */
    private fun verbatimSymbols(s: String): String {
        var t = s
        t = t.replace("://", " colon slash slash ")
        t = t.replace(Regex("(?<=[A-Za-z0-9])\\.(?=[A-Za-z])"), " dot ")
        val names = mapOf(
            '/' to "slash", '\\' to "backslash", '_' to "underscore", '|' to "pipe", '~' to "tilde", '*' to "star",
            '<' to "less than", '>' to "greater than", '=' to "equals", '{' to "open brace", '}' to "close brace",
            '^' to "caret", '`' to "backtick",
        )
        t = t.map { c -> names[c]?.let { " $it " } ?: c.toString() }.joinToString("")
        t = t.replace(Regex("#(?!\\d)"), " hash ").replace(Regex("(?<=\\S)@(?=\\S)"), " at ")
        return t
    }

    /** 64GB, 1.15x, 44.1kHz, 120fps, 24/7, 1/2 -> words. */
    private fun units(s: String): String {
        var t = s
        t = t.replace(Regex("\\b24/7\\b"), " twenty four seven ")
        val fractions = mapOf("1/2" to "one half", "1/3" to "one third", "2/3" to "two thirds", "1/4" to "one quarter", "3/4" to "three quarters")
        t = Regex("(?<![\\d/])([123])/([234])(?![\\d/])").replace(t) { fractions[it.value]?.let { f -> " $f " } ?: it.value }
        t = Regex("(\\d+(?:\\.\\d+)?)\\s?(" + UNITS.keys.joinToString("|") { Regex.escape(it) } + ")\\b").replace(t) { m ->
            val (num, unit) = m.destructured
            val (one, many) = UNITS.getValue(unit)
            " ${numberPhrase(num)} ${if (num == "1") one else many} "
        }
        // 1.15x, 2x faster -> one point one five times
        t = Regex("(?<![\\w.])(\\d+(?:\\.\\d+)?)x\\b").replace(t) { " ${numberPhrase(it.groupValues[1])} times " }
        return t
    }

    private val UNITS = mapOf(
        "KB" to ("kilobyte" to "kilobytes"), "MB" to ("megabyte" to "megabytes"), "GB" to ("gigabyte" to "gigabytes"),
        "TB" to ("terabyte" to "terabytes"), "kHz" to ("kilohertz" to "kilohertz"), "MHz" to ("megahertz" to "megahertz"),
        "GHz" to ("gigahertz" to "gigahertz"), "Hz" to ("hertz" to "hertz"), "ms" to ("millisecond" to "milliseconds"),
        "fps" to ("frame per second" to "frames per second"), "mph" to ("mile per hour" to "miles per hour"),
        "km" to ("kilometer" to "kilometers"), "kg" to ("kilogram" to "kilograms"), "cm" to ("centimeter" to "centimeters"),
        "mm" to ("millimeter" to "millimeters"), "mAh" to ("milliamp hour" to "milliamp hours"), "lbs" to ("pound" to "pounds"),
    )

    private val SCALE = mapOf(
        "k" to "thousand", "thousand" to "thousand",
        "m" to "million", "mm" to "million", "million" to "million",
        "b" to "billion", "bn" to "billion", "billion" to "billion",
        "t" to "trillion", "tn" to "trillion", "trillion" to "trillion",
    )

    private fun money(s: String): String {
        val re = Regex("([\$\u00A3\u20AC])\\s?(\\d[\\d,]*)(?:\\.(\\d+))?(?:\\s?(k|mm|m|bn|b|tn|t|thousand|million|billion|trillion)\\b)?", RegexOption.IGNORE_CASE)
        return re.replace(s) { m ->
            val (sym, whole, frac, scaleRaw) = m.destructured
            val (one, many, centOne, centMany) = when (sym) {
                "\u00A3" -> listOf("pound", "pounds", "penny", "pence")
                "\u20AC" -> listOf("euro", "euros", "cent", "cents")
                else -> listOf("dollar", "dollars", "cent", "cents")
            }
            val n = whole.replace(",", "").toBigIntegerOrNull() ?: return@replace m.value
            val scale = SCALE[scaleRaw.lowercase()]
            if (scale != null) {
                val num = if (frac.isNotEmpty()) "${Num.cardinal(n)} point ${Num.digits(frac)}" else Num.cardinal(n)
                return@replace " $num $scale $many "
            }
            val main = "${Num.cardinal(n)} ${if (n == java.math.BigInteger.ONE) one else many}"
            val cents = frac.takeIf { it.isNotEmpty() }?.padEnd(2, '0')?.take(2)?.toInt() ?: 0
            if (cents == 0) " $main " else " $main and ${Num.cardinal(cents.toLong())} ${if (cents == 1) centOne else centMany} "
        }
    }

    private fun percents(s: String) =
        Regex("(\\d[\\d,]*(?:\\.\\d+)?)\\s?%").replace(s) { " ${numberPhrase(it.groupValues[1])} percent " }

    private fun ordinals(s: String) =
        Regex("\\b(\\d[\\d,]*)(st|nd|rd|th)\\b", RegexOption.IGNORE_CASE).replace(s) {
            val n = it.groupValues[1].replace(",", "").toLongOrNull() ?: return@replace it.value
            " ${Num.ordinal(n)} "
        }

    private fun times(s: String) =
        Regex("\\b(\\d{1,2}):(\\d{2})(?::(\\d{2}))?(\\s?([ap])\\.?\\s?m\\b\\.?)?", RegexOption.IGNORE_CASE).replace(s) { m ->
            val h = m.groupValues[1].toInt()
            val min = m.groupValues[2].toInt()
            val ap = m.groupValues[5].lowercase()
            if (h > 24 || min > 59) return@replace m.value
            val hourWords = Num.cardinal(h.toLong())
            val minWords = when {
                min == 0 -> if (ap.isEmpty()) "o'clock" else ""
                min < 10 -> "oh ${Num.cardinal(min.toLong())}"
                else -> Num.cardinal(min.toLong())
            }
            val suffix = when (ap) { "a" -> " A M"; "p" -> " P M"; else -> "" }
            " $hourWords $minWords$suffix ".replace(Regex(" +"), " ")
        }

    private fun decades(s: String) =
        Regex("\\b(1[1-9]|20)(\\d)0'?s\\b").replace(s) { m ->
            val y = (m.groupValues[1] + m.groupValues[2] + "0").toInt()
            val words = yearWords(y)
            " " + pluralize(words) + " "
        } .replace(Regex("(?<![\\w\$])'(\\d)0s\\b")) { " ${pluralize(Num.cardinal((it.groupValues[1] + "0").toLong()))} " }

    private fun pluralize(w: String) = when {
        w.endsWith("y") -> w.dropLast(1) + "ies"
        w.endsWith("hundred") || w.endsWith("thousand") -> w + "s"
        else -> w + "s"
    }

    private fun years(s: String) =
        // 1100-2099 standing alone, not part of a longer number or a decimal
        Regex("(?<![\\d.,\$])\\b(1[1-9]\\d{2}|20\\d{2})\\b(?![.,]\\d)").replace(s) { " ${yearWords(it.value.toInt())} " }

    fun yearWords(y: Int): String {
        if (y in 2000..2009) return if (y == 2000) "two thousand" else "two thousand ${Num.cardinal((y - 2000).toLong())}"
        val hi = y / 100
        val lo = y % 100
        return when {
            lo == 0 -> "${Num.cardinal(hi.toLong())} hundred"
            lo < 10 -> "${Num.cardinal(hi.toLong())} oh ${Num.cardinal(lo.toLong())}"
            else -> "${Num.cardinal(hi.toLong())} ${Num.cardinal(lo.toLong())}"
        }
    }

    /** 2.0.4 -> two point zero point four */
    private fun versions(s: String) =
        Regex("(?<![\\d.])\\d+(\\.\\d+){2,}(?![\\d])").replace(s) { m ->
            " " + m.value.split('.').joinToString(" point ") { numberPhrase(it) } + " "
        }

    private fun decimals(s: String) =
        Regex("(?<![\\d.])(\\d[\\d,]*)\\.(\\d+)(?![\\d.])").replace(s) { " ${numberPhrase(it.value)} " }

    private fun numbersWithCommas(s: String) =
        Regex("(?<![\\d.])\\d{1,3}(,\\d{3})+(?![\\d])").replace(s) { " ${numberPhrase(it.value)} " }

    /** S25 -> S 25, 3070Ti -> 3070 T i, mp3 -> M P 3 (unknown letter parts get spelled). */
    private fun alnumSplit(s: String, known: (String) -> Boolean) =
        Regex("\\b(?=[A-Za-z]*\\d)(?=\\d*[A-Za-z])[A-Za-z0-9]+\\b").replace(s) { m ->
            Regex("[A-Za-z]+|\\d+").findAll(m.value).joinToString(" ") { part ->
                val p = part.value
                when {
                    p[0].isDigit() -> p
                    p.length == 1 -> p
                    p.length > 2 && known(p.lowercase()) -> p
                    p.length <= 2 || p.all { it.isUpperCase() } -> p.uppercase().toCharArray().joinToString(" ")
                    else -> p
                }
            }.let { " $it " }
        }

    private fun negatives(s: String) = Regex("(?<![\\w\\d])-(?=\\d)").replace(s, " minus ")

    private fun integers(s: String) =
        Regex("\\d+").replace(s) { " ${numberPhrase(it.value)} " }

    /** Quotes, brackets and the like glued to a word make Kokoro skip the whole word. */
    private fun stripStuckSymbols(s: String): String {
        var t = s
        t = t.replace(Regex("[\"()\\[\\]{}<>*_~`|\\\\^]"), " ")
        t = t.replace(Regex("(?<=\\w)/(?=\\w)"), " ")
        t = t.replace("/", " ")
        t = t.replace(Regex("(?<![\\w])'|'(?![\\w])"), " ")
        t = t.replace(Regex("(?<=\\s|^)-+|-+(?=\\s|$)"), " ")
        t = t.replace("#", " ").replace("+", " plus ").replace("=", " equals ").replace("%", " percent ")
        t = t.replace("\$", " dollars ").replace("@", " at ")
        return t
    }

    private val PLURAL_CAPS = Regex("[A-Z]{2,5}s")
    private val CAMEL = Regex("(?<=[a-z])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])")

    private fun words(s: String, known: (String) -> Boolean, unknown: MutableSet<String>, guessed: MutableSet<String>, keepCaps: Boolean): String {
        // Most of a line in caps is shouting, not acronyms
        val letters = s.count { it.isLetter() }
        val shouting = letters > 40 && s.count { it.isUpperCase() } > letters * 0.7
        return Regex("[A-Za-z][A-Za-z']*").replace(s) { m ->
            val w = m.value
            val lw = w.lowercase()
            // GPUs, APIs -> G P U's, A P I's (checked first: "apis" is a real word)
            if (!shouting && PLURAL_CAPS.matches(w)) {
                val spelled = w.dropLast(1).toCharArray()
                val last = spelled.last().lowercaseChar() + "'s"
                return@replace if (known(last)) spelled.dropLast(1).joinToString(" ") { it.toString() } + " " + last
                else spelled.joinToString(" ")
            }
            if (known(lw)) return@replace w

            // possessive / plural forms of known words
            if (lw.endsWith("'s")) {
                val base = lw.dropLast(2)
                if (known(base + "s")) return@replace base + "s"
                if (known(base)) return@replace base
            }
            val isCaps = w.length in 2..6 && w.all { it.isUpperCase() || it == '\'' }
            if (isCaps && !shouting && keepCaps) return@replace w
            if (isCaps && !shouting) return@replace w.filter { it.isLetter() }.toCharArray().joinToString(" ")
            // SpeechKit -> speech kit
            val camel = w.split(CAMEL).filter { it.isNotEmpty() }
            if (camel.size > 1 && camel.all { known(it.lowercase()) || (it.length in 2..5 && it.all { c -> c.isUpperCase() }) }) {
                return@replace camel.joinToString(" ") { p -> if (known(p.lowercase())) p else p.toCharArray().joinToString(" ") }
            }
            // glued words: speechkit -> speech kit
            split(lw, known)?.let { parts ->
                guessed.add(w)
                return@replace parts.joinToString(" ")
            }
            unknown.add(w)
            w
        }
    }

    /** Break an unknown word into up to 3 known pieces (3+ letters each). */
    private fun split(w: String, known: (String) -> Boolean, depth: Int = 0): List<String>? {
        if (w.isEmpty()) return emptyList()
        if (depth >= 3 || w.length < 3) return null
        for (cut in w.length downTo 3) {
            val head = w.substring(0, cut)
            if (!known(head)) continue
            if (cut == w.length) return if (depth == 0) null else listOf(head)
            val rest = split(w.substring(cut), known, depth + 1) ?: continue
            return listOf(head) + rest
        }
        return null
    }

    private fun numberPhrase(raw: String): String {
        val t = raw.replace(",", "")
        val dot = t.indexOf('.')
        if (dot >= 0) {
            val whole = t.substring(0, dot).ifEmpty { "0" }
            return "${numberPhrase(whole)} point ${Num.digits(t.substring(dot + 1))}"
        }
        if (t.length > 1 && t.startsWith("0")) return Num.digits(t)
        if (t.length > 15) return Num.digits(t)
        return Num.cardinal(t.toBigInteger())
    }
}

/** English number words. */
object Num {
    private val ONES = arrayOf(
        "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
        "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
    )
    private val TENS = arrayOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
    private val SCALES = arrayOf("", "thousand", "million", "billion", "trillion", "quadrillion")

    fun cardinal(n: java.math.BigInteger): String =
        if (n.bitLength() < 63) cardinal(n.toLong()) else digits(n.toString())

    fun cardinal(n: Long): String {
        if (n < 0) return "minus " + cardinal(-n)
        if (n < 20) return ONES[n.toInt()]
        val parts = ArrayList<String>()
        var rest = n
        var scale = 0
        while (rest > 0) {
            val chunk = (rest % 1000).toInt()
            if (chunk != 0) parts.add(0, (under1000(chunk) + " " + SCALES[scale]).trim())
            rest /= 1000
            scale++
        }
        return parts.joinToString(" ")
    }

    private fun under1000(n: Int): String {
        val h = n / 100
        val r = n % 100
        val sb = StringBuilder()
        if (h > 0) sb.append(ONES[h]).append(" hundred")
        if (r > 0) {
            if (sb.isNotEmpty()) sb.append(' ')
            if (r < 20) sb.append(ONES[r]) else {
                sb.append(TENS[r / 10]); if (r % 10 != 0) sb.append(' ').append(ONES[r % 10])
            }
        }
        return sb.toString()
    }

    fun digits(s: String) = s.filter { it.isDigit() }.map { ONES[it - '0'] }.joinToString(" ")

    fun ordinal(n: Long): String {
        val c = cardinal(n)
        val last = c.substringAfterLast(' ')
        val head = c.dropLast(last.length)
        val ord = when (last) {
            "one" -> "first"; "two" -> "second"; "three" -> "third"; "five" -> "fifth"
            "eight" -> "eighth"; "nine" -> "ninth"; "twelve" -> "twelfth"
            else -> if (last.endsWith("y")) last.dropLast(1) + "ieth" else last + "th"
        }
        return head + ord
    }
}

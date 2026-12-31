package com.whopclips.app.core

/** One campaign requirement. check: auto = measured, manual = the user confirms, note = information. */
data class Rule(val type: String, val label: String, val text: String, var kind: String, val num: Double? = null, val list: List<String> = emptyList(), val position: String? = null, val start: Double? = null, val end: Double? = null,
                val hasTime: Boolean = false, val question: String = "", val check: String = "auto", var on: Boolean = true)
data class Check(val label: String, val text: String, val kind: String, val status: String, val detail: String)
/** Facts measured from a finished file. */
class Facts(val duration: Double, val width: Int, val height: Int, val codec: String, val captionsSeen: Boolean, val logoSeen: Boolean?, val logoDetail: String, val hasLogoFile: Boolean, val captionsOn: Boolean)

object Rules {
    private val LABEL = mapOf("min_duration" to "Minimum duration", "max_duration" to "Maximum duration", "language" to "Language", "logo" to "Logo", "logo_clear" to "Logo not covered", "captions" to "Captions", "no_captions" to "No captions", "headline" to "Headline", "hashtags" to "Hashtags",
        "mentions" to "Mentions", "title" to "Title wording", "description" to "Description wording", "aspect" to "Shape", "resolution" to "Resolution", "format" to "File format", "no_music" to "No added music", "banned_words" to "Banned words", "content" to "Content restriction",
        "platform" to "Platform", "audience" to "Audience", "posting" to "Posting instruction", "no_watermark" to "No other watermarks", "info" to "Note", "other" to "Other requirement")
    private val LANGS = "english spanish portuguese french german italian hindi arabic russian japanese korean chinese mandarin dutch polish turkish indonesian urdu bengali vietnamese thai ukrainian romanian swedish greek hebrew tagalog filipino".split(" ")
    private fun x(s: String) = Regex(s, RegexOption.IGNORE_CASE)
    private const val U = """(?:seconds|second|secs|sec|s|minutes|minute|mins|min|m)"""
    private const val N = """(\d+:\d{2}|\d+(?:\.\d+)?)"""
    private val NEG = x("""\b(no|not|never|don'?t|do not|cannot|can'?t|avoid|without|prohibited|forbidden|banned|must not|isn'?t allowed|not allowed)\b""")
    private val NEGSEC = x("""don'?t|prohibit|forbid|banned|not allowed|avoid|never""")
    private val OPT = x("""\b(optional|recommended?|preferr?(ed|ably)|ideally|bonus|encouraged?|suggest(ed)?|nice to have|should try|if possible|feel free)\b""")

    private fun secs(n: String, u: String?): Double = if (":" in n) n.split(":").let { it[0].toDouble() * 60 + it[1].toDouble() } else n.toDouble() * if (u?.startsWith("m", true) == true) 60 else 1
    private fun MatchResult.g(i: Int) = groupValues.getOrNull(i)?.ifEmpty { null }
    private fun has(p: String, t: String) = x(p).containsMatchIn(t)

    fun understand(text: String): List<Rule> {
        val out = ArrayList<Rule>(); var section = ""; var bulleted = false
        for (raw in text.replace("\r", "").split("\n")) {
            if (raw.isBlank()) continue
            val bullet = has("""^\s*([>*•●▪◦\-–—✅❌✔✖☑🚫⚠👉]|\(?\d{1,2}[.)]\s)""", raw)
            if (section.isNotEmpty() && bulleted && !bullet) section = ""
            bulleted = bullet
            val s = (if (has("""^\s*#\w""", raw)) raw else raw.replace(Regex("""^[\s>*•●▪◦\-–—✅❌✔✖☑🚫⚠️👉]*(?:\(?\d{1,2}[.)]\s+)?"""), "")).trim().trim('*', '_', ' ')
            if (s.isEmpty()) continue
            if (s.endsWith(":") && s.length < 60 || Regex("""(do'?s|don'?ts|requirements?|rules?|prohibited( content)?|optional|recommended|bonus)""", RegexOption.IGNORE_CASE).matches(s)) { section = s.trimEnd(':').lowercase(); bulleted = false; continue }
            val mark = Regex("""^\s*[-*•]?\s*(❌|🚫|✖)""").containsMatchIn(raw)
            for (p in s.split(Regex("""(?<=[.;!?])\s+(?=[A-Z#@0-9])"""))) p.trim(' ', '.', ';').takeIf { it.isNotEmpty() }?.let { out += line(if (mark) "prohibited" else section, it) }
        }
        val lo = out.filter { it.type == "min_duration" }.maxOfOrNull { it.num!! }; val hi = out.filter { it.type == "max_duration" }.minOfOrNull { it.num!! }
        if (lo != null && hi != null && lo > hi) { val i = out.indexOfFirst { it.type == "max_duration" }; out[i] = out[i].copy(question = "The shortest and longest lengths contradict each other. Which numbers are right?") }
        return out.distinctBy { r -> listOf(r.type, r.kind, r.num, r.list, if (r.num == null && r.list.isEmpty()) r.text.lowercase() else "") }
    }

    private fun lengths(low: String): Triple<Double?, Double?, Boolean> {
        val unit = has("""\d\s*$U\b|\d:\d\d""", low)
        x("""$N\s*($U)?\s*(?:-|–|—|to|and)\s*$N\s*($U)?\b""").find(low)?.let { m -> return Triple(secs(m.g(1)!!, m.g(2) ?: m.g(4)), secs(m.g(3)!!, m.g(4) ?: m.g(2)), !unit) }
        val lo = x("""(?:min(?:imum)?|at least|no (?:shorter|less) than|(?<!no )(?<!not )(?<!not be )(?<!n't be )(?:longer|more) than|over|above)\b[^\d]{0,40}$N\s*($U)?\b""").find(low) ?: x("""$N\s*($U)?\s*(?:\+|or (?:longer|more)|min(?:imum)?\b|and (?:up|above))""").find(low)
        val hi = x("""(?:max(?:imum)?|at most|up to|no (?:longer|more) than|(?:not|n'?t) (?:exceed|be longer than|go over)|under|below|less than|shorter than|within)\b[^\d]{0,40}$N\s*($U)?\b""").find(low) ?: x("""$N\s*($U)?\s*(?:or (?:less|shorter|under)|max(?:imum)?\b)""").find(low)
        return Triple(lo?.let { secs(it.g(1)!!, it.g(2)) }, hi?.let { secs(it.g(1)!!, it.g(2)) }, (lo != null || hi != null) && !unit)
    }

    private fun logo(text: String, low: String, kind: String): Rule {
        var pos: String? = null
        x("""\b(top|upper|bottom|lower|middle|center|centre)[ -]?(left|right|middle|center|centre)?\b""").find(low)?.let { p ->
            val a = when (p.g(1)!!) { "upper" -> "top"; "lower" -> "bottom"; "middle", "centre" -> "center"; else -> p.g(1)!! }; val b = when (p.g(2)) { null, "middle", "centre" -> "center"; else -> p.g(2)!! }
            pos = if (a == "center" && b == "center") "center" else if (a == "center") "top-$b" else "$a-$b"
        }
        val rg = x("""(?:from|between|at)\s*(?:second |the )?$N\s*($U)?\s*(?:to|and|until|till|-|–)\s*$N\s*($U)?""").find(low); val st = x("""(?:from|starting (?:at|from)|after|by|no later than|at)\s*(?:the )?(?:first )?(?:second )?$N\s*($U)?""").find(low); val first = x("""\bfirst $N\s*($U)""").find(low)
        val end = has("""\b(until|till|through|to) the (very )?end\b""", low); val least = x("""(?:at least|minimum(?: of)?|for)\s*$N\s*($U)""").find(low); var s: Double? = null; var e: Double? = null; var t = false
        if (has("""\b(entire|whole|full|throughout|all times|always|complete)\b""", low)) { s = 0.0; t = true }
        else if (rg != null) { s = secs(rg.g(1)!!, rg.g(2) ?: rg.g(4)); e = secs(rg.g(3)!!, rg.g(4)); t = true }
        else if (end) { s = st?.let { secs(it.g(1)!!, it.g(2)) } ?: 0.0; t = true }
        else if (first != null) { s = 0.0; e = if (has("within|appear", low) && "for the first" !in low) null else secs(first.g(1)!!, first.g(2)); t = true }
        return Rule("logo", LABEL["logo"]!!, text, kind, least?.takeIf { rg == null && first == null }?.let { secs(it.g(1)!!, it.g(2)) }, position = pos, start = s, end = e, hasTime = t)
    }

    private fun quoted(t: String) = Regex("""["“”«»]([^"“”«»]{2,80})["“”«»]""").findAll(t).map { it.groupValues[1].trim() }.filter { it.isNotEmpty() }.toList()

    private fun line(sec: String, text: String): List<Rule> {
        val low = text.lowercase(); var section = sec
        if (has("""^(keep|use|make|post|tag|include|add|always|only|follow|(all |every |your )?(clips?|videos?|captions?|logos?|titles?) (must|should|need|have to))\b""", low) && !NEG.containsMatchIn(low) && NEGSEC.containsMatchIn(section)) section = ""
        val neg = NEG.containsMatchIn(low) || NEGSEC.containsMatchIn(section)
        val kind = if (OPT.containsMatchIn(low) || OPT.containsMatchIn(section)) "optional" else if (neg) "prohibited" else "mandatory"; val must = if (kind == "prohibited") "mandatory" else kind
        val out = ArrayList<Rule>()
        fun add(type: String, k: String = kind, list: List<String> = emptyList(), num: Double? = null, ask: String = "", check: String = if (type in setOf("platform", "audience", "posting", "other", "no_watermark", "content")) "manual" else "auto") { out += Rule(type, LABEL[type]!!, text, k, num, list, question = ask, check = check) }
        if (has("""\b(cpm|payout|paid|pay(?:ment)?s?|budget|\$ ?\d|per (1k|1,?000|million)|earn|reward|minimum views|views (required|minimum))\b|\$\d""", low) && !has("""\b(clip|video)s? (must|should|need)""", low)) return listOf(Rule("info", "Note", text, "note", check = "note"))
        val tags = Regex("""(?<!\w)#(\w+)""").findAll(text).map { it.groupValues[1] }.toList(); val ats = Regex("""(?<![\w.])@([\w.]+\w)""").findAll(text).map { it.groupValues[1] }.toList(); val qs = quoted(text)
        if (tags.isNotEmpty()) add("hashtags", list = tags); if (ats.isNotEmpty()) add("mentions", list = ats)
        val lg = has("""\b(logo|overlay|branding (mark|bug)|watermark)s?\b""", low)
        if (lg && neg && has("""\b(cover|crop|hide|obstruct|block|resize|alter|change|distort|remove)""", low)) add("logo_clear", "mandatory")
        else if (lg && neg) add("no_watermark", "prohibited")
        else if (lg) out += logo(text, low, kind)
        else if (has("""\b(caption|subtitle)s?\b""", low) && !has("""\b(in (the|your) (caption|description)|post caption|caption (must|should) (include|contain|mention|tag|have))\b""", low) && tags.isEmpty() && ats.isEmpty()) add(if (neg) "no_captions" else "captions")
        else if (has("""\b(headline|hook text|on-?screen (text|title)|text (hook|overlay))\b""", low) && !neg) add("headline", list = qs)
        else if (has("""\btitles?\b""", low) && tags.isEmpty()) add("title", list = qs, check = if (qs.isEmpty()) "manual" else "auto")
        else if (has("""\b(description|post caption|(in|your) caption|caption (must|should))\b""", low) && tags.isEmpty() && ats.isEmpty()) add("description", list = qs, check = if (qs.isEmpty()) "manual" else "auto")
        if (!lg && has("""\d""", low) && has("""\b(clips?|videos?|duration|length|long|longer|shorter|short|seconds?|secs?|minutes?|runtime)\b""", low) && !has("""\b(hook|intro|first|per day|a day|hours?|days?|week|post(ed|ing)?|views?|source|original|upload|submit|audio|music)\b""", low)) {
            var (a, b, unclear) = lengths(low); val ask = if (unclear) "The rule gives numbers without a unit. Are these seconds?" else ""
            if (a == null && b == null && has("""\b(duration|length|long|be)\b""", low)) x("""$N\s*($U)\b""").find(low)?.let { m -> val v = secs(m.g(1)!!, m.g(2)); add("max_duration", "mandatory", num = v, ask = "Is ${fmt(v)} seconds the longest a clip can be, the shortest, or the exact length?") }
            if (a != null && b != null && a > b) { val t = a; a = b; b = t }
            if (a != null) add("min_duration", must, num = a, ask = ask); if (b != null) add("max_duration", must, num = b, ask = ask)
        }
        if (out.isEmpty() && !neg && !has("""\d""", low) && has("""\b((short|long|quick) (clips?|videos?)|(clips?|videos?) (short|long|brief))\b""", low)) add("other", ask = "How many seconds counts as the right length here?")
        val aud = has("""\b(audience|viewers?|traffic|demographics?|geo|tier ?1|countr(y|ies)|region|based in)\b""", low); val la = LANGS.filter { has("""\b$it\b""", low) }
        if (la.isNotEmpty() && (!aud || has("language|content|clips?|audio", low))) add("language", if (neg && !has("""\bonly|non-""", low)) "prohibited" else must, la)
        if (aud) add("audience", must)
        val asp = x("""\b(9:16|16:9|1:1|4:5)\b""").find(low)?.value ?: if (has("""\b(vertical|portrait)\b""", low)) "9:16" else if (has("""\b(horizontal|landscape)\b""", low)) "16:9" else if (has("""\bsquare\b""", low)) "1:1" else null
        if (asp != null && !neg) add("aspect", list = listOf(asp))
        x("""\b(720|1080|1440|2160)p\b|\b(4k)\b""").find(low)?.let { add("resolution", num = it.g(1)?.toDouble() ?: 2160.0) }
        if (has("""\bmp4|h\.?264\b""", low) && !neg) add("format", list = listOf("mp4"))
        if (has("""\b(music|songs?)\b""", low)) if (neg) add("no_music") else add("other")
        if (has("""\b(tiktok|instagram|reels?|youtube|shorts|facebook|twitter|snapchat)\b""", low) && !neg && !lg && tags.isEmpty() && ats.isEmpty()) add("platform")
        if (neg && out.isEmpty()) {
            val m = x("""\b(?:say|mention|words?|reference)\b[: ]*(.*)""").find(low)
            if (has("""\b(swear|curs(e|ing)|profan)""", low)) add("banned_words", "prohibited", listOf("fuck", "shit", "bitch", "asshole", "cunt", "dick", "bastard"))
            else { val w = qs.ifEmpty { m?.g(1)?.split(Regex(""",| or | and |/"""))?.map { it.trim(' ', '.', '"', '\'').replace(Regex("^(the|a|any|about|words?) "), "") }?.filter { it.length in 2..39 } ?: emptyList() }; if (w.isNotEmpty()) add("banned_words", "prohibited", w) }
        }
        if (out.isEmpty() && has("""\b(post|upload|publish|submit|link|bio|delete|account|follow|tag|pin|per day|daily|views?|approval|approved|deadline)\b""", low)) add("posting", must)
        if (out.isEmpty()) when {
            neg -> add("content", "prohibited")
            has("""\b(must|required?|need|only|always|have to|should|ensure|make sure|include|keep|use)\b""", low) || kind == "optional" || has("requirement|rule|must", section) -> add("other")
            else -> out += Rule("info", "Note", text, "note", check = "note")
        }
        return out
    }

    fun fmt(d: Double) = if (d == Math.floor(d)) d.toInt().toString() else "%.1f".format(java.util.Locale.US, d)

    fun check(rules: List<Rule>, text: String, p: PostText, f: Facts): List<Check> = rules.filter { it.on && it.kind != "note" }.map { r ->
        val no = r.kind == "prohibited"; var st = "manual"; var why = ""
        fun say(ok: Boolean, w: String) { st = if (ok) "passed" else "failed"; why = w }
        val post = (p.title + " " + p.description + " " + p.headline).lowercase()
        if (r.question.isNotEmpty()) why = "Confirm: ${r.question}" else when (r.type) {
            "min_duration" -> say(f.duration >= r.num!! - .05, "Clip is ${fmt(Math.round(f.duration * 10) / 10.0)} s, minimum is ${fmt(r.num)} s")
            "max_duration" -> say(f.duration <= r.num!! + .05, "Clip is ${fmt(Math.round(f.duration * 10) / 10.0)} s, maximum is ${fmt(r.num)} s")
            "language" -> why = if ("english" in r.list && !no) "Speech was read as English. Listen once to confirm" else "Speech recognition on the phone only knows English, so check this yourself"
            "logo" -> if (!f.hasLogoFile) say(false, "No logo was added") else say(f.logoSeen == true, f.logoDetail)
            "logo_clear" -> if (!f.hasLogoFile) why = "No logo was added" else say(f.logoSeen == true, "Text is placed clear of the logo. " + f.logoDetail)
            "captions" -> say(f.captionsSeen, if (f.captionsSeen) "Captions found in the finished video" else "Captions were not found")
            "no_captions" -> say(!f.captionsOn, if (f.captionsOn) "Captions are on" else "No captions were added")
            "headline" -> say(p.headline.isNotEmpty(), "Headline: ${p.headline}")
            "hashtags" -> { val t = p.hashtags.map { it.lowercase() }; val miss = r.list.filter { (it.lowercase() in t) == no }; say(miss.isEmpty(), if (miss.isEmpty()) (if (no) "Not used" else "In the post text. Keep it when you publish") else "Missing or not allowed: " + miss.joinToString()) }
            "mentions" -> { val miss = r.list.filter { ("@" + it.lowercase() in post) == no }; say(miss.isEmpty(), if (miss.isEmpty()) "In the post text" else "Check: " + miss.joinToString()) }
            "title", "description" -> if (r.list.isEmpty()) why = "Read the text to confirm" else { val hay = (if (r.type == "title") p.title else p.description).lowercase(); val miss = r.list.filter { (it.lowercase() in hay) == no }; say(miss.isEmpty(), if (miss.isEmpty()) "Wording checked" else "Check: " + miss.joinToString()) }
            "aspect" -> { val (a, b) = r.list[0].split(":").map { it.toDouble() }; say(Math.abs(f.width.toDouble() / f.height - a / b) < .01, "${f.width} × ${f.height}") }
            "resolution" -> say(minOf(f.width, f.height) >= r.num!!, "${f.width} × ${f.height}")
            "format" -> say(true, "MP4 file, ${f.codec} video")
            "no_music" -> say(true, "This app adds no music. Listen for music already in the source")
            "banned_words" -> { val bad = r.list.filter { x("""(?<!\w)${Regex.escape(it)}\w{0,3}(?!\w)""").containsMatchIn("$text $post") }; say(bad.isEmpty(), if (bad.isEmpty()) "Not found in speech or post text" else "Found: " + bad.joinToString()) }
            "audience" -> why = "A video file cannot show who will watch it"
            "content" -> why = "Watch the clip to confirm"
            "no_watermark" -> why = "This app adds none. Check that the source has none"
            else -> why = "Confirm when you publish"
        }
        Check(r.label, r.text, r.kind, st, why)
    }
}

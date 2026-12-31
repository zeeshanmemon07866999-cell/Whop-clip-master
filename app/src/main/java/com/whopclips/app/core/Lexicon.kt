package com.whopclips.app.core

/** Word and phrase cues, shared with the computer version. */
object Lexicon {
    private const val D = "$"
    private fun r(s: String) = Regex(s, RegexOption.IGNORE_CASE)
    val HOOKS: List<Pair<Regex, Double>> = listOf(
        r("""\b(nobody|no one|no-one) (\w+ ){0,2}(expect|know|knew|tell|told|talk|saw|see|believ|understand|warn)""") to 1.0,
        r("""\b(the|here'?s the|that'?s the) (real |actual |honest |hard |ugly |brutal )?(truth|secret|reason|problem|lie|catch|trick)\b""") to 0.8,
        r("""\bwhat (most|a lot of|many) people (don'?t|never|get wrong|miss)""") to 1.0,
        r("""\b(most|a lot of) people (\w+ )?(don'?t|never|think|get)\b""") to 0.85,
        r("""\b(most|least) (\w+ing|\w+ed|\w+ful|\w+ous|\w+ant) (\w+ )?(day|night|moment|thing|time|part|story|person|experience|year|lesson)\b""") to 0.95,
        r("""\b(you won'?t|you'?re not going to|you wouldn'?t) believe\b""") to 0.8,
        r("""\bi('ve| have)? (almost|nearly) (\w+ )?(died|lost|quit|gave|went|killed|got|threw|cried)\b""") to 1.0,
        r("""\b(biggest|worst|best|craziest|scariest|dumbest|smartest|hardest|weirdest|greatest) (\w+ ){0,3}(mistake|decision|thing|moment|day|night|advice|deal|year|lesson|part|investment|regret|play|fight)""") to 0.9,
        r("""\bi('ve| have)? never (told|said|seen|felt|expected|thought|been|shared|admitted|talked)""") to 0.9,
        r("""\bi was (so |completely |totally |dead )?wrong\b""") to 0.8,
        r("""\b(changed|ruined|saved|destroyed|cost me|took) (my|his|her|our|everything|the)\b""") to 0.8,
        r("""\b(lost|lose|losing) (everything|it all|my|all|our|every|over|\${D}?\d)""") to 0.9,
        r("""\b(got|was|were|been) (fired|arrested|sued|robbed|kicked out|scammed|banned|shot|cheated|betrayed|bankrupt|homeless|rejected|laughed)""") to 0.9,
        r("""\b(went|go|going) (bankrupt|viral|broke|to (jail|prison))\b""") to 0.8,
        r("""\b(stop|quit) (\w+ing|doing|trying|wasting|buying|saying)\b""") to 0.6,
        r("""\b(imagine|picture this|think about (this|that|it))\b""") to 0.5,
        r("""\bif you('re| are)? (\w+ ){0,3}(want|don'?t|still|ever|only|never|can'?t|think)""") to 0.5,
        r("""\bthe (only|one|first|number one|single|last|real) (\w+ )?(thing|reason|way|person|rule|difference|time|question)\b""") to 0.6,
        r("""\bhere'?s (what|why|how|the thing|something)\b""") to 0.55,
        r("""\b(unpopular opinion|hot take|controversial|i don'?t care what|this is going to (sound|upset|make))\b""") to 1.0,
        r("""\b(is|are|was) (a |the biggest |a complete |a total )?(scam|lie|myth|trap|joke|waste of (time|money)|overrated|underrated|rigged|broken|dead)\b""") to 0.9,
        r("""\b(secretly|illegal|banned|forbidden|insane|unbelievable|shocking|terrifying|impossible|crazy)\b""") to 0.5,
        r("""\b(changed everything|out of nowhere|all of a sudden|in one (day|night|week|second|move)|overnight)\b""") to 0.7,
        r("""\b(oh my god|no way|are you (kidding|serious)|what (the hell|just happened)|let'?s go+)\b""") to 0.7,
        r("""\bdo you (know|realize|remember|think|want) (what|why|how|that)?\b""") to 0.45)
    val WEAK: List<Pair<Regex, Double>> = listOf(
        r("""\b(today|in this (video|episode)|this week) (i|we)('re| am|'m| are|'ll)? (want|wanna|will|going|gonna|talk|discuss|have)""") to 1.0,
        r("""\b(welcome (back|to)|thanks for (watching|having|joining|coming)|hello everyone|hey guys|what'?s up guys|good (morning|evening) everyone)\b""") to 1.0,
        r("""\bi (just )?want(ed)? to talk about\b""") to 0.8,
        r("""\b(as i (was saying|said|mentioned)|like i said|going back to|moving on|next (question|topic)|before we (start|begin|get))\b""") to 0.6,
        r("""^(um|uh|yeah|yep|okay|ok|alright|right|so yeah|mm|hmm|well|anyway|anyways|sure|exactly|yes|no)[,. ]*${D}""") to 1.0,
        r("""^(um|uh|er|you know|i mean|like|so um|and um|kind of|sort of)\b""") to 0.5,
        r("""\b(can you hear|is (this|the mic) on|let me (just )?(check|pull|see|share|open|find))\b""") to 0.8)
    val PROMO = r("""\b(sponsor(ed)?( by| of)?|use (my |the |promo )?code|promo code|link in (the |my )?(description|bio)|(like|smash|hit) (and |the |that )*(like|subscribe)|subscribe to|patreon|percent off|% off|free trial|check out (my|our|the) (merch|course|website)|today'?s sponsor|leave a (comment|review))\b""")
    val DEPENDENT = r("""^(and|but|so|because|cause|or|then|also|which|who|that'?s (why|when|how|what)|plus|except|though|although|as well|exactly|right|yeah|yes|no|okay|ok|well|anyway|like|to be|in that case|instead|therefore|however|he|she|they|it|him|her|them|those|these|that|this)\b""")
    val HARD_DEPENDENT = r("""^(because|which|or|also|exactly|right|yeah|yes|no|okay|ok|as well|in that case|therefore|however|that'?s (why|when|how|what)|him|her|them|anyway)\b""")
    val CONTINUES = r("""^(and|but|because|cause|so|which|or|then|except|until|that'?s (when|why|how)|turns out|it turned)\b""")
    val STORY = r("""\b(when i was|i remember|one (day|night|time)|years? (ago|old|later)|back (then|in)|that (day|night|morning)|the next (day|morning|week)|all of a sudden|suddenly|and then|at (that|this) point|i was (like|sitting|standing|driving|walking|working|living)|i (went|walked|called|told|asked|looked|started|woke|moved|decided|opened|got)|he (said|told|looked|walked|goes)|she (said|told|looked|walked|goes)|they (said|told)|out of nowhere|first time)\b""")
    val PAYOFF = r("""\b(turns out|turned out|that'?s (when|why|how|what)|in the end|ended up|finally|eventually|the (lesson|moral|point|result|truth) (is|was)|(i|we) (realized|learned|understood|won|made it|did it)|so now|and now|to this day|ever since|from that (day|moment)|which means|that is (why|how)|changed (my|everything|the)|and (it|that) (worked|was it)|that was (it|the)|best (decision|thing)|(here is|here'?s) (my advice|the rule|what i learned)|every (year|day) (since|on that)|say thank you|never (again|looked back))\b""")
    val INFO = r("""\b(because|the reason|step (one|two|three|\d)|for example|strateg\w+|stud(y|ies)|research|percent|%|data|means that|tips?|rule|you (should|need to|have to|can)|how to|the (way|key|difference|trick) (to|is|between)|works? (by|because)|learn|avoid|instead of|always|never|first|second|third|brain|money|invest\w*|business|customers?|habit|sleep|system|science|history|actually)\b""")
    val DEBATE = r("""\b(disagree|you'?re wrong|that'?s (not true|wrong|ridiculous|crazy|insane|a lie)|i don'?t (think|agree|buy)|unpopular opinion|hot take|overrated|scam|should(n'?t| not)? be (illegal|allowed|banned|legal)|how can you|prove it|wait,? (what|no|but)|hold on|let me finish|why would|no,? (no|you|that)|the problem (is|with)|people (hate|are scared|are afraid)|fight me|i don'?t care)\b""")
    val FUNNY = r("""(\[laugh\w*\]|\(laugh\w*\)|\b(ha ?ha+|hahaha\w*|lol|funny|hilarious|joke|joking|laugh(ing|ed)?|dude|bro|weird|awkward|embarrass\w+|stupid|dumb|ridiculous|what the (hell|heck)|are you (kidding|serious)|no way|ate it|naked|pants|toilet|fart|spoon)\b)""")
    val GAMING = r("""\b(clutch|ace|headshot|no scope|gg|one (hp|shot|tap)|triple|quad(ra)?|penta|double kill|kill(s|ed)?|boss|loot|respawn|speedrun|world record|let'?s go+|behind (you|me|us)|he'?s (one|low|weak|dead)|they'?re (pushing|here|dead)|shoot|revive|zone|squad|lobby|combo|chat|i('m| am) (dead|one|low)|we (won|win)|i got (him|them|one)|oh my god|no way|insane|win(s|ning)?|beat (it|him|this))\b""")
    val EMOTION = r("""\b(love[ds]?|hate[ds]?|cry(ing)?|cried|tears|scared|afraid|terrified|fear|angry|furious|mad|shock(ed|ing)?|surpris\w+|amazing|incredible|unbelievable|insane|crazy|excited|happy|happiest|sad|depress\w+|lonely|alone|broke(n)?|heart(broken)?|pain(ful)?|hurt|died|death|dying|dead|lost|lose|proud|ashamed|guilt\w*|regret\w*|desperate|hopeless|hope|panic\w*|scream\w*|miracle|devastat\w+|betray\w*|grateful|worst|best|never|everything|family|mother|father|son|daughter|god|freedom|quit|failed|failure|survive\w*|war|jail|prison|hospital|cancer)\b""")
    val ASKS = r("""\b(do you know (what|how|why|who)|guess (what|how|who)|can you (guess|imagine)|you know what (happened|he|she|they|i))\b(\W+\w+){0,7}\W*${D}""")
    val NUMBER = r("""(\${D} ?\d|\b\d[\d,.]*\b|\b(hundred|thousand|million|billion|percent|dollars|twice|half)\b)""")
    val STOP = """a about after again all also am an and any are as at be because been before being but by can can't could did didn't do does doing don don't down for from get go going gonna got had has have having he he's her here hers him his how i i'll i'm i've if in into is isn't it it's its just know let's like lot make me mean more most my no not now of off oh okay on one only or our out over own people really right said say see she she's should so some something than that that's the their them then there there's these they they're thing things think this those through to too up us very want was wasn't way we we're well went were what what's when where which while who why will with won't would yeah yes you you're your""".split(" ").toSet()
    val VAGUE = """bad big come day different first five four good great little look need new number old one part same second side six start stop take talk tell thank three time two want week year""".split(" ").toSet()
    private val WORD = Regex("""[\p{L}\p{N}]+(?:['’-][\p{L}\p{N}]+)*""")

    fun tokens(t: String): List<String> = WORD.findall(t).map { it.lowercase().replace('’', '\'') }
    private fun Regex.findall(t: String) = findAll(t).map { it.value }.toList()
    fun stem(w: String): String { for (s in listOf("ing", "ies", "ed", "es", "s", "ly")) if (w.endsWith(s) && w.length - s.length >= 4) return w.dropLast(s.length); return w }
    fun content(t: String): List<String> = tokens(t).filter { it !in STOP && it.length > 2 }.map(::stem)
    fun hits(rx: Regex, t: String): Double = rx.findAll(t).map { it.value.lowercase() }.toSet().size.toDouble()
    fun has(rx: Regex, t: String) = rx.containsMatchIn(t)
}

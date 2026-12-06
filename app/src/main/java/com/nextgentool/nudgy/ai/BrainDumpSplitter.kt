package com.nextgentool.nudgy.ai

/**
 * Sprint 3-4 (Q3 = (a)) — the LOCAL brain-dump splitter. Pure Kotlin,
 * no Android: the transcript is cut into pieces with deterministic
 * rules, and each piece then goes through
 * [ClientIntentPreFilter.tryHandle] on its own.
 *
 * Rules, in order:
 * 1. Split on line breaks and sentence terminators (`. ! ?` and the
 *    Bengali dari `।`). One sentence is one task candidate.
 * 2. Shared-verb list (chat fix, 2026-12-03): a comma-separated list
 *    of places/people governed by ONE verb phrase — Bengali verb
 *    last ("আমার আজকে স্কুলে, কলেজে, মসজিদে যেতে হবে" → "আজকে
 *    স্কুলে যেতে হবে" / "আজকে কলেজে যেতে হবে" / "আজকে মসজিদে যেতে
 *    হবে"), English verb first ("I need to go to school, college,
 *    and mosque today" → "go to school today" / ...). The shared
 *    verb phrase (and the shared time) is distributed to every
 *    piece. The items must be places (Bengali locative ending,
 *    English place list) — a plain object list ("buy milk, bread")
 *    is one shopping trip, not separate tasks, and never reaches
 *    this rule. Runs BEFORE rule 3: the time-token rule would
 *    mis-split the Bengali case at the first comma ("আজকে" is a
 *    time token).
 * 3. Inside a segment, split at a conjunction (`, and` / `and` /
 *    `, then` / `then` / `, আর` / `আর` / `তারপর` / `,`) — but ONLY
 *    when the text on either side of the conjunction contains a TIME
 *    token. "Buy milk and bread" stays ONE piece (no time anywhere,
 *    and "bread" is not a second task — it is one shopping list);
 *    "buy milk and call mom at 3pm" splits (the right side has a
 *    time); "call mom at 3pm and buy milk" splits (the left side has
 *    one). Without the time-token guard the splitter would shred
 *    ordinary "and"-lists into nonsense tasks.
 * 4. Repeated verb-led items (chat fix, 2026-12-03): a comma splits
 *    when the text on BOTH sides contains a task verb ("Call
 *    Tasnim, Call Mom, Call Rahul" → 3 pieces; "তাসনিমকে কল করো,
 *    মাকে কল করো" → 2). "Buy milk, bread" stays ONE piece ("bread"
 *    has no verb). The verb may sit anywhere in the piece (Bengali
 *    word order puts it last) — what matters is that each side IS a
 *    task, not a bare noun. Runs AFTER rule 3, per time-split piece.
 * 5. List time (chat fix, 2026-12-03): when a split came from a
 *    LIST rule (4 or 2) and the segment carries exactly ONE distinct
 *    time token, pieces without a time get it appended ("Call
 *    Tasnim, Call Mom, Call Rahul at 11pm" → every piece at 11pm).
 *    NOT applied to time-rule splits: there the time justified the
 *    split itself, so it belongs to its own piece ("call mom
 *    tomorrow and buy milk" keeps "buy milk" time-less, as before).
 * 6. Blank / punctuation-only pieces are dropped. Everything else is
 *    kept — the prefilter, not the splitter, decides what is a task.
 *
 * A time token is an English clock (`3pm`, `at 9:30`, `tomorrow`,
 * `today`, `tonight`, a weekday name) or a Bengali one (`৩টায়`,
 * `সকালে`, `কাল`, `আজ`, `পরশু`, a weekday name, ...). The match is deliberately
 * broad: a false split only costs the user a preview row they can
 * remove, while a missed split silently merges two tasks into one.
 */
object BrainDumpSplitter {

    // English time tokens: clock times, day words, weekday names.
    private val EN_TIME_TOKEN = Regex(
        """\b(?:at\s+)?\d{1,2}(?::\d{2})?\s*(?:am|pm)\b""" +
            """|\b(?:tomorrow|today|tonight)\b""" +
            """|\b(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday)\b""",
        RegexOption.IGNORE_CASE
    )

    // Bengali time tokens: clock (`৩টায়`, `9টা`), dayparts, day words,
    // weekday names (A3 — so a weekday list splits like a day-word list).
    // A15 — longer daypart forms first ("বিকেলে" before "বিকেল"): the
    // alternation matches leftmost-first, so a short form would
    // otherwise match inside a longer one and leave its suffix behind.
    private val BN_TIME_TOKEN = Regex(
        """[০-৯0-9]{1,2}(?::[০-৯0-9]{2})?\s*টা""" +
            """|সকালে|সকালবেলা|দুপুরে|দুপুরবেলা|বিকেলে|বিকালে|বিকেলবেলা|বিকেল|বিকালবেলা|বিকাল|সন্ধ্যায়|সন্ধ্যাবেলা|রাতে|রাতবেলা|ভোরবেলা""" +
            """|আগামীকাল|আগামিকাল|পরশু|কালকে|কাল|আজকে|আজ""" +
            """|সোমবার|মঙ্গলবার|বুধবার|বৃহস্পতিবার|শুক্রবার|শনিবার|রবিবার"""
    )

    // Conjunctions that may separate two tasks. The comma is included:
    // "buy milk, call mom at 3pm" splits at the comma (right side has
    // a time); "buy milk, bread" does not (no time either side).
    private val CONJUNCTION = Regex(
        """\s*,?\s*(?:and|then|আর|তারপর)\s+|\s*,\s*""",
        RegexOption.IGNORE_CASE
    )

    private val SENTENCE_END = Regex("""[.!?।\n]+""")

    /** Splits [transcript] into task-candidate pieces. Never returns
     *  blank pieces; an empty/blank transcript returns an empty list. */
    fun split(transcript: String): List<String> {
        // Fold precomposed nukta letters to the bank's decomposed form
        // once, up front (the same `ai`-package internal function the
        // prefilter uses at tryHandle entry) — so a precomposed
        // "সন্ধ্যায়" tokenises exactly like a decomposed one, and
        // stored titles render identically.
        val trimmed = foldBengaliNukta(transcript).trim()
        if (trimmed.isEmpty()) return emptyList()
        val pieces = mutableListOf<String>()
        for (segment in SENTENCE_END.split(trimmed)) {
            pieces += splitSegment(segment)
        }
        return pieces.map { it.trim() }.filter { it.isNotBlank() }
    }

    private fun hasTimeToken(text: String): Boolean =
        EN_TIME_TOKEN.containsMatchIn(text) || BN_TIME_TOKEN.containsMatchIn(text)

    /** The first time-token text in [segment], if any ("at 5pm",
     *  "tomorrow", "আজকে"). Used to distribute a shared time. */
    private fun firstTimeTokenText(segment: String): String? =
        EN_TIME_TOKEN.find(segment)?.value?.trim()
            ?: BN_TIME_TOKEN.find(segment)?.value?.trim()

    /**
     * One segment (one sentence) through the rules in order: the
     * shared-verb list first (it must win over the time rule), then
     * the time-conjunction split, then the repeated-verb comma split
     * on each time piece.
     */
    private fun splitSegment(segment: String): List<String> {
        val text = segment.trim()
        if (text.isEmpty()) return emptyList()
        // Rule 2 — shared-verb list (distributes its own time).
        splitSharedVerbList(text)?.let { return distributeListTime(text, it) }
        // Rule 3 — time-token conjunctions.
        val timePieces = splitAtTimeConjunctions(text)
        // Rule 4 — repeated verb-led items, per time piece.
        val pieces = timePieces.flatMap { splitAtVerbCommas(it) }
        // Rule 5 — list time: only when a list rule split something
        // (more pieces than the time rule alone produced).
        return if (pieces.size > timePieces.size) distributeListTime(text, pieces) else pieces
    }

    /**
     * Rule 5 — one time in the message applies to every piece of a
     * LIST split. Only when the segment carries exactly one distinct
     * time token: pieces that already carry their own time are
     * untouched; with two different times there is nothing safe to
     * distribute. Appended (English word order); the Bengali
     * shared-verb rule prepends its own time when it builds pieces.
     */
    private fun distributeListTime(segment: String, pieces: List<String>): List<String> {
        if (pieces.size < 2) return pieces
        val times = (EN_TIME_TOKEN.findAll(segment).map { it.value } +
            BN_TIME_TOKEN.findAll(segment).map { it.value })
            .map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()
        if (times.size != 1) return pieces
        val shared = times.single()
        return pieces.map { piece ->
            if (hasTimeToken(piece)) piece else "$piece $shared"
        }
    }

    // ---- Rule 4: repeated verb-led items --------------------------

    /** Task verbs (rule 4): a comma splits only when the text on
     *  BOTH sides contains one of these. English matches on word
     *  boundaries; Bengali matches whole words with Unicode-aware
     *  lookarounds — `\b` is ASCII-only on the JVM, so it would
     *  miss Bengali words AND match "কল" inside "কলেজে". */
    private val EN_TASK_VERBS = listOf(
        "call", "text", "email", "message", "buy", "get", "pick", "pay",
        "send", "visit", "meet", "go", "book", "remind", "check", "bring",
        "take", "drop", "fix", "clean", "cook", "read", "write", "watch",
        "listen", "finish", "complete", "submit", "prepare", "wash",
        "drive", "walk", "study", "practice", "file", "order", "return",
        "renew", "schedule", "plan", "start", "create", "add", "set",
        "make", "ask", "tell", "invite", "thank", "wish"
    )
    private val EN_TASK_VERB = Regex(
        "\\b(?:" + EN_TASK_VERBS.joinToString("|") + ")\\b",
        RegexOption.IGNORE_CASE
    )

    private val BN_TASK_VERBS = listOf(
        "কল", "ফোন", "মেসেজ", "করো", "করব", "করবো", "করতে", "করুন",
        "করবেন", "করিস", "কিনো", "কিনব", "কিনতে", "কিন", "আনো", "আনব",
        "যাও", "যাবো", "যাব", "দেখা", "দাও", "দেবো", "পাঠাও", "লিখো",
        "লিখব", "প\u09DCো", "প\u09A1\u09BCো", "প\u09DCব", "প\u09A1\u09BCব", "শেষ", "জমা", "বুক", "নাও", "খাও",
        "উঠো", "বের", "আসো", "রাখো", "সেট", "তৈরি", "অ্যাড", "মনে",
        "ডাকো", "বলো", "শোনো", "ধোও", "রান্না", "পরিষ্কার", "গোছাও",
        "চেক", "অর্ডার", "কর"
    )
    private val BN_TASK_VERB = Regex(
        "(?<![\\p{L}\\p{N}])(?:" +
            BN_TASK_VERBS.joinToString("|") { Regex.escape(it) } +
            ")(?![\\p{L}\\p{N}])"
    )

    private fun containsTaskVerb(text: String): Boolean =
        EN_TASK_VERB.containsMatchIn(text) || BN_TASK_VERB.containsMatchIn(text)

    /**
     * Rule 4 — splits one piece at commas whose both sides contain
     * a task verb. Same left-to-right scan as
     * [splitAtTimeConjunctions]: the right side runs to the next
     * comma, so "Call Tasnim, Call Mom, Call Rahul" yields three
     * pieces. A comma with a bare noun on either side ("buy milk,
     * bread") stays inside the piece.
     */
    private fun splitAtVerbCommas(piece: String): List<String> {
        val text = piece.trim()
        if (text.isEmpty()) return emptyList()
        val commas = Regex("""\s*,\s*""").findAll(text).toList()
        if (commas.isEmpty()) return listOf(text)
        val pieces = mutableListOf<String>()
        var start = 0
        for ((index, match) in commas.withIndex()) {
            val left = text.substring(start, match.range.first).trim()
            val rightEnd = commas.getOrNull(index + 1)?.range?.first ?: text.length
            val right = text.substring(match.range.last + 1, rightEnd).trim()
            if (left.isNotEmpty() && right.isNotEmpty() &&
                containsTaskVerb(left) && containsTaskVerb(right)
            ) {
                pieces += left
                start = match.range.last + 1
            }
        }
        val tail = text.substring(start).trim()
        if (tail.isNotEmpty()) pieces += tail
        return pieces
    }

    // ---- Rule 2: shared-verb list ---------------------------------

    /** Bengali go-verbs that can govern a whole place list from the
     *  end of the sentence ("... যেতে হবে"). */
    private val BN_GO_VERBS = listOf(
        "যেতে হবে", "যেতে চাই", "যাবো", "যাব", "যেতে যাবো", "ঘুরে আসতে হবে"
    )

    /** Leading words that never survive into a piece (pronouns /
     *  possessives); time words are extracted separately and
     *  distributed to every piece. */
    private val BN_PREFIX_DROP = setOf("আমার", "আমি", "আমাকে", "আমাদের", "আমরা")

    /** English place nouns a shared go-verb can distribute over. */
    private val EN_PLACES = setOf(
        "school", "college", "mosque", "university", "office", "bank",
        "hospital", "clinic", "market", "store", "shop", "library", "gym",
        "park", "restaurant", "home", "airport", "station", "pharmacy",
        "church", "temple", "hotel", "museum", "theater", "cinema", "beach",
        "mall", "supermarket", "salon", "post office"
    )

    /** A Bengali place: the last word carries a locative ending
     *  (স্কুলে, কলেজে, মসজিদে, বাসায়, বাড়িতে). A single word is
     *  enough — multi-word places ("মায়ের বাসায়") end the same way. */
    private fun isBengaliPlace(item: String): Boolean {
        val last = item.split(Regex("\\s+")).lastOrNull() ?: return false
        // Written with \u escapes on purpose: the source pipeline
        // emits য় (U+09DF) decomposed (য + nukta), which a char
        // literal cannot hold and a plain literal would not match on
        // a device (keyboards/STT emit the precomposed U+09DF).
        // "তে" ends in ে (U+09C7), so it needs no separate check.
        return last.endsWith("\u09C7") || last.endsWith("\u09DF") ||
            last.endsWith("\u09AF\u09BC") || last.endsWith("\u098F")
    }

    /**
     * Rule 2 — a comma-separated list of places/people governed by
     * ONE verb phrase. Bengali puts the verb last ("আমার আজকে
     * স্কুলে, কলেজে, মসজিদে যেতে হবে"); English puts it first
     * ("I need to go to school, college, and mosque today"). The
     * verb phrase and the shared time are distributed to every
     * piece. Returns null when the segment is not such a list —
     * then the other rules run. Every item must qualify as a place;
     * one bad item vetoes the whole rule (safe fallback: no split).
     */
    private fun splitSharedVerbList(segment: String): List<String>? {
        // Bengali: [prefix] item, item, item + trailing go-verb.
        for (verb in BN_GO_VERBS) {
            if (!segment.endsWith(verb)) continue
            val head = segment.removeSuffix(verb).trim()
            if (!head.contains(",")) continue
            val rawItems = head.split(",").map { it.trim() }.filter { it.isNotBlank() }
            if (rawItems.size < 2) continue
            val sharedTime = firstTimeTokenText(segment)
            val items = rawItems.mapIndexed { index, raw ->
                var item = raw
                if (index == 0) {
                    // Drop leading pronouns/possessives + time words
                    // from the first item; the time is re-added to
                    // every piece below.
                    val tokens = item.split(Regex("\\s+")).toMutableList()
                    while (tokens.isNotEmpty() &&
                        (tokens.first() in BN_PREFIX_DROP || hasTimeToken(tokens.first()))
                    ) tokens.removeAt(0)
                    item = tokens.joinToString(" ")
                } else {
                    item = item.removePrefix("আর").removePrefix("এবং").trim()
                }
                item
            }
            if (items.any { it.isBlank() || !isBengaliPlace(it) }) return null
            return items.map { item ->
                ((sharedTime?.let { "$it " } ?: "") + item + " " + verb).trim()
            }
        }
        // English: [I need to] go to item, item, and item [time].
        val enMatch = Regex(
            """^(?:i\s+(?:need\s+to|have\s+to|must|should|want\s+to|need|have)\s+)?(go\s+to|go|visit)\s+""",
            RegexOption.IGNORE_CASE
        ).find(segment) ?: return null
        val verb = enMatch.groupValues[1]
        val head = segment.substring(enMatch.range.last + 1).trim()
        if (!head.contains(",")) return null
        val sharedTime = firstTimeTokenText(segment)
        val rawItems = head.split(",").map { it.trim() }.filter { it.isNotBlank() }
        if (rawItems.size < 2) return null
        val items = rawItems.mapIndexed { index, raw ->
            var item = raw
                .removePrefix("and ").removePrefix("And ").removePrefix("the ").removePrefix("The ")
                .trim()
            // The trailing time rides on the last item ("mosque
            // today") — strip it; it is re-added to every piece.
            if (index == rawItems.lastIndex && sharedTime != null) {
                item = item.removeSuffix(sharedTime).trim()
            }
            item
        }
        if (items.any { it.isBlank() || it.lowercase() !in EN_PLACES }) return null
        return items.map { item ->
            ("$verb $item" + (sharedTime?.let { " $it" } ?: "")).trim()
        }
    }

    /**
     * Splits one sentence at conjunctions whose either side carries a
     * time token. Scanned left to right: each conjunction is a split
     * point only if the text already accumulated on the left, or the
     * text up to the NEXT conjunction on the right, has a time token.
     * A conjunction with no time on either side stays inside the piece.
     */
    private fun splitAtTimeConjunctions(segment: String): List<String> {
        val text = segment.trim()
        if (text.isEmpty()) return emptyList()
        val matches = CONJUNCTION.findAll(text).toList()
        if (matches.isEmpty()) return listOf(text)
        val pieces = mutableListOf<String>()
        var start = 0
        for ((index, match) in matches.withIndex()) {
            val left = text.substring(start, match.range.first).trim()
            // The right side runs to the next conjunction (or the end):
            // a time token anywhere in it justifies THIS split.
            val rightEnd = matches.getOrNull(index + 1)?.range?.first ?: text.length
            val right = text.substring(match.range.last + 1, rightEnd).trim()
            if (left.isNotEmpty() && right.isNotEmpty() &&
                (hasTimeToken(left) || hasTimeToken(right))
            ) {
                pieces += left
                start = match.range.last + 1
            }
            // Otherwise the conjunction stays: the text (with the
            // conjunction) remains part of the current piece.
        }
        val tail = text.substring(start).trim()
        if (tail.isNotEmpty()) pieces += tail
        return pieces
    }
}

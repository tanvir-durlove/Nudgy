package com.nextgentool.nudgy.ai

/**
 * Batch 4 PR-1 — the Quick Add hint detector (spec §4, Q2 = C).
 *
 * It does NOT understand the text: it never cuts a title, parses a
 * time, or computes a date. It only smells — a closed word list
 * (bn / en / Banglish) decides whether a line stays a local simple
 * task, goes to the chat engine (complex: time/date/several jobs),
 * or is not a capture at all (non-create: delete/show/plan/edit…,
 * which Quick Add refuses with a "say it in Chat" note).
 *
 * The list is deliberately generous: a false positive costs one cap
 * turn and still creates the right task; a false negative leaves a
 * raw title with no time placed. Growing the list is a spec change
 * with tests, never a bank-style accretion — every rule below is
 * pinned in QuickAddHintDetectorTest, false positives and known
 * false negatives included.
 *
 * Order is fixed: exact command → non-create → complex → simple.
 * A mixed line ("কাল মাকে কল আর রাহুলকে মুছো") is non-create: the
 * note returns the text to the field and the user splits it.
 */
enum class QuickAddHint { SIMPLE, COMPLEX, NON_CREATE }

object QuickAddHintDetector {

    fun classify(text: String): QuickAddHint {
        // Phone keyboards emit precomposed য়/ড়/ঢ়; the lists carry
        // the decomposed form. Fold the matching copy only — the
        // submitted title itself is never rewritten.
        val trimmed = foldBengaliNukta(text.trim())
        if (trimmed.isEmpty()) return QuickAddHint.SIMPLE
        if (ExactCommandMatcher.match(trimmed) != null) {
            return QuickAddHint.NON_CREATE
        }
        val lower = trimmed.lowercase()
        val tokens = tokenize(lower)
        if (isNonCreate(lower, tokens)) return QuickAddHint.NON_CREATE
        if (isComplex(lower, tokens)) return QuickAddHint.COMPLEX
        return QuickAddHint.SIMPLE
    }

    /**
     * Word tokens: runs of letters/marks/digits. Bengali vowel signs
     * and the virama are marks (\p{M}), so "শুক্রবারে" stays one
     * token; punctuation (comma, colon, hyphen) separates.
     */
    private fun tokenize(lower: String): List<String> =
        Regex("[\\p{L}\\p{M}\\p{N}]+").findAll(lower).map { it.value }.toList()

    // ------------------------------------------------------------------
    // Non-create (§4.2) — capture is not conversation
    // ------------------------------------------------------------------

    private fun isNonCreate(lower: String, tokens: List<String>): Boolean {
        if (tokens.any { it in NON_CREATE_TOKENS }) return true
        // Bengali verb stems with their inflections: মুছো/মুছে/মুছুন…,
        // দেখাও/দেখান, সাজাও/সাজান, বদলাও/বদলান.
        if (tokens.any { token ->
                NON_CREATE_BN_STEMS.any { (stem, suffixes) ->
                    matchesStem(token, stem, suffixes)
                }
            }
        ) return true
        if (NON_CREATE_PHRASES.any { phrase -> containsPhrase(tokens, phrase) }) {
            return true
        }
        return false
    }

    private val NON_CREATE_TOKENS = setOf(
        // English verbs (§4.2 + edit/complete of the same kind, Q1).
        "delete", "cancel", "remove", "clear", "show", "plan", "focus",
        "template", "templates", "assign", "edit", "reschedule",
        "complete",
        // Bengali whole tokens.
        "ডিলিট", "ফোকাস", "টেমপ্লেট",
        // Banglish.
        "mucho", "dekhao", "dekhan", "sajao", "sajan", "bodlao", "bodlan"
    )

    private val NON_CREATE_BN_STEMS: List<Pair<String, Set<String>>> = listOf(
        "মুছ" to setOf("ে", "ো", "ুন", "তে", "বো", "া", "ছো", "লে", "ি", "বে"),
        "দেখা" to setOf("ও", "ন"),
        "সাজা" to setOf("ও", "ন"),
        "বদলা" to setOf("ও", "ন")
    )

    private val NON_CREATE_PHRASES: List<List<String>> = listOf(
        listOf("বাদ", "দাও"), listOf("বাদ", "দে"), listOf("বাদ", "দিন"),
        listOf("বাতিল", "করো"), listOf("বাতিল", "কর"),
        listOf("গ্রুপে", "দাও"), listOf("গ্রুপে", "দে"), listOf("গ্রুপে", "দিন"),
        listOf("সাজিয়ে", "দাও"), listOf("বদলে", "দাও"),
        listOf("শেষ", "করো"), listOf("শেষ", "করে", "দাও"),
        // Banglish.
        listOf("muche", "dao"), listOf("bad", "dao"), listOf("bad", "de"),
        listOf("batil", "koro"), listOf("sajiye", "dao"),
        listOf("bodle", "dao"), listOf("shesh", "koro"),
        listOf("group", "e", "dao"), listOf("group", "e", "de")
    )

    // ------------------------------------------------------------------
    // Complex (§4.1) — time / date / recurrence / several jobs
    // ------------------------------------------------------------------

    private fun isComplex(lower: String, tokens: List<String>): Boolean {
        // Any digit (Latin or Bengali) smells like a clock time or a
        // date; a comma/semicolon smells like several jobs.
        if (lower.any { it in '0'..'9' || it in '০'..'৯' }) return true
        if (lower.any { it == ',' || it == ';' || it == '،' }) return true
        if ("o'clock" in lower || "oclock" in lower) return true
        if (Regex("\\b(a\\.m\\.|p\\.m\\.)").containsMatchIn(lower)) return true
        if (tokens.any { it in COMPLEX_TOKENS }) return true
        if (tokens.any { token ->
                COMPLEX_BN_STEMS.any { stem ->
                    matchesStem(token, stem, BN_SUFFIXES)
                }
            }
        ) return true
        if (COMPLEX_PHRASES.any { phrase -> containsPhrase(tokens, phrase) }) {
            return true
        }
        if (hasNumberWordTime(tokens)) return true
        if (hasInTimePhrase(tokens)) return true
        return false
    }

    /**
     * Bengali inflection suffixes allowed after a hint stem, so
     * "কালকে/কালকের/শুক্রবারে/সকালে/সন্ধ্যায়" match while innocent
     * words that merely start with the stem do not: "কালো" (black,
     * কাল+ো), "আজব" (strange, আজ+ব), "পরীক্ষা" (exam, পর+ীক্ষা),
     * "প্রতিযোগিতা" (competition — প্রতি is handled by its own
     * closed compounds below, never as a bare stem).
     */
    private val BN_SUFFIXES = setOf(
        "", "কে", "কের", "ে", "তে", "য়", "য়ে", "র", "ের", "টা", "টায়",
        "টার", "গুলো", "গুলোকে", "ই", "ও", "বেলা", "দিন", "কার"
    )

    private val COMPLEX_BN_STEMS = listOf(
        // Date: today / tomorrow / day after / next / week, month
        // names (Gregorian + Bengali), weekday names.
        "আজ", "কাল", "আগামীকাল", "পরশু", "আগামী", "সপ্তাহ", "মাস", "বছর",
        "জানুয়ারি", "ফেব্রুয়ারি", "মার্চ", "এপ্রিল", "জুন", "জুলাই",
        "আগস্ট", "সেপ্টেম্বর", "অক্টোবর", "নভেম্বর", "ডিসেম্বর",
        "বৈশাখ", "জ্যৈষ্ঠ", "আষাঢ়", "শ্রাবণ", "ভাদ্র", "আশ্বিন",
        "কার্তিক", "অগ্রহায়ণ", "পৌষ", "মাঘ", "ফাল্গুন", "চৈত্র",
        "শনিবার", "রবিবার", "সোমবার", "মঙ্গলবার", "বুধবার",
        "বৃহস্পতিবার", "শুক্রবার",
        // Dayparts.
        "সকাল", "দুপুর", "বিকেল", "সন্ধ্যা", "রাত", "ভোর",
        // Clock / relative: সময়, ঘণ্টা, মিনিট; পর/পরে/পরের only —
        // "আগে" is deliberately absent (spec §4.1 pins it as an
        // accepted false negative).
        "সময়", "ঘণ্টা", "মিনিট",
        // Recurrence compounds (bare প্রতি never matches).
        "প্রতিদিন", "প্রতিসপ্তাহ", "প্রতিমাস", "প্রতিবার", "প্রতিরাত",
        "প্রতিসকাল", "রোজ",
        // Reminder / priority.
        "জরুরি",
        // Several jobs.
        "তারপর"
    )

    private val COMPLEX_TOKENS = setOf(
        // Bengali whole tokens: মে (May — stem matching would eat
        // মেয়ে/মেঘ), মধ্যে, আধা, এবং, আর, বাজে, পর/পরে/পরের.
        "মে", "মধ্যে", "আধা", "এবং", "আর", "বাজে", "পর", "পরে", "পরের", "প্রতি",
        // English date/daypart. "may" is absent on purpose: the
        // modal verb would make half of all titles complex, and
        // "May 5" is caught by the digit.
        "today", "tomorrow", "tonight",
        "monday", "tuesday", "wednesday", "thursday", "friday",
        "saturday", "sunday",
        "mondays", "tuesdays", "wednesdays", "thursdays", "fridays",
        "saturdays", "sundays",
        "january", "february", "march", "april", "june", "july",
        "august", "september", "october", "november", "december",
        "morning", "afternoon", "evening", "night", "noon", "midnight",
        // English clock/relative/recurrence/reminder/several.
        "am", "pm", "hour", "hours", "minute", "minutes", "min", "mins",
        "later", "every", "daily", "weekly", "monthly", "yearly",
        "remind", "reminder", "urgent", "and", "then",
        // Banglish date/daypart.
        "aj", "ajke", "ajker", "kal", "kalke", "kalker", "agamikal",
        "agami", "porshu", "porshudin", "soptaho", "soptah", "soptahe",
        "mash", "mashe", "masher", "bochor",
        "shonibar", "sonibar", "robibar", "sombar", "mongolbar",
        "monggolbar", "budhbar", "budbar", "brihoshpotibar",
        "brihospotibar", "shukrobar", "sukrobar",
        "sokal", "sokale", "sokaler", "dupur", "dupure",
        "bikel", "bikele", "bikal", "bikale",
        "sondha", "sondhay", "sondhar", "rat", "rate", "rater",
        "vor", "vore",
        // Banglish clock/relative/recurrence/reminder/several.
        "somoy", "baje", "pore", "por", "moddhe", "majhe",
        "ghonta", "ghontay", "ghontar", "minit", "adha",
        "proti", "protidin", "prottek", "roj", "joruri",
        "ebong", "tarpor", "ar"
    )

    private val COMPLEX_PHRASES: List<List<String>> = listOf(
        // Reminder: মনে করিয়ে (দাও) / Banglish mone koriye.
        listOf("মনে", "করিয়ে"), listOf("মনে", "করাইয়ে"),
        listOf("মনে", "করাও"),
        listOf("mone", "koriye"), listOf("mone", "koraiyo"),
        listOf("mone", "korao"),
        // Priority.
        listOf("high", "priority"),
        // English relative date phrases (bare "next"/"this" never).
        listOf("next", "week"), listOf("next", "month"),
        listOf("next", "year"), listOf("this", "week"),
        listOf("this", "month"), listOf("this", "year")
    )

    /**
     * Number-word clock forms (§4.1): নয়টা/নয়টায়/নয় টায়, noytay/
     * noy tay. The article একটা/ekta is excluded — it is in half of
     * all Bengali sentences and means "a", not "one o'clock";
     * একটায়/ek tay (one o'clock) still matches. A bare টা/টায়/টার
     * suffix never matches either ("কাজটা গোছানো" is simple).
     */
    private fun hasNumberWordTime(tokens: List<String>): Boolean {
        for ((index, token) in tokens.withIndex()) {
            for (number in BN_NUMBER_WORDS) {
                if (token == number + "টায়" || token == number + "টার") {
                    return true
                }
                if (number != "এক" && token == number + "টা") return true
            }
            for (number in BANGLISH_NUMBER_WORDS) {
                if (token == number + "tay" || token == number + "tar") {
                    return true
                }
                if (number != "ek" && token == number + "ta") return true
            }
            val next = tokens.getOrNull(index + 1) ?: continue
            if (token in BN_NUMBER_WORDS && next in setOf("টায়", "টার")) {
                return true
            }
            if (token in BN_NUMBER_WORDS && token != "এক" && next == "টা") {
                return true
            }
            if (token in BANGLISH_NUMBER_WORDS && next in setOf("tay", "tar")) {
                return true
            }
            if (token in BANGLISH_NUMBER_WORDS && token != "ek" && next == "ta") {
                return true
            }
        }
        return false
    }

    private val BN_NUMBER_WORDS = setOf(
        "এক", "দুই", "তিন", "চার", "পাঁচ", "ছয়", "সাত", "আট", "নয়",
        "দশ", "এগারো", "বারো", "আড়াই", "দেড়"
    )

    private val BANGLISH_NUMBER_WORDS = setOf(
        "ek", "dui", "tin", "char", "pach", "panch", "choy", "sat",
        "aat", "noy", "dosh", "egaro", "baro", "arai", "der"
    )

    /**
     * English "in" only with a time companion ("in two hours",
     * "in a bit") — bare "in" ("sign in", "hand in") is simple.
     * Digit/hour companions are already caught above; this covers
     * the number-word and vague forms.
     */
    private fun hasInTimePhrase(tokens: List<String>): Boolean {
        val companions = setOf(
            "a", "an", "few", "couple",
            "one", "two", "three", "four", "five", "six", "seven",
            "eight", "nine", "ten", "eleven", "twelve"
        )
        return tokens.zipWithNext().any { (first, second) ->
            first == "in" && second in companions
        }
    }

    private fun matchesStem(
        token: String,
        stem: String,
        suffixes: Set<String>
    ): Boolean =
        token.startsWith(stem) && token.removePrefix(stem) in suffixes

    private fun containsPhrase(
        tokens: List<String>,
        phrase: List<String>
    ): Boolean {
        if (phrase.size > tokens.size) return false
        return (0..tokens.size - phrase.size).any { start ->
            tokens.subList(start, start + phrase.size) == phrase
        }
    }
}

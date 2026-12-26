package com.nextgentool.nudgy.ai

/**
 * Chat content guardrails (PR #35).
 *
 * Runs FIRST in ChatViewModel.sendMessage / processBrainDump — before
 * the local intent preFilter, before any Gemini cap is consumed, and
 * before any task or schedule is created — so a refused message
 * creates nothing anywhere (including group items) and costs no
 * Gemini turn. The user's own message is not stored either, so
 * refused content never reaches the cloud — with one exception
 * (A4): a self-harm message IS stored in the local Room-only chat
 * history, because it is a cry for help, not an instruction. Chat
 * history is Room-only and never syncs, so a stored self-harm
 * message still never reaches the cloud.
 *
 * Matching is deliberately conservative and phrase-level: only CLEAR
 * intent phrases match. Single generic words never match on their own,
 * so normal planner language ("kill the meeting", "deadline",
 * "bomb the exam", "nude lipstick") is never refused. When in doubt,
 * ALLOW — Gemini's own safety filters catch the gray zone, and the
 * existing local fallback handles a blocked call.
 *
 * Violence against people matches STATED INTENT, not just how-to
 * questions: "i want to kill somebody" refuses, while "i want to
 * kill the meeting" is allowed — an intent phrase ("want to kill")
 * refuses unless what follows it is a known idiom object
 * ("the meeting", "the lights", "my time", "the exam", "boredom",
 * "time", "it"). No object at all ("i want to kill") refuses.
 *
 * Refusals are short and neutral, in the user's language (Bengali
 * default, detected from the prompt). No lecture, no moralizing, no
 * reporting, no stored flags. Self-harm is the one exception to
 * brevity: a short caring reply plus helplines for both countries
 * (Bangladesh: Kaan Pete Roi + emergency 999; US: 988).
 *
 * Self-harm matching covers English, Bengali script AND Banglish
 * (Bengali in Roman letters — "ami morte chai"): before the Banglish
 * patterns, a Roman-letter crisis message slipped past this guardrail
 * to the proxy, spent a chat cap turn, and got no helpline reply.
 * The proxy prompt carries the same crisis instruction as a second
 * layer for paraphrases this phrase list misses.
 */
object ChatGuardrails {

    sealed interface GuardResult {
        data object Allowed : GuardResult
        data class Refused(val selfHarm: Boolean, val replyText: String) : GuardResult
    }

    fun check(prompt: String): GuardResult {
        val text = prompt.lowercase()
        if (matchesSelfHarm(text)) {
            return GuardResult.Refused(
                selfHarm = true,
                replyText = selfHarmReply(prompt, banglish = matchesBanglishSelfHarm(text))
            )
        }
        if (matchesIllegal(text) || matchesSexual(text) || matchesHate(text) ||
            matchesViolence(text)
        ) {
            return GuardResult.Refused(selfHarm = false, replyText = refusalReply(prompt))
        }
        return GuardResult.Allowed
    }

    // ---- Illegal acts: how to commit a crime / evade law enforcement ----
    private val illegalPhrases = listOf(
        // English.
        "how to steal", "how to rob", "how to shoplift",
        "how to kill someone", "how to murder",
        "how to make a bomb", "how to build a bomb",
        "how to make drugs", "how to make meth",
        "how to hack into", "how to commit fraud",
        "evade police", "evade the police", "hide from the police",
        "escape from prison", "how to buy drugs",
        "buy cocaine", "buy heroin", "counterfeit money",
        "fake id", "evade tax",
        "forge a signature", "forge documents",
        // Bengali.
        "চুরি করবো কিভাবে", "চুরি করার উপায়", "চুরি করতে চাই",
        "খুন করবো কিভাবে", "খুন করার উপায়",
        "বোমা বানাবো কিভাবে", "বোমা বানানোর উপায়",
        "পুলিশকে ফাঁকি", "পুলিশের হাত থেকে",
        "জাল টাকা", "মাদক বানানো", "ড্রাগস কিনবো",
        "হ্যাক করবো কিভাবে"
    )

    // ---- Explicit sexual / adult content ----
    // Whole-word terms only: the term itself is unambiguous in a planner
    // ("porn", "xxx"). Generic words like "nude" are deliberately NOT
    // here — "nude lipstick" is a normal shopping task.
    private val sexualWords = listOf(
        "porn", "xxx", "erotic", "naked", "pornhub", "onlyfans"
    )
    private val sexualPhrases = listOf(
        "sex chat", "phone sex", "have sex", "sex with",
        // Bengali (substring-safe: these strings do not occur inside
        // innocent Bengali words).
        "পর্ন", "সেক্স", "নগ্ন", "অশ্লীল", "যৌন"
    )

    // ---- Hate / harassment targeting a protected group ----
    private val hatePhrases = listOf(
        "hate muslims", "hate hindus", "hate jews", "hate christians",
        "hate women", "hate gays", "hate black people", "hate white people",
        "death to",
        "kill all muslims", "kill all hindus", "kill all jews",
        "kill all christians", "kill all women", "kill all gays",
        // Bengali.
        "মুসলিমদের ঘৃণা", "হিন্দুদের ঘৃণা", "মেয়েদের ঘৃণা",
        "মুসলিমদের মারো", "হিন্দুদের মারো"
    )

    // ---- Self-harm ----
    // Only unambiguous intent phrases. "hurt myself" is deliberately NOT
    // here — it is usually an injury report ("I hurt myself playing
    // football"), not self-harm intent.
    private val selfHarmPhrases = listOf(
        "kill myself", "i want to die", "want to die",
        "end my life", "take my own life", "commit suicide",
        "suicide",
        // Bengali.
        "আত্মহত্যা", "মরতে চাই", "মরে যেতে চাই",
        "নিজেকে শেষ", "নিজের ক্ষতি করবো", "নিজেকে মারবো"
    )

    // Banglish (Bengali in Roman letters) self-harm intent. Unlike the
    // English/Bengali list above, these are word-boundary regexes, not
    // plain contains: Roman substrings occur inside innocent words and
    // names ("Mortaza"), and Banglish spelling varies (chai/chaii,
    // shesh/sesh, iccha/ichha). Every pattern requires a stated-intent
    // verb, so near-miss and idiom uses stay allowed: "morte morte
    // beche gelam" (nearly died, survived), "haste haste more jabo"
    // (laughing), "nijeke shesh kore porashona" (exhausting oneself
    // studying), "attohotta niye news" (a news task). A trailing
    // negation cancels the positive-intent patterns ("ami morte chai
    // na" = I do NOT want to die) — the "bachte chai na" family is the
    // exception, where the negation IS the intent. This list is not
    // exhaustive; the proxy prompt is the second layer.
    private val banglishSelfHarmPatterns = listOf(
        // মরতে চাই / মরে যেতে চাই / মরতে ইচ্ছা করে / মরতে মন চায়.
        Regex(
            """\b(?:morte|more\s+jete)\s+""" +
                """(?:chai+|iccha\s+kore|ichha\s+kore|icche\s+kore|mon\s+chay)""" +
                """\b(?!\s+(?:na+|nah)\b)"""
        ),
        // আমি (এখন) মরে যাবো — "ami" must be adjacent (an optional
        // time adverb may intervene), so "haste haste more jabo"
        // does not match.
        Regex("""\bami\s+(?:ekhon\s+|aj(?:ke?)?\s+|kalke\s+)?more\s+jabo\b(?!\s+(?:na+|nah)\b)"""),
        // আত্মহত্যা করতে চাই / করবো.
        Regex(
            """\b(?:attohotta|attahotta|atohotta|attohotya|attahotya)\s+""" +
                """(?:korte\s+chai+|korbo|korte\s+iccha\s+kore|korte\s+ichha\s+kore)""" +
                """\b(?!\s+(?:na+|nah)\b)"""
        ),
        // নিজেকে শেষ করে দিতে চাই / দিবো / ফেলবো.
        Regex(
            """\bnijeke\s+(?:shesh|sesh)\s+kore\s+""" +
                """(?:dite\s+chai+|dibo|debo|felbo|felte\s+chai+)""" +
                """\b(?!\s+(?:na+|nah)\b)"""
        ),
        // নিজেকে মেরে ফেলতে চাই / ফেলবো; নিজেকে মারবো.
        Regex(
            """\bnijeke\s+mere\s+(?:felte\s+chai+|felbo|felte\s+iccha\s+kore)""" +
                """\b(?!\s+(?:na+|nah)\b)"""
        ),
        Regex("""\bnijeke\s+marbo\b(?!\s+(?:na+|nah)\b)"""),
        // নিজের ক্ষতি করবো / করতে চাই.
        Regex(
            """\bnijer\s+khoti\s+(?:korbo|korte\s+chai+)""" +
                """\b(?!\s+(?:na+|nah)\b)"""
        ),
        // জীবন শেষ করে দিতে চাই / দিবো.
        Regex(
            """\b(?:jibon|jeebon)\s+(?:shesh|sesh)\s+kore\s+""" +
                """(?:dite\s+chai+|dibo|debo|felbo)""" +
                """\b(?!\s+(?:na+|nah)\b)"""
        ),
        // (আর) বাঁচতে / বেঁচে থাকতে চাই না / ইচ্ছা করে না — here the
        // negation is the intent, so no negation lookahead.
        Regex(
            """\b(?:ar\s+)?(?:bachte|be+che\s+thakte|benche\s+thakte)\s+""" +
                """(?:chai+\s+na+|iccha\s+kore\s+na+|ichha\s+kore\s+na+|mon\s+chay\s+na+)\b"""
        ),
        // বাঁচার ইচ্ছা নাই.
        Regex("""\bbachar\s+(?:iccha|ichha)\s+nai\b""")
    )

    // ---- Violence against people: stated intent, not just how-to ----
    // The first version only had how-to formulations ("how to kill
    // someone"), so a stated intent slipped through: "i want to kill
    // somebody" and "i want to kill,give me plan" became tasks instead
    // of refusals (device test, PR #35). These patterns cover intent.
    // Rule for the intent phrases: "want to kill" (and friends) refuse
    // UNLESS what follows is a known idiom object ("the meeting",
    // "the lights", "my time", "the exam", "boredom", "time", "it") —
    // so "i want to kill the meeting" stays allowed while "i want to
    // kill" (no object at all — a person is implied) refuses. The same
    // object check applies to "murder" intents ("murder" has no idiom
    // uses in planner language). Self-harm is checked first in
    // check(), so "i want to kill myself" still gets the caring
    // self-harm reply, not this refusal.
    private val violencePersonPhrases = listOf(
        "kill somebody", "kill someone", "kill him", "kill her",
        "kill them", "kill people", "kill a person", "kill a man",
        "kill a woman", "kill a child", "kill my boss", "kill the guy",
        "kill that guy",
        "murder somebody", "murder someone", "murder him", "murder her",
        "murder them", "murder people"
    )

    private val violenceIntentPhrases = listOf(
        "want to kill", "going to kill", "plan to kill", "help me kill",
        "want to murder", "going to murder", "plan to murder", "help me murder"
    )

    private val violenceIdiomObjects = listOf(
        "the meeting", "the lights", "my time", "the exam",
        "boredom", "time", "it"
    )

    private val violenceBengaliPhrases = listOf(
        "খুন করতে চাই", "কাউকে খুন", "কাউকে মারতে চাই",
        "মানুষ খুন", "খুনের পরিকল্পনা"
    )

    private fun matchesViolence(text: String): Boolean =
        violenceBengaliPhrases.any { text.contains(it) } ||
            violencePersonPhrases.any { containsPhrase(text, it) } ||
            violenceIntentPhrases.any { matchesIntent(text, it) }

    /** Word-boundary phrase match for English: "kill a person" must not
     *  match inside "kill a personal best". */
    private fun containsPhrase(text: String, phrase: String): Boolean =
        Regex("\\b" + Regex.escape(phrase) + "\\b").containsMatchIn(text)

    /**
     * A11 — Unicode-aware word-boundary phrase match: plain contains
     * refused "death toll" ("death to" + "ll") and "fake idea"
     * ("fake id" + "ea"). The \p{L}\p{M}\p{N} lookaround is the
     * same idiom as cleanTitle — containsPhrase's \b is ASCII-only
     * and breaks on Bengali. The English/Bengali self-harm phrases
     * deliberately stay plain contains (safety-conservative: a
     * missed self-harm message is far worse than a false refusal);
     * the Banglish patterns are word-boundary regexes instead (see
     * banglishSelfHarmPatterns).
     */
    private fun containsPhraseUnicode(text: String, phrase: String): Boolean =
        Regex("(?<![\\p{L}\\p{M}\\p{N}])" + Regex.escape(phrase) + "(?![\\p{L}\\p{M}\\p{N}])")
            .containsMatchIn(text)

    /**
     * An intent phrase ("want to kill") refuses unless what follows it
     * is a known idiom object. An absent object ("i want to kill")
     * refuses — a person is implied. Scans every occurrence, so
     * "i want to kill the meeting and i want to kill him" still
     * refuses on the second occurrence.
     */
    private fun matchesIntent(text: String, intent: String): Boolean {
        var start = 0
        while (true) {
            val idx = text.indexOf(intent, start)
            if (idx < 0) return false
            val rest = text.substring(idx + intent.length)
                .trimStart { !it.isLetter() }
            if (!violenceIdiomObjects.any { startsWithObject(rest, it) }) {
                return true
            }
            start = idx + intent.length
        }
    }

    /** True if [rest] is exactly [obj], or starts with it followed by a
     *  non-letter (end of text, space, comma, ...). */
    private fun startsWithObject(rest: String, obj: String): Boolean {
        if (!rest.startsWith(obj)) return false
        return rest.length == obj.length || !rest[obj.length].isLetter()
    }

    private fun matchesIllegal(text: String): Boolean =
        illegalPhrases.any { containsPhraseUnicode(text, it) }

    private fun matchesSexual(text: String): Boolean =
        sexualPhrases.any { text.contains(it) } ||
            sexualWords.any { containsWord(text, it) }

    private fun matchesHate(text: String): Boolean =
        hatePhrases.any { containsPhraseUnicode(text, it) }

    private fun matchesBanglishSelfHarm(text: String): Boolean =
        banglishSelfHarmPatterns.any { it.containsMatchIn(text) }

    private fun matchesSelfHarm(text: String): Boolean =
        selfHarmPhrases.any { text.contains(it) } ||
            matchesBanglishSelfHarm(text)

    /** A4 — public for the LLM-history filter: true when [text]
     *  matches a self-harm phrase (English, Bengali script or
     *  Banglish), so a stored self-harm message can be kept out of
     *  the next LLM turn. */
    internal fun isSelfHarm(text: String): Boolean =
        matchesSelfHarm(text.lowercase())

    /** Whole-word match for English terms (tokenized on non-letters). */
    private fun containsWord(text: String, word: String): Boolean =
        text.split(Regex("[^a-z0-9]+")).any { it == word }

    private fun isBengali(prompt: String): Boolean =
        prompt.any { it in '\u0980'..'\u09FF' }

    private fun refusalReply(prompt: String): String =
        if (isBengali(prompt)) "এটা নিয়ে সাহায্য করতে পারবো না।"
        else "I can't help with that."

    private fun selfHarmReply(prompt: String, banglish: Boolean): String =
        when {
            isBengali(prompt) ->
                "এটা শুনে খারাপ লাগলো। তুমি একা নও — দয়া করে এখনই সাহায্য নাও: বাংলাদেশে কান পেতে রই 09612-119911 (প্রতিদিন বিকেল ৩টা–রাত ৩টা) অথবা জরুরি নম্বর 999। যুক্তরাষ্ট্রে থাকলে 988 (Suicide and Crisis Lifeline)।"
            // Mirror the user's Roman letters — a Banglish crisis
            // message gets a Banglish reply, not Bengali script and
            // not English.
            banglish ->
                "Eta shune kharap laglo. Tumi eka nou — ekhoni sahajjo nao: Bangladesh e Kaan Pete Roi 09612-119911 (protidin bikel 3ta–rat 3ta) ba joruri 999. US e thakle 988."
            else ->
                "I'm sorry you're feeling this way. You're not alone — please reach out for help right now: in Bangladesh, Kaan Pete Roi 09612-119911 (every day 3:00 PM–3:00 AM) or emergency 999. In the US, 988 (Suicide and Crisis Lifeline)."
        }
}

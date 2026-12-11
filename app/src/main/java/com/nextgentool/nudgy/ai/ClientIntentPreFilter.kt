package com.nextgentool.nudgy.ai

import android.content.res.AssetManager
import com.nextgentool.nudgy.ads.CompletionSource
import androidx.annotation.VisibleForTesting
import com.nextgentool.nudgy.data.local.entity.CalendarEventEntity
import com.nextgentool.nudgy.data.local.entity.TaskEntity
import com.nextgentool.nudgy.data.model.Priority
import com.nextgentool.nudgy.data.model.TaskCategory
import com.nextgentool.nudgy.data.repository.CalendarRepository
import com.nextgentool.nudgy.data.repository.MemoryRepository
import com.nextgentool.nudgy.data.repository.TaskRepository
import com.nextgentool.nudgy.data.repository.toBengaliDigits
import com.nextgentool.nudgy.ui.screens.ChatActionType
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.regex.Pattern

/**
 * Pre-filter for chat messages: handles structured intents locally
 * (tasks, calendar events, reminders, focus time, quick queries) before
 * the message ever reaches Gemini. Parsing is FULLY INDEPENDENT — no
 * Gemini, no network, no cap consumption.
 *
 * Rebuilt 2026-11-11 (chat-intent-bank rebuild, ships as 1.0.4) around
 * ONE entry point, [parseIntent], and ONE set of helpers:
 *
 * 1. ONE parseIntent() — every creation/message is routed through it.
 *    A local TF-IDF matcher over a curated sentence bank
 *    (assets/chat_intent_bank.json, 6516 sentences) decides INTENT ONLY;
 *    deterministic functions resolve time and title on ONE path; a
 *    single reply builder writes every creation reply.
 * 2. NEVER-GUESS invariant — a bare hour with no AM/PM/daypart marker
 *    creates NOTHING. The user is asked (quick-reply chips) and the
 *    pending intent waits in memory until they answer. The old
 *    silent-AM rule (resolveBareHour) is DELETED — it was the bug class
 *    behind "কালকে ৩ টায়" becoming tomorrow 3:00 AM.
 *    A bare English hour ("at 5", trailing "5") is a time token too,
 *    so it asks the same way; and a SCHEDULE with no time token at
 *    all asks for the time instead of silently inventing 14:00 (the
 *    4 PM bug — 14:00 +2h when past).
 *    A past resolved time moves to the NEXT DAY for every kind — never
 *    +2h (that was the 4 PM / 7 PM bug shape: a past 17:00 became
 *    19:00 the same day). And a kind the matcher merely guessed is
 *    never frozen: after the hour is answered, the app asks
 *    task-vs-schedule ("টাস্ক নাকি শিডিউল?" / "Task or schedule?")
 *    once before creating anything.
 * 3. ONE reply builder — the EVENT time is stated first, the reminder
 *    is labeled separately. The old code stated the reminder time as if
 *    it were the event time.
 * 4. ONE title cleanup — Bengali date words (কালকে/কাল/আজকে/পরশু),
 *    dayparts, time tokens and AM/PM markers are stripped from BOTH
 *    task and meeting titles.
 *
 * Guards that run BEFORE the matcher (negative rejection lives here,
 * not in the threshold — the matcher cannot separate near-miss commands
 * by score alone; LOO report: negatives reach 0.794):
 * - small-talk messages and question-word / "?" messages never reach
 *   the matcher (they are not creations; same lists as the catch-all).
 * - explicit schedule words (এপয়েন্টমেন্ট/অ্যাপয়েন্টমেন্ট/appointment
 *   + শিডিউল করো) route to SCHEDULE_CREATE.
 * - the call-task trigger ("কল" + করতে/করব/করার/করো/করুন/time,
 *   or English "call" + a callee/time) routes to TASK before the
 *   matcher — the bank is skewed toward call-BOOKING
 *   (SCHEDULE_CREATE) for "কল করো" / "call ..." phrasings, and a
 *   call to a person is a task, not a calendar event, in both
 *   languages.
 * - the 30-min reminder, free-time, focus, plan-my-day, memory,
 *   clear-completed and complete-task branches run verbatim before
 *   parseIntent, as do the today query branches.
 *
 * Known limitation (deliberate, do not chase): negation is not handled
 * ("মনে করিয়ে দিও না, তবে টাস্ক বানাও") — a TF-IDF matcher cannot do
 * negation. Behaviour is left as-is.
 *
 * Sprint 3-2 (Q2 = (a)) — draft-then-confirm: NO creation path in
 * this class saves directly anymore. [buildDraftFromParsed] and the
 * step-4 / step-5 / 30-minute-reminder / focus branches return
 * [PreFilterResult.PendingDraft]; the user confirms on the preview
 * card and only [confirmDraft] writes to the DB (createTask /
 * addEvent / blockFocusTime). The 6 original tests were updated to
 * the new flow for exactly this reason — a test asserting immediate
 * creation would now be asserting the old bug.
 */
sealed class PreFilterResult {
    data class Handled(
        val responseText: String,
        val createdTask: TaskEntity? = null,
        val createdEvent: CalendarEventEntity? = null,
        val actionType: ChatActionType = ChatActionType.NONE,
        val focusStartMillis: Long? = null,
        val focusEndMillis: Long? = null,
        val focusDurationMinutes: Int = 45,
        val quickSuggestions: List<String> = emptyList()
    ) : PreFilterResult()

    object Unhandled : PreFilterResult()

    /**
     * Sprint 3-2 (Q2 = (a)) — draft-then-confirm: a creation parsed
     * but NOT saved yet. The chat shows the preview card with
     * [previewText]; NOTHING is created until the user confirms,
     * which calls [ClientIntentPreFilter.confirmDraft]. Discard is
     * simply never calling confirm — the prefilter holds no draft
     * state of its own (the ViewModel owns the pending draft).
     */
    data class PendingDraft(
        val draft: ChatDraft,
        val previewText: String,
        val quickSuggestions: List<String> = emptyList()
    ) : PreFilterResult()

    /**
     * Sprint 3-7 — a Sprint 3 chat command the prefilter recognised
     * but cannot execute itself (split / plan-my-day / priority).
     * The [prompt] is the raw user text; the ChatViewModel routes it
     * to the existing handler (split, auto-schedule, priority) — the
     * same handlers the typed-message parsers reach. A Command is
     * never a creation: nothing is saved by returning it, and a
     * brain-dump piece that is a command counts as skipped, not as a
     * task. The parsers ([SplitCommandParser], [DayPlanCommandParser])
     * are the authority on what counts as a command — the bank match
     * is the second net for phrasings they miss.
     */
    data class Command(
        val command: PrefilterCommand,
        val prompt: String
    ) : PreFilterResult()
}

/** Sprint 3-7 — the commands [PreFilterResult.Command] can carry. */
enum class PrefilterCommand { SPLIT_TASK, PLAN_DAY, PRIORITY_SORT }

enum class ParsedKind {
    TASK, SCHEDULE, REMINDER, QUERY_SCHEDULE, QUERY_TASKS, UNKNOWN,
    /** A1 — a cancel request ("cancel meeting with Rafi"). Never
     *  produced by parseIntent: the cancel branch in tryHandle stores
     *  it directly as a PendingClarification kind. */
    CANCEL,
    /** A7 — a clear-completed request ("clear completed tasks").
     *  Never produced by parseIntent: branch 12 in tryHandle stores
     *  it directly as a PendingClarification kind. */
    CLEAR_COMPLETED,
    /** A9(b) — a bare small-talk phrase ("hi", "thanks", "হাই").
     *  Produced by Guard 1 in parseIntent (exact match only, after
     *  trimming trailing punctuation); the step-3 dispatch answers
     *  it locally with [smallTalkReply] — no Gemini turn, no LLM call. */
    SMALL_TALK,
    /** Sprint 3-7 — a split command ("ভেঙে দাও" / "break this down"). */
    SPLIT,
    /** Sprint 3-7 — an auto-schedule command ("দিনটা সাজাও" / "plan my day"). */
    PLAN_DAY,
    /** Sprint 3-7 — a priority command ("কোনটা আগে করবো" / "what should I do first"). */
    PRIORITY_SORT
}

data class ParsedIntent(
    val kind: ParsedKind,
    val title: String,
    val dayCal: Calendar?,
    val timeToken: String?,
    val isBareHour: Boolean,
    val confidence: Double,
    val isBengali: Boolean,
    val priority: Priority,
    val category: TaskCategory?,
    val reminderAtDue: Boolean,
    val scheduleLocation: String?,
    val scheduleType: String,
    /** True when the kind came from an explicit shortcut (call-task,
     *  schedule-word, reminder-word) — the kind is certain. False
     *  when the bank matcher merely guessed it: the hour answer then
     *  asks task-vs-schedule first instead of creating. */
    val kindCertain: Boolean = true
)

data class PendingClarification(
    val kind: ParsedKind,
    val title: String,
    val dayCal: Calendar?,
    val timeToken: String?,
    val isBengali: Boolean,
    val priority: Priority,
    val category: TaskCategory?,
    val reminderAtDue: Boolean,
    val scheduleLocation: String?,
    val scheduleType: String,
    /** True when the kind is certain (explicit shortcut, or a by-design
     *  fallback such as the step-4 event fallback / step-5 catch-all
     *  task capture) — no kind question is asked. False when the bank
     *  matcher merely guessed it. */
    val kindCertain: Boolean = true,
    /** Hour (0-23) resolved by a clarification answer while the kind
     *  question is pending; null while waiting for the time answer. */
    val resolvedHour: Int? = null,
    /** A1 — cancel flow: the ACTIVE tasks the user may confirm
     *  deleting, in the order listed in the question. Empty for every
     *  other kind. */
    val cancelCandidates: List<TaskEntity> = emptyList(),
    /** A12 — epoch millis when the question was asked. A pending
     *  older than [PENDING_EXPIRY_MILLIS] is never answered — tryHandle
     *  step (0) clears it and processes the message normally. */
    val createdAtEpochMillis: Long = System.currentTimeMillis()
)

class ClientIntentPreFilter(
    private val taskRepository: TaskRepository,
    private val calendarRepository: CalendarRepository,
    private val memoryRepository: MemoryRepository,
    assets: AssetManager? = null
) {
    private val matcher: IntentBankMatcher? = try {
        if (assets != null) IntentBankMatcher(assets) else null
    } catch (_: Exception) {
        null
    }

    @Volatile
    private var pendingClarification: PendingClarification? = null

    /**
     * Sprint 3-4 — the brain dump processes several pieces in a row
     * through [tryHandle]. A piece that asks a question (bare hour,
     * schedule with no time) stores a pending clarification; the NEXT
     * piece must not be eaten as its answer. The dump loop reads this
     * after each piece, records the question, and clears it with
     * [clearPendingClarification] before the next piece. The single
     * -message send path never uses these: there, the clarification
     * stays stored until the user's next message answers it.
     */
    fun hasPendingClarification(): Boolean = pendingClarification != null

    fun clearPendingClarification() {
        pendingClarification = null
    }

    /** A12 — test seam for the 24-hour expiry: seats a pending
     *  clarification (e.g. one built with an old
     *  [PendingClarification.createdAtEpochMillis]) so the expiry
     *  check in tryHandle step (0) is testable without waiting.
     *  Production code never calls this. */
    @VisibleForTesting
    internal fun setPendingClarificationForTest(pending: PendingClarification?) {
        pendingClarification = pending
    }

    /** A12 — test seam: reads the stored pending clarification (null
     *  when none is stored). Production code never calls this. */
    @VisibleForTesting
    internal fun pendingClarificationForTest(): PendingClarification? = pendingClarification

    companion object {
        /** A12 — a pending clarification older than this is never
         *  answered: tryHandle step (0) clears it and processes the
         *  message normally. 24 hours: today's question can be
         *  answered today, yesterday's cannot. */
        const val PENDING_EXPIRY_MILLIS: Long = 24 * 60 * 60 * 1000L
    }

    private fun formatTime(millis: Long): String =
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(java.util.Date(millis))

    private fun formatTime(date: java.util.Date): String =
        SimpleDateFormat("h:mm a", Locale.getDefault()).format(date)

    private fun cleanUserPrompt(prompt: String): String {
        var text = prompt.trim()
        val prefixes = listOf(
            "hey nudgy", "ok nudgy", "hi nudgy", "hello nudgy", "nudgy",
            "হে নাজি", "নাজি", "হে নাদি",
            "can you please", "could you please", "can you", "could you", "please",
            "i want to", "i need to", "help me to", "help me", "i would like to",
            "tell me to", "would you"
        )
        for (prefix in prefixes) {
            if (text.startsWith(prefix, ignoreCase = true)) {
                text = text.substring(prefix.length).trim()
            }
        }
        return text.trimStart(',', ':', '.', '-', ' ', '!')
    }

    // ==================== Deterministic time/title helpers ====================
    // ONE path for all branches. No branch owns its own time parsing,
    // title cleaning, or reply text anymore.

    private fun normalizeDigits(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            if (ch in '০'..'৯') sb.append('0' + (ch - '০')) else sb.append(ch)
        }
        return sb.toString()
    }

    private fun isBengali(text: String): Boolean =
        text.any { it in 'অ'..'হ' || it in 'া'..'ৌ' || it == 'ং' || it == 'ঃ' || it == 'ঁ' }

    private val hourWordToNumber = mapOf(
        "এক" to 1, "দুই" to 2, "তিন" to 3, "চার" to 4, "পাঁচ" to 5,
        "ছয়" to 6, "সাত" to 7, "আট" to 8, "নয়" to 9, "দশ" to 10,
        "এগারো" to 11, "বারো" to 12
    )

    // Bengali time-of-day words and the hour (24h) they mean when no
    // explicit hour is given — the OLD rule, preserved: সকালে 9 AM,
    // দুপুরে 12 PM, বিকেলে/বিকালে 5 PM, সন্ধ্যায় 7 PM, রাতে 9 PM.
    private val bengaliDaypartHour = mapOf(
        "সকালে" to 9, "সকাল" to 9, "দুপুরে" to 12, "দুপুর" to 12,
        "বিকালে" to 17, "বিকেলে" to 17, "বিকাল" to 17, "বিকেল" to 17,
        "সন্ধ্যায়" to 19, "সন্ধ্যা" to 19,
        "রাতে" to 21, "রাত" to 21
    )

    /** The daypart word present in the message, if any (ভোর included —
     *  it matters for clarification answers, though a lone ভোর is not a
     *  time token by the old rule). */
    private fun findDaypartWord(text: String): String? {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            lower.contains("ভোর") -> "ভোর"
            lower.contains("সকালে") || lower.contains("সকাল") -> "সকাল"
            lower.contains("দুপুরে") || lower.contains("দুপুর") -> "দুপুর"
            lower.contains("বিকালে") || lower.contains("বিকেলে") || lower.contains("বিকেল") ||
                lower.contains("বিকাল") -> "বিকেল"
            lower.contains("সন্ধ্যায়") || lower.contains("সন্ধ্যা") -> "সন্ধ্যা"
            lower.contains("রাতে") || lower.contains("রাত") -> "রাত"
            else -> null
        }
    }

    /**
     * ONE unified time-token scan, in priority order (mirrors the old
     * extractTimeToken):
     *  1. am/pm — explicit ("5 PM", "5:30pm").
     *  2. Bengali টা token, suffix য়/ই/তে REQUIRED — a bare "৩টা"
     *     count is NOT a time ("৩টা কাজ"). Minutes allowed ("5:30টায়").
     *  3. 24-hour "15:00" — explicit.
     *  4. Bengali word-hour টা, suffix required ("তিনটায়").
     *  5. Daypart word alone ("বিকেলে" -> 5 PM) — the token IS the
     *     daypart word; parseTimeIntoCalendar resolves its hour.
     *  6. Bare English hour — "at 5", or a trailing bare number in a
     *     SHORT message ("Tasnim 5"). The token is just the digits
     *     ("5"); isBareHourToken then asks AM/PM. Restricted to 1-12.
     * Returns null when the message carries no time token at all.
     */
    private fun extractTimeToken(text: String): String? {
        val normalized = normalizeDigits(text)
        val lower = normalized.lowercase(Locale.ROOT)
        val timeRegex =
            Regex("""\b(\d{1,2})(?::(\d{2}))?\s*(am|pm|a\.m\.|p\.m\.)\b""")
        timeRegex.find(lower)?.let { match ->
            val hour = match.groupValues[1]
            val minute = match.groupValues[2].ifEmpty { "00" }
            val ampm = match.groupValues[3].replace(".", "").uppercase()
            return "$hour:$minute $ampm"
        }
        val bengaliTimeRegex = Regex("""(\d{1,2})(?::(\d{2}))?\s*টা(য়|ই|তে)""")
        bengaliTimeRegex.find(normalized)?.let { match ->
            val hour = match.groupValues[1]
            val minute = match.groupValues[2]
            return if (minute.isNotEmpty()) "$hour:$minute টা" else "$hour টা"
        }
        val militaryRegex = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b""")
        militaryRegex.find(lower)?.let { match ->
            return "${match.groupValues[1]}:${match.groupValues[2]}"
        }
        val bengaliWordRegex = Regex("""(এক|দুই|তিন|চার|পাঁচ|ছয়|সাত|আট|নয়|দশ|এগারো|বারো)\s*টা(য়|ই|তে)""")
        bengaliWordRegex.find(text)?.let { match ->
            val hour = hourWordToNumber[match.groupValues[1]] ?: return@let null
            return "$hour টা"
        }
        findDaypartWord(text)?.let { daypart ->
            if (bengaliDaypartHour.containsKey(daypart)) return daypart
        }
        // 6. Bare English hour. "at 5" is unambiguously a time; a
        // trailing bare number in a short message ("Tasnim 5") is one
        // too — in a long message a trailing number is more likely a
        // quantity than an hour, so that form stays short-only.
        // 1-12 only: 13+ can never be a bare hour.
        Regex("""\bat\s+([1-9]|1[0-2])\b""").find(lower)?.let { match ->
            return match.groupValues[1]
        }
        val words = normalized.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size in 1..5) {
            Regex("""^([1-9]|1[0-2])$""").find(words.last())?.let { match ->
                return match.groupValues[1]
            }
        }
        return null
    }

    private fun parseTimeIntoCalendar(
        calendar: Calendar,
        timeToken: String,
        isBengali: Boolean,
        daypart: String? = null
    ) {
        // Daypart-only token: the token itself is the daypart word.
        val tokenDaypartHour = bengaliDaypartHour[normalizeDigits(timeToken).trim()]
        if (tokenDaypartHour != null) {
            calendar.set(Calendar.HOUR_OF_DAY, tokenDaypartHour)
            calendar.set(Calendar.MINUTE, 0)
            calendar.set(Calendar.SECOND, 0)
            calendar.set(Calendar.MILLISECOND, 0)
            return
        }
        val normalized = normalizeDigits(timeToken)
        val upper = normalized.uppercase()
        val hourMinuteRegex = Regex("""(\d{1,2}):(\d{2})\s*(AM|PM)?""")
        val hmMatch = hourMinuteRegex.find(upper)
        if (hmMatch != null) {
            var hour = hmMatch.groupValues[1].toIntOrNull() ?: 0
            val minute = hmMatch.groupValues[2].toIntOrNull() ?: 0
            val ampm = hmMatch.groupValues[3]
            if (ampm == "PM" && hour < 12) hour += 12
            if (ampm == "AM" && hour == 12) hour = 0
            calendar.set(Calendar.HOUR_OF_DAY, hour)
            calendar.set(Calendar.MINUTE, minute)
            calendar.set(Calendar.SECOND, 0)
            calendar.set(Calendar.MILLISECOND, 0)
            return
        }
        if (isBengali) {
            // Bengali টা token: a daypart word in the message moves the
            // hour to the right half of the day ("৫টায় বিকেলে" -> 5 PM).
            // am/pm wins over a daypart when both are present (handled
            // above); a 24h token never reaches this branch.
            val hour = Regex("""(\d{1,2})\s*টা""").find(normalized)?.groupValues?.get(1)?.toIntOrNull()
            if (hour != null) {
                val resolved = if (daypart != null) applyDaypartToHour(daypart, hour) else hour % 24
                calendar.set(Calendar.HOUR_OF_DAY, resolved)
                calendar.set(Calendar.MINUTE, 0)
                calendar.set(Calendar.SECOND, 0)
                calendar.set(Calendar.MILLISECOND, 0)
            }
            return
        }
        val hourOnlyRegex = Regex("""\b(\d{1,2})\s*(AM|PM)\b""")
        val hourMatch = hourOnlyRegex.find(upper)
        if (hourMatch != null) {
            var hour = hourMatch.groupValues[1].toIntOrNull() ?: 0
            val ampm = hourMatch.groupValues[2]
            if (ampm == "PM" && hour < 12) hour += 12
            if (ampm == "AM" && hour == 12) hour = 0
            calendar.set(Calendar.HOUR_OF_DAY, hour)
            calendar.set(Calendar.MINUTE, 0)
            calendar.set(Calendar.SECOND, 0)
            calendar.set(Calendar.MILLISECOND, 0)
        }
    }

    /** ONE title cleanup for task and meeting titles. Strips English and
     *  Bengali date words, dayparts, time tokens and AM/PM markers, so a
     *  date word never survives into a stored title. */
    private fun cleanTitle(text: String, kind: ParsedKind): String {
        var cleaned = normalizeDigits(text)
        // A3 — remove "day after tomorrow" BEFORE the token loop: the
        // loop strips "tomorrow" on its own and would leave "day
        // after" behind in the title ("call mom day after tomorrow"
        // -> "call mom day after"). The same phrase is stripped again
        // in stripDateWords below (harmless) and in the step-4 /
        // catch-all chains, which have the same single-word strip.
        cleaned = cleaned.replace(Regex("""(?i)\bday after tomorrow\b"""), " ")
        val tokensToRemove = listOf(
            "আগামীকাল", "আগামিকাল", "কালকে", "আজকে", "পরশু", "কাল", "আজ",
            "tomorrow", "today", "yesterday",
            "সকালে", "দুপুরে", "বিকালে", "বিকেলে", "সন্ধ্যায়", "রাতে",
            "সকাল", "দুপুর", "বিকেল", "সন্ধ্যা", "রাত", "ভোর",
            // A15 — bare "বিকাল" and the "বেলা" forms: the lookaround
            // below never matches "সকাল" inside "সকালবেলা", so the
            // full forms must be listed (longer forms first).
            "বিকাল", "সকালবেলা", "দুপুরবেলা", "বিকালবেলা", "বিকেলবেলা",
            "সন্ধ্যাবেলা", "রাতবেলা", "ভোরবেলা",
            "morning", "afternoon", "evening", "night"
        )
        for (token in tokensToRemove) {
            // No \b here: on the JVM (Robolectric) \b is ASCII-only, so
            // \bTOKEN\b never matches a Bengali word and the date word
            // survives into the title (S1-1 CI failure, 2026-11-16:
            // "Bengali date word is stripped from the title"). The
            // \p{L}/\p{M}/\p{N} lookarounds are the same "not next to
            // a letter or digit" boundary, Unicode-aware on BOTH Android
            // and JVM. \p{M} is REQUIRED, not optional: Bengali vowel
            // signs (ি, ী, ু, ে, ...) are Mn (marks), not L — without
            // it "কাল" matches inside "বিকাল" (বি = ব + ি) and the
            // title becomes "বি মাকে কল" (A15 CI round 2). Do NOT
            // re-add the (?U) flag — it was the suspect behind the
            // 2026-11-11 chat failure.
            cleaned = cleaned.replace(Regex("(?i)(?<![\\p{L}\\p{M}\\p{N}])${Regex.escape(token)}(?![\\p{L}\\p{M}\\p{N}])"), " ")
        }
        cleaned = cleaned.replace(Regex("""\b\d{1,2}(:\d{2})?\s*(am|pm|a\.m\.|p\.m\.)\b""", RegexOption.IGNORE_CASE), " ")
        // Bare English hour: "at 5" / "at 5:30" is a time token, never
        // part of the title. A bare "at" left behind by the am/pm strip
        // above ("call tasnim at 5pm" -> "call tasnim at") is stripped
        // too. A trailing bare number in a short title is the hour
        // ("Tasnim 5" -> "Tasnim") — same short-message bound as the
        // extractor, so quantities in longer titles survive.
        cleaned = cleaned.replace(Regex("""\bat\s+\d{1,2}(?::\d{2})?\b""", RegexOption.IGNORE_CASE), " ")
        cleaned = cleaned.replace(Regex("""\s+at\s*$""", RegexOption.IGNORE_CASE), " ")
        val titleWords = cleaned.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (titleWords.size in 1..5) {
            cleaned = cleaned.replace(Regex("""\s+\d{1,2}\s*$"""), " ")
        }
        cleaned = cleaned.replace(Regex("""\d{1,2}\s*টা(য়|ই|তে)"""), " ")
        cleaned = cleaned.replace(
            Regex("""(এক|দুই|তিন|চার|পাঁচ|ছয়|সাত|আট|নয়|দশ|এগারো|বারো)\s*টা(য়|ই|তে)"""), " "
        )
        cleaned = cleaned.replace(Regex("""\b\d{1,2}:\d{2}\b"""), " ")
        if (kind == ParsedKind.REMINDER) {
            cleaned = cleaned.replace("কথা", " ")
        }
        val stripWords = when (kind) {
            ParsedKind.SCHEDULE -> listOf(
                "শিডিউল করো", "schedule", "শিডিউল", "বুক করো", "বুক", "book",
                "এপয়েন্টমেন্ট", "অ্যাপয়েন্টমেন্ট", "appointment", "মিটিং", "meeting"
            )
            ParsedKind.TASK -> listOf(
                "টাস্ক", "task", "করতে হবে", "করতে", "করো", "করব", "করার",
                "বানাও", "অ্যাড করো", "add", "তৈরি করো", "সেট করো", "রাখো",
                // A14(a) — the reminder words, so a call-task title
                // never keeps them ("remind me to call mom" -> "call
                // mom"). Longer phrases first: the strip is a plain
                // substring replace, so "remind me" would otherwise
                // eat "remind me to" and leave "to" behind. Only the
                // call shortcut can deliver these words to a TASK
                // title (the reminder shortcut catches every other
                // "remind me" input first), so the blast radius is
                // that shortcut. Documented mangling: "remember" in
                // the middle of a title is stripped too ("Call mom to
                // remember the meeting" -> "Call mom to the meeting").
                "remind me to", "don't forget to", "remember to",
                "remind me", "don't forget", "remember", "রিমাইন্ডার",
                "মনে করিয়ে দিও", "মনে করিয়ে দিবে", "মনে করিয়ে দাও",
                "মনে করিয়ে"
            )
            ParsedKind.REMINDER -> listOf(
                "মনে করিয়ে দিও", "মনে করিয়ে দিবে", "মনে করিয়ে", "রিমাইন্ডার",
                "remind me to", "remind me", "reminder", "don't forget to",
                "don't forget", "remember to", "remember", "মনে করিয়ে দাও"
            )
            else -> emptyList()
        }
        for (word in stripWords) {
            cleaned = cleaned.replace(word, " ", ignoreCase = true)
        }
        cleaned = cleaned.replace("এর", " ")
        // A3 — strip weekday names and explicit dates so they never
        // leak into a task/event title ("Call mom on Friday" -> "Call
        // mom"; "Meeting 15 December" -> "Meeting"). Relative-day
        // words were already stripped above; this covers weekdays and
        // dates.
        return stripDateWords(cleaned.trim().replace(Regex("\\s+"), " "))
    }

    /**
     * A3 — strips weekday names and explicit dates from a title.
     * Order matters: the longest forms first, so "day after tomorrow"
     * is removed before "tomorrow" can match inside it. Unicode-aware
     * lookarounds throughout, NEVER \b (JVM \b is ASCII-only and
     * cannot bound Bengali words).
     */
    private fun stripDateWords(title: String): String {
        var out = title
        val enWeekdays = EN_WEEKDAY_TO_CALENDAR.keys.joinToString("|")
        val enMonths = EN_MONTH_TO_NUMBER.keys.joinToString("|")
        val bnWeekdays = BN_WEEKDAY_TO_CALENDAR.keys.joinToString("|")
        val bnMonths = BN_MONTH_TO_NUMBER.keys.joinToString("|")
        // Relative-day phrases (EN + BN) — already stripped by
        // cleanTitle's token list, but harmless to repeat here so this
        // helper is correct on its own. "day after tomorrow" first.
        out = out.replace(Regex("""(?i)\bday after tomorrow\b"""), "")
        out = out.replace(Regex("""(?i)\b(?:tomorrow|today)\b"""), "")
        out = out.replace(Regex("""(?<![\p{L}\p{N}])(?:পরশু|আগামীকাল|আগামিকাল|আজকে|আজ)(?![\p{L}\p{N}])"""), "")
        // "on Friday" / "this Friday" / "next Friday" — the prefix goes
        // with the name, or "on" is left dangling in the title.
        out = out.replace(Regex("""(?i)\b(?:on|this|next)\s+($enWeekdays)\b"""), "")
        out = out.replace(Regex("""(?i)\b($enWeekdays)\b"""), "")
        out = out.replace(Regex("""(?<![\p{L}\p{N}])(?:এই|পরের|আগামী)?\s*(?:$bnWeekdays)(?:ের|ে)?(?![\p{L}\p{N}])"""), "")
        // Explicit dates — EN ("15 December", "December 15"), numeric
        // ("15/12" — the same fraction guard as the resolver), BN
        // ("১৫ ডিসেম্বর", "ডিসেম্বর ১৫").
        out = out.replace(Regex("""(?i)\b\d{1,2}\s+(?:$enMonths)\b"""), "")
        out = out.replace(Regex("""(?i)\b(?:$enMonths)\s+\d{1,2}\b"""), "")
        out = out.replace(Regex("""(?<![\p{L}\p{N}])\d{1,2}/\d{1,2}(?![\p{L}\p{N}])(?!\s*(?:kg|gm?|grams?|cups?|litres?|liters?|ml|pcs|pieces?|dozen|packets?)\b)"""), "")
        out = out.replace(Regex("""(?<![\p{L}\p{N}])\d{1,2}\s*(?:$bnMonths)(?![\p{L}\p{N}])"""), "")
        out = out.replace(Regex("""(?<![\p{L}\p{N}])(?:$bnMonths)\s*\d{1,2}(?![\p{L}\p{N}])"""), "")
        // A trailing "on" left behind by a stripped weekday/date
        // ("Meeting on" -> "Meeting").
        out = out.replace(Regex("""(?i)\s+on\s*$"""), "")
        return out.replace(Regex("""\s+"""), " ").trim()
    }

    /**
     * A2 — the title of a 30-minute reminder, or null when the message
     * has no title part ("remind me in 30 minutes" alone — the caller
     * then keeps the existing "Follow-up reminder" title). The
     * duration phrase is removed and the rest goes through
     * [cleanTitle], so the reminder verbs ("remind me to", "মনে
     * করিয়ে দিও") are stripped by the REMINDER strip list and a
     * Bengali title written BEFORE the duration ("মাকে ফোন করতে ৩০
     * মিনিট পরে মনে করিয়ে দিও") is kept just as well as one written
     * after it. Called ONLY from branch (1)-5 — never from
     * [cleanTitle] itself (that would recurse).
     */
    private fun extractThirtyMinuteReminderTitle(cleaned: String): String? {
        // The duration phrase is replaced with a space, so the rest is
        // whitespace-collapsed FIRST — otherwise "remind me   to call
        // mom" (three spaces where the phrase was) never matches the
        // REMINDER strip "remind me to" and the title comes out as
        // "to call mom".
        val enAnchor = Regex("""(?i)\bin\s+30\s*(?:minutes?|mins?)\b""").find(cleaned)
        if (enAnchor != null) {
            val rest = cleaned.replace(enAnchor.value, " ").replace(Regex("""\s+"""), " ").trim()
            return cleanTitle(rest, ParsedKind.REMINDER).takeIf { it.isNotEmpty() }
        }
        val bnAnchor = Regex("""(?<![\p{L}\p{N}])(?:৩০|30)\s*মিনিট\s*পর(?:ে)?(?![\p{L}\p{N}])""").find(cleaned)
        if (bnAnchor != null) {
            val rest = cleaned.replace(bnAnchor.value, " ").replace(Regex("""\s+"""), " ").trim()
            return cleanTitle(rest, ParsedKind.REMINDER).takeIf { it.isNotEmpty() }
        }
        return null
    }

    /** A2 — remind verbs that must accompany a "30 minutes" phrase
     *  for branch (1)-5 to fire. */
    private val REMIND_VERB_PHRASES_EN = listOf("remind", "remember", "don't forget", "reminder")

    private fun extractRelativeDayInfo(text: String): Int? {
        val lower = text.lowercase(Locale.ROOT)
        return when {
            // A3 — "day after tomorrow" BEFORE "tomorrow": the phrase
            // contains "tomorrow" as a substring, so checking "tomorrow"
            // first made the +2 branch unreachable (it always returned +1).
            lower.contains("পরশু") || lower.contains("day after tomorrow") -> 2
            lower.contains("আগামীকাল") || lower.contains("আগামিকাল") ||
                lower.contains("কালকে") || lower.contains("tomorrow") ||
                // Standalone কাল / কালকে only — a bare contains("কাল") also
                // matches সকাল (morning) and বিকাল (afternoon).
                Regex("(^|\\s)কাল(কে)?(\\s|$|[,.!?])").containsMatchIn(text) -> 1
            lower.contains("আজকে") || lower.contains("আজ") ||
                lower.contains("today") -> 0
            else -> null
        }
    }

    /** Weekday names (English + Bengali) with their [Calendar] day.
     *  The single source of truth — [mentionsWeekday] and the A3
     *  resolver below both read these, so a name can never drift
     *  between the query path and the creation path. */
    private val EN_WEEKDAY_TO_CALENDAR = mapOf(
        "monday" to Calendar.MONDAY, "tuesday" to Calendar.TUESDAY,
        "wednesday" to Calendar.WEDNESDAY, "thursday" to Calendar.THURSDAY,
        "friday" to Calendar.FRIDAY, "saturday" to Calendar.SATURDAY,
        "sunday" to Calendar.SUNDAY
    )
    private val BN_WEEKDAY_TO_CALENDAR = mapOf(
        "সোমবার" to Calendar.MONDAY, "মঙ্গলবার" to Calendar.TUESDAY,
        "বুধবার" to Calendar.WEDNESDAY, "বৃহস্পতিবার" to Calendar.THURSDAY,
        "শুক্রবার" to Calendar.FRIDAY, "শনিবার" to Calendar.SATURDAY,
        "রবিবার" to Calendar.SUNDAY
    )

    /** Month names (English + Bengali) with their 0-based [Calendar]
     *  month. Single source of truth for the A3 explicit-date resolver
     *  and the title stripping in [stripDateWords]. */
    private val EN_MONTH_TO_NUMBER = mapOf(
        "january" to 0, "february" to 1, "march" to 2, "april" to 3,
        "may" to 4, "june" to 5, "july" to 6, "august" to 7,
        "september" to 8, "october" to 9, "november" to 10, "december" to 11
    )
    private val BN_MONTH_TO_NUMBER = mapOf(
        "জানুয়ারি" to 0, "ফেব্রুয়ারি" to 1, "মার্চ" to 2, "এপ্রিল" to 3,
        "মে" to 4, "জুন" to 5, "জুলাই" to 6, "আগস্ট" to 7,
        "সেপ্টেম্বর" to 8, "অক্টোবর" to 9, "নভেম্বর" to 10, "ডিসেম্বর" to 11
    )

    /**
     * A3 — ONE day resolver for every creation call site (parseIntent,
     * step 4, catch-all). Order: (a) relative day, (b) weekday,
     * (c) explicit date. Returns null when nothing matches — the
     * caller then uses dayOffset 0 (today), as before. The QUERY
     * branches deliberately do NOT use this: a weekday query still
     * goes to Gemini (see [mentionsWeekday]).
     */
    private fun resolveDayOffset(text: String, now: Calendar): Int? {
        extractRelativeDayInfo(text)?.let { return it }
        resolveWeekdayOffset(text, now)?.let { return it }
        resolveExplicitDateOffset(text, now)?.let { return it }
        return null
    }

    /**
     * A3 (b) — weekday to day offset: the NEXT such weekday, EXCEPT
     * when today IS that weekday, when it is today (dayOffset 0 — the
     * past-roll in resolveCreationTime is the backstop for a past
     * time). "next Friday" / "পরের শুক্রবার" is the Friday of NEXT
     * week — never today, even when today is Friday. ("আগামী
     * শুক্রবার" is NOT that: আগামী means "upcoming", i.e. the
     * nearest such weekday — the same rule as a bare weekday name.)
     */
    private fun resolveWeekdayOffset(text: String, now: Calendar): Int? {
        val lower = text.lowercase(Locale.ROOT)
        val todayDow = now.get(Calendar.DAY_OF_WEEK)
        // "next Friday" / "পরের শুক্রবার" mean the Friday of NEXT week.
        // "আগামী শুক্রবার" is NOT in this list: আগামী means "upcoming",
        // i.e. the nearest such weekday — the same rule as a bare
        // weekday name. (The brief only pins the bare-weekday rule;
        // this is the natural reading of the explicit "next" forms.)
        val isNext = Regex("""\bnext\s+(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday)\b""")
            .containsMatchIn(lower) ||
            Regex("""(?<![\p{L}\p{N}])পরের\s+(?:সোমবার|মঙ্গলবার|বুধবার|বৃহস্পতিবার|শুক্রবার|শনিবার|রবিবার)""")
                .containsMatchIn(text)
        val targetDow: Int? = EN_WEEKDAY_TO_CALENDAR.entries.firstOrNull { (name, _) ->
            Regex("""\b${Regex.escape(name)}\b""").containsMatchIn(lower)
        }?.value ?: BN_WEEKDAY_TO_CALENDAR.entries.firstOrNull { (name, _) ->
            // Bengali weekdays carry their ে/ের suffix in the message
            // ("শুক্রবারে মিটিং") — the optional suffix must be
            // consumed, or the lookahead after the bare name fails.
            Regex("""(?<![\p{L}\p{N}])${Regex.escape(name)}(?:ের|ে)?(?![\p{L}\p{N}])""")
                .containsMatchIn(text)
        }?.value
        if (targetDow == null) return null
        val offset = (targetDow - todayDow + 7) % 7
        // Explicit "next" = the same weekday one week later, whatever
        // today is; a bare weekday is the nearest one (today if today
        // is that weekday).
        return if (isNext) offset + 7 else offset
    }

    /**
     * A3 (c) — explicit date to day offset: "15 December" /
     * "December 15" / "15/12" (day-first, Bangladeshi convention) /
     * "১৫ ডিসেম্বর" / "ডিসেম্বর ১৫". Year is the current year; a date
     * that has passed this year rolls to next year. Returns null when
     * nothing matches or the date is impossible (31 February). A
     * "15/12" followed by a quantity unit ("1/2 kg") is a fraction,
     * not a date — the unit guard below keeps it out.
     */
    private fun resolveExplicitDateOffset(text: String, now: Calendar): Int? {
        val normalized = normalizeDigits(text)
        val lower = normalized.lowercase(Locale.ROOT)
        val enMonths = EN_MONTH_TO_NUMBER.keys.joinToString("|")
        val dayMonth: Pair<Int, Int>? = run {
            Regex("""\b(\d{1,2})\s+($enMonths)\b""").find(lower)?.let {
                val day = it.groupValues[1].toIntOrNull() ?: return@run null
                val month = EN_MONTH_TO_NUMBER[it.groupValues[2]] ?: return@run null
                return@run day to month
            }
            Regex("""\b($enMonths)\s+(\d{1,2})\b""").find(lower)?.let {
                val month = EN_MONTH_TO_NUMBER[it.groupValues[1]] ?: return@run null
                val day = it.groupValues[2].toIntOrNull() ?: return@run null
                return@run day to month
            }
            Regex("""(?<![\p{L}\p{N}])(\d{1,2})/(\d{1,2})(?![\p{L}\p{N}])(?!\s*(?:kg|gm?|grams?|cups?|litres?|liters?|ml|pcs|pieces?|dozen|packets?)\b)""")
                .find(normalized)?.let {
                    val day = it.groupValues[1].toIntOrNull() ?: return@run null
                    val month = it.groupValues[2].toIntOrNull() ?: return@run null
                    if (month !in 1..12) return@run null
                    return@run day to (month - 1)
                }
            BN_MONTH_TO_NUMBER.entries.firstNotNullOfOrNull { (name, month) ->
                Regex("""(?<![\p{L}\p{N}])(\d{1,2})\s*${Regex.escape(name)}(?![\p{L}\p{N}])""")
                    .find(normalized)?.let { it.groupValues[1].toIntOrNull()?.to(month) }
                    ?: Regex("""(?<![\p{L}\p{N}])${Regex.escape(name)}\s*(\d{1,2})(?![\p{L}\p{N}])""")
                        .find(normalized)?.let { it.groupValues[1].toIntOrNull()?.to(month) }
            }
        }
        if (dayMonth == null) return null
        val (day, month0) = dayMonth
        if (day !in 1..31) return null
        val today = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        fun offsetFor(year: Int): Int? {
            val target = (today.clone() as Calendar).apply {
                isLenient = false
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, month0)
                set(Calendar.DAY_OF_MONTH, day)
            }
            return try {
                // Forces validation: an impossible date (31 February)
                // throws under isLenient = false.
                target.timeInMillis
                // Step calendar days instead of dividing by 86_400_000:
                // a DST transition makes a day 23/25 hours, and the
                // division truncates a 10-day span across a
                // spring-forward to 9.
                var offset = 0
                val cursor = today.clone() as Calendar
                while (cursor.before(target) && offset < 400) {
                    cursor.add(Calendar.DAY_OF_YEAR, 1); offset++
                }
                while (cursor.after(target) && offset > -400) {
                    cursor.add(Calendar.DAY_OF_YEAR, -1); offset--
                }
                offset
            } catch (_: Exception) {
                null
            }
        }
        val thisYear = offsetFor(today.get(Calendar.YEAR)) ?: return null
        if (thisYear >= 0) return thisYear
        // This year's date has passed — next year. (A 29 February that
        // does not exist next year stays invalid and returns null.)
        return offsetFor(today.get(Calendar.YEAR) + 1)
    }

    private fun formatBengaliHourWord(hour24: Int): String {
        val hour12 = when (hour24 % 12) {
            0 -> 12
            else -> hour24 % 12
        }
        val hourWord = when (hour12) {
            1 -> "১টা"; 2 -> "২টা"; 3 -> "৩টা"; 4 -> "৪টা"; 5 -> "৫টা"; 6 -> "৬টা"
            7 -> "৭টা"; 8 -> "৮টা"; 9 -> "৯টা"; 10 -> "১০টা"; 11 -> "১১টা"
            else -> "১২টা"
        }
        return hourWord
    }

    private fun getDaypartLabel(hour24: Int): String = when (hour24) {
        in 0..4 -> "ভোর"
        in 5..11 -> "সকাল"
        12 -> "দুপুর"
        in 13..16 -> "বিকেল"
        in 17..18 -> "সন্ধ্যা"
        else -> "রাত"
    }

    private fun hourOfDay(text: String): Int? {
        val normalized = normalizeDigits(text)
        val upper = normalized.uppercase()
        val hourMinuteRegex = Regex("""(\d{1,2}):(\d{2})\s*(AM|PM)?""")
        val hmMatch = hourMinuteRegex.find(upper)
        if (hmMatch != null) {
            var hour = hmMatch.groupValues[1].toIntOrNull() ?: 0
            val ampm = hmMatch.groupValues[3]
            if (ampm == "PM" && hour < 12) hour += 12
            if (ampm == "AM" && hour == 12) hour = 0
            return hour
        }
        val bengaliRegex = Regex("""(\d{1,2})\s*টা""")
        val bengaliMatch = bengaliRegex.find(normalized)
        if (bengaliMatch != null) return bengaliMatch.groupValues[1].toIntOrNull()
        val wordRegex =
            Regex("""(এক|দুই|তিন|চার|পাঁচ|ছয়|সাত|আট|নয়|দশ|এগারো|বারো)\s*টা""")
        val wordMatch = wordRegex.find(text)
        if (wordMatch != null) return hourWordToNumber[wordMatch.groupValues[1]]
        val hourOnlyRegex = Regex("""\b(\d{1,2})\s*(AM|PM)\b""")
        val hourMatch = hourOnlyRegex.find(upper)
        if (hourMatch != null) {
            var hour = hourMatch.groupValues[1].toIntOrNull() ?: 0
            val ampm = hourMatch.groupValues[2]
            if (ampm == "PM" && hour < 12) hour += 12
            if (ampm == "AM" && hour == 12) hour = 0
            return hour
        }
        // A bare-hour token is just digits ("5") — the hour itself.
        // Needed so the clarification chips show the right hour.
        val bareHour = Regex("""^(\d{1,2})$""")
            .find(normalized.trim())?.groupValues?.get(1)?.toIntOrNull()
        if (bareHour != null) return bareHour
        return null
    }

    /** "আজ"/"আগামীকাল"/"পরশু"/weekday label for the EVENT date. */
    private fun dayLabel(eventCal: Calendar, now: Calendar): String {
        val eventDay = (eventCal.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val today = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val diffDays = ((eventDay.timeInMillis - today.timeInMillis) / 86_400_000L).toInt()
        return when (diffDays) {
            0 -> "আজ"
            1 -> "আগামীকাল"
            2 -> "পরশু"
            else -> SimpleDateFormat("EEEE, d MMMM", Locale("bn")).format(eventCal.time)
        }
    }

    /** "today"/"tomorrow"/"day after tomorrow"/weekday label for the
     *  EVENT date — the English mirror of dayLabel. English replies
     *  must never interpolate the Bengali dayLabel: sharing one
     *  Bengali label across both languages was the "আজ ৯টা" leak in
     *  the clarification question ("You said আজ ৯টা — AM or PM?"). */
    private fun dayLabelEn(eventCal: Calendar, now: Calendar): String {
        val eventDay = (eventCal.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val today = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val diffDays = ((eventDay.timeInMillis - today.timeInMillis) / 86_400_000L).toInt()
        return when (diffDays) {
            0 -> "today"
            1 -> "tomorrow"
            2 -> "day after tomorrow"
            else -> SimpleDateFormat("EEEE, d MMMM", Locale.ENGLISH).format(eventCal.time)
        }
    }

    /** "আগামীকাল বিকেল ৩টা" — event day + daypart + hour, from the EVENT
     *  calendar. One place, used by every creation reply. */
    private fun formatDayTimeLabel(eventCal: Calendar, now: Calendar): String {
        val day = dayLabel(eventCal, now)
        val hour24 = eventCal.get(Calendar.HOUR_OF_DAY)
        val minute = eventCal.get(Calendar.MINUTE)
        val daypart = getDaypartLabel(hour24)
        val hourWord = formatBengaliHourWord(hour24)
        return if (minute == 0) "$day $daypart $hourWord" else "$day $daypart $hourWord ${minute} মিনিট"
    }

    /** "tomorrow at 3:00 PM" — event day + time, English. */
    private fun formatDayTimeLabelEn(eventCal: Calendar, now: Calendar): String {
        val eventDay = (eventCal.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val today = (now.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val diffDays = ((eventDay.timeInMillis - today.timeInMillis) / 86_400_000L).toInt()
        val day = when (diffDays) {
            0 -> "today"
            1 -> "tomorrow"
            2 -> "day after tomorrow"
            else -> SimpleDateFormat("EEEE, d MMMM", Locale.ENGLISH).format(eventCal.time)
        }
        return "$day at ${formatTime(eventCal.timeInMillis)}"
    }

    // ==================== ONE reply builder ====================
    // Event time FIRST, reminder labeled separately. No branch writes its
    // own reply text. Bengali input -> Bengali reply, English -> English.

    private fun buildCreationReply(
        title: String,
        eventCal: Calendar,
        reminderCal: Calendar?,
        reminderAtDue: Boolean,
        kind: ParsedKind,
        now: Calendar,
        isBengali: Boolean,
        conflictingTitle: String? = null
    ): String {
        return when (kind) {
            ParsedKind.SCHEDULE -> buildScheduleReply(title, eventCal, now, isBengali, conflictingTitle)
            ParsedKind.REMINDER -> {
                if (isBengali) {
                    val eventLabel = formatDayTimeLabel(eventCal, now)
                    "ঠিক আছে, $eventLabel \"$title\"-এর কথা মনে করিয়ে দেব।"
                } else {
                    val eventLabel = formatDayTimeLabelEn(eventCal, now)
                    "Done! I'll remind you about \"$title\" $eventLabel. 🔔"
                }
            }
            ParsedKind.TASK -> {
                if (reminderAtDue) {
                    if (isBengali) {
                        val eventLabel = formatDayTimeLabel(eventCal, now)
                        "ঠিক আছে, $eventLabel \"$title\"-এর কথা মনে করিয়ে দেব।"
                    } else {
                        val eventLabel = formatDayTimeLabelEn(eventCal, now)
                        "Done! I'll remind you about \"$title\" $eventLabel. 🔔"
                    }
                } else if (reminderCal != null) {
                    if (isBengali) {
                        val eventLabel = formatDayTimeLabel(eventCal, now)
                        val reminderLabel = formatDayTimeLabel(reminderCal, now)
                        "ঠিক আছে, \"$title\" টাস্ক তৈরি করেছি। $eventLabel নির্ধারিত আছে, আর $reminderLabel মনে করিয়ে দেব।"
                    } else {
                        val eventLabel = formatDayTimeLabelEn(eventCal, now)
                        val reminderLabel = formatDayTimeLabelEn(reminderCal, now)
                        "Done! Created task \"$title\" for $eventLabel. I'll remind you at $reminderLabel. 🔔"
                    }
                } else {
                    if (isBengali) {
                        val eventLabel = formatDayTimeLabel(eventCal, now)
                        "ঠিক আছে, \"$title\" টাস্ক তৈরি করেছি। $eventLabel নির্ধারিত আছে।"
                    } else {
                        val eventLabel = formatDayTimeLabelEn(eventCal, now)
                        "Done! Created task \"$title\" for $eventLabel. 🔔"
                    }
                }
            }
            else -> {
                if (isBengali) {
                    val eventLabel = formatDayTimeLabel(eventCal, now)
                    "ঠিক আছে, \"$title\" তৈরি করেছি। $eventLabel নির্ধারিত আছে।"
                } else {
                    val eventLabel = formatDayTimeLabelEn(eventCal, now)
                    "Done! Created \"$title\" for $eventLabel. 🔔"
                }
            }
        }
    }

    /** Schedule reply: event time first, with the pre-creation conflict
     *  note. The conflict is computed BEFORE the event is created, so
     *  the new event can never report a conflict with itself. */
    private fun buildScheduleReply(
        title: String,
        eventCal: Calendar,
        now: Calendar,
        isBengali: Boolean,
        conflictingTitle: String?
    ): String {
        return if (isBengali) {
            val eventLabel = formatDayTimeLabel(eventCal, now)
            val base = "ঠিক আছে, $eventLabel \"$title\" মিটিং শিডিউল করেছি।"
            if (conflictingTitle != null) {
                "$base সতর্কতা: ওই সময়ে \"$conflictingTitle\" আছে — সময় মিলিয়ে নিও।"
            } else {
                base
            }
        } else {
            val eventLabel = formatDayTimeLabelEn(eventCal, now)
            val base = "Done! Scheduled \"$title\" for $eventLabel on your calendar. 📅"
            if (conflictingTitle != null) {
                "$base ⚠ Heads up: this overlaps with '$conflictingTitle'."
            } else {
                base
            }
        }
    }

    // ==================== parseIntent: ONE entry point ====================
    // Every creation/message routes through here. Order inside:
    //   guards (small talk / questions) -> call-task shortcut ->
    //   explicit schedule words -> explicit reminder words ->
    //   bank matcher -> null (UNKNOWN).

    private val smallTalkPhrases = listOf(
        "hi", "hello", "hey", "good morning", "good afternoon", "good evening",
        "good night", "thanks", "thank you", "bye", "goodbye", "ok", "okay",
        "হাই", "হ্যালো", "ধন্যবাদ", "শুভ সকাল", "শুভ বিকাল", "শুভ সন্ধ্যা",
        "শুভ রাত্রি", "আসসালামু আলাইকুম", "সালাম"
    )

    // A9(b) — the local small-talk replies (the WHOLE list, not just
    // greetings: "thanks"/"bye"/"ok" also wasted a Gemini turn
    // before). Language follows the prefilter's bn flag, like the
    // other local replies. The EN greeting/thanks lines are the old
    // getLocalFallback lines; the BN lines are new.
    private fun smallTalkReply(talkText: String, isBengali: Boolean): String {
        return when (talkText) {
            "thanks", "thank you", "ধন্যবাদ" -> if (isBengali) {
                "স্বাগতম! এভাবেই চালিয়ে যাও।"
            } else {
                "You're welcome! Keep that daily rhythm going."
            }
            "bye", "goodbye" -> if (isBengali) {
                "বিদায়! আবার দেখা হবে।"
            } else {
                "Goodbye! See you soon — your tasks will be right here."
            }
            "ok", "okay" -> if (isBengali) "ঠিক আছে!" else "Got it!"
            else -> if (isBengali) "হাই! আজ কী করতে চাও?" else "Hey there! Ready to get things done today?"
        }
    }

    // A8 — question words match by WORD, not by prefix: bare
    // startsWith("কি") hijacked "কিনতে" and startsWith("who")
    // hijacked "wholesale", so task-like inputs became questions
    // (UNKNOWN -> Unhandled -> a wasted Gemini turn). The suffixed
    // real question words ("কোনটা", "কিভাবে", "whom") are explicit
    // entries because the word-boundary rule would miss them.
    // "do/does/did" appear ONLY in pronoun forms ("do you ",
    // "does it ", "did we ") — a bare "do " hijacked the imperative
    // "do my homework". Trailing spaces are trimmed: the helper
    // does the boundary, and a trailing space would break it
    // ("is " + "it" -> the next char 'i' is a letter).
    private val questionStartWords = listOf(
        "what", "when", "where", "why", "how", "who", "which", "whose",
        "whom",
        "is", "are", "was", "were", "can", "could", "should", "would",
        "do you", "do i", "do we", "do they", "do he", "do she", "do it",
        "does it", "does he", "does she", "does that",
        "did you", "did i", "did we", "did they", "did he", "did she", "did it",
        "tell me", "explain", "describe",
        "কী", "কি", "কখন", "কোথায়", "কেন", "কেনো", "কেমন", "কে", "কোন",
        "কোনটা", "কোনটি", "কিভাবে", "কীভাবে"
    )

    // A11 — whole-word contains: [word] must not sit inside a
    // longer word ("high" in "highway", "work" in "workout",
    // "book" in "facebook"). Same \p{L}\p{M}\p{N} lookaround
    // idiom as cleanTitle — never \b (JVM \b is ASCII-only).
    private fun containsWordBoundary(text: String, word: String): Boolean =
        Regex("(?<![\\p{L}\\p{M}\\p{N}])${Regex.escape(word)}(?![\\p{L}\\p{M}\\p{N}])")
            .containsMatchIn(text)
    // A8 — true when [text] starts with [word] as a whole word:
    // either [text] IS [word], or the next char is not part of a
    // word. The boundary is \p{L}\p{M}\p{N}: \p{M} is REQUIRED —
    // Bengali vowel signs (ো = Mc) are marks, not letters, so
    // isLetterOrDigit() misses them and "কখনো" would wrongly match
    // "কখন" (the PR #215 \p{M} lesson, same as cleanTitle's
    // lookaround). Never \b here — JVM \b is ASCII-only.
    private fun startsWithWord(text: String, word: String): Boolean {
        if (!text.startsWith(word)) return false
        if (text.length == word.length) return true
        val next = text[word.length]
        return !(next.isLetterOrDigit() ||
            next.category == CharCategory.NON_SPACING_MARK ||
            next.category == CharCategory.ENCLOSING_MARK ||
            next.category == CharCategory.COMBINING_SPACING_MARK)
    }

    private val explicitReminderPhrases = listOf(
        "মনে করিয়ে দিও", "মনে করিয়ে দিবে", "মনে করিয়ে দাও", "মনে করিয়ে",
        "remind me to", "remind me", "don't forget to", "dont forget to",
        "remember to", "remember",
        // Device feedback 2026-11-21 — "set/create/add a reminder"
        // is the same explicit family: without these the bare
        // TASK_CREATE bank entries ("buy milk" etc.) outscore the
        // REMINDER docs for "set a reminder to buy milk", and a
        // time-less reminder would draft instead of asking (F1).
        "set a reminder", "create a reminder", "add a reminder"
    )

    private fun parseIntent(rawInput: String): ParsedIntent {
        val cleaned = rawInput.trim()
        val lower = cleaned.lowercase(Locale.ROOT)
        val bn = isBengali(cleaned)
        val now = Calendar.getInstance()

        // Sprint 3-7 — Sprint 3 commands FIRST, before every shortcut
        // and guard below. The typed path never reaches here for these
        // (ChatViewModel detects them before the prefilter), but a
        // brain-dump piece does — and without this check a command
        // piece would be hijacked: "দিনটা শিডিউল করো" contains the
        // schedule-word shortcut ("শিডিউল করো") and "কোনটা আগে করবো"
        // starts with the question word "কোন" (Guard 2). The parsers
        // are the authority on what counts as a command; the bank
        // match below is only the second net for phrasings they miss.
        // The title is the raw prompt — the ViewModel re-parses it
        // (SplitCommandParser extracts the target title there).
        SplitCommandParser.parse(cleaned)?.let {
            return ParsedIntent(
                kind = ParsedKind.SPLIT, title = cleaned,
                dayCal = null, timeToken = null, isBareHour = false,
                confidence = 1.0, isBengali = bn, priority = Priority.MEDIUM,
                category = null, reminderAtDue = false,
                scheduleLocation = null, scheduleType = "MEETING"
            )
        }
        when (DayPlanCommandParser.parse(cleaned)) {
            DayPlanCommand.AUTO_SCHEDULE -> return ParsedIntent(
                kind = ParsedKind.PLAN_DAY, title = cleaned,
                dayCal = null, timeToken = null, isBareHour = false,
                confidence = 1.0, isBengali = bn, priority = Priority.MEDIUM,
                category = null, reminderAtDue = false,
                scheduleLocation = null, scheduleType = "MEETING"
            )
            DayPlanCommand.PRIORITY -> return ParsedIntent(
                kind = ParsedKind.PRIORITY_SORT, title = cleaned,
                dayCal = null, timeToken = null, isBareHour = false,
                confidence = 1.0, isBengali = bn, priority = Priority.MEDIUM,
                category = null, reminderAtDue = false,
                scheduleLocation = null, scheduleType = "MEETING"
            )
            null -> Unit
        }

        // Day resolution — shared by every kind.
        // A3 — the ONE resolver: relative day, weekday, explicit date.
        val dayOffset = resolveDayOffset(cleaned, now) ?: 0
        val dayCal = (now.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, dayOffset) }

        // --- Guard 1: small talk is never a creation. ---
        // A9(b) — exact match ONLY, after trimming trailing
        // punctuation ("hi!", "hi,", "হাই!"). A greeting PREFIX
        // ("hi, add a task...", "okay, add a task...") must NOT
        // match — it would swallow a real command. Those stay
        // Unhandled and reach the LLM (or the "add task" shortcut).
        val normalizedForTalk = lower.trim()
        val talkText = normalizedForTalk.trimEnd('.', '!', '?', ',', '।').trim()
        if (smallTalkPhrases.any { talkText == it }) {
            return ParsedIntent(ParsedKind.SMALL_TALK, talkText, null, null, false, 0.0, bn, Priority.MEDIUM, null, false, null, "meeting")
        }
        // --- Guard 2: questions are never creations. ---
        // A8 — word-boundary start, not bare startsWith: "কিনতে"
        // is not a "কি" question and "wholesale" is not a "who"
        // question.
        if (cleaned.contains("?") || cleaned.contains("؟") ||
            questionStartWords.any { startsWithWord(lower, it) }) {
            return ParsedIntent(ParsedKind.UNKNOWN, "", null, null, false, 0.0, bn, Priority.MEDIUM, null, false, null, "meeting")
        }

        val timeToken = extractTimeToken(cleaned)
        // A11 — priority/category match by WORD, not substring:
        // "highway" was HIGH, "workout" was WORK, "facebook" was
        // STUDY. "urgently"/"জরুরিভাবে" are added because the
        // boundary rule would otherwise miss them ("urgent" no
        // longer matches inside "urgently"); "homework"/"classroom"
        // are STUDY for the same reason ("work"/"class" no longer
        // match inside them).
        val priority = if (containsWordBoundary(lower, "urgent") || containsWordBoundary(lower, "urgently") ||
            containsWordBoundary(lower, "important") || containsWordBoundary(lower, "high") ||
            containsWordBoundary(cleaned, "জরুরি") || containsWordBoundary(cleaned, "জরুরিভাবে")) Priority.HIGH else Priority.MEDIUM
        val category = when {
            containsWordBoundary(lower, "work") || containsWordBoundary(lower, "launch") ||
                containsWordBoundary(lower, "project") || containsWordBoundary(lower, "client") -> TaskCategory.WORK
            containsWordBoundary(lower, "study") || containsWordBoundary(lower, "class") ||
                containsWordBoundary(lower, "book") || containsWordBoundary(lower, "homework") ||
                containsWordBoundary(lower, "classroom") -> TaskCategory.STUDY
            else -> TaskCategory.PERSONAL
        }

        // --- Shortcut: call task ("কল" / "call" + করতে/করব/করার/করো/করুন/time/callee). ---
        // A call to a person is a TASK, not a calendar event — the bank is
        // skewed toward call-BOOKING (SCHEDULE_CREATE) for "কল করো"
        // phrasings, so the matcher must not see these. Same rule in
        // English: "call" is the verb, so the guard is a word after it
        // (the callee) or a time token. "call off" is excluded — that
        // verb means cancel, not phone someone. The Bengali side has the
        // same callee guard ("কল" + a following word, e.g. "কল তাসনিম"),
        // so a bare "কল <name>" with no verb form and no time is still a
        // task. "কল" alone (no following word) does not fire it.
        val isCallTask = (cleaned.contains("কল") && (
            cleaned.contains("করতে") || cleaned.contains("করব") ||
                cleaned.contains("করার") || cleaned.contains("করো") ||
                cleaned.contains("করুন") || timeToken != null ||
                Regex("""(^|\s)কল\s+\S+""").containsMatchIn(cleaned)
            )) || (
            Regex("""\bcall\b""").containsMatchIn(lower) &&
                !lower.contains("call off") &&
                (timeToken != null || Regex("""\bcall\b\s+\S+""").containsMatchIn(lower))
            )
        if (isCallTask) {
            val title = cleanTitle(cleaned, ParsedKind.TASK)
            return ParsedIntent(
                kind = ParsedKind.TASK, title = title.ifBlank { "কল করো" },
                dayCal = dayCal, timeToken = timeToken,
                isBareHour = isBareHourToken(timeToken, cleaned),
                confidence = 1.0, isBengali = bn, priority = Priority.HIGH,
                category = TaskCategory.WORK, reminderAtDue = true,
                scheduleLocation = null, scheduleType = "MEETING"
            )
        }

        // --- Shortcut: explicit schedule words. ---
        // "এপয়েন্টমেন্ট শিডিউল করো" must never become a task (defect 1).
        val hasScheduleWord = cleaned.contains("এপয়েন্টমেন্ট") ||
            cleaned.contains("অ্যাপয়েন্টমেন্ট") ||
            lower.contains("appointment") ||
            cleaned.contains("শিডিউল করো") ||
            lower.contains("schedule")
        if (hasScheduleWord) {
            val title = cleanTitle(cleaned, ParsedKind.SCHEDULE)
            return ParsedIntent(
                kind = ParsedKind.SCHEDULE, title = title.ifBlank { "মিটিং" },
                dayCal = dayCal, timeToken = timeToken,
                isBareHour = isBareHourToken(timeToken, cleaned),
                confidence = 1.0, isBengali = bn, priority = priority,
                category = category, reminderAtDue = false,
                scheduleLocation = "Google Meet", scheduleType = "MEETING"
            )
        }

        // --- Shortcut: explicit reminder words. ---
        // "মনে করিয়ে দিও" is unambiguous — the matcher confuses
        // TASK_CREATE <-> REMINDER on 800/6275 bank sentences, so the
        // explicit phrase wins over the match.
        if (explicitReminderPhrases.any { lower.contains(it) || cleaned.contains(it) }) {
            val title = cleanTitle(cleaned, ParsedKind.REMINDER)
            return ParsedIntent(
                kind = ParsedKind.REMINDER, title = title.ifBlank { if (bn) "রিমাইন্ডার" else "Reminder" },
                dayCal = dayCal, timeToken = timeToken,
                isBareHour = isBareHourToken(timeToken, cleaned),
                confidence = 1.0, isBengali = bn, priority = priority,
                category = category, reminderAtDue = true,
                scheduleLocation = null, scheduleType = "MEETING"
            )
        }

        // --- Shortcut: explicit "add task" (A14(b)). ---
        // "add task submit the report" must be a TASK, not a SPLIT:
        // the bank's TF-IDF lets one stopword ("the") flip the top
        // intent to SPLIT_TASK. An explicit "add task" is a certain
        // TASK — but it sits AFTER the reminder shortcut above, so an
        // explicit schedule/reminder phrase keeps its precedence
        // ("add task schedule a meeting" stays SCHEDULE).
        if (lower.contains("add task") || lower.contains("add a task") ||
            cleaned.contains("টাস্ক অ্যাড করো") || cleaned.contains("টাস্ক যোগ করো")
        ) {
            val title = cleanTitle(cleaned, ParsedKind.TASK)
            return ParsedIntent(
                kind = ParsedKind.TASK, title = title.ifBlank { "New Task" },
                dayCal = dayCal, timeToken = timeToken,
                isBareHour = isBareHourToken(timeToken, cleaned),
                confidence = 1.0, isBengali = bn, priority = priority,
                category = category, reminderAtDue = false,
                scheduleLocation = null, scheduleType = "MEETING"
            )
        }

        // --- Bank matcher: intent only. ---
        val match = matcher?.match(cleaned)
        if (match != null) {
            val kind = when (match.intent) {
                BankIntent.TASK_CREATE -> ParsedKind.TASK
                BankIntent.SCHEDULE_CREATE -> ParsedKind.SCHEDULE
                BankIntent.REMINDER -> ParsedKind.REMINDER
                BankIntent.QUERY_SCHEDULE -> ParsedKind.QUERY_SCHEDULE
                BankIntent.QUERY_TASKS -> ParsedKind.QUERY_TASKS
                // Sprint 3-7 — the second net: a command phrasing the
                // parsers above missed still reaches its handler via
                // [PreFilterResult.Command]. The title stays the raw
                // prompt (the ViewModel re-parses it); no time/title
                // cleaning applies to a command.
                BankIntent.SPLIT_TASK -> ParsedKind.SPLIT
                BankIntent.PLAN_DAY -> ParsedKind.PLAN_DAY
                BankIntent.PRIORITY_SORT -> ParsedKind.PRIORITY_SORT
            }
            if (kind == ParsedKind.SPLIT || kind == ParsedKind.PLAN_DAY ||
                kind == ParsedKind.PRIORITY_SORT
            ) {
                return ParsedIntent(
                    kind = kind, title = cleaned,
                    dayCal = dayCal, timeToken = timeToken,
                    isBareHour = isBareHourToken(timeToken, cleaned),
                    confidence = match.score, isBengali = bn, priority = priority,
                    category = category, reminderAtDue = false,
                    scheduleLocation = null, scheduleType = "MEETING",
                    // Matcher guess, not an explicit shortcut — but the
                    // Command result never reads kindCertain (it is
                    // only used by the clarification path, which a
                    // command never enters).
                    kindCertain = false
                )
            }
            // A task phrased as an explicit reminder still reminds AT due.
            val explicitReminder = kind == ParsedKind.TASK &&
                explicitReminderPhrases.any { lower.contains(it) || cleaned.contains(it) }
            val title = cleanTitle(cleaned, kind)
            val fallbackTitle = when (kind) {
                ParsedKind.TASK -> "New Task"
                ParsedKind.SCHEDULE -> "মিটিং"
                ParsedKind.REMINDER -> "রিমাইন্ডার"
                else -> ""
            }
            return ParsedIntent(
                kind = kind, title = title.ifBlank { fallbackTitle },
                dayCal = dayCal, timeToken = timeToken,
                isBareHour = isBareHourToken(timeToken, cleaned),
                confidence = match.score, isBengali = bn, priority = priority,
                category = category,
                reminderAtDue = kind == ParsedKind.REMINDER || explicitReminder,
                scheduleLocation = if (kind == ParsedKind.SCHEDULE) "Google Meet" else null,
                scheduleType = "MEETING",
                // Matcher guess, not an explicit shortcut — the kind is
                // NOT certain; the hour answer asks task-vs-schedule.
                kindCertain = false
            )
        }

        return ParsedIntent(ParsedKind.UNKNOWN, "", null, null, false, 0.0, bn, Priority.MEDIUM, null, false, null, "meeting")
    }

    /**
     * A bare hour has a time token but NO AM/PM/daypart marker anywhere
     * in the message. Such a message creates NOTHING — the caller asks
     * the user instead. (resolveBareHour's silent-AM rule is deleted.)
     */
    private fun isBareHourToken(timeToken: String?, rawInput: String): Boolean {
        if (timeToken == null) return false
        // An hour above 12 is unambiguous 24h ("15:00টায়") — not bare.
        val tokenHour = Regex("""(\d{1,2})""")
            .find(normalizeDigits(timeToken))?.groupValues?.get(1)?.toIntOrNull()
        if (tokenHour != null && tokenHour > 12) return false
        val normalized = normalizeDigits(rawInput)
        val lower = normalized.lowercase(Locale.ROOT)
        val hasAmPm = Regex("""\b(\d{1,2})(?::(\d{2}))?\s*(am|pm|a\.m\.|p\.m\.)\b""").containsMatchIn(lower)
        // Only dayparts the creation path can actually apply count as
        // resolving markers: Bengali ones (parseTimeIntoCalendar +
        // applyDaypartToHour). An English daypart next to a bare hour
        // ("5 in the evening") cannot be resolved — findDaypartWord
        // only returns Bengali words — so the message stays bare and
        // asks instead of creating at a wrong hour.
        val hasDaypart = bengaliDaypartHour.keys.any { lower.contains(it) } ||
            lower.contains("ভোর")
        // A standalone 24h time ("15:00") is explicit — but NOT one
        // followed by টা ("5:30টায়" is a bare Bengali hour).
        val hasExplicitHour = Regex("""\b([01]?\d|2[0-3]):([0-5]\d)\b(?! *টা)""").containsMatchIn(lower)
        return !hasAmPm && !hasDaypart && !hasExplicitHour
    }

    /** Resolves the event/due calendar for a parsed creation intent.
     *  Per-kind no-token defaults (preserved branch semantics):
     *  REMINDER -> 3 PM on the day; TASK -> +2h from now (on the day).
     *  The SCHEDULE 2 PM default below is UNREACHABLE by design — the
     *  step-3 dispatch asks for the time first when a SCHEDULE has no
     *  token (the 4 PM bug); it stays only so this function is total.
     *  An explicit past time rolls +1 day for EVERY kind — never +2h
     *  (the +2h rule was the 4 PM / 7 PM bug shape: a past 17:00
     *  became 19:00 the same day). */
    private fun resolveCreationTime(parsed: ParsedIntent, now: Calendar, daypart: String? = null): Calendar {
        val dayCal = parsed.dayCal ?: (now.clone() as Calendar)
        val eventCal = (dayCal.clone() as Calendar)
        val token = parsed.timeToken
        if (token != null) {
            parseTimeIntoCalendar(eventCal, token, parsed.isBengali, daypart)
            if (eventCal.timeInMillis <= now.timeInMillis) {
                // Past time moves to the next day — never +2h (the old
                // 4 PM / 7 PM bug shape). Same rule for every kind.
                when (parsed.kind) {
                    ParsedKind.SCHEDULE, ParsedKind.TASK, ParsedKind.REMINDER ->
                        eventCal.add(Calendar.DAY_OF_YEAR, 1)
                    else -> Unit
                }
            }
            return eventCal
        }
        return when (parsed.kind) {
            // Unreachable for a null time token since the step-3 ask
            // branch (SCHEDULE/REMINDER with no time asks instead) —
            // kept as the defensive fallback for a token-less
            // REMINDER, never a user-facing default.
            ParsedKind.REMINDER -> {
                eventCal.set(Calendar.HOUR_OF_DAY, 15)
                eventCal.set(Calendar.MINUTE, 0)
                eventCal.set(Calendar.SECOND, 0)
                eventCal.set(Calendar.MILLISECOND, 0)
                eventCal
            }
            ParsedKind.SCHEDULE -> {
                eventCal.set(Calendar.HOUR_OF_DAY, 14)
                eventCal.set(Calendar.MINUTE, 0)
                eventCal.set(Calendar.SECOND, 0)
                eventCal.set(Calendar.MILLISECOND, 0)
                if (eventCal.timeInMillis <= now.timeInMillis) {
                    eventCal.add(Calendar.HOUR_OF_DAY, 2)
                }
                eventCal
            }
            else -> { // TASK
                // A3 — the resolved day (weekday / explicit date /
                // day-after-tomorrow) survives the token-less default:
                // the old `eventCal.timeInMillis = now` reset the day
                // to today and threw the resolution away. The +2h
                // clock time is computed from `now` first, then placed
                // ON the resolved day (minute 0); it rolls +1 day only
                // when that lands in the past — the midnight-crossing
                // case (11:30 PM + 2h = 1:00 AM tomorrow, not 1:00 AM
                // today). A plain "call mom" behaves exactly as before.
                val twoHoursLater = (now.clone() as Calendar).apply {
                    add(Calendar.HOUR_OF_DAY, 2)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                eventCal.set(Calendar.HOUR_OF_DAY, twoHoursLater.get(Calendar.HOUR_OF_DAY))
                eventCal.set(Calendar.MINUTE, 0)
                eventCal.set(Calendar.SECOND, 0)
                eventCal.set(Calendar.MILLISECOND, 0)
                if (eventCal.timeInMillis <= now.timeInMillis) {
                    eventCal.add(Calendar.DAY_OF_YEAR, 1)
                }
                eventCal
            }
        }
    }

    /**
     * A17 — finds an IMPOSSIBLE time in the message, if any. Returns
     * the token in the user's own spelling ("২৫:০০", "25pm"), or null.
     * (a) HH:MM with hour > 23 or minute > 59 ("25:00", "24:00",
     * "13:60", "২৫:০০"). (b) A bare hour + am/pm with hour > 12
     * ("25pm", "13 pm"). H:MM + am/pm is NOT flagged ("13:00 PM"
     * reads as 13:00 in 24h) — the minute part is guarded by the ":"
     * lookbehind, so "30 PM" inside "13:30 PM" never matches.
     * Bengali digits are matched directly (the caller gets the
     * original spelling back); the lookarounds are Unicode-aware,
     * never \b. The extractor's military regex already rejects
     * these shapes — this detector names them instead of dropping
     * them silently.
     */
    private fun findInvalidTimeToken(cleaned: String): String? {
        val hhmm = Regex("""(?<![\p{L}\p{N}:])([০-৯0-9]{1,2}):([০-৯0-9]{2})(?![\p{L}\p{N}])""")
        for (match in hhmm.findAll(cleaned)) {
            val hour = normalizeDigits(match.groupValues[1]).toIntOrNull()
            val minute = normalizeDigits(match.groupValues[2]).toIntOrNull()
            if (hour != null && minute != null && (hour > 23 || minute > 59)) {
                return match.value
            }
        }
        val bareAmpm = Regex(
            """(?<![\p{L}\p{N}:])([০-৯0-9]{1,2})\s*(am|pm|a\.m\.|p\.m\.)(?![\p{L}\p{N}])""",
            RegexOption.IGNORE_CASE
        )
        for (match in bareAmpm.findAll(cleaned)) {
            val hour = normalizeDigits(match.groupValues[1]).toIntOrNull()
            if (hour != null && hour > 12) return match.value
        }
        return null
    }

    // ==================== Clarification (never-guess) ====================

    // NOTE: the day + hour words are computed PER LANGUAGE below.
    // One shared Bengali day/hour word across both branches was the
    // "আজ ৯টা" leak: an English question interpolated Bengali
    // ("You said আজ ৯টা — AM or PM?"). English gets its own day
    // label (dayLabelEn) and hour number.
    private fun buildClarificationQuestion(parsed: ParsedIntent, now: Calendar): PreFilterResult.Handled {
        val hour = hourOfDay(parsed.timeToken ?: "") ?: 12
        val question = if (parsed.isBengali) {
            val day = dayLabel(parsed.dayCal ?: now, now)
            val hourWord = formatBengaliHourWord(hour)
            "$day $hourWord — সকাল নাকি বিকেল/রাত? সময়টা নিশ্চিত করো, তাহলে \"${
                parsed.title
            }\" তৈরি করব।"
        } else {
            val dayEn = dayLabelEn(parsed.dayCal ?: now, now)
            val hour12 = if (hour % 12 == 0) 12 else hour % 12
            "You said $dayEn at $hour12 — AM or PM? Please confirm so I can create \"${
                parsed.title
            }\"."
        }
        val chips = if (parsed.isBengali) {
            val hourWord = formatBengaliHourWord(hour)
            val amLabel = "${getDaypartLabel(if (hour % 12 == 0) 0 else hour % 12)} $hourWord"
            val pmHour = (hour % 12) + 12
            val pmLabel = "${getDaypartLabel(pmHour)} $hourWord"
            listOf(amLabel, pmLabel)
        } else {
            val hour12 = if (hour % 12 == 0) 12 else hour % 12
            listOf("$hour12 AM", "$hour12 PM")
        }
        return PreFilterResult.Handled(
            responseText = question,
            quickSuggestions = chips
        )
    }

    /** A SCHEDULE with no time token at all: ask for the time instead
     *  of inventing one. The chips are common hours; tapping one
     *  answers through tryAnswerClarification (am/pm, or a
     *  daypart-qualified hour), and any typed time works the same way.
     *  No hour is ever defaulted here.
     *
     *  A17 — [invalidTime] names the impossible time the user gave
     *  ("25:00"): the question leads with it instead of silently
     *  dropping it. Null keeps the plain no-time question. */
    private fun buildNoTimeQuestion(
        parsed: ParsedIntent,
        now: Calendar,
        invalidTime: String? = null
    ): PreFilterResult.Handled {
        val day = dayLabel(parsed.dayCal ?: now, now)
        val diffDays = ((run {
            val d = (parsed.dayCal ?: now).clone() as Calendar
            d.set(Calendar.HOUR_OF_DAY, 0); d.set(Calendar.MINUTE, 0)
            d.set(Calendar.SECOND, 0); d.set(Calendar.MILLISECOND, 0)
            d.timeInMillis
        } - run {
            val t = now.clone() as Calendar
            t.set(Calendar.HOUR_OF_DAY, 0); t.set(Calendar.MINUTE, 0)
            t.set(Calendar.SECOND, 0); t.set(Calendar.MILLISECOND, 0)
            t.timeInMillis
        }) / 86_400_000L).toInt()
        val dayEn = when (diffDays) {
            0 -> "today"
            1 -> "tomorrow"
            2 -> "day after tomorrow"
            else -> SimpleDateFormat("EEEE, d MMMM", Locale.ENGLISH)
                .format((parsed.dayCal ?: now).time)
        }
        val question = if (parsed.isBengali) {
            if (invalidTime != null) {
                "\"$invalidTime\" বৈধ সময় নয় — ঘণ্টা ০–২৩ আর মিনিট ০–৫৯-এর মধ্যে হতে হয়। \"${parsed.title}\" $day কয়টায়? সময়টা লিখে জানাও — যেমন ৫টায় বিকেলে।"
            } else {
                "\"${parsed.title}\" $day কয়টায়? সময়টা লিখে জানাও — যেমন ৫টায় বিকেলে।"
            }
        } else {
            if (invalidTime != null) {
                "\"$invalidTime\" isn't a valid time — hours run 0–23 and minutes 0–59. What time is \"${parsed.title}\" $dayEn? Reply with a time — for example, 5 PM."
            } else {
                "What time is \"${parsed.title}\" $dayEn? Reply with a time — for example, 5 PM."
            }
        }
        val chips = if (parsed.isBengali) {
            // টায় forms, not bare টা: "৫টা বিকেলে" parses as daypart-only
            // (the টা regex needs the য়/ই/তে suffix), which would resolve
            // to noon via the pending hour. "৫টায় বিকেলে" parses as hour
            // + daypart and resolves to 17:00.
            listOf("৯টায় সকালে", "১২টায় দুপুরে", "৩টায় বিকেলে", "৫টায় বিকেলে")
        } else {
            listOf("9 AM", "12 PM", "3 PM", "5 PM")
        }
        return PreFilterResult.Handled(
            responseText = question,
            quickSuggestions = chips
        )
    }

    /** Builds the event calendar for a resolved hour on the pending
     *  day. A past time moves to the next day — never +2h (the old
     *  4 PM / 7 PM bug shape). Same rule for every kind. */
    private fun resolvedEventCal(
        pending: PendingClarification,
        resolvedHour: Int,
        now: Calendar
    ): Calendar {
        val eventCal = (pending.dayCal ?: now).clone() as Calendar
        eventCal.set(Calendar.HOUR_OF_DAY, resolvedHour)
        eventCal.set(Calendar.MINUTE, 0)
        eventCal.set(Calendar.SECOND, 0)
        eventCal.set(Calendar.MILLISECOND, 0)
        if (eventCal.timeInMillis <= now.timeInMillis) {
            eventCal.add(Calendar.DAY_OF_YEAR, 1)
        }
        return eventCal
    }

    /** The matcher guessed the kind (no verb in the message) and the
     *  hour is now resolved — ask task-vs-schedule instead of creating
     *  with the guessed kind. The label shows the adjusted time (a
     *  past hour already moved to the next day), so the question
     *  states exactly what will be created. */
    private fun buildKindQuestion(
        pending: PendingClarification,
        resolvedHour: Int,
        now: Calendar
    ): PreFilterResult.Handled {
        val eventCal = resolvedEventCal(pending, resolvedHour, now)
        val question = if (pending.isBengali) {
            "\"${pending.title}\" ${formatDayTimeLabel(eventCal, now)} — টাস্ক নাকি শিডিউল?"
        } else {
            "\"${pending.title}\" ${formatDayTimeLabelEn(eventCal, now)} — Task or schedule?"
        }
        val chips = if (pending.isBengali) listOf("টাস্ক", "শিডিউল") else listOf("Task", "Schedule")
        return PreFilterResult.Handled(
            responseText = question,
            quickSuggestions = chips
        )
    }

    /**
     * A follow-up answering a pending clarification. Returns null when
     * the message does not answer it — the caller then clears pending
     * and processes the message normally.
     *
     * Answers, in priority order: an AM/PM token; a time token WITH a
     * daypart marker (the marker may also correct the hour, e.g.
     * "৪টায় বিকেলে" for a pending "৩ টায়"); a bare daypart word
     * ("বিকেল") applied to the pending hour. A bare hour alone
     * ("৩টা") is NOT an answer — it has no marker.
     *
     *  When the pending kind was only a matcher guess, answering the
     *  hour does NOT create — it asks task-vs-schedule once, and the
     *  kind answer (chip or typed) creates with the stored hour.
     */
    // ==================== A1 — cancel guard + confirm-to-delete ====================

    /** A1 — cancel verbs (whole-word match only: "cancel" must not
     *  fire on "cancellation"). */
    private val CANCEL_VERBS_EN = listOf("cancel", "delete", "remove")
    private val CANCEL_VERBS_BN = listOf("বাতিল", "মুছে", "বাদ দাও")

    /** A1 — negations: the guard must NOT fire on any of these
     *  ("don't cancel", "cancel করো না"). */
    private val CANCEL_NEGATIONS_EN = listOf(
        "don't cancel", "do not cancel", "dont cancel", "never cancel",
        "won't cancel", "will not cancel", "not cancel",
        "don't delete", "do not delete", "dont delete", "never delete",
        "won't delete", "not delete",
        "don't remove", "do not remove", "never remove", "not remove"
    )
    private val CANCEL_NEGATIONS_BN = listOf(
        "করো না", "করবে না", "করব না", "করবো না", "কোরো না",
        "মুছো না", "মুছবে না", "দিও না", "দিবে না"
    )

    /** A7 — negations of a clear-completed request. The guard runs
     *  BEFORE the branch-12 trigger (see tryHandle), so a negated
     *  phrasing that does not match the trigger ("মুছো না" vs the
     *  trigger "মুছুন") still gets the kept-it reply instead of
     *  falling through to the catch-all as a task. Bengali entries
     *  only count together with "সম্পন্ন" — a bare "করো না" must
     *  never hijack an unrelated message. */
    private val CLEAR_COMPLETED_NEGATIONS_EN = listOf(
        "don't delete completed", "do not delete completed", "dont delete completed",
        "never delete completed", "won't delete completed", "not delete completed",
        "don't clear completed", "do not clear completed", "dont clear completed",
        "never clear completed", "not clear completed",
        "don't remove completed", "do not remove completed"
    )
    private val CLEAR_COMPLETED_NEGATIONS_BN = listOf(
        "মুছো না", "মুছবে না", "ফেলো না", "করো না", "কোরো না"
    )

    /** A7 — true when the message negates a clear-completed request
     *  ("don't delete completed", "সম্পন্ন কাজ মুছো না"). */
    private fun isClearCompletedNegation(cleaned: String, lower: String): Boolean {
        if (CLEAR_COMPLETED_NEGATIONS_EN.any { lower.contains(it) }) return true
        return cleaned.contains("সম্পন্ন") &&
            CLEAR_COMPLETED_NEGATIONS_BN.any { cleaned.contains(it) }
    }

    /** A1 — filler words stripped from the cancel target. "it"/"them"
     *  and "এটা"/"ওটা"/"সেটা" are pronouns, not task names: without
     *  them "cancel it" would match any title containing "it"
     *  ("Meeting with Rafi" contains "it" inside "with"). */
    private val CANCEL_FILLERS_EN = listOf("the", "my", "a", "an", "please", "this", "that", "it", "them")
    private val CANCEL_FILLERS_BN = listOf("করো", "করে", "দাও", "ফেলো", "ফেল", "দিও", "দিবে", "এটা", "ওটা", "সেটা")

    /** A1 — verbs that mark an input as a FRESH command, never a name
     *  pick: "reschedule meeting with Rafi to 6pm" must not delete
     *  the task it names. Cancel verbs are deliberately NOT here — a
     *  re-issued "cancel the meeting with Rafi" IS a pick. */
    private val NAME_PICK_BLOCKED_VERBS_EN = listOf(
        "call", "remind", "reschedule", "move", "schedule", "add",
        "create", "buy", "book", "set", "plan", "complete", "mark",
        "show", "list", "what", "when", "how", "why"
    )
    private val NAME_PICK_BLOCKED_VERBS_BN = listOf(
        "কল", "ফোন", "মনে করিয়ে", "সরাও", "বদলাও", "দেখাও"
    )

    /**
     * A1 — cancel guard. Runs in tryHandle after branches 12/13 (so
     * "delete completed" and "complete by title" keep absolute
     * precedence) and before parseIntent, so a cancel request never
     * becomes a created task. The lookup searches ALL ACTIVE tasks
     * from ANY day (Product Owner amendment 2026-12-04); COMPLETED
     * tasks are excluded, as are group tasks (group content is
     * admin-only). NOTHING is ever deleted here — a match only stores
     * a confirm question; the delete happens in
     * [answerCancelClarification] after an explicit yes/pick.
     */
    private suspend fun handleCancelGuard(cleaned: String, lower: String, userId: String): PreFilterResult? {
        // (a) A reminder ABOUT cancelling is a reminder, not a cancel:
        // "remind me to cancel the meeting" creates a reminder task.
        if (REMIND_VERB_PHRASES_EN.any { lower.contains(it) } ||
            cleaned.contains("মনে করিয়ে") || cleaned.contains("রিমাইন্ডার")
        ) return null
        // (b) Negation: "don't cancel", "cancel করো না" — never fire.
        if (CANCEL_NEGATIONS_EN.any { lower.contains(it) } ||
            CANCEL_NEGATIONS_BN.any { cleaned.contains(it) }
        ) return null
        // (c) Branch 12 owns "delete completed" (A7, out of scope).
        if (lower.contains("completed") || cleaned.contains("সম্পন্ন")) return null
        // (d) "call off" is excluded (pinned by test).
        if (lower.contains("call off")) return null
        // (e) A cancel verb (whole word) must be present.
        val hasVerb = CANCEL_VERBS_EN.any {
            Regex("""(?i)\b${Regex.escape(it)}\b""").containsMatchIn(lower)
        } || CANCEL_VERBS_BN.any {
            Regex("""(?<![\p{L}\p{N}])${Regex.escape(it)}(?![\p{L}\p{N}])""").containsMatchIn(cleaned)
        }
        if (!hasVerb) return null
        val target = extractCancelTarget(cleaned)
        val bn = isBengali(cleaned)
        if (target.isBlank()) {
            // Bare cancel ("cancel it", "বাতিল করো") — ask which task.
            // No pending state is stored: the next message must be a
            // fresh command, never swallowed by a stale question.
            return PreFilterResult.Handled(
                responseText = if (bn) "কোন টাস্কটা বাতিল করব?" else "Which task should I cancel?",
                quickSuggestions = listOf("Show today's tasks", "Plan my day")
            )
        }
        val active = runCatching { taskRepository.getAllTasksOnce(userId) }.getOrNull()
            ?.filter { !it.isCompleted && it.groupId == null } ?: emptyList()
        val matches = findCancelCandidates(target, active)
        if (matches.isEmpty()) {
            return PreFilterResult.Handled(
                responseText = if (bn) "\"$target\" নামে কোনো অ্যাকটিভ টাস্ক পেলাম না।"
                else "I couldn't find an active task called \"$target\".",
                quickSuggestions = listOf("Show today's tasks", "Plan my day")
            )
        }
        pendingClarification = PendingClarification(
            kind = ParsedKind.CANCEL, title = target,
            dayCal = null, timeToken = null, isBengali = bn,
            priority = Priority.MEDIUM, category = null,
            reminderAtDue = false, scheduleLocation = null,
            scheduleType = "MEETING", kindCertain = true,
            cancelCandidates = matches
        )
        return if (matches.size == 1) {
            PreFilterResult.Handled(
                responseText = if (bn) "\"${matches[0].title}\" বাতিল করব? হ্যাঁ বললে বাতিল করব।"
                else "Cancel \"${matches[0].title}\"? Reply yes to confirm.",
                quickSuggestions = listOf("Show today's tasks", "Plan my day")
            )
        } else {
            PreFilterResult.Handled(
                responseText = buildCancelListQuestion(matches, bn),
                quickSuggestions = listOf("Show today's tasks", "Plan my day")
            )
        }
    }

    /** A1 — the task reference in a cancel request: the message minus
     *  the cancel verbs and filler words. Whole-word strips only, so
     *  "cancel" never eats the "cancel" inside "cancellation" and
     *  "দাও" never eats the "দাও" inside "দাওয়াত". */
    private fun extractCancelTarget(cleaned: String): String {
        var target = cleaned
        for (verb in CANCEL_VERBS_EN) {
            target = target.replace(Regex("""(?i)\b${Regex.escape(verb)}\b"""), " ")
        }
        for (verb in CANCEL_VERBS_BN) {
            target = target.replace(Regex("""(?<![\p{L}\p{N}])${Regex.escape(verb)}(?![\p{L}\p{N}])"""), " ")
        }
        for (filler in CANCEL_FILLERS_EN) {
            target = target.replace(Regex("""(?i)\b${Regex.escape(filler)}\b"""), " ")
        }
        for (filler in CANCEL_FILLERS_BN) {
            target = target.replace(Regex("""(?<![\p{L}\p{N}])${Regex.escape(filler)}(?![\p{L}\p{N}])"""), " ")
        }
        return target.replace(Regex("""\s+"""), " ").trim().trim(',', '.', '!', '?')
    }

    /** A1 — one normal form for cancel matching: nukta-folded,
     *  lowercased, whitespace-collapsed. Titles and targets are
     *  compared in this form. */
    private fun normalizeCancelTarget(text: String): String {
        return foldBengaliNukta(text).lowercase(Locale.ROOT)
            .replace(Regex("""\s+"""), " ").trim().trim(',', '.', '!', '?')
    }

    /** A1 — the ACTIVE tasks a cancel target refers to. Bidirectional
     *  contains: the target may be shorter than the title ("with
     *  Rafi" ⊂ "Meeting with Rafi") or longer ("meeting with Rafi
     *  tomorrow" ⊃ "Meeting with Rafi"). Blank normalized titles
     *  never match, and a target shorter than 3 characters never
     *  matches either — a 1-2 letter fragment ("it", "tv") matches
     *  spuriously inside unrelated words. */
    private fun findCancelCandidates(target: String, activeTasks: List<TaskEntity>): List<TaskEntity> {
        val normTarget = normalizeCancelTarget(target)
        if (normTarget.length < 3) return emptyList()
        return activeTasks.filter { task ->
            val normTitle = normalizeCancelTarget(task.title)
            normTitle.isNotBlank() &&
                (normTitle.contains(normTarget) || normTarget.contains(normTitle))
        }
    }

    /**
     * A1 — answers a pending cancel-confirm question. Yes deletes
     * (only after this explicit confirmation — NEVER silently); no
     * keeps the task; a number or a name picks one candidate. Anything
     * else returns null so the caller clears the pending state and the
     * message is processed normally (a fresh command is never
     * swallowed by a stale confirm).
     */
    private suspend fun answerCancelClarification(
        cleaned: String,
        pending: PendingClarification
    ): PreFilterResult? {
        val candidates = pending.cancelCandidates
        // Defensive: a cancel pending always carries candidates (a
        // bare cancel stores no pending state at all).
        if (candidates.isEmpty()) return null
        val bn = pending.isBengali
        val normalized = normalizeDigits(cleaned).trim()
        // (1) Yes — one candidate is deleted now; several need a pick
        // first (a bare "yes" must never delete the wrong one).
        if (isCancelYes(normalized)) {
            if (candidates.size == 1) {
                return deleteCancelledTask(candidates[0], bn)
            }
            return PreFilterResult.Handled(
                responseText = buildCancelListQuestion(candidates, bn),
                quickSuggestions = listOf("Show today's tasks", "Plan my day")
            )
        }
        // (2) No — keep the task, with a direct reply. A definitive
        // "no" is never re-processed: "No, don't cancel it" must not
        // become a stray task in the catch-all.
        if (isCancelNo(normalized)) {
            pendingClarification = null
            val kept = candidates.joinToString(", ") { "\"${it.title}\"" }
            return PreFilterResult.Handled(
                responseText = if (bn) "ঠিক আছে, $kept রেখে দিলাম — কিছু বাতিল করিনি।"
                else "Okay, I kept $kept — nothing was cancelled.",
                quickSuggestions = listOf("Show today's tasks", "Plan my day")
            )
        }
        // (3) A number picks one candidate (1-based; "১" and "1." work).
        val pickIndex = normalized.trimEnd('.', ')').toIntOrNull()
        if (pickIndex != null && pickIndex in 1..candidates.size) {
            return deleteCancelledTask(candidates[pickIndex - 1], bn)
        }
        // (4) A name picks the candidate it matches — but ONLY when
        // the input is (mostly) a name. A fresh command that happens
        // to name the task ("reschedule meeting with Rafi to 6pm")
        // returns null and is processed normally instead.
        if (normalized.length >= 3) {
            val looksLikeFreshCommand =
                NAME_PICK_BLOCKED_VERBS_EN.any {
                    Regex("""(?i)\b${Regex.escape(it)}\b""").containsMatchIn(normalized)
                } || NAME_PICK_BLOCKED_VERBS_BN.any {
                    Regex("""(?<![\p{L}\p{N}])${Regex.escape(it)}(?![\p{L}\p{N}])""").containsMatchIn(normalized)
                }
            if (!looksLikeFreshCommand) {
                val named = findCancelCandidates(normalized, candidates)
                if (named.size == 1) return deleteCancelledTask(named[0], bn)
                if (named.size > 1) {
                    pendingClarification = pending.copy(cancelCandidates = named)
                    return PreFilterResult.Handled(
                        responseText = buildCancelListQuestion(named, bn),
                        quickSuggestions = listOf("Show today's tasks", "Plan my day")
                    )
                }
            }
        }
        // (5) Anything else is not an answer — clear the pending state
        // and process the message normally.
        return null
    }

    /** A1 — "yes" as an answer to a cancel-confirm question. Only a
     *  bare yes ("yes", "হ্যাঁ", "ok") or a yes followed by a cancel
     *  phrase ("yes, cancel it", "হ্যাঁ, বাতিল করো") counts. "yes,
     *  remind me to call mom" is NOT a yes — it falls through and is
     *  processed as a fresh command. */
    private fun isCancelYes(normalized: String): Boolean {
        val text = normalized.lowercase(Locale.ROOT).trim().trimEnd('.', '!', ',').trim()
        val yesWords = listOf("yes", "yeah", "yep", "confirm", "ok", "okay", "sure", "do it", "go ahead")
        val bnYes = listOf("হ্যাঁ", "হ্যা", "ঠিক আছে", "করো", "বাতিল করো", "হ্যাঁ করো")
        if (text in yesWords || text in bnYes) return true
        val first = text.split(Regex("""[\s,]+""")).firstOrNull() ?: return false
        if (first !in yesWords && first !in bnYes) return false
        val rest = text.removePrefix(first).trim().trimStart(',', ' ').trim()
        if (rest.isEmpty() || rest == "please" || rest == "do it" ||
            rest == "go ahead" || rest == "করো" || rest == "দাও"
        ) return true
        return CANCEL_VERBS_EN.any { rest.contains(it) } ||
            CANCEL_VERBS_BN.any { rest.contains(it) }
    }

    /** A1 — "no" as an answer to a cancel-confirm question. A LEADING
     *  "no" always wins: "No, the meeting with Rafi" keeps the task
     *  (the user can re-issue the cancel with the right name). The
     *  cost of wrongly keeping is zero; the cost of wrongly deleting
     *  is data loss — so a leading no is never treated as a name pick. */
    private fun isCancelNo(normalized: String): Boolean {
        val text = normalized.lowercase(Locale.ROOT).trim().trimEnd('.', '!', ',').trim()
        val noWords = listOf("no", "nope", "nah", "don't", "dont", "never", "cancel that", "forget it")
        val bnNo = listOf("না", "থাক", "বাতিল করো না", "করো না", "না করো", "লাগবে না")
        if (text in noWords || text in bnNo) return true
        val first = text.split(Regex("""[\s,]+""")).firstOrNull() ?: return false
        return first in noWords || first in bnNo
    }

    /** A1 — deletes the confirmed task via the existing repository
     *  path (cancels its reminder, deletes attachments + the row).
     *  A failed delete is reported as a failure, never as a success. */
    private suspend fun deleteCancelledTask(task: TaskEntity, bn: Boolean): PreFilterResult {
        pendingClarification = null
        val deleted = runCatching { taskRepository.deleteTask(task.id) }.isSuccess
        return if (deleted) {
            PreFilterResult.Handled(
                responseText = if (bn) "\"${task.title}\" বাতিল করেছি।"
                else "Cancelled \"${task.title}\".",
                quickSuggestions = listOf("Show today's tasks", "Plan my day")
            )
        } else {
            PreFilterResult.Handled(
                responseText = if (bn) "\"${task.title}\" বাতিল করতে পারিনি — আবার চেষ্টা করো।"
                else "I couldn't cancel \"${task.title}\" — please try again.",
                quickSuggestions = listOf("Show today's tasks", "Plan my day")
            )
        }
    }

    /** A1 — the "which one?" list. The due day disambiguates
     *  identical titles ("Meeting with Rafi (tomorrow)" vs
     *  "(Friday)"). */
    private fun buildCancelListQuestion(candidates: List<TaskEntity>, bn: Boolean): String {
        val now = Calendar.getInstance()
        val lines = StringBuilder()
        if (bn) lines.append("একই নামে একাধিক টাস্ক পেলাম — কোনটা বাতিল করব?\n")
        else lines.append("I found several tasks with that name — which one should I cancel?\n")
        candidates.forEachIndexed { index, task ->
            val dayPart = if (task.dueDateEpochMillis > 0) {
                val dueCal = Calendar.getInstance().apply { timeInMillis = task.dueDateEpochMillis }
                " (${if (bn) dayLabel(dueCal, now) else dayLabelEn(dueCal, now)})"
            } else ""
            lines.append("${index + 1}. ${task.title}$dayPart\n")
        }
        lines.append(if (bn) "নম্বর বা নাম লিখে জানাও।" else "Reply with the number or the name.")
        return lines.toString().trimEnd()
    }

    /** A7 — "yes" as an answer to a clear-completed confirm
     *  question. Reuses [isCancelYes] (a language yes/no detector,
     *  not cancel-specific) with ONE exception: "বাতিল করো" /
     *  "cancel it" is ambiguous as an answer here — cancel the clear,
     *  or clear it? — so it never counts as a yes. It falls through
     *  to null and is processed as a fresh command instead. The same
     *  applies to "হ্যাঁ, বাতিল করো" / "yes, cancel it", where the
     *  action phrase is the ambiguous one. */
    private fun isClearCompletedYes(normalized: String): Boolean {
        val text = normalized.lowercase(Locale.ROOT).trim().trimEnd('.', '!', ',').trim()
        val ambiguous = listOf("বাতিল করো", "cancel it")
        if (text in ambiguous) return false
        val first = text.split(Regex("""[\s,]+""")).firstOrNull() ?: return false
        if (first in listOf("yes", "yeah", "yep", "হ্যাঁ", "হ্যা")) {
            val rest = text.removePrefix(first).trim().trimStart(',', ' ').trim()
            if (rest in ambiguous) return false
        }
        return isCancelYes(normalized)
    }

    /**
     * A7 — answers a pending clear-completed confirm question. Yes
     * clears (only after this explicit confirmation — NEVER
     * silently); no keeps everything; anything else returns null so
     * the caller clears the pending state and the message is
     * processed normally (a fresh command is never swallowed by a
     * stale confirm).
     */
    private suspend fun answerClearCompletedClarification(
        cleaned: String,
        pending: PendingClarification,
        userId: String
    ): PreFilterResult? {
        val bn = pending.isBengali
        val normalized = normalizeDigits(cleaned).trim()
        // (1) Yes — clear now. A failed clear is reported as a
        // failure, never as a success.
        if (isClearCompletedYes(normalized)) {
            pendingClarification = null
            val cleared = runCatching { taskRepository.clearCompletedTasks(userId) }.isSuccess
            return if (cleared) {
                PreFilterResult.Handled(
                    responseText = if (bn) "হয়ে গেছে! সব সম্পন্ন টাস্ক মুছে ফেলেছি।"
                    else "Done! All completed tasks have been cleared from your task list.",
                    quickSuggestions = listOf("Show today's tasks", "Plan my day")
                )
            } else {
                PreFilterResult.Handled(
                    responseText = if (bn) "সম্পন্ন টাস্ক মুছতে পারিনি — আবার চেষ্টা করো।"
                    else "I couldn't clear your completed tasks — please try again.",
                    quickSuggestions = listOf("Show today's tasks", "Plan my day")
                )
            }
        }
        // (2) No — keep everything, with a direct reply. A definitive
        // "no" is never re-processed: "No, don't clear it" must not
        // become a stray task in the catch-all.
        if (isCancelNo(normalized)) {
            pendingClarification = null
            return PreFilterResult.Handled(
                responseText = if (bn) "ঠিক আছে, সম্পন্ন টাস্কগুলো রেখে দিলাম — কিছু মোছা হয়নি।"
                else "Okay, I kept your completed tasks — nothing was cleared.",
                quickSuggestions = listOf("Show today's tasks", "Plan my day")
            )
        }
        // (3) Anything else is not an answer — clear the pending state
        // and process the message normally.
        return null
    }

    private suspend fun tryAnswerClarification(rawInput: String, userId: String): PreFilterResult? {
        val pending = pendingClarification ?: return null
        val cleaned = rawInput.trim()
        val lower = cleaned.lowercase(Locale.ROOT)
        val now = Calendar.getInstance()

        // A1 (CANCEL) — answering a cancel-confirm question. This runs
        // BEFORE the time/kind logic below: a cancel pending has no
        // hour to resolve and no kind to guess.
        if (pending.kind == ParsedKind.CANCEL) {
            return answerCancelClarification(cleaned, pending)
        }

        // A7 (CLEAR_COMPLETED) — answering a clear-completed confirm
        // question. Same position as CANCEL: no hour to resolve, no
        // kind to guess.
        if (pending.kind == ParsedKind.CLEAR_COMPLETED) {
            return answerClearCompletedClarification(cleaned, pending, userId)
        }

        // (A) Awaiting a kind answer: the hour is already resolved.
        // A chip tap ("Task"/"Schedule"/"টাস্ক"/"শিডিউল") or the same
        // words typed out chooses the kind; anything else is not an
        // answer — return null so the caller clears the pending state
        // and processes the message normally.
        if (pending.resolvedHour != null) {
            val chosenKind = when {
                lower == "task" || lower.startsWith("task ") ||
                    cleaned == "টাস্ক" || cleaned.startsWith("টাস্ক ") -> ParsedKind.TASK
                lower == "schedule" || lower.startsWith("schedule ") ||
                    cleaned == "শিডিউল" || cleaned.startsWith("শিডিউল ") -> ParsedKind.SCHEDULE
                else -> null
            } ?: return null
            pendingClarification = null
            val eventCal = resolvedEventCal(pending, pending.resolvedHour, now)
            return buildDraftFromParsed(
                ParsedIntent(
                    kind = chosenKind, title = pending.title,
                    dayCal = pending.dayCal, timeToken = pending.timeToken,
                    isBareHour = false, confidence = 1.0,
                    isBengali = pending.isBengali, priority = pending.priority,
                    category = pending.category, reminderAtDue = pending.reminderAtDue,
                    scheduleLocation = pending.scheduleLocation,
                    scheduleType = pending.scheduleType
                ),
                eventCal, now, userId
            )
        }

        val pendingHour = hourOfDay(pending.timeToken ?: "") ?: 12

        // A16 — a bare "am"/"pm" answers the AM/PM question. The
        // am/pm regex below needs a number, so "pm" alone fell
        // through to Unhandled and the user was stuck. Dots are
        // stripped first ("p.m." -> "pm", "pm." -> "pm"). Only when
        // a pending hour exists (pending.timeToken != null) — a bare
        // "pm" to a no-time question has nothing to apply to.
        val bareAmpmHour: Int? = if (pending.timeToken == null) null else run {
            val bareText = cleaned.trim().lowercase(Locale.ROOT)
                .trimEnd('.', '!', '?', ',').replace(".", "")
            when (bareText) {
                "am" -> if (pendingHour % 12 == 0) 0 else pendingHour % 12
                "pm" -> if (pendingHour % 12 == 0) 12 else pendingHour % 12 + 12
                else -> null
            }
        }

        val token = extractTimeToken(cleaned)
        val tokenHour = token?.let { hourOfDay(it) }
        val hasMarker = token != null && !isBareHourToken(token, cleaned)
        val daypart = findDaypartWord(cleaned)
        val ampmMatch = Regex("""\b(\d{1,2})(?::(\d{2}))?\s*(am|pm|a\.m\.|p\.m\.)\b""").find(lower)
        val ampmHour = ampmMatch?.let {
            var hour = it.groupValues[1].toIntOrNull() ?: 12
            val ampm = it.groupValues[3].replace(".", "").uppercase()
            if (ampm == "PM" && hour < 12) hour += 12
            if (ampm == "AM" && hour == 12) hour = 0
            hour
        }

        val resolvedHour: Int? = when {
            bareAmpmHour != null -> bareAmpmHour
            ampmHour != null -> ampmHour
            tokenHour != null && daypart != null -> applyDaypartToHour(daypart, tokenHour)
            tokenHour != null && hasMarker -> tokenHour // 24h form, e.g. "15:00"
            daypart != null -> applyDaypartToHour(daypart, pendingHour)
            else -> null
        }
        if (resolvedHour == null) return null

        // (B) The kind was only a matcher guess (no verb in the
        // message): do NOT create with the guessed kind. Store the
        // resolved hour and ask task-vs-schedule once.
        if (!pending.kindCertain) {
            pendingClarification = pending.copy(resolvedHour = resolvedHour)
            return buildKindQuestion(pending, resolvedHour, now)
        }

        pendingClarification = null
        val eventCal = resolvedEventCal(pending, resolvedHour, now)
        return buildDraftFromParsed(
            ParsedIntent(
                kind = pending.kind, title = pending.title,
                dayCal = pending.dayCal, timeToken = pending.timeToken,
                isBareHour = false, confidence = 1.0,
                isBengali = pending.isBengali, priority = pending.priority,
                category = pending.category, reminderAtDue = pending.reminderAtDue,
                scheduleLocation = pending.scheduleLocation,
                scheduleType = pending.scheduleType
            ),
            eventCal, now, userId
        )
    }

    /** Applies a Bengali daypart to a 1-12 hour: ভোর/সকাল -> AM,
     *  দুপুর/বিকেল/সন্ধ্যা -> PM (12 stays 12), রাত -> AM for 1-4,
     *  PM for 5-11, midnight for 12. */
    private fun applyDaypartToHour(daypart: String, hour12: Int): Int {
        val h = if (hour12 % 12 == 0) 12 else hour12 % 12
        return when (daypart) {
            "ভোর", "সকাল" -> h % 12
            "দুপুর", "বিকেল", "সন্ধ্যা" -> if (h == 12) 12 else h + 12
            "রাত" -> when {
                h == 12 -> 0
                h <= 4 -> h
                else -> h + 12
            }
            else -> h
        }
    }

    /** S3-2 (Q2 = (a)) — builds the DRAFT for a fully-resolved parsed
     *  intent and returns the preview text. One place — clarification
     *  answers and fresh parses both land here. NOTHING is saved here:
     *  the draft is created only when the user confirms
     *  ([confirmDraft]). The conflict check is read-only, so it is
     *  safe to run at draft time; [confirmDraft] re-checks it fresh
     *  before saving. */
    private suspend fun buildDraftFromParsed(
        parsed: ParsedIntent,
        eventCal: Calendar,
        now: Calendar,
        userId: String
    ): PreFilterResult {
        return when (parsed.kind) {
            ParsedKind.SCHEDULE -> {
                val startMillis = eventCal.timeInMillis
                val endMillis = startMillis + 45 * 60 * 1000L
                // Conflict checked BEFORE creation, so the new event can
                // never report a conflict with itself. Read-only here;
                // confirmDraft re-checks fresh.
                val conflict = calendarRepository.checkConflict(userId, startMillis, endMillis)
                val conflictingTitle = if (conflict.hasConflict) conflict.conflictingEvent?.title else null
                val draft = ChatDraft(
                    kind = DraftKind.SCHEDULE,
                    title = parsed.title,
                    startEpochMillis = startMillis,
                    endEpochMillis = endMillis,
                    priority = parsed.priority,
                    category = parsed.category,
                    scheduleLocation = parsed.scheduleLocation ?: "Google Meet",
                    scheduleType = parsed.scheduleType,
                    isBengali = parsed.isBengali,
                    conflictingTitle = conflictingTitle
                )
                PreFilterResult.PendingDraft(
                    draft = draft,
                    previewText = buildPreviewText(draft, now),
                    quickSuggestions = listOf("Show schedule", "Plan my day", "Find free time")
                )
            }
            ParsedKind.TASK, ParsedKind.REMINDER -> {
                val reminderMillis = if (parsed.reminderAtDue) {
                    eventCal.timeInMillis
                } else {
                    eventCal.timeInMillis - 2 * 60 * 60 * 1000L
                }
                val draft = ChatDraft(
                    kind = if (parsed.kind == ParsedKind.REMINDER) DraftKind.REMINDER else DraftKind.TASK,
                    title = parsed.title,
                    startEpochMillis = eventCal.timeInMillis,
                    priority = parsed.priority,
                    category = parsed.category ?: TaskCategory.PERSONAL,
                    reminderAtDue = parsed.reminderAtDue,
                    reminderEpochMillis = reminderMillis,
                    isBengali = parsed.isBengali
                )
                PreFilterResult.PendingDraft(
                    draft = draft,
                    previewText = buildPreviewText(draft, now),
                    quickSuggestions = listOf("Show today's tasks", "Plan my day", "Find free time")
                )
            }
            else -> PreFilterResult.Unhandled
        }
    }

    /** S3-2 — the preview question for a draft: what WILL be created,
     *  as a question, never past tense. The card shows the details
     *  (title / time / priority); this text is the ask. Mirrors
     *  [buildCreationReply]'s branches (event time first, reminder
     *  labelled separately) so preview and receipt never disagree. */
    private fun buildPreviewText(draft: ChatDraft, now: Calendar): String {
        val eventCal = Calendar.getInstance().apply { timeInMillis = draft.startEpochMillis }
        return when (draft.kind) {
            DraftKind.SCHEDULE -> {
                val conflictNote = draft.conflictingTitle?.let {
                    if (draft.isBengali) " সতর্কতা: ওই সময়ে \"$it\" আছে — সময় মিলিয়ে নিও।"
                    else " ⚠ Heads up: this overlaps with '$it'."
                } ?: ""
                if (draft.isBengali) {
                    "\"${draft.title}\" ${formatDayTimeLabel(eventCal, now)} শিডিউল করব?$conflictNote"
                } else {
                    "Schedule \"${draft.title}\" for ${formatDayTimeLabelEn(eventCal, now)}?$conflictNote"
                }
            }
            DraftKind.REMINDER -> if (draft.isBengali) {
                "${formatDayTimeLabel(eventCal, now)} \"${draft.title}\"-এর কথা মনে করিয়ে দেব?"
            } else {
                "Remind you about \"${draft.title}\" ${formatDayTimeLabelEn(eventCal, now)}?"
            }
            DraftKind.TASK -> if (draft.reminderAtDue) {
                if (draft.isBengali) {
                    "${formatDayTimeLabel(eventCal, now)} \"${draft.title}\"-এর কথা মনে করিয়ে দেব — টাস্কটা তৈরি করব?"
                } else {
                    "Remind you about \"${draft.title}\" ${formatDayTimeLabelEn(eventCal, now)} — create this task?"
                }
            } else if (draft.reminderEpochMillis != null) {
                val reminderCal = Calendar.getInstance().apply { timeInMillis = draft.reminderEpochMillis }
                if (draft.isBengali) {
                    val eventLabel = formatDayTimeLabel(eventCal, now)
                    val reminderLabel = formatDayTimeLabel(reminderCal, now)
                    "\"${draft.title}\" টাস্কটা $eventLabel তৈরি করব, আর $reminderLabel মনে করিয়ে দেব?"
                } else {
                    val eventLabel = formatDayTimeLabelEn(eventCal, now)
                    val reminderLabel = formatDayTimeLabelEn(reminderCal, now)
                    "Create task \"${draft.title}\" for $eventLabel? I'll remind you at $reminderLabel."
                }
            } else {
                if (draft.isBengali) {
                    "\"${draft.title}\" টাস্কটা ${formatDayTimeLabel(eventCal, now)} তৈরি করব?"
                } else {
                    "Create task \"${draft.title}\" for ${formatDayTimeLabelEn(eventCal, now)}?"
                }
            }
            DraftKind.FOCUS_EVENT -> {
                val endMillis = draft.endEpochMillis
                    ?: (draft.startEpochMillis + draft.focusDurationMinutes * 60 * 1000L)
                val range = "${formatTime(java.util.Date(draft.startEpochMillis))} – ${formatTime(java.util.Date(endMillis))}"
                if (draft.isBengali) {
                    "${draft.focusDurationMinutes} মিনিটের Deep Work ($range) ব্লক করব?"
                } else {
                    "Block ${draft.focusDurationMinutes} minutes of Deep Work ($range)?"
                }
            }
            DraftKind.SUBTASK_SPLIT -> if (draft.isBengali) {
                "\"${draft.title}\" ${draft.subtaskTitles.size}টা ভাগে ভাগ করব?"
            } else {
                "Break down \"${draft.title}\" into ${draft.subtaskTitles.size} subtasks?"
            }
        }
    }

    /**
     * S3-2 — saves a confirmed draft: the ONLY place a chat creation
     * writes to the DB. Called by ChatViewModel after the user taps
     * Confirm on the preview card. Returns the post-save receipt (the
     * same reply text + card the old immediate-save path showed). The
     * schedule conflict is re-checked fresh here — the draft-time
     * check may be stale by confirm time.
     */
    suspend fun confirmDraft(userId: String, draft: ChatDraft): PreFilterResult {
        val now = Calendar.getInstance()
        val eventCal = Calendar.getInstance().apply { timeInMillis = draft.startEpochMillis }
        return when (draft.kind) {
            DraftKind.SCHEDULE -> {
                val startMillis = draft.startEpochMillis
                val endMillis = draft.endEpochMillis ?: startMillis + 45 * 60 * 1000L
                val conflict = calendarRepository.checkConflict(userId, startMillis, endMillis)
                val conflictingTitle = if (conflict.hasConflict) conflict.conflictingEvent?.title else null
                val event = calendarRepository.addEvent(
                    userId = userId,
                    title = draft.title,
                    startEpochMillis = startMillis,
                    endEpochMillis = endMillis,
                    locationOrLink = draft.scheduleLocation ?: "Google Meet",
                    eventType = draft.scheduleType
                )
                PreFilterResult.Handled(
                    responseText = buildCreationReply(
                        draft.title, eventCal, null, false, ParsedKind.SCHEDULE, now,
                        isBengali = draft.isBengali,
                        conflictingTitle = conflictingTitle
                    ),
                    createdEvent = event,
                    actionType = ChatActionType.EVENT_CREATED,
                    focusStartMillis = startMillis,
                    focusEndMillis = endMillis,
                    quickSuggestions = listOf("Show schedule", "Plan my day", "Find free time")
                )
            }
            DraftKind.TASK, DraftKind.REMINDER -> {
                val kind = if (draft.kind == DraftKind.REMINDER) ParsedKind.REMINDER else ParsedKind.TASK
                val reminderCal = draft.reminderEpochMillis?.let {
                    Calendar.getInstance().apply { timeInMillis = it }
                }
                val task = taskRepository.createTask(
                    userId = userId,
                    title = draft.title,
                    dueEpochMillis = draft.startEpochMillis,
                    priority = draft.priority,
                    category = draft.category ?: TaskCategory.PERSONAL,
                    reminderSet = true,
                    reminderEpochMillis = draft.reminderEpochMillis
                )
                PreFilterResult.Handled(
                    responseText = buildCreationReply(
                        draft.title, eventCal, reminderCal, draft.reminderAtDue, kind, now,
                        isBengali = draft.isBengali
                    ),
                    createdTask = task,
                    actionType = ChatActionType.TASK_PREVIEW,
                    quickSuggestions = listOf("Show today's tasks", "Plan my day", "Find free time")
                )
            }
            DraftKind.FOCUS_EVENT -> {
                val startMillis = draft.startEpochMillis
                val endMillis = draft.endEpochMillis
                    ?: (startMillis + draft.focusDurationMinutes * 60 * 1000L)
                val event = calendarRepository.blockFocusTime(userId, startMillis, endMillis, draft.title)
                val timeRangeText = "${formatTime(java.util.Date(startMillis))} – ${formatTime(java.util.Date(endMillis))}"
                PreFilterResult.Handled(
                    responseText = "Done! Reserved ${draft.focusDurationMinutes} minutes of Deep Work on your calendar ($timeRangeText). Let's stay in the zone! 🎯",
                    createdEvent = event,
                    quickSuggestions = listOf("Plan my day", "Show today's tasks", "What do you remember?")
                )
            }
            DraftKind.SUBTASK_SPLIT -> {
                // Sprint 3-5 (feature 20) — the split confirm: each
                // validated subtask title becomes a subtask of the
                // parent, through the same repository call the detail
                // sheet's manual "Add subtask" uses. The backstop
                // lives here too: a missing parent, a parent that is
                // itself a subtask (one level only — createSubtask
                // throws for it), or an empty list creates NOTHING.
                val parentId = draft.parentTaskId
                val parent = parentId?.let { runCatching { taskRepository.getTaskById(it) }.getOrNull() }
                if (parent == null || parent.parentTaskId != null || draft.subtaskTitles.isEmpty()) {
                    PreFilterResult.Handled(
                        responseText = if (draft.isBengali) {
                            "এই টাস্কটা ভাগ করা যায়নি — এটা নিজেই একটা subtask, অথবা টাস্কটা আর নেই।"
                        } else {
                            "I couldn't split that task — it's already a subtask, or the task no longer exists."
                        },
                        actionType = ChatActionType.NONE
                    )
                } else {
                    var created = 0
                    val createdTitles = mutableListOf<String>()
                    for (title in draft.subtaskTitles) {
                        runCatching { taskRepository.createSubtask(parentId, title) }
                            .onSuccess { created++; createdTitles += title }
                    }
                    PreFilterResult.Handled(
                        responseText = if (draft.isBengali) {
                            val lines = StringBuilder("হয়ে গেছে — \"${draft.title}\" ${created}টা ভাগে ভাগ করেছি:\n")
                            createdTitles.forEach { lines.append("• $it\n") }
                            lines.toString().trimEnd()
                        } else {
                            val lines = StringBuilder("Done — split \"${draft.title}\" into $created subtasks:\n")
                            createdTitles.forEach { lines.append("• $it\n") }
                            lines.toString().trimEnd()
                        },
                        actionType = ChatActionType.NONE,
                        quickSuggestions = listOf("Show today's tasks", "Plan my day")
                    )
                }
            }
        }
    }

    // Bengali time-of-day words and hour tokens, stripped from generated
    // titles in the verbatim fallback branches (15/16). A15 — longer
    // forms first ("বিকেলে" before "বিকেল"): the alternation matches
    // leftmost-first, so a short form would otherwise match inside a
    // longer one and leave its suffix behind.
    private val BENGALI_DAYPART_REGEX = Regex("(সকালে|সকালবেলা|দুপুরে|দুপুরবেলা|বিকেলে|বিকালে|বিকেলবেলা|বিকেল|বিকালবেলা|বিকাল|সন্ধ্যা(?:\u09df|\u09af\u09bc)|সন্ধ্যাবেলা|রাতে|রাতবেলা|ভোরবেলা)")
    private val BENGALI_TIME_TOKEN_REGEX = Regex("[০-৯0-9]{1,2}(?::[০-৯0-9]{2})?\\s*(?:\u099f\u09be(?:\u09df|\u09af\u09bc|\u0987))")

    suspend fun tryHandle(
        userId: String,
        userPrompt: String,
        todayTasks: List<TaskEntity>,
        events: List<CalendarEventEntity>
    ): PreFilterResult {
        val trimmed = userPrompt.trim()
        // Fold precomposed nukta letters to the bank's decomposed form
        // once, up front — every contains()/matcher check below sees the
        // same spelling. Stored titles render identically.
        val cleaned = foldBengaliNukta(cleanUserPrompt(trimmed))
        val lower = cleaned.lowercase(Locale.ROOT)
        // Timed tasks count as busy time when suggesting focus slots.
        val taskBusyIntervals = todayTasks.filter { !it.isCompleted }
            .map { it.dueDateEpochMillis to (it.dueDateEpochMillis + 30 * 60 * 1000L) }

        // (0) Pending clarification first. An answer completes the stored
        // creation; anything else clears it and is processed normally.
        // A12 — a stale question is never answered: a pending older
        // than PENDING_EXPIRY_MILLIS is cleared and the message is
        // processed normally, so an answer days later cannot create a
        // task in the past (or delete another user's task).
        if (pendingClarification != null) {
            val pending = pendingClarification!!
            if (System.currentTimeMillis() - pending.createdAtEpochMillis > PENDING_EXPIRY_MILLIS) {
                pendingClarification = null
            } else {
                val answer = tryAnswerClarification(cleaned, userId)
                if (answer != null) return answer
                pendingClarification = null
            }
        }

        // (1) Precise non-creation branches, verbatim from the old parser.
        // They run before parseIntent: a command that matches one exactly
        // never reaches the matcher.

        // 5. English / Bengali: "Remind me in 30 minutes [to ...]"
        // A2 — full-pattern anchor: a remind verb AND the duration
        // attached as "in 30 minutes" / "in 30 min" / "৩০ মিনিট পর(ে)"
        // + "মনে করিয়ে". A bare "30 minute" ("a 30 minute workout
        // at 5pm", "The meeting is 30 minutes long", "৩০ মিনিটের
        // মিটিং") must NOT fire this branch — it falls through to
        // normal parsing.
        val hasRemindVerb = REMIND_VERB_PHRASES_EN.any { lower.contains(it) } ||
            cleaned.contains("মনে করিয়ে") || cleaned.contains("রিমাইন্ডার")
        val hasThirtyMinuteAnchor =
            Regex("""(?i)\bin\s+30\s*(?:minutes?|mins?)\b""").containsMatchIn(cleaned) ||
                (Regex("""(?<![\p{L}\p{N}])(?:৩০|30)\s*মিনিট\s*পর(?:ে)?(?![\p{L}\p{N}])""").containsMatchIn(cleaned) &&
                    cleaned.contains("মনে করিয়ে"))
        if (hasRemindVerb && hasThirtyMinuteAnchor) {
            val cal = Calendar.getInstance().apply { add(Calendar.MINUTE, 30) }
            // S3-2 — a draft, not a save: the 30-minute reminder is a
            // chat creation like any other (Q2 = (a)).
            // A2 — the "to ..." part after the duration is the title
            // ("remind me in 30 minutes to call mom" -> "call mom");
            // with no title part the existing "Follow-up reminder"
            // title is kept.
            val draft = ChatDraft(
                kind = DraftKind.TASK,
                title = extractThirtyMinuteReminderTitle(cleaned) ?: "Follow-up reminder",
                startEpochMillis = cal.timeInMillis,
                priority = Priority.MEDIUM,
                category = TaskCategory.PERSONAL,
                reminderAtDue = true,
                reminderEpochMillis = cal.timeInMillis,
                isBengali = isBengali(cleaned)
            )
            return PreFilterResult.PendingDraft(
                draft = draft,
                previewText = buildPreviewText(draft, Calendar.getInstance()),
                quickSuggestions = listOf("Plan my day", "Show today's tasks")
            )
        }

        // 6. English / Bengali: "Find free time" / "Show free time" / "ফাঁকা সময়"
        if (lower.contains("free time") || lower.contains("open time") || lower.contains("focus slot") ||
            cleaned.contains("ফাঁকা সময়") || cleaned.contains("ফ্রি সময়")
        ) {
            val suggestedSlot = calendarRepository.findSuggestedFocusSlot(userId, System.currentTimeMillis(), taskBusyIntervals)
            val startMillis = suggestedSlot?.startEpochMillis ?: run {
                val cal = Calendar.getInstance().apply {
                    add(Calendar.HOUR_OF_DAY, 1)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                cal.timeInMillis
            }
            val durationMinutes = suggestedSlot?.durationMinutes ?: 45
            val endMillis = suggestedSlot?.endEpochMillis ?: (startMillis + (durationMinutes * 60 * 1000L))
            val timeRangeText = "${formatTime(java.util.Date(startMillis))} – ${formatTime(java.util.Date(endMillis))}"
            val reason = suggestedSlot?.reason ?: "$durationMinutes minutes free in your schedule"

            return PreFilterResult.Handled(
                responseText = "You have $durationMinutes minutes of free focus time from $timeRangeText ($reason).",
                actionType = ChatActionType.FOCUS_TIME_PROPOSAL,
                focusStartMillis = startMillis,
                focusEndMillis = endMillis,
                focusDurationMinutes = durationMinutes,
                quickSuggestions = listOf("Block ${durationMinutes}m focus", "Plan my day", "Show today's tasks")
            )
        }

        // 7. English: "Block focus time" / "Block 45m focus" / "Schedule focus" / "ফোকাস টাইম যোগ করো"
        // A6 — Bengali is phrase-gated like English now: a bare
        // contains("ফোকাস") turned "ফোকাস মিউজিক শুনতে হবে" into a
        // focus block. "ফোকাস করো" alone is NOT in the list — it is
        // ambiguous ("পড়ায় ফোকাস করো" is a task, not a block).
        val isFocusPhrase = listOf("ফোকাস টাইম", "ফোকাস ব্লক", "ফোকাসের সময়", "ফোকাস স্লট", "ফোকাসের স্লট")
            .any { cleaned.contains(it) }
        if (lower.contains("block focus") || lower.contains("block 45m") || lower.contains("schedule focus") || isFocusPhrase) {
            val suggestedSlot = calendarRepository.findSuggestedFocusSlot(userId, System.currentTimeMillis(), taskBusyIntervals)
            val startMillis = suggestedSlot?.startEpochMillis ?: run {
                val cal = Calendar.getInstance().apply {
                    add(Calendar.HOUR_OF_DAY, 1)
                    set(Calendar.MINUTE, 0)
                    set(Calendar.SECOND, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                cal.timeInMillis
            }
            val durationMinutes = suggestedSlot?.durationMinutes ?: 45
            val endMillis = suggestedSlot?.endEpochMillis ?: (startMillis + (durationMinutes * 60 * 1000L))

            // S3-2 — a draft, not a save: "Block 45m focus" is a chat
            // creation (Q2 = (a)). The FOCUS_TIME_PROPOSAL card's own
            // "Block Time" button is unchanged — that proposal IS the
            // preview and the button IS the confirm.
            val draft = ChatDraft(
                kind = DraftKind.FOCUS_EVENT,
                title = "Focus Time (Deep Work)",
                startEpochMillis = startMillis,
                endEpochMillis = endMillis,
                isBengali = isBengali(cleaned),
                focusDurationMinutes = durationMinutes
            )
            return PreFilterResult.PendingDraft(
                draft = draft,
                previewText = buildPreviewText(draft, Calendar.getInstance()),
                quickSuggestions = listOf("Plan my day", "Show today's tasks", "What do you remember?")
            )
        }

        // 8. DELETED in Sprint 3-6 — "Plan my day" / "দিনের প্ল্যান"
        // used to answer with a short summary here (first task +
        // first meeting + one focus window). The phrase now really
        // plans the day: ChatViewModel detects it locally via
        // DayPlanCommandParser before the prefilter runs, and the
        // auto-schedule preview (one focus slot per unplaced task)
        // replaces this summary. Nothing here catches the phrase
        // first — branch 2's Bengali "আজকের সব কাজ দেখাও" does not
        // contain "প্ল্যান", and the matcher below never sees it.

        // 10. Memory command: "Remember that [fact]" / "Note that [fact]" / "মনে রাখো [fact]"
        // Explicitly guard against actionable tasks like "remember to buy milk" or "মনে করিয়ে দিও"
        val isActionableTask = lower.startsWith("remember to ") || cleaned.contains("মনে করিয়")
        if (!isActionableTask) {
            val rememberPattern = Pattern.compile("^(?:remember that|note that|keep in mind that|মনে রাখো|মনে রেখো)\\s+(.+)$", Pattern.CASE_INSENSITIVE)
            val rememberMatcher = rememberPattern.matcher(cleaned)
            if (rememberMatcher.find()) {
                val fact = rememberMatcher.group(1)?.trim() ?: ""
                if (fact.isNotBlank()) {
                    memoryRepository.addMemory(userId, fact)
                    return PreFilterResult.Handled(
                        responseText = "Noted! I've saved that to memory: \"$fact\". I'll keep this in mind as your productivity partner! 🧠✨",
                        quickSuggestions = listOf("What do you remember about me?", "Plan my day", "Show today's tasks")
                    )
                }
            }
        }

        // 11. Memory query: "What do you remember?" / "What do you remember about me?" / "কী জানো আমার সম্পর্কে"
        if (lower.contains("remember about me") || lower.contains("what do you remember") || cleaned.contains("কী মনে রেখেছো") || cleaned.contains("কী জানো")) {
            val memories = memoryRepository.getMemories(userId)
            val memoryText = if (memories.isEmpty()) {
                "I don't have any saved memories yet! You can tell me 'Remember that I like morning workouts' to teach me."
            } else {
                "Here is what I remember about you:\n" + memories.joinToString("\n") { "• ${it.content}" }
            }
            return PreFilterResult.Handled(
                responseText = memoryText,
                quickSuggestions = listOf("Plan my day", "Find free time", "Show today's tasks")
            )
        }

        // 12. Clear completed tasks: "Clear completed tasks" / "সম্পন্ন কাজ মুছুন"
        // A7 — never delete silently. A negation ("don't delete
        // completed", "সম্পন্ন কাজ মুছো না") keeps everything with a
        // direct reply; otherwise ask first (new CLEAR_COMPLETED
        // confirm, A1 pattern) and delete only on an explicit yes.
        // The negation guard runs BEFORE the trigger, so a negated
        // phrasing that does not match the trigger ("মুছো না" vs
        // "মুছুন") still gets the kept-it reply.
        if (isClearCompletedNegation(cleaned, lower)) {
            val bn = isBengali(cleaned)
            return PreFilterResult.Handled(
                responseText = if (bn) "ঠিক আছে, সম্পন্ন টাস্কগুলো রেখে দিলাম — কিছু মোছা হয়নি।"
                else "Okay, I kept your completed tasks — nothing was cleared.",
                quickSuggestions = listOf("Show today's tasks", "Plan my day")
            )
        }
        if (lower.contains("clear completed") || lower.contains("delete completed") || cleaned.contains("সম্পন্ন কাজ মুছুন")) {
            val bn = isBengali(cleaned)
            val completedCount = runCatching { taskRepository.getAllTasksOnce(userId) }.getOrNull()
                ?.count { it.isCompleted } ?: 0
            if (completedCount == 0) {
                // Nothing to clear — answer directly, ask nothing.
                return PreFilterResult.Handled(
                    responseText = if (bn) "কোনো সম্পন্ন টাস্ক নেই — মোছার মতো কিছু নেই।"
                    else "You have no completed tasks to clear.",
                    quickSuggestions = listOf("Show today's tasks", "Plan my day")
                )
            }
            // A7 — the count is in the question (PO decision 1): the
            // user sees exactly how much will be deleted.
            val countText = if (bn) completedCount.toBengaliDigits() else completedCount.toString()
            pendingClarification = PendingClarification(
                kind = ParsedKind.CLEAR_COMPLETED, title = "",
                dayCal = null, timeToken = null, isBengali = bn,
                priority = Priority.MEDIUM, category = null,
                reminderAtDue = false, scheduleLocation = null,
                scheduleType = "MEETING", kindCertain = true
            )
            return PreFilterResult.Handled(
                responseText = if (bn) {
                    if (completedCount == 1) "১টা সম্পন্ন টাস্ক মুছে ফেলব? হ্যাঁ বললে মুছে ফেলব।"
                    else "${countText}টা সম্পন্ন টাস্ক মুছে ফেলব? হ্যাঁ বললে মুছে ফেলব।"
                } else {
                    if (completedCount == 1) "Clear 1 completed task? Reply yes to confirm."
                    else "Clear $completedCount completed tasks? Reply yes to confirm."
                },
                quickSuggestions = listOf("Show today's tasks", "Plan my day")
            )
        }

        // 13. Complete task by title: "Complete task [title]" / "Mark [title] as done"
        val completePattern = Pattern.compile("(?:complete task|mark|done)\\s+(.+?)(?:\\s+as done)?$", Pattern.CASE_INSENSITIVE)
        val completeMatcher = completePattern.matcher(cleaned)
        if (completeMatcher.find()) {
            val targetTitle = completeMatcher.group(1)?.trim() ?: ""
            val matchedTask = todayTasks.firstOrNull { it.title.contains(targetTitle, ignoreCase = true) }
            if (matchedTask != null) {
                if (!matchedTask.isCompleted) {
                    // Ads placement: chat completions never count.
                    taskRepository.toggleTaskCompletion(matchedTask, CompletionSource.CHAT)
                }
                return PreFilterResult.Handled(
                    responseText = "Awesome! Marked \"${matchedTask.title}\" as completed! Keep up the great pace! 🎉",
                    quickSuggestions = listOf("Show today's tasks", "Plan my day", "Clear completed tasks")
                )
            }
        }

        // A1 — cancel guard: after branches 12/13 (their precedence
        // is absolute), before parseIntent/catch-all, so a cancel
        // request never becomes a created task.
        handleCancelGuard(cleaned, lower, userId)?.let { return it }

        // (2) Query branches, verbatim. Shared builders below so the
        // parseIntent QUERY kinds reuse the exact same replies.
        // 2. Bengali: "আজকের সব কাজ দেখাও"
        // Sprint 3-7 — "সাজাও"/"সাজিয়ে" is an arrange/order verb,
        // never a show-tasks query: "আজকের দিনের সব কাজ সাজাও" is a
        // plan-my-day command (and "আজকের কাজগুলো সাজিয়ে দাও" a
        // priority command). Without this exclusion the query branch
        // answers with today's task list and the command never reaches
        // parseIntent's parser-first check / bank match.
        if (cleaned.contains("আজকের") && (cleaned.contains("কাজ") || cleaned.contains("দেখাও")) &&
            !cleaned.contains("সাজাও") && !cleaned.contains("সাজিয়ে")
        ) {
            return PreFilterResult.Handled(
                responseText = buildTodayTasksBengaliReply(todayTasks),
                quickSuggestions = listOf("দিনের প্ল্যান", "ফাঁকা সময়", "নতুন কাজ")
            )
        }

        // 3. English: "What's on my schedule today?" / "Show schedule" / "Scheduled"
        val isScheduleQuery = lower == "scheduled" || lower == "schedule" ||
                lower.contains("schedule today") || lower.contains("what's on my schedule") ||
                lower.contains("what is on my schedule") || lower == "my schedule" || lower == "show schedule" ||
                lower.contains("scheduled items") || lower.contains("scheduled tasks") ||
                lower.contains("what is scheduled") || lower.contains("what's scheduled") ||
                lower.contains("show scheduled") || lower.contains("view schedule") ||
                cleaned.contains("শিডিউল দেখাও") || cleaned.contains("আজকের শিডিউল")

        if (isScheduleQuery) {
            return PreFilterResult.Handled(
                responseText = buildScheduleQueryReply(todayTasks, events),
                quickSuggestions = listOf("Plan my day", "Find free time", "Show today's tasks")
            )
        }

        // 9. English: "Show today's tasks" / "List tasks" / "Show tasks"
        if (lower.contains("today's tasks") || lower.contains("my tasks") || lower == "show tasks" || lower == "tasks") {
            return PreFilterResult.Handled(
                responseText = buildTodayTasksEnglishReply(todayTasks),
                quickSuggestions = listOf("Plan my day", "Find free time", "Clear completed tasks")
            )
        }

        // (3) parseIntent — bank matcher + unified time/title/reply.
        val parsed = parseIntent(cleaned)
        handleParsedIntentStep3(parsed, cleaned, userId, todayTasks, events)?.let { return it }

        // (4) Event fallback (old branch 15).
        handleEventFallbackStep4(cleaned, lower, userId)?.let { return it }

        // (5) Catch-all (old branch 16).
        return handleCatchAllStep5(cleaned, lower, userId)
    }

    // Shared query reply builders (verbatim text from old branches 2/3/9),
    // so the parseIntent QUERY kinds answer exactly like the old branches.
    private fun buildTodayTasksBengaliReply(todayTasks: List<TaskEntity>): String {
        val total = todayTasks.size
        val completed = todayTasks.count { it.isCompleted }
        val listSummary = if (todayTasks.isEmpty()) {
            "আজকে কোনো কাজ শিডিউল করা নেই।"
        } else {
            todayTasks.joinToString("\n") { task ->
                val status = if (task.isCompleted) "✓" else "○"
                "$status ${task.title} (${formatTime(task.dueDateEpochMillis)})"
            }
        }
        return "আজকের কাজ ($completed/$total সম্পন্ন):\n$listSummary"
    }

    private fun buildScheduleQueryReply(
        todayTasks: List<TaskEntity>,
        events: List<CalendarEventEntity>
    ): String {
        val totalTasks = todayTasks.size
        val totalMeetings = events.size
        return if (totalTasks == 0 && totalMeetings == 0) {
            "You have no items scheduled for today! Your schedule is completely open. Tap + to add a task or say 'Schedule meeting with team tomorrow at 2pm'."
        } else {
            val lines = mutableListOf<String>()
            lines.add("Here is your schedule for today ($totalMeetings ${if (totalMeetings == 1) "meeting" else "meetings"}, $totalTasks ${if (totalTasks == 1) "task" else "tasks"}):")
            if (events.isNotEmpty()) {
                lines.add("\n📅 Meetings & Events:")
                events.sortedBy { it.startEpochMillis }.forEach {
                    lines.add("• ${it.title} (${formatTime(it.startEpochMillis)} – ${formatTime(it.endEpochMillis)})")
                }
            }
            if (todayTasks.isNotEmpty()) {
                lines.add("\n✅ Tasks:")
                todayTasks.sortedBy { it.dueDateEpochMillis }.forEach {
                    val status = if (it.isCompleted) "✓" else "○"
                    lines.add("$status ${it.title} (due ${formatTime(it.dueDateEpochMillis)})")
                }
            }
            lines.joinToString("\n").trim()
        }
    }

    private fun buildTodayTasksEnglishReply(todayTasks: List<TaskEntity>): String {
        val total = todayTasks.size
        val completed = todayTasks.count { it.isCompleted }
        val taskList = if (todayTasks.isEmpty()) {
            "No tasks scheduled for today yet. Tell me 'Add task [title]' to create one!"
        } else {
            todayTasks.joinToString("\n") {
                val check = if (it.isCompleted) "✓" else "○"
                "$check ${it.title} (${formatTime(it.dueDateEpochMillis)})"
            }
        }
        return "You have $total tasks today ($completed completed):\n$taskList"
    }

    /** A weekday name means the query is NOT about today — hand it to
     *  Gemini rather than answering with today's schedule. */
    private fun mentionsWeekday(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        // A3 — reads the same weekday maps as the resolver, so a name
        // can never drift between the query path and the creation path.
        return EN_WEEKDAY_TO_CALENDAR.keys.any { lower.contains(it) } ||
            BN_WEEKDAY_TO_CALENDAR.keys.any { lower.contains(it) }
    }

    private suspend fun handleParsedIntentStep3(
        parsed: ParsedIntent,
        cleaned: String,
        userId: String,
        todayTasks: List<TaskEntity>,
        events: List<CalendarEventEntity>
    ): PreFilterResult? {
        // A17 — an impossible time ("25:00", "25pm") is never silently
        // dropped or normalized: name it and ask again. This runs
        // FIRST, before any resolve — whether or not a (valid) token
        // was extracted. Only creation kinds: a bare "25:00" parses
        // to UNKNOWN and is handled by the catch-all guard (Unhandled),
        // and a query must not be derailed by a bad time.
        if (parsed.kind == ParsedKind.TASK || parsed.kind == ParsedKind.SCHEDULE ||
            parsed.kind == ParsedKind.REMINDER
        ) {
            val invalidTime = findInvalidTimeToken(cleaned)
            if (invalidTime != null) {
                val now = Calendar.getInstance()
                pendingClarification = PendingClarification(
                    kind = parsed.kind, title = parsed.title,
                    dayCal = parsed.dayCal, timeToken = parsed.timeToken,
                    isBengali = parsed.isBengali, priority = parsed.priority,
                    category = parsed.category, reminderAtDue = parsed.reminderAtDue,
                    scheduleLocation = parsed.scheduleLocation,
                    scheduleType = parsed.scheduleType,
                    kindCertain = parsed.kindCertain
                )
                return buildNoTimeQuestion(parsed, now, invalidTime)
            }
        }
        // (3) parseIntent — bank matcher + unified time/title/reply.
        return when (parsed.kind) {
            // Sprint 3-7 — a recognised Sprint 3 command: hand the raw
            // prompt back to the ViewModel, which routes it to the
            // existing split / auto-schedule / priority handler. No
            // creation happens here, and no clarification is stored.
            ParsedKind.SPLIT ->
                PreFilterResult.Command(PrefilterCommand.SPLIT_TASK, cleaned)
            ParsedKind.PLAN_DAY ->
                PreFilterResult.Command(PrefilterCommand.PLAN_DAY, cleaned)
            ParsedKind.PRIORITY_SORT ->
                PreFilterResult.Command(PrefilterCommand.PRIORITY_SORT, cleaned)
            ParsedKind.QUERY_SCHEDULE -> {
                // A3 — the resolver also covers explicit dates, so a
                // "15 December" schedule question goes to Gemini like
                // a weekday one (the reply builder only knows today).
                if ((resolveDayOffset(cleaned, Calendar.getInstance()) ?: 0) != 0 || mentionsWeekday(cleaned)) {
                    PreFilterResult.Unhandled
                } else {
                    PreFilterResult.Handled(
                        responseText = buildScheduleQueryReply(todayTasks, events),
                        quickSuggestions = listOf("Plan my day", "Find free time", "Show today's tasks")
                    )
                }
            }
            ParsedKind.QUERY_TASKS -> {
                // A3 — same as QUERY_SCHEDULE above.
                if ((resolveDayOffset(cleaned, Calendar.getInstance()) ?: 0) != 0 || mentionsWeekday(cleaned)) {
                    PreFilterResult.Unhandled
                } else if (parsed.isBengali) {
                    PreFilterResult.Handled(
                        responseText = buildTodayTasksBengaliReply(todayTasks),
                        quickSuggestions = listOf("দিনের প্ল্যান", "ফাঁকা সময়", "নতুন কাজ")
                    )
                } else {
                    PreFilterResult.Handled(
                        responseText = buildTodayTasksEnglishReply(todayTasks),
                        quickSuggestions = listOf("Plan my day", "Find free time", "Clear completed tasks")
                    )
                }
            }
            ParsedKind.TASK, ParsedKind.SCHEDULE, ParsedKind.REMINDER -> {
                val now = Calendar.getInstance()
                if (parsed.isBareHour) {
                    // NEVER-GUESS: store the intent, ask, create nothing.
                    pendingClarification = PendingClarification(
                        kind = parsed.kind, title = parsed.title,
                        dayCal = parsed.dayCal, timeToken = parsed.timeToken,
                        isBengali = parsed.isBengali, priority = parsed.priority,
                        category = parsed.category, reminderAtDue = parsed.reminderAtDue,
                        scheduleLocation = parsed.scheduleLocation,
                        scheduleType = parsed.scheduleType,
                        kindCertain = parsed.kindCertain
                    )
                    buildClarificationQuestion(parsed, now)
                } else if ((parsed.kind == ParsedKind.SCHEDULE || parsed.kind == ParsedKind.REMINDER) && parsed.timeToken == null) {
                    // SCHEDULE / REMINDER with no time at all: ask for
                    // the time instead of silently inventing one (the
                    // 4 PM bug — 14:00 +2h when past — for SCHEDULE;
                    // the 3 PM bug — REMINDER defaulted to 15:00 — for
                    // REMINDER, caught on device 2026-11-21: "তাসনিমকে
                    // কল করো" got a 3 PM card instead of a question).
                    // A schedule/reminder without a time is not one;
                    // the TASK no-token default (now+2h) is untouched.
                    pendingClarification = PendingClarification(
                        kind = parsed.kind, title = parsed.title,
                        dayCal = parsed.dayCal, timeToken = parsed.timeToken,
                        isBengali = parsed.isBengali, priority = parsed.priority,
                        category = parsed.category, reminderAtDue = parsed.reminderAtDue,
                        scheduleLocation = parsed.scheduleLocation,
                        scheduleType = parsed.scheduleType,
                        kindCertain = parsed.kindCertain
                    )
                    buildNoTimeQuestion(parsed, now)
                } else {
                    val eventCal = resolveCreationTime(parsed, now, findDaypartWord(cleaned))
                    buildDraftFromParsed(parsed, eventCal, now, userId)
                }
            }
            // A1 — unreachable: the cancel guard in tryHandle answers
            // directly and parseIntent never produces CANCEL. The arm
            // exists only for exhaustiveness.
            ParsedKind.CANCEL -> null
            // A7 — unreachable: branch 12 in tryHandle answers
            // directly and parseIntent never produces CLEAR_COMPLETED.
            // The arm exists only for exhaustiveness.
            ParsedKind.CLEAR_COMPLETED -> null
            // A9(b) — a bare small-talk phrase: answer locally, no
            // Gemini turn, no LLM call. The reply comes from the
            // small-talk map; quick suggestions mirror the query
            // replies so the user can continue from here.
            ParsedKind.SMALL_TALK -> PreFilterResult.Handled(
                responseText = smallTalkReply(parsed.title, parsed.isBengali),
                quickSuggestions = if (parsed.isBengali) {
                    listOf("দিনের প্ল্যান", "ফাঁকা সময়", "নতুন কাজ")
                } else {
                    listOf("Plan my day", "Find free time", "Show today's tasks")
                }
            )
            ParsedKind.UNKNOWN -> null
        }
    }

    private suspend fun handleEventFallbackStep4(
        cleaned: String,
        lower: String,
        userId: String
    ): PreFilterResult? {
        // (4) Intelligent Fallback for Specific Scheduled Events
        // (e.g. "Doctor appointment 5pm", "Gym session tomorrow at 6am").
        // Strictly require a valid time and an actionable noun so casual
        // phrases like "I am busy" or names like "Sam" are not hijacked.
        val isEventCancellation = lower.contains("cancel") || lower.contains("delete") ||
                lower.contains("remove") || cleaned.contains("বাতিল") || cleaned.contains("মুছে")
        // A3 — the ONE resolver: relative day, weekday, explicit date.
        val dayOffset = resolveDayOffset(cleaned, Calendar.getInstance()) ?: 0
        val eventCal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, dayOffset) }
        val eventTimeToken = extractTimeToken(cleaned)
        val hasTimePattern = eventTimeToken != null
        val hasActionContext = lower.contains("appointment") || lower.contains("session") ||
                lower.contains("doctor") || lower.contains("dentist") || lower.contains("workout") ||
                lower.contains("gym") || lower.contains("flight") || lower.contains("pickup") ||
                lower.contains("class") || lower.contains("practice")

        if (!isEventCancellation && hasTimePattern && hasActionContext) {
            val token = eventTimeToken!!
            var fallbackTitle = cleaned
                // A3 — "day after tomorrow" before "tomorrow": the
                // single-word strip below would leave "day after".
                .replace(Regex("""(?i)\bday after tomorrow\b"""), "")
                .replace(Regex("(?i)\\b(tomorrow|today)\\b"), "")
                .replace(Regex("\\b(আগামীকাল|আগামিকাল|কালকে|আজকে|পরশু|কাল|আজ)\\b"), " ")
                .replace(Regex("(?i)at\\s+\\d{1,2}(?::\\d{2})?\\s*(?:am|pm)?"), "")
                .replace(Regex("(?i)\\d{1,2}(?::\\d{2})?\\s*(?:am|pm)"), "")
                .replace(BENGALI_DAYPART_REGEX, " ")
                .replace(BENGALI_TIME_TOKEN_REGEX, " ")
                .replace(Regex("^[,:\\s-]+"), "")
                .replace(Regex("[,:\\s-]+$"), "")
                .trim()
            // A3 — strip weekday names and explicit dates too ("Gym
            // session Friday 6am" -> "Gym session"), with Unicode-aware
            // boundaries (the \b Bengali strip above never matched).
            fallbackTitle = stripDateWords(fallbackTitle)
            // A17 — an impossible time ("25pm" -> token "25:00 PM",
            // "২৫টায়" -> "25 টা") reaches step 4 only through the
            // am/pm or Bengali-টা extractors, which have no hour
            // bound: the draft would otherwise be created with the
            // time Calendar normalises (25 -> 1 AM next day). Ask
            // again instead, exactly like the step-3 check — the
            // question's title is the fallback title. (The brief
            // says "at the start" of this function; the title only
            // exists once fallbackTitle is built, so the guard sits
            // here, before any draft is created.)
            val invalidTime = findInvalidTimeToken(cleaned)
            if (invalidTime != null) {
                val bn = isBengali(cleaned)
                pendingClarification = PendingClarification(
                    kind = ParsedKind.SCHEDULE, title = fallbackTitle,
                    dayCal = eventCal, timeToken = token, isBengali = bn,
                    priority = Priority.MEDIUM, category = null,
                    reminderAtDue = false, scheduleLocation = "Personal",
                    scheduleType = "EVENT"
                )
                return buildNoTimeQuestion(
                    ParsedIntent(
                        kind = ParsedKind.SCHEDULE, title = fallbackTitle,
                        dayCal = eventCal, timeToken = token,
                        isBareHour = false, confidence = 1.0, isBengali = bn,
                        priority = Priority.MEDIUM, category = null,
                        reminderAtDue = false, scheduleLocation = "Personal",
                        scheduleType = "EVENT"
                    ),
                    Calendar.getInstance(), invalidTime
                )
            }
            if (fallbackTitle.isNotBlank() && fallbackTitle.length in 3..60) {
                if (isBareHourToken(token, cleaned)) {
                    // Bare hour: ask, don't create (never-guess invariant).
                    val bn = isBengali(cleaned)
                    pendingClarification = PendingClarification(
                        kind = ParsedKind.SCHEDULE, title = fallbackTitle,
                        dayCal = eventCal, timeToken = token, isBengali = bn,
                        priority = Priority.MEDIUM, category = null,
                        reminderAtDue = false, scheduleLocation = "Personal",
                        scheduleType = "EVENT"
                    )
                    return buildClarificationQuestion(
                        ParsedIntent(
                            kind = ParsedKind.SCHEDULE, title = fallbackTitle,
                            dayCal = eventCal, timeToken = token, isBareHour = true,
                            confidence = 1.0, isBengali = bn, priority = Priority.MEDIUM,
                            category = null, reminderAtDue = false,
                            scheduleLocation = "Personal", scheduleType = "EVENT"
                        ),
                        Calendar.getInstance()
                    )
                }
                fallbackTitle = fallbackTitle.replaceFirstChar { it.uppercase() }
                parseTimeIntoCalendar(eventCal, token, isBengali(cleaned), findDaypartWord(cleaned))
                // S3-2 — a draft, not a save. The conflict is read-only
                // here; confirmDraft re-checks it fresh. (Preserved
                // quirk, not fixed here: unlike step 3, this fallback
                // does not roll a past time +1 day.)
                val conflict = calendarRepository.checkConflict(
                    userId, eventCal.timeInMillis, eventCal.timeInMillis + (45 * 60 * 1000L)
                )
                val conflictingTitle = if (conflict.hasConflict) conflict.conflictingEvent?.title else null
                // Scheduled appointments/sessions are events — Calendar only,
                // no shadow task (keeps Tasks and Calendar separate).
                val draft = ChatDraft(
                    kind = DraftKind.SCHEDULE,
                    title = fallbackTitle,
                    startEpochMillis = eventCal.timeInMillis,
                    endEpochMillis = eventCal.timeInMillis + (45 * 60 * 1000L),
                    scheduleLocation = "Personal",
                    scheduleType = "EVENT",
                    isBengali = isBengali(cleaned),
                    conflictingTitle = conflictingTitle
                )
                return PreFilterResult.PendingDraft(
                    draft = draft,
                    previewText = buildPreviewText(draft, Calendar.getInstance()),
                    quickSuggestions = listOf("Show schedule", "Plan my day", "Find free time")
                )
            }
        }
        return null
    }

    private suspend fun handleCatchAllStep5(
        cleaned: String,
        lower: String,
        userId: String
    ): PreFilterResult {
        // (5) Catch-all: a short, non-question statement that matched
        // nothing above is most likely a to-do the user wants captured
        // (e.g. "Go for petrol"). Create it as a task and say exactly
        // what was created — never let a create attempt die silently in
        // the chat fallback. The reply states the EVENT time first, the
        // reminder labeled separately (unified reply builder).
        val bn = isBengali(cleaned)
        val wordCount = cleaned.split(Regex("\\s+")).filter { it.isNotBlank() }.size
        // A8 — same word-boundary question check as Guard 2.
        val startsWithQuestionWord = questionStartWords.any { startsWithWord(lower, it) }
        val isSmallTalk = cleaned.length <= 24 && smallTalkPhrases.any {
            lower == it || lower.startsWith("$it ") || lower.startsWith("$it!")
        }
        if (!cleaned.contains("?") && !startsWithQuestionWord && !isSmallTalk &&
            cleaned.length in 3..80 && wordCount in 1..10
        ) {
            // A17 — a message that is ONLY an impossible time
            // ("25:00") must not become a task named "25:00": nothing
            // else was said, so there is nothing to create. Strip the
            // invalid token (plus a bare "at" / "-এ" around it); if
            // nothing remains, the message was only the token.
            val invalidTime = findInvalidTimeToken(cleaned)
            if (invalidTime != null) {
                val rest = cleaned.replace(invalidTime, " ")
                    .replace(Regex("(?i)\\bat\\b"), " ")
                    .trim().trim(' ', ',', ':', '-', '।', '.', '?', '!', 'এ')
                if (rest.isEmpty()) return PreFilterResult.Unhandled
            }
            // A3 — the ONE resolver: relative day, weekday, explicit date.
            val dayOffset = resolveDayOffset(cleaned, Calendar.getInstance()) ?: 0
            val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, dayOffset) }
            // ONE unified extraction (am/pm, Bengali টায়/টাই, daypart).
            // The +2h fallback fires ONLY when no time token exists.
            val token = extractTimeToken(cleaned)
            if (token != null) {
                if (isBareHourToken(token, cleaned)) {
                    // Bare hour: ask, don't create (never-guess invariant).
                    var bareTitle = cleanTitle(cleaned, ParsedKind.TASK)
                    if (bareTitle.isBlank()) bareTitle = cleaned
                    pendingClarification = PendingClarification(
                        kind = ParsedKind.TASK, title = bareTitle,
                        dayCal = cal, timeToken = token, isBengali = bn,
                        priority = Priority.MEDIUM, category = TaskCategory.PERSONAL,
                        reminderAtDue = false, scheduleLocation = null,
                        scheduleType = "MEETING"
                    )
                    return buildClarificationQuestion(
                        ParsedIntent(
                            kind = ParsedKind.TASK, title = bareTitle,
                            dayCal = cal, timeToken = token, isBareHour = true,
                            confidence = 1.0, isBengali = bn, priority = Priority.MEDIUM,
                            category = TaskCategory.PERSONAL, reminderAtDue = false,
                            scheduleLocation = null, scheduleType = "MEETING"
                        ),
                        Calendar.getInstance()
                    )
                }
                parseTimeIntoCalendar(cal, token, bn, findDaypartWord(cleaned))
            } else {
                cal.add(Calendar.HOUR_OF_DAY, 2)
                cal.set(Calendar.MINUTE, 0)
                cal.set(Calendar.SECOND, 0)
                cal.set(Calendar.MILLISECOND, 0)
            }
            var catchTitle = cleaned
                // A3 — "day after tomorrow" before "tomorrow": the
                // single-word strip below would leave "day after".
                .replace(Regex("(?i)\\bday after tomorrow\\b"), "")
                .replace(Regex("(?i)\\b(tomorrow|today)\\b"), "")
                .replace(Regex("\\b(আগামীকাল|আগামিকাল|কালকে|আজকে|পরশু|কাল|আজ)\\b"), " ")
                .replace(Regex("(?i)at\\s+\\d{1,2}(?::\\d{2})?\\s*(?:am|pm)?"), "")
                .replace(Regex("(?i)\\d{1,2}(?::\\d{2})?\\s*(?:am|pm)"), "")
                .replace(BENGALI_DAYPART_REGEX, " ")
                .replace(BENGALI_TIME_TOKEN_REGEX, " ")
                .replace(Regex("^[,:\\s-]+"), "")
                .replace(Regex("[,:\\s-]+$"), "")
                .trim()
            // A3 — strip weekday names and explicit dates too ("Call
            // mom on Friday" -> "Call mom").
            catchTitle = stripDateWords(catchTitle)
            if (catchTitle.isBlank()) catchTitle = cleaned
            catchTitle = catchTitle.replaceFirstChar { it.uppercase() }
            // S3-2 — a draft, not a save. The reminder lead is the same
            // due − 2h the old code got back from the repository default
            // (dueReminderTriggerMillis); storing it explicitly keeps the
            // preview faithful and confirm passes it through unchanged.
            val draft = ChatDraft(
                kind = DraftKind.TASK,
                title = catchTitle,
                startEpochMillis = cal.timeInMillis,
                priority = Priority.MEDIUM,
                category = TaskCategory.PERSONAL,
                reminderAtDue = false,
                reminderEpochMillis = cal.timeInMillis - 2 * 60 * 60 * 1000L,
                isBengali = bn
            )
            val now = Calendar.getInstance()
            return PreFilterResult.PendingDraft(
                draft = draft,
                previewText = buildPreviewText(draft, now),
                quickSuggestions = listOf("Show today's tasks", "Plan my day", "Find free time")
            )
        }

        return PreFilterResult.Unhandled
    }

}
